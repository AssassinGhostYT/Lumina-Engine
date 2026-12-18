package com.lumina.engine.ui.modeling;

import java.util.ArrayList;
import java.util.Comparator;

/** One primitive instance in the modeling studio scene. */
final class StudioObject {
    final StudioPrimitive primitive;
    float x, y, z;
    /** Euler angles in degrees, applied as Y * X * Z. */
    float rotX, rotY, rotZ;
    float sx = 1f, sy = 1f, sz = 1f;
    /** Base color and simple PBR material parameters. */
    float r, g, b;
    float metallic = 0f;
    float roughness = 0.55f;
    float emissive = 0f;
    float opacity = 1f;
    /** Project-relative texture path, or empty when no texture is assigned. */
    String texturePath = "";
    /** Light settings used by point, sun and area light objects. */
    float lightR = 1f, lightG = 0.93f, lightB = 0.78f;
    float lightIntensity = 1.5f;
    /** True when this camera object drives the viewport view. */
    boolean cameraActive = false;
    /** Text shown by a 3D text object. */
    String text = PrimitiveGeometry.DEFAULT_TEXT;
    int shapeRevision;
    /** Editable topology, created lazily when the mesh is inspected or edited. */
    EditableMesh mesh;
    /** True when mesh positions differ from the primitive defaults and must be saved. */
    boolean meshEdited;
    /** True when topology tools changed the polygon faces and faces must be saved too. */
    boolean meshTopologyEdited;
    /** Optional user-visible object name shown in the outliner. */
    String name = "";
    /** Outliner visibility and lock flags. */
    boolean visible = true;
    boolean locked = false;
    /** Transform keyframes sorted by time (seconds). */
    final ArrayList<StudioKeyframe> keyframes = new ArrayList<>();

    StudioObject(StudioPrimitive primitive, float x, float y, float z) {
        this.primitive = primitive;
        this.x = x;
        this.y = y;
        this.z = z;
        setColorRgb(primitive.color);
    }

    /** Sets the base color from an 0xRRGGBB value. */
    void setColorRgb(int color) {
        this.r = ((color >> 16) & 0xFF) / 255f;
        this.g = ((color >> 8) & 0xFF) / 255f;
        this.b = (color & 0xFF) / 255f;
    }

    int colorRgb() {
        int ri = Math.max(0, Math.min(255, Math.round(r * 255f)));
        int gi = Math.max(0, Math.min(255, Math.round(g * 255f)));
        int bi = Math.max(0, Math.min(255, Math.round(b * 255f)));
        return (ri << 16) | (gi << 8) | bi;
    }

    void setLightColorRgb(int color) {
        this.lightR = ((color >> 16) & 0xFF) / 255f;
        this.lightG = ((color >> 8) & 0xFF) / 255f;
        this.lightB = (color & 0xFF) / 255f;
    }

    int lightColorRgb() {
        int ri = Math.max(0, Math.min(255, Math.round(lightR * 255f)));
        int gi = Math.max(0, Math.min(255, Math.round(lightG * 255f)));
        int bi = Math.max(0, Math.min(255, Math.round(lightB * 255f)));
        return (ri << 16) | (gi << 8) | bi;
    }

    void setText(String value) {
        String clean = sanitizeText(value);
        if (clean.equals(text)) return;
        text = clean;
        shapeRevision++;
        mesh = null;
        meshEdited = false;
        meshTopologyEdited = false;
    }

    static String sanitizeText(String value) {
        if (value == null) return PrimitiveGeometry.DEFAULT_TEXT;
        String clean = value.replace('\n', ' ').replace('\r', ' ').trim();
        if (clean.isEmpty()) return PrimitiveGeometry.DEFAULT_TEXT;
        if (clean.length() > 32) clean = clean.substring(0, 32);
        return clean;
    }

    /** Deep copy: editable mesh positions and keyframes are duplicated (duplicate, save snapshots, tests). */
    StudioObject copy() {
        return copyInternal(true);
    }

