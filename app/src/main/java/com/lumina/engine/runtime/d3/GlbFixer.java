package com.lumina.engine.runtime.d3;

import com.badlogic.gdx.Gdx;
import com.badlogic.gdx.files.FileHandle;
import com.badlogic.gdx.utils.JsonReader;
import com.badlogic.gdx.utils.JsonValue;
import com.badlogic.gdx.utils.JsonWriter;

import java.io.BufferedOutputStream;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.io.RandomAccessFile;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.util.Locale;

/**
 * Repairs GLB files that gdx-gltf / Assimp reject, without touching the original file:
 *
 * <ul>
 *   <li>Materials whose texture info uses an invalid {@code texCoord} (exporters write {@code -1}, a string or
 *       an out-of-range index). Assimp refuses the JSON with "texCoord was not of type uint" and gdx-gltf looks
 *       for UV set -1. The value is normalized to the default UV set 0; transforms stored inside
 *       {@code KHR_texture_transform} are included.</li>
 *   <li>Normal maps attached to materials whose primitives do not carry the requested UV set. gdx-gltf throws
 *       "UVs not found for normal map" at load time, so the unusable normal map is removed from that material
 *       (base color and other maps stay untouched).</li>
 *   <li>Images stored with a {@code uri} (an external PNG/JPG next to the GLB or a data: URI) instead of a
 *       {@code bufferView}. gdx-gltf's GLB loader throws "GLB image should have bufferView" for them, while the
 *       glTF spec only allows that in a .gltf package. The image bytes are packed into the BIN chunk.</li>
 *   <li>Skins whose {@code inverseBindMatrices} do not finish every 4x4 with (0, 0, 0, 1). Assimp refuses those
 *       files with "inverseBindMatrices[4] fourth row must be [0, 0, 0, 1]"; the row is normalized.</li>
 * </ul>
 *
 * <p>JSON-only repairs stream the original BIN chunk straight to the cached copy, so even a 100 MB model is
 * never copied twice in memory. The repaired copy is cached under the app files ("cache/gltf"), so the models
 * folder stays clean. Returns null when the file needs no fix.</p>
 */
final class GlbFixer {
    private static final int MAGIC = 0x46546C67; // "glTF"
    private static final int CHUNK_JSON = 0x4E4F534A;
    private static final int CHUNK_BIN = 0x004E4942;
    private static final long MAX_JSON_BYTES = 64L * 1024 * 1024;
    private static final long MAX_BIN_BYTES = 256L * 1024 * 1024;
    /** Bump when repair semantics change so previously cached copies are rebuilt. */
    private static final String CACHE_VERSION = "v3";
    private static final byte[] EMPTY = new byte[0];

    private GlbFixer() {
    }

