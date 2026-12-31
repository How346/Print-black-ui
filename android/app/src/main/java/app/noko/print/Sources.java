package app.noko.print;

import android.content.ContentResolver;
import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Matrix;
import android.graphics.Paint;
import android.graphics.RectF;
import android.graphics.pdf.PdfRenderer;
import android.media.ExifInterface;
import android.net.Uri;
import android.text.StaticLayout;
import android.text.TextPaint;

import java.io.IOException;
import java.io.InputStream;

public final class Sources {
    private Sources() {}

    private static RectF shift(RectF r, int y0) {
        return new RectF(r.left, r.top - y0, r.right, r.bottom - y0);
    }

    /** A page of a PDF. */
    public static final class Pdf extends Source {
        private final PdfRenderer renderer;
        private final int index;
        private final boolean direct;
        private float w = -1f;
        private float h;
        private Bitmap cache;

        public Pdf(PdfRenderer renderer, int index, boolean direct) {
            this.renderer = renderer;
            this.index = index;
            this.direct = direct;
        }

        private void ensureSize() {
            if (w > 0) return;
            PdfRenderer.Page page = renderer.openPage(index);
            try {
                w = Math.max(1, page.getWidth());
                h = Math.max(1, page.getHeight());
            } finally {
                page.close();
            }
        }

        @Override public float widthMm() { ensureSize(); return w / 72f * 25.4f; }

        @Override public float heightMm() { ensureSize(); return h / 72f * 25.4f; }

        @Override
        public void prepare(RectF dest, float dpi, boolean preview) {
            if (direct || cache != null) return;
            ensureSize();
            float k = Math.min(1f, 300f / dpi);
            int pw = Math.max(1, Math.round(dest.width() * k));
            int ph = Math.max(1, Math.round(dest.height() * k));
            while ((long) pw * ph > 9_000_000L) {
                pw = pw * 3 / 4;
                ph = ph * 3 / 4;
            }
            Bitmap b = Bitmap.createBitmap(Math.max(1, pw), Math.max(1, ph), Bitmap.Config.ARGB_8888);
            b.eraseColor(Color.WHITE);
            Matrix m = new Matrix();
            m.setScale(pw / w, ph / h);
            PdfRenderer.Page page = renderer.openPage(index);
            try {
                page.render(b, null, m, preview ? PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY
                        : PdfRenderer.Page.RENDER_MODE_FOR_PRINT);
            } finally {
                page.close();
            }
            cache = b;
        }

        @Override
        public void draw(Bitmap strip, Canvas canvas, int y0, RectF dest, RectF box, float dpi, boolean preview) {
            if (direct) {
                ensureSize();
                float s = dest.width() / w;
                Matrix m = new Matrix();
                m.setScale(s, s);
                m.postTranslate(dest.left, dest.top - y0);
                PdfRenderer.Page page = renderer.openPage(index);
                try {
                    page.render(strip, null, m, preview ? PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY
                            : PdfRenderer.Page.RENDER_MODE_FOR_PRINT);
                } finally {
                    page.close();
                }
                // Anything that spilled outside the printable box is painted over.
                Paint white = new Paint();
                white.setColor(Color.WHITE);
                white.setStyle(Paint.Style.FILL);
                RectF b = shift(box, y0);
                float sw = strip.getWidth();
                float sh = strip.getHeight();
                canvas.drawRect(0, 0, sw, Math.max(0f, b.top), white);
                canvas.drawRect(0, Math.min(sh, b.bottom), sw, sh, white);
                canvas.drawRect(0, 0, Math.max(0f, b.left), sh, white);
                canvas.drawRect(Math.min(sw, b.right), 0, sw, sh, white);
            } else if (cache != null) {
                canvas.save();
                canvas.clipRect(shift(box, y0));
                Paint p = new Paint(Paint.FILTER_BITMAP_FLAG | Paint.ANTI_ALIAS_FLAG);
                canvas.drawBitmap(cache, null, shift(dest, y0), p);
                canvas.restore();
            }
        }

