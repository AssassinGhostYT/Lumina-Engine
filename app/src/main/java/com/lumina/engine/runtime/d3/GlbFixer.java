package com.lumina.engine.runtime.d3;

import com.badlogic.gdx.Gdx;
import com.badlogic.gdx.files.FileHandle;
import com.badlogic.gdx.utils.JsonReader;
import com.badlogic.gdx.utils.JsonValue;
import com.badlogic.gdx.utils.JsonWriter;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.InputStream;
import java.net.URLDecoder;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.StandardCharsets;
import java.util.Locale;

/**
 * Repairs GLB files that gdx-gltf rejects, without touching the original file:
 *
 * <ul>
 *   <li>Images stored with a {@code uri} (an external PNG/JPG next to the GLB or a data: URI) instead of a
 *       {@code bufferView}. gdx-gltf's GLB loader throws "GLB image should have bufferView" for them, while the
 *       glTF spec only allows that in a .gltf package. The image bytes are packed into the BIN chunk.</li>
 *   <li>Skins whose {@code inverseBindMatrices} do not finish every 4x4 with (0, 0, 0, 1). Assimp refuses those
 *       files with "inverseBindMatrices[4] fourth row must be [0, 0, 0, 1]"; the row is normalized.</li>
 * </ul>
 *
 * The repaired copy is cached under the app files ("cache/gltf"), so the models folder stays clean and
 * the original file is never modified. Returns null when the file needs no fix.
 */
final class GlbFixer {
    private static final int MAGIC = 0x46546C67; // "glTF"
    private static final int CHUNK_JSON = 0x4E4F534A;
    private static final int CHUNK_BIN = 0x004E4942;

    private GlbFixer() {
    }

