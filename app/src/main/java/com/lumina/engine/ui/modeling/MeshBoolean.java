package com.lumina.engine.ui.modeling;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;

/**
 * Pure-Java boolean mesh operations (union, difference, intersection) using a BSP-based
 * constructive solid geometry pipeline. Inputs must be closed triangle meshes in the same space.
 */
final class MeshBoolean {
    enum Op { UNION, DIFFERENCE, INTERSECTION }

    private static final float EPS = 1e-5f;
    private static final int MAX_INPUT_TRIANGLES = 6000;
    private static final int MAX_RESULT_FACES = 60000;

    private MeshBoolean() {}

    static EditableMesh apply(EditableMesh a, EditableMesh b, Op op) {
        if (a == null || b == null || op == null) return null;
        if (!MeshModifiers.isClosed(a) || !MeshModifiers.isClosed(b)) return null;
        int ta = a.triangles.length / 3;
        int tb = b.triangles.length / 3;
        if (ta <= 0 || tb <= 0 || ta + tb > MAX_INPUT_TRIANGLES) return null;
        List<Poly> pa = trianglesToPolygons(a);
        List<Poly> pb = trianglesToPolygons(b);
        if (pa == null || pb == null || pa.isEmpty() || pb.isEmpty()) return null;
        List<Poly> result;
        try {
            Node na = new Node(pa);
            Node nb = new Node(pb);
            switch (op) {
                case UNION:
                    result = union(na, nb);
                    break;
                case DIFFERENCE:
                    result = subtract(na, nb);
                    break;
                case INTERSECTION:
                    result = intersect(na, nb);
                    break;
                default:
                    return null;
            }
        } catch (StackOverflowError e) {
            return null;
        } catch (RuntimeException e) {
            return null;
        }
        if (result == null || result.isEmpty()) return null;
        EditableMesh out = polygonsToMesh(a.primitive, result, Math.max(a.revision, b.revision) + 1);
        return out;
    }

    private static List<Poly> trianglesToPolygons(EditableMesh mesh) {
        ArrayList<Poly> out = new ArrayList<>();
        int triCount = mesh.triangles.length / 3;
        for (int t = 0; t < triCount; t++) {
            int ia = mesh.triangles[t * 3] * 3;
            int ib = mesh.triangles[t * 3 + 1] * 3;
            int ic = mesh.triangles[t * 3 + 2] * 3;
            Vec va = new Vec(mesh.positions[ia], mesh.positions[ia + 1], mesh.positions[ia + 2]);
            Vec vb = new Vec(mesh.positions[ib], mesh.positions[ib + 1], mesh.positions[ib + 2]);
            Vec vc = new Vec(mesh.positions[ic], mesh.positions[ic + 1], mesh.positions[ic + 2]);
            Plane plane = Plane.fromPoints(va, vb, vc);
            if (plane == null) continue;
            out.add(new Poly(new Vec[]{va, vb, vc}, plane));
        }
        return out;
    }

