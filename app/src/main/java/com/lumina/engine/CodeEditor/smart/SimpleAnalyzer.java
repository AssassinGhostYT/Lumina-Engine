package com.lumina.engine.CodeEditor.smart;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * Cheap, offline checks shared by the C++ and C# editors: unterminated literals/comments,
 * unbalanced brackets and statements that forgot their semicolon.
 */
public final class SimpleAnalyzer {
    private static final int CODE = 0, LINE_COMMENT = 1, BLOCK_COMMENT = 2, STRING = 3, CHAR = 4;

    private SimpleAnalyzer() {}

    public static void check(String text, String file, List<BuildError> out) {
        Set<Integer> seen = new HashSet<>();
        checkLexical(text, file, out, seen);
        checkDelimiters(text, file, out, seen);
        checkSemicolons(text, file, out, seen);
    }

    private static void checkLexical(String text, String file, List<BuildError> out, Set<Integer> seen) {
        int st = CODE;
        int start = -1;
        int n = text.length();
        for (int i = 0; i < n; i++) {
            char c = text.charAt(i);
            char d = i + 1 < n ? text.charAt(i + 1) : 0;
            switch (st) {
                case CODE:
                    if (c == '/' && d == '/') { st = LINE_COMMENT; i++; }
                    else if (c == '/' && d == '*') { st = BLOCK_COMMENT; start = i; i++; }
                    else if (c == '"') { st = STRING; start = i; }
                    else if (c == '\'') { st = CHAR; start = i; }
                    break;
                case LINE_COMMENT:
                    if (c == '\n') st = CODE;
                    break;
                case BLOCK_COMMENT:
                    if (c == '*' && d == '/') { st = CODE; i++; }
                    break;
                case STRING:
                    if (c == '\\') i++;
                    else if (c == '"') st = CODE;
                    else if (c == '\n') {
                        add(out, seen, file, text, start, start + 1, "Cadena sin cerrar (falta '\"')", false);
                        st = CODE;
                    }
                    break;
                case CHAR:
                    if (c == '\\') i++;
                    else if (c == '\'') st = CODE;
                    else if (c == '\n') {
                        add(out, seen, file, text, start, start + 1, "Carácter sin cerrar (falta '\\'')", false);
                        st = CODE;
                    }
                    break;
            }
        }
        if (st == BLOCK_COMMENT) add(out, seen, file, text, start, start + 2, "Comentario sin cerrar (falta '*/')", false);
        else if (st == STRING) add(out, seen, file, text, start, start + 1, "Cadena sin cerrar (falta '\"')", false);
        else if (st == CHAR) add(out, seen, file, text, start, start + 1, "Carácter sin cerrar (falta '\\'')", false);
    }

    private static void checkDelimiters(String text, String file, List<BuildError> out, Set<Integer> seen) {
        int st = CODE;
        int n = text.length();
        int[] open = new int[256];
        char[] chars = new char[256];
        int top = 0;
        for (int i = 0; i < n; i++) {
            char c = text.charAt(i);
            char d = i + 1 < n ? text.charAt(i + 1) : 0;
            if (st == CODE) {
                if (c == '/' && d == '/') { st = LINE_COMMENT; i++; continue; }
                if (c == '/' && d == '*') { st = BLOCK_COMMENT; i++; continue; }
                if (c == '"') { st = STRING; continue; }
                if (c == '\'') { st = CHAR; continue; }
                if (c == '{' || c == '(' || c == '[') {
                    if (top < open.length) { open[top] = i; chars[top] = c; top++; }
                    continue;
                }
                if (c == '}' || c == ')' || c == ']') {
                    char want = c == '}' ? '{' : (c == ')' ? '(' : '[');
                    if (top > 0 && chars[top - 1] == want) {
                        top--;
                    } else {
                        add(out, seen, file, text, i, i + 1, "Falta abrir '" + want + "' antes de '" + c + "'", false);
                    }
                }
            } else if (st == LINE_COMMENT) {
                if (c == '\n') st = CODE;
            } else if (st == BLOCK_COMMENT) {
                if (c == '*' && d == '/') { st = CODE; i++; }
            } else if (st == STRING || st == CHAR) {
                char end = st == STRING ? '"' : '\'';
                if (c == '\\') i++;
                else if (c == end || c == '\n') st = CODE;
            }
        }
        int shown = 0;
        for (int i = top - 1; i >= 0 && shown < 20; i--, shown++) {
            char c = chars[i];
            char close = c == '{' ? '}' : (c == '(' ? ')' : ']');
            add(out, seen, file, text, open[i], open[i] + 1, "Falta cerrar '" + close + "'", false);
        }
    }