    /** A cached repaired GLB, or null when the file is already fine / cannot be repaired. */
    static FileHandle repair(FileHandle glb) {
        if (glb == null || !glb.exists() || !"glb".equalsIgnoreCase(glb.extension())) return null;
        try {
            byte[] data = glb.readBytes();
            if (data.length < 20 || leInt(data, 0) != MAGIC || leInt(data, 4) != 2) return null;
            int length = Math.min(leInt(data, 8), data.length);
            int jsonOff = -1, jsonLen = 0, binOff = -1, binLen = 0;
            for (int pos = 12; pos + 8 <= length; ) {
                int chunkLen = leInt(data, pos);
                int chunkType = leInt(data, pos + 4);
                pos += 8;
                if (chunkLen < 0 || pos + chunkLen > data.length) break;
                if (chunkType == CHUNK_JSON) {
                    jsonOff = pos;
                    jsonLen = chunkLen;
                } else if (chunkType == CHUNK_BIN) {
                    binOff = pos;
                    binLen = chunkLen;
                }
                pos += chunkLen;
            }
            if (jsonOff < 0) return null;

            JsonValue root = new JsonReader().parse(new String(data, jsonOff, jsonLen, StandardCharsets.UTF_8).trim());
            JsonValue images = root.get("images");
            JsonValue bufferViews = root.get("bufferViews");
            if (bufferViews == null || !bufferViews.isArray()) {
                bufferViews = new JsonValue(JsonValue.ValueType.array);
                root.addChild("bufferViews", bufferViews);
            }
            JsonValue buffers = root.get("buffers");
            if (buffers == null || !buffers.isArray() || buffers.size == 0) {
                buffers = new JsonValue(JsonValue.ValueType.array);
                root.addChild("buffers", buffers);
                buffers.addChild(new JsonValue(JsonValue.ValueType.object));
            }

            ByteArrayOutputStream bin = new ByteArrayOutputStream();
            if (binOff >= 0) bin.write(data, binOff, binLen);
            File base = glb.file().getAbsoluteFile().getParentFile();

            boolean changed = false;
            // Some "GLB" exporters keep buffer 0 as an external .bin: embed it so the repaired copy is self-contained.
            if (binOff < 0 && buffers.size > 0) {
                JsonValue buffer0 = buffers.get(0);
                String buri = buffer0 == null ? null : buffer0.getString("uri", null);
                byte[] ext = null;
                if (buri != null && buri.startsWith("data:")) {
                    int comma = buri.indexOf(',');
                    if (comma > 5) {
                        try {
                            ext = android.util.Base64.decode(buri.substring(comma + 1), android.util.Base64.DEFAULT);
                        } catch (Throwable ignored) {
                            ext = null;
                        }
                    }
                } else if (buri != null && buri.length() > 0) {
                    File target = resolve(base, buri);
                    if (target != null && target.isFile()) ext = readAll(target);
                }
                if (ext != null && ext.length > 0) {
                    bin.write(ext, 0, ext.length);
                    changed = true;
                } else if (buri != null && buri.length() > 0) {
                    // The geometry buffer is external and was not imported: a GLB needs it in the BIN chunk,
                    // so there is nothing valid to repair here. Let the original error surface.
                    return null;
                }
            }

            if (images != null && images.isArray()) {
                for (int i = 0; i < images.size; i++) {
                    JsonValue img = images.get(i);
                    if (img == null || img.get("bufferView") != null) continue;
                    String uri = img.getString("uri", null);
                    byte[] bytes = null;
                    String mime = null;
                    if (uri != null && uri.startsWith("data:")) {
                        int comma = uri.indexOf(',');
                        if (comma > 5) {
                            String meta = uri.substring(5, comma);
                            int semi = meta.indexOf(';');
                            mime = semi >= 0 ? meta.substring(0, semi) : meta;
                            try {
                                bytes = android.util.Base64.decode(uri.substring(comma + 1), android.util.Base64.DEFAULT);
                            } catch (Throwable ignored) {
                                bytes = null;
                            }
                        }
                    } else if (uri != null && uri.length() > 0) {
                        File target = resolve(base, uri);
                        if (target != null && target.isFile()) {
                            bytes = readAll(target);
                            if (bytes != null) mime = mimeOf(target.getName());
                        }
                    }
                    if (bytes == null || bytes.length == 0) {
                        // The texture is not next to the GLB (the user imported only the model): a GLB needs every
                        // image in the BIN chunk. Embed a 1x1 placeholder so the geometry and the skin still load.
                        bytes = placeholderPng();
                        mime = "image/png";
                    }
                    while ((bin.size() & 3) != 0) bin.write(0);
                    int offset = bin.size();
                    bin.write(bytes, 0, bytes.length);
                    JsonValue bv = new JsonValue(JsonValue.ValueType.object);
                    bv.addChild("buffer", new JsonValue(0));
                    bv.addChild("byteOffset", new JsonValue(offset));
                    bv.addChild("byteLength", new JsonValue(bytes.length));
                    bufferViews.addChild(bv);
                    img.remove("uri");
                    if (mime != null) {
                        JsonValue oldMime = img.get("mimeType");
                        if (oldMime != null) oldMime.set(mime);
                        else img.addChild("mimeType", new JsonValue(mime));
                    }
                    img.addChild("bufferView", new JsonValue(bufferViews.size - 1));
                    changed = true;
                }
            }

            byte[] binBytes = bin.toByteArray();
            if (fixInverseBindMatrices(root, bufferViews, binBytes)) changed = true;
            if (!changed) return null;

            
            JsonValue buffer0 = buffers.get(0);
            buffer0.remove("uri");
            JsonValue byteLength = buffer0.get("byteLength");
            if (byteLength != null) byteLength.set((long) binBytes.length, null);
            else buffer0.addChild("byteLength", new JsonValue((long) binBytes.length));

            byte[] json = root.toJson(JsonWriter.OutputType.json).getBytes(StandardCharsets.UTF_8);
            int jsonPad = (json.length + 3) & ~3;
            int binPad = (binBytes.length + 3) & ~3;
            boolean hasBin = binBytes.length > 0;
            int total = 12 + 8 + jsonPad + (hasBin ? 8 + binPad : 0);
            ByteBuffer out = ByteBuffer.allocate(total).order(ByteOrder.LITTLE_ENDIAN);
            out.putInt(MAGIC).putInt(2).putInt(total);
            out.putInt(jsonPad).putInt(CHUNK_JSON).put(json);
            for (int i = json.length; i < jsonPad; i++) out.put((byte) 0x20);
            if (hasBin) {
                out.putInt(binPad).putInt(CHUNK_BIN).put(binBytes);
                for (int i = binBytes.length; i < binPad; i++) out.put((byte) 0);
            }

            String hash = Integer.toHexString((glb.file().getAbsolutePath() + "|" + glb.length() + "|" + glb.lastModified()).hashCode());
            String name = baseName(glb.name()) + "-" + hash + ".glb";
            File cacheDir = new File(Gdx.files.local("cache").file(), "gltf");
            if (!cacheDir.isDirectory() && !cacheDir.mkdirs()) return null;
            File cache = new File(cacheDir, name);
            cache.delete();
            java.io.FileOutputStream fos = new java.io.FileOutputStream(cache);
            try {
                fos.write(out.array(), 0, total);
            } finally {
                fos.close();
            }
            return Gdx.files.absolute(cache.getAbsolutePath());
        } catch (Throwable t) {
            return null;
        }
    }

