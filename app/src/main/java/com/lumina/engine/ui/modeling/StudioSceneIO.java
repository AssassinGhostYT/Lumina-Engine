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
    private static final int VERSION = 4;
    private static final float DEFAULT_ANIMATION_DURATION = 5f;
    private static final int MAX_KEYFRAMES = 500;
    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();

    /** A loaded scene file: objects plus scene-level animation settings. */
    static final class SceneData {
        final ArrayList<StudioObject> objects;
        final float duration;
        final boolean loop;

        SceneData(ArrayList<StudioObject> objects, float duration, boolean loop) {
            this.objects = objects == null ? new ArrayList<>() : objects;
            this.duration = clampRange(Float.isFinite(duration) ? duration : DEFAULT_ANIMATION_DURATION, 0.5f, 600f);
            this.loop = loop;
        }
    }

    private StudioSceneIO() {}

    static void save(File file, List<StudioObject> objects) throws IOException {
        save(file, objects, DEFAULT_ANIMATION_DURATION, true);
    }

    static void save(File file, List<StudioObject> objects, float animationDuration, boolean animationLoop)
            throws IOException {
        JsonObject root = new JsonObject();
        root.addProperty("format", FORMAT);
        root.addProperty("version", VERSION);
        root.addProperty("animationDuration",
                clampRange(Float.isFinite(animationDuration) ? animationDuration : DEFAULT_ANIMATION_DURATION,
                        0.5f, 600f));
        root.addProperty("animationLoop", animationLoop);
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
                item.addProperty("color", o.colorRgb());
                item.addProperty("metallic", o.metallic);
                item.addProperty("roughness", o.roughness);
                item.addProperty("emissive", o.emissive);
                item.addProperty("opacity", o.opacity);
                if (o.texturePath != null && !o.texturePath.isEmpty()) {
                    item.addProperty("texture", o.texturePath);
                }
                if (o.primitive == StudioPrimitive.CAMERA) {
                    if (o.cameraActive) item.addProperty("cameraActive", true);
                }
                if (isLight(o.primitive)) {
                    item.addProperty("lightColor", o.lightColorRgb());
                    item.addProperty("lightIntensity", o.lightIntensity);
                }
                if (o.primitive == StudioPrimitive.TEXT_3D || !PrimitiveGeometry.DEFAULT_TEXT.equals(o.text)) {
                    item.addProperty("text", o.text);
                }
                if (o.name != null && !o.name.trim().isEmpty()) {
                    item.addProperty("name", StudioImport.sanitizeName(o.name));
                }
                if (!o.visible) item.addProperty("visible", false);
                if (o.locked) item.addProperty("locked", true);
                if (!o.keyframes.isEmpty()) {
                    JsonArray keys = new JsonArray();
                    for (StudioKeyframe key : o.keyframes) {
                        if (key == null) continue;
                        JsonObject k = new JsonObject();
                        k.addProperty("time", key.time);
                        k.addProperty("x", key.x);
                        k.addProperty("y", key.y);
                        k.addProperty("z", key.z);
                        k.addProperty("rotX", key.rotX);
                        k.addProperty("rotY", key.rotY);
                        k.addProperty("rotZ", key.rotZ);
                        k.addProperty("sx", key.sx);
                        k.addProperty("sy", key.sy);
                        k.addProperty("sz", key.sz);
                        keys.add(k);
                    }
                    if (keys.size() > 0) item.add("keyframes", keys);
                }
                if (o.meshEdited && o.mesh != null) {
                    JsonArray vertices = new JsonArray();
                    for (float value : o.mesh.positions) vertices.add(value);
                    item.add("vertices", vertices);
                    if (o.meshTopologyEdited) {
                        JsonArray faces = new JsonArray();
                        for (int[] face : o.mesh.faces) {
                            JsonArray polygon = new JsonArray();
                            for (int vertex : face) polygon.add(vertex);
                            faces.add(polygon);
                        }
                        item.add("faces", faces);
                        item.addProperty("smooth", o.mesh.smooth);
                    }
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
        return loadData(file).objects;
    }

    static SceneData loadData(File file) throws IOException {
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
        int version = 2;
        if (root.has("version") && root.get("version").isJsonPrimitive()) {
            try {
                version = root.get("version").getAsInt();
            } catch (RuntimeException e) {
                throw new IOException("Invalid scene version", e);
            }
        }
        if (version < 2 || version > VERSION) throw new IOException("Unsupported scene version");
        if (!root.has("objects") || !root.get("objects").isJsonArray()) {
            throw new IOException("Missing objects");
        }
        float duration = clampRange(finite(root, "animationDuration", DEFAULT_ANIMATION_DURATION), 0.5f, 600f);
        boolean loop = bool(root, "animationLoop", true);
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

            int color = readColor(item, "color", -1);
            if (color >= 0) o.setColorRgb(color);
            o.metallic = clamp01(finite(item, "metallic", o.metallic));
            o.roughness = clamp01(finite(item, "roughness", o.roughness));
            o.emissive = clamp01(finite(item, "emissive", o.emissive));
            o.opacity = clamp01(finite(item, "opacity", o.opacity));
            o.texturePath = sanitizeTexturePath(string(item, "texture", ""));
            if (item.has("text")) o.text = StudioObject.sanitizeText(string(item, "text", o.text));
            if (isLight(primitive)) {
                int lightColor = readColor(item, "lightColor", -1);
                if (lightColor >= 0) o.setLightColorRgb(lightColor);
                o.lightIntensity = clampRange(finite(item, "lightIntensity", o.lightIntensity), 0f, 20f);
            }
            if (primitive == StudioPrimitive.CAMERA) {
                o.cameraActive = bool(item, "cameraActive", false);
            }
            if (item.has("name")) o.name = StudioImport.sanitizeName(string(item, "name", ""));
            o.visible = bool(item, "visible", true);
            o.locked = bool(item, "locked", false);
            readKeyframes(item, o);

            float[] vertices = readVertices(item);
            int[][] faces = readFaces(item);
            boolean loadedTopology = false;
            if (vertices != null && faces != null) {
                loadedTopology = o.setMeshTopology(vertices, faces, bool(item, "smooth", false));
            }
            if (!loadedTopology && vertices != null) o.setMeshPositions(vertices);
            if (primitive == StudioPrimitive.IMPORTED) {
                // Imported meshes always carry explicit topology and cannot be regenerated.
                if (!loadedTopology || o.mesh == null) continue;
            }
            out.add(o);
        }
        return new SceneData(out, duration, loop);
    }

    private static void readKeyframes(JsonObject item, StudioObject o) {
        if (!item.has("keyframes") || !item.get("keyframes").isJsonArray()) return;
        JsonArray keys = item.getAsJsonArray("keyframes");
        int count = Math.min(keys.size(), MAX_KEYFRAMES);
        for (int i = 0; i < count; i++) {
            JsonElement element = keys.get(i);
            if (element == null || !element.isJsonObject()) continue;
            JsonObject k = element.getAsJsonObject();
            if (!k.has("time")) continue;
            float rawTime = finite(k, "time", -1f);
            if (rawTime < 0f) continue;
            float time = StudioKeyframe.clampTime(rawTime);
            StudioKeyframe key = new StudioKeyframe(time, null);
            key.x = finite(k, "x", 0f);
            key.y = finite(k, "y", 0f);
            key.z = finite(k, "z", 0f);
            key.rotX = finite(k, "rotX", 0f);
            key.rotY = finite(k, "rotY", 0f);
            key.rotZ = finite(k, "rotZ", 0f);
            key.sx = clampScale(finite(k, "sx", 1f));
            key.sy = clampScale(finite(k, "sy", 1f));
            key.sz = clampScale(finite(k, "sz", 1f));
            o.addKeyframe(key);
        }
    }

    private static boolean isLight(StudioPrimitive primitive) {
        return primitive == StudioPrimitive.POINT_LIGHT
                || primitive == StudioPrimitive.SUN_LIGHT
                || primitive == StudioPrimitive.AREA_LIGHT;
    }

    private static float[] readVertices(JsonObject object) {
        if (!object.has("vertices") || !object.get("vertices").isJsonArray()) return null;
        JsonArray array = object.getAsJsonArray("vertices");
        if (array.size() < 9 || array.size() % 3 != 0 || array.size() > 600000) return null;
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

    private static int[][] readFaces(JsonObject object) {
        if (!object.has("faces") || !object.get("faces").isJsonArray()) return null;
        JsonArray array = object.getAsJsonArray("faces");
        if (array.size() == 0 || array.size() > 200000) return null;
        int[][] faces = new int[array.size()][];
        int fi = 0;
        for (JsonElement element : array) {
            if (element == null || !element.isJsonArray()) return null;
            JsonArray polygon = element.getAsJsonArray();
            if (polygon.size() < 3 || polygon.size() > 10000) return null;
            int[] face = new int[polygon.size()];
            int vi = 0;
            for (JsonElement vertex : polygon) {
                if (vertex == null || !vertex.isJsonPrimitive()) return null;
                try {
                    int index = vertex.getAsInt();
                    if (index < 0) return null;
                    face[vi++] = index;
                } catch (RuntimeException e) {
                    return null;
                }
            }
            faces[fi++] = face;
        }
        return faces;
    }

    private static String sanitizeTexturePath(String value) {
        if (value == null) return "";
        String v = value.trim().replace('\\', '/');
        if (v.isEmpty() || v.length() > 300 || v.indexOf('\0') >= 0) return "";
        if (!v.startsWith("/")) v = "/" + v;
        if (v.contains("..")) return "";
        return v;
    }

    private static String string(JsonObject object, String key, String fallback) {
        try {
            if (!object.has(key) || !object.get(key).isJsonPrimitive()) return fallback;
            return object.get(key).getAsString();
        } catch (RuntimeException e) {
            return fallback;
        }
    }

    private static boolean bool(JsonObject object, String key, boolean fallback) {
        try {
            if (!object.has(key) || !object.get(key).isJsonPrimitive()) return fallback;
            return object.get(key).getAsBoolean();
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

    private static int readColor(JsonObject object, String key, int fallback) {
        if (!object.has(key) || !object.get(key).isJsonPrimitive()) return fallback;
        JsonElement element = object.get(key);
        try {
            if (element.getAsJsonPrimitive().isString()) {
                String text = element.getAsString().trim();
                if (text.startsWith("#")) text = text.substring(1);
                if (text.startsWith("0x") || text.startsWith("0X")) text = text.substring(2);
                if (text.length() != 6) return fallback;
                return Integer.parseInt(text, 16) & 0xFFFFFF;
            }
            return element.getAsInt() & 0xFFFFFF;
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

    private static float clamp01(float value) {
        if (!Float.isFinite(value)) return 0f;
        if (value < 0f) return 0f;
        if (value > 1f) return 1f;
        return value;
    }

    private static float clampRange(float value, float min, float max) {
        if (!Float.isFinite(value)) return min;
        if (value < min) return min;
        if (value > max) return max;
        return value;
    }
}
