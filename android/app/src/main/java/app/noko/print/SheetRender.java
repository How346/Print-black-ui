package app.noko.print;

import android.graphics.Color;
import android.graphics.RectF;
import android.graphics.Typeface;
import android.text.Layout;
import android.text.StaticLayout;
import android.text.TextPaint;

import org.xmlpull.v1.XmlPullParser;
import org.xmlpull.v1.XmlPullParserException;

import java.io.IOException;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/** Reads .xlsx and .csv files and paginates them for printing, like Excel's "fit to width". */
public final class SheetRender {
    private SheetRender() {}

    public static final class CellStyle {
        boolean bold;
        boolean italic;
        float size = 11f;
        int color = Color.BLACK;
        int fill = 0;
        int hAlign;   // 0 general, 1 left, 2 center, 3 right
        int vAlign;   // 0 bottom, 1 center, 2 top
        boolean wrap;
        int borders;  // 1 left, 2 top, 4 right, 8 bottom
        int numFmtId;
        String fmtCode;
    }

    static final class Cell {
        String text = "";
        boolean numeric;
        int style;
    }

    public static final class SheetData {
        String name = "Sheet";
        final Map<Long, Cell> cells = new HashMap<>();
        final Map<Integer, Float> colW = new HashMap<>();
        final Map<Integer, Float> rowH = new HashMap<>();
        final List<int[]> merges = new ArrayList<>();
        int maxRow = -1;
        int maxCol = -1;
        boolean landscape;
        float defRowH = 15f;
        float defColW = 48f;
    }

    public static final class Workbook {
        final List<SheetData> sheets = new ArrayList<>();
        final List<CellStyle> styles = new ArrayList<>();
    }

    private static long key(int row, int col) {
        return ((long) row << 20) | col;
    }

    // ----------------------------------------------------------------- parsing

    public static Workbook parseXlsx(InputStream in) throws IOException {
        Map<String, byte[]> files = OfficeXml.readZip(in, 60L << 20, 160L << 20);
        byte[] wbXml = files.get("xl/workbook.xml");
        if (wbXml == null) throw new IOException("This does not look like an .xlsx Excel file");
        try {
            Workbook wb = new Workbook();
            List<String> shared = new ArrayList<>();
            if (files.get("xl/sharedStrings.xml") != null) parseShared(files.get("xl/sharedStrings.xml"), shared);
            if (files.get("xl/styles.xml") != null) parseStyles(files.get("xl/styles.xml"), wb);
            if (wb.styles.isEmpty()) wb.styles.add(new CellStyle());
            Map<String, String> rels = new HashMap<>();
            byte[] relXml = files.get("xl/_rels/workbook.xml.rels");
            if (relXml != null) {
                XmlPullParser rp = OfficeXml.parser(relXml);
                int e;
                while ((e = rp.next()) != XmlPullParser.END_DOCUMENT) {
                    if (e == XmlPullParser.START_TAG && OfficeXml.local(rp.getName()).equals("Relationship")) {
                        String id = OfficeXml.attr(rp, "Id");
                        String target = OfficeXml.attr(rp, "Target");
                        if (id != null && target != null) rels.put(id, OfficeXml.resolve("xl/", target));
                    }
                }
            }
            XmlPullParser p = OfficeXml.parser(wbXml);
            int e;
            int fallback = 1;
            while ((e = p.next()) != XmlPullParser.END_DOCUMENT) {
                if (e != XmlPullParser.START_TAG || !OfficeXml.local(p.getName()).equals("sheet")) continue;
                String state = OfficeXml.attr(p, "state");
                String name = OfficeXml.attr(p, "name");
                String rid = OfficeXml.attr(p, "id");
                String path = rid == null ? null : rels.get(rid);
                if (path == null) path = "xl/worksheets/sheet" + fallback + ".xml";
                fallback++;
                if (state != null && !state.equals("visible")) continue;
                byte[] data = files.get(path);
                if (data == null) continue;
                SheetData sd = new SheetData();
                sd.name = name == null ? "Sheet" : name;
                parseSheet(data, wb, shared, sd);
                if (sd.maxRow >= 0 && sd.maxCol >= 0) wb.sheets.add(sd);
            }
            if (wb.sheets.isEmpty()) throw new IOException("This spreadsheet has nothing to print");
            return wb;
        } catch (XmlPullParserException ex) {
            throw new IOException("Could not read that spreadsheet");
        }
    }