        @Override
        public void release() {
            if (cache != null) {
                cache.recycle();
                cache = null;
            }
        }
    }

    /** A photo. Decoded lazily, rotated by EXIF plus the user's rotation. */
    public static final class Img extends Source {
        private static final float ASSUMED_DPI = 300f;
        private final ContentResolver resolver;
        private final Uri uri;
        private final int degrees;
        private final int bw;
        private final int bh;
        private Bitmap bmp;

        public Img(Context ctx, Uri uri, int extraDegrees) {
            this.resolver = ctx.getContentResolver();
            this.uri = uri;
            int exif = 0;
            try (InputStream in = resolver.openInputStream(uri)) {
                if (in != null) {
                    ExifInterface e = new ExifInterface(in);
                    int o = e.getAttributeInt(ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL);
                    if (o == ExifInterface.ORIENTATION_ROTATE_90) exif = 90;
                    else if (o == ExifInterface.ORIENTATION_ROTATE_180) exif = 180;
                    else if (o == ExifInterface.ORIENTATION_ROTATE_270) exif = 270;
                }
            } catch (IOException | RuntimeException ignored) {
                // no EXIF is fine
            }
            degrees = (exif + extraDegrees) % 360;
            int rawW = 1;
            int rawH = 1;
            try (InputStream in = resolver.openInputStream(uri)) {
                BitmapFactory.Options o = new BitmapFactory.Options();
                o.inJustDecodeBounds = true;
                BitmapFactory.decodeStream(in, null, o);
                if (o.outWidth > 0 && o.outHeight > 0) {
                    rawW = o.outWidth;
                    rawH = o.outHeight;
                }
            } catch (IOException | RuntimeException ignored) {
                // handled when drawing
            }
            boolean swap = degrees == 90 || degrees == 270;
            bw = swap ? rawH : rawW;
            bh = swap ? rawW : rawH;
        }

        @Override public float widthMm() { return bw / ASSUMED_DPI * 25.4f; }

        @Override public float heightMm() { return bh / ASSUMED_DPI * 25.4f; }

        @Override
        public void prepare(RectF dest, float dpi, boolean preview) throws IOException {
            if (bmp != null) return;
            int maxSide = preview ? 1600 : 2600;
            BitmapFactory.Options bounds = new BitmapFactory.Options();
            bounds.inJustDecodeBounds = true;
            try (InputStream in = resolver.openInputStream(uri)) {
                BitmapFactory.decodeStream(in, null, bounds);
            }
            int sample = 1;
            while (bounds.outWidth / sample > maxSide || bounds.outHeight / sample > maxSide) sample *= 2;
            BitmapFactory.Options opts = new BitmapFactory.Options();
            opts.inSampleSize = sample;
            Bitmap decoded;
            try (InputStream in = resolver.openInputStream(uri)) {
                decoded = BitmapFactory.decodeStream(in, null, opts);
            }
            if (decoded == null) throw new IOException("That picture could not be read");
            if (degrees != 0) {
                Matrix m = new Matrix();
                m.postRotate(degrees);
                Bitmap turned = Bitmap.createBitmap(decoded, 0, 0, decoded.getWidth(), decoded.getHeight(), m, true);
                if (turned != decoded) decoded.recycle();
                decoded = turned;
            }
            bmp = decoded;
        }

        @Override
        public void draw(Bitmap strip, Canvas canvas, int y0, RectF dest, RectF box, float dpi, boolean preview) {
            if (bmp == null) return;
            canvas.save();
            canvas.clipRect(shift(box, y0));
            Paint p = new Paint(Paint.FILTER_BITMAP_FLAG | Paint.ANTI_ALIAS_FLAG);
            canvas.drawBitmap(bmp, null, shift(dest, y0), p);
            canvas.restore();
        }

        @Override
        public void release() {
            if (bmp != null) {
                bmp.recycle();
                bmp = null;
            }
        }
    }

