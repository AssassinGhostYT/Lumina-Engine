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

/** Offline C# completion, live checks and parameter hints for the mobile editor. */
public final class CSharpCompletion {
    private static final String[] KEYWORDS = {
            "abstract", "as", "async", "await", "base", "bool", "break", "byte", "case",
            "catch", "char", "checked", "class", "const", "continue", "decimal", "default",
            "delegate", "do", "double", "else", "enum", "event", "explicit", "extern", "false",
            "finally", "fixed", "float", "for", "foreach", "get", "global", "goto", "if",
            "implicit", "in", "int", "interface", "internal", "is", "lock", "long", "namespace",
            "new", "null", "object", "operator", "out", "override", "params", "partial",
            "private", "protected", "public", "readonly", "record", "ref", "return", "sbyte",
            "sealed", "set", "short", "sizeof", "stackalloc", "static", "string", "struct",
            "switch", "this", "throw", "true", "try", "typeof", "uint", "ulong", "unchecked",
            "unsafe", "ushort", "using", "var", "virtual", "void", "volatile", "while", "yield"
    };
    private static final String[] TYPES = {
            "int", "uint", "long", "ulong", "short", "ushort", "byte", "sbyte", "float",
            "double", "decimal", "bool", "char", "string", "object", "void", "var",
            "Task", "Task<T>", "List<T>", "Dictionary<TKey, TValue>", "HashSet<T>",
            "Vector2", "Vector3", "Vector4", "Quaternion", "Color", "GameObject", "Transform"
    };
    private static final String[][] UNITY = {
            {"Debug", "UnityEngine", "clase de logs"}, {"Debug.Log", "UnityEngine", "imprime un mensaje"},
            {"Debug.LogWarning", "UnityEngine", "imprime una advertencia"}, {"Debug.LogError", "UnityEngine", "imprime un error"},
            {"GameObject", "UnityEngine", "objeto de escena"}, {"Transform", "UnityEngine", "posición, rotación y escala"},
            {"Vector2", "UnityEngine", "vector de 2 dimensiones"}, {"Vector3", "UnityEngine", "vector de 3 dimensiones"},
            {"Vector4", "UnityEngine", "vector de 4 dimensiones"}, {"Quaternion", "UnityEngine", "rotación"},
            {"Color", "UnityEngine", "color"}, {"Time", "UnityEngine", "tiempo del juego"},
            {"Time.deltaTime", "UnityEngine", "tiempo entre frames"}, {"Time.time", "UnityEngine", "tiempo desde el inicio"},
            {"Mathf", "UnityEngine", "matemáticas"}, {"Input", "UnityEngine", "entrada del jugador"},
            {"Input.GetKey", "UnityEngine", "tecla mantenida"}, {"Input.GetKeyDown", "UnityEngine", "tecla presionada"},
            {"Input.GetMouseButton", "UnityEngine", "botón del ratón"}, {"Input.GetAxis", "UnityEngine", "eje de entrada"},
            {"MonoBehaviour", "UnityEngine", "componente base"}, {"ScriptableObject", "UnityEngine", "objeto de datos"},
            {"Instantiate", "UnityEngine", "crea una copia"}, {"Destroy", "UnityEngine", "destruye un objeto"},
            {"GetComponent", "UnityEngine", "obtiene un componente"}, {"AddComponent", "UnityEngine", "añade un componente"},
            {"Random.Range", "UnityEngine", "número aleatorio"}, {"Coroutine", "UnityEngine", "corrutina"},
            {"WaitForSeconds", "UnityEngine", "espera en segundos"}, {"Application.Quit", "UnityEngine", "cierra el juego"},
            {"SceneManager", "UnityEngine", "cambio de escena"}, {"Screen", "UnityEngine", "pantalla"},
            {"Camera", "UnityEngine", "cámara"}, {"Rigidbody", "UnityEngine", "física"},
            {"Collider", "UnityEngine", "colisión"}, {"AudioSource", "UnityEngine", "audio"}
    };
    private static final String[][] NEBULON = {
            {"Engine", "Nebulon", "motor de Nebulon"}, {"Engine.Version", "Nebulon", "versión del motor"},
            {"Engine.Log", "Nebulon", "imprime un mensaje"}, {"Engine.LogWarning", "Nebulon", "imprime una advertencia"},
            {"Engine.LogError", "Nebulon", "imprime un error"}, {"Engine.IsGameRunning", "Nebulon", "estado del juego"},
            {"Engine.SceneName", "Nebulon", "escena actual"}, {"Engine.DeltaTime", "Nebulon", "tiempo entre frames"},
            {"Engine.Find", "Nebulon", "busca una entidad"}, {"Engine.ChangeScene", "Nebulon", "cambia de escena"},
            {"Engine.Destroy", "Nebulon", "destruye una entidad"}, {"Engine.PlaySound", "Nebulon", "reproduce un sonido"},
            {"Engine.StopSound", "Nebulon", "detiene un sonido"}, {"Engine.PauseSound", "Nebulon", "pausa un sonido"},
            {"Engine.LoopSound", "Nebulon", "repite un sonido"}, {"Engine.Input", "Nebulon", "entrada de Nebulon"},
            {"Entity", "Nebulon", "entidad de escena"}, {"Entity.X", "Nebulon", "posición X"},
            {"Entity.Y", "Nebulon", "posición Y"}, {"Entity.Z", "Nebulon", "posición Z"},
            {"Entity.Position", "Nebulon", "posición"}, {"Entity.Rotation", "Nebulon", "rotación"},
            {"Entity.Scale", "Nebulon", "escala"}, {"Entity.Visible", "Nebulon", "visibilidad"},
            {"Entity.Alpha", "Nebulon", "transparencia"}, {"Entity.Exists", "Nebulon", "si existe"},
            {"Entity.Destroy", "Nebulon", "destruye la entidad"}
    };
    private static final String[][] SYSTEM = {
            {"Console", "System", "consola"}, {"Console.WriteLine", "System", "escribe una línea"},
            {"Math", "System", "matemáticas"}, {"Convert", "System", "conversión de tipos"},
            {"DateTime", "System", "fecha y hora"}, {"Environment", "System", "entorno"},
            {"Exception", "System", "excepción"}, {"List", "System.Collections.Generic", "lista"},
            {"Dictionary", "System.Collections.Generic", "diccionario"}, {"HashSet", "System.Collections.Generic", "conjunto"},
            {"Queue", "System.Collections.Generic", "cola"}, {"Stack", "System.Collections.Generic", "pila"},
            {"File", "System.IO", "archivo"}, {"Path", "System.IO", "ruta"}, {"Directory", "System.IO", "carpeta"},
            {"Stream", "System.IO", "flujo"}, {"FileStream", "System.IO", "flujo de archivo"},
            {"Task", "System.Threading.Tasks", "tarea asíncrona"}
    };
    private static final String[][] USINGS = {
            {"System", "Tipos básicos"}, {"System.Collections.Generic", "List, Dictionary, HashSet"},
            {"System.Linq", "Consultas LINQ"}, {"System.IO", "Archivos y carpetas"},
            {"System.Threading.Tasks", "Task y async/await"}, {"System.Text", "StringBuilder"},
            {"UnityEngine", "API de Unity"}, {"UnityEngine.UI", "Interfaz de Unity"},
            {"Nebulon", "API de Nebulon"}
    };
    private static final String[] SIGNATURES = {
            "Debug.Log(object message)",
            "Debug.LogWarning(object message)",
            "Debug.LogError(object message)",
            "Instantiate(Object original)",
            "Destroy(Object obj)",
            "GetComponent<T>()",
            "Engine.Log(string message)",
            "Engine.LogWarning(string message)",
            "Engine.LogError(string message)",
            "Engine.Find(string name)",
            "Engine.ChangeScene(string name)",
            "Engine.PlaySound(string name)",
            "Console.WriteLine(string value)",
            "Mathf.Clamp(float value, float min, float max)"
    };

