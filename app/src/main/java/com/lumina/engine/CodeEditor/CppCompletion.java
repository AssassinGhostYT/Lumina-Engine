package com.lumina.engine.CodeEditor;

import com.lumina.engine.CodeEditor.smart.BuildError;
import com.lumina.engine.CodeEditor.smart.CompletionResult;
import com.lumina.engine.CodeEditor.smart.Hint;
import com.lumina.engine.CodeEditor.smart.Item;
import com.lumina.engine.CodeEditor.smart.Lexical;
import com.lumina.engine.CodeEditor.smart.SimpleAnalyzer;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Offline C++ completion, live checks and parameter hints for the mobile editor. */
public final class CppCompletion {
    private static final String[] KEYWORDS = {
            "alignas", "alignof", "asm", "auto", "bool", "break", "case", "catch", "char", "class",
            "const", "consteval", "constexpr", "constinit", "const_cast", "continue", "decltype",
            "default", "delete", "do", "double", "dynamic_cast", "else", "enum", "explicit", "export",
            "extern", "false", "final", "float", "for", "friend", "goto", "if", "inline", "int",
            "long", "mutable", "namespace", "new", "noexcept", "nullptr", "operator", "override",
            "private", "protected", "public", "register", "reinterpret_cast", "requires", "return",
            "short", "signed", "sizeof", "static", "static_assert", "static_cast", "struct", "switch",
            "template", "this", "throw", "true", "try", "typedef", "typeid", "typename", "union",
            "unsigned", "using", "virtual", "void", "volatile", "wchar_t", "while"
    };
    private static final String[] TYPES = {
            "size_t", "ptrdiff_t", "int8_t", "int16_t", "int32_t", "int64_t",
            "uint8_t", "uint16_t", "uint32_t", "uint64_t", "std::string", "std::string_view",
            "std::vector", "std::array", "std::map", "std::unordered_map", "std::set",
            "std::unordered_set", "std::unique_ptr", "std::shared_ptr", "std::optional",
            "std::pair", "std::tuple", "std::function", "std::chrono", "std::filesystem"
    };
    private static final String[] LUMINA = {
            "lumina::update", "lumina::version", "lumina::Vector2", "lumina::Vector3",
            "lumina::Sprite", "lumina::Scene", "lumina::Entity", "lumina::log",
            "NativeBridge::runtimeVersion", "NativeBridge::update"
    };
    private static final String[][] STD = {
            {"std::vector", "vector", "#include <vector>", "vector dinámico"},
            {"std::string", "string", "#include <string>", "cadena de texto"},
            {"std::string_view", "string_view", "#include <string_view>", "vista de cadena"},
            {"std::map", "map", "#include <map>", "mapa ordenado"},
            {"std::unordered_map", "unordered_map", "#include <unordered_map>", "mapa hash"},
            {"std::set", "set", "#include <set>", "conjunto ordenado"},
            {"std::unordered_set", "unordered_set", "#include <unordered_set>", "conjunto hash"},
            {"std::array", "array", "#include <array>", "array fijo"},
            {"std::unique_ptr", "unique_ptr", "#include <memory>", "puntero único"},
            {"std::shared_ptr", "shared_ptr", "#include <memory>", "puntero compartido"},
            {"std::make_unique", "make_unique", "#include <memory>", "crea unique_ptr"},
            {"std::make_shared", "make_shared", "#include <memory>", "crea shared_ptr"},
            {"std::optional", "optional", "#include <optional>", "valor opcional"},
            {"std::nullopt", "nullopt", "#include <optional>", "sin valor"},
            {"std::move", "move", "#include <utility>", "mueve un valor"},
            {"std::pair", "pair", "#include <utility>", "par de valores"},
            {"std::tuple", "tuple", "#include <tuple>", "tupla"},
            {"std::function", "function", "#include <functional>", "función guardada"},
            {"std::sort", "sort", "#include <algorithm>", "ordena un rango"},
            {"std::find", "find", "#include <algorithm>", "busca un valor"},
            {"std::cout", "cout", "#include <iostream>", "salida estándar"},
            {"std::cerr", "cerr", "#include <iostream>", "salida de errores"},
            {"std::cin", "cin", "#include <iostream>", "entrada estándar"},
            {"std::endl", "endl", "#include <iostream>", "salto de línea"},
            {"std::size_t", "size_t", "#include <cstddef>", "tamaño sin signo"},
            {"std::int32_t", "int32_t", "#include <cstdint>", "entero de 32 bits"},
            {"std::uint32_t", "uint32_t", "#include <cstdint>", "entero sin signo de 32 bits"},
            {"std::chrono", "chrono", "#include <chrono>", "tiempo y relojes"},
            {"std::filesystem", "filesystem", "#include <filesystem>", "archivos y rutas"},
            {"std::thread", "thread", "#include <thread>", "hilo"},
            {"std::mutex", "mutex", "#include <mutex>", "exclusión mutua"}
    };
    private static final String[][] HEADERS = {
            {"vector", "Contenedor dinámico"}, {"string", "Cadenas de texto"},
            {"string_view", "Vista de cadena"}, {"map", "Mapa ordenado"},
            {"unordered_map", "Mapa hash"}, {"set", "Conjunto ordenado"},
            {"unordered_set", "Conjunto hash"}, {"memory", "Punteros inteligentes"},
            {"optional", "Valor opcional"}, {"utility", "move, pair, exchange"},
            {"tuple", "Tuplas"}, {"functional", "std::function"},
            {"algorithm", "sort, find, transform"}, {"iostream", "cout, cin, cerr"},
            {"cstddef", "size_t"}, {"cstdint", "int32_t, uint32_t"},
            {"cmath", "sqrt, pow, sin, cos"}, {"cstdio", "printf, scanf"},
            {"cstring", "strlen, memcpy"}, {"cstdlib", "malloc, free, exit"},
            {"cassert", "assert"}, {"chrono", "Tiempo y relojes"},
            {"filesystem", "Archivos y rutas"}, {"thread", "Hilos"}, {"mutex", "Mutex"},
            {"array", "Array fijo"}, {"numeric", "accumulate, iota"}
    };
    private static final String[][] NEEDED = {
            {"std::vector", "vector"}, {"std::string", "string"}, {"std::string_view", "string_view"},
            {"std::map", "map"}, {"std::unordered_map", "unordered_map"}, {"std::set", "set"},
            {"std::unordered_set", "unordered_set"}, {"std::array", "array"},
            {"std::unique_ptr", "memory"}, {"std::shared_ptr", "memory"},
            {"std::make_unique", "memory"}, {"std::make_shared", "memory"},
            {"std::optional", "optional"}, {"std::nullopt", "optional"},
            {"std::move", "utility"}, {"std::pair", "utility"}, {"std::tuple", "tuple"},
            {"std::function", "functional"}, {"std::sort", "algorithm"}, {"std::find", "algorithm"},
            {"std::cout", "iostream"}, {"std::cerr", "iostream"}, {"std::cin", "iostream"},
            {"std::endl", "iostream"}, {"std::size_t", "cstddef"}, {"std::int32_t", "cstdint"},
            {"std::uint32_t", "cstdint"}, {"std::chrono", "chrono"},
            {"std::filesystem", "filesystem"}, {"std::thread", "thread"}, {"std::mutex", "mutex"}
    };
    private static final String[][] MACROS = {
            {"printf", "cstdio"}, {"scanf", "cstdio"}, {"strlen", "cstring"},
            {"memcpy", "cstring"}, {"memset", "cstring"}, {"malloc", "cstdlib"},
            {"free", "cstdlib"}, {"sqrt", "cmath"}, {"pow", "cmath"},
            {"sin", "cmath"}, {"cos", "cmath"}, {"assert", "cassert"}
    };
    private static final String[] SIGNATURES = {
            "lumina::log(const std::string& message)",
            "lumina::update(float deltaTime)",
            "NativeBridge::update(float deltaTime)",
            "std::make_unique<T>(Args... args)",
            "std::make_shared<T>(Args... args)",
            "std::move(T& value)",
            "std::sort(Iterator first, Iterator last)",
            "std::find(Iterator first, Iterator last, const T& value)"
    };