    /** Normalizes the fourth row of every inverseBindMatrices 4x4 (some exporters write a transposed matrix). */
    private static boolean fixInverseBindMatrices(JsonValue root, JsonValue bufferViews, byte[] bin) {
        JsonValue skins = root.get("skins");
        JsonValue accessors = root.get("accessors");
        if (skins == null || !skins.isArray() || accessors == null || !accessors.isArray()) return false;
        boolean fixed = false;
        try {
            for (int s = 0; s < skins.size; s++) {
                JsonValue skin = skins.get(s);
                if (skin == null) continue;
                int accIndex = skin.getInt("inverseBindMatrices", -1);
                if (accIndex < 0 || accIndex >= accessors.size) continue;
                JsonValue accessor = accessors.get(accIndex);
                if (accessor == null || accessor.get("sparse") != null) continue;
                if (accessor.getInt("componentType", 0) != 5126) continue; // float
                if (!"MAT4".equals(accessor.getString("type", ""))) continue;
                int bvIndex = accessor.getInt("bufferView", -1);
                if (bvIndex < 0 || bvIndex >= bufferViews.size) continue;
                JsonValue bv = bufferViews.get(bvIndex);
                if (bv == null || bv.getInt("buffer", 0) != 0) continue;
                int base = bv.getInt("byteOffset", 0) + accessor.getInt("byteOffset", 0);
                int count = accessor.getInt("count", 0);
                int stride = Math.max(64, bv.getInt("byteStride", 64));
                for (int m = 0; m < count; m++) {
                    int off = base + m * stride;
                    if (off + 64 > bin.length) break;
                    // In glTF (column-major) the bottom row is m[3], m[7], m[11], m[15]; the translation lives in
                    // m[12..14]. Assimp validates exactly those four values.
                    float m3 = f(bin, off + 12);
                    float m7 = f(bin, off + 28);
                    float m11 = f(bin, off + 44);
                    float m15 = f(bin, off + 60);
                    if (m3 == 0f && m7 == 0f && m11 == 0f && m15 == 1f) continue;
                    float m12 = f(bin, off + 48);
                    float m13 = f(bin, off + 52);
                    float m14 = f(bin, off + 56);
                    if (m12 == 0f && m13 == 0f && m14 == 0f && m15 == 1f) {
                        // (0,0,0,1) is in the last COLUMN and the translation in m[3],m[7],m[11]: the exporter wrote
                        // the matrix row-major (transposed). Transposing keeps the bind pose intact.
                        for (int r = 0; r < 4; r++) {
                            for (int c = r + 1; c < 4; c++) {
                                int a = off + (r * 4 + c) * 4;
                                int b = off + (c * 4 + r) * 4;
                                int va = leInt(bin, a);
                                putInt(bin, a, leInt(bin, b));
                                putInt(bin, b, va);
                            }
                        }
                    } else {
                        // Unrecognizable matrix: force a valid affine bottom row so Assimp accepts the file.
                        putInt(bin, off + 12, 0);
                        putInt(bin, off + 28, 0);
                        putInt(bin, off + 44, 0);
                        putInt(bin, off + 60, 0x3F800000); // 1f
                    }
                    fixed = true;
                }
            }
        } catch (Throwable ignored) {
        }
        return fixed;
    }

    private static File resolve(File base, String uri) {
        try {
            String decoded = URLDecoder.decode(uri, "UTF-8");
            if (decoded.startsWith("file:")) return new File(java.net.URI.create(decoded));
            if (decoded.startsWith("//")) return new File(decoded.substring(2));
            if (decoded.startsWith("/")) return new File(decoded);
            return new File(base, decoded);
        } catch (Throwable t) {
            return null;
        }
    }

    private static byte[] readAll(File file) {
        try {
            long len = file.length();
            if (len <= 0 || len > 64L * 1024 * 1024) return null;
            byte[] out = new byte[(int) len];
            InputStream in = new FileInputStream(file);
            try {
                int off = 0;
                while (off < out.length) {
                    int r = in.read(out, off, out.length - off);
                    if (r < 0) break;
                    off += r;
                }
                return off == out.length ? out : null;
            } finally {
                in.close();
            }
        } catch (Throwable t) {
            return null;
        }
    }

    private static String mimeOf(String name) {
        String n = name.toLowerCase(Locale.ROOT);
        if (n.endsWith(".jpg") || n.endsWith(".jpeg")) return "image/jpeg";
        if (n.endsWith(".webp")) return "image/webp";
        if (n.endsWith(".ktx2")) return "image/ktx2";
        return "image/png";
    }

    private static String baseName(String name) {
        int dot = name.lastIndexOf('.');
        return dot > 0 ? name.substring(0, dot) : name;
    }

    /** 1x1 white PNG used for images that point to a file that was not imported with the model. */
    private static byte[] PLACEHOLDER;

    private static byte[] placeholderPng() {
        if (PLACEHOLDER == null)
            PLACEHOLDER = android.util.Base64.decode(
                    "iVBORw0KGgoAAAANSUhEUgAAAAEAAAABCAIAAACQd1PeAAAADElEQVR4nGP4//8/AAX+Av4N70a4AAAAAElFTkSuQmCC",
                    android.util.Base64.DEFAULT);
        return PLACEHOLDER;
    }

    private static int leInt(byte[] b, int i) {
        return (b[i] & 0xFF) | ((b[i + 1] & 0xFF) << 8) | ((b[i + 2] & 0xFF) << 16) | ((b[i + 3] & 0xFF) << 24);
    }

    private static float f(byte[] b, int i) {
        return Float.intBitsToFloat(leInt(b, i));
    }

    private static void putInt(byte[] b, int i, int v) {
        b[i] = (byte) v;
        b[i + 1] = (byte) (v >>> 8);
        b[i + 2] = (byte) (v >>> 16);
        b[i + 3] = (byte) (v >>> 24);
    }
}
