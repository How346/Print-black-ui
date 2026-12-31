package app.noko.print;

import java.math.BigDecimal;
import java.math.MathContext;
import java.math.RoundingMode;
import java.text.DecimalFormat;
import java.text.DecimalFormatSymbols;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.Locale;
import java.util.TimeZone;

/** Pure helpers for spreadsheets: cell references, Excel number formats, dates, CSV. */
final class SheetMath {
    private SheetMath() {}

    /** "BC12" -> 54 (zero based column), or -1. */
    static int colIndex(String ref) {
        int n = 0;
        int i = 0;
        while (i < ref.length() && Character.isLetter(ref.charAt(i))) {
            n = n * 26 + (Character.toUpperCase(ref.charAt(i)) - 'A' + 1);
            i++;
        }
        return i == 0 ? -1 : n - 1;
    }

    /** "BC12" -> 11 (zero based row), or -1. */
    static int rowIndex(String ref) {
        int i = 0;
        while (i < ref.length() && Character.isLetter(ref.charAt(i))) i++;
        if (i >= ref.length()) return -1;
        try {
            return Integer.parseInt(ref.substring(i).trim()) - 1;
        } catch (NumberFormatException e) {
            return -1;
        }
    }

    static String general(double v) {
        if (Double.isNaN(v) || Double.isInfinite(v)) return "#NUM!";
        if (v == Math.rint(v) && Math.abs(v) < 1e15) return Long.toString((long) v);
        double a = Math.abs(v);
        if (a >= 1e11 || (a != 0 && a < 1e-4)) {
            DecimalFormat sci = new DecimalFormat("0.#####E0", DecimalFormatSymbols.getInstance(Locale.US));
            return sci.format(v);
        }
        BigDecimal bd = new BigDecimal(v).round(new MathContext(10));
        return bd.stripTrailingZeros().toPlainString();
    }

    static String builtin(int id) {
        switch (id) {
            case 1: return "0";
            case 2: return "0.00";
            case 3: return "#,##0";
            case 4: return "#,##0.00";
            case 9: return "0%";
            case 10: return "0.00%";
            case 14: return "m/d/yyyy";
            case 15: return "d-mmm-yy";
            case 16: return "d-mmm";
            case 17: return "mmm-yy";
            case 18: return "h:mm AM/PM";
            case 19: return "h:mm:ss AM/PM";
            case 20: return "h:mm";
            case 21: return "h:mm:ss";
            case 22: return "m/d/yyyy h:mm";
            case 37:
            case 38: return "#,##0";
            case 39:
            case 40: return "#,##0.00";
            case 41:
            case 42: return "#,##0";
            case 43:
            case 44: return "#,##0.00";
            case 45: return "mm:ss";
            case 46: return "h:mm:ss";
            default: return null;
        }
    }

    /** Removes quoted text, [..] blocks and layout characters, keeping the format letters. */
    private static String clean(String code) {
        StringBuilder b = new StringBuilder();
        boolean quote = false;
        boolean bracket = false;
        for (int i = 0; i < code.length(); i++) {
            char c = code.charAt(i);
            if (c == '"') {
                quote = !quote;
            } else if (quote) {
                continue;
            } else if (c == '[') {
                bracket = true;
            } else if (c == ']') {
                bracket = false;
            } else if (bracket) {
                continue;
            } else if (c == '\\' || c == '_' || c == '*') {
                i++;
            } else {
                b.append(c);
            }
        }
        return b.toString();
    }

    static boolean isDateCode(String code) {
        if (code == null) return false;
        String c = clean(code).toLowerCase(Locale.ROOT);
        if (c.contains("general")) return false;
        for (int i = 0; i < c.length(); i++) {
            char ch = c.charAt(i);
            if (ch == 'y' || ch == 'd' || ch == 'h' || ch == 's' || ch == 'm') return true;
        }
        return false;
    }

    static String format(double v, String code, int builtinId) {
        String raw = code != null ? code : builtin(builtinId);
        if (raw == null || raw.trim().equalsIgnoreCase("general") || raw.trim().equals("@")) return general(v);
        String[] sections = raw.split(";");
        String section = sections[0];
        boolean negative = v < 0;
        boolean parens = false;
        if (negative && sections.length >= 2) {
            section = sections[1];
            parens = section.contains("(");
        } else if (v == 0 && sections.length >= 3) {
            section = sections[2];
        }
        if (isDateCode(section)) return excelDate(v, section);
        String c = clean(section);
        double value = Math.abs(v);
        boolean percent = c.contains("%");
        if (percent) value *= 100.0;
        if (c.contains("E+") || c.contains("e+") || c.contains("?/?") || c.contains("#/#")) return general(v);
        int dot = c.indexOf('.');
        StringBuilder decimals = new StringBuilder();
        if (dot >= 0) {
            for (int i = dot + 1; i < c.length(); i++) {
                char ch = c.charAt(i);
                if (ch == '0') decimals.append('0');
                else if (ch == '#' || ch == '?') decimals.append('#');
                else break;
            }
        }
        boolean thousands = c.contains("#,#") || c.contains("0,0") || c.contains("#,0");
        String pattern = (thousands ? "#,##0" : "0") + (decimals.length() > 0 ? "." + decimals : "");
        DecimalFormat df = new DecimalFormat(pattern, DecimalFormatSymbols.getInstance(Locale.US));
        df.setRoundingMode(RoundingMode.HALF_UP);
        String num = df.format(value);
        String prefix = "";
        if (section.contains("$")) prefix = "$";
        else if (section.contains("\u20AC")) prefix = "\u20AC";
        else if (section.contains("\u00A3")) prefix = "\u00A3";
        else if (section.contains("\u00A5")) prefix = "\u00A5";
        String out = prefix + num + (percent ? "%" : "");
        if (negative) out = parens ? "(" + out + ")" : "-" + out;
        return out;
    }

