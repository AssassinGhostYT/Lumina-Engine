package com.lumina.engine.runtime.d3;

import com.badlogic.gdx.files.FileHandle;

import java.util.ArrayList;
import java.util.List;

/**
 * Converts ActorX static mesh files (.pskx / .psk) to Wavefront OBJ.
 * <p>
 * A PSK file is a sequence of tagged chunks. Every chunk starts with a 20-byte
 * id (for example {@code PNTS0000}), followed by three little-endian int32
 * values: a type flag, the size of one record and the number of records. The
 * records follow immediately. This class walks those chunks, rebuilds the
 * triangle mesh and writes an OBJ that the existing Assimp pipeline can load.
 * </p>
 * <p>
 * Only the static mesh is needed; skeleton and animation chunks are skipped.
 * The format has no embedded texture paths, so texturing uses the normal
 * Lumina Engine material / default-texture flow.
 * </p>
 */
public final class PskxConverter {

    private static final int CHUNK_ID_LEN = 20;
    private static final int CHUNK_HEADER = 32;

    /** Unreal is Z-up; OBJ consumers expect Y-up. */
    private static final boolean CONVERT_Z_UP = true;
    /** ActorX front faces have the opposite winding of OBJ. */
    private static final boolean FLIP_WINDING = true;
    /** OBJ texture coordinates have their origin at the bottom left. */
    private static final boolean FLIP_V = true;

    private PskxConverter() {
    }

    /** Converts a PSK file to OBJ text, or returns null when it holds no mesh. */
    public static String convert(FileHandle source) {
        if (source == null || !source.exists()) return null;
        try {
            return convert(source.readBytes(), baseName(source.name()));
        } catch (Throwable t) {
            return null;
        }
    }

    /** Converts PSK bytes to OBJ text, or returns null when it holds no mesh. */
    public static String convert(byte[] data, String name) {
        if (data == null || data.length < CHUNK_HEADER) return null;

        Mesh mesh = new Mesh();
        walkChunks(mesh, data);
        if (mesh.points.isEmpty()) {
            // Not a standard sequential PSK: look for the tags anywhere.
            mesh = new Mesh();
            scanChunks(mesh, data);
        }
        if (mesh.points.isEmpty() || mesh.faces.isEmpty()) return null;
        return writeObj(mesh, name);
    }

    /** Converts {@code source} and writes the OBJ to {@code target}. */
    public static boolean convertToFile(FileHandle source, FileHandle target) {
        String obj = convert(source);
        if (obj == null || obj.length() == 0) return false;
        try {
            target.writeString(obj, false, "UTF-8");
            return true;
        } catch (Throwable t) {
            return false;
        }
    }

    // ------------------------------------------------------------------ parsing

    private static final class Wedge {
        int pointIndex;
        float u;
        float v;
    }

    private static final class Mesh {
        final List<float[]> points = new ArrayList<>();
        final List<Wedge> wedges = new ArrayList<>();
        final List<int[]> faces = new ArrayList<>();
        final List<String> materials = new ArrayList<>();
    }

    /** Walks the PSK chunk list from the first byte. */
    private static void walkChunks(Mesh mesh, byte[] data) {
        int pos = 0;
        while (pos + CHUNK_HEADER <= data.length) {
            int next = parseChunkAt(mesh, data, pos);
            if (next <= pos) break;
            pos = next;
        }
    }

    /**
     * Fallback for files where the first chunk header is not at offset 0:
     * scans for known tag bytes and parses every chunk found.
     */
    private static void scanChunks(Mesh mesh, byte[] data) {
        int pos = 0;
        while (pos + CHUNK_HEADER <= data.length) {
            int next = parseChunkAt(mesh, data, pos);
            if (next > pos) {
                pos = next;
            } else {
                pos++;
            }
        }
    }

