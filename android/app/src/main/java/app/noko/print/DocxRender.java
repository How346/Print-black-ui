package app.noko.print;

import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Color;
import android.graphics.Typeface;
import android.os.Build;
import android.text.Layout;
import android.text.Spannable;
import android.text.SpannableStringBuilder;
import android.text.Spanned;
import android.text.StaticLayout;
import android.text.TextPaint;
import android.text.style.ForegroundColorSpan;
import android.text.style.LeadingMarginSpan;
import android.text.style.RelativeSizeSpan;
import android.text.style.StrikethroughSpan;
import android.text.style.StyleSpan;
import android.text.style.SubscriptSpan;
import android.text.style.SuperscriptSpan;
import android.text.style.TabStopSpan;
import android.text.style.TypefaceSpan;
import android.text.style.UnderlineSpan;

import org.xmlpull.v1.XmlPullParser;
import org.xmlpull.v1.XmlPullParserException;

import java.io.IOException;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Lays out a .docx for printing: styles, fonts, bold/italic/underline, alignment, spacing,
 * bullet and numbered lists, tables with borders and shading, pictures and page breaks.
 * Headers, footers, text boxes and floating-image wrapping are not reproduced.
 */
public final class DocxRender {
    private DocxRender() {}

    public static List<Source> render(InputStream in) throws IOException {
        Map<String, byte[]> files = OfficeXml.readZip(in, 30L << 20, 100L << 20);
        if (files.get("word/document.xml") == null) {
            throw new IOException("This does not look like a .docx Word document");
        }
        try {
            return new Builder(files).build();
        } catch (XmlPullParserException e) {
            throw new IOException("Could not read that Word document");
        }
    }

    // ------------------------------------------------------------------ model

    private static final class RunProps {
        Boolean bold;
        Boolean italic;
        Boolean underline;
        Boolean strike;
        Boolean caps;
        float size = -1f;
        int color = -1;
        String font;
        int vert;
        String style;

        void overlay(RunProps o) {
            if (o == null) return;
            if (o.bold != null) bold = o.bold;
            if (o.italic != null) italic = o.italic;
            if (o.underline != null) underline = o.underline;
            if (o.strike != null) strike = o.strike;
            if (o.caps != null) caps = o.caps;
            if (o.size > 0) size = o.size;
            if (o.color != -1) color = o.color;
            if (o.font != null) font = o.font;
            if (o.vert != 0) vert = o.vert;
        }
    }

    private static final class ParaProps {
        String style;
        String jc;
        float before = -1f;
        float after = -1f;
        float line = -1f;
        String lineRule;
        float indLeft = -1f;
        float indRight = -1f;
        float indFirst = Float.NaN;
        boolean pageBreakBefore;
        int numId = -1;
        int ilvl;

        void overlay(ParaProps o) {
            if (o == null) return;
            if (o.jc != null) jc = o.jc;
            if (o.before >= 0) before = o.before;
            if (o.after >= 0) after = o.after;
            if (o.line >= 0) {
                line = o.line;
                lineRule = o.lineRule;
            }
            if (o.indLeft >= 0) indLeft = o.indLeft;
            if (o.indRight >= 0) indRight = o.indRight;
            if (!Float.isNaN(o.indFirst)) indFirst = o.indFirst;
            if (o.pageBreakBefore) pageBreakBefore = true;
            if (o.numId >= 0) {
                numId = o.numId;
                ilvl = o.ilvl;
            }
        }
    }

    private static final class StyleDef {
        String basedOn;
        final RunProps run = new RunProps();
        final ParaProps para = new ParaProps();
    }

    private static final class Level {
        String fmt = "decimal";
        String text = "";
        float left = -1f;
        float hanging = 0f;
    }

    private static final class Pic {
        Bitmap bmp;
        float w;
        float h;
    }

    private abstract static class Block {}

    private static final class Para extends Block {
        SpannableStringBuilder text = new SpannableStringBuilder();
        ParaProps props = new ParaProps();
        float baseSize = 11f;
        String label;
        float labelLeft = -1f;
        float labelHang = 0f;
        final List<Pic> pics = new ArrayList<>();
        boolean breakAfter;
    }

    private static final class Cell {
        final List<Para> paras = new ArrayList<>();
        int span = 1;
        boolean vContinue;
        int fill = -1;
    }

    private static final class Row {
        final List<Cell> cells = new ArrayList<>();
        float minHeight;
    }

    private static final class Table extends Block {
        final List<Row> rows = new ArrayList<>();
        final List<Float> grid = new ArrayList<>();
        boolean borders;
    }

    // ---------------------------------------------------------------- builder

    private static final class Builder {
        private final Map<String, byte[]> files;
        private final Map<String, StyleDef> styles = new HashMap<>();
        private final RunProps defRun = new RunProps();
        private final ParaProps defPara = new ParaProps();
        private final Map<Integer, Integer> numToAbstract = new HashMap<>();
        private final Map<Integer, Map<Integer, Level>> abstractLevels = new HashMap<>();
        private final Map<String, String> rels = new HashMap<>();
        private final Map<Integer, int[]> counters = new HashMap<>();