    private static EditableMesh polygonsToMesh(StudioPrimitive primitive, List<Poly> polygons, int revision) {
        if (polygons == null || polygons.isEmpty()) return null;
        HashMap<Long, Integer> weld = new HashMap<>();
        ArrayList<float[]> verts = new ArrayList<>();
        ArrayList<int[]> faces = new ArrayList<>();
        for (Poly poly : polygons) {
            if (poly == null || poly.verts == null || poly.verts.length < 3) continue;
            int[] mapped = new int[poly.verts.length];
            int count = 0;
            for (Vec v : poly.verts) {
                if (v == null) continue;
                long key = weldKey(v.x, v.y, v.z);
                Integer idx = weld.get(key);
                if (idx == null) {
                    if (verts.size() >= 200000) return null;
                    idx = verts.size();
                    verts.add(new float[]{v.x, v.y, v.z});
                    weld.put(key, idx);
                }
                if (count > 0 && mapped[count - 1] == idx) continue;
                mapped[count++] = idx;
            }
            if (count > 1 && mapped[0] == mapped[count - 1]) count--;
            if (count < 3) continue;
            boolean duplicate = false;
            for (int i = 0; i < count && !duplicate; i++) {
                for (int j = i + 1; j < count; j++) {
                    if (mapped[i] == mapped[j]) {
                        duplicate = true;
                        break;
                    }
                }
            }
            if (duplicate) continue;
            if (faces.size() >= MAX_RESULT_FACES) return null;
            int[] face = new int[count];
            System.arraycopy(mapped, 0, face, 0, count);
            faces.add(face);
        }
        if (faces.isEmpty() || verts.size() < 3) return null;
        float[] positions = new float[verts.size() * 3];
        for (int i = 0; i < verts.size(); i++) {
            float[] p = verts.get(i);
            positions[i * 3] = p[0];
            positions[i * 3 + 1] = p[1];
            positions[i * 3 + 2] = p[2];
        }
        int[][] cleanedFaces = conformTJunctions(positions, faces.toArray(new int[faces.size()][]));
        EditableMesh mesh = EditableMesh.fromPolygons(primitive, positions, cleanedFaces, false);
        if (mesh != null) mesh.revision = revision;
        return mesh;
    }

    /**
     * BSP clipping can leave a long edge on one polygon opposite several shorter collinear edges
     * on its neighbour (T-junctions). Insert every existing vertex that lies inside an edge so
     * the result keeps a conforming topology and can be used by further boolean operations.
     */
    private static int[][] conformTJunctions(float[] positions, int[][] faces) {
        int vertexCount = positions.length / 3;
        long work = 0;
        for (int[] face : faces) work += (long) face.length * vertexCount;
        if (work > 25_000_000L) return faces;
        float tolerance = 2e-4f;
        float tol2 = tolerance * tolerance;
        int[][] out = new int[faces.length][];
        ArrayList<float[]> hits = new ArrayList<>();
        ArrayList<Integer> expanded = new ArrayList<>();
        for (int f = 0; f < faces.length; f++) {
            int[] face = faces[f];
            int n = face.length;
            expanded.clear();
            for (int i = 0; i < n; i++) {
                int a = face[i], b = face[(i + 1) % n];
                expanded.add(a);
                float ax = positions[a * 3], ay = positions[a * 3 + 1], az = positions[a * 3 + 2];
                float bx = positions[b * 3], by = positions[b * 3 + 1], bz = positions[b * 3 + 2];
                float dx = bx - ax, dy = by - ay, dz = bz - az;
                float len2 = dx * dx + dy * dy + dz * dz;
                if (len2 < 1e-12f) continue;
                hits.clear();
                for (int v = 0; v < vertexCount; v++) {
                    if (v == a || v == b) continue;
                    float px = positions[v * 3] - ax;
                    float py = positions[v * 3 + 1] - ay;
                    float pz = positions[v * 3 + 2] - az;
                    float t = (px * dx + py * dy + pz * dz) / len2;
                    if (t <= 1e-4f || t >= 1f - 1e-4f) continue;
                    float ex = px - dx * t, ey = py - dy * t, ez = pz - dz * t;
                    if (ex * ex + ey * ey + ez * ez > tol2) continue;
                    hits.add(new float[]{t, v});
                }
                if (!hits.isEmpty()) {
                    hits.sort((p, q) -> Float.compare(p[0], q[0]));
                    for (float[] hit : hits) {
                        int v = (int) hit[1];
                        if (expanded.get(expanded.size() - 1) != v) expanded.add(v);
                    }
                }
            }
            int[] polygon = new int[expanded.size()];
            for (int i = 0; i < polygon.length; i++) polygon[i] = expanded.get(i);
            out[f] = polygon;
        }
        return out;
    }

