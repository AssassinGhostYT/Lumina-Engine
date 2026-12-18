package com.lumina.engine.ui.modeling;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Editable topology derived from a primitive's solid geometry: welded vertices, triangle list,
 * grouped faces and a deduplicated edge list. Positions are in object-local space.
 */
final class EditableMesh {
    final StudioPrimitive primitive;
    final float[] positions;
    final int[] triangles;
    final int[] triangleFace;
    final int[][] faces;
    /** All vertices touched by each face, including any interior vertices of polygon faces. */
    final int[][] faceVertices;
    final int[] edges;
    /** Smooth-shaded vertices (one normal per welded position) keep averaged normals after edits. */
    final boolean smooth;
    /** Incremented whenever positions change so normals and GPU buffers can be refreshed. */
    int revision;

    private float[] solidCache;
    private int solidCacheRevision = -1;

    private EditableMesh(StudioPrimitive primitive, float[] positions, int[] triangles, int[] triangleFace,
                         int[][] faces, int[][] faceVertices, int[] edges, boolean smooth) {
        this.primitive = primitive;
        this.positions = positions;
        this.triangles = triangles;
        this.triangleFace = triangleFace;
        this.faces = faces;
        this.faceVertices = faceVertices;
        this.edges = edges;
        this.smooth = smooth;
    }

    /** Builds an editable copy from the primitive geometry, optionally replacing vertex positions. */
    static EditableMesh fromPrimitive(StudioPrimitive primitive, float[] vertexOverride) {
        if (primitive == null || primitive.wire) return null;
        return fromSolid(primitive, PrimitiveGeometry.solid(primitive), vertexOverride);
    }