        private float pageW = 612f;
        private float pageH = 792f;
        private float mL = 72f;
        private float mR = 72f;
        private float mT = 72f;
        private float mB = 72f;
        private boolean sectionRead;
        private long imageBudget = 90_000_000L;

        // layout state
        private final List<Source> pages = new ArrayList<>();
        private List<Sources.Op> ops = new ArrayList<>();
        private float y;
        private float cw;

        Builder(Map<String, byte[]> files) {
            this.files = files;
        }

        List<Source> build() throws IOException, XmlPullParserException {
            defRun.size = 11f;
            try {
                if (files.get("word/styles.xml") != null) parseStyles(files.get("word/styles.xml"));
            } catch (XmlPullParserException | IOException ignored) {
                // fall back to plain defaults
            }
            try {
                if (files.get("word/numbering.xml") != null) parseNumbering(files.get("word/numbering.xml"));
            } catch (XmlPullParserException | IOException ignored) {
                // lists fall back to bullets
            }
            try {
                if (files.get("word/_rels/document.xml.rels") != null) parseRels(files.get("word/_rels/document.xml.rels"));
            } catch (XmlPullParserException | IOException ignored) {
                // pictures are skipped
            }
            List<Block> blocks = parseBody(files.get("word/document.xml"));
            layout(blocks);
            if (pages.isEmpty()) throw new IOException("This Word document is empty");
            return pages;
        }

        // -------------------------------------------------------- style tables

        private void parseStyles(byte[] data) throws XmlPullParserException, IOException {
            XmlPullParser p = OfficeXml.parser(data);
            boolean inDefaults = false;
            StyleDef cur = null;
            String curId = null;
            int e;
            while ((e = p.next()) != XmlPullParser.END_DOCUMENT) {
                if (e == XmlPullParser.START_TAG) {
                    String n = OfficeXml.local(p.getName());
                    if (n.equals("docDefaults")) {
                        inDefaults = true;
                    } else if (n.equals("style")) {
                        cur = new StyleDef();
                        curId = OfficeXml.attr(p, "styleId");
                    } else if (n.equals("basedOn") && cur != null) {
                        cur.basedOn = OfficeXml.attr(p, "val");
                    } else if (n.equals("pPr")) {
                        readPPr(p, cur != null ? cur.para : defPara);
                    } else if (n.equals("rPr")) {
                        readRPr(p, cur != null ? cur.run : defRun);
                    }
                } else if (e == XmlPullParser.END_TAG) {
                    String n = OfficeXml.local(p.getName());
                    if (n.equals("docDefaults")) {
                        inDefaults = false;
                    } else if (n.equals("style") && cur != null) {
                        if (curId != null) styles.put(curId, cur);
                        cur = null;
                    }
                }
            }
        }

        private void parseNumbering(byte[] data) throws XmlPullParserException, IOException {
            XmlPullParser p = OfficeXml.parser(data);
            int absId = -1;
            int numId = -1;
            Level lvl = null;
            int ilvl = 0;
            int e;
            while ((e = p.next()) != XmlPullParser.END_DOCUMENT) {
                if (e == XmlPullParser.START_TAG) {
                    String n = OfficeXml.local(p.getName());
                    if (n.equals("abstractNum")) {
                        absId = (int) OfficeXml.floatAttr(p, "abstractNumId", -1f);
                        abstractLevels.put(absId, new HashMap<Integer, Level>());
                    } else if (n.equals("lvl") && absId >= 0) {
                        ilvl = (int) OfficeXml.floatAttr(p, "ilvl", 0f);
                        lvl = new Level();
                        Map<Integer, Level> m = abstractLevels.get(absId);
                        if (m != null) m.put(ilvl, lvl);
                    } else if (n.equals("numFmt") && lvl != null) {
                        String v = OfficeXml.attr(p, "val");
                        if (v != null) lvl.fmt = v;
                    } else if (n.equals("lvlText") && lvl != null) {
                        String v = OfficeXml.attr(p, "val");
                        if (v != null) lvl.text = v;
                    } else if (n.equals("ind") && lvl != null) {
                        float left = OfficeXml.floatAttr(p, "left", OfficeXml.floatAttr(p, "start", -1f));
                        if (left >= 0) lvl.left = left / 20f;
                        lvl.hanging = OfficeXml.floatAttr(p, "hanging", 0f) / 20f;
                    } else if (n.equals("num")) {
                        numId = (int) OfficeXml.floatAttr(p, "numId", -1f);
                    } else if (n.equals("abstractNumId") && numId >= 0) {
                        numToAbstract.put(numId, (int) OfficeXml.floatAttr(p, "val", -1f));
                    }
                } else if (e == XmlPullParser.END_TAG) {
                    String n = OfficeXml.local(p.getName());
                    if (n.equals("lvl")) lvl = null;
                    else if (n.equals("abstractNum")) absId = -1;
                    else if (n.equals("num")) numId = -1;
                }
            }
        }

