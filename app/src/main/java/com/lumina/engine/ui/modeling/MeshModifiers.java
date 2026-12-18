package com.lumina.engine.ui.modeling;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.Map;

/**
 * Pure-Java destructive mesh modifiers: mirror, array, solidify and smooth/flat shading.
 * Every modifier returns a new EditableMesh with a bumped revision.
 */
final class MeshModifiers {
    private MeshModifiers() {}

    static EditableMesh mirror(EditableMesh mesh, int axis, boolean merge) {
        if (mesh == null || mesh.positions.length < 9 || mesh.faces.length == 0) return null;
        if (axis < 0 || axis > 2) return null;
        Builder b = new Builder(mesh.primitive, mesh.smooth);
        HashMap<Long, Integer> weld = merge ? new HashMap<>() : null;
        int count = mesh.vertexCount();
        int[] original = new int[count];
        int[] mirrored = new int[count];
        for (int i = 0; i < count; i++) {
            int o = i * 3;
            float x = mesh.positions[o], y = mesh.positions[o + 1], z = mesh.positions[o + 2];
            original[i] = merge ? b.addWelded(weld, x, y, z) : b.add(x, y, z);
            float mx = axis == 0 ? -x : x;
            float my = axis == 1 ? -y : y;
            float mz = axis == 2 ? -z : z;
            mirrored[i] = merge ? b.addWelded(weld, mx, my, mz) : b.add(mx, my, mz);
        }
        if (b.overflow) return null;
        for (int[] face : mesh.faces) {
            if (face == null || face.length < 3) continue;
            b.addFace(remap(face, original));
        }
        for (int[] face : mesh.faces) {
            if (face == null || face.length < 3) continue;
            int[] m = remap(face, mirrored);
            b.addFace(reverse(m));
        }
        EditableMesh out = b.build();
        if (out != null) out.revision = mesh.revision + 1;
        return out;
    }

    static EditableMesh array(EditableMesh mesh, int count, float dx, float dy, float dz) {
        if (mesh == null || mesh.positions.length < 9 || mesh.faces.length == 0) return null;
        if (!Float.isFinite(dx) || !Float.isFinite(dy) || !Float.isFinite(dz)) return null;
        int n = Math.max(2, Math.min(64, count));
        dx = clampOffset(dx);
        dy = clampOffset(dy);
        dz = clampOffset(dz);
        if (Math.abs(dx) + Math.abs(dy) + Math.abs(dz) < 1e-5f) return null;
        Builder b = new Builder(mesh.primitive, mesh.smooth);
        int vc = mesh.vertexCount();
        ArrayList<int[]> copies = new ArrayList<>();
        for (int c = 0; c < n; c++) {
            int[] map = new int[vc];
            float ox = dx * c, oy = dy * c, oz = dz * c;
            for (int i = 0; i < vc; i++) {
                int o = i * 3;
                map[i] = b.add(mesh.positions[o] + ox, mesh.positions[o + 1] + oy, mesh.positions[o + 2] + oz);
            }
            copies.add(map);
            if (b.overflow) return null;
        }
        for (int c = 0; c < copies.size(); c++) {
            int[] map = copies.get(c);
            for (int[] face : mesh.faces) {
                if (face == null || face.length < 3) continue;
                b.addFace(remap(face, map));
            }
        }
        EditableMesh out = b.build();
        if (out != null) out.revision = mesh.revision + 1;
        return out;
    }