    /** A cached repaired GLB, or null when the file is already fine / cannot be repaired. */
    static FileHandle repair(FileHandle glb) {
        if (glb == null || !glb.exists() || !"glb".equalsIgnoreCase(glb.extension())) return null;
        RandomAccessFile raf = null;
        try {
            File source = glb.file().getAbsoluteFile();
            long fileLength = source.length();
            if (fileLength < 20) return null;
            raf = new RandomAccessFile(source, "r");
            byte[] headerBytes = new byte[12];
            raf.readFully(headerBytes);
            if (leInt(headerBytes, 0) != MAGIC || leInt(headerBytes, 4) != 2) return null;
            long declared = leInt(headerBytes, 8) & 0xFFFFFFFFL;
            long length = Math.min(declared, fileLength);
            long jsonOff = -1, jsonLen = 0, binOff = -1, binLen = 0;
            byte[] chunkHeaderBytes = new byte[8];
            for (long pos = 12; pos + 8 <= length; ) {
                raf.seek(pos);
                raf.readFully(chunkHeaderBytes);
                long chunkLen = leInt(chunkHeaderBytes, 0) & 0xFFFFFFFFL;
                int chunkType = leInt(chunkHeaderBytes, 4);
                pos += 8;
                if (pos + chunkLen > length || pos + chunkLen > fileLength) break;
                if (chunkType == CHUNK_JSON) {
                    jsonOff = pos;
                    jsonLen = chunkLen;
                } else if (chunkType == CHUNK_BIN) {
                    binOff = pos;
                    binLen = chunkLen;
                }
                pos += chunkLen;
            }
            if (jsonOff < 0 || jsonLen <= 0 || jsonLen > MAX_JSON_BYTES) return null;

            byte[] jsonBytes = new byte[(int) jsonLen];
            raf.seek(jsonOff);
            raf.readFully(jsonBytes);
            JsonValue root = new JsonReader().parse(new String(jsonBytes, StandardCharsets.UTF_8).trim());
            jsonBytes = null;
            if (root == null || !root.isObject()) return null;

            boolean changed = false;
            if (normalizeTexCoords(root)) changed = true;

            JsonValue images = root.get("images");
            JsonValue bufferViews = root.get("bufferViews");
            JsonValue buffers = root.get("buffers");
            boolean hasBuffers = buffers != null && buffers.isArray() && buffers.size > 0;

            boolean needBin = false;
            boolean externalBuffer = false;
            if (hasBuffers) {
                JsonValue buffer0 = buffers.get(0);
                String buri = buffer0 == null ? null : buffer0.getString("uri", null);
                if (binOff < 0 && buri != null && buri.length() > 0) {
                    needBin = true;
                    externalBuffer = true;
                }
            }
            boolean imagesNeedEmbed = false;
            if (images != null && images.isArray()) {
                for (int i = 0; i < images.size; i++) {
                    JsonValue img = images.get(i);
                    if (img != null && img.get("bufferView") == null) {
                        needBin = true;
                        imagesNeedEmbed = true;
                    }
                }
            }
            JsonValue skins = root.get("skins");
            boolean hasSkins = skins != null && skins.isArray() && skins.size > 0;
            if (hasSkins) needBin = true;

            // Normal maps are checked after texCoord normalization; primitives without the needed UV set drop them.
            if (stripUnsupportedNormalMaps(root)) changed = true;

            byte[] bin = null;
            if (needBin && binOff >= 0 && binLen > 0) {
                if (binLen > MAX_BIN_BYTES) return null;
                bin = new byte[(int) binLen];
                raf.seek(binOff);
                raf.readFully(bin);
            }

            boolean binChanged = false;
            ByteArrayOutputStream binOut = null;
            File base = source.getParentFile();

            if (needBin) {
                if (hasSkins && fixInverseBindMatrices(root, bufferViews, bin == null ? EMPTY : bin)) {
                    binChanged = true;
                    changed = true;
                }
                if (externalBuffer && hasBuffers) {
                    JsonValue buffer0 = buffers.get(0);
                    String buri = buffer0 == null ? null : buffer0.getString("uri", null);
                    byte[] ext = readUriBytes(buri, base);
                    // The geometry buffer is external and was not imported: a GLB needs it in the BIN chunk,
                    // so there is nothing valid to repair here. Let the original error surface.
                    if (ext == null || ext.length == 0) return null;
                    binOut = newBinOut(bin);
                    binOut.write(ext, 0, ext.length);
                    binChanged = true;
                    changed = true;
                }
                if (imagesNeedEmbed && images != null && images.isArray()) {
                    if (bufferViews == null || !bufferViews.isArray()) {
                        bufferViews = new JsonValue(JsonValue.ValueType.array);
                        root.addChild("bufferViews", bufferViews);
                    }
                    if (buffers == null || !buffers.isArray() || buffers.size == 0) {
                        buffers = new JsonValue(JsonValue.ValueType.array);
                        root.addChild("buffers", buffers);
                        buffers.addChild(new JsonValue(JsonValue.ValueType.object));
                        hasBuffers = true;
                    }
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
                                    bytes = android.util.Base64.decode(uri.substring(comma + 1),
                                            android.util.Base64.DEFAULT);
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
                            // The texture is not next to the GLB (the user imported only the model): a GLB needs
                            // every image in the BIN chunk. Embed a 1x1 placeholder so geometry and skin still load.
                            bytes = placeholderPng();
                            mime = "image/png";
                        }
                        if (binOut == null) binOut = newBinOut(bin);
                        while ((binOut.size() & 3) != 0) binOut.write(0);
                        int offset = binOut.size();
                        binOut.write(bytes, 0, bytes.length);
                        JsonValue bv = new JsonValue(JsonValue.ValueType.object);
                        bv.addChild("buffer", new JsonValue(0));
                        bv.addChild("byteOffset", new JsonValue((long) offset));
                        bv.addChild("byteLength", new JsonValue((long) bytes.length));
                        bufferViews.addChild(bv);
                        img.remove("uri");
                        if (mime != null) {
                            JsonValue oldMime = img.get("mimeType");
                            if (oldMime != null) oldMime.set(mime);
                            else img.addChild("mimeType", new JsonValue(mime));
                        }
                        img.addChild("bufferView", new JsonValue((long) (bufferViews.size - 1)));
                        binChanged = true;
                        changed = true;
                    }
                }
            }

