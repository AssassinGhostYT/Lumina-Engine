package com.lumina.engine.prefab;

import com.google.gson.Gson;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.google.gson.reflect.TypeToken;
import com.lumina.engine.editor.ui.variables.VarModel;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.StandardCopyOption;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Plain java.io helpers for prefab work: project layout, scene files, element events and scripts. No Android. */
final class PrefabFiles {
    private PrefabFiles() {}

    static final String[] EXT = {"java", "visual", "code"};

    // ---------------------------------------------------------------- layout (mirrors Helpers.editor.Project)

    static File scenesDir(String root) { return new File(root, "scenes"); }
    static File sceneFile(String root, String scene) { return new File(root, "scenes/" + scene); }
    static File configFile(String root, String scene) { return new File(root, "configs/" + scene + ".json"); }
    static File eventsDir(String root, String scene) { return new File(root, "Events/" + scene); }
    static File variablesFile(String root, String scene) { return new File(root, "Events/" + scene + "/public/variables.json"); }
    static File bodyEventsDir(String root, String scene, String body) { return new File(root, "Events/" + scene + "/private/" + body); }
    static File scriptFile(String root, String scene, String body) { return new File(root, "java/com/lumina/engine/Game/Scripts/" + scene + "/" + body + "Script.java"); }

    /** Everything a scene owns (see Project.getSceneList). */
    static List<File> sceneParts(String root, String scene) {
        ArrayList<File> l = new ArrayList<>();
        l.add(sceneFile(root, scene));
        l.add(configFile(root, scene));
        l.add(eventsDir(root, scene));
        l.add(new File(root, "joints/" + scene));
        l.add(new File(root, "java/com/lumina/engine/Game/" + scene.toLowerCase() + ".java"));
        l.add(new File(root, "scripts/" + scene));
        l.add(new File(root, "java/com/lumina/engine/Game/SceneScript/" + scene.toLowerCase() + "Script.java"));
        l.add(new File(root, "java/com/lumina/engine/Game/Scripts/" + scene));
        return l;
    }

    // ---------------------------------------------------------------- text IO

    static String read(File f) {
        try {
            if (!f.isFile()) return null;
            return new String(Files.readAllBytes(f.toPath()), StandardCharsets.UTF_8);
        } catch (IOException e) {
            return null;
        }
    }

