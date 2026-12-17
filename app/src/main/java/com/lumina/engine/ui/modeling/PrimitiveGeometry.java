package com.lumina.engine.ui.modeling;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/**
 * CPU-side geometry for the modeling studio viewport.
 * Solid vertices are interleaved as position (x,y,z) + normal (nx,ny,nz).
 * Wire vertices are interleaved as position (x,y,z) + color (r,g,b).
 */
final class PrimitiveGeometry {
    private PrimitiveGeometry() {}

    private static final int GRID_HALF = 10;

    static float[] solid(StudioPrimitive primitive) {
        switch (primitive) {
            case PLANE: return plane();
            case CUBE: return cube();
            case CIRCLE: return circle();
            case UV_SPHERE: return uvSphere(16, 28);
            case ICO_SPHERE: return icoSphere(1);
            case CYLINDER: return cylinder(32);
            case CONE: return cone(32);
            case TORUS: return torus(32, 16);
            default: return new float[0];
        }
    }

    static float[] wire(StudioPrimitive primitive) {
        if (primitive != StudioPrimitive.GRID) return new float[0];
        WireBuilder b = new WireBuilder();
        int color = 0xFF7FB0E6;
        int n = 10;
        for (int i = 0; i <= n; i++) {
            float v = -1f + (2f * i) / n;
            b.line(-1f, 0f, v, 1f, 0f, v, color);
            b.line(v, 0f, -1f, v, 0f, 1f, color);
        }
        return b.toArray();
    }

    /** Local-space axis-aligned bounds: minX, minY, minZ, maxX, maxY, maxZ. */
    static float[] bounds(StudioPrimitive primitive) {
        switch (primitive) {
            case PLANE:
            case CIRCLE:
            case GRID:
                return new float[]{-1f, 0f, -1f, 1f, 0f, 1f};
            case TORUS: {
                float outer = 1f + 0.36f;
                return new float[]{-outer, -0.36f, -outer, outer, 0.36f, outer};
            }
            default:
                return new float[]{-1f, -1f, -1f, 1f, 1f, 1f};
        }
    }

    /** Box used to highlight the selected object (slightly padded so flat shapes stay visible). */
    static float[] selectionBox(StudioPrimitive primitive) {
        return selectionBox(bounds(primitive));
    }

    static float[] selectionBox(float[] b) {
        float pad = 0.04f;
        float x0 = b[0] - pad, y0 = b[1] - pad, z0 = b[2] - pad;
        float x1 = b[3] + pad, y1 = b[4] + pad, z1 = b[5] + pad;
        WireBuilder w = new WireBuilder();
        int color = 0xFF57A0FF;
        // Bottom rectangle.
        w.line(x0, y0, z0, x1, y0, z0, color);
        w.line(x1, y0, z0, x1, y0, z1, color);
        w.line(x1, y0, z1, x0, y0, z1, color);
        w.line(x0, y0, z1, x0, y0, z0, color);
        // Top rectangle.
        w.line(x0, y1, z0, x1, y1, z0, color);
        w.line(x1, y1, z0, x1, y1, z1, color);
        w.line(x1, y1, z1, x0, y1, z1, color);
        w.line(x0, y1, z1, x0, y1, z0, color);
        // Vertical edges.
        w.line(x0, y0, z0, x0, y1, z0, color);
        w.line(x1, y0, z0, x1, y1, z0, color);
        w.line(x1, y0, z1, x1, y1, z1, color);
        w.line(x0, y0, z1, x0, y1, z1, color);
        return w.toArray();
    }

    /** Floor grid lines on the XZ plane (center lines are skipped: the axes cover them). */
    static float[] floorGrid() {
        WireBuilder b = new WireBuilder();
        int minor = 0xFF272D35;
        int major = 0xFF363E49;
        for (int i = -GRID_HALF; i <= GRID_HALF; i++) {
            if (i == 0) continue;
            int color = (i % 5 == 0) ? major : minor;
            float v = i;
            b.line(v, 0f, -GRID_HALF, v, 0f, GRID_HALF, color);
            b.line(-GRID_HALF, 0f, v, GRID_HALF, 0f, v, color);
        }
        return b.toArray();
    }

    static float[] axes() {
        WireBuilder b = new WireBuilder();
        float g = GRID_HALF;
        // X axis: dim toward the back, bright toward the front.
        b.line(-g, 0f, 0f, 0f, 0f, 0f, 0xFF6E3030);
        b.line(0f, 0f, 0f, g, 0f, 0f, 0xFFE05A5A);
        // Z axis.
        b.line(0f, 0f, -g, 0f, 0f, 0f, 0xFF2B4670);
        b.line(0f, 0f, 0f, 0f, 0f, g, 0xFF4F8FE0);
        // Y axis goes up from the floor.
        b.line(0f, 0f, 0f, 0f, 6f, 0f, 0xFF5FC97E);
        return b.toArray();
    }

