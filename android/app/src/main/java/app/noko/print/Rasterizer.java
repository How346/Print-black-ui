package app.noko.print;

import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.RectF;

import java.io.IOException;

/** Renders sheets: preview bitmaps for the screen, 1-bit rasters for the printer. */
public final class Rasterizer {
    private Rasterizer() {}

    public interface Cancel {
        boolean isCancelled();
    }

    private static final int[] BAYER4 = {
            0, 8, 2, 10,
            12, 4, 14, 6,
            3, 11, 1, 9,
            15, 7, 13, 5};

    /** Result of looking at a page: how to map tones so the print matches the original. */
    public static final class Auto {
        float lo = 0f;
        float hi = 255f;
        float gamma = 1f;
        boolean halftone;
        boolean docLike;
    }

    /** Tone curve and black/white decision shared by preview and print. */
    public static final class Tone {
        final boolean halftone;
        final int cutoff;
        final int[] lut = new int[256];

        Tone(PrintSettings s, boolean photoContent, int level, Auto auto) {
            if (s.tone == 1) halftone = false;
            else if (s.tone == 2) halftone = true;
            else halftone = auto != null ? auto.halftone : photoContent;
            int c = 176 + (level - 3) * 24;
            if (auto != null && auto.docLike) c += 6;
            cutoff = Math.max(60, Math.min(235, c));
            float contrast = s.contrast / 100f;
            // Darkness acts as a gamma: white and black stay put, mid-tones move.
            double darkGamma = 1.0 + (level - 3) * 0.26;
            for (int i = 0; i < 256; i++) {
                float x = i;
                if (auto != null) {
                    float span = Math.max(40f, auto.hi - auto.lo);
                    x = (x - auto.lo) / span * 255f;
                    x = Math.max(0f, Math.min(255f, x));
                    x = (float) (255.0 * Math.pow(x / 255.0, auto.gamma));
                }
                if (halftone) x = (float) (255.0 * Math.pow(x / 255.0, darkGamma));
                x = (x - 128f) * contrast + 128f + s.brightness * 2f;
                lut[i] = Math.max(0, Math.min(255, Math.round(x)));
            }
        }

        boolean black(int v, int x, int y) {
            if (!halftone) return v < cutoff;
            int t = BAYER4[((y >> 1) & 3) * 4 + ((x >> 1) & 3)] * 16 + 8;
            return v < t;
        }
    }

    /** Software darkness level 1..5 (the printer's own setting is sent as well). */
    public static int effectiveLevel(PrintSettings s, int sheetLevel) {
        if (sheetLevel > 0) return sheetLevel;
        int level = s.density == 0 ? 3 : s.density;
        if (s.toner) level = Math.max(1, level - 1);
        return level;
    }

    static boolean wantsAuto(PrintSettings s, Planner.Sheet sheet) {
        return s.density == 0 && sheet.level == 0;
    }

    /** Looks at a luminance histogram and decides how to reproduce the page faithfully. */
    static Auto analyze(int[] hist, long total) {
        Auto a = new Auto();
        if (total <= 0) {
            a.docLike = true;
            return a;
        }
        long white = 0;
        long mid = 0;
        for (int i = 0; i < 256; i++) {
            if (i >= 245) white += hist[i];
            if (i >= 40 && i <= 215) mid += hist[i];
        }
        float wf = white / (float) total;
        float mf = mid / (float) total;
        if (wf > 0.5f && mf < 0.12f) {
            a.docLike = true;
            return a;
        }
        a.halftone = true;
        long loT = (long) (total * 0.005);
        long hiT = (long) (total * 0.995);
        int lo = 0;
        int hi = 255;
        long acc = 0;
        for (int i = 0; i < 256; i++) {
            acc += hist[i];
            if (acc > loT) {
                lo = i;
                break;
            }
        }
        acc = 0;
        for (int i = 0; i < 256; i++) {
            acc += hist[i];
            if (acc >= hiT) {
                hi = i;
                break;
            }
        }
        if (hi - lo < 60) {
            lo = 0;
            hi = 255;
        }
        double sum = 0;
        for (int i = 0; i < 256; i++) sum += i * (double) hist[i];
        double mean = sum / total;
        double meanN = Math.max(0.08, Math.min(0.92, (mean - lo) / Math.max(1.0, hi - lo)));
        double g = Math.log(0.5) / Math.log(meanN);
        g = Math.max(0.6, Math.min(1.5, g));
        g = 1.0 + (g - 1.0) * 0.6;
        // Laser dots spread a little, so print slightly lighter than the screen tones.
        g *= 0.88;
        a.lo = lo;
        a.hi = hi;
        a.gamma = (float) Math.max(0.5, Math.min(1.3, g));
        return a;
    }

