package com.lumina.engine.ui.modeling;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;

/**
 * CPU-side geometry for the modeling studio viewport.
 * Solid vertices are interleaved as position (x,y,z) + normal (nx,ny,nz).
 * Wire vertices are interleaved as position (x,y,z) + color (r,g,b).
 */
final class PrimitiveGeometry {
    private PrimitiveGeometry() {}

    private static final int GRID_HALF = 10;

    static final String DEFAULT_TEXT = "Texto";
    private static final float TEXT_CELL = 0.11f;
    private static final float TEXT_DEPTH = 0.26f;

    static float[] solid(StudioPrimitive primitive) {
        return solid(primitive, DEFAULT_TEXT);
    }

    static float[] solid(StudioPrimitive primitive, String text) {
        if (primitive == null) return new float[0];
        switch (primitive) {
            case PLANE: return plane();
            case CUBE: return cube();
            case CIRCLE: return circle();
            case UV_SPHERE: return uvSphere(16, 28);
            case ICO_SPHERE: return icoSphere(1);
            case CYLINDER: return cylinder(32);
            case CONE: return cone(32);
            case TORUS: return torus(32, 16);
            case BEZIER: return bezierCurve();
            case NURBS_CURVE: return nurbsCurve();
            case PATH_CURVE: return pathCurve();
            case NURBS_SURFACE: return nurbsSurface();
            case SURFACE_SPHERE: return uvSphere(24, 36);
            case SURFACE_PLANE: return surfacePlane(12);
            case TEXT_3D: return text3d(text);
            default: return new float[0];
        }
    }

    static float[] wire(StudioPrimitive primitive) {
        if (primitive == null) return new float[0];
        switch (primitive) {
            case GRID: return gridWire();
            case CAMERA: return cameraWire();
            case POINT_LIGHT: return pointLightWire();
            case SUN_LIGHT: return sunWire();
            case AREA_LIGHT: return areaLightWire();
            default: return new float[0];
        }
    }