    static EditableMesh solidify(EditableMesh mesh, float thickness) {
        if (mesh == null || mesh.positions.length < 9 || mesh.faces.length == 0) return null;
        if (!Float.isFinite(thickness)) return null;
        float t = Math.max(0.01f, Math.min(2.0f, Math.abs(thickness)));
        Builder b = new Builder(mesh.primitive, mesh.smooth);
        int vc = mesh.vertexCount();
        float[][] faceNormals = new float[mesh.faces.length][];
        float[][] vertexNormals = new float[vc][];
        for (int v = 0; v < vc; v++) vertexNormals[v] = new float[]{0f, 0f, 0f};
        for (int f = 0; f < mesh.faces.length; f++) {
            int[] face = mesh.faces[f];
            if (face == null || face.length < 3) continue;
            float[] n = faceNormal(mesh, face);
            faceNormals[f] = n;
            for (int v : face) {
                if (v < 0 || v >= vc) continue;
                vertexNormals[v][0] += n[0];
                vertexNormals[v][1] += n[1];
                vertexNormals[v][2] += n[2];
            }
        }
        int[] outer = new int[vc];
        int[] inner = new int[vc];
        for (int i = 0; i < vc; i++) {
            int o = i * 3;
            float px = mesh.positions[o], py = mesh.positions[o + 1], pz = mesh.positions[o + 2];
            outer[i] = b.add(px, py, pz);
            float[] n = normalize(vertexNormals[i][0], vertexNormals[i][1], vertexNormals[i][2]);
            inner[i] = b.add(px - n[0] * t, py - n[1] * t, pz - n[2] * t);
        }
        if (b.overflow) return null;
        HashMap<Long, Integer> edgeCount = new HashMap<>();
        for (int[] face : mesh.faces) {
            if (face == null || face.length < 3) continue;
            for (int i = 0; i < face.length; i++) {
                int a = face[i], c = face[(i + 1) % face.length];
                long key = edgeKey(a, c, vc);
                Integer prev = edgeCount.get(key);
                edgeCount.put(key, prev == null ? 1 : prev + 1);
            }
        }
        for (int[] face : mesh.faces) {
            if (face == null || face.length < 3) continue;
            b.addFace(remap(face, outer));
        }
        for (int[] face : mesh.faces) {
            if (face == null || face.length < 3) continue;
            b.addFace(reverse(remap(face, inner)));
        }
        for (int[] face : mesh.faces) {
            if (face == null || face.length < 3) continue;
            for (int i = 0; i < face.length; i++) {
                int a = face[i], c = face[(i + 1) % face.length];
                if (a == c || a < 0 || c < 0 || a >= vc || c >= vc) continue;
                Integer count = edgeCount.get(edgeKey(a, c, vc));
                if (count == null || count != 1) continue;
                b.addFace(new int[]{outer[a], outer[c], inner[c], inner[a]});
            }
        }
        EditableMesh out = b.build();
        if (out != null) out.revision = mesh.revision + 1;
        return out;
    }

    static EditableMesh setSmooth(EditableMesh mesh, boolean smooth) {
        if (mesh == null || mesh.faces.length == 0) return null;
        EditableMesh out = EditableMesh.fromPolygons(mesh.primitive, mesh.positions, mesh.faces, smooth);
        if (out != null) out.revision = mesh.revision + 1;
        return out;
    }

    /** True when every edge of the mesh is shared by exactly two polygons. */
    static boolean isClosed(EditableMesh mesh) {
        if (mesh == null || mesh.faces.length == 0) return false;
        int vc = mesh.vertexCount();
        HashMap<Long, Integer> counts = new HashMap<>();
        for (int[] face : mesh.faces) {
            if (face == null || face.length < 3) continue;
            for (int i = 0; i < face.length; i++) {
                int a = face[i], c = face[(i + 1) % face.length];
                if (a == c || a < 0 || c < 0 || a >= vc || c >= vc) return false;
                long key = edgeKey(a, c, vc);
                Integer prev = counts.get(key);
                counts.put(key, prev == null ? 1 : prev + 1);
            }
        }
        if (counts.isEmpty()) return false;
        for (Integer count : counts.values()) {
            if (count == null || count != 2) return false;
        }
        return true;
    }

    private static float clampOffset(float value) {
        if (value < -100f) return -100f;
        if (value > 100f) return 100f;
        return value;
    }

    private static float[] faceNormal(EditableMesh mesh, int[] face) {
        float nx = 0f, ny = 0f, nz = 0f;
        for (int i = 0; i < face.length; i++) {
            int a = face[i] * 3, b = face[(i + 1) % face.length] * 3;
            float ax = mesh.positions[a], ay = mesh.positions[a + 1], az = mesh.positions[a + 2];
            float bx = mesh.positions[b], by = mesh.positions[b + 1], bz = mesh.positions[b + 2];
            nx += (ay - by) * (az + bz);
            ny += (az - bz) * (ax + bx);
            nz += (ax - bx) * (ay + by);
        }
        return normalize(nx, ny, nz);
    }