        private void parseRels(byte[] data) throws XmlPullParserException, IOException {
            XmlPullParser p = OfficeXml.parser(data);
            int e;
            while ((e = p.next()) != XmlPullParser.END_DOCUMENT) {
                if (e == XmlPullParser.START_TAG && OfficeXml.local(p.getName()).equals("Relationship")) {
                    String id = OfficeXml.attr(p, "Id");
                    String target = OfficeXml.attr(p, "Target");
                    if (id != null && target != null) rels.put(id, OfficeXml.resolve("word/", target));
                }
            }
        }

        // ------------------------------------------------------ property readers

        private void readRPr(XmlPullParser p, RunProps r) throws XmlPullParserException, IOException {
            int d = p.getDepth();
            while (true) {
                int e = p.next();
                if (e == XmlPullParser.END_DOCUMENT) return;
                if (e == XmlPullParser.END_TAG && p.getDepth() == d) return;
                if (e != XmlPullParser.START_TAG) continue;
                String n = OfficeXml.local(p.getName());
                switch (n) {
                    case "b": r.bold = OfficeXml.on(p); break;
                    case "i": r.italic = OfficeXml.on(p); break;
                    case "strike": r.strike = OfficeXml.on(p); break;
                    case "caps": r.caps = OfficeXml.on(p); break;
                    case "u": {
                        String v = OfficeXml.attr(p, "val");
                        r.underline = v == null || !v.equals("none");
                        break;
                    }
                    case "sz": {
                        float v = OfficeXml.floatAttr(p, "val", -1f);
                        if (v > 0) r.size = v / 2f;
                        break;
                    }
                    case "color": {
                        String v = OfficeXml.attr(p, "val");
                        if (v != null && !v.equals("auto")) r.color = OfficeXml.color(v);
                        break;
                    }
                    case "rFonts": {
                        String v = OfficeXml.attr(p, "ascii");
                        if (v == null) v = OfficeXml.attr(p, "hAnsi");
                        if (v != null) r.font = v;
                        break;
                    }
                    case "vertAlign": {
                        String v = OfficeXml.attr(p, "val");
                        if ("superscript".equals(v)) r.vert = 1;
                        else if ("subscript".equals(v)) r.vert = 2;
                        break;
                    }
                    case "rStyle": r.style = OfficeXml.attr(p, "val"); break;
                    default: break;
                }
            }
        }

        private void readPPr(XmlPullParser p, ParaProps pp) throws XmlPullParserException, IOException {
            int d = p.getDepth();
            while (true) {
                int e = p.next();
                if (e == XmlPullParser.END_DOCUMENT) return;
                if (e == XmlPullParser.END_TAG && p.getDepth() == d) return;
                if (e != XmlPullParser.START_TAG) continue;
                String n = OfficeXml.local(p.getName());
                switch (n) {
                    case "pStyle": pp.style = OfficeXml.attr(p, "val"); break;
                    case "jc": pp.jc = OfficeXml.attr(p, "val"); break;
                    case "pageBreakBefore": pp.pageBreakBefore = OfficeXml.on(p); break;
                    case "spacing": {
                        float b = OfficeXml.floatAttr(p, "before", -1f);
                        float a = OfficeXml.floatAttr(p, "after", -1f);
                        float l = OfficeXml.floatAttr(p, "line", -1f);
                        if (b >= 0) pp.before = b / 20f;
                        if (a >= 0) pp.after = a / 20f;
                        if (l >= 0) {
                            pp.line = l;
                            pp.lineRule = OfficeXml.attr(p, "lineRule");
                        }
                        break;
                    }
                    case "ind": {
                        float left = OfficeXml.floatAttr(p, "left", OfficeXml.floatAttr(p, "start", -1f));
                        float right = OfficeXml.floatAttr(p, "right", OfficeXml.floatAttr(p, "end", -1f));
                        float first = OfficeXml.floatAttr(p, "firstLine", Float.NaN);
                        float hang = OfficeXml.floatAttr(p, "hanging", Float.NaN);
                        if (left >= 0) pp.indLeft = left / 20f;
                        if (right >= 0) pp.indRight = right / 20f;
                        if (!Float.isNaN(hang)) pp.indFirst = -hang / 20f;
                        else if (!Float.isNaN(first)) pp.indFirst = first / 20f;
                        break;
                    }
                    case "numId": pp.numId = (int) OfficeXml.floatAttr(p, "val", -1f); break;
                    case "ilvl": pp.ilvl = (int) OfficeXml.floatAttr(p, "val", 0f); break;
                    case "rPr": OfficeXml.skip(p); break;
                    case "sectPr": readSect(p); break;
                    default: break;
                }
            }
        }

        private void readSect(XmlPullParser p) throws XmlPullParserException, IOException {
            int d = p.getDepth();
            while (true) {
                int e = p.next();
                if (e == XmlPullParser.END_DOCUMENT) return;
                if (e == XmlPullParser.END_TAG && p.getDepth() == d) return;
                if (e != XmlPullParser.START_TAG || sectionRead) continue;
                String n = OfficeXml.local(p.getName());
                if (n.equals("pgSz")) {
                    float w = OfficeXml.floatAttr(p, "w", -1f);
                    float h = OfficeXml.floatAttr(p, "h", -1f);
                    if (w > 0 && h > 0) {
                        pageW = w / 20f;
                        pageH = h / 20f;
                    }
                } else if (n.equals("pgMar")) {
                    mL = OfficeXml.floatAttr(p, "left", mL * 20f) / 20f;
                    mR = OfficeXml.floatAttr(p, "right", mR * 20f) / 20f;
                    mT = OfficeXml.floatAttr(p, "top", mT * 20f) / 20f;
                    mB = OfficeXml.floatAttr(p, "bottom", mB * 20f) / 20f;
                    sectionRead = true;
                }
            }
        }