    /** Builds an editable mesh from a custom solid geometry (used by 3D text and mesh operations). */
    static EditableMesh fromSolid(StudioPrimitive primitive, float[] geo, float[] vertexOverride) {
        if (primitive == null || primitive.wire || geo == null) return null;
        int rawVertices = geo.length / 6;
        if (rawVertices < 3) return null;

        LinkedHashMap<Long, Integer> weld = new LinkedHashMap<>();
        ArrayList<Float> posList = new ArrayList<>();
        int[] rawToUnique = new int[rawVertices];
        boolean[] smoothVertex = new boolean[rawVertices];
        float[] firstNormals = new float[rawVertices * 3];

        for (int i = 0; i < rawVertices; i++) {
            int o = i * 6;
            float x = geo[o], y = geo[o + 1], z = geo[o + 2];
            float nx = geo[o + 3], ny = geo[o + 4], nz = geo[o + 5];
            long key = weldKey(x, y, z);
            Integer found = weld.get(key);
            int idx;
            if (found == null) {
                idx = posList.size() / 3;
                weld.put(key, idx);
                posList.add(x);
                posList.add(y);
                posList.add(z);
                smoothVertex[idx] = true;
                firstNormals[idx * 3] = nx;
                firstNormals[idx * 3 + 1] = ny;
                firstNormals[idx * 3 + 2] = nz;
            } else {
                idx = found;
                float dot = firstNormals[idx * 3] * nx + firstNormals[idx * 3 + 1] * ny + firstNormals[idx * 3 + 2] * nz;
                if (dot < 0.999f) smoothVertex[idx] = false;
            }
            rawToUnique[i] = idx;
        }

        // Triangulate, dropping collapsed triangles (poles of a UV sphere).
        int maxTris = rawVertices / 3;
        int[] triTmp = new int[maxTris * 3];
        int triCount = 0;
        for (int t = 0; t < maxTris; t++) {
            int a = rawToUnique[t * 3];
            int b = rawToUnique[t * 3 + 1];
            int c = rawToUnique[t * 3 + 2];
            if (a == b || b == c || a == c) continue;
            triTmp[triCount * 3] = a;
            triTmp[triCount * 3 + 1] = b;
            triTmp[triCount * 3 + 2] = c;
            triCount++;
        }
        int[] triangles = Arrays.copyOf(triTmp, triCount * 3);
        float[] positions = new float[posList.size()];
        for (int i = 0; i < positions.length; i++) positions[i] = posList.get(i);
        int vertexCount = positions.length / 3;
        boolean smooth = true;
        for (int i = 0; i < vertexCount; i++) {
            if (!smoothVertex[i]) {
                smooth = false;
                break;
            }
        }

        // Group coplanar triangles that share an edge into polygon faces.
        int[] parent = new int[triCount];
        for (int i = 0; i < triCount; i++) parent[i] = i;
        float[] triNormals = new float[triCount * 3];
        for (int t = 0; t < triCount; t++) {
            int ia = triangles[t * 3] * 3, ib = triangles[t * 3 + 1] * 3, ic = triangles[t * 3 + 2] * 3;
            float ax = positions[ia], ay = positions[ia + 1], az = positions[ia + 2];
            float bx = positions[ib], by = positions[ib + 1], bz = positions[ib + 2];
            float cx = positions[ic], cy = positions[ic + 1], cz = positions[ic + 2];
            float e1x = bx - ax, e1y = by - ay, e1z = bz - az;
            float e2x = cx - ax, e2y = cy - ay, e2z = cz - az;
            float nx = e1y * e2z - e1z * e2y;
            float ny = e1z * e2x - e1x * e2z;
            float nz = e1x * e2y - e1y * e2x;
            float len = (float) Math.sqrt(nx * nx + ny * ny + nz * nz);
            if (len > 1e-9f) {
                triNormals[t * 3] = nx / len;
                triNormals[t * 3 + 1] = ny / len;
                triNormals[t * 3 + 2] = nz / len;
            }
        }
        HashMap<Long, Integer> edgeOwner = new HashMap<>();
        for (int t = 0; t < triCount; t++) {
            for (int e = 0; e < 3; e++) {
                int va = triangles[t * 3 + e];
                int vb = triangles[t * 3 + (e + 1) % 3];
                long key = pairKey(va, vb, vertexCount);
                Integer other = edgeOwner.get(key);
                if (other == null) {
                    edgeOwner.put(key, t);
                } else if (other != t && normalsMatch(triNormals, other, t)) {
                    union(parent, other, t);
                }
            }
        }

        LinkedHashMap<Integer, List<Integer>> groups = new LinkedHashMap<>();
        for (int t = 0; t < triCount; t++) {
            int root = find(parent, t);
            List<Integer> list = groups.get(root);
            if (list == null) {
                list = new ArrayList<>();
                groups.put(root, list);
            }
            list.add(t);
        }

        ArrayList<int[]> faceList = new ArrayList<>();
        ArrayList<int[]> faceVertexList = new ArrayList<>();
        int[] triangleFace = new int[triCount];
        Arrays.fill(triangleFace, -1);
        LinkedHashMap<Long, int[]> allEdges = new LinkedHashMap<>();
        for (List<Integer> group : groups.values()) {
            HashMap<Long, Integer> boundaryCount = new HashMap<>();
            for (int t : group) {
                for (int e = 0; e < 3; e++) {
                    int va = triangles[t * 3 + e];
                    int vb = triangles[t * 3 + (e + 1) % 3];
                    long key = pairKey(va, vb, vertexCount);
                    Integer c = boundaryCount.get(key);
                    boundaryCount.put(key, c == null ? 1 : c + 1);
                }
            }
            int[] polygon = boundaryLoop(boundaryCount, vertexCount);
            if (polygon == null || polygon.length < 3) continue;
            // boundaryLoop is undirected; align the polygon winding with the source triangles.
            if (!group.isEmpty()) {
                int sample = group.get(0);
                float[] pn = polygonNormal(positions, polygon);
                float dot = pn[0] * triNormals[sample * 3]
                        + pn[1] * triNormals[sample * 3 + 1]
                        + pn[2] * triNormals[sample * 3 + 2];
                if (dot < 0f) {
                    for (int i = 0, j = polygon.length - 1; i < j; i++, j--) {
                        int tmp = polygon[i];
                        polygon[i] = polygon[j];
                        polygon[j] = tmp;
                    }
                }
            }
            int faceIndex = faceList.size();
            faceList.add(polygon);
            LinkedHashMap<Integer, Boolean> uniqueVertices = new LinkedHashMap<>();
            for (int t : group) {
                uniqueVertices.put(triangles[t * 3], Boolean.TRUE);
                uniqueVertices.put(triangles[t * 3 + 1], Boolean.TRUE);
                uniqueVertices.put(triangles[t * 3 + 2], Boolean.TRUE);
                triangleFace[t] = faceIndex;
            }
            int[] touched = new int[uniqueVertices.size()];
            int tv = 0;
            for (Integer vertex : uniqueVertices.keySet()) touched[tv++] = vertex;
            faceVertexList.add(touched);
            for (int e = 0; e < polygon.length; e++) {
                int va = polygon[e];
                int vb = polygon[(e + 1) % polygon.length];
                long key = pairKey(va, vb, vertexCount);
                int lo = Math.min(va, vb), hi = Math.max(va, vb);
                allEdges.put(key, new int[]{lo, hi});
            }
        }

        int[][] faces = faceList.toArray(new int[faceList.size()][]);
        int[][] faceVertices = faceVertexList.toArray(new int[faceVertexList.size()][]);
        int[] edges = new int[allEdges.size() * 2];
        int ep = 0;
        for (int[] pair : allEdges.values()) {
            edges[ep++] = pair[0];
            edges[ep++] = pair[1];
        }
        EditableMesh mesh = new EditableMesh(primitive, positions, triangles, triangleFace, faces, faceVertices, edges, smooth);
        if (vertexOverride != null && vertexOverride.length == positions.length) {
            System.arraycopy(vertexOverride, 0, mesh.positions, 0, positions.length);
            for (float value : mesh.positions) {
                if (!Float.isFinite(value)) {
                    System.arraycopy(positions, 0, mesh.positions, 0, positions.length);
                    break;
                }
            }
        }
        return mesh;
    }

