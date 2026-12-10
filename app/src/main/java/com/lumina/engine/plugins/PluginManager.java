package com.lumina.engine.plugins;

import android.content.Context;
import android.content.SharedPreferences;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.lumina.engine.ui.Ui;

import java.io.BufferedInputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.io.OutputStreamWriter;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;

public final class PluginManager {
    private PluginManager() {}

    private static final String PREF = "plugin_enabled_";

    public static File projectPlugins(String projectPath) {
        return new File(projectPath == null ? "" : projectPath, "plugins");
    }

    public static File sharedPlugins(Context c) {
        File f = c.getExternalFilesDir("plugins");
        if (f == null) f = new File(c.getFilesDir(), "plugins");
        return f;
    }

    public static LinkedHashMap<String, PluginInfo> scan(Context c, String projectPath) {
        LinkedHashMap<String, PluginInfo> out = new LinkedHashMap<>();
        collect(c, projectPath, sharedPlugins(c), out);
        collect(c, projectPath, projectPlugins(projectPath), out);
        return out;
    }

    private static void collect(Context c, String projectPath, File root, LinkedHashMap<String, PluginInfo> out) {
        File[] dirs = root.listFiles();
        if (dirs == null) return;
        Arrays.sort(dirs, (a, b) -> a.getName().compareToIgnoreCase(b.getName()));
        for (File dir : dirs) {
            if (!dir.isDirectory()) continue;
            File manifest = new File(dir, "plugin.json");
            if (!manifest.isFile()) continue;
            PluginInfo p = read(c, dir, manifest, projectPath);
            if (p != null && !out.containsKey(p.id)) out.put(p.id, p);
        }
    }

    private static PluginInfo read(Context c, File dir, File manifest, String projectPath) {
        PluginInfo p = new PluginInfo();
        p.dir = dir.getAbsolutePath();
        p.projectPath = projectPath == null ? "" : projectPath;
        p.id = dir.getName();
        p.name = dir.getName();
        try {
            String raw = readFile(manifest);
            JsonObject o = JsonParser.parseString(raw).getAsJsonObject();
            p.id = str(o, "id", p.id);
            p.name = str(o, "name", p.name);
            p.version = str(o, "version", "");
            p.description = str(o, "description", "");
            p.entry = str(o, "entry", "main.js");
            JsonElement cmds = o.get("commands");
            if (cmds != null && cmds.isJsonArray()) {
                JsonArray a = cmds.getAsJsonArray();
                for (JsonElement e : a) {
                    if (!e.isJsonObject()) continue;
                    JsonObject cmd = e.getAsJsonObject();
                    String id = str(cmd, "id", "");
                    String title = str(cmd, "title", id);
                    if (!id.isEmpty()) p.commands.add(new String[]{id, title});
                }
            }
        } catch (Throwable t) {
            p.error = String.valueOf(t.getMessage() == null ? t : t.getMessage());
        }
        SharedPreferences prefs = Ui.prefs(c);
        p.enabled = prefs.getBoolean(PREF + p.id, true);
        if (!new File(dir, p.entry).isFile() && p.error.isEmpty()) p.error = "entry not found: " + p.entry;
        return p;
    }

    public static void setEnabled(Context c, String id, boolean on) {
        Ui.prefs(c).edit().putBoolean(PREF + id, on).apply();
    }

    public static PluginInfo createSample(Context c, String projectPath, String name) {
        String id = ident(name);
        File dir = new File(projectPlugins(projectPath), id);
        dir.mkdirs();
        String pretty = name == null || name.trim().isEmpty() ? id : name.trim();
        String manifest = "{\n"
                + "  \"id\": \"" + id + "\",\n"
                + "  \"name\": \"" + js(pretty) + "\",\n"
                + "  \"version\": \"1.0.0\",\n"
                + "  \"description\": \"A small example plugin for Lumina.\",\n"
                + "  \"entry\": \"main.js\",\n"
                + "  \"commands\": [\n"
                + "    {\"id\": \"hello\", \"title\": \"Say hello\"},\n"
                + "    {\"id\": \"scenes\", \"title\": \"List scenes\"}\n"
                + "  ]\n"
                + "}\n";
        String script = "window.luminaCommands = {\n"
                + "  hello: function () {\n"
                + "    lumina.toast('Hello from ' + lumina.plugin() + '!');\n"
                + "  },\n"
                + "  scenes: function () {\n"
                + "    var list = lumina.scenes();\n"
                + "    lumina.toast(list.length ? list.join(', ') : 'No scenes yet');\n"
                + "  }\n"
                + "};\n";
        try {
            writeFile(new File(dir, "plugin.json"), manifest);
            writeFile(new File(dir, "main.js"), script);
            PluginInfo p = new PluginInfo();
            p.id = id;
            p.name = pretty;
            p.version = "1.0.0";
            p.description = "A small example plugin for Lumina.";
            p.entry = "main.js";
            p.dir = dir.getAbsolutePath();
            p.projectPath = projectPath;
            p.commands.add(new String[]{"hello", "Say hello"});
            p.commands.add(new String[]{"scenes", "List scenes"});
            return p;
        } catch (Throwable t) {
            return null;
        }
    }