    private static int luma(int c) {
        return (((c >> 16) & 255) * 54 + ((c >> 8) & 255) * 183 + (c & 255) * 19) >> 8;
    }

    private static Auto analyzeBitmap(Bitmap bmp) {
        int w = bmp.getWidth();
        int h = bmp.getHeight();
        int[] hist = new int[256];
        int[] px = new int[w];
        for (int y = 0; y < h; y++) {
            bmp.getPixels(px, 0, w, 0, y, w, 1);
            for (int x = 0; x < w; x++) hist[luma(px[x])]++;
        }
        return analyze(hist, (long) w * h);
    }

    /** Quick low-resolution look at a sheet, used to choose the Auto tone mapping. */
    private static Auto analyzeSheet(Planner.Plan plan, Planner.Sheet sheet) throws IOException {
        PrintSettings s = plan.settings;
        Planner.layout(plan, sheet);
        final float dpi = 72f;
        int w = Math.max(1, Math.round(sheet.widthMm(s.paper) / 25.4f * dpi));
        int h = Math.max(1, Math.round(sheet.heightMm(s.paper) / 25.4f * dpi));
        Bitmap bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888);
        try {
            prepareSheet(sheet, plan, dpi, true);
            renderRegion(plan, sheet, bmp, 0, dpi, true);
            return analyzeBitmap(bmp);
        } finally {
            releaseSheet(sheet);
            bmp.recycle();
        }
    }

    /** Draw one region of a sheet onto target. y0 is the sheet row at target's top. */
    public static void renderRegion(Planner.Plan plan, Planner.Sheet sheet, Bitmap target, int y0,
                                    float dpi, boolean preview) {
        PrintSettings s = plan.settings;
        Canvas canvas = new Canvas(target);
        canvas.drawColor(Color.WHITE);
        float px = dpi / 25.4f;
        for (Planner.Tile t : sheet.tiles) {
            RectF dest = scale(t.destMm, px);
            RectF box = scale(t.boxMm, px);
            t.src.draw(target, canvas, y0, dest, box, dpi, preview);
        }
        canvas.save();
        canvas.translate(0, -y0);
        if (s.border) {
            Paint line = new Paint(Paint.ANTI_ALIAS_FLAG);
            line.setColor(Color.BLACK);
            line.setStyle(Paint.Style.STROKE);
            line.setStrokeWidth(Math.max(1f, dpi / 200f));
            for (Planner.Tile t : sheet.tiles) canvas.drawRect(scale(t.boxMm, px), line);
        }
        if (s.pageNumbers) {
            Paint text = new Paint(Paint.ANTI_ALIAS_FLAG);
            text.setColor(Color.BLACK);
            text.setTextAlign(Paint.Align.CENTER);
            text.setTextSize(9f / 72f * dpi);
            float cx = sheet.widthMm(s.paper) * px / 2f;
            float cy = (sheet.heightMm(s.paper) - 2.5f) * px;
            canvas.drawText((sheet.index + 1) + " / " + plan.sheets.size(), cx, cy, text);
        }
        canvas.restore();
    }

    private static RectF scale(RectF mm, float px) {
        return new RectF(mm.left * px, mm.top * px, mm.right * px, mm.bottom * px);
    }

    private static void prepareSheet(Planner.Sheet sheet, Planner.Plan plan, float dpi, boolean preview)
            throws IOException {
        float px = dpi / 25.4f;
        for (Planner.Tile t : sheet.tiles) t.src.prepare(scale(t.destMm, px), dpi, preview);
    }

    private static void releaseSheet(Planner.Sheet sheet) {
        for (Planner.Tile t : sheet.tiles) t.src.release();
    }

    /** Screen preview, drawn the way the printer will print it. */
    public static Bitmap preview(Planner.Plan plan, Planner.Sheet sheet, boolean photoContent) throws IOException {
        PrintSettings s = plan.settings;
        Planner.layout(plan, sheet);
        final float dpi = 150f;
        int w = Math.max(1, Math.round(sheet.widthMm(s.paper) / 25.4f * dpi));
        int h = Math.max(1, Math.round(sheet.heightMm(s.paper) / 25.4f * dpi));
        Bitmap bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888);
        try {
            prepareSheet(sheet, plan, dpi, true);
            renderRegion(plan, sheet, bmp, 0, dpi, true);
        } finally {
            releaseSheet(sheet);
        }
        Auto auto = wantsAuto(s, sheet) ? analyzeBitmap(bmp) : null;
        Tone tone = new Tone(s, photoContent, effectiveLevel(s, sheet.level), auto);
        int[] px = new int[w];
        for (int y = 0; y < h; y++) {
            bmp.getPixels(px, 0, w, 0, y, w, 1);
            for (int x = 0; x < w; x++) {
                int v = tone.lut[luma(px[x])];
                if (s.grayPreview) px[x] = Color.rgb(v, v, v);
                else px[x] = tone.black(v, x, y) ? Color.BLACK : Color.WHITE;
            }
            bmp.setPixels(px, 0, w, 0, y, w, 1);
        }
        Paint edge = new Paint();
        edge.setStyle(Paint.Style.STROKE);
        edge.setStrokeWidth(3f);
        edge.setColor(Color.rgb(176, 184, 196));
        new Canvas(bmp).drawRect(1.5f, 1.5f, w - 1.5f, h - 1.5f, edge);
        return bmp;
    }

    /** Full-page 1-bit raster (always portrait, as the printer expects). */
    public static byte[] raster(Planner.Plan plan, Planner.Sheet sheet, boolean photoContent, Cancel cancel)
            throws IOException {
        PrintSettings s = plan.settings;
        Paper paper = s.paper;
        Planner.layout(plan, sheet);
        Auto auto = wantsAuto(s, sheet) ? analyzeSheet(plan, sheet) : null;
        boolean rotate = sheet.landscape;
        int wl = paper.sheetWidthPx(rotate);
        int hl = paper.sheetHeightPx(rotate);
        int rasterW = rotate ? hl : wl;
        int rasterH = rotate ? wl : hl;
        int stride = Paper.stride(rasterW);
        byte[] bits = new byte[stride * rasterH];
        Tone tone = new Tone(s, photoContent, effectiveLevel(s, sheet.level), auto);
        int stripH = Math.max(64, Math.min(512, 2_000_000 / Math.max(1, wl)));
        Bitmap strip = Bitmap.createBitmap(wl, stripH, Bitmap.Config.ARGB_8888);
        int[] px = new int[wl * stripH];
        try {
            prepareSheet(sheet, plan, Paper.DPI, false);
            for (int y = 0; y < hl; y += stripH) {
                if (cancel != null && cancel.isCancelled()) throw new IOException("Cancelled");
                int rows = Math.min(stripH, hl - y);
                renderRegion(plan, sheet, strip, y, Paper.DPI, false);
                strip.getPixels(px, 0, wl, 0, 0, wl, rows);
                for (int r = 0; r < rows; r++) {
                    int sy = y + r;
                    int rowBase = r * wl;
                    for (int x = 0; x < wl; x++) {
                        int v = tone.lut[luma(px[rowBase + x])];
                        if (!tone.black(v, x, sy)) continue;
                        if (rotate) {
                            int xr = hl - 1 - sy;
                            bits[x * stride + (xr >> 3)] |= (byte) (0x80 >> (xr & 7));
                        } else {
                            bits[sy * stride + (x >> 3)] |= (byte) (0x80 >> (x & 7));
                        }
                    }
                }
            }
        } finally {
            strip.recycle();
            releaseSheet(sheet);
        }
        return bits;
    }
}