    /**
     * Rebuilds an editable mesh from explicit polygon faces. Triangles, per-face vertex lists
     * and the deduplicated edge list are derived from the polygons, preserving topology edits.
     */
    static EditableMesh fromPolygons(StudioPrimitive primitive, float[] positions, int[][] sourceFaces, boolean smooth) {
        if (primitive == null || primitive.wire || positions == null || sourceFaces == null) return null;
        if (positions.length < 9 || positions.length % 3 != 0 || sourceFaces.length == 0) return null;
        for (float value : positions) if (!Float.isFinite(value)) return null;
        int vertexCount = positions.length / 3;
        if (vertexCount > 200000 || sourceFaces.length > 200000) return null;
        int[][] faces = new int[sourceFaces.length][];
        int[][] faceVertices = new int[sourceFaces.length][];
        int totalTris = 0;
        long edgeEstimate = 0;
        for (int f = 0; f < sourceFaces.length; f++) {
            int[] polygon = sourceFaces[f];
            if (polygon == null || polygon.length < 3) return null;
            HashSet<Integer> unique = new HashSet<>();
            for (int v : polygon) {
                if (v < 0 || v >= vertexCount) return null;
                unique.add(v);
            }
            if (unique.size() < 3) return null;
            faces[f] = polygon.clone();
            int[] touched = new int[unique.size()];
            int ti = 0;
            for (Integer v : unique) touched[ti++] = v;
            faceVertices[f] = touched;
            totalTris += polygon.length - 2;
            edgeEstimate += polygon.length;
        }
        if (totalTris <= 0 || totalTris > 1000000) return null;
        int[] triangles = new int[totalTris * 3];
        int[] triangleFace = new int[totalTris];
        int t = 0;
        for (int f = 0; f < faces.length; f++) {
            int[] polygon = faces[f];
            for (int i = 1; i + 1 < polygon.length; i++) {
                triangles[t * 3] = polygon[0];
                triangles[t * 3 + 1] = polygon[i];
                triangles[t * 3 + 2] = polygon[i + 1];
                triangleFace[t] = f;
                t++;
            }
        }
        LinkedHashMap<Long, long[]> allEdges = new LinkedHashMap<>();
        for (int[] polygon : faces) {
            for (int i = 0; i < polygon.length; i++) {
                int va = polygon[i];
                int vb = polygon[(i + 1) % polygon.length];
                if (va == vb) continue;
                long key = pairKey(va, vb, vertexCount);
                if (!allEdges.containsKey(key)) {
                    allEdges.put(key, new long[]{Math.min(va, vb), Math.max(va, vb)});
                }
            }
        }
        int[] edges = new int[allEdges.size() * 2];
        int ep = 0;
        for (long[] pair : allEdges.values()) {
            edges[ep++] = (int) pair[0];
            edges[ep++] = (int) pair[1];
        }
        return new EditableMesh(primitive, positions.clone(), triangles, triangleFace,
                faces, faceVertices, edges, smooth);
    }