    /**
     * Reads one chunk header at {@code pos}. When the id is known its records
     * are parsed; unknown chunks are skipped. Returns the offset after the
     * chunk data, or -1 when the header is not valid at that position.
     */
    private static int parseChunkAt(Mesh mesh, byte[] data, int pos) {
        if (pos < 0 || pos + CHUNK_HEADER > data.length) return -1;
        String id = readAscii(data, pos, CHUNK_ID_LEN).trim();
        if (id.length() == 0) return -1;

        int dataSize = leInt(data, pos + 24);
        int dataCount = leInt(data, pos + 28);
        long total = (long) dataSize * (long) dataCount;
        int start = pos + CHUNK_HEADER;
        if (dataSize < 0 || dataCount < 0 || total < 0) return -1;
        if (total > Integer.MAX_VALUE || start + total > data.length) return -1;

        if (!isKnownTag(id)) {
            // Unknown but well-formed chunk (ACTR header, skeleton, ...): skip it.
            return start + (int) total;
        }

        int size = dataSize;
        if (id.startsWith("PNTS")) {
            parsePoints(mesh, data, start, size, dataCount);
        } else if (id.startsWith("VTXW")) {
            parseWedges(mesh, data, start, size, dataCount);
        } else if (id.startsWith("FACE3200")) {
            parseFaces32(mesh, data, start, size, dataCount);
        } else if (id.startsWith("FACE0000")) {
            parseFaces16(mesh, data, start, size, dataCount);
        } else if (id.startsWith("MATT")) {
            parseMaterials(mesh, data, start, size, dataCount);
        }
        return start + (int) total;
    }

    private static boolean isKnownTag(String id) {
        return id.startsWith("PNTS") || id.startsWith("VTXW") || id.startsWith("FACE") || id.startsWith("MATT");
    }

    private static void parsePoints(Mesh mesh, byte[] data, int start, int size, int count) {
        if (size < 12) return;
        for (int i = 0; i < count; i++) {
            int off = start + i * size;
            if (off + 12 > data.length) break;
            mesh.points.add(new float[]{leFloat(data, off), leFloat(data, off + 4), leFloat(data, off + 8)});
        }
    }

    private static void parseWedges(Mesh mesh, byte[] data, int start, int size, int count) {
        if (size < 12) return;
        for (int i = 0; i < count; i++) {
            int off = start + i * size;
            if (off + 12 > data.length) break;
            Wedge w = new Wedge();
            // The point index is a 16-bit value in ActorX; the high 16 bits are
            // reserved and read as zero, so a 32-bit field keeps the same value.
            w.pointIndex = leShort(data, off);
            w.u = leFloat(data, off + 4);
            w.v = leFloat(data, off + 8);
            mesh.wedges.add(w);
        }
    }

    private static void parseFaces16(Mesh mesh, byte[] data, int start, int size, int count) {
        if (size < 6) return;
        for (int i = 0; i < count; i++) {
            int off = start + i * size;
            if (off + 6 > data.length) break;
            mesh.faces.add(new int[]{leShort(data, off), leShort(data, off + 2), leShort(data, off + 4)});
        }
    }

    private static void parseFaces32(Mesh mesh, byte[] data, int start, int size, int count) {
        if (size < 12) return;
        for (int i = 0; i < count; i++) {
            int off = start + i * size;
            if (off + 12 > data.length) break;
            mesh.faces.add(new int[]{leInt(data, off), leInt(data, off + 4), leInt(data, off + 8)});
        }
    }

    private static void parseMaterials(Mesh mesh, byte[] data, int start, int size, int count) {
        if (size <= 0) return;
        int len = Math.min(size, 64);
        for (int i = 0; i < count; i++) {
            int off = start + i * size;
            if (off + len > data.length) break;
            String name = readAscii(data, off, len).trim();
            int nul = name.indexOf('\0');
            if (nul >= 0) name = name.substring(0, nul).trim();
            mesh.materials.add(name);
        }
    }

    // ------------------------------------------------------------------ output

