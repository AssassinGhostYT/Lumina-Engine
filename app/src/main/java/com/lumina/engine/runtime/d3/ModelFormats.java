package com.lumina.engine.runtime.d3;
import java.util.regex.Pattern;

import com.badlogic.gdx.files.FileHandle;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.util.LinkedHashSet;
import java.util.Locale;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * One list for every place that accepts a 3D model: the file browser, the property pickers, the
 * importer and the runtime loader. glTF / GLB are loaded directly by gdx-gltf; every other format
 * is converted to GLB with Assimp first.
 */
public final class ModelFormats {
    /** Extensions offered by the model pickers (without the dot). */
    public static final String[] EXTENSIONS = {
            "glb", "gltf", "fbx", "obj", "blend", "dae", "3ds", "pskx", "psk", "3mf", "ac", "amf", "ase", "assbin",
            "b3d", "cob", "csm", "dxf", "ifc", "irr", "lwo", "lws", "md2", "md3", "md5mesh", "ms3d",
            "ndo", "off", "ogex", "ogre", "ply", "q3o", "q3s", "raw", "sib", "smd", "stl", "ter", "x", "x3d"
    };

    private static final Set<String> MODELS = new LinkedHashSet<String>();
    private static final Set<String> RAW = new LinkedHashSet<String>();
    private static final Set<String> GLTF = new LinkedHashSet<String>();
    private static final Set<String> UNSUPPORTED_GLTF = new LinkedHashSet<String>();
    private static final Pattern QUOTED = Pattern.compile("\"([^\"]+)\"");

    static {
        for (String ext : EXTENSIONS) MODELS.add(ext);
        GLTF.add("glb");
        GLTF.add("gltf");
        for (String ext : EXTENSIONS) if (!GLTF.contains(ext)) RAW.add(ext);
        UNSUPPORTED_GLTF.add("KHR_draco_mesh_compression");
        UNSUPPORTED_GLTF.add("EXT_meshopt_compression");
        UNSUPPORTED_GLTF.add("KHR_texture_basisu");
        UNSUPPORTED_GLTF.add("EXT_texture_webp");
    }

    private ModelFormats() {
    }

    public static boolean isModel(String name) {
        return !extension(name).isEmpty();
    }

    /** A format gdx-gltf loads directly (.glb / .gltf). */
    public static boolean isGltf(String name) {
        return GLTF.contains(extension(name));
    }

    public static boolean isGltf(FileHandle file) {
        return file != null && isGltf(file.name());
    }

    /** A format that has to be converted to GLB with Assimp before gdx-gltf can load it. */
    public static boolean isRaw(String name) {
        return RAW.contains(extension(name));
    }

    public static boolean isRaw(FileHandle file) {
        return file != null && isRaw(file.name());
    }

    /** ActorX PSK / PSKX static mesh files, converted to OBJ before Assimp runs. */
    public static boolean isPskx(String name) {
        String ext = extension(name);
        return "pskx".equals(ext) || "psk".equals(ext);
    }

    public static boolean isPskx(FileHandle file) {
        return file != null && isPskx(file.name());
    }

    /** Any model file the importer can accept, including GLB / GLTF used as an Assimp fallback. */
    public static boolean isConvertible(String name) {
        return MODELS.contains(extension(name));
    }

    public static String extension(String name) {
        if (name == null) return "";
        int dot = name.lastIndexOf('.');
        if (dot < 0 || dot == name.length() - 1) return "";
        return name.substring(dot + 1).toLowerCase(Locale.ROOT);
    }

    public static String extension(FileHandle file) {
        return file == null ? "" : extension(file.name());
    }

    /** Human readable list for an error message. */
    public static String list() {
        return ".glb, .gltf, .fbx, .obj, .blend, .dae, .3ds, .stl, .ply, .x, .lwo, .smd, .ms3d, .pskx, .psk, ...";
    }

    /**
     * Required glTF extensions that gdx-gltf cannot decode. A GLB using Draco / meshopt / KTX2
     * must go through the Assimp fallback, or be re-exported without compression.
     */
    public static String unsupportedRequired(FileHandle file) {
        String json = readJson(file);
        if (json.isEmpty()) return "";
        Set<String> required = quotedArray(json, "extensionsRequired");
        if (required.isEmpty()) return "";
        StringBuilder out = new StringBuilder();
        for (String ext : required) {
            if (!UNSUPPORTED_GLTF.contains(ext)) continue;
            if (out.length() > 0) out.append(", ");
            out.append(ext);
        }
        return out.toString();
    }

    private static String readJson(FileHandle file) {
        if (file == null) return "";
        String ext = extension(file);
        try (InputStream in = file.read()) {
            if ("glb".equals(ext)) {
                byte[] header = new byte[20];
                if (!readFully(in, header, header.length)) return "";
                if (leInt(header, 0) != 0x46546C67) return "";
                int jsonLength = leInt(header, 12);
                if (jsonLength <= 0 || leInt(header, 16) != 0x4E4F534A) return "";
                int size = Math.min(jsonLength, 4 * 1024 * 1024);
                byte[] json = new byte[size];
                if (!readFully(in, json, size)) return "";
                return new String(json, "UTF-8");
            }
            if ("gltf".equals(ext)) {
                ByteArrayOutputStream out = new ByteArrayOutputStream();
                byte[] buffer = new byte[8192];
                int total = 0, read;
                while (total < 4 * 1024 * 1024 && (read = in.read(buffer)) > 0) {
                    int n = Math.min(read, 4 * 1024 * 1024 - total);
                    out.write(buffer, 0, n);
                    total += n;
                }
                return out.toString("UTF-8");
            }
        } catch (Throwable ignored) {
        }
        return "";
    }

    private static boolean readFully(InputStream in, byte[] data, int length) throws java.io.IOException {
        int off = 0;
        while (off < length) {
            int n = in.read(data, off, length - off);
            if (n < 0) return false;
            off += n;
        }
        return true;
    }

    private static int leInt(byte[] b, int off) {
        return (b[off] & 255) | ((b[off + 1] & 255) << 8) | ((b[off + 2] & 255) << 16) | ((b[off + 3] & 255) << 24);
    }

    private static Set<String> quotedArray(String json, String key) {
        Set<String> out = new LinkedHashSet<String>();
        int keyAt = json.indexOf("\"" + key + "\"");
        if (keyAt < 0) return out;
        int start = json.indexOf('[', keyAt);
        if (start < 0) return out;
        int end = json.indexOf(']', start);
        if (end < 0) return out;
        Matcher m = QUOTED.matcher(json.substring(start + 1, end));
        while (m.find()) out.add(m.group(1));
        return out;
    }
}
