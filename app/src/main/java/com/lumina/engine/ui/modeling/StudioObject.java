package com.lumina.engine.ui.modeling;

/** One primitive instance in the modeling studio scene. */
final class StudioObject {
    final StudioPrimitive primitive;
    float x, y, z;
    /** Euler angles in degrees, applied as Y * X * Z. */
    float rotX, rotY, rotZ;
    float sx = 1f, sy = 1f, sz = 1f;
    final float r, g, b;
    /** Editable topology, created lazily when the mesh is inspected or edited. */
    EditableMesh mesh;
    /** True when mesh positions differ from the primitive defaults and must be saved. */
    boolean meshEdited;

    StudioObject(StudioPrimitive primitive, float x, float y, float z) {
        this.primitive = primitive;
        this.x = x;
        this.y = y;
        this.z = z;
        this.r = ((primitive.color >> 16) & 0xFF) / 255f;
        this.g = ((primitive.color >> 8) & 0xFF) / 255f;
        this.b = (primitive.color & 0xFF) / 255f;
    }

    StudioObject copy() {
        StudioObject o = new StudioObject(primitive, x, y, z);
        o.rotX = rotX;
        o.rotY = rotY;
        o.rotZ = rotZ;
        o.sx = sx;
        o.sy = sy;
        o.sz = sz;
        if (mesh != null) {
            o.mesh = mesh.copy();
            o.meshEdited = meshEdited;
        }
        return o;
    }

    EditableMesh ensureMesh() {
        if (mesh == null && !primitive.wire) {
            mesh = EditableMesh.fromPrimitive(primitive, null);
        }
        return mesh;
    }

    /** Replaces vertex positions from a saved scene, rejecting malformed data. */
    void setMeshPositions(float[] positions) {
        if (positions == null || primitive.wire) return;
        for (float value : positions) {
            if (!Float.isFinite(value)) return;
        }
        EditableMesh candidate = EditableMesh.fromPrimitive(primitive, positions);
        if (candidate == null || candidate.positions.length != positions.length) return;
        mesh = candidate;
        meshEdited = true;
        mesh.revision = 1;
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

        float[] b = PrimitiveGeometry.bounds(primitive);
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
