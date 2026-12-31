package app.noko.print;

import android.util.Xml;

import org.xmlpull.v1.XmlPullParser;
import org.xmlpull.v1.XmlPullParserException;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.util.HashMap;
import java.util.Map;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;

/** Small helpers shared by the Word and Excel readers. */
final class OfficeXml {
    private OfficeXml() {}

    static String local(String name) {
        if (name == null) return "";
        int i = name.indexOf(':');
        return i >= 0 ? name.substring(i + 1) : name;
    }

    static String attr(XmlPullParser p, String name) {
        for (int i = 0; i < p.getAttributeCount(); i++) {
            if (name.equals(local(p.getAttributeName(i)))) return p.getAttributeValue(i);
        }
        return null;
    }

    static float floatAttr(XmlPullParser p, String name, float fallback) {
        String v = attr(p, name);
        if (v == null) return fallback;
        try {
            return Float.parseFloat(v.trim());
        } catch (NumberFormatException e) {
            return fallback;
        }
    }

    static boolean on(XmlPullParser p) {
        String v = attr(p, "val");
        return v == null || !(v.equals("0") || v.equals("false") || v.equals("off") || v.equals("none"));
    }

    /** Skips the current element (call while on its START_TAG). */
    static void skip(XmlPullParser p) throws XmlPullParserException, IOException {
        int depth = p.getDepth();
        while (true) {
            int e = p.next();
            if (e == XmlPullParser.END_DOCUMENT) return;
            if (e == XmlPullParser.END_TAG && p.getDepth() == depth) return;
        }
    }

    static XmlPullParser parser(byte[] data) throws XmlPullParserException {
        XmlPullParser p = Xml.newPullParser();
        p.setInput(new ByteArrayInputStream(data), "UTF-8");
        return p;
    }

    /** Parses #RRGGBB or RRGGBB (also AARRGGBB) into an opaque color, or -1 when not usable. */
    static int color(String hex) {
        if (hex == null) return -1;
        String h = hex.trim();
        if (h.startsWith("#")) h = h.substring(1);
        if (h.length() == 8) h = h.substring(2);
        if (h.length() != 6) return -1;
        try {
            return 0xFF000000 | Integer.parseInt(h, 16);
        } catch (NumberFormatException e) {
            return -1;
        }
    }

    static Map<String, byte[]> readZip(InputStream raw, long maxEntry, long maxTotal) throws IOException {
        Map<String, byte[]> out = new HashMap<>();
        long total = 0;
        byte[] buf = new byte[16384];
        try (ZipInputStream zip = new ZipInputStream(raw)) {
            ZipEntry entry;
            while ((entry = zip.getNextEntry()) != null) {
                if (entry.isDirectory()) continue;
                ByteArrayOutputStream bo = new ByteArrayOutputStream();
                long n = 0;
                boolean tooBig = false;
                int r;
                while ((r = zip.read(buf)) != -1) {
                    n += r;
                    if (n > maxEntry) tooBig = true;
                    if (!tooBig) bo.write(buf, 0, r);
                }
                if (tooBig) continue;
                total += n;
                if (total > maxTotal) {
                    throw new IOException("This file is too large to print from here. Export it to PDF first.");
                }
                out.put(entry.getName(), bo.toByteArray());
            }
        }
        return out;
    }

    /** Resolves a relationship target relative to a base folder inside the zip. */
    static String resolve(String baseFolder, String target) {
        if (target == null) return "";
        if (target.startsWith("/")) return target.substring(1);
        String path = baseFolder + target;
        String[] parts = path.split("/");
        java.util.ArrayList<String> stack = new java.util.ArrayList<>();
        for (String part : parts) {
            if (part.equals("..")) {
                if (!stack.isEmpty()) stack.remove(stack.size() - 1);
            } else if (!part.isEmpty() && !part.equals(".")) {
                stack.add(part);
            }
        }
        StringBuilder b = new StringBuilder();
        for (int i = 0; i < stack.size(); i++) {
            if (i > 0) b.append('/');
            b.append(stack.get(i));
        }
        return b.toString();
    }
}