    private static final Pattern CLASS = Pattern.compile(
            "\\b(?:class|struct|enum(?:\\s+class)?|namespace)\\s+([A-Za-z_]\\w*)");
    private static final Pattern ALIAS = Pattern.compile(
            "\\busing\\s+([A-Za-z_]\\w*)\\s*=");
    private static final Pattern FUNCTION = Pattern.compile(
            "(?m)^[\\t ]*(?:[A-Za-z_][\\w:<>,\\*&\\[\\]\\t ]*?)[\\t ]+([A-Za-z_]\\w*)[\\t ]*\\(([^;{}()]*)\\)[^;{]*[;{]");
    private static final Pattern CONSTRUCTOR = Pattern.compile(
            "(?m)^[\\t ]*([A-Z]\\w*)[\\t ]*\\(([^;{}()]*)\\)\\s*(?::[^;{]*)?\\{");
    private static final Pattern VARIABLE = Pattern.compile(
            "\\b(?:int|float|double|bool|char|auto|void|size_t|ptrdiff_t|u?int(?:8|16|32|64)_t|std::[A-Za-z_]\\w*|[A-Z]\\w*(?:<[^;=(){}]+>)?)[\\t ]+([A-Za-z_]\\w*)\\b(?!\\s*\\()");

    private CppCompletion() {}