        // ------------------------------------------------------ effective styles

        private ParaProps effPara(ParaProps direct) {
            ParaProps out = new ParaProps();
            out.overlay(defPara);
            List<StyleDef> chain = chain(direct.style != null ? direct.style : "Normal");
            for (StyleDef s : chain) out.overlay(s.para);
            out.overlay(direct);
            return out;
        }

        private RunProps effRun(String paraStyle, RunProps direct) {
            RunProps out = new RunProps();
            out.overlay(defRun);
            for (StyleDef s : chain(paraStyle != null ? paraStyle : "Normal")) out.overlay(s.run);
            if (direct != null) {
                if (direct.style != null) {
                    for (StyleDef s : chain(direct.style)) out.overlay(s.run);
                }
                out.overlay(direct);
            }
            return out;
        }

        /** Root style first, most specific last. */
        private List<StyleDef> chain(String id) {
            List<StyleDef> list = new ArrayList<>();
            String cur = id;
            int guard = 0;
            while (cur != null && guard++ < 8) {
                StyleDef s = styles.get(cur);
                if (s == null) break;
                list.add(0, s);
                cur = s.basedOn;
            }
            return list;
        }

        // ------------------------------------------------------------------ body

        private List<Block> parseBody(byte[] data) throws XmlPullParserException, IOException {
            List<Block> blocks = new ArrayList<>();
            XmlPullParser p = OfficeXml.parser(data);
            int e;
            while ((e = p.next()) != XmlPullParser.END_DOCUMENT) {
                if (e != XmlPullParser.START_TAG) continue;
                String n = OfficeXml.local(p.getName());
                if (n.equals("p")) {
                    blocks.add(parsePara(p));
                } else if (n.equals("tbl")) {
                    blocks.add(parseTable(p));
                } else if (n.equals("sectPr")) {
                    readSect(p);
                }
            }
            return blocks;
        }

        private Para parsePara(XmlPullParser p) throws XmlPullParserException, IOException {
            Para para = new Para();
            int d = p.getDepth();
            ParaProps direct = new ParaProps();
            ParaProps eff = null;
            while (true) {
                int e = p.next();
                if (e == XmlPullParser.END_DOCUMENT) break;
                if (e == XmlPullParser.END_TAG && p.getDepth() == d) break;
                if (e != XmlPullParser.START_TAG) continue;
                String n = OfficeXml.local(p.getName());
                if (n.equals("pPr")) {
                    readPPr(p, direct);
                    eff = null;
                } else if (n.equals("r")) {
                    if (eff == null) eff = prepare(para, direct);
                    parseRun(p, para, eff);
                } else if (n.equals("txbxContent") || n.equals("Fallback") || n.equals("del")) {
                    OfficeXml.skip(p);
                }
            }
            if (eff == null) eff = prepare(para, direct);
            return para;
        }

        private ParaProps prepare(Para para, ParaProps direct) {
            ParaProps eff = effPara(direct);
            para.props = eff;
            RunProps base = effRun(eff.style != null ? eff.style : direct.style, null);
            para.baseSize = base.size > 0 ? base.size : 11f;
            applyNumbering(para, eff);
            return eff;
        }

        private void applyNumbering(Para para, ParaProps eff) {
            if (eff.numId <= 0) return;
            Integer abs = numToAbstract.get(eff.numId);
            Level lvl = null;
            if (abs != null) {
                Map<Integer, Level> m = abstractLevels.get(abs);
                if (m != null) lvl = m.get(eff.ilvl);
            }
            if (lvl == null) {
                lvl = new Level();
                lvl.fmt = "bullet";
            }
            int[] c = counters.get(eff.numId);
            if (c == null) {
                c = new int[9];
                counters.put(eff.numId, c);
            }
            int idx = Math.max(0, Math.min(8, eff.ilvl));
            c[idx]++;
            for (int i = idx + 1; i < 9; i++) c[i] = 0;
            String label;
            if (lvl.fmt.equals("bullet")) {
                label = idx == 0 ? "\u2022" : "\u2013";
            } else if (lvl.fmt.equals("none")) {
                label = "";
            } else {
                String pattern = lvl.text == null || lvl.text.isEmpty() ? "%" + (idx + 1) + "." : lvl.text;
                label = pattern;
                for (int i = 0; i < 9; i++) {
                    label = label.replace("%" + (i + 1), numberText(c[i], levelFmt(abs, i)));
                }
            }
            para.label = label;
            para.labelLeft = lvl.left;
            para.labelHang = lvl.hanging;
        }