    /** Installs a .zip that contains plugin.json at its root (or inside one top folder). */
    public static PluginInfo installZip(Context c, String projectPath, File zip) throws Exception {
        if (zip == null || !zip.isFile()) throw new Exception("Missing .zip");
        File root = projectPlugins(projectPath);
        root.mkdirs();
        File tmp = new File(root, ".import-" + System.currentTimeMillis());
        deleteTree(tmp);
        tmp.mkdirs();
        try {
            unzipInto(zip, tmp);
            File pluginRoot = findPluginRoot(tmp);
            if (pluginRoot == null) throw new Exception("plugin.json not found");
            File manifest = new File(pluginRoot, "plugin.json");
            String id = ident(str(JsonParser.parseString(readFile(manifest)).getAsJsonObject(), "id", pluginRoot.getName()));
            if (id.isEmpty() || id.equals(".") || id.equals("..") || id.contains("..")) throw new Exception("Invalid plugin id");
            File target = new File(root, id);
            deleteTree(target);
            if (!pluginRoot.renameTo(target)) {
                copyTree(pluginRoot, target);
            }
            return read(c, target, new File(target, "plugin.json"), projectPath);
        } finally {
            deleteTree(tmp);
        }
    }

    private static File findPluginRoot(File dir) {
        if (new File(dir, "plugin.json").isFile()) return dir;
        File[] children = dir.listFiles();
        if (children == null) return null;
        for (File child : children) {
            if (child.isDirectory() && new File(child, "plugin.json").isFile()) return child;
        }
        return null;
    }

    private static void unzipInto(File zip, File dir) throws Exception {
        String base = dir.getCanonicalPath() + File.separator;
        try (ZipInputStream in = new ZipInputStream(new BufferedInputStream(new FileInputStream(zip)))) {
            ZipEntry e;
            byte[] buf = new byte[8192];
            while ((e = in.getNextEntry()) != null) {
                File out = new File(dir, e.getName()).getCanonicalFile();
                if (!out.getPath().startsWith(base)) continue;
                if (e.isDirectory()) {
                    out.mkdirs();
                    continue;
                }
                out.getParentFile().mkdirs();
                try (OutputStream o = new FileOutputStream(out)) {
                    int n;
                    while ((n = in.read(buf)) > 0) o.write(buf, 0, n);
                }
            }
        }
    }

    private static void copyTree(File from, File to) throws Exception {
        if (from.isDirectory()) {
            to.mkdirs();
            File[] children = from.listFiles();
            if (children != null) for (File child : children) copyTree(child, new File(to, child.getName()));
        } else {
            to.getParentFile().mkdirs();
            try (InputStream in = new FileInputStream(from); OutputStream out = new FileOutputStream(to)) {
                byte[] buf = new byte[8192];
                int n;
                while ((n = in.read(buf)) > 0) out.write(buf, 0, n);
            }
        }
    }

    private static void deleteTree(File f) {
        if (f == null || !f.exists()) return;
        File[] children = f.listFiles();
        if (children != null) for (File child : children) deleteTree(child);
        f.delete();
    }

    public static String readEntry(PluginInfo p) {
        try {
            return readFile(new File(new File(p.dir), p.entry));
        } catch (Throwable t) {
            return "";
        }
    }

    public static List<String> scenes(String projectPath) {
        ArrayList<String> out = new ArrayList<>();
        File dir = new File(projectPath == null ? "" : projectPath, "scenes");
        File[] fs = dir.listFiles();
        if (fs == null) return out;
        Arrays.sort(fs, (a, b) -> a.getName().compareToIgnoreCase(b.getName()));
        for (File f : fs) {
            String n = f.getName();
            if (!f.isFile() || !n.endsWith(".json") || n.startsWith("__")) continue;
            out.add(n.substring(0, n.length() - 5));
        }
        return out;
    }

    public static List<String> files(String projectPath, String folder) {
        ArrayList<String> out = new ArrayList<>();
        File dir = new File(projectPath == null ? "" : projectPath, folder == null ? "" : folder);
        File[] fs = dir.listFiles();
        if (fs == null) return out;
        Arrays.sort(fs, (a, b) -> a.getName().compareToIgnoreCase(b.getName()));
        for (File f : fs) {
            if (f.isDirectory()) continue;
            String n = f.getName();
            if (n.startsWith(".") || n.startsWith("__")) continue;
            out.add(n);
        }
        return out;
    }

    public static String ident(String name) {
        String s = name == null ? "" : name.trim().toLowerCase(Locale.ROOT).replaceAll("[^a-z0-9._-]+", "-");
        s = s.replaceAll("^-+|-+$", "");
        return s.isEmpty() ? "plugin" : s;
    }

    private static String str(JsonObject o, String k, String def) {
        JsonElement e = o.get(k);
        return e == null || e.isJsonNull() ? def : e.getAsString();
    }

    private static String js(String s) {
        return s.replace("\\", "\\\\").replace("\"", "\\\"");
    }

    private static String readFile(File f) throws Exception {
        try (InputStreamReader r = new InputStreamReader(new FileInputStream(f), StandardCharsets.UTF_8)) {
            StringBuilder b = new StringBuilder();
            char[] buf = new char[4096];
            int n;
            while ((n = r.read(buf)) > 0) b.append(buf, 0, n);
            return b.toString();
        }
    }

    private static void writeFile(File f, String text) throws Exception {
        f.getParentFile().mkdirs();
        try (OutputStreamWriter w = new OutputStreamWriter(new FileOutputStream(f), StandardCharsets.UTF_8)) {
            w.write(text);
        }
    }
}
