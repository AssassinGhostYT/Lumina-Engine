package com.lumina.engine.ui.modeling;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStreamReader;
import java.io.OutputStreamWriter;
import java.io.Reader;
import java.io.Writer;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;

/** Reads and writes modeling studio scene files in the project's models/studio folder. */
final class StudioSceneIO {
    static final String EXTENSION = "lstudio";
    private static final String FORMAT = "lumina-studio-scene";
    private static final int VERSION = 2;
    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();

    private StudioSceneIO() {}

    static void save(File file, List<StudioObject> objects) throws IOException {
        JsonObject root = new JsonObject();
        root.addProperty("format", FORMAT);
        root.addProperty("version", VERSION);
        JsonArray array = new JsonArray();
        if (objects != null) {
            for (StudioObject o : objects) {
                if (o == null || o.primitive == null) continue;
                JsonObject item = new JsonObject();
                item.addProperty("primitive", o.primitive.id);
                item.addProperty("x", o.x);
                item.addProperty("y", o.y);
                item.addProperty("z", o.z);
                item.addProperty("rotX", o.rotX);
                item.addProperty("rotY", o.rotY);
                item.addProperty("rotZ", o.rotZ);
                item.addProperty("sx", o.sx);
                item.addProperty("sy", o.sy);
                item.addProperty("sz", o.sz);
                if (o.meshEdited && o.mesh != null) {
                    JsonArray vertices = new JsonArray();
                    for (float value : o.mesh.positions) vertices.add(value);
                    item.add("vertices", vertices);
                }
                array.add(item);
            }
        }
        root.add("objects", array);

        File parent = file.getParentFile();
        if (parent != null && !parent.exists()) parent.mkdirs();
        try (Writer writer = new OutputStreamWriter(new FileOutputStream(file), StandardCharsets.UTF_8)) {
            GSON.toJson(root, writer);
        }
    }

    static ArrayList<StudioObject> load(File file) throws IOException {
        JsonObject root;
        try (Reader reader = new InputStreamReader(new FileInputStream(file), StandardCharsets.UTF_8)) {
            JsonElement parsed = JsonParser.parseReader(reader);
            if (parsed == null || !parsed.isJsonObject()) throw new IOException("Invalid scene file");
            root = parsed.getAsJsonObject();
        } catch (RuntimeException e) {
            throw new IOException("Invalid scene file", e);
        }
        if (!root.has("format") || !root.get("format").isJsonPrimitive()
                || !FORMAT.equals(root.get("format").getAsString())) {
            throw new IOException("Unsupported scene format");
        }
        if (!root.has("objects") || !root.get("objects").isJsonArray()) {
            throw new IOException("Missing objects");
        }
        JsonArray array = root.getAsJsonArray("objects");
        ArrayList<StudioObject> out = new ArrayList<>();
        for (JsonElement element : array) {
            if (element == null || !element.isJsonObject()) continue;
            JsonObject item = element.getAsJsonObject();
            String id = string(item, "primitive", "");
            StudioPrimitive primitive = StudioPrimitive.byId(id);
            if (primitive == null) continue;
            StudioObject o = new StudioObject(primitive,
                    finite(item, "x", 0f),
                    finite(item, "y", primitive.offsetY),
                    finite(item, "z", 0f));
            o.rotX = finite(item, "rotX", 0f);
            o.rotY = finite(item, "rotY", 0f);
            o.rotZ = finite(item, "rotZ", 0f);
            o.sx = clampScale(finite(item, "sx", 1f));
            o.sy = clampScale(finite(item, "sy", 1f));
            o.sz = clampScale(finite(item, "sz", 1f));
            float[] vertices = readVertices(item);
            if (vertices != null) o.setMeshPositions(vertices);
            out.add(o);
        }
        return out;
    }

    private static float[] readVertices(JsonObject object) {
        if (!object.has("vertices") || !object.get("vertices").isJsonArray()) return null;
        JsonArray array = object.getAsJsonArray("vertices");
        float[] values = new float[array.size()];
        int i = 0;
        for (JsonElement element : array) {
            if (element == null || !element.isJsonPrimitive()) return null;
            try {
                float value = element.getAsFloat();
                if (!Float.isFinite(value)) return null;
                values[i++] = value;
            } catch (RuntimeException e) {
                return null;
            }
        }
        return values;
    }

    private static String string(JsonObject object, String key, String fallback) {
        try {
            if (!object.has(key) || !object.get(key).isJsonPrimitive()) return fallback;
            return object.get(key).getAsString();
        } catch (RuntimeException e) {
            return fallback;
        }
    }

    private static float finite(JsonObject object, String key, float fallback) {
        try {
            if (!object.has(key) || !object.get(key).isJsonPrimitive()) return fallback;
            float value = object.get(key).getAsFloat();
            return Float.isFinite(value) ? value : fallback;
        } catch (RuntimeException e) {
            return fallback;
        }
    }

    private static float clampScale(float value) {
        if (!Float.isFinite(value)) return 1f;
        if (value < 0.05f) return 0.05f;
        if (value > 50f) return 50f;
        return value;
    }
}