    private static final Pattern TYPE = Pattern.compile(
            "\\b(?:class|struct|interface|enum|record)\\s+([A-Za-z_]\\w*)");
    private static final Pattern MEMBER = Pattern.compile(
            "\\b(?:(?:public|private|protected|internal|static|virtual|override|async|sealed|partial|abstract|extern)\\s+)*(?:[A-Za-z_]\\w*[\\s<>,.?\\[\\]]*)+\\s+([A-Za-z_]\\w*)\\s*\\(");
    private static final Pattern VARIABLE = Pattern.compile(
            "\\b(?:bool|byte|char|decimal|double|float|int|long|object|short|string|uint|ulong|ushort|var)\\s+([A-Za-z_]\\w*)\\b(?!\\s*\\()");

    private CSharpCompletion() {}

    public static CompletionResult complete(String text, int offset) {
        CompletionResult result = new CompletionResult();
        int end = Math.max(0, Math.min(offset, text.length()));
        int start = end;
        while (start > 0 && isWord(text.charAt(start - 1))) start--;
        result.prefix = text.substring(start, end);
        result.member = start > 0 && text.charAt(start - 1) == '.';

        int lineStart = Lexical.lineStart(text, end);
        String before = text.substring(lineStart, end).trim();
        if (before.startsWith("using ")) {
            addUsings(result);
            return result;
        }

        HashSet<String> seen = new HashSet<>();
        for (String value : KEYWORDS) add(result, seen, value, Item.Kind.KEYWORD, "C#", "Palabra clave", value, null);
        for (String value : TYPES) add(result, seen, value, Item.Kind.CLASS, "tipo C#", "C#", value, null);
        for (String[] value : UNITY) {
            Item.Kind kind = kindOf(value[0]);
            add(result, seen, value[0], kind, value[2], "Unity", value[0], "using " + value[1] + ";");
        }
        for (String[] value : NEBULON) {
            Item.Kind kind = kindOf(value[0]);
            add(result, seen, value[0], kind, value[2], "Nebulon", value[0], "using " + value[1] + ";");
        }
        for (String[] value : SYSTEM) {
            Item.Kind kind = kindOf(value[0]);
            add(result, seen, value[0], kind, value[2], "Básico", value[0], "using " + value[1] + ";");
        }

        Matcher type = TYPE.matcher(text);
        while (type.find()) add(result, seen, type.group(1), Item.Kind.CLASS, "Proyecto", "Proyecto", type.group(1), null);
        Matcher member = MEMBER.matcher(text);
        while (member.find()) {
            if (!isControl(member.group(1))) add(result, seen, member.group(1), Item.Kind.METHOD, "Proyecto", "Proyecto", member.group(1) + "($0)", null);
        }
        Matcher variable = VARIABLE.matcher(text);
        while (variable.find()) add(result, seen, variable.group(1), Item.Kind.FIELD, "variable", "Proyecto", variable.group(1), null);
        return result;
    }