    /** One page of laid-out text, drawn as vector so it stays sharp at 600 DPI. */
    public static final class Text extends Source {
        private final StaticLayout layout;
        private final int startLine;
        private final int endLine;
        private final float pageW;
        private final float pageH;
        private final float margin;

        public Text(StaticLayout layout, int startLine, int endLine, float pageW, float pageH, float margin) {
            this.layout = layout;
            this.startLine = startLine;
            this.endLine = endLine;
            this.pageW = pageW;
            this.pageH = pageH;
            this.margin = margin;
        }

        @Override public float widthMm() { return pageW / 72f * 25.4f; }

        @Override public float heightMm() { return pageH / 72f * 25.4f; }

        @Override
        public void draw(Bitmap strip, Canvas canvas, int y0, RectF dest, RectF box, float dpi, boolean preview) {
            canvas.save();
            canvas.clipRect(shift(box, y0));
            canvas.translate(dest.left, dest.top - y0);
            float s = dest.width() / pageW;
            canvas.scale(s, s);
            if (layout.getLineCount() > 0 && endLine > startLine) {
                float top = layout.getLineTop(startLine);
                canvas.translate(margin, margin - top);
                canvas.clipRect(0, top, layout.getWidth(), layout.getLineBottom(endLine - 1));
                layout.draw(canvas);
            }
            canvas.restore();
        }
    }

    /** One draw operation of a pre-laid-out page (units are points). */
    public interface Op {
        void draw(Canvas canvas);
    }

    /** A page made of draw operations: Word pages, spreadsheet pages. Vector, so it stays sharp. */
    public static final class Rich extends Source {
        private final float pageW;
        private final float pageH;
        private final java.util.List<Op> ops;

        public Rich(float pageW, float pageH, java.util.List<Op> ops) {
            this.pageW = pageW;
            this.pageH = pageH;
            this.ops = ops;
        }

        @Override public float widthMm() { return pageW / 72f * 25.4f; }

        @Override public float heightMm() { return pageH / 72f * 25.4f; }

        @Override
        public void draw(Bitmap strip, Canvas canvas, int y0, RectF dest, RectF box, float dpi, boolean preview) {
            canvas.save();
            canvas.clipRect(shift(box, y0));
            canvas.translate(dest.left, dest.top - y0);
            float s = dest.width() / pageW;
            canvas.scale(s, s);
            for (Op op : ops) op.draw(canvas);
            canvas.restore();
        }
    }

    public static final class LayoutOp implements Op {
        private final StaticLayout layout;
        private final float x;
        private final float y;
        private final int start;
        private final int end;

        public LayoutOp(StaticLayout layout, float x, float y, int start, int end) {
            this.layout = layout;
            this.x = x;
            this.y = y;
            this.start = start;
            this.end = end;
        }

        @Override
        public void draw(Canvas c) {
            if (end <= start) return;
            float top = layout.getLineTop(start);
            c.save();
            c.translate(x, y - top);
            c.clipRect(0, top, layout.getWidth() + 2f, layout.getLineBottom(end - 1));
            layout.draw(c);
            c.restore();
        }
    }

    public static final class RectOp implements Op {
        private final RectF r;
        private final int color;
        private final boolean fill;
        private final float stroke;

        public RectOp(float x, float y, float w, float h, int color, boolean fill, float stroke) {
            this.r = new RectF(x, y, x + w, y + h);
            this.color = color;
            this.fill = fill;
            this.stroke = stroke;
        }

        @Override
        public void draw(Canvas c) {
            Paint p = new Paint();
            p.setColor(color);
            p.setStyle(fill ? Paint.Style.FILL : Paint.Style.STROKE);
            p.setStrokeWidth(stroke);
            c.drawRect(r, p);
        }
    }

    public static final class LineOp implements Op {
        private final float x1;
        private final float y1;
        private final float x2;
        private final float y2;
        private final float stroke;