        private String levelFmt(Integer abs, int ilvl) {
            if (abs == null) return "decimal";
            Map<Integer, Level> m = abstractLevels.get(abs);
            Level l = m == null ? null : m.get(ilvl);
            return l == null ? "decimal" : l.fmt;
        }

        private static String numberText(int n, String fmt) {
            if (n <= 0) n = 1;
            switch (fmt) {
                case "lowerLetter": return String.valueOf((char) ('a' + (n - 1) % 26));
                case "upperLetter": return String.valueOf((char) ('A' + (n - 1) % 26));
                case "lowerRoman": return roman(n).toLowerCase(java.util.Locale.ROOT);
                case "upperRoman": return roman(n);
                default: return String.valueOf(n);
            }
        }

        private static String roman(int n) {
            int[] v = {1000, 900, 500, 400, 100, 90, 50, 40, 10, 9, 5, 4, 1};
            String[] s = {"M", "CM", "D", "CD", "C", "XC", "L", "XL", "X", "IX", "V", "IV", "I"};
            StringBuilder b = new StringBuilder();
            for (int i = 0; i < v.length && n > 0; i++) {
                while (n >= v[i]) {
                    b.append(s[i]);
                    n -= v[i];
                }
            }
            return b.toString();
        }

        private void parseRun(XmlPullParser p, Para para, ParaProps paraEff) throws XmlPullParserException, IOException {
            int d = p.getDepth();
            RunProps direct = new RunProps();
            StringBuilder text = new StringBuilder();
            while (true) {
                int e = p.next();
                if (e == XmlPullParser.END_DOCUMENT) break;
                if (e == XmlPullParser.END_TAG && p.getDepth() == d) break;
                if (e != XmlPullParser.START_TAG) continue;
                String n = OfficeXml.local(p.getName());
                switch (n) {
                    case "rPr": readRPr(p, direct); break;
                    case "t": text.append(readText(p)); break;
                    case "tab": text.append('\t'); break;
                    case "br": {
                        String type = OfficeXml.attr(p, "type");
                        if ("page".equals(type)) para.breakAfter = true;
                        else text.append('\n');
                        break;
                    }
                    case "cr": text.append('\n'); break;
                    case "drawing":
                    case "pict": readPicture(p, para); break;
                    case "txbxContent": OfficeXml.skip(p); break;
                    default: break;
                }
            }
            if (text.length() == 0) return;
            RunProps eff = effRun(paraEff.style, direct);
            String value = text.toString();
            if (Boolean.TRUE.equals(eff.caps)) value = value.toUpperCase(java.util.Locale.ROOT);
            int start = para.text.length();
            para.text.append(value);
            int end = para.text.length();
            int flags = Spanned.SPAN_EXCLUSIVE_EXCLUSIVE;
            boolean bold = Boolean.TRUE.equals(eff.bold);
            boolean italic = Boolean.TRUE.equals(eff.italic);
            if (bold && italic) para.text.setSpan(new StyleSpan(Typeface.BOLD_ITALIC), start, end, flags);
            else if (bold) para.text.setSpan(new StyleSpan(Typeface.BOLD), start, end, flags);
            else if (italic) para.text.setSpan(new StyleSpan(Typeface.ITALIC), start, end, flags);
            if (Boolean.TRUE.equals(eff.underline)) para.text.setSpan(new UnderlineSpan(), start, end, flags);
            if (Boolean.TRUE.equals(eff.strike)) para.text.setSpan(new StrikethroughSpan(), start, end, flags);
            if (eff.color != -1) para.text.setSpan(new ForegroundColorSpan(eff.color), start, end, flags);
            if (eff.font != null) {
                String family = family(eff.font);
                if (family != null) para.text.setSpan(new TypefaceSpan(family), start, end, flags);
            }
            float size = eff.size > 0 ? eff.size : para.baseSize;
            if (eff.vert == 1) {
                para.text.setSpan(new SuperscriptSpan(), start, end, flags);
                size *= 0.7f;
            } else if (eff.vert == 2) {
                para.text.setSpan(new SubscriptSpan(), start, end, flags);
                size *= 0.7f;
            }
            if (Math.abs(size - para.baseSize) > 0.05f) {
                para.text.setSpan(new RelativeSizeSpan(size / para.baseSize), start, end, flags);
            }
        }

        private static String family(String font) {
            String f = font.toLowerCase(java.util.Locale.ROOT);
            if (f.contains("courier") || f.contains("consolas") || f.contains("mono") || f.contains("lucida console")) {
                return "monospace";
            }
            if (f.contains("times") || f.contains("cambria") || f.contains("georgia") || f.contains("garamond")
                    || f.contains("serif") && !f.contains("sans") || f.contains("book") || f.contains("palatino")) {
                return "serif";
            }
            return null;
        }

        private String readText(XmlPullParser p) throws XmlPullParserException, IOException {
            StringBuilder b = new StringBuilder();
            int d = p.getDepth();
            while (true) {
                int e = p.next();
                if (e == XmlPullParser.END_DOCUMENT) break;
                if (e == XmlPullParser.END_TAG && p.getDepth() == d) break;
                if (e == XmlPullParser.TEXT) b.append(p.getText());
            }
            return b.toString();
        }