    private static boolean isControl(String name) {
        switch (name) {
            case "if": case "for": case "foreach": case "while": case "switch": case "catch":
            case "using": case "lock": case "return": case "sizeof": case "typeof":
            case "nameof": case "when": case "else": case "do": case "try": case "finally":
                return true;
            default:
                return false;
        }
    }

    private static boolean isProperty(String name) {
        String n = name.substring(name.lastIndexOf('.') + 1);
        switch (n) {
            case "deltaTime": case "time": case "Version": case "IsGameRunning":
            case "SceneName": case "DeltaTime": case "Input": case "X": case "Y": case "Z":
            case "Position": case "Rotation": case "Scale": case "Visible": case "Alpha":
            case "Exists": case "ExistsInScene": case "zero": case "one": case "up": case "down":
            case "left": case "right": case "forward": case "back":
                return true;
            default:
                return false;
        }
    }

    private static Item.Kind kindOf(String name) {
        if (!name.contains(".")) return Item.Kind.CLASS;
        return isProperty(name) ? Item.Kind.FIELD : Item.Kind.METHOD;
    }

    private static void addUsings(CompletionResult result) {
        HashSet<String> seen = new HashSet<>();
        for (String[] u : USINGS) {
            if (!result.prefix.isEmpty() && !u[0].toLowerCase().contains(result.prefix.toLowerCase())) continue;
            if (!seen.add(u[0])) continue;
            Item item = new Item();
            item.kind = Item.Kind.PACKAGE;
            item.name = u[0];
            item.label = u[0];
            item.detail = u[1];
            item.owner = "namespace";
            item.insert = u[0] + ";";
            item.importLine = "using " + u[0] + ";";
            result.items.add(item);
        }
        result.member = false;
    }