    private static float[] gridWire() {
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

    private static float[] cameraWire() {
        WireBuilder b = new WireBuilder();
        int color = 0xFFD0D8E0;
        float x = 0.36f, y = 0.24f, z0 = 0.12f, z1 = 0.68f;
        // Camera body behind the lens (the camera looks down local -Z).
        boxWire(b, -x, -y, z0, x, y, z1, color);
        // Frustum pyramid in front.
        float fx = 0.48f, fy = 0.34f, fz = -0.92f, ax = 0f, ay = 0f, az = -0.12f;
        float[][] c = {
                {-fx, -fy, fz}, {fx, -fy, fz}, {fx, fy, fz}, {-fx, fy, fz}
        };
        for (float[] p : c) b.line(ax, ay, az, p[0], p[1], p[2], color);
        for (int i = 0; i < 4; i++) {
            float[] p = c[i], q = c[(i + 1) % 4];
            b.line(p[0], p[1], p[2], q[0], q[1], q[2], color);
        }
        // Lens ring.
        for (int i = 0; i < 8; i++) {
            double a = Math.PI * 2.0 * i / 8.0;
            double c2 = Math.PI * 2.0 * (i + 1) / 8.0;
            b.line((float) Math.cos(a) * 0.17f, (float) Math.sin(a) * 0.17f, az,
                    (float) Math.cos(c2) * 0.17f, (float) Math.sin(c2) * 0.17f, az, 0xFF57A0FF);
        }
        return b.toArray();
    }

    private static float[] pointLightWire() {
        WireBuilder b = new WireBuilder();
        int color = 0xFFFFD54F;
        float r = 0.34f;
        for (int i = 0; i < 8; i++) {
            double a = Math.PI * 2.0 * i / 8.0;
            float cx = (float) Math.cos(a) * r, cy = (float) Math.sin(a) * r;
            b.line(-cx, -cy, 0f, cx, cy, 0f, color);
            b.line(0f, -cx, -cy, 0f, cx, cy, color);
            b.line(-cy, 0f, -cx, cy, 0f, cx, color);
        }
        // Small halo diamond.
        b.line(0f, 0.48f, 0f, 0.2f, 0.2f, 0f, color);
        b.line(0.2f, 0.2f, 0f, 0f, -0.48f, 0f, color);
        b.line(0f, -0.48f, 0f, -0.2f, 0.2f, 0f, color);
        b.line(-0.2f, 0.2f, 0f, 0f, 0.48f, 0f, color);
        return b.toArray();
    }

    private static float[] sunWire() {
        WireBuilder b = new WireBuilder();
        int color = 0xFFFFD54F;
        int seg = 16;
        for (int i = 0; i < seg; i++) {
            double a = Math.PI * 2.0 * i / seg;
            double c = Math.PI * 2.0 * (i + 1) / seg;
            b.line((float) Math.cos(a) * 0.22f, (float) Math.sin(a) * 0.22f, 0f,
                    (float) Math.cos(c) * 0.22f, (float) Math.sin(c) * 0.22f, 0f, color);
        }
        for (int i = 0; i < 8; i++) {
            double a = Math.PI * 2.0 * i / 8.0;
            float cx = (float) Math.cos(a), cy = (float) Math.sin(a);
            b.line(cx * 0.31f, cy * 0.31f, 0f, cx * 0.5f, cy * 0.5f, 0f, color);
        }
        // Light direction arrow along local -Y.
        b.line(0f, 0.1f, 0f, 0f, -0.62f, 0f, 0xFFFFF2A8);
        b.line(0f, -0.62f, 0f, -0.12f, -0.44f, 0f, 0xFFFFF2A8);
        b.line(0f, -0.62f, 0f, 0.12f, -0.44f, 0f, 0xFFFFF2A8);
        return b.toArray();
    }

    private static float[] areaLightWire() {
        WireBuilder b = new WireBuilder();
        int color = 0xFFFFD54F;
        float x = 0.62f, z = 0.42f;
        // Emitting rectangle in the local XZ plane.
        b.line(-x, 0f, -z, x, 0f, -z, color);
        b.line(x, 0f, -z, x, 0f, z, color);
        b.line(x, 0f, z, -x, 0f, z, color);
        b.line(-x, 0f, z, -x, 0f, -z, color);
        b.line(-x, 0f, 0f, x, 0f, 0f, 0xFFE0B84A);
        b.line(0f, 0f, -z, 0f, 0f, z, 0xFFE0B84A);
        // Rays pointing down local -Y.
        for (int ix = -1; ix <= 1; ix += 2) {
            for (int iz = -1; iz <= 1; iz += 2) {
                b.line(ix * x * 0.7f, 0f, iz * z * 0.7f,
                        ix * x, -0.42f, iz * z, 0xFFFFE082);
            }
        }
        return b.toArray();
    }

    private static void boxWire(WireBuilder b, float x0, float y0, float z0,
                                float x1, float y1, float z1, int color) {
        b.line(x0, y0, z0, x1, y0, z0, color);
        b.line(x1, y0, z0, x1, y0, z1, color);
        b.line(x1, y0, z1, x0, y0, z1, color);
        b.line(x0, y0, z1, x0, y0, z0, color);
        b.line(x0, y1, z0, x1, y1, z0, color);
        b.line(x1, y1, z0, x1, y1, z1, color);
        b.line(x1, y1, z1, x0, y1, z1, color);
        b.line(x0, y1, z1, x0, y1, z0, color);
        b.line(x0, y0, z0, x0, y1, z0, color);
        b.line(x1, y0, z0, x1, y1, z0, color);
        b.line(x1, y0, z1, x1, y1, z1, color);
        b.line(x0, y0, z1, x0, y1, z1, color);
    }

    /** Local-space axis-aligned bounds: minX, minY, minZ, maxX, maxY, maxZ. */
    static float[] bounds(StudioPrimitive primitive) {
        return bounds(primitive, DEFAULT_TEXT);
    }

    static float[] bounds(StudioPrimitive primitive, String text) {
        if (primitive == null) return new float[]{-1f, -1f, -1f, 1f, 1f, 1f};
        switch (primitive) {
            case PLANE:
            case CIRCLE:
            case SURFACE_PLANE:
            case GRID:
                return new float[]{-1f, 0f, -1f, 1f, 0f, 1f};
            case TORUS: {
                float outer = 1f + 0.36f;
                return new float[]{-outer, -0.36f, -outer, outer, 0.36f, outer};
            }
            case CAMERA:
                return new float[]{-0.68f, -0.52f, -1.05f, 0.68f, 0.52f, 0.76f};
            case TEXT_3D: {
                int cells = textCells(text);
                float halfW = Math.max(TEXT_CELL * 1.5f, cells * TEXT_CELL * 0.5f + TEXT_CELL * 0.2f);
                float halfH = TEXT_CELL * 2.5f + 0.04f;
                float halfD = TEXT_DEPTH * 0.5f + 0.04f;
                return new float[]{-halfW, -halfH, -halfD, halfW, halfH, halfD};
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
        int minor = 0xFF3A4552;
        int major = 0xFF5C6E84;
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
        b.line(-g, 0f, 0f, 0f, 0f, 0f, 0xFF8A4040);
        b.line(0f, 0f, 0f, g, 0f, 0f, 0xFFF26A6A);
        // Z axis.
        b.line(0f, 0f, -g, 0f, 0f, 0f, 0xFF3B5E96);
        b.line(0f, 0f, 0f, 0f, 0f, g, 0xFF6FAEFF);
        // Y axis goes up from the floor.
        b.line(0f, 0f, 0f, 0f, 6f, 0f, 0xFF73E598);
        // Small cross ticks at the positive axis ends so the directions read at a glance.
        b.line(g - 0.45f, 0f, 0f, g, 0.45f, 0f, 0xFFF26A6A);
        b.line(g - 0.45f, 0f, 0f, g, -0.45f, 0f, 0xFFF26A6A);
        b.line(0f, 0f, g - 0.45f, 0f, 0.45f, g, 0xFF6FAEFF);
        b.line(0f, 0f, g - 0.45f, 0f, -0.45f, g, 0xFF6FAEFF);
        b.line(-0.45f, 5.55f, 0f, 0f, 6f, 0f, 0xFF73E598);
        b.line(0.45f, 5.55f, 0f, 0f, 6f, 0f, 0xFF73E598);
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

    // ------------------------------------------------------------ curves, surfaces and text

    private static float[] bezierCurve() {
        float[][] ctrl = {
                {-1.25f, -0.28f, 0f}, {-0.45f, 0.72f, 0.45f},
                {0.45f, -0.42f, -0.45f}, {1.25f, 0.28f, 0f}
        };
        int samples = 36;
        float[][] path = new float[samples][3];
        for (int i = 0; i < samples; i++) {
            float t = i / (float) (samples - 1);
            float u = 1f - t;
            float b0 = u * u * u, b1 = 3f * u * u * t, b2 = 3f * u * t * t, b3 = t * t * t;
            for (int k = 0; k < 3; k++) {
                path[i][k] = b0 * ctrl[0][k] + b1 * ctrl[1][k] + b2 * ctrl[2][k] + b3 * ctrl[3][k];
            }
        }
        return tube(path, 0.075f, 8);
    }

    private static float[] nurbsCurve() {
        float[][] ctrl = {
                {-1.15f, -0.15f, -0.2f}, {-0.72f, 0.45f, 0.35f},
                {-0.16f, 0.58f, -0.25f}, {0.36f, 0.18f, 0.42f},
                {0.82f, -0.35f, -0.18f}, {1.2f, -0.05f, 0.15f}
        };
        float[][] path = evaluateNurbsCurve(ctrl, 3, 40);
        return tube(path, 0.065f, 8);
    }

    private static float[] pathCurve() {
        float[][] nodes = {
                {-1.2f, -0.32f, 0.1f}, {-0.55f, 0.38f, 0.38f},
                {0f, -0.28f, -0.35f}, {0.56f, 0.4f, 0.3f}, {1.2f, -0.18f, -0.12f}
        };
        int perSegment = 7;
        float[][] path = new float[(nodes.length - 1) * perSegment + 1][3];
        int w = 0;
        for (int seg = 0; seg < nodes.length - 1; seg++) {
            for (int i = 0; i < perSegment; i++) {
                float t = i / (float) perSegment;
                float u = 1f - t;
                // Smooth quadratic-like blend across each corner while keeping the path shape.
                for (int k = 0; k < 3; k++) {
                    path[w][k] = nodes[seg][k] * u + nodes[seg + 1][k] * t;
                }
                w++;
            }
        }
        for (int k = 0; k < 3; k++) path[w][k] = nodes[nodes.length - 1][k];
        return tube(path, 0.055f, 8);
    }

    private static float[][] evaluateNurbsCurve(float[][] ctrl, int degree, int samples) {
        int n = ctrl.length;
        int p = Math.min(degree, n - 1);
        float[] knots = clampedKnots(n, p);
        float[][] out = new float[samples][3];
        for (int s = 0; s < samples; s++) {
            float u = samples <= 1 ? 0f : s / (float) (samples - 1);
            if (s == samples - 1) u = 0.999999f;
            float[] basis = new float[n];
            for (int i = 0; i < n; i++) basis[i] = nurbsBasis(i, p, u, knots);
            float weight = 0f;
            for (float b : basis) weight += b;
            if (Math.abs(weight) < 1e-6f) weight = 1f;
            for (int k = 0; k < 3; k++) {
                float sum = 0f;
                for (int i = 0; i < n; i++) sum += ctrl[i][k] * basis[i];
                out[s][k] = sum / weight;
            }
        }
        return out;
    }

    private static float[] clampedKnots(int count, int degree) {
        int m = count + degree;
        float[] knots = new float[m + 1];
        int inner = count - degree;
        for (int i = 0; i <= m; i++) {
            if (i <= degree) knots[i] = 0f;
            else if (i >= m - degree) knots[i] = 1f;
            else knots[i] = (i - degree) / (float) (inner + 1);
        }
        return knots;
    }

    private static float nurbsBasis(int i, int p, float u, float[] knots) {
        if (p == 0) {
            if (u >= knots[i] && u < knots[i + 1]) return 1f;
            if (u >= 1f && knots[i] <= 1f && knots[i + 1] >= 1f) return 1f;
            return 0f;
        }
        float a = 0f, b = 0f;
        float d1 = knots[i + p] - knots[i];
        if (d1 > 1e-8f) a = (u - knots[i]) / d1 * nurbsBasis(i, p - 1, u, knots);
        float d2 = knots[i + p + 1] - knots[i + 1];
        if (d2 > 1e-8f) b = (knots[i + p + 1] - u) / d2 * nurbsBasis(i + 1, p - 1, u, knots);
        return a + b;
    }

    private static float[] tube(float[][] path, float radius, int sides) {
        if (path == null || path.length < 2 || sides < 3) return new float[0];
        int count = path.length;
        float[][][] pos = new float[count][sides][3];
        float[][][] nrm = new float[count][sides][3];
        for (int i = 0; i < count; i++) {
            float[] prev = path[Math.max(0, i - 1)];
            float[] next = path[Math.min(count - 1, i + 1)];
            float tx = next[0] - prev[0], ty = next[1] - prev[1], tz = next[2] - prev[2];
            float[] tangent = Mat4.normalize(new float[]{tx, ty, tz});
            if (Mat4.dot(tangent, tangent) < 1e-8f) tangent = new float[]{0f, 0f, 1f};
            float[] ref = Math.abs(tangent[1]) < 0.9f ? new float[]{0f, 1f, 0f} : new float[]{1f, 0f, 0f};
            float[] right = Mat4.normalize(Mat4.cross(tangent, ref));
            float[] up = Mat4.normalize(Mat4.cross(right, tangent));
            for (int j = 0; j < sides; j++) {
                double a = 2.0 * Math.PI * j / sides;
                float ca = (float) Math.cos(a), sa = (float) Math.sin(a);
                float nx = right[0] * ca + up[0] * sa;
                float ny = right[1] * ca + up[1] * sa;
                float nz = right[2] * ca + up[2] * sa;
                nrm[i][j][0] = nx; nrm[i][j][1] = ny; nrm[i][j][2] = nz;
                pos[i][j][0] = path[i][0] + nx * radius;
                pos[i][j][1] = path[i][1] + ny * radius;
                pos[i][j][2] = path[i][2] + nz * radius;
            }
        }
        SolidBuilder b = new SolidBuilder();
        for (int i = 0; i < count - 1; i++) {
            for (int j = 0; j < sides; j++) {
                int k = (j + 1) % sides;
                float[] p0 = pos[i][j], p1 = pos[i + 1][j], p2 = pos[i + 1][k], p3 = pos[i][k];
                float[] n0 = nrm[i][j], n1 = nrm[i + 1][j], n2 = nrm[i + 1][k], n3 = nrm[i][k];
                b.quad(p0[0], p0[1], p0[2], p1[0], p1[1], p1[2],
                        p2[0], p2[1], p2[2], p3[0], p3[1], p3[2], null,
                        new float[][]{n0, n1, n2, n3});
            }
        }
        return b.toArray();
    }

    private static final float[] NURBS_SURFACE_CTRL = buildNurbsSurfaceControls();
    private static final float[][] NURBS_SURFACE_GRID = evaluateNurbsSurface(20, 20);

    private static float[] buildNurbsSurfaceControls() {
        int n = 6;
        float[] out = new float[n * n * 3];
        int w = 0;
        for (int i = 0; i < n; i++) {
            float u = (i - (n - 1) * 0.5f) / ((n - 1) * 0.5f);
            for (int j = 0; j < n; j++) {
                float v = (j - (n - 1) * 0.5f) / ((n - 1) * 0.5f);
                out[w++] = u * 1.25f;
                out[w++] = 0.28f * (float) Math.sin(u * Math.PI) * (float) Math.cos(v * Math.PI)
                        + 0.16f * (float) Math.cos(u * 2.2f + v * 1.7f);
                out[w++] = v * 1.25f;
            }
        }
        return out;
    }

    private static float[][] evaluateNurbsSurface(int samplesU, int samplesV) {
        int n = 6, p = 3;
        float[] knots = clampedKnots(n, p);
        float[][] out = new float[samplesU * samplesV][3];
        float[][] weightsU = new float[samplesU][n];
        float[][] weightsV = new float[samplesV][n];
        for (int s = 0; s < samplesU; s++) {
            float u = s == samplesU - 1 ? 0.999999f : s / (float) (samplesU - 1);
            for (int i = 0; i < n; i++) weightsU[s][i] = nurbsBasis(i, p, u, knots);
        }
        for (int s = 0; s < samplesV; s++) {
            float v = s == samplesV - 1 ? 0.999999f : s / (float) (samplesV - 1);
            for (int i = 0; i < n; i++) weightsV[s][i] = nurbsBasis(i, p, v, knots);
        }
        int w = 0;
        for (int i = 0; i < samplesU; i++) {
            for (int j = 0; j < samplesV; j++) {
                float sumU = 0f, sumV = 0f;
                for (int k = 0; k < n; k++) { sumU += weightsU[i][k]; sumV += weightsV[j][k]; }
                if (Math.abs(sumU) < 1e-6f) sumU = 1f;
                if (Math.abs(sumV) < 1e-6f) sumV = 1f;
                float x = 0f, y = 0f, z = 0f;
                for (int a = 0; a < n; a++) {
                    for (int b = 0; b < n; b++) {
                        float wgt = weightsU[i][a] * weightsV[j][b];
                        int o = (a * n + b) * 3;
                        x += NURBS_SURFACE_CTRL[o] * wgt;
                        y += NURBS_SURFACE_CTRL[o + 1] * wgt;
                        z += NURBS_SURFACE_CTRL[o + 2] * wgt;
                    }
                }
                out[w][0] = x / (sumU * sumV);
                out[w][1] = y / (sumU * sumV);
                out[w][2] = z / (sumU * sumV);
                w++;
            }
        }
        return out;
    }

    private static float[] nurbsSurface() {
        int nu = 20, nv = 20;
        SolidBuilder b = new SolidBuilder();
        float[][][] nrm = new float[nu][nv][3];
        for (int i = 0; i < nu; i++) {
            int i0 = Math.max(0, i - 1), i1 = Math.min(nu - 1, i + 1);
            for (int j = 0; j < nv; j++) {
                int j0 = Math.max(0, j - 1), j1 = Math.min(nv - 1, j + 1);
                float[] pu0 = NURBS_SURFACE_GRID[i0 * nv + j];
                float[] pu1 = NURBS_SURFACE_GRID[i1 * nv + j];
                float[] pv0 = NURBS_SURFACE_GRID[i * nv + j0];
                float[] pv1 = NURBS_SURFACE_GRID[i * nv + j1];
                float[] du = {pu1[0] - pu0[0], pu1[1] - pu0[1], pu1[2] - pu0[2]};
                float[] dv = {pv1[0] - pv0[0], pv1[1] - pv0[1], pv1[2] - pv0[2]};
                float[] n = Mat4.normalize(Mat4.cross(dv, du));
                if (Mat4.dot(n, n) < 1e-8f) n = new float[]{0f, 1f, 0f};
                nrm[i][j] = n;
            }
        }
        for (int i = 0; i < nu - 1; i++) {
            for (int j = 0; j < nv - 1; j++) {
                float[] p0 = NURBS_SURFACE_GRID[i * nv + j];
                float[] p1 = NURBS_SURFACE_GRID[i * nv + j + 1];
                float[] p2 = NURBS_SURFACE_GRID[(i + 1) * nv + j + 1];
                float[] p3 = NURBS_SURFACE_GRID[(i + 1) * nv + j];
                b.quad(p0[0], p0[1], p0[2], p1[0], p1[1], p1[2],
                        p2[0], p2[1], p2[2], p3[0], p3[1], p3[2], null,
                        new float[][]{nrm[i][j], nrm[i][j + 1], nrm[i + 1][j + 1], nrm[i + 1][j]});
            }
        }
        return b.toArray();
    }

    private static float[] surfacePlane(int segments) {
        SolidBuilder b = new SolidBuilder();
        float[] up = {0f, 1f, 0f};
        for (int i = 0; i < segments; i++) {
            float x0 = -1f + 2f * i / segments;
            float x1 = -1f + 2f * (i + 1) / segments;
            for (int j = 0; j < segments; j++) {
                float z0 = -1f + 2f * j / segments;
                float z1 = -1f + 2f * (j + 1) / segments;
                b.quad(x0, 0f, z0, x0, 0f, z1, x1, 0f, z1, x1, 0f, z0,
                        up, up, up, up);
            }
        }
        return b.toArray();
    }

    static int textCells(String text) {
        String t = normalizeText(text);
        return Math.max(1, t.length() * 4 - 1);
    }

    private static String normalizeText(String text) {
        if (text == null) return DEFAULT_TEXT;
        String t = text.replace('\n', ' ').replace('\r', ' ').trim();
        if (t.isEmpty()) t = DEFAULT_TEXT;
        t = t.toUpperCase(Locale.ROOT);
        if (t.length() > 32) t = t.substring(0, 32);
        return t;
    }

    private static float[] text3d(String text) {
        String t = normalizeText(text);
        float u = TEXT_CELL;
        float totalW = (t.length() * 4 - 1) * u;
        float z0 = -TEXT_DEPTH * 0.5f, z1 = TEXT_DEPTH * 0.5f;
        float topY = 2.5f * u;
        SolidBuilder b = new SolidBuilder();
        float[] nFront = {0f, 0f, 1f}, nBack = {0f, 0f, -1f};
        float[] nLeft = {-1f, 0f, 0f}, nRight = {1f, 0f, 0f};
        float[] nTop = {0f, 1f, 0f}, nBottom = {0f, -1f, 0f};
        for (int ci = 0; ci < t.length(); ci++) {
            String[] glyph = glyph(t.charAt(ci));
            if (glyph == null) continue;
            for (int row = 0; row < 5; row++) {
                for (int col = 0; col < 3; col++) {
                    if (!on(glyph, col, row)) continue;
                    float x0 = (ci * 4 + col) * u - totalW * 0.5f;
                    float x1 = x0 + u;
                    float y1 = topY - row * u;
                    float y0 = y1 - u;
                    boolean left = !on(glyph, col - 1, row);
                    boolean right = !on(glyph, col + 1, row);
                    boolean up = !on(glyph, col, row - 1);
                    boolean down = !on(glyph, col, row + 1);
                    // Front (+Z) and back (-Z) always exist; side faces only at silhouette edges.
                    b.quad(x0, y0, z1, x1, y0, z1, x1, y1, z1, x0, y1, z1, nFront, nFront, nFront, nFront);
                    b.quad(x0, y0, z0, x0, y1, z0, x1, y1, z0, x1, y0, z0, nBack, nBack, nBack, nBack);
                    if (right) b.quad(x1, y0, z0, x1, y1, z0, x1, y1, z1, x1, y0, z1,
                            nRight, nRight, nRight, nRight);
                    if (left) b.quad(x0, y0, z1, x0, y1, z1, x0, y1, z0, x0, y0, z0,
                            nLeft, nLeft, nLeft, nLeft);
                    if (up) b.quad(x0, y1, z1, x1, y1, z1, x1, y1, z0, x0, y1, z0,
                            nTop, nTop, nTop, nTop);
                    if (down) b.quad(x0, y0, z0, x1, y0, z0, x1, y0, z1, x0, y0, z1,
                            nBottom, nBottom, nBottom, nBottom);
                }
            }
        }
        return b.toArray();
    }

    private static boolean on(String[] glyph, int col, int row) {
        if (glyph == null || row < 0 || row >= glyph.length || col < 0 || col >= 3) return false;
        return glyph[row].charAt(col) == '1';
    }

    /** Compact 3x5 block font; each glyph is five rows of three bits. */
    private static String[] glyph(char ch) {
        switch (ch) {
            case 'A': return rows("010", "101", "111", "101", "101");
            case 'B': return rows("110", "101", "110", "101", "110");
            case 'C': return rows("011", "100", "100", "100", "011");
            case 'D': return rows("110", "101", "101", "101", "110");
            case 'E': return rows("111", "100", "110", "100", "111");
            case 'F': return rows("111", "100", "110", "100", "100");
            case 'G': return rows("011", "100", "101", "101", "011");
            case 'H': return rows("101", "101", "111", "101", "101");
            case 'I': return rows("111", "010", "010", "010", "111");
            case 'J': return rows("001", "001", "001", "101", "010");
            case 'K': return rows("101", "101", "110", "101", "101");
            case 'L': return rows("100", "100", "100", "100", "111");
            case 'M': return rows("101", "111", "111", "101", "101");
            case 'N': return rows("101", "111", "111", "111", "101");
            case 'O': return rows("010", "101", "101", "101", "010");
            case 'P': return rows("110", "101", "110", "100", "100");
            case 'Q': return rows("010", "101", "101", "111", "011");
            case 'R': return rows("110", "101", "110", "101", "101");
            case 'S': return rows("011", "100", "010", "001", "110");
            case 'T': return rows("111", "010", "010", "010", "010");
            case 'U': return rows("101", "101", "101", "101", "010");
            case 'V': return rows("101", "101", "101", "101", "010");
            case 'W': return rows("101", "101", "111", "111", "101");
            case 'X': return rows("101", "101", "010", "101", "101");
            case 'Y': return rows("101", "101", "010", "010", "010");
            case 'Z': return rows("111", "001", "010", "100", "111");
            case '0': return rows("111", "101", "101", "101", "111");
            case '1': return rows("010", "110", "010", "010", "111");
            case '2': return rows("110", "001", "010", "100", "111");
            case '3': return rows("110", "001", "010", "001", "110");
            case '4': return rows("101", "101", "111", "001", "001");
            case '5': return rows("111", "100", "110", "001", "110");
            case '6': return rows("011", "100", "111", "101", "111");
            case '7': return rows("111", "001", "010", "010", "010");
            case '8': return rows("111", "101", "111", "101", "111");
            case '9': return rows("111", "101", "111", "001", "110");
            case '!': return rows("010", "010", "010", "000", "010");
            case '-': return rows("000", "000", "111", "000", "000");
            case '.': return rows("000", "000", "000", "000", "010");
            case '?': return rows("110", "001", "010", "000", "010");
            default: return null;
        }
    }

    private static String[] rows(String a, String b, String c, String d, String e) {
        return new String[]{a, b, c, d, e};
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