        private void readPicture(XmlPullParser p, Para para) throws XmlPullParserException, IOException {
            int d = p.getDepth();
            float cx = -1f;
            float cy = -1f;
            String embed = null;
            while (true) {
                int e = p.next();
                if (e == XmlPullParser.END_DOCUMENT) break;
                if (e == XmlPullParser.END_TAG && p.getDepth() == d) break;
                if (e != XmlPullParser.START_TAG) continue;
                String n = OfficeXml.local(p.getName());
                if (n.equals("extent") && cx < 0) {
                    cx = OfficeXml.floatAttr(p, "cx", -1f);
                    cy = OfficeXml.floatAttr(p, "cy", -1f);
                } else if (n.equals("blip") && embed == null) {
                    embed = OfficeXml.attr(p, "embed");
                } else if (n.equals("imagedata") && embed == null) {
                    embed = OfficeXml.attr(p, "id");
                }
            }
            if (embed == null) return;
            String path = rels.get(embed);
            byte[] data = path == null ? null : files.get(path);
            if (data == null) return;
            Pic pic = new Pic();
            BitmapFactory.Options bounds = new BitmapFactory.Options();
            bounds.inJustDecodeBounds = true;
            BitmapFactory.decodeByteArray(data, 0, data.length, bounds);
            if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return;
            float w = cx > 0 ? cx / 12700f : bounds.outWidth * 0.75f;
            float h = cy > 0 ? cy / 12700f : bounds.outHeight * 0.75f;
            int sample = 1;
            while (bounds.outWidth / sample > 1600 || bounds.outHeight / sample > 1600) sample *= 2;
            long cost = (long) (bounds.outWidth / sample) * (bounds.outHeight / sample) * 4L;
            if (cost > imageBudget) return;
            BitmapFactory.Options opts = new BitmapFactory.Options();
            opts.inSampleSize = sample;
            pic.bmp = BitmapFactory.decodeByteArray(data, 0, data.length, opts);
            if (pic.bmp == null) return;
            imageBudget -= cost;
            pic.w = w;
            pic.h = h;
            para.pics.add(pic);
        }

        // ---------------------------------------------------------------- tables

        private Table parseTable(XmlPullParser p) throws XmlPullParserException, IOException {
            Table t = new Table();
            int d = p.getDepth();
            while (true) {
                int e = p.next();
                if (e == XmlPullParser.END_DOCUMENT) break;
                if (e == XmlPullParser.END_TAG && p.getDepth() == d) break;
                if (e != XmlPullParser.START_TAG) continue;
                String n = OfficeXml.local(p.getName());
                if (n.equals("tblPr")) {
                    readTblPr(p, t);
                } else if (n.equals("gridCol")) {
                    float w = OfficeXml.floatAttr(p, "w", 0f);
                    t.grid.add(w / 20f);
                } else if (n.equals("tr")) {
                    t.rows.add(parseRow(p));
                }
            }
            return t;
        }

        private void readTblPr(XmlPullParser p, Table t) throws XmlPullParserException, IOException {
            int d = p.getDepth();
            boolean inBorders = false;
            while (true) {
                int e = p.next();
                if (e == XmlPullParser.END_DOCUMENT) return;
                if (e == XmlPullParser.END_TAG && p.getDepth() == d) return;
                if (e == XmlPullParser.END_TAG && OfficeXml.local(p.getName()).equals("tblBorders")) inBorders = false;
                if (e != XmlPullParser.START_TAG) continue;
                String n = OfficeXml.local(p.getName());
                if (n.equals("tblStyle")) {
                    String id = OfficeXml.attr(p, "val");
                    if (id != null && id.toLowerCase(java.util.Locale.ROOT).contains("grid")) t.borders = true;
                } else if (n.equals("tblBorders")) {
                    inBorders = true;
                } else if (inBorders) {
                    String v = OfficeXml.attr(p, "val");
                    if (v != null && !v.equals("nil") && !v.equals("none")) t.borders = true;
                }
            }
        }

        private Row parseRow(XmlPullParser p) throws XmlPullParserException, IOException {
            Row row = new Row();
            int d = p.getDepth();
            while (true) {
                int e = p.next();
                if (e == XmlPullParser.END_DOCUMENT) break;
                if (e == XmlPullParser.END_TAG && p.getDepth() == d) break;
                if (e != XmlPullParser.START_TAG) continue;
                String n = OfficeXml.local(p.getName());
                if (n.equals("trHeight")) {
                    row.minHeight = OfficeXml.floatAttr(p, "val", 0f) / 20f;
                } else if (n.equals("tc")) {
                    row.cells.add(parseCell(p));
                }
            }
            return row;
        }

        private Cell parseCell(XmlPullParser p) throws XmlPullParserException, IOException {
            Cell cell = new Cell();
            int d = p.getDepth();
            while (true) {
                int e = p.next();
                if (e == XmlPullParser.END_DOCUMENT) break;
                if (e == XmlPullParser.END_TAG && p.getDepth() == d) break;
                if (e != XmlPullParser.START_TAG) continue;
                String n = OfficeXml.local(p.getName());
                if (n.equals("tcPr")) {
                    readTcPr(p, cell);
                } else if (n.equals("p")) {
                    cell.paras.add(parsePara(p));
                } else if (n.equals("tbl")) {
                    flatten(parseTable(p), cell);
                }
            }
            return cell;
        }