    /**
     * Lightweight snapshot for UI state and undo history: scalars and keyframes are copied while the editable
     * mesh reference is shared. The live mesh is cloned before any in-place vertex edit (see
     * StudioRenderer.beginTransform), so snapshots stay stable without copying large position arrays.
     */
    StudioObject copyForSnapshot() {
        return copyInternal(false);
    }

    private StudioObject copyInternal(boolean copyMesh) {
        StudioObject o = new StudioObject(primitive, x, y, z);
        o.rotX = rotX;
        o.rotY = rotY;
        o.rotZ = rotZ;
        o.sx = sx;
        o.sy = sy;
        o.sz = sz;
        o.r = r;
        o.g = g;
        o.b = b;
        o.metallic = metallic;
        o.roughness = roughness;
        o.emissive = emissive;
        o.opacity = opacity;
        o.texturePath = texturePath == null ? "" : texturePath;
        o.lightR = lightR;
        o.lightG = lightG;
        o.lightB = lightB;
        o.lightIntensity = lightIntensity;
        o.cameraActive = cameraActive;
        o.text = text;
        o.shapeRevision = shapeRevision;
        o.name = name == null ? "" : name;
        o.visible = visible;
        o.locked = locked;
        for (StudioKeyframe key : keyframes) {
            if (key != null) o.keyframes.add(key.copy());
        }
        if (mesh != null) {
            if (copyMesh) {
                o.mesh = mesh.copy();
                o.mesh.revision = mesh.revision;
            } else {
                o.mesh = mesh;
            }
            o.meshEdited = meshEdited;
            o.meshTopologyEdited = meshTopologyEdited;
        }
        return o;
    }

    EditableMesh ensureMesh() {
        if (mesh == null && !primitive.wire) {
            float[] geo = PrimitiveGeometry.solid(primitive, text);
            mesh = EditableMesh.fromSolid(primitive, geo, null);
        }
        return mesh;
    }

    // ------------------------------------------------------------ animation keyframes

    boolean hasKeyframes() {
        return !keyframes.isEmpty();
    }

    int keyframeCount() {
        return keyframes.size();
    }

    /** Adds or replaces the keyframe at {@code time} using the current transform. */
    void setKeyframe(float time) {
        float t = StudioKeyframe.clampTime(time);
        StudioKeyframe replacement = new StudioKeyframe(t, this);
        for (int i = 0; i < keyframes.size(); i++) {
            StudioKeyframe existing = keyframes.get(i);
            if (Math.abs(existing.time - t) < 0.001f) {
                keyframes.set(i, replacement);
                sortKeyframes();
                return;
            }
        }
        keyframes.add(replacement);
        sortKeyframes();
    }

    /** Adds a validated keyframe loaded from a scene file. */
    boolean addKeyframe(StudioKeyframe key) {
        if (key == null || keyframes.size() >= 500) return false;
        keyframes.add(key);
        sortKeyframes();
        return true;
    }

    /** True when there is a keyframe within {@code tolerance} seconds of {@code time}. */
    boolean hasKeyframeNear(float time, float tolerance) {
        return nearestKeyframeIndex(time, tolerance) >= 0;
    }

    /** Removes the keyframe nearest to {@code time} when it lies within tolerance. */
    boolean removeKeyframeNear(float time, float tolerance) {
        int best = nearestKeyframeIndex(time, tolerance);
        if (best < 0) return false;
        keyframes.remove(best);
        return true;
    }

    private int nearestKeyframeIndex(float time, float tolerance) {
        if (keyframes.isEmpty()) return -1;
        float t = StudioKeyframe.clampTime(time);
        float tol = Math.max(0.0005f, tolerance);
        int best = -1;
        float bestDiff = Float.MAX_VALUE;
        for (int i = 0; i < keyframes.size(); i++) {
            float diff = Math.abs(keyframes.get(i).time - t);
            if (diff < bestDiff) {
                bestDiff = diff;
                best = i;
            }
        }
        return best >= 0 && bestDiff <= tol ? best : -1;
    }