    // ------------------------------------------------------------ primitives

    private static float[] plane() {
        SolidBuilder b = new SolidBuilder();
        float[] n = {0f, 1f, 0f};
        b.quad(-1f, 0f, 1f, 1f, 0f, 1f, 1f, 0f, -1f, -1f, 0f, -1f, n);
        return b.toArray();
    }

    private static float[] circle() {
        SolidBuilder b = new SolidBuilder();
        float[] n = {0f, 1f, 0f};
        int slices = 48;
        float[] prev = null;
        for (int i = 0; i <= slices; i++) {
            float a = (float) (2.0 * Math.PI * i / slices);
            float[] p = {(float) Math.cos(a), 0f, (float) Math.sin(a)};
            if (prev != null) b.tri(new float[]{0f, 0f, 0f}, prev, p, n, n, n);
            prev = p;
        }
        return b.toArray();
    }

    private static float[] cube() {
        SolidBuilder b = new SolidBuilder();
        float[] px = {1f, 0f, 0f}, nx = {-1f, 0f, 0f};
        float[] py = {0f, 1f, 0f}, ny = {0f, -1f, 0f};
        float[] pz = {0f, 0f, 1f}, nz = {0f, 0f, -1f};
        b.quad(-1f, -1f, 1f, 1f, -1f, 1f, 1f, 1f, 1f, -1f, 1f, 1f, pz);
        b.quad(1f, -1f, -1f, -1f, -1f, -1f, -1f, 1f, -1f, 1f, 1f, -1f, nz);
        b.quad(1f, -1f, 1f, 1f, -1f, -1f, 1f, 1f, -1f, 1f, 1f, 1f, px);
        b.quad(-1f, -1f, -1f, -1f, -1f, 1f, -1f, 1f, 1f, -1f, 1f, -1f, nx);
        b.quad(-1f, 1f, 1f, 1f, 1f, 1f, 1f, 1f, -1f, -1f, 1f, -1f, py);
        b.quad(-1f, -1f, -1f, 1f, -1f, -1f, 1f, -1f, 1f, -1f, -1f, 1f, ny);
        return b.toArray();
    }

    private static float[] uvSphere(int stacks, int slices) {
        SolidBuilder b = new SolidBuilder();
        float[][][] normals = new float[stacks + 1][slices + 1][];
        for (int i = 0; i <= stacks; i++) {
            double theta = -Math.PI / 2.0 + Math.PI * i / stacks;
            float ct = (float) Math.cos(theta), st = (float) Math.sin(theta);
            for (int j = 0; j <= slices; j++) {
                double phi = 2.0 * Math.PI * j / slices;
                float cp = (float) Math.cos(phi), sp = (float) Math.sin(phi);
                normals[i][j] = new float[]{ct * cp, st, ct * sp};
            }
        }
        for (int i = 0; i < stacks; i++) {
            for (int j = 0; j < slices; j++) {
                float[] n00 = normals[i][j], n10 = normals[i][j + 1];
                float[] n11 = normals[i + 1][j + 1], n01 = normals[i + 1][j];
                // Position equals the normal on a unit sphere.
                b.quad(n00[0], n00[1], n00[2], n10[0], n10[1], n10[2],
                        n11[0], n11[1], n11[2], n01[0], n01[1], n01[2], null,
                        new float[][]{n00, n10, n11, n01});
            }
        }
        return b.toArray();
    }

