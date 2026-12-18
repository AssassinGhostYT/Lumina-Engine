package com.lumina.engine.ui.modeling;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Pure-Java topology tools for editable meshes: extrude, inset, bevel, subdivide and loop cut.
 * Every operation builds an explicit polygon mesh and returns a new immutable EditableMesh.
 */
final class MeshOperations {
    enum Operation { EXTRUDE, INSET, BEVEL, SUBDIVIDE, LOOP_CUT }

    private MeshOperations() {}

    static float defaultAmount(Operation op) {
        if (op == null) return 0.2f;
        switch (op) {
            case EXTRUDE: return 0.38f;
            case INSET: return 0.22f;
            case BEVEL: return 0.18f;
            default: return 0.5f;
        }
    }

    static EditableMesh apply(EditableMesh mesh, StudioEdit.Element element, int index, Operation op) {
        if (mesh == null || element == null || op == null) return null;
        PolyMesh pm = PolyMesh.from(mesh);
        if (pm == null) return null;
        float amount = defaultAmount(op);
        switch (op) {
            case EXTRUDE:
                if (!extrude(pm, element, index, amount)) return null;
                break;
            case INSET:
                if (element != StudioEdit.Element.FACE || !validIndex(index, pm.faces.size())) return null;
                if (!insetFace(pm, index, amount, 0f)) return null;
                break;
            case BEVEL:
                if (!bevel(pm, element, index, amount)) return null;
                break;
            case SUBDIVIDE:
                if (!subdivide(pm, element, index)) return null;
                break;
            case LOOP_CUT:
                if (!loopCut(pm, element, index)) return null;
                break;
            default:
                return null;
        }
        EditableMesh out = pm.build();
        if (out == null) return null;
        out.revision = mesh.revision + 1;
        return out;
    }

    private static boolean validIndex(int index, int count) {
        return index >= 0 && index < count;
    }

    // ------------------------------------------------------------ operations

    private static boolean extrude(PolyMesh pm, StudioEdit.Element element, int index, float amount) {
        if (element == StudioEdit.Element.VERTEX) {
            if (!validIndex(index, pm.vertexCount())) return false;
            float[] normal = pm.vertexNormal(index);
            float[] p = pm.vertex(index);
            pm.setVertex(index, p[0] + normal[0] * amount, p[1] + normal[1] * amount, p[2] + normal[2] * amount);
            return true;
        }
        if (element == StudioEdit.Element.EDGE) {
            if (!validIndex(index, pm.edgeCount())) return false;
            Edge e = pm.edge(index);
            float[] n = pm.averageFaceNormalForEdge(e.a, e.b);
            if (n == null) {
                float[] a = pm.vertex(e.a), b = pm.vertex(e.b);
                n = normalizeOr(a[0] + b[0], a[1] + b[1], a[2] + b[2], new float[]{0f, 1f, 0f});
            }
            float[] a = pm.vertex(e.a), b = pm.vertex(e.b);
            int na = pm.addVertex(a[0] + n[0] * amount, a[1] + n[1] * amount, a[2] + n[2] * amount);
            int nb = pm.addVertex(b[0] + n[0] * amount, b[1] + n[1] * amount, b[2] + n[2] * amount);
            pm.addFace(new int[]{e.a, e.b, nb, na});
            return true;
        }
        if (element == StudioEdit.Element.FACE) {
            if (!validIndex(index, pm.faces.size())) return false;
            int[] polygon = pm.faces.get(index).clone();
            if (polygon.length < 3) return false;
            float[] n = pm.faceNormal(index);
            int m = polygon.length;
            int[] lifted = new int[m];
            for (int i = 0; i < m; i++) {
                float[] p = pm.vertex(polygon[i]);
                lifted[i] = pm.addVertex(p[0] + n[0] * amount, p[1] + n[1] * amount, p[2] + n[2] * amount);
            }
            pm.faces.set(index, lifted);
            for (int i = 0; i < m; i++) {
                int j = (i + 1) % m;
                pm.addFace(new int[]{polygon[i], polygon[j], lifted[j], lifted[i]});
            }
            return true;
        }
        return false;
    }

