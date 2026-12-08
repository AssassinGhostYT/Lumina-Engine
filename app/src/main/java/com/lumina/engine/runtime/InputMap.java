package com.lumina.engine.runtime;

import com.badlogic.gdx.Gdx;
import com.badlogic.gdx.Input;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.lumina.engine.Helpers.Project;

import java.util.HashMap;
import java.util.Map;

/**
 * Godot-style Input Map: named actions resolved from {@code configs/project.json} ("input" object).
 * Each action is an array of libGDX key codes, for example {"jump":[62],"move_left":[21,29]}.
 * Usable from scene scripts: {@code actionPressed("jump")}, and from behaviors.
 */
public final class InputMap {
    private InputMap() {}

    private static String cachedProject = "";
    private static long cachedStamp = Long.MIN_VALUE;
    private static HashMap<String, int[]> actions = new HashMap<>();

    public static boolean isPressed(Project project, String action) {
        int[] keys = keys(project, action);
        if (keys == null || Gdx.input == null) return false;
        for (int key : keys) {
            try {
                if (key > 0 && Gdx.input.isKeyPressed(key)) return true;
            } catch (Throwable ignored) {}
        }
        return false;
    }

    public static boolean isJustPressed(Project project, String action) {
        int[] keys = keys(project, action);
        if (keys == null || Gdx.input == null) return false;
        for (int key : keys) {
            try {
                if (key > 0 && Gdx.input.isKeyJustPressed(key)) return true;
            } catch (Throwable ignored) {}
        }
        return false;
    }

    /** Key name shown in the editor ("Space", "Shift Left"...). */
    public static String keyName(int code) {
        try {
            return Input.Keys.toString(code);
        } catch (Throwable ignored) {
            return "Key " + code;
        }
    }

    private static int[] keys(Project project, String action) {
        if (project == null || action == null || action.trim().isEmpty()) return null;
        String path = project.getPath();
        long stamp = 0L;
        try { stamp = Gdx.files.absolute(path + "/configs/project.json").lastModified(); } catch (Throwable ignored) {}
        synchronized (InputMap.class) {
            if (!path.equals(cachedProject) || stamp != cachedStamp) {
                cachedProject = path;
                cachedStamp = stamp;
                actions = load(path);
            }
        }
        return actions.get(action);
    }

    private static HashMap<String, int[]> load(String path) {
        HashMap<String, int[]> map = new HashMap<>();
        try {
            String raw = Gdx.files.absolute(path + "/configs/project.json").readString();
            JsonObject root = JsonParser.parseString(raw).getAsJsonObject();
            if (!root.has("input") || !root.get("input").isJsonObject()) return map;
            JsonObject input = root.getAsJsonObject("input");
            for (Map.Entry<String, JsonElement> e : input.entrySet()) {
                if (!e.getValue().isJsonArray()) continue;
                JsonArray arr = e.getValue().getAsJsonArray();
                int[] keys = new int[arr.size()];
                int n = 0;
                for (JsonElement v : arr) {
                    try {
                        int code = v.getAsInt();
                        if (code > 0) keys[n++] = code;
                    } catch (Throwable ignored) {}
                }
                if (n == 0) continue;
                if (n != keys.length) {
                    int[] shorter = new int[n];
                    System.arraycopy(keys, 0, shorter, 0, n);
                    keys = shorter;
                }
                map.put(e.getKey(), keys);
            }
        } catch (Throwable ignored) {}
        return map;
    }
}