    EditableMesh copy() {
        return new EditableMesh(primitive, positions.clone(), triangles, triangleFace, faces, faceVertices, edges, smooth);
    }

    int vertexCount() {
        return positions.length / 3;
    }

    int edgeCount() {
        return edges.length / 2;
    }

    int faceCount() {
        return faces.length;
    }

    float[] vertex(int index) {
        int o = index * 3;
        return new float[]{positions[o], positions[o + 1], positions[o + 2]};
    }

    /** Current local-space bounds: minX, minY, minZ, maxX, maxY, maxZ. */
    float[] bounds() {
        if (positions.length < 3) return new float[]{-1f, -1f, -1f, 1f, 1f, 1f};
        float minX = positions[0], minY = positions[1], minZ = positions[2];
        float maxX = minX, maxY = minY, maxZ = minZ;
        for (int i = 3; i < positions.length; i += 3) {
            float x = positions[i], y = positions[i + 1], z = positions[i + 2];
            if (x < minX) minX = x;
            if (y < minY) minY = y;
            if (z < minZ) minZ = z;
            if (x > maxX) maxX = x;
            if (y > maxY) maxY = y;
            if (z > maxZ) maxZ = z;
        }
        return new float[]{minX, minY, minZ, maxX, maxY, maxZ};
    }

    /** Interleaved position + color line data for every edge, used for the edit cage. */
    float[] cageLines(int color) {
        float[] out = new float[edges.length * 6];
        int w = 0;
        float r = ((color >> 16) & 0xFF) / 255f;
        float g = ((color >> 8) & 0xFF) / 255f;
        float b = (color & 0xFF) / 255f;
        for (int e = 0; e < edges.length; e += 2) {
            int a = edges[e] * 3, c = edges[e + 1] * 3;
            out[w++] = positions[a]; out[w++] = positions[a + 1]; out[w++] = positions[a + 2];
            out[w++] = r; out[w++] = g; out[w++] = b;
            out[w++] = positions[c]; out[w++] = positions[c + 1]; out[w++] = positions[c + 2];
            out[w++] = r; out[w++] = g; out[w++] = b;
        }
        return out;
    }

    float[] edgeLineData(int edgeIndex, int color) {
        if (edgeIndex < 0 || edgeIndex >= edgeCount()) return new float[0];
        float[] out = new float[12];
        float r = ((color >> 16) & 0xFF) / 255f;
        float g = ((color >> 8) & 0xFF) / 255f;
        float b = (color & 0xFF) / 255f;
        int a = edges[edgeIndex * 2] * 3, c = edges[edgeIndex * 2 + 1] * 3;
        out[0] = positions[a]; out[1] = positions[a + 1]; out[2] = positions[a + 2];
        out[3] = r; out[4] = g; out[5] = b;
        out[6] = positions[c]; out[7] = positions[c + 1]; out[8] = positions[c + 2];
        out[9] = r; out[10] = g; out[11] = b;
        return out;
    }