    public static CompletionResult complete(String text, int offset) {
        CompletionResult result = new CompletionResult();
        int end = Math.max(0, Math.min(offset, text.length()));
        int start = end;
        while (start > 0 && isWord(text.charAt(start - 1))) start--;
        result.prefix = text.substring(start, end);
        result.member = start > 0 && (text.charAt(start - 1) == '.' || text.charAt(start - 1) == ':');

        int lineStart = Lexical.lineStart(text, end);
        String before = text.substring(lineStart, end);
        String trimmed = before.trim();
        if (trimmed.startsWith("#include")) {
            addHeaders(result, before);
            return result;
        }

        HashSet<String> seen = new HashSet<>();
        for (String value : KEYWORDS) add(result, seen, value, Item.Kind.KEYWORD, "C++", value, null);
        for (String value : TYPES) add(result, seen, value, Item.Kind.CLASS, "tipo C++", value, null);
        for (String[] value : STD) {
            Item.Kind kind = value[0].contains("make_") || value[0].endsWith("sort") || value[0].endsWith("find")
                    || value[0].endsWith("move") ? Item.Kind.METHOD : Item.Kind.CLASS;
            add(result, seen, value[0], kind, value[3], value[0], value[2]);
        }
        for (String value : LUMINA) add(result, seen, value, Item.Kind.METHOD, "Nebulon Runtime", value + "($0)", null);

        Matcher type = CLASS.matcher(text);
        while (type.find()) add(result, seen, type.group(1), Item.Kind.CLASS, "Proyecto", type.group(1), null);
        Matcher alias = ALIAS.matcher(text);
        while (alias.find()) add(result, seen, alias.group(1), Item.Kind.CLASS, "using del proyecto", alias.group(1), null);
        Matcher function = FUNCTION.matcher(text);
        while (function.find()) addFunction(result, seen, function.group(1), function.group(2));
        Matcher constructor = CONSTRUCTOR.matcher(text);
        while (constructor.find()) addFunction(result, seen, constructor.group(1), constructor.group(2));
        Matcher variable = VARIABLE.matcher(text);
        while (variable.find()) add(result, seen, variable.group(1), Item.Kind.FIELD, "variable del proyecto", variable.group(1), null);
        return result;
    }

    private static void addHeaders(CompletionResult result, String before) {
        int angle = before.lastIndexOf('<');
        int quote = before.lastIndexOf('"');
        boolean opened = angle > quote || quote >= 0;
        if (angle > quote) result.prefix = before.substring(angle + 1);
        else if (quote >= 0) result.prefix = before.substring(quote + 1);
        HashSet<String> seen = new HashSet<>();
        for (String[] h : HEADERS) {
            String name = h[0];
            if (!result.prefix.isEmpty() && !name.toLowerCase().contains(result.prefix.toLowerCase())) continue;
            if (!seen.add(name)) continue;
            Item item = new Item();
            item.kind = Item.Kind.CLASS;
            item.name = name;
            item.label = "<" + name + ">";
            item.detail = h[1];
            item.owner = "C++";
            item.insert = angle > quote ? name + ">" : (quote >= 0 ? name + "\"" : "<" + name + ">");
            result.items.add(item);
        }
        result.member = false;
    }

    private static void addFunction(CompletionResult result, HashSet<String> seen, String name, String params) {
        if (isControl(name)) return;
        List<String> types = new ArrayList<>();
        List<String> names = new ArrayList<>();
        splitParams(params, types, names);
        String insert = name + "($0)";
        Item item = item(result, seen, name, Item.Kind.METHOD, "función del proyecto", insert, null);
        if (item != null) {
            item.returnType = "";
            item.paramTypes = types;
            item.paramNames = names;
        }
    }