    static String excelDate(double serial, String code) {
        if (Double.isNaN(serial) || Math.abs(serial) > 2958465) return general(serial);
        long millis = Math.round((serial - 25569.0) * 86400000.0);
        String c = clean(code);
        String lower = c.toLowerCase(Locale.ROOT);
        boolean ampm = lower.contains("am/pm") || lower.contains("a/p");
        StringBuilder out = new StringBuilder();
        int i = 0;
        while (i < c.length()) {
            char ch = Character.toLowerCase(c.charAt(i));
            int j = i;
            while (j < c.length() && Character.toLowerCase(c.charAt(j)) == ch) j++;
            int run = j - i;
            if (lower.startsWith("am/pm", i)) {
                out.append('a');
                i += 5;
                continue;
            }
            if (lower.startsWith("a/p", i)) {
                out.append('a');
                i += 3;
                continue;
            }
            switch (ch) {
                case 'y':
                    out.append(run <= 2 ? "yy" : "yyyy");
                    break;
                case 'd':
                    out.append(run == 1 ? "d" : run == 2 ? "dd" : run == 3 ? "EEE" : "EEEE");
                    break;
                case 'm': {
                    boolean minute = minuteContext(lower, i, j);
                    if (minute) out.append(run == 1 ? "m" : "mm");
                    else out.append(run == 1 ? "M" : run == 2 ? "MM" : run == 3 ? "MMM" : "MMMM");
                    break;
                }
                case 'h':
                    out.append(ampm ? (run == 1 ? "h" : "hh") : (run == 1 ? "H" : "HH"));
                    break;
                case 's':
                    out.append(run == 1 ? "s" : "ss");
                    break;
                case '/':
                case '-':
                case ':':
                case '.':
                case ',':
                case ' ':
                    for (int k = 0; k < run; k++) out.append(ch);
                    break;
                default:
                    break;
            }
            i = j;
        }
        String pattern = out.toString().trim();
        if (pattern.isEmpty()) pattern = "yyyy-MM-dd";
        try {
            SimpleDateFormat sdf = new SimpleDateFormat(pattern, Locale.US);
            sdf.setTimeZone(TimeZone.getTimeZone("UTC"));
            return sdf.format(new Date(millis));
        } catch (IllegalArgumentException e) {
            SimpleDateFormat sdf = new SimpleDateFormat("yyyy-MM-dd", Locale.US);
            sdf.setTimeZone(TimeZone.getTimeZone("UTC"));
            return sdf.format(new Date(millis));
        }
    }

    /** In Excel codes "m" means minutes right after hours or right before seconds. */
    private static boolean minuteContext(String lower, int start, int end) {
        int before = start - 1;
        while (before >= 0 && !Character.isLetter(lower.charAt(before))) before--;
        if (before >= 0 && lower.charAt(before) == 'h') return true;
        int after = end;
        while (after < lower.length() && !Character.isLetter(lower.charAt(after))) after++;
        return after < lower.length() && lower.charAt(after) == 's';
    }

    static char detectDelimiter(String text) {
        int comma = 0;
        int semi = 0;
        int tab = 0;
        boolean quote = false;
        for (int i = 0; i < text.length() && i < 4000; i++) {
            char c = text.charAt(i);
            if (c == '"') quote = !quote;
            if (!quote) {
                if (c == '\n') break;
                if (c == ',') comma++;
                else if (c == ';') semi++;
                else if (c == '\t') tab++;
            }
        }
        if (tab > comma && tab >= semi) return '\t';
        if (semi > comma) return ';';
        return ',';
    }

    static List<String[]> parseCsv(String text, char delim) {
        List<String[]> rows = new ArrayList<>();
        List<String> row = new ArrayList<>();
        StringBuilder cell = new StringBuilder();
        boolean quote = false;
        boolean any = false;
        for (int i = 0; i < text.length(); i++) {
            char c = text.charAt(i);
            if (quote) {
                if (c == '"') {
                    if (i + 1 < text.length() && text.charAt(i + 1) == '"') {
                        cell.append('"');
                        i++;
                    } else {
                        quote = false;
                    }
                } else {
                    cell.append(c);
                }
                continue;
            }
            if (c == '"') {
                quote = true;
                any = true;
            } else if (c == delim) {
                row.add(cell.toString());
                cell.setLength(0);
                any = true;
            } else if (c == '\n' || c == '\r') {
                if (c == '\r' && i + 1 < text.length() && text.charAt(i + 1) == '\n') i++;
                if (any || cell.length() > 0 || !row.isEmpty()) {
                    row.add(cell.toString());
                    rows.add(row.toArray(new String[0]));
                }
                row = new ArrayList<>();
                cell.setLength(0);
                any = false;
                if (rows.size() >= 20000) return rows;
            } else {
                cell.append(c);
                any = true;
            }
        }
        if (any || cell.length() > 0 || !row.isEmpty()) {
            row.add(cell.toString());
            rows.add(row.toArray(new String[0]));
        }
        return rows;
    }
}