    private static boolean insetFace(PolyMesh pm, int faceIndex, float factor, float lift) {
        if (!validIndex(faceIndex, pm.faces.size())) return false;
        int[] polygon = pm.faces.get(faceIndex).clone();
        int m = polygon.length;
        if (m < 3) return false;
        float[] centroid = pm.centroid(faceIndex);
        float[] normal = pm.faceNormal(faceIndex);
        float f = Math.max(0.02f, Math.min(0.85f, factor));
        int[] inner = new int[m];
        for (int i = 0; i < m; i++) {
            float[] p = pm.vertex(polygon[i]);
            inner[i] = pm.addVertex(
                    p[0] + (centroid[0] - p[0]) * f + normal[0] * lift,
                    p[1] + (centroid[1] - p[1]) * f + normal[1] * lift,
                    p[2] + (centroid[2] - p[2]) * f + normal[2] * lift);
        }
        pm.faces.set(faceIndex, inner);
        for (int i = 0; i < m; i++) {
            int j = (i + 1) % m;
            pm.addFace(new int[]{polygon[i], polygon[j], inner[j], inner[i]});
        }
        return true;
    }

    private static boolean bevel(PolyMesh pm, StudioEdit.Element element, int index, float amount) {
        if (element == StudioEdit.Element.FACE) {
            if (!validIndex(index, pm.faces.size())) return false;
            float factor = Math.max(0.08f, Math.min(0.45f, amount * 1.5f));
            return insetFace(pm, index, factor, amount * 0.7f);
        }
        if (element == StudioEdit.Element.EDGE) {
            if (!validIndex(index, pm.edgeCount())) return false;
            Edge e = pm.edge(index);
            float[] n = pm.averageFaceNormalForEdge(e.a, e.b);
            if (n == null) n = new float[]{0f, 1f, 0f};
            float[] a = pm.vertex(e.a), b = pm.vertex(e.b);
            float p1x = a[0] + (b[0] - a[0]) / 3f - n[0] * amount;
            float p1y = a[1] + (b[1] - a[1]) / 3f - n[1] * amount;
            float p1z = a[2] + (b[2] - a[2]) / 3f - n[2] * amount;
            float p2x = a[0] + (b[0] - a[0]) * 2f / 3f - n[0] * amount;
            float p2y = a[1] + (b[1] - a[1]) * 2f / 3f - n[1] * amount;
            float p2z = a[2] + (b[2] - a[2]) * 2f / 3f - n[2] * amount;
            int p1 = pm.addVertex(p1x, p1y, p1z);
            int p2 = pm.addVertex(p2x, p2y, p2z);
            boolean touched = false;
            for (int f = 0; f < pm.faces.size(); f++) {
                int[] polygon = pm.faces.get(f);
                if (polygon == null || polygon.length < 3) continue;
                int m = polygon.length;
                ArrayList<Integer> out = null;
                for (int i = 0; i < m; i++) {
                    int cur = polygon[i], next = polygon[(i + 1) % m];
                    boolean forward = cur == e.a && next == e.b;
                    boolean backward = cur == e.b && next == e.a;
                    if (!forward && !backward) continue;
                    if (out == null) {
                        out = new ArrayList<>(m + 2);
                        for (int k = 0; k < i; k++) out.add(polygon[k]);
                    }
                    out.add(cur);
                    if (forward) { out.add(p1); out.add(p2); }
                    else { out.add(p2); out.add(p1); }
                    for (int k = i + 1; k < m; k++) out.add(polygon[k]);
                    touched = true;
                    break;
                }
                if (out != null) pm.faces.set(f, toIntArray(out));
            }
            if (!touched) return false;
            return true;
        }
        if (element == StudioEdit.Element.VERTEX) {
            if (!validIndex(index, pm.vertexCount())) return false;
            return bevelVertex(pm, index, amount);
        }
        return false;
    }