    private static void parseShared(byte[] data, List<String> out) throws XmlPullParserException, IOException {
        XmlPullParser p = OfficeXml.parser(data);
        StringBuilder cur = null;
        boolean inT = false;
        int phonetic = 0;
        int e;
        while ((e = p.next()) != XmlPullParser.END_DOCUMENT) {
            if (e == XmlPullParser.START_TAG) {
                String n = OfficeXml.local(p.getName());
                if (n.equals("si")) cur = new StringBuilder();
                else if (n.equals("rPh")) phonetic++;
                else if (n.equals("t") && cur != null && phonetic == 0) inT = true;
            } else if (e == XmlPullParser.TEXT) {
                if (inT && cur != null) cur.append(p.getText());
            } else if (e == XmlPullParser.END_TAG) {
                String n = OfficeXml.local(p.getName());
                if (n.equals("t")) inT = false;
                else if (n.equals("rPh")) phonetic--;
                else if (n.equals("si") && cur != null) {
                    out.add(cur.toString());
                    cur = null;
                }
            }
        }
    }

    private static void parseStyles(byte[] data, Workbook wb) throws XmlPullParserException, IOException {
        XmlPullParser p = OfficeXml.parser(data);
        Map<Integer, String> numFmts = new HashMap<>();
        List<boolean[]> fonts = new ArrayList<>();      // bold, italic
        List<Float> fontSize = new ArrayList<>();
        List<Integer> fontColor = new ArrayList<>();
        List<Integer> fills = new ArrayList<>();
        List<Integer> borders = new ArrayList<>();
        String section = "";
        boolean[] curFont = null;
        float curSize = 11f;
        int curColor = Color.BLACK;
        int curFill = 0;
        boolean solid = false;
        int curBorder = 0;
        CellStyle xf = null;
        int e;
        while ((e = p.next()) != XmlPullParser.END_DOCUMENT) {
            if (e == XmlPullParser.START_TAG) {
                String n = OfficeXml.local(p.getName());
                switch (n) {
                    case "numFmts": case "fonts": case "fills": case "borders": case "cellXfs": case "cellStyleXfs":
                        section = n;
                        break;
                    case "numFmt": {
                        String id = OfficeXml.attr(p, "numFmtId");
                        String code = OfficeXml.attr(p, "formatCode");
                        if (id != null && code != null) numFmts.put((int) Float.parseFloat(id), code);
                        break;
                    }
                    case "font":
                        if (section.equals("fonts")) {
                            curFont = new boolean[2];
                            curSize = 11f;
                            curColor = Color.BLACK;
                        }
                        break;
                    case "b": if (curFont != null) curFont[0] = OfficeXml.on(p); break;
                    case "i": if (curFont != null) curFont[1] = OfficeXml.on(p); break;
                    case "sz": if (curFont != null) curSize = OfficeXml.floatAttr(p, "val", 11f); break;
                    case "color":
                        if (curFont != null) {
                            int c = OfficeXml.color(OfficeXml.attr(p, "rgb"));
                            if (c != -1) curColor = c;
                        }
                        break;
                    case "fill":
                        curFill = 0;
                        solid = false;
                        break;
                    case "patternFill": solid = "solid".equals(OfficeXml.attr(p, "patternType")); break;
                    case "fgColor":
                        if (section.equals("fills") && solid) {
                            int c = OfficeXml.color(OfficeXml.attr(p, "rgb"));
                            if (c != -1 && c != 0xFFFFFFFF) curFill = c;
                        }
                        break;
                    case "border": if (section.equals("borders")) curBorder = 0; break;
                    case "left": case "right": case "top": case "bottom":
                        if (section.equals("borders")) {
                            String st = OfficeXml.attr(p, "style");
                            if (st != null && !st.isEmpty() && !st.equals("none")) {
                                curBorder |= n.equals("left") ? 1 : n.equals("top") ? 2 : n.equals("right") ? 4 : 8;
                            }
                        }
                        break;
                    case "xf":
                        if (section.equals("cellXfs")) {
                            xf = new CellStyle();
                            xf.numFmtId = (int) OfficeXml.floatAttr(p, "numFmtId", 0f);
                            xf.fmtCode = numFmts.get(xf.numFmtId);
                            int fid = (int) OfficeXml.floatAttr(p, "fontId", 0f);
                            if (fid >= 0 && fid < fonts.size()) {
                                xf.bold = fonts.get(fid)[0];
                                xf.italic = fonts.get(fid)[1];
                                xf.size = fontSize.get(fid);
                                xf.color = fontColor.get(fid);
                            }
                            int fillId = (int) OfficeXml.floatAttr(p, "fillId", 0f);
                            if (fillId >= 0 && fillId < fills.size()) xf.fill = fills.get(fillId);
                            int bid = (int) OfficeXml.floatAttr(p, "borderId", 0f);
                            if (bid >= 0 && bid < borders.size()) xf.borders = borders.get(bid);
                        }
                        break;
                    case "alignment":
                        if (xf != null) {
                            String h = OfficeXml.attr(p, "horizontal");
                            String v = OfficeXml.attr(p, "vertical");
                            if ("left".equals(h)) xf.hAlign = 1;
                            else if ("center".equals(h) || "centerContinuous".equals(h)) xf.hAlign = 2;
                            else if ("right".equals(h)) xf.hAlign = 3;
                            if ("center".equals(v)) xf.vAlign = 1;
                            else if ("top".equals(v)) xf.vAlign = 2;
                            String wrap = OfficeXml.attr(p, "wrapText");
                            xf.wrap = "1".equals(wrap) || "true".equals(wrap);
                        }
                        break;
                    default: break;
                }
            } else if (e == XmlPullParser.END_TAG) {
                String n = OfficeXml.local(p.getName());
                if (n.equals("font") && curFont != null) {
                    fonts.add(curFont);
                    fontSize.add(curSize);
                    fontColor.add(curColor);
                    curFont = null;
                } else if (n.equals("fill") && section.equals("fills")) {
                    fills.add(curFill);
                } else if (n.equals("border") && section.equals("borders")) {
                    borders.add(curBorder);
                } else if (n.equals("xf") && xf != null) {
                    wb.styles.add(xf);
                    xf = null;
                } else if (n.equals("cellXfs")) {
                    section = "";
                }
            }
        }
    }