    private static long weldKey(float x, float y, float z) {
        long bx = Math.round(x * 10000f) + 100000L;
        long by = Math.round(y * 10000f) + 100000L;
        long bz = Math.round(z * 10000f) + 100000L;
        return (bx << 40) | (by << 20) | bz;
    }

    private static List<Poly> union(Node a, Node b) {
        a.clipTo(b);
        b.clipTo(a);
        b.invert();
        b.clipTo(a);
        b.invert();
        a.build(b.allPolygons());
        return a.allPolygons();
    }

    private static List<Poly> subtract(Node a, Node b) {
        a.invert();
        a.clipTo(b);
        b.clipTo(a);
        b.invert();
        b.clipTo(a);
        b.invert();
        a.build(b.allPolygons());
        a.invert();
        return a.allPolygons();
    }

    private static List<Poly> intersect(Node a, Node b) {
        a.invert();
        b.clipTo(a);
        b.invert();
        a.clipTo(b);
        b.clipTo(a);
        a.build(b.allPolygons());
        a.invert();
        return a.allPolygons();
    }

    // ------------------------------------------------------------ BSP primitives

    private static final class Vec {
        final float x, y, z;

        Vec(float x, float y, float z) {
            this.x = x;
            this.y = y;
            this.z = z;
        }

        Vec negate() {
            return new Vec(-x, -y, -z);
        }

        Vec minus(Vec o) {
            return new Vec(x - o.x, y - o.y, z - o.z);
        }

        Vec plus(Vec o) {
            return new Vec(x + o.x, y + o.y, z + o.z);
        }

        Vec times(float s) {
            return new Vec(x * s, y * s, z * s);
        }

        float dot(Vec o) {
            return x * o.x + y * o.y + z * o.z;
        }

        Vec cross(Vec o) {
            return new Vec(y * o.z - z * o.y, z * o.x - x * o.z, x * o.y - y * o.x);
        }

        Vec normalize() {
            float len = (float) Math.sqrt(x * x + y * y + z * z);
            if (len < 1e-12f) return new Vec(0f, 0f, 0f);
            return new Vec(x / len, y / len, z / len);
        }

        Vec lerp(Vec o, float t) {
            return new Vec(x + (o.x - x) * t, y + (o.y - y) * t, z + (o.z - z) * t);
        }
    }

    private static final class Plane {
        final Vec normal;
        final float w;

        Plane(Vec normal, float w) {
            this.normal = normal;
            this.w = w;
        }

        static Plane fromPoints(Vec a, Vec b, Vec c) {
            Vec n = b.minus(a).cross(c.minus(a)).normalize();
            if (n.dot(n) < 1e-10f) return null;
            return new Plane(n, n.dot(a));
        }

        void flip() {
            // Plane wrapper is immutable; Node.invert replaces it.
        }
    }

    private static final class Poly {
        final Vec[] verts;
        final Plane plane;

        Poly(Vec[] verts, Plane plane) {
            this.verts = verts;
            this.plane = plane;
        }

        Poly flipped() {
            Vec[] flipped = new Vec[verts.length];
            for (int i = 0; i < verts.length; i++) flipped[i] = verts[verts.length - 1 - i];
            Plane p = new Plane(plane.normal.negate(), -plane.w);
            return new Poly(flipped, p);
        }
    }

    private static final class Node {
        Plane plane;
        Node front;
        Node back;
        final ArrayList<Poly> polygons = new ArrayList<>();

        Node(List<Poly> polys) {
            build(polys);
        }

        void build(List<Poly> polys) {
            if (polys == null || polys.isEmpty()) return;
            if (plane == null) plane = polys.get(0).plane;
            ArrayList<Poly> frontList = new ArrayList<>();
            ArrayList<Poly> backList = new ArrayList<>();
            for (Poly poly : polys) {
                if (poly == null) continue;
                splitPolygon(plane, poly, polygons, polygons, frontList, backList);
            }
            if (!frontList.isEmpty()) {
                if (front == null) front = new Node(frontList);
                else front.build(frontList);
            }
            if (!backList.isEmpty()) {
                if (back == null) back = new Node(backList);
                else back.build(backList);
            }
        }

