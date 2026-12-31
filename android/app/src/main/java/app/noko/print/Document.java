package app.noko.print;

import android.content.ContentResolver;
import android.database.Cursor;
import android.net.Uri;
import android.provider.OpenableColumns;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/** What the user chose to print. */
public final class Document {
    public enum Kind { PDF, IMAGES, TEXT, DOCX, SHEET, TEST, DARKNESS }

    public final Kind kind;
    public final String name;
    public final List<Uri> uris = new ArrayList<>();
    public final String text;
    /** Pages for PDFs, photos for image sets, 0 when unknown. */
    public final int count;
    /** Pre-laid-out pages for Word files. */
    public final List<Source> fixedPages;
    /** Parsed spreadsheet or CSV. */
    public final SheetRender.Workbook workbook;
    private final Map<String, List<Source>> sheetCache = new HashMap<>();

    public Document(Kind kind, String name, List<Uri> uris, String text, int count) {
        this(kind, name, uris, text, count, null, null);
    }

    private Document(Kind kind, String name, List<Uri> uris, String text, int count,
                     List<Source> fixedPages, SheetRender.Workbook workbook) {
        this.kind = kind;
        this.name = name;
        if (uris != null) this.uris.addAll(uris);
        this.text = text;
        this.count = count;
        this.fixedPages = fixedPages;
        this.workbook = workbook;
    }

    public static Document docx(String name, Uri uri, List<Source> pages) {
        List<Uri> u = new ArrayList<>();
        u.add(uri);
        return new Document(Kind.DOCX, name, u, null, pages.size(), pages, null);
    }

    public static Document sheet(String name, Uri uri, SheetRender.Workbook wb) {
        List<Uri> u = new ArrayList<>();
        u.add(uri);
        return new Document(Kind.SHEET, name, u, null, 0, null, wb);
    }

    /** Spreadsheet pages depend on the paper and orientation, so they are cached per combination. */
    public synchronized List<Source> sheetPages(Paper paper, int orientation) {
        String key = paper.ordinal() + ":" + orientation;
        List<Source> pages = sheetCache.get(key);
        if (pages == null) {
            pages = SheetRender.paginate(workbook, paper, orientation);
            sheetCache.clear();
            sheetCache.put(key, pages);
        }
        return pages;
    }

    public boolean isPhotoContent() { return kind == Kind.IMAGES; }

    public static String nameOf(ContentResolver cr, Uri uri) {
        try (Cursor cursor = cr.query(uri, null, null, null, null)) {
            if (cursor != null && cursor.moveToFirst()) {
                int idx = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME);
                if (idx >= 0) {
                    String n = cursor.getString(idx);
                    if (n != null && !n.isEmpty()) return n;
                }
            }
        } catch (RuntimeException ignored) {
            // fall through
        }
        String last = uri.getLastPathSegment();
        return last == null ? "Document" : last;
    }

    /** Returns null for unsupported types. */
    public static Kind detect(ContentResolver cr, Uri uri, String name) {
        String type = null;
        try {
            type = cr.getType(uri);
        } catch (RuntimeException ignored) {
            // use the name instead
        }
        String n = name == null ? "" : name.toLowerCase(Locale.ROOT);
        if ((type != null && type.equalsIgnoreCase("application/pdf")) || n.endsWith(".pdf")) return Kind.PDF;
        if ((type != null && type.startsWith("image/"))
                || n.endsWith(".jpg") || n.endsWith(".jpeg") || n.endsWith(".png")
                || n.endsWith(".webp") || n.endsWith(".bmp") || n.endsWith(".gif")) return Kind.IMAGES;
        if (isDocx(type, n)) return Kind.DOCX;
        if (isXlsx(type, n) || isCsv(type, n)) return Kind.SHEET;
        if ((type != null && type.startsWith("text/"))
                || n.endsWith(".txt") || n.endsWith(".log") || n.endsWith(".md")) return Kind.TEXT;
        return null;
    }

    public static boolean isDocx(String type, String lowerName) {
        return (type != null && type.contains("wordprocessingml")) || lowerName.endsWith(".docx");
    }

    public static boolean isXlsx(String type, String lowerName) {
        return (type != null && type.contains("spreadsheetml")) || lowerName.endsWith(".xlsx")
                || lowerName.endsWith(".xlsm");
    }

    public static boolean isCsv(String type, String lowerName) {
        return lowerName.endsWith(".csv") || lowerName.endsWith(".tsv")
                || (type != null && (type.contains("csv") || type.contains("tab-separated")));
    }

    /** Old binary Office formats can't be read; tell the user what to do instead. */
    public static String unsupportedHint(String name) {
        String n = name == null ? "" : name.toLowerCase(Locale.ROOT);
        if (n.endsWith(".doc") || n.endsWith(".xls") || n.endsWith(".ppt") || n.endsWith(".pptx")
                || n.endsWith(".odt") || n.endsWith(".ods")) {
            return "That Office format can't be read here. Save it as .docx or .xlsx, or export it to PDF, then open it again.";
        }
        return "That file type isn't supported. Choose a PDF, Word (.docx), Excel (.xlsx), CSV, text or picture file.";
    }
}