    private static void add(CompletionResult result, HashSet<String> seen, String name, Item.Kind kind,
                            String detail, String owner, String insert, String importLine) {
        String plain = name.substring(name.lastIndexOf('.') + 1);
        if (!result.prefix.isEmpty()
                && !name.toLowerCase().contains(result.prefix.toLowerCase())
                && !plain.toLowerCase().startsWith(result.prefix.toLowerCase())) return;
        if (!seen.add(name)) return;
        Item item = new Item();
        item.kind = kind;
        item.name = name;
        item.label = kind == Item.Kind.METHOD ? name + "()" : name;
        item.insert = result.member && name.contains(".") ? plain + (kind == Item.Kind.METHOD ? "($0)" : "") : insert;
        if (kind == Item.Kind.METHOD && !item.insert.contains("(")) item.insert = item.insert + "($0)";
        item.owner = owner;
        item.detail = detail;
        item.importLine = importLine;
        result.items.add(item);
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
        while (nameStart > 0 && (isWord(text.charAt(nameStart - 1)) || text.charAt(nameStart - 1) == '.')) nameStart--;
        if (nameStart == nameEnd) return null;
        String written = text.substring(nameStart, nameEnd);
        int generic = written.indexOf('<');
        if (generic > 0) written = written.substring(0, generic);
        String plain = written.substring(written.lastIndexOf('.') + 1);

        ArrayList<Item> signatures = new ArrayList<>();
        for (String sig : SIGNATURES) addSignature(signatures, sig, plain);
        Matcher member = MEMBER.matcher(text);
        while (member.find()) {
            if (!member.group(1).equals(plain)) continue;
            int p = member.end() - 1;
            int close = text.indexOf(')', p);
            if (close < 0) continue;
            Item item = signatureItem(member.group(1), text.substring(p + 1, close));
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
        String shortName = name.substring(name.lastIndexOf('.') + 1);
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
        if (params != null && !params.trim().isEmpty()) {
            for (String part : splitTop(params)) {
                String p = part.trim();
                if (p.isEmpty()) continue;
                int eq = p.indexOf('=');
                if (eq >= 0) p = p.substring(0, eq).trim();
                int at = p.length();
                while (at > 0 && (Character.isLetterOrDigit(p.charAt(at - 1)) || p.charAt(at - 1) == '_')) at--;
                String pn = p.substring(at).trim();
                String pt = p.substring(0, at).trim();
                if (pn.isEmpty()) { pn = "arg"; pt = p; }
                item.paramTypes.add(pt);
                item.paramNames.add(pn);
            }
        }
        return item;
    }

    private static List<String> splitTop(String s) {
        ArrayList<String> out = new ArrayList<>();
        int depth = 0, start = 0;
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
        Set<String> usings = new HashSet<>();
        Matcher u = Pattern.compile("(?m)^\\s*using\\s+([A-Za-z_][\\w.]*)\\s*;").matcher(text);
        while (u.find()) usings.add(u.group(1));
        Set<Integer> seen = new HashSet<>();
        checkUsing(out, seen, text, file, usings, UNITY);
        checkUsing(out, seen, text, file, usings, NEBULON);
        checkUsing(out, seen, text, file, usings, SYSTEM);
        return out;
    }

    private static void checkUsing(List<BuildError> out, Set<Integer> seen, String text, String file,
                                   Set<String> usings, String[][] symbols) {
        for (String[] symbol : symbols) {
            String name = symbol[0];
            String ns = symbol[1];
            if (usings.contains(ns)) continue;
            int at = SimpleAnalyzer.findCode(text, name, 0);
            if (at < 0) continue;
            if (at >= ns.length() + 1 && text.substring(at - ns.length() - 1, at - 1).equals(ns)
                    && text.charAt(at - 1) == '.') continue;
            SimpleAnalyzer.warn(out, seen, file, text, at, "Falta 'using " + ns + ";'");
        }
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
}