    private static String writeObj(Mesh mesh, String name) {
        int pointCount = mesh.points.size();
        int wedgeCount = mesh.wedges.size();
        boolean haveUv = wedgeCount > 0;
        StringBuilder obj = new StringBuilder(64 + pointCount * 32 + mesh.faces.size() * 24);

        obj.append("# Converted from ActorX PSK by Lumina Engine\n");
        obj.append("o ").append(sanitize(name)).append('\n');

        for (float[] p : mesh.points) {
            if (CONVERT_Z_UP) {
                obj.append("v ").append(p[0]).append(' ').append(p[2]).append(' ').append(-p[1]).append('\n');
            } else {
                obj.append("v ").append(p[0]).append(' ').append(p[1]).append(' ').append(p[2]).append('\n');
            }
        }

        if (haveUv) {
            for (Wedge w : mesh.wedges) {
                float v = FLIP_V ? 1f - w.v : w.v;
                obj.append("vt ").append(w.u).append(' ').append(v).append('\n');
            }
        }

        int written = 0;
        for (int[] face : mesh.faces) {
            int a = face[0], b = face[1], c = face[2];
            boolean wedgesOk = haveUv && a < wedgeCount && b < wedgeCount && c < wedgeCount;
            boolean pointsOk = a < pointCount && b < pointCount && c < pointCount;
            if (!wedgesOk && !pointsOk) continue;

            int[] v = new int[3];
            int[] t = new int[3];
            if (wedgesOk) {
                for (int k = 0; k < 3; k++) {
                    int wi = face[k];
                    int pi = mesh.wedges.get(wi).pointIndex;
                    if (pi < 0 || pi >= pointCount) {
                        wedgesOk = false;
                        break;
                    }
                    v[k] = pi + 1;
                    t[k] = wi + 1;
                }
            }
            if (!wedgesOk) {
                if (!pointsOk) continue;
                for (int k = 0; k < 3; k++) {
                    v[k] = face[k] + 1;
                    t[k] = face[k] + 1;
                }
            }

            if (FLIP_WINDING) {
                obj.append("f ").append(corner(v[2], haveUv ? t[2] : 0))
                        .append(' ').append(corner(v[1], haveUv ? t[1] : 0))
                        .append(' ').append(corner(v[0], haveUv ? t[0] : 0)).append('\n');
            } else {
                obj.append("f ").append(corner(v[0], haveUv ? t[0] : 0))
                        .append(' ').append(corner(v[1], haveUv ? t[1] : 0))
                        .append(' ').append(corner(v[2], haveUv ? t[2] : 0)).append('\n');
            }
            written++;
        }

        return written == 0 ? null : obj.toString();
    }

    private static String corner(int vertex, int uv) {
        return uv > 0 ? vertex + "/" + uv : Integer.toString(vertex);
    }

    private static String sanitize(String name) {
        if (name == null || name.length() == 0) return "pskx_mesh";
        StringBuilder out = new StringBuilder(name.length());
        for (int i = 0; i < name.length(); i++) {
            char c = name.charAt(i);
            out.append(Character.isLetterOrDigit(c) || c == '_' || c == '-' ? c : '_');
        }
        return out.toString();
    }

    // ------------------------------------------------------------------ bytes

    private static String readAscii(byte[] data, int off, int len) {
        StringBuilder out = new StringBuilder(len);
        int end = Math.min(off + len, data.length);
        for (int i = off; i < end; i++) {
            int c = data[i] & 0xFF;
            if (c == 0) break;
            out.append((char) c);
        }
        return out.toString();
    }

    private static int leShort(byte[] b, int off) {
        return (b[off] & 0xFF) | ((b[off + 1] & 0xFF) << 8);
    }

    private static int leInt(byte[] b, int off) {
        return (b[off] & 0xFF)
                | ((b[off + 1] & 0xFF) << 8)
                | ((b[off + 2] & 0xFF) << 16)
                | ((b[off + 3] & 0xFF) << 24);
    }

    private static float leFloat(byte[] b, int off) {
        return Float.intBitsToFloat(leInt(b, off));
    }

    private static String baseName(String name) {
        if (name == null) return "pskx_mesh";
        int dot = name.lastIndexOf('.');
        return dot > 0 ? name.substring(0, dot) : name;
    }
}