    private static boolean bevelVertex(PolyMesh pm, int v, float amount) {
        float[] center = pm.vertex(v);
        float[] vn = pm.vertexNormal(v);
        LinkedHashMap<Integer, Integer> pointByNeighbor = new LinkedHashMap<>();
        ArrayList<Integer> incidentFaces = new ArrayList<>();
        for (int f = 0; f < pm.faces.size(); f++) {
            int[] polygon = pm.faces.get(f);
            if (polygon == null) continue;
            for (int i = 0; i < polygon.length; i++) {
                if (polygon[i] != v) continue;
                incidentFaces.add(f);
                int prev = polygon[(i - 1 + polygon.length) % polygon.length];
                int next = polygon[(i + 1) % polygon.length];
                ensureEdgePoint(pm, pointByNeighbor, center, v, prev, amount);
                ensureEdgePoint(pm, pointByNeighbor, center, v, next, amount);
                break;
            }
        }
        if (incidentFaces.isEmpty() || pointByNeighbor.size() < 2) return false;
        boolean modified = false;
        for (int f : incidentFaces) {
            int[] polygon = pm.faces.get(f);
            int at = -1;
            for (int i = 0; i < polygon.length; i++) if (polygon[i] == v) { at = i; break; }
            if (at < 0) continue;
            int prev = polygon[(at - 1 + polygon.length) % polygon.length];
            int next = polygon[(at + 1) % polygon.length];
            int pPrev = pointByNeighbor.get(prev);
            int pNext = pointByNeighbor.get(next);
            int[] replacement = new int[polygon.length + 1];
            int w = 0;
            for (int i = 0; i < at; i++) replacement[w++] = polygon[i];
            replacement[w++] = pPrev;
            replacement[w++] = pNext;
            for (int i = at + 1; i < polygon.length; i++) replacement[w++] = polygon[i];
            pm.faces.set(f, replacement);
            modified = true;
        }
        if (!modified) return false;
        // Closed corners get a cap polygon; open boundary corners just gain one edge segment.
        if (pointByNeighbor.size() < 3) return true;
        // Build the new cap polygon around the truncated corner, ordered around its normal.
        ArrayList<Integer> cap = new ArrayList<>(pointByNeighbor.values());
        float cx = 0f, cy = 0f, cz = 0f;
        for (int idx : cap) {
            float[] p = pm.vertex(idx);
            cx += p[0]; cy += p[1]; cz += p[2];
        }
        cx /= cap.size(); cy /= cap.size(); cz /= cap.size();
        float[] ref = Math.abs(vn[1]) < 0.9f ? new float[]{0f, 1f, 0f} : new float[]{1f, 0f, 0f};
        float[] u = Mat4.normalize(Mat4.cross(vn, ref));
        if (Mat4.dot(u, u) < 1e-6f) u = new float[]{1f, 0f, 0f};
        float[] wv = Mat4.normalize(Mat4.cross(vn, u));
        final float fcx = cx, fcy = cy, fcz = cz;
        final float[] fu = u, fw = wv;
        cap.sort((ia, ib) -> {
            float[] pa = pm.vertex(ia), pb = pm.vertex(ib);
            float aa = (float) Math.atan2(
                    (pa[0] - fcx) * fw[0] + (pa[1] - fcy) * fw[1] + (pa[2] - fcz) * fw[2],
                    (pa[0] - fcx) * fu[0] + (pa[1] - fcy) * fu[1] + (pa[2] - fcz) * fu[2]);
            float ab = (float) Math.atan2(
                    (pb[0] - fcx) * fw[0] + (pb[1] - fcy) * fw[1] + (pb[2] - fcz) * fw[2],
                    (pb[0] - fcx) * fu[0] + (pb[1] - fcy) * fu[1] + (pb[2] - fcz) * fu[2]);
            return Float.compare(aa, ab);
        });
        int[] capFace = new int[cap.size()];
        for (int i = 0; i < cap.size(); i++) capFace[i] = cap.get(i);
        float[] capNormal = pm.polygonNormal(capFace);
        if (Mat4.dot(capNormal, vn) < 0f) reverse(capFace);
        pm.addFace(capFace);
        return true;
    }

    private static void ensureEdgePoint(PolyMesh pm, Map<Integer, Integer> map, float[] center,
                                        int v, int neighbor, float amount) {
        if (map.containsKey(neighbor)) return;
        float[] q = pm.vertex(neighbor);
        float t = Math.max(0.1f, Math.min(0.45f, amount * 1.5f));
        int idx = pm.addVertex(
                center[0] + (q[0] - center[0]) * t,
                center[1] + (q[1] - center[1]) * t,
                center[2] + (q[2] - center[2]) * t);
        map.put(neighbor, idx);
    }