    float[] faceOutlineData(int faceIndex, int color) {
        if (faceIndex < 0 || faceIndex >= faces.length) return new float[0];
        int[] polygon = faces[faceIndex];
        float[] out = new float[polygon.length * 12];
        float r = ((color >> 16) & 0xFF) / 255f;
        float g = ((color >> 8) & 0xFF) / 255f;
        float b = (color & 0xFF) / 255f;
        int w = 0;
        for (int i = 0; i < polygon.length; i++) {
            int a = polygon[i] * 3;
            int c = polygon[(i + 1) % polygon.length] * 3;
            out[w++] = positions[a]; out[w++] = positions[a + 1]; out[w++] = positions[a + 2];
            out[w++] = r; out[w++] = g; out[w++] = b;
            out[w++] = positions[c]; out[w++] = positions[c + 1]; out[w++] = positions[c + 2];
            out[w++] = r; out[w++] = g; out[w++] = b;
        }
        return out;
    }

    /** Triangles belonging to a face, as raw local-space positions for translucent fill. */
    float[] faceFillData(int faceIndex) {
        if (faceIndex < 0 || faceIndex >= faces.length) return new float[0];
        int count = 0;
        for (int t = 0; t < triangleFace.length; t++) {
            if (triangleFace[t] == faceIndex) count++;
        }
        float[] out = new float[count * 9];
        int w = 0;
        for (int t = 0; t < triangles.length / 3; t++) {
            if (triangleFace[t] != faceIndex) continue;
            for (int k = 0; k < 3; k++) {
                int p = triangles[t * 3 + k] * 3;
                out[w++] = positions[p]; out[w++] = positions[p + 1]; out[w++] = positions[p + 2];
            }
        }
        return out;
    }

    /** Solid geometry (position + normal) rebuilt from the current vertex positions. */
    float[] solidGeometry() {
        if (solidCache != null && solidCacheRevision == revision) return solidCache;
        int vertexCount = vertexCount();
        int triCount = triangles.length / 3;
        float[] vertexNormals = new float[vertexCount * 3];
        if (smooth) {
            for (int t = 0; t < triCount; t++) {
                int ia = triangles[t * 3], ib = triangles[t * 3 + 1], ic = triangles[t * 3 + 2];
                float[] n = faceNormal(ia, ib, ic);
                accumulate(vertexNormals, ia, n);
                accumulate(vertexNormals, ib, n);
                accumulate(vertexNormals, ic, n);
            }
            for (int i = 0; i < vertexCount; i++) {
                int o = i * 3;
                float len = (float) Math.sqrt(vertexNormals[o] * vertexNormals[o]
                        + vertexNormals[o + 1] * vertexNormals[o + 1]
                        + vertexNormals[o + 2] * vertexNormals[o + 2]);
                if (len > 1e-8f) {
                    vertexNormals[o] /= len;
                    vertexNormals[o + 1] /= len;
                    vertexNormals[o + 2] /= len;
                } else {
                    vertexNormals[o] = 0f;
                    vertexNormals[o + 1] = 1f;
                    vertexNormals[o + 2] = 0f;
                }
            }
        }
        float[] out = new float[triCount * 3 * 6];
        int w = 0;
        for (int t = 0; t < triCount; t++) {
            int ia = triangles[t * 3], ib = triangles[t * 3 + 1], ic = triangles[t * 3 + 2];
            float[] fn = smooth ? null : faceNormal(ia, ib, ic);
            for (int k = 0; k < 3; k++) {
                int idx = triangles[t * 3 + k];
                int po = idx * 3;
                out[w++] = positions[po];
                out[w++] = positions[po + 1];
                out[w++] = positions[po + 2];
                if (smooth) {
                    out[w++] = vertexNormals[po];
                    out[w++] = vertexNormals[po + 1];
                    out[w++] = vertexNormals[po + 2];
                } else {
                    out[w++] = fn[0];
                    out[w++] = fn[1];
                    out[w++] = fn[2];
                }
            }
        }
        solidCache = out;
        solidCacheRevision = revision;
        return out;
    }

