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

            boolean changed = false;
            if (images != null && images.isArray()) {
                File base = glb.file().getAbsoluteFile().getParentFile();
                for (int i = 0; i < images.size; i++) {
                    JsonValue img = images.get(i);
                    if (img == null || img.get("bufferView") != null) continue;
                    String uri = img.getString("uri", null);
                    if (uri == null || uri.length() == 0) continue;
                    byte[] bytes = null;
                    String mime = null;
                    if (uri.startsWith("data:")) {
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
                    } else {
                        File target = resolve(base, uri);
                        if (target != null && target.isFile()) {
                            bytes = readAll(target);
                            if (bytes != null) mime = mimeOf(target.getName());
                        }
                    }
                    if (bytes == null || bytes.length == 0) continue;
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

            // Final structural validation
            JsonValue images = root.get('images');
            JsonValue bufferViews = root.get('bufferViews');
            if (images != null && images.isArray() && bufferViews == null) {
                bufferViews = new JsonValue(JsonValue.ValueType.array);
                root.addChild('bufferViews', bufferViews);
            }
            
            JsonValue buffer0 = buffers.get(0);
            buffer0.remove("uri");
            JsonValue byteLength = buffer0.get("byteLength");
            if (byteLength != null) byteLength.set(String.valueOf(binBytes.length));
            else buffer0.addChild("byteLength", new JsonValue(String.valueOf(binBytes.length)));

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
                    float x = Float.intBitsToFloat(leInt(bin, off + 48));
                    float y = Float.intBitsToFloat(leInt(bin, off + 52));
                    float z = Float.intBitsToFloat(leInt(bin, off + 56));
                    float w = Float.intBitsToFloat(leInt(bin, off + 60));
                    if (x != 0f || y != 0f || z != 0f || w != 1f) {
                        putInt(bin, off + 48, 0);
                        putInt(bin, off + 52, 0);
                        putInt(bin, off + 56, 0);
                        putInt(bin, off + 60, 0x3F800000); // 1f
                        fixed = true;
                    }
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

    private static int leInt(byte[] b, int i) {
        return (b[i] & 0xFF) | ((b[i + 1] & 0xFF) << 8) | ((b[i + 2] & 0xFF) << 16) | ((b[i + 3] & 0xFF) << 24);
    }

    private static void putInt(byte[] b, int i, int v) {
        b[i] = (byte) v;
        b[i + 1] = (byte) (v >>> 8);
        b[i + 2] = (byte) (v >>> 16);
        b[i + 3] = (byte) (v >>> 24);
    }
}
