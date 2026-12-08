package com.lumina.engine.runtime;

import com.badlogic.gdx.Gdx;
import com.badlogic.gdx.files.FileHandle;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.lumina.engine.runtime.Items.StageImp;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Godot-style Autoload registry. Entries in {@code configs/project.json}:
 * {"autoload":[{"name":"GameState","class":"com.example.GameState"}]}.
 * The class must extend {@link AutoloadScript}; it is created once and can be reached with {@link #get(String)}.
 */
public final class Autoload {
    private Autoload() {}

    private static String projectPath = "";
    private static final LinkedHashMap<String, AutoloadScript> instances = new LinkedHashMap<>();
    private static boolean initialized;

    /** Create the autoloads of this project once, before its first scene script runs. */
    public static synchronized void ensure(StageImp stage, ClassLoader loader) {
        if (stage == null || stage.getProject() == null) return;
        String path = stage.getProject().getPath();
        if (initialized && path.equals(projectPath)) return;
        reset();
        projectPath = path;
        initialized = true;
        ClassLoader use = loader != null ? loader : Autoload.class.getClassLoader();
        try {
            FileHandle f = Gdx.files.absolute(path + "/configs/project.json");
            if (!f.exists()) return;
            JsonObject root = JsonParser.parseString(f.readString()).getAsJsonObject();
            if (!root.has("autoload") || !root.get("autoload").isJsonArray()) return;
            JsonArray list = root.getAsJsonArray("autoload");
            for (JsonElement e : list) {
                if (!e.isJsonObject()) continue;
                JsonObject o = e.getAsJsonObject();
                String name = string(o, "name", "");
                String cls = string(o, "class", "");
                if (name.isEmpty() || cls.isEmpty()) continue;
                try {
                    Class<?> type = Class.forName(cls, true, use);
                    Object made = type.getConstructor().newInstance();
                    if (!(made instanceof AutoloadScript)) {
                        log("Autoload '" + name + "' (" + cls + ") does not extend AutoloadScript");
                        continue;
                    }
                    AutoloadScript script = (AutoloadScript) made;
                    script.stage = stage;
                    instances.put(name, script);
                    script.create();
                } catch (Throwable t) {
                    log("Autoload '" + name + "' failed: " + t);
                }
            }
        } catch (Throwable t) {
            log("Autoload config failed: " + t);
        }
    }

    public static synchronized void update(float delta) {
        if (!initialized || instances.isEmpty()) return;
        for (AutoloadScript script : instances.values()) {
            try { script.update(delta); } catch (Throwable t) { log("Autoload update failed: " + t); }
        }
    }

    public static synchronized void pause() {
        if (!initialized) return;
        for (AutoloadScript script : instances.values()) {
            try { script.pause(); } catch (Throwable t) { log("Autoload pause failed: " + t); }
        }
    }

    public static synchronized void resume() {
        if (!initialized) return;
        for (AutoloadScript script : instances.values()) {
            try { script.resume(); } catch (Throwable t) { log("Autoload resume failed: " + t); }
        }
    }

    /** The autoload instance called {@code name}, or null. */
    @SuppressWarnings("unchecked")
    public static synchronized <T> T get(String name) {
        return (T) instances.get(name);
    }

    public static synchronized boolean has(String name) {
        return instances.containsKey(name);
    }

    public static synchronized void reset() {
        for (AutoloadScript script : instances.values()) {
            try { script.destroy(); } catch (Throwable ignored) {}
        }
        instances.clear();
        initialized = false;
        projectPath = "";
    }

    private static String string(JsonObject o, String key, String def) {
        try { return o.has(key) && !o.get(key).isJsonNull() ? o.get(key).getAsString() : def; }
        catch (Throwable ignored) { return def; }
    }

    private static void log(String msg) {
        try { Gdx.app.error("Autoload", msg); } catch (Throwable ignored) {}
    }
}