    private static void parseSheet(byte[] data, Workbook wb, List<String> shared, SheetData sd)
            throws XmlPullParserException, IOException {
        XmlPullParser p = OfficeXml.parser(data);
        int row = -1;
        int col = -1;
        String type = null;
        int style = 0;
        StringBuilder val = new StringBuilder();
        boolean inV = false;
        boolean inIs = false;
        boolean inT = false;
        boolean inCell = false;
        int e;
        while ((e = p.next()) != XmlPullParser.END_DOCUMENT) {
            if (e == XmlPullParser.START_TAG) {
                String n = OfficeXml.local(p.getName());
                switch (n) {
                    case "sheetFormatPr": {
                        float h = OfficeXml.floatAttr(p, "defaultRowHeight", 15f);
                        sd.defRowH = h > 0 ? h : 15f;
                        float w = OfficeXml.floatAttr(p, "defaultColWidth", -1f);
                        if (w > 0) sd.defColW = (w * 7f + 5f) * 0.75f;
                        break;
                    }
                    case "col": {
                        int min = (int) OfficeXml.floatAttr(p, "min", 1f) - 1;
                        int max = (int) OfficeXml.floatAttr(p, "max", min + 1f) - 1;
                        float w = OfficeXml.floatAttr(p, "width", -1f);
                        String hidden = OfficeXml.attr(p, "hidden");
                        boolean hide = "1".equals(hidden) || "true".equals(hidden);
                        for (int i = Math.max(0, min); i <= Math.min(max, min + 1000); i++) {
                            if (hide) sd.colW.put(i, 0f);
                            else if (w >= 0) sd.colW.put(i, (w * 7f + 5f) * 0.75f);
                        }
                        break;
                    }
                    case "row": {
                        String r = OfficeXml.attr(p, "r");
                        row = r != null ? (int) Float.parseFloat(r) - 1 : row + 1;
                        col = -1;
                        float ht = OfficeXml.floatAttr(p, "ht", -1f);
                        String hidden = OfficeXml.attr(p, "hidden");
                        if ("1".equals(hidden) || "true".equals(hidden)) sd.rowH.put(row, 0f);
                        else if (ht > 0) sd.rowH.put(row, ht);
                        break;
                    }
                    case "c": {
                        String ref = OfficeXml.attr(p, "r");
                        int c = ref == null ? col + 1 : SheetMath.colIndex(ref);
                        if (ref != null) {
                            int rr = SheetMath.rowIndex(ref);
                            if (rr >= 0) row = rr;
                        }
                        col = c < 0 ? col + 1 : c;
                        type = OfficeXml.attr(p, "t");
                        String s = OfficeXml.attr(p, "s");
                        style = s == null ? 0 : (int) Float.parseFloat(s);
                        val.setLength(0);
                        inCell = true;
                        break;
                    }
                    case "v": inV = inCell; break;
                    case "is": inIs = inCell; break;
                    case "t": inT = inIs; break;
                    case "f": OfficeXml.skip(p); break;
                    case "mergeCell": {
                        String ref = OfficeXml.attr(p, "ref");
                        if (ref != null && ref.contains(":")) {
                            String[] parts = ref.split(":");
                            int r1 = SheetMath.rowIndex(parts[0]);
                            int c1 = SheetMath.colIndex(parts[0]);
                            int r2 = SheetMath.rowIndex(parts[1]);
                            int c2 = SheetMath.colIndex(parts[1]);
                            if (r1 >= 0 && c1 >= 0 && r2 >= r1 && c2 >= c1) sd.merges.add(new int[]{r1, c1, r2, c2});
                        }
                        break;
                    }
                    case "pageSetup": sd.landscape = "landscape".equals(OfficeXml.attr(p, "orientation")); break;
                    default: break;
                }
            } else if (e == XmlPullParser.TEXT) {
                if (inV || inT) val.append(p.getText());
            } else if (e == XmlPullParser.END_TAG) {
                String n = OfficeXml.local(p.getName());
                if (n.equals("v")) inV = false;
                else if (n.equals("t")) inT = false;
                else if (n.equals("is")) inIs = false;
                else if (n.equals("c") && inCell) {
                    inCell = false;
                    storeCell(wb, shared, sd, row, col, type, style, val.toString());
                }
            }
        }
    }