    private static float[] normalize(float x, float y, float z) {
        float len = (float) Math.sqrt(x * x + y * y + z * z);
        if (len < 1e-8f) return new float[]{0f, 1f, 0f};
        return new float[]{x / len, y / len, z / len};
    }

    private static int[] remap(int[] face, int[] map) {
        int[] out = new int[face.length];
        for (int i = 0; i < face.length; i++) out[i] = map[face[i]];
        return out;
    }

    private static int[] reverse(int[] face) {
        int[] out = new int[face.length];
        for (int i = 0; i < face.length; i++) out[i] = face[face.length - 1 - i];
        return out;
    }

    private static long edgeKey(int a, int c, int vertexCount) {
        int lo = Math.min(a, c), hi = Math.max(a, c);
        return (long) lo * Math.max(1, vertexCount) + hi;
    }

    private static final class Builder {
        private static final int MAX_VERTICES = 200000;
        private static final int MAX_FACES = 200000;
        final StudioPrimitive primitive;
        final boolean smooth;
        final ArrayList<float[]> vertices = new ArrayList<>();
        final ArrayList<int[]> faces = new ArrayList<>();
        HashMap<Long, Integer> localWeld;
        boolean overflow;

        Builder(StudioPrimitive primitive, boolean smooth) {
            this.primitive = primitive;
            this.smooth = smooth;
        }

        int add(float x, float y, float z) {
            if (overflow || vertices.size() >= MAX_VERTICES) {
                overflow = true;
                return 0;
            }
            vertices.add(new float[]{clean(x), clean(y), clean(z)});
            return vertices.size() - 1;
        }

        int addWelded(HashMap<Long, Integer> weld, float x, float y, float z) {
            long key = weldKey(clean(x), clean(y), clean(z));
            Integer found = weld.get(key);
            if (found != null) return found;
            int idx = add(x, y, z);
            weld.put(key, idx);
            return idx;
        }

        void addFace(int[] face) {
            if (overflow || face == null || face.length < 3) return;
            int[] clean = sanitizeFace(face);
            if (clean == null) return;
            if (faces.size() >= MAX_FACES) {
                overflow = true;
                return;
            }
            faces.add(clean);
        }

        private int[] sanitizeFace(int[] face) {
            int[] tmp = new int[face.length];
            int n = 0;
            for (int v : face) {
                if (v < 0 || v >= vertices.size()) return null;
                if (n == 0 || tmp[n - 1] != v) tmp[n++] = v;
            }
            while (n > 1 && tmp[0] == tmp[n - 1]) n--;
            if (n < 3) return null;
            for (int i = 0; i < n; i++) {
                for (int j = i + 1; j < n; j++) {
                    if (tmp[i] == tmp[j]) return null;
                }
            }
            int[] out = new int[n];
            System.arraycopy(tmp, 0, out, 0, n);
            return out;
        }

        EditableMesh build() {
            if (overflow || vertices.isEmpty() || faces.isEmpty()) return null;
            float[] positions = new float[vertices.size() * 3];
            for (int i = 0; i < vertices.size(); i++) {
                float[] p = vertices.get(i);
                positions[i * 3] = p[0];
                positions[i * 3 + 1] = p[1];
                positions[i * 3 + 2] = p[2];
            }
            int[][] faceArray = faces.toArray(new int[faces.size()][]);
            return EditableMesh.fromPolygons(primitive, positions, faceArray, smooth);
        }

        private static float clean(float value) {
            if (!Float.isFinite(value)) return 0f;
            return value;
        }

        private static long weldKey(float x, float y, float z) {
            long bx = Math.round(x * 10000f) + 100000L;
            long by = Math.round(y * 10000f) + 100000L;
            long bz = Math.round(z * 10000f) + 100000L;
            return (bx << 40) | (by << 20) | bz;
        }
    }
}