    /** Nearest ray-triangle hit in local space, or -1 when the ray misses the mesh. */
    float intersectRay(float ox, float oy, float oz, float dx, float dy, float dz) {
        int triCount = triangles.length / 3;
        float bestT = Float.MAX_VALUE;
        for (int t = 0; t < triCount; t++) {
            int ia = triangles[t * 3] * 3;
            int ib = triangles[t * 3 + 1] * 3;
            int ic = triangles[t * 3 + 2] * 3;
            float ax = positions[ia], ay = positions[ia + 1], az = positions[ia + 2];
            float e1x = positions[ib] - ax, e1y = positions[ib + 1] - ay, e1z = positions[ib + 2] - az;
            float e2x = positions[ic] - ax, e2y = positions[ic + 1] - ay, e2z = positions[ic + 2] - az;
            float hx = dy * e2z - dz * e2y;
            float hy = dz * e2x - dx * e2z;
            float hz = dx * e2y - dy * e2x;
            float det = e1x * hx + e1y * hy + e1z * hz;
            if (Math.abs(det) < 1e-8f) continue;
            float inv = 1f / det;
            float sx = ox - ax, sy = oy - ay, sz = oz - az;
            float u = inv * (sx * hx + sy * hy + sz * hz);
            if (u < -1e-5f || u > 1f + 1e-5f) continue;
            float qx = sy * e1z - sz * e1y;
            float qy = sz * e1x - sx * e1z;
            float qz = sx * e1y - sy * e1x;
            float v = inv * (dx * qx + dy * qy + dz * qz);
            if (v < -1e-5f || u + v > 1f + 1e-5f) continue;
            float hit = inv * (e2x * qx + e2y * qy + e2z * qz);
            if (hit > 1e-5f && hit < bestT) bestT = hit;
        }
        return bestT == Float.MAX_VALUE ? -1f : bestT;
    }

    /** Ray-triangle pick in local space; returns the grouped face index or -1. */
    int pickFace(float ox, float oy, float oz, float dx, float dy, float dz) {
        int triCount = triangles.length / 3;
        int bestFace = -1;
        float bestT = Float.MAX_VALUE;
        for (int t = 0; t < triCount; t++) {
            int ia = triangles[t * 3] * 3;
            int ib = triangles[t * 3 + 1] * 3;
            int ic = triangles[t * 3 + 2] * 3;
            float ax = positions[ia], ay = positions[ia + 1], az = positions[ia + 2];
            float e1x = positions[ib] - ax, e1y = positions[ib + 1] - ay, e1z = positions[ib + 2] - az;
            float e2x = positions[ic] - ax, e2y = positions[ic + 1] - ay, e2z = positions[ic + 2] - az;
            float hx = dy * e2z - dz * e2y;
            float hy = dz * e2x - dx * e2z;
            float hz = dx * e2y - dy * e2x;
            float det = e1x * hx + e1y * hy + e1z * hz;
            if (Math.abs(det) < 1e-8f) continue;
            float inv = 1f / det;
            float sx = ox - ax, sy = oy - ay, sz = oz - az;
            float u = inv * (sx * hx + sy * hy + sz * hz);
            if (u < -1e-5f || u > 1f + 1e-5f) continue;
            float qx = sy * e1z - sz * e1y;
            float qy = sz * e1x - sx * e1z;
            float qz = sx * e1y - sy * e1x;
            float v = inv * (dx * qx + dy * qy + dz * qz);
            if (v < -1e-5f || u + v > 1f + 1e-5f) continue;
            float hit = inv * (e2x * qx + e2y * qy + e2z * qz);
            if (hit > 1e-5f && hit < bestT) {
                bestT = hit;
                int face = triangleFace[t];
                if (face >= 0) bestFace = face;
            }
        }
        return bestFace;
    }