    private static boolean subdivide(PolyMesh pm, StudioEdit.Element element, int index) {
        HashSet<Integer> targetFaces = new HashSet<>();
        if (element == StudioEdit.Element.FACE) {
            if (!validIndex(index, pm.faces.size())) return false;
            targetFaces.add(index);
        } else if (element == StudioEdit.Element.EDGE) {
            if (!validIndex(index, pm.edgeCount())) return false;
            Edge e = pm.edge(index);
            for (int f = 0; f < pm.faces.size(); f++) if (faceHasEdge(pm.faces.get(f), e.a, e.b)) targetFaces.add(f);
        } else if (element == StudioEdit.Element.VERTEX) {
            if (!validIndex(index, pm.vertexCount())) return false;
            for (int f = 0; f < pm.faces.size(); f++) if (faceHasVertex(pm.faces.get(f), index)) targetFaces.add(f);
        }
        if (targetFaces.isEmpty()) return false;

        HashMap<Long, Integer> midByEdge = new HashMap<>();
        HashMap<Integer, Integer> centers = new HashMap<>();
        ArrayList<int[]> original = copyFaces(pm.faces);
        for (int f : targetFaces) {
            int[] polygon = original.get(f);
            if (polygon == null || polygon.length < 3) continue;
            for (int i = 0; i < polygon.length; i++) {
                midpoint(pm, midByEdge, polygon[i], polygon[(i + 1) % polygon.length]);
            }
            float[] c = pm.centroid(f);
            centers.put(f, pm.addVertex(c[0], c[1], c[2]));
        }
        ArrayList<int[]> nextFaces = new ArrayList<>();
        for (int f = 0; f < original.size(); f++) {
            int[] polygon = original.get(f);
            if (polygon == null || polygon.length < 3) continue;
            if (targetFaces.contains(f)) {
                int center = centers.get(f);
                int m = polygon.length;
                for (int i = 0; i < m; i++) {
                    int cur = polygon[i];
                    int next = polygon[(i + 1) % m];
                    int prev = polygon[(i - 1 + m) % m];
                    int midNext = midByEdge.get(edgeKey(cur, next));
                    int midPrev = midByEdge.get(edgeKey(prev, cur));
                    nextFaces.add(new int[]{cur, midNext, center, midPrev});
                }
            } else {
                ArrayList<Integer> out = new ArrayList<>(polygon.length + 2);
                int m = polygon.length;
                for (int i = 0; i < m; i++) {
                    int cur = polygon[i], next = polygon[(i + 1) % m];
                    out.add(cur);
                    Integer mid = midByEdge.get(edgeKey(cur, next));
                    if (mid != null) out.add(mid);
                }
                if (out.size() >= 3) nextFaces.add(toIntArray(out));
            }
        }
        pm.faces = nextFaces;
        return true;
    }