        private void readTcPr(XmlPullParser p, Cell cell) throws XmlPullParserException, IOException {
            int d = p.getDepth();
            while (true) {
                int e = p.next();
                if (e == XmlPullParser.END_DOCUMENT) return;
                if (e == XmlPullParser.END_TAG && p.getDepth() == d) return;
                if (e != XmlPullParser.START_TAG) continue;
                String n = OfficeXml.local(p.getName());
                if (n.equals("gridSpan")) {
                    cell.span = Math.max(1, (int) OfficeXml.floatAttr(p, "val", 1f));
                } else if (n.equals("vMerge")) {
                    String v = OfficeXml.attr(p, "val");
                    cell.vContinue = v == null || v.equals("continue");
                } else if (n.equals("shd")) {
                    String fill = OfficeXml.attr(p, "fill");
                    if (fill != null && !fill.equals("auto")) cell.fill = OfficeXml.color(fill);
                }
            }
        }

        /** Nested tables are printed as tab-separated lines inside the parent cell. */
        private void flatten(Table nested, Cell into) {
            for (Row r : nested.rows) {
                Para para = new Para();
                para.props = effPara(new ParaProps());
                para.baseSize = 10f;
                StringBuilder b = new StringBuilder();
                for (Cell c : r.cells) {
                    if (b.length() > 0) b.append("    ");
                    for (Para cp : c.paras) b.append(cp.text);
                }
                para.text.append(b);
                into.paras.add(para);
            }
        }

        // ---------------------------------------------------------------- layout

        private void layout(List<Block> blocks) {
            cw = Math.max(100f, pageW - mL - mR);
            y = mT;
            ops = new ArrayList<>();
            for (Block b : blocks) {
                if (b instanceof Para) placePara((Para) b);
                else if (b instanceof Table) placeTable((Table) b);
            }
            if (!ops.isEmpty() || pages.isEmpty()) flushPage();
        }

        private void flushPage() {
            pages.add(new Sources.Rich(pageW, pageH, ops));
            ops = new ArrayList<>();
            y = mT;
        }

        private float bottom() {
            return pageH - mB;
        }

        private StaticLayout buildLayout(Para para, float width) {
            SpannableStringBuilder sb = new SpannableStringBuilder();
            if (para.label != null && !para.label.isEmpty()) sb.append(para.label).append('\t');
            sb.append(para.text);
            if (sb.length() == 0) return null;
            ParaProps e = para.props;
            float left = e.indLeft >= 0 ? e.indLeft : (para.label != null && para.labelLeft >= 0 ? para.labelLeft : 0f);
            float first = left;
            if (!Float.isNaN(e.indFirst)) first = left + e.indFirst;
            else if (para.label != null) first = left - (para.labelHang > 0 ? para.labelHang : 18f);
            if (para.label != null && left <= 0) left = 18f;
            if (first < 0) first = 0f;
            float inner = Math.max(30f, width - Math.max(0f, e.indRight));
            if (left > 0 || first > 0) {
                sb.setSpan(new LeadingMarginSpan.Standard(Math.round(first), Math.round(left)), 0, sb.length(),
                        Spanned.SPAN_PARAGRAPH);
            }
            if (para.label != null && left > 0) {
                sb.setSpan(new TabStopSpan.Standard(Math.round(left)), 0, sb.length(), Spanned.SPAN_PARAGRAPH);
            }
            for (int x = 36; x < inner; x += 36) {
                if (x > left) sb.setSpan(new TabStopSpan.Standard(x), 0, sb.length(), Spanned.SPAN_PARAGRAPH);
            }
            TextPaint tp = Sources.textPaint(para.baseSize);
            Layout.Alignment align = Layout.Alignment.ALIGN_NORMAL;
            boolean justify = false;
            if ("center".equals(e.jc)) align = Layout.Alignment.ALIGN_CENTER;
            else if ("right".equals(e.jc) || "end".equals(e.jc)) align = Layout.Alignment.ALIGN_OPPOSITE;
            else if ("both".equals(e.jc) || "distribute".equals(e.jc)) justify = true;
            float mult = lineMultiplier(e, para.baseSize);
            StaticLayout.Builder b = StaticLayout.Builder.obtain(sb, 0, sb.length(), tp, Math.max(20, (int) inner))
                    .setAlignment(align)
                    .setLineSpacing(0f, mult)
                    .setIncludePad(false);
            if (justify && Build.VERSION.SDK_INT >= 26) {
                b.setJustificationMode(Layout.JUSTIFICATION_MODE_INTER_WORD);
            }
            return b.build();
        }

        private static float lineMultiplier(ParaProps e, float size) {
            if (e.line < 0) return 1.15f;
            if (e.lineRule == null || e.lineRule.equals("auto")) {
                return Math.max(0.8f, Math.min(3f, e.line / 240f));
            }
            float pts = e.line / 20f;
            return Math.max(0.8f, Math.min(3f, pts / (size * 1.17f)));
        }