        Node() {}

        void invert() {
            for (int i = 0; i < polygons.size(); i++) polygons.set(i, polygons.get(i).flipped());
            if (plane != null) plane = new Plane(plane.normal.negate(), -plane.w);
            if (front != null) front.invert();
            if (back != null) back.invert();
            Node tmp = front;
            front = back;
            back = tmp;
        }

        List<Poly> clipPolygons(List<Poly> polys) {
            if (plane == null) return new ArrayList<>(polys);
            ArrayList<Poly> frontList = new ArrayList<>();
            ArrayList<Poly> backList = new ArrayList<>();
            for (Poly poly : polys) {
                if (poly == null) continue;
                splitPolygon(plane, poly, frontList, backList, frontList, backList);
            }
            if (front != null) frontList = new ArrayList<>(front.clipPolygons(frontList));
            if (back != null) backList = new ArrayList<>(back.clipPolygons(backList));
            else backList.clear();
            frontList.addAll(backList);
            return frontList;
        }

        void clipTo(Node other) {
            if (other == null) return;
            ArrayList<Poly> clipped = new ArrayList<>(other.clipPolygons(polygons));
            polygons.clear();
            polygons.addAll(clipped);
            if (front != null) front.clipTo(other);
            if (back != null) back.clipTo(other);
        }

        List<Poly> allPolygons() {
            ArrayList<Poly> out = new ArrayList<>(polygons);
            if (front != null) out.addAll(front.allPolygons());
            if (back != null) out.addAll(back.allPolygons());
            return out;
        }
    }

    private static void splitPolygon(Plane plane, Poly poly, List<Poly> coplanarFront,
                                     List<Poly> coplanarBack, List<Poly> front, List<Poly> back) {
        final int COPLANAR = 0, FRONT = 1, BACK = 2, SPANNING = 3;
        int polygonType = 0;
        int n = poly.verts.length;
        int[] types = new int[n];
        for (int i = 0; i < n; i++) {
            Vec v = poly.verts[i];
            float t = plane.normal.dot(v) - plane.w;
            int type = t < -EPS ? BACK : (t > EPS ? FRONT : COPLANAR);
            polygonType |= type;
            types[i] = type;
        }
        switch (polygonType) {
            case COPLANAR:
                if (plane.normal.dot(poly.plane.normal) > 0f) coplanarFront.add(poly);
                else coplanarBack.add(poly);
                break;
            case FRONT:
                front.add(poly);
                break;
            case BACK:
                back.add(poly);
                break;
            case SPANNING: {
                ArrayList<Vec> f = new ArrayList<>();
                ArrayList<Vec> b = new ArrayList<>();
                for (int i = 0; i < n; i++) {
                    int j = (i + 1) % n;
                    int ti = types[i], tj = types[j];
                    Vec vi = poly.verts[i], vj = poly.verts[j];
                    if (ti != BACK) f.add(vi);
                    if (ti != FRONT) b.add(vi);
                    if ((ti | tj) == SPANNING) {
                        float denom = plane.normal.dot(vj.minus(vi));
                        if (Math.abs(denom) < 1e-12f) continue;
                        float t = (plane.w - plane.normal.dot(vi)) / denom;
                        Vec v = vi.lerp(vj, t);
                        f.add(v);
                        b.add(v);
                    }
                }
                if (f.size() >= 3) {
                    Plane fp = Plane.fromPoints(f.get(0), f.get(1), f.get(2));
                    if (fp != null) front.add(new Poly(f.toArray(new Vec[f.size()]), fp));
                }
                if (b.size() >= 3) {
                    Plane bp = Plane.fromPoints(b.get(0), b.get(1), b.get(2));
                    if (bp != null) back.add(new Poly(b.toArray(new Vec[b.size()]), bp));
                }
                break;
            }
            default:
                break;
        }
    }
}