    private static boolean loopCut(PolyMesh pm, StudioEdit.Element element, int index) {
        Edge start;
        if (element == StudioEdit.Element.EDGE) {
            if (!validIndex(index, pm.edgeCount())) return false;
            start = pm.edge(index);
        } else if (element == StudioEdit.Element.FACE) {
            if (!validIndex(index, pm.faces.size())) return false;
            int[] polygon = pm.faces.get(index);
            if (polygon == null || polygon.length < 2) return false;
            start = new Edge(polygon[0], polygon[1]);
        } else if (element == StudioEdit.Element.VERTEX) {
            if (!validIndex(index, pm.vertexCount())) return false;
            Edge found = null;
            for (int e = 0; e < pm.edgeCount(); e++) {
                Edge candidate = pm.edge(e);
                if (candidate.a == index || candidate.b == index) { found = candidate; break; }
            }
            if (found == null) return false;
            start = found;
        } else {
            return false;
        }

        ArrayList<int[]> original = copyFaces(pm.faces);
        HashMap<Long, ArrayList<Integer>> edgeFaces = new HashMap<>();
        for (int f = 0; f < original.size(); f++) {
            int[] polygon = original.get(f);
            if (polygon == null || polygon.length < 3) continue;
            for (int i = 0; i < polygon.length; i++) {
                long key = edgeKey(polygon[i], polygon[(i + 1) % polygon.length]);
                ArrayList<Integer> list = edgeFaces.get(key);
                if (list == null) { list = new ArrayList<>(); edgeFaces.put(key, list); }
                if (!list.contains(f)) list.add(f);
            }
        }
        ArrayList<Integer> startFaces = edgeFaces.get(edgeKey(start.a, start.b));
        if (startFaces == null || startFaces.isEmpty()) return false;

        HashMap<Long, Integer> midByEdge = new HashMap<>();
        HashMap<Integer, Split> splits = new HashMap<>();
        HashSet<Integer> visited = new HashSet<>();
        for (int startFace : new ArrayList<>(startFaces)) {
            int face = startFace;
            int entryA = start.a, entryB = start.b;
            int guard = 0;
            while (face >= 0 && !visited.contains(face) && guard++ < original.size() + 4) {
                visited.add(face);
                int[] polygon = original.get(face);
                if (polygon == null || polygon.length < 3) break;
                if (polygon.length != 4) {
                    midpoint(pm, midByEdge, entryA, entryB);
                    break;
                }
                int at = -1;
                for (int i = 0; i < 4; i++) {
                    int cur = polygon[i], next = polygon[(i + 1) % 4];
                    if ((cur == entryA && next == entryB) || (cur == entryB && next == entryA)) {
                        at = i;
                        break;
                    }
                }
                if (at < 0) {
                    midpoint(pm, midByEdge, entryA, entryB);
                    break;
                }
                int a = polygon[at];
                int b = polygon[(at + 1) % 4];
                int c = polygon[(at + 2) % 4];
                int d = polygon[(at + 3) % 4];
                int midAB = midpoint(pm, midByEdge, a, b);
                int midCD = midpoint(pm, midByEdge, c, d);
                splits.put(face, new Split(a, b, c, d, midAB, midCD));
                int nextFace = -1;
                ArrayList<Integer> neighbors = edgeFaces.get(edgeKey(c, d));
                if (neighbors != null) {
                    for (int candidate : neighbors) {
                        if (candidate != face && !visited.contains(candidate)) {
                            nextFace = candidate;
                            break;
                        }
                    }
                }
                face = nextFace;
                entryA = c;
                entryB = d;
            }
        }
        if (midByEdge.isEmpty()) return false;

        ArrayList<int[]> nextFaces = new ArrayList<>();
        for (int f = 0; f < original.size(); f++) {
            int[] polygon = original.get(f);
            if (polygon == null || polygon.length < 3) continue;
            Split split = splits.get(f);
            if (split != null) {
                nextFaces.add(new int[]{split.a, split.midAB, split.midCD, split.d});
                nextFaces.add(new int[]{split.midAB, split.b, split.c, split.midCD});
            } else {
                ArrayList<Integer> out = new ArrayList<>(polygon.length + 2);
                int m = polygon.length;
                for (int i = 0; i < m; i++) {
                    int cur = polygon[i], next = polygon[(i + 1) % m];
                    out.add(cur);
                    Integer mid = midByEdge.get(edgeKey(cur, next));
                    if (mid != null) out.add(mid);
                }
                if (out.size() >= 3) nextFaces.add(toIntArray(out));
            }
        }
        pm.faces = nextFaces;
        return true;
    }

    private static int midpoint(PolyMesh pm, Map<Long, Integer> midByEdge, int a, int b) {
        long key = edgeKey(a, b);
        Integer existing = midByEdge.get(key);
        if (existing != null) return existing;
        float[] pa = pm.vertex(a), pb = pm.vertex(b);
        int idx = pm.addVertex((pa[0] + pb[0]) * 0.5f, (pa[1] + pb[1]) * 0.5f, (pa[2] + pb[2]) * 0.5f);
        midByEdge.put(key, idx);
        return idx;
    }

    private static boolean faceHasEdge(int[] polygon, int u, int v) {
        if (polygon == null) return false;
        int m = polygon.length;
        for (int i = 0; i < m; i++) {
            int a = polygon[i], b = polygon[(i + 1) % m];
            if ((a == u && b == v) || (a == v && b == u)) return true;
        }
        return false;
    }

