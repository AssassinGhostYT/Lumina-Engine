package com.lumina.engine.ui.modeling;

/** Minimal column-major 4x4 matrix helpers for the OpenGL ES 2.0 viewport. */
final class Mat4 {
    private Mat4() {}

    static float[] identity() {
        float[] m = new float[16];
        m[0] = m[5] = m[10] = m[15] = 1f;
        return m;
    }

    /** Translation-only model matrix. */
    static float[] translation(float x, float y, float z) {
        float[] m = identity();
        m[12] = x;
        m[13] = y;
        m[14] = z;
        return m;
    }

    static float[] rotationX(float degrees) {
        double r = Math.toRadians(degrees);
        float c = (float) Math.cos(r), s = (float) Math.sin(r);
        float[] m = identity();
        m[5] = c;  m[6] = s;
        m[9] = -s; m[10] = c;
        return m;
    }

    static float[] rotationY(float degrees) {
        double r = Math.toRadians(degrees);
        float c = (float) Math.cos(r), s = (float) Math.sin(r);
        float[] m = identity();
        m[0] = c;  m[2] = -s;
        m[8] = s;  m[10] = c;
        return m;
    }

    static float[] rotationZ(float degrees) {
        double r = Math.toRadians(degrees);
        float c = (float) Math.cos(r), s = (float) Math.sin(r);
        float[] m = identity();
        m[0] = c;  m[1] = s;
        m[4] = -s; m[5] = c;
        return m;
    }

    /** Euler rotation used by scene objects: Y * X * Z (degrees). */
    static float[] rotation(float degX, float degY, float degZ) {
        return multiply(rotationY(degY), multiply(rotationX(degX), rotationZ(degZ)));
    }

    /** Returns a * b (column-major). */
    static float[] multiply(float[] a, float[] b) {
        float[] out = new float[16];
        for (int col = 0; col < 4; col++) {
            int bc = col * 4;
            for (int row = 0; row < 4; row++) {
                float sum = 0f;
                for (int k = 0; k < 4; k++) sum += a[k * 4 + row] * b[bc + k];
                out[bc + row] = sum;
            }
        }
        return out;
    }

    static float[] perspective(float fovYRad, float aspect, float near, float far) {
        float f = 1f / (float) Math.tan(fovYRad * 0.5f);
        float[] m = new float[16];
        m[0] = f / Math.max(0.0001f, aspect);
        m[5] = f;
        m[10] = (far + near) / (near - far);
        m[11] = -1f;
        m[14] = (2f * far * near) / (near - far);
        return m;
    }

    static float[] lookAt(float[] eye, float[] center, float[] up) {
        float[] f = normalize(sub(center, eye));
        float[] s = normalize(cross(f, up));
        float[] u = cross(s, f);
        float[] m = new float[16];
        m[0] = s[0];  m[1] = u[0];  m[2] = -f[0]; m[3] = 0f;
        m[4] = s[1];  m[5] = u[1];  m[6] = -f[1]; m[7] = 0f;
        m[8] = s[2];  m[9] = u[2];  m[10] = -f[2]; m[11] = 0f;
        m[12] = -dot(s, eye);
        m[13] = -dot(u, eye);
        m[14] = dot(f, eye);
        m[15] = 1f;
        return m;
    }

    static float[] sub(float[] a, float[] b) {
        return new float[]{a[0] - b[0], a[1] - b[1], a[2] - b[2]};
    }

    static float[] cross(float[] a, float[] b) {
        return new float[]{
                a[1] * b[2] - a[2] * b[1],
                a[2] * b[0] - a[0] * b[2],
                a[0] * b[1] - a[1] * b[0]
        };
    }

    static float dot(float[] a, float[] b) {
        return a[0] * b[0] + a[1] * b[1] + a[2] * b[2];
    }

    static float[] normalize(float[] v) {
        float len = (float) Math.sqrt(dot(v, v));
        if (len < 1e-8f) return new float[]{0f, 0f, 0f};
        return new float[]{v[0] / len, v[1] / len, v[2] / len};
    }
}