    private static float[] icoSphere(int subdivisions) {
        float t = (1f + (float) Math.sqrt(5.0)) * 0.5f;
        List<float[]> verts = new ArrayList<>();
        verts.add(Mat4.normalize(new float[]{-1f, t, 0f}));
        verts.add(Mat4.normalize(new float[]{1f, t, 0f}));
        verts.add(Mat4.normalize(new float[]{-1f, -t, 0f}));
        verts.add(Mat4.normalize(new float[]{1f, -t, 0f}));
        verts.add(Mat4.normalize(new float[]{0f, -1f, t}));
        verts.add(Mat4.normalize(new float[]{0f, 1f, t}));
        verts.add(Mat4.normalize(new float[]{0f, -1f, -t}));
        verts.add(Mat4.normalize(new float[]{0f, 1f, -t}));
        verts.add(Mat4.normalize(new float[]{t, 0f, -1f}));
        verts.add(Mat4.normalize(new float[]{t, 0f, 1f}));
        verts.add(Mat4.normalize(new float[]{-t, 0f, -1f}));
        verts.add(Mat4.normalize(new float[]{-t, 0f, 1f}));

        List<int[]> faces = new ArrayList<>();
        int[][] base = {
                {0, 11, 5}, {0, 5, 1}, {0, 1, 7}, {0, 7, 10}, {0, 10, 11},
                {1, 5, 9}, {5, 11, 4}, {11, 10, 2}, {10, 7, 6}, {7, 1, 8},
                {3, 9, 4}, {3, 4, 2}, {3, 2, 6}, {3, 6, 8}, {3, 8, 9},
                {4, 9, 5}, {2, 4, 11}, {6, 2, 10}, {8, 6, 7}, {9, 8, 1}
        };
        for (int[] f : base) faces.add(f);

        for (int s = 0; s < subdivisions; s++) {
            List<int[]> next = new ArrayList<>();
            for (int[] f : faces) {
                int ab = midpoint(verts, f[0], f[1]);
                int bc = midpoint(verts, f[1], f[2]);
                int ca = midpoint(verts, f[2], f[0]);
                next.add(new int[]{f[0], ab, ca});
                next.add(new int[]{f[1], bc, ab});
                next.add(new int[]{f[2], ca, bc});
                next.add(new int[]{ab, bc, ca});
            }
            faces = next;
        }

        SolidBuilder b = new SolidBuilder();
        for (int[] f : faces) {
            float[] a = verts.get(f[0]), c = verts.get(f[1]), d = verts.get(f[2]);
            float[] n = Mat4.normalize(Mat4.cross(Mat4.sub(c, a), Mat4.sub(d, a)));
            // Icosahedron faces point outward; make sure the flat normal follows that direction.
            float[] center = new float[]{a[0] + c[0] + d[0], a[1] + c[1] + d[1], a[2] + c[2] + d[2]};
            if (Mat4.dot(n, center) < 0f) n = new float[]{-n[0], -n[1], -n[2]};
            b.tri(a, c, d, n, n, n);
        }
        return b.toArray();
    }

    private static int midpoint(List<float[]> verts, int i, int j) {
        float[] a = verts.get(i), b = verts.get(j);
        verts.add(Mat4.normalize(new float[]{(a[0] + b[0]) * 0.5f, (a[1] + b[1]) * 0.5f, (a[2] + b[2]) * 0.5f}));
        return verts.size() - 1;
    }

    private static float[] cylinder(int slices) {
        SolidBuilder b = new SolidBuilder();
        float yTop = 1f, yBottom = -1f;
        for (int i = 0; i < slices; i++) {
            double a0 = 2.0 * Math.PI * i / slices;
            double a1 = 2.0 * Math.PI * (i + 1) / slices;
            float c0 = (float) Math.cos(a0), s0 = (float) Math.sin(a0);
            float c1 = (float) Math.cos(a1), s1 = (float) Math.sin(a1);
            float[] n0 = {c0, 0f, s0}, n1 = {c1, 0f, s1};
            b.quad(c0, yBottom, s0, c1, yBottom, s1, c1, yTop, s1, c0, yTop, s0, null,
                    new float[][]{n0, n1, n1, n0});
            // Top cap (+Y) and bottom cap (-Y).
            float[] up = {0f, 1f, 0f}, down = {0f, -1f, 0f};
            b.tri(0f, yTop, 0f, c0, yTop, s0, c1, yTop, s1, up, up, up);
            b.tri(0f, yBottom, 0f, c1, yBottom, s1, c0, yBottom, s0, down, down, down);
        }
        return b.toArray();
    }

    private static float[] cone(int slices) {
        SolidBuilder b = new SolidBuilder();
        float yBase = -1f, yTip = 1f;
        for (int i = 0; i < slices; i++) {
            double a0 = 2.0 * Math.PI * i / slices;
            double a1 = 2.0 * Math.PI * (i + 1) / slices;
            float c0 = (float) Math.cos(a0), s0 = (float) Math.sin(a0);
            float c1 = (float) Math.cos(a1), s1 = (float) Math.sin(a1);
            float[] n = Mat4.normalize(Mat4.cross(
                    new float[]{c1 - c0, 0f, s1 - s0},
                    new float[]{-c0, yTip - yBase, -s0}));
            if (n[1] < 0f) n = new float[]{-n[0], -n[1], -n[2]};
            b.tri(c0, yBase, s0, c1, yBase, s1, 0f, yTip, 0f, n, n, n);
            float[] down = {0f, -1f, 0f};
            b.tri(0f, yBase, 0f, c1, yBase, s1, c0, yBase, s0, down, down, down);
        }
        return b.toArray();
    }

