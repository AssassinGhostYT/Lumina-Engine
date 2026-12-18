package com.lumina.engine.ui.modeling;

import java.util.List;

/** One transform keyframe for an object or camera. Times are seconds. */
final class StudioKeyframe {
    float time;
    float x, y, z;
    float rotX, rotY, rotZ;
    float sx = 1f, sy = 1f, sz = 1f;

    StudioKeyframe(float time, StudioObject source) {
        this.time = clampTime(time);
        if (source != null) {
            x = source.x;
            y = source.y;
            z = source.z;
            rotX = source.rotX;
            rotY = source.rotY;
            rotZ = source.rotZ;
            sx = clampScale(source.sx);
            sy = clampScale(source.sy);
            sz = clampScale(source.sz);
        }
    }

    StudioKeyframe copy() {
        StudioKeyframe k = new StudioKeyframe(time, null);
        k.x = x;
        k.y = y;
        k.z = z;
        k.rotX = rotX;
        k.rotY = rotY;
        k.rotZ = rotZ;
        k.sx = sx;
        k.sy = sy;
        k.sz = sz;
        return k;
    }

    static float clampTime(float value) {
        if (!Float.isFinite(value)) return 0f;
        if (value < 0f) return 0f;
        if (value > 600f) return 600f;
        return value;
    }

    static float clampScale(float value) {
        if (!Float.isFinite(value)) return 1f;
        if (value < 0.05f) return 0.05f;
        if (value > 50f) return 50f;
        return value;
    }

    /** Applies the transform sampled from a sorted keyframe list to the target object. */
    static void sample(List<StudioKeyframe> keys, float time, StudioObject target) {
        if (keys == null || keys.isEmpty() || target == null) return;
        float t = clampTime(time);
        StudioKeyframe first = keys.get(0);
        if (keys.size() == 1 || t <= first.time) {
            apply(first, target);
            return;
        }
        StudioKeyframe last = keys.get(keys.size() - 1);
        if (t >= last.time) {
            apply(last, target);
            return;
        }
        StudioKeyframe a = first;
        StudioKeyframe b = last;
        for (int i = 1; i < keys.size(); i++) {
            StudioKeyframe candidate = keys.get(i);
            if (candidate.time >= t) {
                a = keys.get(i - 1);
                b = candidate;
                break;
            }
            a = candidate;
        }
        float span = b.time - a.time;
        float u = span > 1e-6f ? (t - a.time) / span : 0f;
        if (u < 0f) u = 0f;
        if (u > 1f) u = 1f;
        target.x = lerp(a.x, b.x, u);
        target.y = lerp(a.y, b.y, u);
        target.z = lerp(a.z, b.z, u);
        target.rotX = wrapDegrees(a.rotX + wrapDegrees(b.rotX - a.rotX) * u);
        target.rotY = wrapDegrees(a.rotY + wrapDegrees(b.rotY - a.rotY) * u);
        target.rotZ = wrapDegrees(a.rotZ + wrapDegrees(b.rotZ - a.rotZ) * u);
        target.sx = StudioKeyframe.clampScale(lerp(a.sx, b.sx, u));
        target.sy = StudioKeyframe.clampScale(lerp(a.sy, b.sy, u));
        target.sz = StudioKeyframe.clampScale(lerp(a.sz, b.sz, u));
    }

    private static void apply(StudioKeyframe k, StudioObject target) {
        target.x = k.x;
        target.y = k.y;
        target.z = k.z;
        target.rotX = wrapDegrees(k.rotX);
        target.rotY = wrapDegrees(k.rotY);
        target.rotZ = wrapDegrees(k.rotZ);
        target.sx = clampScale(k.sx);
        target.sy = clampScale(k.sy);
        target.sz = clampScale(k.sz);
    }

    private static float lerp(float a, float b, float u) {
        return a + (b - a) * u;
    }

    private static float wrapDegrees(float value) {
        if (!Float.isFinite(value)) return 0f;
        while (value > 180f) value -= 360f;
        while (value < -180f) value += 360f;
        return value;
    }
}
