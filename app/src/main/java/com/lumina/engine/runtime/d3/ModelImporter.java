package com.lumina.engine.runtime.d3;

import com.badlogic.gdx.files.FileHandle;

import java.io.File;

/**
 * Converts the model formats gdx-gltf cannot read to GLB with Assimp (native library "lumina_assimp").
 *
 * <p>The runtime (and the exported game) only needs the generated .glb: gdx-gltf already loads it with bones, skins and
 * animation clips. Conversion happens in the editor at import time, when a raw file is dropped in "models", and before
 * an APK is exported. The native library is optional: an exported game that finds an already converted sibling .glb
 * uses it without loading Assimp.</p>
 *
 * <p>GLB / GLTF are normally loaded directly, but Assimp is also used as a fallback for files gdx-gltf rejects
 * (Draco, meshopt, unsupported required extensions). That fallback writes "name.assimp.glb" next to the original.</p>
 */
public final class ModelImporter {
    private static final ThreadLocal<String> LAST_ERROR = new ThreadLocal<String>();
    private static boolean loaded;
    private static boolean loadTried;
    private static String loadError = "";

    private ModelImporter() {
    }

    /** True for a format Assimp has to convert first. */
    public static boolean isRaw(String name) {
        return ModelFormats.isRaw(name);
    }

    public static boolean isRaw(File file) {
        return file != null && file.isFile() && isRaw(file.getName());
    }

    public static boolean isRaw(FileHandle file) {
        return file != null && isRaw(file.name());
    }

    /** True for every model format Assimp can convert, including GLB / GLTF used as a fallback. */
    public static boolean isConvertible(String name) {
        return ModelFormats.isConvertible(name);
    }

    /** Last conversion error of this thread ("" when the last call succeeded). */
    public static String lastError() {
        String e = LAST_ERROR.get();
        return e == null ? "" : e;
    }

    /**
     * The GLB next to a raw model, converting it when missing or older than the source. Returns null on failure (see
     * {@link #lastError()}). Non-raw files are returned unchanged.
     */
    public static FileHandle convert(FileHandle source) {
        if (source == null || !isRaw(source)) return source;
        LAST_ERROR.set("");
        try {
            File out = convert(source.file());
            return out == null ? null : source.parent().child(out.getName());
        } catch (Throwable t) {
            LAST_ERROR.set(String.valueOf(t));
            return null;
        }
    }

    /** The GLB next to a raw model, converting it when missing or older than the source. */
    public static File convert(File source) {
        if (source == null || !isRaw(source)) return source;
        LAST_ERROR.set("");
        try {
            // Reuse an up to date GLB before decoding / converting anything again.
            File out = new File(parent(source), baseName(source.getName()) + ".glb");
            if (out.isFile() && out.length() > 0 && out.lastModified() >= source.lastModified()) return out;
            // Assimp has no ActorX reader, so .pskx / .psk first become a sibling .obj
            // (static mesh only) and then take the normal Assimp -> GLB path.
            File input = source;
            File intermediate = null;
            if (ModelFormats.isPskx(source.getName())) {
                input = pskxToObj(source);
                if (input == null) return null;
                intermediate = input;
            }
            File result = convertTo(input, out);
            // The OBJ is only a bridge to Assimp: do not leave it in models/ (it would show up as a second model).
            if (result != null && intermediate != null && intermediate.isFile()) intermediate.delete();
            return result;
        } catch (Throwable t) {
            LAST_ERROR.set(String.valueOf(t));
            return null;
        }
    }

    /** Converts a .pskx / .psk to a sibling .obj, reusing an up to date one. Null on failure. */
    private static File pskxToObj(File source) {
        File obj = new File(parent(source), baseName(source.getName()) + ".obj");
        if (obj.isFile() && obj.length() > 0 && obj.lastModified() >= source.lastModified()) return obj;
        if (obj.isFile() && !obj.delete()) {
            LAST_ERROR.set("cannot replace " + obj.getName());
            return null;
        }
        if (!PskxConverter.convertToFile(new FileHandle(source), new FileHandle(obj))) {
            LAST_ERROR.set("cannot convert " + source.getName()
                    + " to OBJ (no static mesh found; only static PSK/PSKX meshes are supported)");
            return null;
        }
        return obj;
    }

    /**
     * Assimp fallback for a GLB / GLTF that gdx-gltf could not load (Draco, meshopt, a required extension, a broken
     * container). The result is a plain, self-contained GLB that gdx-gltf can read.
     */
    public static File convertFallback(File source) {
        if (source == null || !isConvertible(source.getName())) return null;
        LAST_ERROR.set("");
        try {
            File out = new File(parent(source), baseName(source.getName()) + ".assimp.glb");
            return convertTo(source, out);
        } catch (Throwable t) {
            LAST_ERROR.set(String.valueOf(t));
            return null;
        }
    }

    private static File convertTo(File source, File out) {
        if (out.isFile() && out.length() > 0 && out.lastModified() >= source.lastModified()) return out;
        if (!load()) {
            LAST_ERROR.set(loadError);
            return null;
        }
        if (out.isFile() && !out.delete()) {
            LAST_ERROR.set("cannot replace " + out.getName());
            return null;
        }
        String error = nativeConvert(source.getAbsolutePath(), out.getAbsolutePath());
        if (error != null && error.length() > 0) {
            LAST_ERROR.set(error);
            return null;
        }
        if (!out.isFile() || out.length() == 0) {
            LAST_ERROR.set("Assimp produced an empty file");
            return null;
        }
        return out;
    }

    /** True when the folder (recursive) holds at least one raw model. */
    public static boolean hasRaw(File folder) {
        if (folder == null || !folder.isDirectory()) return false;
        File[] files = folder.listFiles();
        if (files == null) return false;
        for (File f : files) {
            if (f.isDirectory()) {
                if (hasRaw(f)) return true;
            } else if (isRaw(f)) return true;
        }
        return false;
    }

    /** Converts every raw model under a folder (recursive). Returns the number of files converted. */
    public static int convertAll(File folder) {
        if (folder == null || !folder.isDirectory()) return 0;
        int count = 0;
        File[] files = folder.listFiles();
        if (files == null) return 0;
        for (File f : files) {
            if (f.isDirectory()) count += convertAll(f);
            else if (isRaw(f) && convert(f) != null) count++;
        }
        return count;
    }

    private static File parent(File file) {
        File parent = file.getAbsoluteFile().getParentFile();
        return parent == null ? new File(".") : parent;
    }

    private static String baseName(String name) {
        int dot = name.lastIndexOf('.');
        return dot > 0 ? name.substring(0, dot) : name;
    }

    private static synchronized boolean load() {
        if (loaded) return true;
        if (loadTried) return false;
        loadTried = true;
        try {
            System.loadLibrary("lumina_assimp");
            loaded = true;
            return true;
        } catch (Throwable first) {
            try {
                // Older debug builds packaged the library with CMake's debug postfix.
                System.loadLibrary("lumina_assimpd");
                loaded = true;
                return true;
            } catch (Throwable second) {
                loadError = "3D model conversion is not available in this build (" + first + ")";
                return false;
            }
        }
    }

    /** Returns null on success or the Assimp error message. */
    private static native String nativeConvert(String input, String output);
}