    void clearKeyframes() {
        keyframes.clear();
    }

    float animationDuration() {
        float max = 0f;
        for (StudioKeyframe key : keyframes) {
            if (key != null && key.time > max) max = key.time;
        }
        return max;
    }

    void applyAnimation(float time) {
        StudioKeyframe.sample(keyframes, time, this);
    }

    String displayName(StudioPrimitive primitive, int index) {
        if (name != null && !name.trim().isEmpty()) return name.trim();
        String fallback = primitive == null ? "?" : primitive.id;
        return fallback + " " + (index + 1);
    }

    private void sortKeyframes() {
        keyframes.sort(Comparator.comparingDouble(k -> k.time));
    }

    /** Replaces vertex positions from a saved scene, rejecting malformed data. */
    void setMeshPositions(float[] positions) {
        if (positions == null || primitive.wire) return;
        for (float value : positions) {
            if (!Float.isFinite(value)) return;
        }
        float[] geo = PrimitiveGeometry.solid(primitive, text);
        EditableMesh candidate = EditableMesh.fromSolid(primitive, geo, positions);
        if (candidate == null || candidate.positions.length != positions.length) return;
        mesh = candidate;
        meshEdited = true;
        meshTopologyEdited = false;
        mesh.revision = 1;
    }

    /** Replaces the mesh with saved topology (faces + positions), preserving advanced edits. */
    boolean setMeshTopology(float[] positions, int[][] faces, boolean smooth) {
        if (positions == null || faces == null || primitive == null || primitive.wire) return false;
        for (float value : positions) if (!Float.isFinite(value)) return false;
        EditableMesh candidate = EditableMesh.fromPolygons(primitive, positions, faces, smooth);
        if (candidate == null) return false;
        mesh = candidate;
        meshEdited = true;
        meshTopologyEdited = true;
        mesh.revision = 1;
        return true;
    }

    float[] worldToLocal(float wx, float wy, float wz) {
        float[] rot = rotationMatrix();
        float px = wx - x, py = wy - y, pz = wz - z;
        return new float[]{
                (rot[0] * px + rot[1] * py + rot[2] * pz) / sx,
                (rot[4] * px + rot[5] * py + rot[6] * pz) / sy,
                (rot[8] * px + rot[9] * py + rot[10] * pz) / sz
        };
    }

    float[] worldDirectionToLocal(float dx, float dy, float dz) {
        float[] rot = rotationMatrix();
        return new float[]{
                (rot[0] * dx + rot[1] * dy + rot[2] * dz) / sx,
                (rot[4] * dx + rot[5] * dy + rot[6] * dz) / sy,
                (rot[8] * dx + rot[9] * dy + rot[10] * dz) / sz
        };
    }

    float[] localToWorld(float lx, float ly, float lz) {
        float[] rot = rotationMatrix();
        float ax = lx * sx, ay = ly * sy, az = lz * sz;
        return new float[]{
                rot[0] * ax + rot[4] * ay + rot[8] * az + x,
                rot[1] * ax + rot[5] * ay + rot[9] * az + y,
                rot[2] * ax + rot[6] * ay + rot[10] * az + z
        };
    }

    float[] rotationMatrix() {
        return Mat4.rotation(rotX, rotY, rotZ);
    }

    /** T * R * S model matrix (column-major). */
    float[] modelMatrix() {
        float[] m = rotationMatrix();
        m[0] *= sx;  m[1] *= sx;  m[2] *= sx;
        m[4] *= sy;  m[5] *= sy;  m[6] *= sy;
        m[8] *= sz;  m[9] *= sz;  m[10] *= sz;
        m[12] = x;
        m[13] = y;
        m[14] = z;
        return m;
    }

