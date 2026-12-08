package com.lumina.engine.Helpers;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import java.io.File;

/** Reads and writes {@code configs/project.json}, the project-wide settings shared by editor and runtime. */
public final class ProjectConfig {
    private ProjectConfig() {}

    public static File file(String projectPath) {
        return new File(projectPath, "configs/project.json");
    }

    public static JsonObject read(String projectPath) {
        if (projectPath == null || projectPath.isEmpty()) return new JsonObject();
        try {
            File f = file(projectPath);
            if (!f.isFile()) return new JsonObject();
            String raw = FileUtil.readFile(f.getAbsolutePath());
            if (raw == null || raw.trim().isEmpty()) return new JsonObject();
            return JsonParser.parseString(raw).getAsJsonObject();
        } catch (Throwable ignored) {
            return new JsonObject();
        }
    }

    public static void write(String projectPath, JsonObject json) {
        if (projectPath == null || projectPath.isEmpty()) return;
        File f = file(projectPath);
        File parent = f.getParentFile();
        if (parent != null) parent.mkdirs();
        FileUtil.writeFile(f.getAbsolutePath(), json == null ? "{}" : json.toString());
    }

    public static JsonObject object(JsonObject parent, String name) {
        if (parent != null && parent.has(name) && parent.get(name).isJsonObject()) {
            return parent.getAsJsonObject(name);
        }
        JsonObject created = new JsonObject();
        if (parent != null) parent.add(name, created);
        return created;
    }

    public static JsonArray array(JsonObject parent, String name) {
        if (parent != null && parent.has(name) && parent.get(name).isJsonArray()) {
            return parent.getAsJsonArray(name);
        }
        JsonArray created = new JsonArray();
        if (parent != null) parent.add(name, created);
        return created;
    }

    public static String string(JsonObject object, String name, String def) {
        try {
            return object != null && object.has(name) && !object.get(name).isJsonNull()
                    ? object.get(name).getAsString() : def;
        } catch (Throwable ignored) {
            return def;
        }
    }

    public static int integer(JsonObject object, String name, int def) {
        try {
            return object != null && object.has(name) ? object.get(name).getAsInt() : def;
        } catch (Throwable ignored) {
            return def;
        }
    }
}