    private static void storeCell(Workbook wb, List<String> shared, SheetData sd, int row, int col,
                                  String type, int style, String raw) {
        if (row < 0 || col < 0 || col >= (1 << 20)) return;
        CellStyle st = style >= 0 && style < wb.styles.size() ? wb.styles.get(style) : wb.styles.get(0);
        Cell cell = new Cell();
        cell.style = Math.max(0, Math.min(style, wb.styles.size() - 1));
        String v = raw;
        if ("s".equals(type)) {
            try {
                int idx = Integer.parseInt(v.trim());
                cell.text = idx >= 0 && idx < shared.size() ? shared.get(idx) : "";
            } catch (NumberFormatException ex) {
                cell.text = "";
            }
        } else if ("str".equals(type) || "inlineStr".equals(type) || "e".equals(type)) {
            cell.text = v;
        } else if ("b".equals(type)) {
            cell.text = "1".equals(v.trim()) ? "TRUE" : "FALSE";
        } else if (!v.trim().isEmpty()) {
            try {
                double d = Double.parseDouble(v.trim());
                cell.text = SheetMath.format(d, st.fmtCode, st.numFmtId);
                cell.numeric = true;
            } catch (NumberFormatException ex) {
                cell.text = v;
            }
        }
        boolean decorated = st.borders != 0 || st.fill != 0;
        if (cell.text.isEmpty() && !decorated) return;
        sd.cells.put(key(row, col), cell);
        if (!cell.text.isEmpty() || decorated) {
            sd.maxRow = Math.max(sd.maxRow, row);
            sd.maxCol = Math.max(sd.maxCol, col);
        }
    }