    /** Inverse-transpose of the upper 3x3, column-major, for lighting with non-uniform scale. */
    float[] normalMatrix() {
        float[] rot = rotationMatrix();
        float[] n = new float[9];
        n[0] = rot[0] / sx; n[1] = rot[1] / sx; n[2] = rot[2] / sx;
        n[3] = rot[4] / sy; n[4] = rot[5] / sy; n[5] = rot[6] / sy;
        n[6] = rot[8] / sz; n[7] = rot[9] / sz; n[8] = rot[10] / sz;
        return n;
    }

    /**
     * Ray against this object's local bounds. The ray is transformed into object space, keeping the
     * ray parameter so the returned distance is directly comparable across objects.
     *
     * @return nearest hit distance >= 0, or -1 when the ray misses.
     */
    float intersectRay(float ox, float oy, float oz, float dx, float dy, float dz) {
        float[] rot = rotationMatrix();
        if (meshEdited && mesh != null) {
            float px = ox - x, py = oy - y, pz = oz - z;
            float lox = (rot[0] * px + rot[1] * py + rot[2] * pz) / sx;
            float loy = (rot[4] * px + rot[5] * py + rot[6] * pz) / sy;
            float loz = (rot[8] * px + rot[9] * py + rot[10] * pz) / sz;
            float ldx = (rot[0] * dx + rot[1] * dy + rot[2] * dz) / sx;
            float ldy = (rot[4] * dx + rot[5] * dy + rot[6] * dz) / sy;
            float ldz = (rot[8] * dx + rot[9] * dy + rot[10] * dz) / sz;
            return mesh.intersectRay(lox, loy, loz, ldx, ldy, ldz);
        }
        float px = ox - x, py = oy - y, pz = oz - z;

        // Inverse rotation is the transpose of rot. In column-major storage the transpose
        // multiplication reads rows as [0,1,2], [4,5,6], [8,9,10].
        float lox = (rot[0] * px + rot[1] * py + rot[2] * pz) / sx;
        float loy = (rot[4] * px + rot[5] * py + rot[6] * pz) / sy;
        float loz = (rot[8] * px + rot[9] * py + rot[10] * pz) / sz;

        float ldx = (rot[0] * dx + rot[1] * dy + rot[2] * dz) / sx;
        float ldy = (rot[4] * dx + rot[5] * dy + rot[6] * dz) / sy;
        float ldz = (rot[8] * dx + rot[9] * dy + rot[10] * dz) / sz;

        float[] b = PrimitiveGeometry.bounds(primitive, text);
        float tMin = 0f;
        float tMax = Float.MAX_VALUE;

        // X slab.
        if (Math.abs(ldx) < 1e-8f) {
            if (lox < b[0] || lox > b[3]) return -1f;
        } else {
            float inv = 1f / ldx;
            float t1 = (b[0] - lox) * inv;
            float t2 = (b[3] - lox) * inv;
            if (t1 > t2) { float tmp = t1; t1 = t2; t2 = tmp; }
            if (t1 > tMin) tMin = t1;
            if (t2 < tMax) tMax = t2;
            if (tMin > tMax) return -1f;
        }
        // Y slab.
        if (Math.abs(ldy) < 1e-8f) {
            if (loy < b[1] || loy > b[4]) return -1f;
        } else {
            float inv = 1f / ldy;
            float t1 = (b[1] - loy) * inv;
            float t2 = (b[4] - loy) * inv;
            if (t1 > t2) { float tmp = t1; t1 = t2; t2 = tmp; }
            if (t1 > tMin) tMin = t1;
            if (t2 < tMax) tMax = t2;
            if (tMin > tMax) return -1f;
        }
        // Z slab.
        if (Math.abs(ldz) < 1e-8f) {
            if (loz < b[2] || loz > b[5]) return -1f;
        } else {
            float inv = 1f / ldz;
            float t1 = (b[2] - loz) * inv;
            float t2 = (b[5] - loz) * inv;
            if (t1 > t2) { float tmp = t1; t1 = t2; t2 = tmp; }
            if (t1 > tMin) tMin = t1;
            if (t2 < tMax) tMax = t2;
            if (tMin > tMax) return -1f;
        }
        return tMax >= 0f ? tMin : -1f;
    }
}