    private static void add(CompletionResult result, HashSet<String> seen, String name, Item.Kind kind,
                            String detail, String insert, String importLine) {
        item(result, seen, name, kind, detail, insert, importLine);
    }

    private static Item item(CompletionResult result, HashSet<String> seen, String name, Item.Kind kind,
                             String detail, String insert, String importLine) {
        int sep = name.lastIndexOf("::") >= 0 ? name.lastIndexOf("::") + 2 : name.lastIndexOf('.') + 1;
        String plain = name.substring(sep);
        if (!result.prefix.isEmpty()
                && !name.toLowerCase().contains(result.prefix.toLowerCase())
                && !plain.toLowerCase().startsWith(result.prefix.toLowerCase())) return null;
        if (!seen.add(name)) return null;
        Item item = new Item();
        item.kind = kind;
        item.name = name;
        item.label = kind == Item.Kind.METHOD ? name + "()" : name;
        boolean member = result.member;
        item.insert = member && name.contains("::") ? plain + (kind == Item.Kind.METHOD ? "($0)" : "") : insert;
        if (kind == Item.Kind.METHOD && !item.insert.contains("(")) item.insert = item.insert + "($0)";
        if (kind == Item.Kind.KEYWORD || "tipo C++".equals(detail)) item.owner = "C++";
        else if ("Nebulon Runtime".equals(detail)) item.owner = "Nebulon";
        else if (importLine != null) item.owner = "C++ estándar";
        else item.owner = "Proyecto";
        item.detail = detail;
        item.importLine = importLine;
        result.items.add(item);
        return item;
    }

    public static Hint hint(String text, int offset) {
        int open = openParen(text, offset);
        if (open < 0) return null;
        int nameEnd = open;
        while (nameEnd > 0 && Character.isWhitespace(text.charAt(nameEnd - 1))) nameEnd--;
        if (nameEnd > 0 && text.charAt(nameEnd - 1) == '>') {
            int depth = 0;
            for (int i = nameEnd - 1; i >= 0; i--) {
                char c = text.charAt(i);
                if (c == '>') depth++;
                else if (c == '<' && --depth == 0) { nameEnd = i; break; }
            }
            while (nameEnd > 0 && Character.isWhitespace(text.charAt(nameEnd - 1))) nameEnd--;
        }
        int nameStart = nameEnd;
        while (nameStart > 0 && (isWord(text.charAt(nameStart - 1)) || text.charAt(nameStart - 1) == ':'
                || text.charAt(nameStart - 1) == '.' || text.charAt(nameStart - 1) == '>')) nameStart--;
        if (nameStart == nameEnd) return null;
        String written = text.substring(nameStart, nameEnd);
        int generic = written.indexOf('<');
        if (generic > 0) written = written.substring(0, generic);
        int dot = Math.max(written.lastIndexOf("::"), written.lastIndexOf('.'));
        String plain = written.substring(dot + (dot == written.lastIndexOf("::") && dot >= 0 ? 2 : 1));

        ArrayList<Item> signatures = new ArrayList<>();
        for (String sig : SIGNATURES) addSignature(signatures, sig, plain);
        Matcher function = FUNCTION.matcher(text);
        while (function.find()) {
            if (!function.group(1).equals(plain)) continue;
            Item item = signatureItem(function.group(1), function.group(2));
            if (item != null) signatures.add(item);
        }
        Matcher constructor = CONSTRUCTOR.matcher(text);
        while (constructor.find()) {
            if (!constructor.group(1).equals(plain)) continue;
            Item item = signatureItem(constructor.group(1), constructor.group(2));
            if (item != null) signatures.add(item);
        }
        if (signatures.isEmpty()) return null;
        Hint hint = new Hint();
        hint.name = written;
        hint.signatures.addAll(signatures);
        hint.active = countArgs(text, open + 1, offset);
        return hint;
    }