            if (!changed) return null;

            byte[] binBytes = null;
            long outputBinLen = 0;
            if (binChanged) {
                binBytes = binOut != null ? binOut.toByteArray() : bin;
                outputBinLen = binBytes == null ? 0 : binBytes.length;
                if (hasBuffers) {
                    JsonValue buffer0 = buffers.get(0);
                    if (buffer0 != null) {
                        buffer0.remove("uri");
                        JsonValue byteLength = buffer0.get("byteLength");
                        if (byteLength != null) byteLength.set(outputBinLen, null);
                        else buffer0.addChild("byteLength", new JsonValue(outputBinLen));
                    }
                }
            } else if (binOff >= 0 && binLen > 0) {
                outputBinLen = binLen;
            }

            byte[] json = root.toJson(JsonWriter.OutputType.json).getBytes(StandardCharsets.UTF_8);
            long jsonPad = (json.length + 3L) & ~3L;
            long binPad = (outputBinLen + 3L) & ~3L;
            boolean hasBin = outputBinLen > 0;
            long total = 12 + 8 + jsonPad + (hasBin ? 8 + binPad : 0);
            if (total > 0x7FFFFFFFL) return null;

            String hash = Integer.toHexString((source.getAbsolutePath() + "|" + glb.length() + "|"
                    + glb.lastModified() + "|" + CACHE_VERSION).hashCode());
            String name = baseName(glb.name()) + "-" + hash + ".glb";
            File cacheDir = new File(Gdx.files.local("cache").file(), "gltf");
            if (!cacheDir.isDirectory() && !cacheDir.mkdirs()) return null;
            File cache = new File(cacheDir, name);
            cache.delete();
            try (BufferedOutputStream out = new BufferedOutputStream(new FileOutputStream(cache), 64 * 1024)) {
                out.write(intBytes(MAGIC));
                out.write(intBytes(2));
                out.write(intBytes((int) total));
                out.write(intBytes((int) jsonPad));
                out.write(intBytes(CHUNK_JSON));
                out.write(json);
                for (long i = json.length; i < jsonPad; i++) out.write(0x20);
                if (hasBin) {
                    out.write(intBytes((int) binPad));
                    out.write(intBytes(CHUNK_BIN));
                    if (binChanged) {
                        out.write(binBytes, 0, binBytes.length);
                        for (long i = binBytes.length; i < binPad; i++) out.write(0);
                    } else {
                        raf.seek(binOff);
                        long remaining = binLen;
                        byte[] buffer = new byte[64 * 1024];
                        while (remaining > 0) {
                            int read = raf.read(buffer, 0, (int) Math.min(buffer.length, remaining));
                            if (read < 0) throw new java.io.IOException("unexpected end of GLB");
                            out.write(buffer, 0, read);
                            remaining -= read;
                        }
                        for (long i = binLen; i < binPad; i++) out.write(0);
                    }
                }
            } catch (Throwable t) {
                cache.delete();
                throw t;
            }
            return Gdx.files.absolute(cache.getAbsolutePath());
        } catch (Throwable t) {
            return null;
        } finally {
            if (raf != null) {
                try {
                    raf.close();
                } catch (Throwable ignored) {
                }
            }
        }
    }

    private static ByteArrayOutputStream newBinOut(byte[] bin) {
        ByteArrayOutputStream out = new ByteArrayOutputStream((bin == null ? 0 : bin.length) + 64 * 1024);
        if (bin != null && bin.length > 0) out.write(bin, 0, bin.length);
        return out;
    }

    /** Reads a data: URI or a file relative to the GLB. Returns null when it cannot be read. */
    private static byte[] readUriBytes(String uri, File base) {
        if (uri == null || uri.length() == 0) return null;
        if (uri.startsWith("data:")) {
            int comma = uri.indexOf(',');
            if (comma > 5) {
                try {
                    return android.util.Base64.decode(uri.substring(comma + 1), android.util.Base64.DEFAULT);
                } catch (Throwable ignored) {
                    return null;
                }
            }
            return null;
        }
        File target = resolve(base, uri);
        return target != null && target.isFile() ? readAll(target) : null;
    }

    /** Normalizes invalid {@code texCoord} values (negative, non-integer, string, out of range) to UV set 0. */
    private static boolean normalizeTexCoords(JsonValue node) {
        if (node == null) return false;
        boolean changed = false;
        if (node.isObject()) {
            JsonValue texCoord = node.get("texCoord");
            if (texCoord != null && !isValidTexCoord(texCoord)) {
                texCoord.set(0L, null);
                changed = true;
            }
        }
        if (node.isObject() || node.isArray()) {
            for (JsonValue child = node.child; child != null; child = child.next) {
                if (normalizeTexCoords(child)) changed = true;
            }
        }
        return changed;
    }

    private static boolean isValidTexCoord(JsonValue value) {
        double d;
        try {
            if (value.isLong()) d = value.asLong();
            else if (value.isDouble()) d = value.asDouble();
            else if (value.isString()) d = Double.parseDouble(value.asString().trim());
            else return false;
        } catch (Throwable t) {
            return false;
        }
        int i = (int) d;
        return i == d && i >= 0 && i <= 7;
    }

    /**
     * Removes normal maps from materials whose primitives lack the UV set the normal map samples. gdx-gltf throws
     * "UVs not found for normal map" instead of rendering such a mesh, which made defective assets unloadable.
     */
    private static boolean stripUnsupportedNormalMaps(JsonValue root) {
        JsonValue materials = root.get("materials");
        JsonValue meshes = root.get("meshes");
        if (materials == null || !materials.isArray() || meshes == null || !meshes.isArray()) return false;
        int count = materials.size;
        long[] uvMasks = new long[count];
        boolean[] used = new boolean[count];
        for (JsonValue mesh = meshes.child; mesh != null; mesh = mesh.next) {
            if (mesh == null || !mesh.isObject()) continue;
            JsonValue primitives = mesh.get("primitives");
            if (primitives == null || !primitives.isArray()) continue;
            for (JsonValue prim = primitives.child; prim != null; prim = prim.next) {
                if (prim == null || !prim.isObject()) continue;
                JsonValue matEl = prim.get("material");
                if (matEl == null || !matEl.isNumber()) continue;
                int mat = matEl.asInt();
                if (mat < 0 || mat >= count) continue;
                long mask = 0L;
                JsonValue attrs = prim.get("attributes");
                if (attrs != null && attrs.isObject()) {
                    for (JsonValue attr = attrs.child; attr != null; attr = attr.next) {
                        String name = attr.name;
                        if (name == null || !name.startsWith("TEXCOORD_")) continue;
                        try {
                            int set = Integer.parseInt(name.substring(9));
                            if (set >= 0 && set < 64) mask |= 1L << set;
                        } catch (Throwable ignored) {
                        }
                    }
                }
                if (!used[mat]) {
                    used[mat] = true;
                    uvMasks[mat] = mask;
                } else {
                    uvMasks[mat] &= mask;
                }
            }
        }
        boolean changed = false;
        for (int i = 0; i < count; i++) {
            JsonValue material = materials.get(i);
            if (material == null || !material.isObject()) continue;
            JsonValue normal = material.get("normalTexture");
            if (normal == null || !normal.isObject()) continue;
            int uv = effectiveTexCoord(normal);
            if (uv < 0 || (used[i] && (uv >= 64 || (uvMasks[i] & (1L << uv)) == 0L))) {
                material.remove("normalTexture");
                changed = true;
            }
        }
        return changed;
    }

    private static int effectiveTexCoord(JsonValue texInfo) {
        int tc = texCoordOrInvalid(texInfo.get("texCoord"), 0);
        JsonValue extensions = texInfo.get("extensions");
        if (extensions != null && extensions.isObject()) {
            JsonValue transform = extensions.get("KHR_texture_transform");
            if (transform != null && transform.isObject()) {
                JsonValue override = transform.get("texCoord");
                if (override != null) tc = texCoordOrInvalid(override, -1);
            }
        }
        return tc;
    }

    private static int texCoordOrInvalid(JsonValue value, int missing) {
        if (value == null) return missing;
        try {
            if (value.isNumber()) {
                double d = value.asDouble();
                int i = (int) d;
                return i == d ? i : -1;
            }
            if (value.isString()) return Integer.parseInt(value.asString().trim());
        } catch (Throwable ignored) {
        }
        return -1;
    }

    /** Normalizes the fourth row of every inverseBindMatrices 4x4 (some exporters write a transposed matrix). */
    private static boolean fixInverseBindMatrices(JsonValue root, JsonValue bufferViews, byte[] bin) {
        JsonValue skins = root.get("skins");
        JsonValue accessors = root.get("accessors");
        if (skins == null || !skins.isArray() || accessors == null || !accessors.isArray()
                || bufferViews == null || !bufferViews.isArray() || bin == null) return false;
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

    private static byte[] intBytes(int value) {
        return new byte[]{(byte) value, (byte) (value >>> 8), (byte) (value >>> 16), (byte) (value >>> 24)};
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