    /** Comma, semicolon or tab separated text, shown as a tidy table with a bold header row. */
    public static Workbook parseCsv(String text, String name) throws IOException {
        List<String[]> rows = SheetMath.parseCsv(text, SheetMath.detectDelimiter(text));
        if (rows.isEmpty()) throw new IOException("This file is empty");
        Workbook wb = new Workbook();
        wb.styles.add(new CellStyle());
        CellStyle header = new CellStyle();
        header.bold = true;
        header.borders = 8;
        wb.styles.add(header);
        SheetData sd = new SheetData();
        sd.name = name;
        float[] widths = new float[256];
        TextPaint tp = new TextPaint();
        tp.setTextSize(11f);
        for (int r = 0; r < rows.size(); r++) {
            String[] cells = rows.get(r);
            for (int c = 0; c < cells.length && c < 256; c++) {
                String t = cells[c];
                if (t.isEmpty()) continue;
                Cell cell = new Cell();
                cell.text = t;
                cell.style = r == 0 ? 1 : 0;
                cell.numeric = r > 0 && looksNumeric(t);
                sd.cells.put(key(r, c), cell);
                sd.maxRow = Math.max(sd.maxRow, r);
                sd.maxCol = Math.max(sd.maxCol, c);
                if (r < 400) widths[c] = Math.max(widths[c], tp.measureText(t));
            }
        }
        for (int c = 0; c <= sd.maxCol && c < 256; c++) {
            sd.colW.put(c, Math.max(36f, Math.min(260f, widths[c] + 14f)));
        }
        if (sd.maxRow < 0) throw new IOException("This file is empty");
        wb.sheets.add(sd);
        return wb;
    }

    private static boolean looksNumeric(String s) {
        String t = s.trim().replace(",", "");
        if (t.isEmpty()) return false;
        try {
            Double.parseDouble(t.endsWith("%") ? t.substring(0, t.length() - 1) : t);
            return true;
        } catch (NumberFormatException e) {
            return false;
        }
    }

    // -------------------------------------------------------------- pagination

    /** Builds printable pages for every sheet. orientation: 0 auto, 1 portrait, 2 landscape. */
    public static List<Source> paginate(Workbook wb, Paper paper, int orientation) {
        List<Source> out = new ArrayList<>();
        float paperW = (float) (paper.widthMm / 25.4 * 72.0);
        float paperH = (float) (paper.heightMm / 25.4 * 72.0);
        Map<Integer, TextPaint> paints = new HashMap<>();
        for (SheetData sd : wb.sheets) {
            if (out.size() >= 400) break;
            paginateSheet(wb, sd, paperW, paperH, orientation, paints, out);
        }
        return out;
    }

    private static TextPaint paint(Workbook wb, int style, Map<Integer, TextPaint> cache) {
        TextPaint tp = cache.get(style);
        if (tp != null) return tp;
        CellStyle st = style >= 0 && style < wb.styles.size() ? wb.styles.get(style) : wb.styles.get(0);
        tp = new TextPaint(TextPaint.ANTI_ALIAS_FLAG | TextPaint.SUBPIXEL_TEXT_FLAG);
        tp.setTextSize(st.size);
        tp.setColor(st.color);
        int flags = (st.bold ? Typeface.BOLD : 0) | (st.italic ? Typeface.ITALIC : 0);
        tp.setTypeface(Typeface.create(Typeface.SANS_SERIF, flags));
        cache.put(style, tp);
        return tp;
    }