        private void placePara(Para para) {
            ParaProps e = para.props;
            if (e.pageBreakBefore && y > mT + 1f) flushPage();
            float before = e.before >= 0 ? e.before : 0f;
            float after = e.after >= 0 ? e.after : 0f;
            if (y > mT) y += before;
            for (Pic pic : para.pics) {
                float w = pic.w;
                float h = pic.h;
                if (w > cw) {
                    h *= cw / w;
                    w = cw;
                }
                float maxH = bottom() - mT;
                if (h > maxH) {
                    w *= maxH / h;
                    h = maxH;
                }
                if (y + h > bottom() && y > mT + 1f) flushPage();
                float x = mL;
                if ("center".equals(e.jc)) x = mL + (cw - w) / 2f;
                else if ("right".equals(e.jc)) x = mL + cw - w;
                ops.add(new Sources.ImgOp(pic.bmp, x, y, w, h));
                y += h + 3f;
            }
            StaticLayout lay = buildLayout(para, cw);
            if (lay == null) {
                if (para.pics.isEmpty()) y += para.baseSize * 1.2f * lineMultiplier(e, para.baseSize);
            } else {
                int lines = lay.getLineCount();
                int start = 0;
                while (start < lines) {
                    float top = lay.getLineTop(start);
                    float avail = bottom() - y;
                    int end = start;
                    while (end < lines && lay.getLineBottom(end) - top <= avail) end++;
                    if (end == start) {
                        if (y > mT + 1f) {
                            flushPage();
                            continue;
                        }
                        end = start + 1;
                    }
                    ops.add(new Sources.LayoutOp(lay, mL, y, start, end));
                    y += lay.getLineBottom(end - 1) - top;
                    start = end;
                    if (start < lines) flushPage();
                }
            }
            y += after;
            if (para.breakAfter) flushPage();
        }

        private void placeTable(Table t) {
            int cols = t.grid.size();
            for (Row r : t.rows) {
                int c = 0;
                for (Cell cell : r.cells) c += cell.span;
                cols = Math.max(cols, c);
            }
            if (cols == 0) return;
            float[] width = new float[cols];
            float total = 0f;
            for (int i = 0; i < cols; i++) {
                width[i] = i < t.grid.size() && t.grid.get(i) > 0 ? t.grid.get(i) : 0f;
                total += width[i];
            }
            if (total <= 0f) {
                for (int i = 0; i < cols; i++) width[i] = cw / cols;
                total = cw;
            }
            float scale = total > cw ? cw / total : 1f;
            for (int i = 0; i < cols; i++) width[i] *= scale;
            final float padX = 4f;
            final float padY = 2.5f;
            for (Row r : t.rows) {
                int col = 0;
                float rowH = Math.max(r.minHeight, 0f);
                List<StaticLayout> layouts = new ArrayList<>();
                List<float[]> boxes = new ArrayList<>();
                List<Cell> used = new ArrayList<>();
                float x = mL;
                // measure
                for (Cell cell : r.cells) {
                    float w = 0f;
                    for (int k = 0; k < cell.span && col + k < cols; k++) w += width[col + k];
                    float cellX = x;
                    x += w;
                    col += cell.span;
                    if (w <= 0f) continue;
                    float h = padY * 2f;
                    if (!cell.vContinue) {
                        for (Para para : cell.paras) {
                            StaticLayout lay = buildLayout(para, Math.max(20f, w - padX * 2f));
                            layouts.add(lay);
                            if (lay == null) h += para.baseSize * 1.2f;
                            else h += lay.getHeight();
                            float after = para.props.after >= 0 ? Math.min(para.props.after, 4f) : 0f;
                            h += after;
                        }
                    }
                    rowH = Math.max(rowH, h);
                    boxes.add(new float[]{cellX, w});
                    used.add(cell);
                }
                rowH = Math.max(rowH, 14f);
                if (y + rowH > bottom() && y > mT + 1f) flushPage();
                int li = 0;
                for (int i = 0; i < used.size(); i++) {
                    Cell cell = used.get(i);
                    float cx = boxes.get(i)[0];
                    float w = boxes.get(i)[1];
                    if (cell.fill != -1 && cell.fill != 0xFFFFFFFF) {
                        ops.add(new Sources.RectOp(cx, y, w, rowH, cell.fill, true, 0f));
                    }
                    if (!cell.vContinue) {
                        float ty = y + padY;
                        for (Para para : cell.paras) {
                            StaticLayout lay = layouts.get(li++);
                            if (lay != null) {
                                ops.add(new Sources.LayoutOp(lay, cx + padX, ty, 0, lay.getLineCount()));
                                ty += lay.getHeight();
                            } else {
                                ty += para.baseSize * 1.2f;
                            }
                            ty += para.props.after >= 0 ? Math.min(para.props.after, 4f) : 0f;
                        }
                    }
                    if (t.borders) ops.add(new Sources.RectOp(cx, y, w, rowH, Color.BLACK, false, 0.6f));
                }
                y += rowH;
            }
            y += 6f;
        }
    }
}