        public LineOp(float x1, float y1, float x2, float y2, float stroke) {
            this.x1 = x1;
            this.y1 = y1;
            this.x2 = x2;
            this.y2 = y2;
            this.stroke = stroke;
        }

        @Override
        public void draw(Canvas c) {
            Paint p = new Paint();
            p.setColor(Color.BLACK);
            p.setStrokeWidth(stroke);
            c.drawLine(x1, y1, x2, y2, p);
        }
    }

    public static final class ImgOp implements Op {
        private final Bitmap bmp;
        private final RectF r;

        public ImgOp(Bitmap bmp, float x, float y, float w, float h) {
            this.bmp = bmp;
            this.r = new RectF(x, y, x + w, y + h);
        }

        @Override
        public void draw(Canvas c) {
            if (bmp == null || bmp.isRecycled()) return;
            c.drawBitmap(bmp, null, r, new Paint(Paint.FILTER_BITMAP_FLAG | Paint.ANTI_ALIAS_FLAG));
        }
    }

    /** One line of text clipped to a rectangle (spreadsheet cells, footers). */
    public static final class StrOp implements Op {
        private final String text;
        private final TextPaint paint;
        private final float x;
        private final float baseline;
        private final RectF clip;

        public StrOp(String text, TextPaint paint, float x, float baseline, RectF clip) {
            this.text = text;
            this.paint = paint;
            this.x = x;
            this.baseline = baseline;
            this.clip = clip;
        }

        @Override
        public void draw(Canvas c) {
            c.save();
            if (clip != null) c.clipRect(clip);
            c.drawText(text, x, baseline, paint);
            c.restore();
        }
    }

    /** Wraps operations in a translate + scale. */
    public static final class ScaleOp implements Op {
        private final java.util.List<Op> inner;
        private final float tx;
        private final float ty;
        private final float scale;

        public ScaleOp(java.util.List<Op> inner, float tx, float ty, float scale) {
            this.inner = inner;
            this.tx = tx;
            this.ty = ty;
            this.scale = scale;
        }

        @Override
        public void draw(Canvas c) {
            c.save();
            c.translate(tx, ty);
            c.scale(scale, scale);
            for (Op op : inner) op.draw(c);
            c.restore();
        }
    }

    /** Built-in printer test page, with numbered shades so you can judge darkness. */
    public static final class Test extends Source {
        private final float pageW;
        private final float pageH;
        private final String paperLabel;
        private final String darknessLabel;
        private final int level;

        public Test(float pageW, float pageH, String paperLabel, String darknessLabel, int level) {
            this.pageW = pageW;
            this.pageH = pageH;
            this.paperLabel = paperLabel;
            this.darknessLabel = darknessLabel;
            this.level = level;
        }

        @Override public float widthMm() { return pageW / 72f * 25.4f; }

        @Override public float heightMm() { return pageH / 72f * 25.4f; }

        @Override
        public void draw(Bitmap strip, Canvas canvas, int y0, RectF dest, RectF box, float dpi, boolean preview) {
            canvas.save();
            canvas.clipRect(shift(box, y0));
            canvas.translate(dest.left, dest.top - y0);
            float s = dest.width() / pageW;
            canvas.scale(s, s);
            drawTest(canvas);
            canvas.restore();
        }