    private static boolean faceHasVertex(int[] polygon, int v) {
        if (polygon == null) return false;
        for (int a : polygon) if (a == v) return true;
        return false;
    }

    private static long edgeKey(int a, int b) {
        int lo = Math.min(a, b), hi = Math.max(a, b);
        return ((long) lo << 32) ^ (hi & 0xffffffffL);
    }

    private static ArrayList<int[]> copyFaces(ArrayList<int[]> faces) {
        ArrayList<int[]> out = new ArrayList<>(faces.size());
        for (int[] face : faces) out.add(face == null ? null : face.clone());
        return out;
    }

    private static int[] toIntArray(List<Integer> list) {
        int[] out = new int[list.size()];
        for (int i = 0; i < out.length; i++) out[i] = list.get(i);
        return out;
    }

    private static void reverse(int[] a) {
        for (int i = 0, j = a.length - 1; i < j; i++, j--) {
            int t = a[i]; a[i] = a[j]; a[j] = t;
        }
    }

    private static float[] normalizeOr(float x, float y, float z, float[] fallback) {
        float len = (float) Math.sqrt(x * x + y * y + z * z);
        if (len < 1e-7f) return fallback;
        return new float[]{x / len, y / len, z / len};
    }

    // ------------------------------------------------------------ polygon mesh helper

    private static final class Edge {
        final int a, b;
        Edge(int a, int b) { this.a = a; this.b = b; }
    }

    private static final class Split {
        final int a, b, c, d, midAB, midCD;
        Split(int a, int b, int c, int d, int midAB, int midCD) {
            this.a = a; this.b = b; this.c = c; this.d = d;
            this.midAB = midAB; this.midCD = midCD;
        }
    }

    private static final class PolyMesh {
        StudioPrimitive primitive;
        boolean smooth;
        ArrayList<float[]> vertices = new ArrayList<>();
        ArrayList<int[]> faces = new ArrayList<>();
        HashMap<Long, Edge> edgeCache;
        int edgeCacheSize = -1;
        int edgeCacheVertexCount = -1;

        static PolyMesh from(EditableMesh mesh) {
            if (mesh == null || mesh.positions.length < 9 || mesh.faces == null || mesh.faces.length == 0) return null;
            PolyMesh pm = new PolyMesh();
            pm.primitive = mesh.primitive;
            pm.smooth = mesh.smooth;
            for (int i = 0; i < mesh.vertexCount(); i++) {
                int o = i * 3;
                pm.vertices.add(new float[]{mesh.positions[o], mesh.positions[o + 1], mesh.positions[o + 2]});
            }
            for (int[] polygon : mesh.faces) {
                if (polygon != null && polygon.length >= 3) pm.faces.add(polygon.clone());
            }
            return pm.faces.isEmpty() ? null : pm;
        }

        int vertexCount() { return vertices.size(); }
        int edgeCount() { return buildEdges().size(); }

        Edge edge(int index) {
            ArrayList<Edge> list = buildEdges();
            return index >= 0 && index < list.size() ? list.get(index) : null;
        }

        private ArrayList<Edge> buildEdges() {
            if (edgeCache != null && edgeCacheSize == faces.size() && edgeCacheVertexCount == vertices.size()) {
                ArrayList<Edge> list = new ArrayList<>(edgeCache.values());
                return list;
            }
            LinkedHashMap<Long, Edge> map = new LinkedHashMap<>();
            for (int[] polygon : faces) {
                int m = polygon.length;
                for (int i = 0; i < m; i++) {
                    int a = polygon[i], b = polygon[(i + 1) % m];
                    if (a == b) continue;
                    long key = edgeKey(a, b);
                    if (!map.containsKey(key)) map.put(key, new Edge(Math.min(a, b), Math.max(a, b)));
                }
            }
            edgeCache = map;
            edgeCacheSize = faces.size();
            edgeCacheVertexCount = vertices.size();
            return new ArrayList<>(map.values());
        }

        float[] vertex(int i) { return vertices.get(i); }