    private static void paginateSheet(Workbook wb, SheetData sd, float paperW, float paperH, int orientation,
                                      Map<Integer, TextPaint> paints, List<Source> out) {
        int cols = sd.maxCol + 1;
        int rows = sd.maxRow + 1;
        float[] cw = new float[cols];
        float total = 0f;
        for (int c = 0; c < cols; c++) {
            Float w = sd.colW.get(c);
            cw[c] = w != null ? w : sd.defColW;
            total += cw[c];
        }
        final float margin = 28f;
        boolean landscape;
        if (orientation == 2) landscape = true;
        else if (orientation == 1) landscape = false;
        else landscape = sd.landscape || total > (paperW - 2 * margin) * 1.15f;
        float pw = landscape ? paperH : paperW;
        float ph = landscape ? paperW : paperH;
        float contentW = pw - 2 * margin;
        float contentH = ph - 2 * margin - 14f;
        float scale = total > contentW ? Math.max(0.5f, contentW / total) : 1f;
        float vw = contentW / scale;
        float vh = contentH / scale;

        // merged cells
        Map<Long, int[]> mergeAt = new HashMap<>();
        Set<Long> covered = new HashSet<>();
        for (int[] m : sd.merges) {
            mergeAt.put(key(m[0], m[1]), m);
            for (int r = m[0]; r <= m[2] && r < rows; r++) {
                for (int c = m[1]; c <= m[3] && c < cols; c++) {
                    if (r != m[0] || c != m[1]) covered.add(key(r, c));
                }
            }
        }

        // wrapped text layouts and row heights
        Map<Long, StaticLayout> wraps = new HashMap<>();
        float[] rh = new float[rows];
        for (int r = 0; r < rows; r++) {
            Float explicit = sd.rowH.get(r);
            if (explicit != null) {
                rh[r] = explicit;
                continue;
            }
            float h = sd.defRowH;
            for (int c = 0; c < cols; c++) {
                Cell cell = sd.cells.get(key(r, c));
                if (cell == null || cell.text.isEmpty()) continue;
                CellStyle st = wb.styles.get(Math.max(0, Math.min(cell.style, wb.styles.size() - 1)));
                h = Math.max(h, st.size * 1.35f);
                if (st.wrap) {
                    float width = cw[c];
                    int[] m = mergeAt.get(key(r, c));
                    if (m != null) {
                        width = 0f;
                        for (int k = m[1]; k <= m[3] && k < cols; k++) width += cw[k];
                    }
                    if (width > 8f) {
                        StaticLayout lay = StaticLayout.Builder
                                .obtain(cell.text, 0, cell.text.length(), paint(wb, cell.style, paints), (int) (width - 4f))
                                .setAlignment(Layout.Alignment.ALIGN_NORMAL)
                                .setIncludePad(false)
                                .build();
                        wraps.put(key(r, c), lay);
                        if (m == null) h = Math.max(h, lay.getHeight() + 4f);
                    }
                }
            }
            rh[r] = h;
        }

        // column bands and row pages
        List<int[]> bands = new ArrayList<>();
        int start = 0;
        float acc = 0f;
        for (int c = 0; c < cols; c++) {
            if (acc + cw[c] > vw && c > start) {
                bands.add(new int[]{start, c});
                start = c;
                acc = 0f;
            }
            acc += cw[c];
        }
        bands.add(new int[]{start, cols});
        List<int[]> rowPages = new ArrayList<>();
        int rs = 0;
        acc = 0f;
        for (int r = 0; r < rows; r++) {
            if (acc + rh[r] > vh && r > rs) {
                rowPages.add(new int[]{rs, r});
                rs = r;
                acc = 0f;
            }
            acc += rh[r];
        }
        rowPages.add(new int[]{rs, rows});

        List<List<Sources.Op>> inners = new ArrayList<>();
        for (int[] band : bands) {
            for (int[] rp : rowPages) {
                if (out.size() + inners.size() >= 400) break;
                inners.add(buildPage(wb, sd, band, rp, cw, rh, mergeAt, covered, wraps, paints));
            }
        }
        int n = inners.size();
        for (int i = 0; i < n; i++) {
            List<Sources.Op> ops = new ArrayList<>();
            ops.add(new Sources.ScaleOp(inners.get(i), margin, margin, scale));
            TextPaint foot = new TextPaint(TextPaint.ANTI_ALIAS_FLAG);
            foot.setTextSize(8f);
            foot.setColor(Color.DKGRAY);
            foot.setTextAlign(android.graphics.Paint.Align.CENTER);
            String label = sd.name + (n > 1 ? "  \u00B7  page " + (i + 1) + " of " + n : "");
            ops.add(new Sources.StrOp(label, foot, pw / 2f, ph - margin / 2f, null));
            out.add(new Sources.Rich(pw, ph, ops));
        }
    }