    /** Atomic: write a temp file next to the target, then move it over. */
    static void write(File f, String text) throws IOException {
        File dir = f.getParentFile();
        if (dir != null && !dir.isDirectory() && !dir.mkdirs() && !dir.isDirectory()) throw new IOException("Cannot create " + dir);
        File tmp = new File(dir, f.getName() + ".tmp" + System.nanoTime());
        Files.write(tmp.toPath(), text.getBytes(StandardCharsets.UTF_8));
        try {
            Files.move(tmp.toPath(), f.toPath(), StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
        } catch (IOException e) {
            Files.move(tmp.toPath(), f.toPath(), StandardCopyOption.REPLACE_EXISTING);
        }
    }

    static void deleteTree(File f) {
        if (f == null || !f.exists()) return;
        File[] kids = f.isDirectory() ? f.listFiles() : null;
        if (kids != null) for (File k : kids) deleteTree(k);
        f.delete();
    }

    static String hash(String s) {
        try {
            MessageDigest md = MessageDigest.getInstance("MD5");
            byte[] d = md.digest((s == null ? "" : s).getBytes(StandardCharsets.UTF_8));
            StringBuilder sb = new StringBuilder();
            for (int i = 0; i < 6; i++) sb.append(String.format("%02x", d[i]));
            return sb.toString();
        } catch (Exception e) {
            return Integer.toHexString((s == null ? "" : s).hashCode());
        }
    }

    // ---------------------------------------------------------------- scenes

    /** The scene's elements as objects. Empty when the file is missing or empty. */
    static JsonArray readScene(String root, String scene) throws Exception {
        String t = read(sceneFile(root, scene));
        if (t == null || t.trim().isEmpty()) return new JsonArray();
        JsonElement e = JsonParser.parseString(t);
        if (!e.isJsonArray()) throw new IOException("Scene '" + scene + "' is not a list of elements");
        JsonArray out = new JsonArray();
        for (JsonElement x : e.getAsJsonArray()) if (x.isJsonObject()) out.add(x);
        return out;
    }

    static void writeScene(String root, String scene, JsonArray arr) throws Exception {
        write(sceneFile(root, scene), arr.size() == 0 ? "" : arr.toString());
    }

    /** All real scene names (no temp scenes). */
    static List<String> scenes(String root) {
        ArrayList<String> l = new ArrayList<>();
        File[] fs = scenesDir(root).listFiles();
        if (fs != null) for (File f : fs) if (f.isFile() && !PrefabStore.isTempScene(f.getName()) && !f.getName().contains(".tmp")) l.add(f.getName());
        java.util.Collections.sort(l, String.CASE_INSENSITIVE_ORDER);
        return l;
    }

    // ---------------------------------------------------------------- property helpers

    static String str(JsonObject o, String k) {
        JsonElement e = o.get(k);
        if (e == null || e.isJsonNull()) return null;
        return e.isJsonPrimitive() ? e.getAsString() : e.toString();
    }

    static String strOr(JsonObject o, String k, String def) {
        String s = str(o, k);
        return s == null ? def : s;
    }

    static double num(String s, double def) {
        if (s == null) return def;
        try {
            return Double.parseDouble(s.trim());
        } catch (Exception e) {
            return def;
        }
    }

    static String fmt(double d) {
        if (d == Math.rint(d) && Math.abs(d) < 1e12) return String.valueOf((long) d);
        String s = String.valueOf((float) d);
        return s;
    }

    /** Equal as the editor sees it: same text, or the same number. Missing counts as "". */
    static boolean eq(String a, String b) {
        if (a == null) a = "";
        if (b == null) b = "";
        if (a.equals(b)) return true;
        try {
            return Math.abs(Double.parseDouble(a) - Double.parseDouble(b)) < 1e-4;
        } catch (Exception e) {
            return false;
        }
    }

    /** Set a number keeping the type the file already used (JSON number or string). */
    static void setNum(JsonObject o, String k, double v) {
        JsonElement cur = o.get(k);
        if (cur != null && cur.isJsonPrimitive() && cur.getAsJsonPrimitive().isNumber()) {
            if (v == Math.rint(v) && Math.abs(v) < 1e12) o.addProperty(k, (long) v);
            else o.addProperty(k, (float) v);
        } else o.addProperty(k, fmt(v));
    }

    // ---------------------------------------------------------------- names

    static String ident(String s) {
        if (s == null) s = "";
        StringBuilder sb = new StringBuilder();
        for (char c : s.toCharArray()) sb.append(Character.isLetterOrDigit(c) && c < 128 || c == '_' ? c : '_');
        String r = sb.toString();
        if (r.isEmpty()) r = "Prefab";
        if (Character.isDigit(r.charAt(0))) r = "_" + r;
        return r;
    }

    static String unique(String base, java.util.Set<String> taken) {
        String n = base;
        int i = 2;
        while (taken.contains(n)) n = base + (i++);
        return n;
    }

    // ---------------------------------------------------------------- events and scripts

    /** [scene, body] where the element's events live (Script prop: "name", "scene/name" or empty = own name). */
    static String[] bodyOf(JsonObject el, String scene) {
        String name = strOr(el, "name", "");
        String script = strOr(el, "Script", "");
        if (script.isEmpty()) script = name;
        if (script.contains("/")) {
            String[] v = script.split("/", 2);
            return new String[]{v[0], v[1]};
        }
        return new String[]{scene, script};
    }

    /** Does the element keep its code under its own name in its own scene? */
    static boolean ownsScript(JsonObject el, String scene) {
        String[] b = bodyOf(el, scene);
        return b[0].equals(scene) && b[1].equals(strOr(el, "name", ""));
    }

    /** event to (ext to text) for every event of a body that has any text. */
    static Map<String, Map<String, String>> readEvents(String root, String scene, String body) {
        LinkedHashMap<String, Map<String, String>> out = new LinkedHashMap<>();
        File[] fs = bodyEventsDir(root, scene, body).listFiles();
        if (fs == null) return out;
        java.util.Arrays.sort(fs);
        for (File f : fs) {
            if (!f.isFile()) continue;
            String n = f.getName();
            int dot = n.lastIndexOf('.');
            if (dot <= 0) continue;
            String ext = n.substring(dot + 1), ev = n.substring(0, dot);
            if (!ext.equals("java") && !ext.equals("visual") && !ext.equals("code")) continue;
            String t = read(f);
            if (t == null || t.trim().isEmpty()) continue;
            Map<String, String> m = out.get(ev);
            if (m == null) out.put(ev, m = new LinkedHashMap<>());
            m.put(ext, t);
        }
        return out;
    }

    static String eventHash(Map<String, String> files) {
        if (files == null || files.isEmpty()) return "";
        StringBuilder sb = new StringBuilder();
        for (String e : EXT) sb.append(files.containsKey(e) ? files.get(e) : "").append('\u0000');
        return hash(sb.toString());
    }

    /** Remove every event file of the body. */
    static void clearEvents(String root, String scene, String body) {
        deleteTree(bodyEventsDir(root, scene, body));
    }

    static void clearEvent(String root, String scene, String body, String ev) {
        for (String e : EXT) new File(bodyEventsDir(root, scene, body), ev + "." + e).delete();
    }

    static void writeEvent(String root, String scene, String body, String ev, Map<String, String> files) throws IOException {
        clearEvent(root, scene, body, ev);
        if (files == null) return;
        for (Map.Entry<String, String> e : files.entrySet())
            if (e.getValue() != null && !e.getValue().isEmpty()) write(new File(bodyEventsDir(root, scene, body), ev + "." + e.getKey()), e.getValue());
    }

    // ---- body script (ItemScript java) with placeholders so it can move between names and scenes

    private static final String P_BODY = "__PBODY__";
    private static final String P_SCENE = "__PSCENE__";
    private static final String P_SCENE_LOWER = "__PSCENE_L__";
    /** Generated scene Refs base class (ItemRefs / SceneRefs): follows the scene the script is written into. */
    private static final String P_REFS = "__PREFS__";
    private static final Pattern PACKAGE = Pattern.compile("(package\\s+com\\.lumina\\.engine\\.Game\\.Scripts\\.)([A-Za-z0-9_]+)(\\s*;)");
    private static final Pattern REFS_BASE = Pattern.compile("(com\\.lumina\\.engine\\.Game\\.Refs\\.)([A-Za-z0-9_]+)(ItemRefs|SceneRefs)");

    static String readScript(String root, String scene, String body) {
        String t = read(scriptFile(root, scene, body));
        if (t == null || t.trim().isEmpty()) return null;
        Matcher m = PACKAGE.matcher(t);
        StringBuffer sb = new StringBuffer();
        while (m.find()) {
            String seg = m.group(2);
            String ph = seg.equals(scene) ? P_SCENE : seg.equals(scene.toLowerCase()) ? P_SCENE_LOWER : seg;
            m.appendReplacement(sb, Matcher.quoteReplacement(m.group(1) + ph + m.group(3)));
        }
        m.appendTail(sb);
        String s = sb.toString();
        // Body scripts extend the generated <scene>ItemRefs so every element is a field. A prefab script
        // can be instantiated in another scene: remember which scene the base class belongs to and rewrite
        // it on write, otherwise the copy would extend a Refs class that does not know the target scene's objects.
        Matcher rm = REFS_BASE.matcher(s);
        StringBuffer rb = new StringBuffer();
        while (rm.find()) {
            String seg = rm.group(2);
            String ph = seg.equalsIgnoreCase(scene) ? P_REFS : seg;
            rm.appendReplacement(rb, Matcher.quoteReplacement(rm.group(1) + ph + rm.group(3)));
        }
        rm.appendTail(rb);
        return rb.toString().replaceAll("\\b" + Pattern.quote(body) + "Script\\b", P_BODY + "Script");
    }

    static void writeScript(String root, String scene, String body, String normalized) throws IOException {
        File f = scriptFile(root, scene, body);
        if (normalized == null) {
            f.delete();
            return;
        }
        String t = normalized.replace(P_SCENE_LOWER, scene.toLowerCase()).replace(P_SCENE, scene)
                .replace(P_REFS, scene.toLowerCase()).replace(P_BODY, body);
        write(f, t);
    }

    /** Copy everything one body owns to another place (events + script). */
    static void copyBody(String root, String fromScene, String fromBody, String toScene, String toBody) throws IOException {
        if (fromScene.equals(toScene) && fromBody.equals(toBody)) return;
        clearEvents(root, toScene, toBody);
        for (Map.Entry<String, Map<String, String>> e : readEvents(root, fromScene, fromBody).entrySet())
            writeEvent(root, toScene, toBody, e.getKey(), e.getValue());
        writeScript(root, toScene, toBody, readScript(root, fromScene, fromBody));
    }

    static void deleteBody(String root, String scene, String body) {
        deleteTree(bodyEventsDir(root, scene, body));
        scriptFile(root, scene, body).delete();
    }

    static TreeSet<String> names(JsonArray arr) {
        TreeSet<String> s = new TreeSet<>();
        for (JsonElement e : arr) {
            String n = str(e.getAsJsonObject(), "name");
            if (n != null) s.add(n);
        }
        return s;
    }

    // ---------------------------------------------------------------- scene variables used by prefabs

    static List<VarModel> readVariables(String root, String scene) {
        ArrayList<VarModel> out = new ArrayList<>();
        String t = read(variablesFile(root, scene));
        if (t == null || t.trim().isEmpty()) return out;
        try {
            ArrayList<VarModel> l = new Gson().fromJson(t, new TypeToken<ArrayList<VarModel>>() {}.getType());
            if (l != null) for (VarModel v : l) if (validVar(v)) out.add(copyVar(v));
        } catch (Exception ignored) {
        }
        return out;
    }

    static void writeVariables(String root, String scene, List<VarModel> list) throws IOException {
        write(variablesFile(root, scene), new Gson().toJson(list == null ? new ArrayList<VarModel>() : list));
    }

    static boolean validVar(VarModel v) {
        return v != null && v.getName() != null && v.getName().matches("[A-Za-z_][A-Za-z0-9_]*")
                && v.getType() != null && !v.getType().trim().isEmpty();
    }

    static VarModel copyVar(VarModel v) {
        VarModel c = new VarModel();
        if (v == null) return c;
        return c.setAccessModifer(v.getAccessModifer()).setType(v.getType()).setName(v.getName()).setValue(v.getValue());
    }

    private static boolean hasIdentifier(String text, String name) {
        if (text == null || text.isEmpty() || name == null || name.isEmpty()) return false;
        return Pattern.compile("(?<![A-Za-z0-9_$])" + Pattern.quote(name) + "(?![A-Za-z0-9_$])").matcher(text).find();
    }

    private static boolean modelUsesName(PrefabModel model, String name) {
        if (model == null || model.nodes == null) return false;
        for (PrefabModel.Node n : model.nodes) {
            if (n == null) continue;
            if (n.events != null) {
                for (Map<String, String> files : n.events.values()) {
                    if (files == null) continue;
                    for (String text : files.values()) if (hasIdentifier(text, name)) return true;
                }
            }
            if (hasIdentifier(n.script, name)) return true;
        }
        return false;
    }

    /** Variables of the source scene that the prefab's events/scripts mention (the old model's declarations fill gaps). */
    static List<VarModel> captureVariables(PrefabModel model, List<VarModel> sceneVars, List<VarModel> oldVars, boolean keepAllScene) {
        LinkedHashMap<String, VarModel> out = new LinkedHashMap<>();
        if (sceneVars != null) {
            for (VarModel v : sceneVars) {
                if (!validVar(v)) continue;
                if (!keepAllScene && !modelUsesName(model, v.getName())) continue;
                if (!out.containsKey(v.getName())) out.put(v.getName(), copyVar(v));
            }
        }
        if (oldVars != null) {
            for (VarModel v : oldVars) {
                if (!validVar(v) || out.containsKey(v.getName())) continue;
                if (modelUsesName(model, v.getName())) out.put(v.getName(), copyVar(v));
            }
        }
        return new ArrayList<>(out.values());
    }

    /**
     * Variables the prefab needs, completing an old prefab's empty variable list by looking for declarations
     * with the same names in the scenes of the project (preferredScene first).
     */
    static List<VarModel> resolveVariables(String root, PrefabModel model, String preferredScene) {
        LinkedHashMap<String, VarModel> out = new LinkedHashMap<>();
        if (model != null && model.variables != null) {
            for (VarModel v : model.variables) {
                if (validVar(v) && !out.containsKey(v.getName())) out.put(v.getName(), copyVar(v));
            }
        }
        ArrayList<String> order = new ArrayList<>();
        if (preferredScene != null && !preferredScene.isEmpty() && !PrefabStore.isTempScene(preferredScene)) order.add(preferredScene);
        for (String sc : scenes(root)) if (!order.contains(sc)) order.add(sc);
        for (String sc : order) {
            for (VarModel v : readVariables(root, sc)) {
                if (!validVar(v) || out.containsKey(v.getName())) continue;
                if (modelUsesName(model, v.getName())) out.put(v.getName(), copyVar(v));
            }
        }
        return new ArrayList<>(out.values());
    }

    static boolean sameVariables(List<VarModel> a, List<VarModel> b) {
        if (a == null) a = new ArrayList<>();
        if (b == null) b = new ArrayList<>();
        if (a.size() != b.size()) return false;
        for (int i = 0; i < a.size(); i++) if (!a.get(i).equals(b.get(i))) return false;
        return true;
    }

    /** Adds the prefab's variables to a scene's variables.json when that scene does not declare them yet. */
    static boolean mergeVariables(String root, String scene, List<VarModel> vars) throws IOException {
        if (vars == null || vars.isEmpty()) return false;
        ArrayList<VarModel> cur = new ArrayList<>(readVariables(root, scene));
        Set<String> have = new HashSet<>();
        for (VarModel v : cur) if (v.getName() != null) have.add(v.getName());
        boolean changed = false;
        for (VarModel v : vars) {
            if (!validVar(v) || !have.add(v.getName())) continue;
            cur.add(copyVar(v));
            changed = true;
        }
        if (changed) writeVariables(root, scene, cur);
        return changed;
    }

    // ---------------------------------------------------------------- element-name rewrite in event code / scripts

    private static final Set<String> VISUAL_SKIP_FIELDS = new HashSet<>(Arrays.asList(
            "image", "pic", "sound", "animation", "scene", "variable", "key", "var", "type", "mode", "preset", "anchor",
            "behavior", "setting", "property", "node", "name", "list", "clip", "part", "id", "color", "path",
            "file", "folder", "note", "comment", "ui"));

    /** Rewrites standalone Java identifiers (not in strings/comments and not after '.') using names. */
    static String rewriteJava(String code, Map<String, String> names) {
        if (code == null || code.isEmpty() || names == null || names.isEmpty()) return code;
        StringBuilder out = new StringBuilder(code.length() + 16);
        int n = code.length(), i = 0;
        while (i < n) {
            char c = code.charAt(i);
            if (c == '/' && i + 1 < n && code.charAt(i + 1) == '/') {
                int j = i + 2;
                while (j < n && code.charAt(j) != '\n' && code.charAt(j) != '\r') j++;
                out.append(code, i, j);
                i = j;
                continue;
            }
            if (c == '/' && i + 1 < n && code.charAt(i + 1) == '*') {
                int j = i + 2;
                while (j + 1 < n && !(code.charAt(j) == '*' && code.charAt(j + 1) == '/')) j++;
                j = Math.min(n, j + 2);
                out.append(code, i, j);
                i = j;
                continue;
            }
            if (c == '"' || c == '\'') {
                char q = c;
                int j = i + 1;
                while (j < n) {
                    char d = code.charAt(j);
                    if (d == '\\' && j + 1 < n) {
                        j += 2;
                        continue;
                    }
                    j++;
                    if (d == q) break;
                }
                j = Math.min(j, n);
                out.append(code, i, j);
                i = j;
                continue;
            }
            if (Character.isJavaIdentifierStart(c)) {
                int j = i + 1;
                while (j < n && Character.isJavaIdentifierPart(code.charAt(j))) j++;
                String tok = code.substring(i, j);
                int k = i - 1;
                while (k >= 0 && Character.isWhitespace(code.charAt(k))) k--;
                boolean member = k >= 0 && code.charAt(k) == '.';
                String rep = member ? null : names.get(tok);
                out.append(rep != null ? rep : tok);
                i = j;
                continue;
            }
            out.append(c);
            i++;
        }
        return out.toString();
    }

    private static String fieldLabel(String name) {
        if (name == null) return "";
        int a = name.indexOf('(');
        return a > 0 ? name.substring(0, a) : name;
    }

    private static void rewriteVisualField(JsonObject fo, Map<String, String> names, String title) {
        String fn = str(fo, "name");
        String label = fieldLabel(fn);
        // comment text is prose; every other "text" field is an expression shown by a block
        boolean code = !VISUAL_SKIP_FIELDS.contains(label) && !("comment".equals(title) && "text".equals(label));
        JsonElement ve = fo.get("value");
        if (code && ve != null && ve.isJsonPrimitive() && ve.getAsJsonPrimitive().isString()) {
            String v = ve.getAsString();
            String rw = rewriteJava(v, names);
            if (!rw.equals(v)) fo.addProperty("value", rw);
        }
        JsonElement be = fo.get("block");
        if (be != null && be.isJsonObject()) {
            JsonObject b = be.getAsJsonObject();
            JsonElement inner = b.get("innerFields");
            if (inner != null && inner.isJsonArray()) {
                for (JsonElement ie : inner.getAsJsonArray())
                    if (ie.isJsonObject()) rewriteVisualField(ie.getAsJsonObject(), names, title);
            }
        }
    }

    static String rewriteVisual(String text, Map<String, String> names) {
        if (text == null || text.isEmpty() || names == null || names.isEmpty()) return text;
        try {
            JsonElement root = JsonParser.parseString(text);
            if (!root.isJsonArray()) return text;
            boolean changed = false;
            for (JsonElement e : root.getAsJsonArray()) {
                if (!e.isJsonObject()) continue;
                JsonObject node = e.getAsJsonObject();
                JsonElement nfEl = node.get("nf");
                if (nfEl == null) continue;
                JsonElement nf;
                if (nfEl.isJsonArray()) nf = nfEl;
                else if (nfEl.isJsonPrimitive() && nfEl.getAsJsonPrimitive().isString()) {
                    try {
                        nf = JsonParser.parseString(nfEl.getAsString());
                    } catch (Exception ex) {
                        continue;
                    }
                } else continue;
                if (nf == null || !nf.isJsonArray()) continue;
                String before = nf.toString();
                String title = str(node, "title");
                for (JsonElement f : nf.getAsJsonArray()) if (f.isJsonObject()) rewriteVisualField(f.getAsJsonObject(), names, title);
                String after = nf.toString();
                if (before.equals(after)) continue;
                if (nfEl.isJsonArray()) node.add("nf", nf);
                else node.addProperty("nf", new Gson().toJson(nf));
                changed = true;
            }
            return changed ? root.toString() : text;
        } catch (Exception e) {
            return text;
        }
    }

    static Map<String, String> rewriteEventFiles(Map<String, String> files, Map<String, String> names) {
        if (files == null) return null;
        LinkedHashMap<String, String> out = new LinkedHashMap<>();
        for (Map.Entry<String, String> e : files.entrySet()) {
            String text = e.getValue();
            if (text == null || text.isEmpty()) continue;
            String ext = e.getKey();
            out.put(ext, "visual".equals(ext) ? rewriteVisual(text, names) : rewriteJava(text, names));
        }
        return out;
    }

    static Map<String, Map<String, String>> rewriteEvents(Map<String, Map<String, String>> events, Map<String, String> names) {
        if (events == null) return null;
        LinkedHashMap<String, Map<String, String>> out = new LinkedHashMap<>();
        for (Map.Entry<String, Map<String, String>> e : events.entrySet())
            out.put(e.getKey(), rewriteEventFiles(e.getValue(), names));
        return out;
    }

    static boolean sameEventFiles(Map<String, String> a, Map<String, String> b) {
        for (String ext : EXT) {
            String x = a == null ? null : a.get(ext);
            String y = b == null ? null : b.get(ext);
            if (x == null) x = "";
            if (y == null) y = "";
            if (!x.equals(y)) return false;
        }
        return true;
    }

    static String rewriteScript(String normalized, Map<String, String> names) {
        return rewriteJava(normalized, names);
    }
}