        private void drawTest(Canvas canvas) {
            final float w = pageW;
            final float h = pageH;
            float m = w * 0.08f;
            Paint line = new Paint(Paint.ANTI_ALIAS_FLAG);
            line.setColor(Color.BLACK);
            line.setStyle(Paint.Style.STROKE);
            line.setStrokeWidth(1.2f);
            canvas.drawRect(m, m, w - m, h - m, line);

            Paint title = new Paint(Paint.ANTI_ALIAS_FLAG);
            title.setColor(Color.BLACK);
            title.setFakeBoldText(true);
            title.setTextSize(w * 0.062f);
            float x = m * 1.4f;
            canvas.drawText(level > 0 ? "Darkness level " + level + " of 5" : "Noko Print test page",
                    x, h * 0.135f, title);

            Paint body = new Paint(Paint.ANTI_ALIAS_FLAG);
            body.setColor(Color.BLACK);
            body.setTextSize(w * 0.030f);
            canvas.drawText("HP LaserJet M1005 · " + paperLabel + " · 600 dpi · black and white", x, h * 0.18f, body);
            canvas.drawText("Darkness: " + darknessLabel, x, h * 0.215f, body);
            canvas.drawLine(x, h * 0.235f, w - x, h * 0.235f, line);

            // Numbered shade ramp: 0 = white paper, 10 = solid black.
            Paint small = new Paint(Paint.ANTI_ALIAS_FLAG);
            small.setColor(Color.BLACK);
            small.setTextSize(w * 0.024f);
            small.setTextAlign(Paint.Align.CENTER);
            float bw = (w - 2 * x) / 11f;
            float by = h * 0.30f;
            float bh = h * 0.075f;
            canvas.drawText("Shade number (0 = white, 10 = black)", w / 2f, h * 0.262f, small);
            for (int i = 0; i <= 10; i++) {
                int v = 255 - Math.round(i * 25.5f);
                Paint p = new Paint();
                p.setColor(Color.rgb(v, v, v));
                float left = x + i * bw;
                canvas.drawRect(left, by, left + bw, by + bh, p);
                canvas.drawText(String.valueOf(i), left + bw / 2f, by - h * 0.008f, small);
                canvas.drawText(i * 10 + "%", left + bw / 2f, by + bh + h * 0.022f, small);
            }
            canvas.drawRect(x, by, x + 11 * bw, by + bh, line);
            small.setTextAlign(Paint.Align.LEFT);
            canvas.drawText("Shade 1 should be just visible. Shade 9 and 10 should not merge.", x, by + bh + h * 0.052f, small);

            // Fine detail: text at several sizes and hairlines.
            float ty = h * 0.50f;
            float[] sizes = {6f, 8f, 10f, 12f, 16f};
            for (float sz : sizes) {
                Paint t = new Paint(Paint.ANTI_ALIAS_FLAG);
                t.setColor(Color.BLACK);
                t.setTextSize(sz);
                canvas.drawText(Math.round(sz) + " pt  The quick brown fox jumps over the lazy dog 0123456789", x, ty, t);
                ty += sz * 1.7f;
            }
            float ly = ty + h * 0.02f;
            for (int i = 0; i < 10; i++) {
                line.setStrokeWidth(0.25f + i * 0.2f);
                canvas.drawLine(x, ly + i * 6f, w - x, ly + i * 6f, line);
            }
            Paint hint = new Paint(Paint.ANTI_ALIAS_FLAG);
            hint.setColor(Color.BLACK);
            hint.setTextSize(w * 0.024f);
            canvas.drawText("Pick the darkness where small text is crisp and shade 1 is still visible.",
                    x, h - m * 1.4f, hint);

            line.setStrokeWidth(2f);
            float c = w * 0.04f;
            canvas.drawLine(0, 0, c, 0, line);
            canvas.drawLine(0, 0, 0, c, line);
            canvas.drawLine(w, 0, w - c, 0, line);
            canvas.drawLine(w, 0, w, c, line);
            canvas.drawLine(0, h, c, h, line);
            canvas.drawLine(0, h, 0, h - c, line);
            canvas.drawLine(w, h, w - c, h, line);
            canvas.drawLine(w, h, w, h - c, line);
        }
    }

    /** Build a text paint used by pagination (kept here so size logic is in one place). */
    public static TextPaint textPaint(float sizePt) {
        TextPaint tp = new TextPaint(Paint.ANTI_ALIAS_FLAG | Paint.SUBPIXEL_TEXT_FLAG);
        tp.setColor(Color.BLACK);
        tp.setTextSize(sizePt);
        return tp;
    }
}
