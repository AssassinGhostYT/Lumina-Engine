package com.lumina.engine.Helpers;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import java.io.File;
import java.util.ArrayList;
import java.util.List;

/** Saved export configurations of a project (Godot-style export presets), stored in configs/export_presets.json. */
public final class ExportPresets {
    public static final String FORMAT_APK = "APK";
    public static final String FORMAT_AAB = "AAB";

    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();

    private ExportPresets() {}

    public static final class Preset {
        public String name = "";
        public String format = FORMAT_APK;
        public String appName = "";
        public String packageName = "";
        public String versionCode = "1";
        public String versionName = "1.0";
        public boolean portrait = false;
        public boolean merge = false;
        public boolean arm = false;
        public String icon = "";

        public boolean aab() {
            return FORMAT_AAB.equalsIgnoreCase(format);
        }

        public String label() {
            return name + " · " + (aab() ? FORMAT_AAB : FORMAT_APK);
        }
    }

    public static File file(String project) {
        return new File(project == null ? "" : project, "configs/export_presets.json");
    }

    public static List<Preset> load(String project) {
        ArrayList<Preset> out = new ArrayList<>();
        if (project == null || project.isEmpty()) return out;
        try {
            File f = file(project);
            if (!f.isFile()) return out;
            String raw = FileUtil.readFile(f.getAbsolutePath());
            if (raw == null || raw.trim().isEmpty()) return out;
            JsonObject root = JsonParser.parseString(raw).getAsJsonObject();
            JsonArray arr = root.has("presets") && root.get("presets").isJsonArray()
                    ? root.getAsJsonArray("presets") : new JsonArray();
            for (int i = 0; i < arr.size(); i++) {
                if (!arr.get(i).isJsonObject()) continue;
                try {
                    Preset p = GSON.fromJson(arr.get(i), Preset.class);
                    if (p != null && p.name != null && !p.name.trim().isEmpty()) {
                        p.name = p.name.trim();
                        p.format = p.aab() ? FORMAT_AAB : FORMAT_APK;
                        out.add(p);
                    }
                } catch (Throwable ignored) {}
            }
        } catch (Throwable ignored) {}
        return out;
    }

    public static Preset find(String project, String name) {
        if (name == null || name.trim().isEmpty()) return null;
        for (Preset p : load(project)) if (name.trim().equals(p.name)) return p;
        return null;
    }

    public static boolean exists(String project, String name) {
        return find(project, name) != null;
    }

    /** Saves a preset, replacing one with the same name. Returns null or a user-facing error. */
    public static String save(String project, Preset preset) {
        if (project == null || project.isEmpty()) return "Project not ready";
        if (preset == null) return "Empty preset";
        String name = preset.name == null ? "" : preset.name.trim();
        if (name.isEmpty()) return "Preset name";
        if (name.length() > 60) return "Preset name is too long";
        preset.name = name;
        preset.format = preset.aab() ? FORMAT_AAB : FORMAT_APK;
        List<Preset> all = load(project);
        int found = -1;
        for (int i = 0; i < all.size(); i++) {
            if (name.equals(all.get(i).name)) {
                found = i;
                break;
            }
        }
        if (found >= 0) all.set(found, preset);
        else all.add(preset);
        return write(project, all);
    }

    public static String delete(String project, String name) {
        if (project == null || project.isEmpty() || name == null) return null;
        List<Preset> all = load(project);
        for (int i = 0; i < all.size(); i++) {
            if (name.trim().equals(all.get(i).name)) {
                all.remove(i);
                return write(project, all);
            }
        }
        return null;
    }

    private static String write(String project, List<Preset> all) {
        try {
            JsonArray arr = new JsonArray();
            for (Preset p : all) arr.add(GSON.toJsonTree(p));
            JsonObject root = new JsonObject();
            root.addProperty("version", 1);
            root.add("presets", arr);
            File f = file(project);
            File parent = f.getParentFile();
            if (parent != null) parent.mkdirs();
            FileUtil.writeFile(f.getAbsolutePath(), GSON.toJson(root));
            return null;
        } catch (Throwable t) {
            return "Could not save the preset: " + t.getMessage();
        }
    }
}