    private static List<Sources.Op> buildPage(Workbook wb, SheetData sd, int[] band, int[] rp, float[] cw, float[] rh,
                                              Map<Long, int[]> mergeAt, Set<Long> covered,
                                              Map<Long, StaticLayout> wraps, Map<Integer, TextPaint> paints) {
        List<Sources.Op> fills = new ArrayList<>();
        List<Sources.Op> texts = new ArrayList<>();
        List<Sources.Op> lines = new ArrayList<>();
        float[] xs = new float[band[1] - band[0] + 1];
        for (int c = band[0]; c < band[1]; c++) xs[c - band[0] + 1] = xs[c - band[0]] + cw[c];
        float y = 0f;
        for (int r = rp[0]; r < rp[1]; r++) {
            float h = rh[r];
            if (h <= 0.01f) continue;
            for (int c = band[0]; c < band[1]; c++) {
                long k = key(r, c);
                if (covered.contains(k)) continue;
                Cell cell = sd.cells.get(k);
                if (cell == null) continue;
                float w = cw[c];
                if (w <= 0.01f) continue;
                float x = xs[c - band[0]];
                float areaW = w;
                float areaH = h;
                int[] m = mergeAt.get(k);
                if (m != null) {
                    areaW = 0f;
                    for (int cc = m[1]; cc <= m[3] && cc < band[1]; cc++) areaW += cw[cc];
                    areaH = 0f;
                    for (int rr = m[0]; rr <= m[2] && rr < rp[1]; rr++) areaH += rh[rr];
                }
                CellStyle st = wb.styles.get(Math.max(0, Math.min(cell.style, wb.styles.size() - 1)));
                if (st.fill != 0) fills.add(new Sources.RectOp(x, y, areaW, areaH, st.fill, true, 0f));
                if (!cell.text.isEmpty()) addText(wb, sd, cell, st, r, c, band, cw, x, y, areaW, areaH,
                        wraps.get(k), paints, texts);
                if ((st.borders & 1) != 0) lines.add(new Sources.LineOp(x, y, x, y + areaH, 0.6f));
                if ((st.borders & 2) != 0) lines.add(new Sources.LineOp(x, y, x + areaW, y, 0.6f));
                if ((st.borders & 4) != 0) lines.add(new Sources.LineOp(x + areaW, y, x + areaW, y + areaH, 0.6f));
                if ((st.borders & 8) != 0) lines.add(new Sources.LineOp(x, y + areaH, x + areaW, y + areaH, 0.6f));
            }
            y += h;
        }
        List<Sources.Op> all = new ArrayList<>(fills.size() + texts.size() + lines.size());
        all.addAll(fills);
        all.addAll(texts);
        all.addAll(lines);
        return all;
    }

    private static void addText(Workbook wb, SheetData sd, Cell cell, CellStyle st, int r, int c, int[] band,
                                float[] cw, float x, float y, float w, float h, StaticLayout wrapLayout,
                                Map<Integer, TextPaint> paints, List<Sources.Op> out) {
        TextPaint tp = paint(wb, cell.style, paints);
        int align = st.hAlign;
        if (align == 0) align = cell.numeric ? 3 : 1;
        if (wrapLayout != null) {
            RectF clip = new RectF(x, y, x + w, y + h);
            float ty = y + 1f;
            if (st.vAlign == 1) ty = y + Math.max(1f, (h - wrapLayout.getHeight()) / 2f);
            else if (st.vAlign == 0) ty = y + Math.max(1f, h - wrapLayout.getHeight() - 2f);
            out.add(new ClippedLayoutOp(wrapLayout, x + 2f, ty, clip));
            return;
        }
        String text = cell.text.replace('\n', ' ');
        float textW = tp.measureText(text);
        float clipRight = x + w;
        if (textW > w - 4f) {
            if (cell.numeric) {
                text = "###";
                textW = tp.measureText(text);
            } else if (align == 1) {
                int cc = c + 1;
                float room = w;
                while (textW > room - 4f && cc < band[1] && !sd.cells.containsKey(key(r, cc))) {
                    room += cw[cc];
                    cc++;
                }
                clipRight = x + room;
            }
        }
        float tx;
        TextPaint draw = new TextPaint(tp);
        if (align == 3) {
            tx = x + w - 2f - textW;
        } else if (align == 2) {
            tx = x + (w - textW) / 2f;
        } else {
            tx = x + 2f;
        }
        if (tx < x + 1f && align != 1) tx = x + 1f;
        float baseline;
        if (st.vAlign == 2) baseline = y - tp.ascent() + 1f;
        else if (st.vAlign == 1) baseline = y + h / 2f - (tp.ascent() + tp.descent()) / 2f;
        else baseline = y + h - 2f - tp.descent();
        out.add(new Sources.StrOp(text, draw, tx, baseline, new RectF(x, y, clipRight, y + h)));
    }

    /** A wrapped cell: draws a layout clipped to the cell rectangle. */
    private static final class ClippedLayoutOp implements Sources.Op {
        private final StaticLayout layout;
        private final float x;
        private final float y;
        private final RectF clip;

        ClippedLayoutOp(StaticLayout layout, float x, float y, RectF clip) {
            this.layout = layout;
            this.x = x;
            this.y = y;
            this.clip = clip;
        }

        @Override
        public void draw(android.graphics.Canvas c) {
            c.save();
            c.clipRect(clip);
            c.translate(x, y);
            layout.draw(c);
            c.restore();
        }
    }
}