    private float[] faceNormal(int ia, int ib, int ic) {
        int oa = ia * 3, ob = ib * 3, oc = ic * 3;
        float ax = positions[oa], ay = positions[oa + 1], az = positions[oa + 2];
        float e1x = positions[ob] - ax, e1y = positions[ob + 1] - ay, e1z = positions[ob + 2] - az;
        float e2x = positions[oc] - ax, e2y = positions[oc + 1] - ay, e2z = positions[oc + 2] - az;
        float nx = e1y * e2z - e1z * e2y;
        float ny = e1z * e2x - e1x * e2z;
        float nz = e1x * e2y - e1y * e2x;
        float len = (float) Math.sqrt(nx * nx + ny * ny + nz * nz);
        if (len < 1e-9f) return new float[]{0f, 1f, 0f};
        return new float[]{nx / len, ny / len, nz / len};
    }

    private static void accumulate(float[] normals, int vertex, float[] n) {
        int o = vertex * 3;
        normals[o] += n[0];
        normals[o + 1] += n[1];
        normals[o + 2] += n[2];
    }

    private static long weldKey(float x, float y, float z) {
        long bx = Math.round(x * 10000f) + 100000L;
        long by = Math.round(y * 10000f) + 100000L;
        long bz = Math.round(z * 10000f) + 100000L;
        return (bx << 40) | (by << 20) | bz;
    }

    private static float[] polygonNormal(float[] positions, int[] polygon) {
        float nx = 0f, ny = 0f, nz = 0f;
        for (int i = 0; i < polygon.length; i++) {
            int a = polygon[i] * 3;
            int b = polygon[(i + 1) % polygon.length] * 3;
            float ax = positions[a], ay = positions[a + 1], az = positions[a + 2];
            float bx = positions[b], by = positions[b + 1], bz = positions[b + 2];
            nx += (ay - by) * (az + bz);
            ny += (az - bz) * (ax + bx);
            nz += (ax - bx) * (ay + by);
        }
        float len = (float) Math.sqrt(nx * nx + ny * ny + nz * nz);
        if (len < 1e-12f) return new float[]{0f, 0f, 0f};
        return new float[]{nx / len, ny / len, nz / len};
    }

    private static long pairKey(int a, int b, int vertexCount) {
        int lo = Math.min(a, b), hi = Math.max(a, b);
        return (long) lo * vertexCount + hi;
    }

    private static boolean normalsMatch(float[] normals, int a, int b) {
        float dot = normals[a * 3] * normals[b * 3]
                + normals[a * 3 + 1] * normals[b * 3 + 1]
                + normals[a * 3 + 2] * normals[b * 3 + 2];
        return dot > 0.995f;
    }

    private static int find(int[] parent, int x) {
        while (parent[x] != x) {
            parent[x] = parent[parent[x]];
            x = parent[x];
        }
        return x;
    }

    private static void union(int[] parent, int a, int b) {
        int ra = find(parent, a), rb = find(parent, b);
        if (ra != rb) parent[rb] = ra;
    }

    private static int[] boundaryLoop(HashMap<Long, Integer> boundaryCount, int vertexCount) {
        HashMap<Integer, ArrayList<Integer>> adjacency = new HashMap<>();
        int start = -1;
        for (Map.Entry<Long, Integer> e : boundaryCount.entrySet()) {
            if (e.getValue() != 1) continue;
            int a = (int) (e.getKey() / vertexCount);
            int b = (int) (e.getKey() % vertexCount);
            if (start < 0) start = a;
            adjacency.computeIfAbsent(a, k -> new ArrayList<>()).add(b);
            adjacency.computeIfAbsent(b, k -> new ArrayList<>()).add(a);
        }
        if (start < 0) return null;
        ArrayList<Integer> loop = new ArrayList<>();
        int prev = -1;
        int cur = start;
        int guard = 0;
        while (guard++ <= vertexCount + 4) {
            loop.add(cur);
            ArrayList<Integer> nexts = adjacency.get(cur);
            if (nexts == null || nexts.isEmpty()) return null;
            int next = nexts.get(0);
            if (next == prev && nexts.size() > 1) next = nexts.get(1);
            prev = cur;
            cur = next;
            if (cur == start) break;
        }
        if (cur != start || loop.size() < 3) return null;
        int[] out = new int[loop.size()];
        for (int i = 0; i < out.length; i++) out[i] = loop.get(i);
        return out;
    }
}
