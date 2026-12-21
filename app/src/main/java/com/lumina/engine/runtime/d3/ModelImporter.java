package com.lumina.engine.runtime.d3;

import com.badlogic.gdx.files.FileHandle;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import java.io.BufferedInputStream;
import java.io.BufferedOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.util.Enumeration;
import java.util.Locale;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;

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
    /** Serializes native conversions: two heavy imports at once would double the memory peak. */
    private static final Object CONVERT_LOCK = new Object();
    /** GLB / GLTF above these limits is optimized through Assimp before gdx-gltf loads it. */
    private static final long HEAVY_GLTF_BYTES = 12L * 1024L * 1024L;
    private static final long HEAVY_GLTF_TRIANGLES = 150000L;
    private static final long HEAVY_IMAGE_BYTES = 2L * 1024L * 1024L;
    private static final long HEAVY_IMAGE_TOTAL_BYTES = 4L * 1024L * 1024L;
    /**
     * Native Assimp pre-optimization keeps the whole scene in native memory before writing a GLB. Moderately
     * large models (for example ~400k triangles with ~20 MB of textures) load directly through the streaming
     * gdx-gltf loader with far less peak memory than the native pass, so only very dense meshes take the native
     * route.
     */
    private static final long NATIVE_OPT_TRIANGLES = 700000L;
    private static final long NATIVE_OPT_VERTICES = 1500000L;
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
            if (isCurrentOutput(source, out)) return out;
            // Assimp has no ActorX reader, so .pskx / .psk first become a sibling .obj
            // (static mesh only) and then take the normal Assimp -> GLB path.
            File input = source;
            File intermediate = null;
            File archiveDir = null;
            try {
                if (ModelFormats.isPskx(source.getName())) {
                    input = pskxToObj(source);
                    if (input == null) return null;
                    intermediate = input;
                } else {
                    // Some exporters (Meshy) deliver a .fbx that is really a ZIP with the FBX and textures inside.
                    File[] archiveTemp = new File[1];
                    input = unpackArchivedModel(source, archiveTemp);
                    archiveDir = archiveTemp[0];
                }
                File result = convertTo(input, out);
                // The OBJ is only a bridge to Assimp: do not leave it in models/ (it would show up as a second model).
                if (result != null && intermediate != null && intermediate.isFile()) intermediate.delete();
                return result;
            } finally {
                if (archiveDir != null) deleteTree(archiveDir);
            }
        } catch (Throwable t) {
            LAST_ERROR.set(String.valueOf(t));
            return null;
        }
    }

    /**
     * Some exporters (Meshy) deliver a .fbx that is really a ZIP holding the FBX and its textures. Detect it by
     * the ZIP magic bytes and extract it to a temporary folder, keeping relative paths so the FBX texture
     * references still resolve. Returns {@code source} unchanged when it is not a ZIP. {@code cleanup[0]}
     * receives the temporary folder to remove after conversion.
     */
    static File unpackArchivedModel(File source, File[] cleanup) throws IOException {
        if (cleanup != null) cleanup[0] = null;
        if (!isZipFile(source)) return source;
        File temp = createTempDir(source);
        try {
            File chosen = null;
            long chosenScore = Long.MIN_VALUE;
            String outerExt = ModelFormats.extension(source.getName());
            String rootPath = temp.getCanonicalPath() + File.separator;
            try (ZipFile zip = new ZipFile(source)) {
                Enumeration<? extends ZipEntry> entries = zip.entries();
                while (entries.hasMoreElements()) {
                    ZipEntry entry = entries.nextElement();
                    if (entry.isDirectory()) continue;
                    String name = safeEntryName(entry.getName());
                    if (name.length() == 0 || isJunkEntry(name)) continue;
                    File dest = new File(temp, name).getCanonicalFile();
                    if (!dest.getPath().startsWith(rootPath)) continue;
                    File parent = dest.getParentFile();
                    if (parent != null && !parent.exists() && !parent.mkdirs() && !parent.isDirectory())
                        throw new IOException("cannot create " + parent.getName());
                    try (InputStream in = new BufferedInputStream(zip.getInputStream(entry), 64 * 1024);
                         OutputStream out = new BufferedOutputStream(new FileOutputStream(dest), 64 * 1024)) {
                        copy(in, out);
                    }
                    if (ModelFormats.isConvertible(name)) {
                        long size = Math.max(0L, entry.getSize());
                        long score = (ModelFormats.extension(name).equals(outerExt) ? (1L << 62) : 0L) + size;
                        if (chosen == null || score > chosenScore) {
                            chosen = dest;
                            chosenScore = score;
                        }
                    }
                }
            }
            if (chosen == null) throw new IOException("ZIP archive does not contain a 3D model");
            if (cleanup != null) cleanup[0] = temp;
            return chosen;
        } catch (IOException | RuntimeException e) {
            deleteTree(temp);
            throw e;
        }
    }

    private static boolean isZipFile(File file) {
        try (InputStream in = new FileInputStream(file)) {
            int a = in.read(), b = in.read(), c = in.read(), d = in.read();
            return a == 'P' && b == 'K'
                    && ((c == 3 && d == 4) || (c == 5 && d == 6) || (c == 7 && d == 8));
        } catch (IOException e) {
            return false;
        }
    }

    private static File createTempDir(File source) throws IOException {
        String tmp = System.getProperty("java.io.tmpdir");
        File base = tmp == null || tmp.length() == 0 ? null : new File(tmp);
        if (base == null || !base.isDirectory() || !base.canWrite()) base = parent(source);
        File dir = File.createTempFile("lumina_model_", "", base);
        if (!dir.delete() || !dir.mkdirs()) {
            deleteTree(dir);
            throw new IOException("cannot create a temporary folder for " + source.getName());
        }
        return dir;
    }

    private static String safeEntryName(String raw) throws IOException {
        if (raw == null) return "";
        String name = raw.replace('\\', '/');
        if (name.indexOf('\0') >= 0 || name.startsWith("/")) throw new IOException("unsafe ZIP entry");
        StringBuilder out = new StringBuilder(name.length());
        for (String part : name.split("/")) {
            if (part.length() == 0 || ".".equals(part)) continue;
            if ("..".equals(part)) throw new IOException("unsafe ZIP entry");
            if (out.length() > 0) out.append('/');
            out.append(part);
        }
        return out.toString();
    }

    private static boolean isJunkEntry(String name) {
        return name.startsWith("__MACOSX/") || name.equals(".DS_Store") || name.endsWith("/.DS_Store")
                || name.startsWith("._") || name.contains("/._");
    }

    private static void copy(InputStream in, OutputStream out) throws IOException {
        byte[] buffer = new byte[64 * 1024];
        int n;
        while ((n = in.read(buffer)) != -1) {
            if (n > 0) out.write(buffer, 0, n);
        }
    }

    private static void deleteTree(File file) {
        if (file == null || !file.exists()) return;
        File[] children = file.listFiles();
        if (children != null) for (File child : children) deleteTree(child);
        file.delete();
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
     * A heavy GLB / GLTF is pre-simplified and its large embedded textures shrunk to a sibling
     * {@code name.assimp.glb} before gdx-gltf decodes it. Small models are returned untouched.
     * Returns the original file when optimization is not needed or not possible.
     */
    public static File optimizedGltf(File source) {
        if (source == null || !source.isFile() || !ModelFormats.isGltf(source.getName())) return source;
        if (!isHeavyGltf(source)) return source;
        if (!needsNativeOptimization(source)) return source;
        LAST_ERROR.set("");
        try {
            File out = new File(parent(source), baseName(source.getName()) + ".assimp.glb");
            File result = convertTo(source, out);
            return result != null ? result : source;
        } catch (Throwable t) {
            LAST_ERROR.set(String.valueOf(t));
            return source;
        }
    }

    /**
     * True only when a model is dense enough that the native Assimp pre-pass (which holds the full scene in
     * native memory) is still worth its peak cost. Moderate models (up to 700k triangles / 1.5M vertices) load
     * directly with the streaming gdx-gltf loader instead. Unreadable headers return false so the normal
     * loader reports the real error.
     */
    static boolean needsNativeOptimization(File source) {
        if (source == null || !source.isFile() || !ModelFormats.isGltf(source.getName())) return false;
        if (source.getName().toLowerCase(Locale.ROOT).endsWith(".assimp.glb")) return false;
        String json = ModelFormats.readJson(new FileHandle(source));
        if (json == null || json.isEmpty()) return false;
        try {
            JsonElement parsed = JsonParser.parseString(json);
            if (parsed == null || !parsed.isJsonObject()) return false;
            JsonObject root = parsed.getAsJsonObject();
            JsonArray accessors = array(root, "accessors");
            JsonArray meshes = array(root, "meshes");
            long triangles = 0;
            long vertices = 0;
            if (meshes != null) {
                for (JsonElement meshEl : meshes) {
                    if (meshEl == null || !meshEl.isJsonObject()) continue;
                    JsonArray prims = array(meshEl.getAsJsonObject(), "primitives");
                    if (prims == null) continue;
                    for (JsonElement primEl : prims) {
                        if (primEl == null || !primEl.isJsonObject()) continue;
                        JsonObject prim = primEl.getAsJsonObject();
                        int mode = 4;
                        if (prim.has("mode") && prim.get("mode").isJsonPrimitive()) {
                            try { mode = prim.get("mode").getAsInt(); } catch (Throwable ignored) { }
                        }
                        long vertexCount = -1;
                        if (prim.has("attributes") && prim.get("attributes").isJsonObject()) {
                            JsonObject attrs = prim.getAsJsonObject("attributes");
                            if (attrs.has("POSITION") && attrs.get("POSITION").isJsonPrimitive()) {
                                try { vertexCount = accessorCount(accessors, attrs.get("POSITION").getAsInt()); }
                                catch (Throwable ignored) { vertexCount = -1; }
                            }
                        }
                        if (vertexCount > 0) {
                            vertices += vertexCount;
                            if (vertices > NATIVE_OPT_VERTICES) return true;
                        }
                        long count = -1;
                        if (prim.has("indices") && prim.get("indices").isJsonPrimitive()) {
                            try { count = accessorCount(accessors, prim.get("indices").getAsInt()); }
                            catch (Throwable ignored) { count = -1; }
                        } else if (vertexCount > 0) {
                            count = vertexCount;
                        }
                        if (count <= 0) continue;
                        if (mode == 4) triangles += count / 3;
                        else if (mode == 5 || mode == 6) triangles += Math.max(0, count - 2);
                        if (triangles > NATIVE_OPT_TRIANGLES) return true;
                    }
                }
            }
        } catch (Throwable ignored) {
            return false;
        }
        return false;
    }

    /**
     * True when a GLB / GLTF is too dense or carries textures too large for the mobile loader to decode
     * directly. Uses the header JSON only: triangle counts from the accessors and image sizes from the
     * buffer views / sibling files.
     */
    static boolean isHeavyGltf(File source) {
        if (source == null || !source.isFile() || !ModelFormats.isGltf(source.getName())) return false;
        String lower = source.getName().toLowerCase(Locale.ROOT);
        if (lower.endsWith(".assimp.glb")) return false;
        if (source.length() > HEAVY_GLTF_BYTES) return true;
        String json = ModelFormats.readJson(new FileHandle(source));
        if (json == null || json.isEmpty()) return false;
        try {
            JsonElement parsed = JsonParser.parseString(json);
            if (parsed == null || !parsed.isJsonObject()) return false;
            JsonObject root = parsed.getAsJsonObject();
            JsonArray accessors = array(root, "accessors");
            long triangles = 0;
            JsonArray meshes = array(root, "meshes");
            if (meshes != null) {
                for (JsonElement meshEl : meshes) {
                    if (meshEl == null || !meshEl.isJsonObject()) continue;
                    JsonArray prims = array(meshEl.getAsJsonObject(), "primitives");
                    if (prims == null) continue;
                    for (JsonElement primEl : prims) {
                        if (primEl == null || !primEl.isJsonObject()) continue;
                        JsonObject prim = primEl.getAsJsonObject();
                        int mode = 4;
                        if (prim.has("mode") && prim.get("mode").isJsonPrimitive()) {
                            try { mode = prim.get("mode").getAsInt(); } catch (Throwable ignored) { }
                        }
                        if (mode != 4) continue;
                        long count = -1;
                        if (prim.has("indices") && prim.get("indices").isJsonPrimitive()) {
                            try { count = accessorCount(accessors, prim.get("indices").getAsInt()); }
                            catch (Throwable ignored) { count = -1; }
                        }
                        if (count < 0 && prim.has("attributes") && prim.get("attributes").isJsonObject()) {
                            JsonObject attrs = prim.getAsJsonObject("attributes");
                            if (attrs.has("POSITION") && attrs.get("POSITION").isJsonPrimitive()) {
                                try { count = accessorCount(accessors, attrs.get("POSITION").getAsInt()); }
                                catch (Throwable ignored) { count = -1; }
                            }
                        }
                        if (count >= 3) triangles += count / 3;
                        if (triangles > HEAVY_GLTF_TRIANGLES) return true;
                    }
                }
            }
            JsonArray images = array(root, "images");
            JsonArray views = array(root, "bufferViews");
            long imageBytes = 0;
            if (images != null) {
                for (JsonElement imageEl : images) {
                    if (imageEl == null || !imageEl.isJsonObject()) continue;
                    JsonObject image = imageEl.getAsJsonObject();
                    long bytes = 0;
                    if (image.has("bufferView") && image.get("bufferView").isJsonPrimitive()) {
                        try { bytes = viewLength(views, image.get("bufferView").getAsInt()); }
                        catch (Throwable ignored) { bytes = 0; }
                    } else if (image.has("uri") && image.get("uri").isJsonPrimitive()) {
                        String uri = image.get("uri").getAsString();
                        if (uri != null && uri.startsWith("data:")) {
                            bytes = (long) uri.length() * 3L / 4L;
                        } else if (uri != null && uri.length() > 0) {
                            File external = externalTexture(source, uri);
                            if (external != null) bytes = external.length();
                        }
                    }
                    if (bytes > HEAVY_IMAGE_BYTES) return true;
                    imageBytes += bytes;
                    if (imageBytes > HEAVY_IMAGE_TOTAL_BYTES) return true;
                }
            }
        } catch (Throwable ignored) {
            return false;
        }
        return false;
    }

    private static JsonArray array(JsonObject obj, String key) {
        if (obj == null || !obj.has(key)) return null;
        JsonElement el = obj.get(key);
        return el != null && el.isJsonArray() ? el.getAsJsonArray() : null;
    }

    private static long accessorCount(JsonArray accessors, int index) {
        if (accessors == null || index < 0 || index >= accessors.size()) return -1;
        JsonElement el = accessors.get(index);
        if (el == null || !el.isJsonObject()) return -1;
        JsonObject o = el.getAsJsonObject();
        if (!o.has("count") || !o.get("count").isJsonPrimitive()) return -1;
        try { return o.get("count").getAsLong(); } catch (Throwable t) { return -1; }
    }

    private static long viewLength(JsonArray views, int index) {
        if (views == null || index < 0 || index >= views.size()) return 0;
        JsonElement el = views.get(index);
        if (el == null || !el.isJsonObject()) return 0;
        JsonObject o = el.getAsJsonObject();
        if (!o.has("byteLength") || !o.get("byteLength").isJsonPrimitive()) return 0;
        try { return o.get("byteLength").getAsLong(); } catch (Throwable t) { return 0; }
    }

    private static File externalTexture(File source, String uri) {
        try {
            String[] candidates = {uri, uri.replace("%20", " "), uri.replace('\\', '/')};
            for (String value : candidates) {
                File f = new File(parent(source), value);
                if (f.isFile()) return f;
            }
        } catch (Throwable ignored) {
        }
        return null;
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
        synchronized (CONVERT_LOCK) {
            if (isCurrentOutput(source, out)) return out;
            // Outputs created before the mesh/texture optimizer existed have no marker: rebuild them once.
            File marker = optimizedMarker(out);
            if (out.isFile() && !out.delete()) {
                LAST_ERROR.set("cannot replace " + out.getName());
                return null;
            }
            if (marker.isFile() && !marker.delete()) {
                LAST_ERROR.set("cannot replace " + marker.getName());
                return null;
            }
            if (!load()) {
                LAST_ERROR.set(loadError);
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
            try {
                marker.createNewFile();
            } catch (IOException e) {
                out.delete();
                LAST_ERROR.set("cannot write " + marker.getName());
                return null;
            }
            if (!marker.isFile()) {
                out.delete();
                LAST_ERROR.set("cannot write " + marker.getName());
                return null;
            }
            return out;
        }
    }

    /** Up-to-date converted output that was produced by the current optimizer. */
    private static boolean isCurrentOutput(File source, File out) {
        return out.isFile() && out.length() > 0 && out.lastModified() >= source.lastModified()
                && optimizedMarker(out).isFile();
    }

    private static File optimizedMarker(File out) {
        return new File(parent(out), out.getName() + ".opt");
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

    /** True when a folder holds a raw model to convert or a heavy GLB / GLTF to optimize. */
    public static boolean hasPending(File folder) {
        if (folder == null || !folder.isDirectory()) return false;
        File[] files = folder.listFiles();
        if (files == null) return false;
        for (File f : files) {
            if (f.isDirectory()) {
                if (hasPending(f)) return true;
            } else if (isRaw(f) || isHeavyGltf(f)) {
                return true;
            }
        }
        return false;
    }

    /**
     * Prepares every model under a folder for loading: converts raw formats and optimizes heavy
     * GLB / GLTF files. Returns the number of files prepared.
     */
    public static int prepareAll(File folder) {
        if (folder == null || !folder.isDirectory()) return 0;
        int count = 0;
        File[] files = folder.listFiles();
        if (files == null) return 0;
        for (File f : files) {
            if (f.isDirectory()) count += prepareAll(f);
            else if (isRaw(f)) {
                if (convert(f) != null) count++;
            } else if (isHeavyGltf(f)) {
                File out = optimizedGltf(f);
                if (out != null && !out.equals(f) && out.isFile()) count++;
            }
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