    private static float[] torus(int majorSeg, int minorSeg) {
        SolidBuilder b = new SolidBuilder();
        float R = 1f, r = 0.36f;
        float[][] px = new float[majorSeg + 1][minorSeg + 1];
        float[][] py = new float[majorSeg + 1][minorSeg + 1];
        float[][] pz = new float[majorSeg + 1][minorSeg + 1];
        float[][] nx = new float[majorSeg + 1][minorSeg + 1];
        float[][] ny = new float[majorSeg + 1][minorSeg + 1];
        float[][] nz = new float[majorSeg + 1][minorSeg + 1];
        for (int i = 0; i <= majorSeg; i++) {
            double u = 2.0 * Math.PI * i / majorSeg;
            float cu = (float) Math.cos(u), su = (float) Math.sin(u);
            for (int j = 0; j <= minorSeg; j++) {
                double v = 2.0 * Math.PI * j / minorSeg;
                float cv = (float) Math.cos(v), sv = (float) Math.sin(v);
                nx[i][j] = cv * cu;
                ny[i][j] = sv;
                nz[i][j] = cv * su;
                px[i][j] = (R + r * cv) * cu;
                py[i][j] = r * sv;
                pz[i][j] = (R + r * cv) * su;
            }
        }
        for (int i = 0; i < majorSeg; i++) {
            for (int j = 0; j < minorSeg; j++) {
                float[][] p = {
                        {px[i][j], py[i][j], pz[i][j]},
                        {px[i + 1][j], py[i + 1][j], pz[i + 1][j]},
                        {px[i + 1][j + 1], py[i + 1][j + 1], pz[i + 1][j + 1]},
                        {px[i][j + 1], py[i][j + 1], pz[i][j + 1]}
                };
                float[][] n = {
                        {nx[i][j], ny[i][j], nz[i][j]},
                        {nx[i + 1][j], ny[i + 1][j], nz[i + 1][j]},
                        {nx[i + 1][j + 1], ny[i + 1][j + 1], nz[i + 1][j + 1]},
                        {nx[i][j + 1], ny[i][j + 1], nz[i][j + 1]}
                };
                b.quad(p[0][0], p[0][1], p[0][2], p[1][0], p[1][1], p[1][2],
                        p[2][0], p[2][1], p[2][2], p[3][0], p[3][1], p[3][2], null, n);
            }
        }
        return b.toArray();
    }

    // ------------------------------------------------------------ builders

    private static final class SolidBuilder {
        private float[] data = new float[6 * 128];
        private int size;

        private void ensure(int extra) {
            if (size + extra <= data.length) return;
            data = Arrays.copyOf(data, Math.max(data.length * 2, size + extra));
        }

        void vertex(float[] p, float[] n) {
            ensure(6);
            data[size++] = p[0];
            data[size++] = p[1];
            data[size++] = p[2];
            data[size++] = n[0];
            data[size++] = n[1];
            data[size++] = n[2];
        }

        void tri(float ax, float ay, float az, float bx, float by, float bz,
                 float cx, float cy, float cz, float[] na, float[] nb, float[] nc) {
            vertex(new float[]{ax, ay, az}, na);
            vertex(new float[]{bx, by, bz}, nb);
            vertex(new float[]{cx, cy, cz}, nc);
        }

        void tri(float[] a, float[] b, float[] c, float[] na, float[] nb, float[] nc) {
            vertex(a, na);
            vertex(b, nb);
            vertex(c, nc);
        }

        /**
         * Adds a quad as two triangles. When {@code shared} is null, {@code normals} (if given) holds
         * one normal per corner; otherwise every corner uses {@code shared}.
         */
        void quad(float ax, float ay, float az, float bx, float by, float bz,
                  float cx, float cy, float cz, float dx, float dy, float dz,
                  float[] shared, float[]... normals) {
            float[] a = {ax, ay, az}, b = {bx, by, bz}, c = {cx, cy, cz}, d = {dx, dy, dz};
            if (shared == null && normals != null && normals.length == 4) {
                tri(a, b, c, normals[0], normals[1], normals[2]);
                tri(a, c, d, normals[0], normals[2], normals[3]);
            } else {
                tri(a, b, c, shared, shared, shared);
                tri(a, c, d, shared, shared, shared);
            }
        }

        float[] toArray() {
            return Arrays.copyOf(data, size);
        }
    }

    private static final class WireBuilder {
        private float[] data = new float[6 * 64];
        private int size;

        private void ensure(int extra) {
            if (size + extra <= data.length) return;
            data = Arrays.copyOf(data, Math.max(data.length * 2, size + extra));
        }

        void line(float x1, float y1, float z1, float x2, float y2, float z2, int color) {
            float r = ((color >> 16) & 0xFF) / 255f;
            float g = ((color >> 8) & 0xFF) / 255f;
            float b = (color & 0xFF) / 255f;
            ensure(12);
            data[size++] = x1; data[size++] = y1; data[size++] = z1;
            data[size++] = r;  data[size++] = g;  data[size++] = b;
            data[size++] = x2; data[size++] = y2; data[size++] = z2;
            data[size++] = r;  data[size++] = g;  data[size++] = b;
        }

        float[] toArray() {
            return Arrays.copyOf(data, size);
        }
    }
}