        void setVertex(int i, float x, float y, float z) {
            vertices.set(i, new float[]{x, y, z});
            edgeCache = null;
        }

        int addVertex(float x, float y, float z) {
            vertices.add(new float[]{x, y, z});
            edgeCache = null;
            return vertices.size() - 1;
        }

        void addFace(int[] polygon) {
            if (polygon == null || polygon.length < 3) return;
            faces.add(polygon);
            edgeCache = null;
        }

        float[] faceNormal(int faceIndex) {
            return polygonNormal(faces.get(faceIndex));
        }

        float[] polygonNormal(int[] polygon) {
            if (polygon == null || polygon.length < 3) return new float[]{0f, 1f, 0f};
            float nx = 0f, ny = 0f, nz = 0f;
            for (int i = 0; i < polygon.length; i++) {
                float[] a = vertex(polygon[i]);
                float[] b = vertex(polygon[(i + 1) % polygon.length]);
                nx += (a[1] - b[1]) * (a[2] + b[2]);
                ny += (a[2] - b[2]) * (a[0] + b[0]);
                nz += (a[0] - b[0]) * (a[1] + b[1]);
            }
            return normalizeOr(nx, ny, nz, new float[]{0f, 1f, 0f});
        }

        float[] centroid(int faceIndex) {
            int[] polygon = faces.get(faceIndex);
            float x = 0f, y = 0f, z = 0f;
            for (int v : polygon) {
                float[] p = vertex(v);
                x += p[0]; y += p[1]; z += p[2];
            }
            float inv = 1f / Math.max(1, polygon.length);
            return new float[]{x * inv, y * inv, z * inv};
        }

        float[] vertexNormal(int v) {
            float x = 0f, y = 0f, z = 0f;
            int count = 0;
            for (int[] polygon : faces) {
                boolean contains = false;
                for (int idx : polygon) if (idx == v) { contains = true; break; }
                if (!contains) continue;
                float[] n = polygonNormal(polygon);
                x += n[0]; y += n[1]; z += n[2];
                count++;
            }
            if (count == 0) return new float[]{0f, 1f, 0f};
            return normalizeOr(x, y, z, new float[]{0f, 1f, 0f});
        }

        float[] averageFaceNormalForEdge(int a, int b) {
            float x = 0f, y = 0f, z = 0f;
            int count = 0;
            for (int[] polygon : faces) {
                if (!faceHasEdge(polygon, a, b)) continue;
                float[] n = polygonNormal(polygon);
                x += n[0]; y += n[1]; z += n[2];
                count++;
            }
            if (count == 0) return null;
            return normalizeOr(x, y, z, new float[]{0f, 1f, 0f});
        }

        EditableMesh build() {
            if (vertices.isEmpty() || faces.isEmpty()) return null;
            int n = vertices.size();
            boolean[] used = new boolean[n];
            for (int[] polygon : faces) {
                if (polygon == null || polygon.length < 3) continue;
                for (int v : polygon) {
                    if (v < 0 || v >= n) return null;
                    used[v] = true;
                }
            }
            int[] remap = new int[n];
            int usedCount = 0;
            for (int i = 0; i < n; i++) {
                if (used[i]) remap[i] = usedCount++;
                else remap[i] = -1;
            }
            if (usedCount < 3) return null;
            float[] positions = new float[usedCount * 3];
            for (int i = 0; i < n; i++) {
                if (!used[i]) continue;
                float[] p = vertices.get(i);
                int o = remap[i] * 3;
                positions[o] = p[0];
                positions[o + 1] = p[1];
                positions[o + 2] = p[2];
            }
            int[][] clean = new int[faces.size()][];
            int cf = 0;
            for (int[] polygon : faces) {
                if (polygon == null || polygon.length < 3) continue;
                int[] mapped = new int[polygon.length];
                for (int i = 0; i < polygon.length; i++) mapped[i] = remap[polygon[i]];
                clean[cf++] = mapped;
            }
            if (cf == 0) return null;
            int[][] finalFaces = new int[cf][];
            System.arraycopy(clean, 0, finalFaces, 0, cf);
            return EditableMesh.fromPolygons(primitive, positions, finalFaces, smooth);
        }
    }
}