    private static void checkSemicolons(String text, String file, List<BuildError> out, Set<Integer> seen) {
        String[] lines = text.split("\n", -1);
        int[] starts = Lexical.lineStarts(text);
        for (int i = 0; i < lines.length; i++) {
            int lineStart = starts[Math.min(i, starts.length - 1)];
            if (Lexical.stateAt(text, lineStart) != Lexical.CODE) continue;
            String raw = lines[i];
            int comment = raw.indexOf("//");
            if (comment >= 0) raw = raw.substring(0, comment);
            raw = raw.replaceAll("/\\*.*?\\*/", "");
            String line = raw.trim();
            if (line.isEmpty()) continue;
            if (line.startsWith("#") || line.startsWith("/*") || line.startsWith("*")
                    || line.startsWith("[") || line.startsWith("@")) continue;
            if (line.endsWith(";") || line.endsWith("{") || line.endsWith("}") || line.endsWith(":")
                    || line.endsWith(",") || line.endsWith("(") || line.endsWith("[")
                    || line.endsWith("=") || line.endsWith("+") || line.endsWith("-")
                    || line.endsWith("*") || line.endsWith("/") || line.endsWith("%")
                    || line.endsWith("&&") || line.endsWith("||") || line.endsWith("!")
                    || line.endsWith("?") || line.endsWith(".") || line.endsWith("->")
                    || line.endsWith("=>") || line.endsWith("\\")) continue;
            String low = line.toLowerCase(java.util.Locale.ROOT);
            if (low.startsWith("using ") || low.startsWith("namespace ") || low.startsWith("class ")
                    || low.startsWith("struct ") || low.startsWith("enum ") || low.startsWith("interface ")
                    || low.startsWith("template") || low.startsWith("where ") || low.startsWith("global using ")
                    || low.startsWith("public:") || low.startsWith("private:") || low.startsWith("protected:")
                    || low.startsWith("case ") || low.startsWith("default:") || low.startsWith("else")
                    || low.equals("do") || low.startsWith("do ") || low.startsWith("do{")
                    || low.startsWith("try") || low.startsWith("finally")) continue;
            if (low.startsWith("if ") || low.startsWith("if(") || low.startsWith("for ") || low.startsWith("for(")
                    || low.startsWith("while ") || low.startsWith("while(") || low.startsWith("switch ")
                    || low.startsWith("switch(") || low.startsWith("catch ") || low.startsWith("catch(")
                    || low.startsWith("foreach ") || low.startsWith("foreach(") || low.startsWith("lock ")
                    || low.startsWith("lock(") || low.startsWith("fixed ") || low.startsWith("fixed(")) continue;
            char last = line.charAt(line.length() - 1);
            if (!(Character.isLetterOrDigit(last) || last == ')' || last == ']' || last == '"' || last == '\'' || last == '>')) continue;
            String next = nextMeaningful(lines, i + 1);
            if (next.startsWith("{") || next.startsWith("else") || next.startsWith("catch")
                    || next.startsWith("finally") || next.startsWith(";") || next.startsWith(",")
                    || next.startsWith(")") || next.startsWith("]") || next.startsWith(":")
                    || next.startsWith("=") || next.startsWith("+") || next.startsWith("-")
                    || next.startsWith("*") || next.startsWith("/") || next.startsWith("%")
                    || next.startsWith("&") || next.startsWith("|") || next.startsWith("^")
                    || next.startsWith("?") || next.startsWith(".")
                    || next.startsWith("const") || next.startsWith("override")
                    || next.startsWith("noexcept") || next.startsWith("final")
                    || next.startsWith("throws") || next.startsWith("where")
                    || next.startsWith("->")) continue;
            if (last == '>' && next.contains("(")) continue;
            int leading = raw.indexOf(line);
            int end = lineStart + Math.max(0, leading) + line.length();
            add(out, seen, file, text, end, end, "Falta ';' al final de la instrucción", false);
        }
    }

    private static String nextMeaningful(String[] lines, int from) {
        for (int i = from; i < lines.length; i++) {
            String s = lines[i].trim();
            if (!s.isEmpty() && !s.startsWith("//") && !s.startsWith("/*") && !s.startsWith("*")) return s;
        }
        return "";
    }

    public static void add(List<BuildError> out, Set<Integer> seen, String file, CharSequence text,
                           int start, int end, String message, boolean warning) {
        if (start < 0 || start > text.length()) return;
        if (start >= text.length() && text.length() > 0) start = text.length() - 1;
        if (!seen.add(start)) return;
        int stop = Math.max(start + 1, Math.min(end, text.length()));
        BuildError e = new BuildError(file, Lexical.lineOf(text, start),
                start - Lexical.lineStart(text, start) + 1, message);
        e.start = start;
        e.end = stop;
        e.warning = warning;
        out.add(e);
    }

    /** First offset of {@code token} in real code (not inside a comment or string), or -1. */
    public static int findCode(String text, String token, int from) {
        int at = text.indexOf(token, Math.max(0, from));
        while (at >= 0) {
            if (Lexical.stateAt(text, at) == Lexical.CODE) return at;
            at = text.indexOf(token, at + 1);
        }
        return -1;
    }

    /** Adds the message once per unique offset. */
    public static void warn(List<BuildError> out, Set<Integer> seen, String file, String text,
                            int start, String message) {
        add(out, seen, file, text, start, start + 1, message, true);
    }

    public static List<BuildError> empty() {
        return new ArrayList<>();
    }
}
