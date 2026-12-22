package com.antisaint65.pdfbatch.core;

import java.nio.charset.Charset;
import java.util.*;

final class Rtf {
    private Rtf() {}
    private static final Set<String> SKIP = new HashSet<>(Arrays.asList("fonttbl", "colortbl", "stylesheet", "info", "pict",
            "header", "headerl", "headerr", "headerf", "footer", "footerl", "footerr", "footerf", "fldinst", "object", "themedata", "listtable", "listoverridetable", "nonshppict"));

    static String toText(String s) {
        StringBuilder o = new StringBuilder();
        Deque<int[]> st = new ArrayDeque<>();     // {skipping, uc}
        int[] g = {0, 1};
        int drop = 0;
        Charset cp = Charset.forName("windows-1252");
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            if (c == '{') { st.push(g); g = g.clone(); drop = 0; }
            else if (c == '}') { if (!st.isEmpty()) g = st.pop(); drop = 0; }
            else if (c == '\\' && i + 1 < s.length()) {
                char n = s.charAt(++i);
                if (n == '\'' && i + 2 < s.length()) {
                    int v = 63;
                    try { v = Integer.parseInt(s.substring(i + 1, i + 3), 16); } catch (NumberFormatException ignored) {}
                    i += 2;
                    if (drop > 0) drop--; else if (g[0] == 0) o.append(new String(new byte[]{(byte) v}, cp));
                } else if (Character.isLetter(n)) {
                    int j = i;
                    while (j < s.length() && Character.isLetter(s.charAt(j))) j++;
                    String w = s.substring(i, j);
                    int k = j;
                    if (k < s.length() && s.charAt(k) == '-') k++;
                    while (k < s.length() && Character.isDigit(s.charAt(k))) k++;
                    int v = 0;
                    try { v = Integer.parseInt(s.substring(j, k)); } catch (NumberFormatException ignored) {}
                    i = k < s.length() && s.charAt(k) == ' ' ? k : k - 1;
                    if (SKIP.contains(w)) g[0] = 1;
                    else if (w.equals("bin")) i += Math.max(0, v);
                    else if (w.equals("uc")) g[1] = v;
                    else if (g[0] == 0) switch (w) {
                        case "par": case "line": case "row": case "sect": case "page": o.append('\n'); break;
                        case "tab": o.append('\t'); break;
                        case "cell": o.append(" | "); break;
                        case "u": o.append((char) (v & 0xFFFF)); drop = g[1]; break;
                        case "emdash": o.append('\u2014'); break;
                        case "endash": o.append('\u2013'); break;
                        case "bullet": o.append('\u2022'); break;
                        case "lquote": o.append('\u2018'); break;
                        case "rquote": o.append('\u2019'); break;
                        case "ldblquote": o.append('\u201C'); break;
                        case "rdblquote": o.append('\u201D'); break;
                        default:
                    }
                } else if (n == '*') g[0] = 1;
                else if (g[0] == 0) { if (n == '~') o.append(' '); else if (n == '_') o.append('-'); else if (n == '\n') o.append('\n'); else if ("\\{}".indexOf(n) >= 0) o.append(n); }
            } else if (c != '\r' && c != '\n') { if (drop > 0) drop--; else if (g[0] == 0) o.append(c); }
        }
        return o.toString();
    }
}