    private static void addSignature(List<Item> out, String sig, String plain) {
        int p = sig.indexOf('(');
        if (p < 0 || !sig.endsWith(")")) return;
        String name = sig.substring(0, p).trim();
        int sep = name.lastIndexOf("::");
        String shortName = name.substring(sep >= 0 ? sep + 2 : name.lastIndexOf('.') + 1);
        int generic = shortName.indexOf('<');
        if (generic >= 0) shortName = shortName.substring(0, generic);
        if (!shortName.equals(plain) && !name.equals(plain)) return;
        Item item = signatureItem(name, sig.substring(p + 1, sig.length() - 1));
        if (item != null) out.add(item);
    }

    private static Item signatureItem(String name, String params) {
        Item item = new Item();
        item.kind = Item.Kind.METHOD;
        item.name = name;
        item.label = name + "()";
        splitParams(params, item.paramTypes, item.paramNames);
        return item;
    }

    private static void splitParams(String params, List<String> types, List<String> names) {
        if (params == null || params.trim().isEmpty()) return;
        for (String part : splitTop(params)) {
            String p = part.trim();
            if (p.isEmpty()) continue;
            int eq = p.indexOf('=');
            if (eq >= 0) p = p.substring(0, eq).trim();
            if (p.equals("...") || p.equals("Args... args") || p.endsWith("...")) {
                types.add("...");
                names.add("args");
                continue;
            }
            int at = p.length();
            while (at > 0 && (Character.isLetterOrDigit(p.charAt(at - 1)) || p.charAt(at - 1) == '_')) at--;
            String pn = p.substring(at).trim();
            String pt = p.substring(0, at).trim();
            if (pn.isEmpty()) { pn = "arg"; pt = p; }
            types.add(pt);
            names.add(pn);
        }
    }

    private static List<String> splitTop(String s) {
        ArrayList<String> out = new ArrayList<>();
        int depth = 0;
        int start = 0;
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            if (c == '<' || c == '(' || c == '[' || c == '{') depth++;
            else if (c == '>' || c == ')' || c == ']' || c == '}') depth--;
            else if (c == ',' && depth == 0) {
                out.add(s.substring(start, i));
                start = i + 1;
            }
        }
        out.add(s.substring(start));
        return out;
    }

    public static List<BuildError> diagnose(String text, String file) {
        List<BuildError> out = new ArrayList<>();
        SimpleAnalyzer.check(text, file, out);
        Set<String> included = new HashSet<>();
        Matcher inc = Pattern.compile("#include\\s*[<\"]([^>\"]+)[>\"]").matcher(text);
        while (inc.find()) included.add(inc.group(1));
        Set<Integer> seen = new HashSet<>();
        for (String[] need : NEEDED) {
            int at = SimpleAnalyzer.findCode(text, need[0], 0);
            if (at >= 0 && !included.contains(need[1])) {
                SimpleAnalyzer.warn(out, seen, file, text, at, "Falta #include <" + need[1] + ">");
            }
        }
        for (String[] macro : MACROS) {
            int at = SimpleAnalyzer.findCode(text, macro[0], 0);
            if (at >= 0 && !included.contains(macro[1])) {
                SimpleAnalyzer.warn(out, seen, file, text, at, "Falta #include <" + macro[1] + ">");
            }
        }
        return out;
    }

    private static int openParen(String text, int offset) {
        int depth = 0;
        int off = Math.min(offset, text.length());
        for (int i = off - 1; i >= 0; i--) {
            char c = text.charAt(i);
            if (c == ')') depth++;
            else if (c == '(') {
                if (depth == 0) return i;
                depth--;
            } else if (depth == 0 && (c == ';' || c == '{' || c == '}')) return -1;
        }
        return -1;
    }

    private static int countArgs(String text, int from, int to) {
        int count = 0, depth = 0;
        for (int i = from; i < Math.min(to, text.length()); i++) {
            char c = text.charAt(i);
            if (c == '(' || c == '[' || c == '{' || c == '<') depth++;
            else if (c == ')' || c == ']' || c == '}' || c == '>') depth--;
            else if (c == ',' && depth == 0) count++;
        }
        return Math.max(0, count);
    }

    private static boolean isWord(char c) {
        return Character.isLetterOrDigit(c) || c == '_';
    }

    private static boolean isControl(String name) {
        switch (name) {
            case "if": case "for": case "while": case "switch": case "catch":
            case "return": case "sizeof": case "alignof": case "decltype":
            case "static_cast": case "dynamic_cast": case "reinterpret_cast": case "const_cast":
                return true;
            default:
                return false;
        }
    }
}
