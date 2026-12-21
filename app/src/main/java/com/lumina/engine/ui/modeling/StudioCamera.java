package com.lumina.engine.ui.modeling;

/** Orbit camera around a target point (yaw/pitch in radians, distance in scene units). */
final class StudioCamera {
    private static final float DEFAULT_TARGET_X = 0f;
    private static final float DEFAULT_TARGET_Y = 0.8f;
    private static final float DEFAULT_TARGET_Z = 0f;
    private static final float DEFAULT_YAW = 0.62f;
    private static final float DEFAULT_PITCH = 0.44f;
    private static final float DEFAULT_DISTANCE = 12.5f;

    private static final float MIN_DISTANCE = 1.3f;
    private static final float MAX_DISTANCE = 70f;
    private static final float MIN_PITCH = -0.18f;
    private static final float MAX_PITCH = 1.47f;

    private float targetX, targetY, targetZ;
    private float yaw, pitch, distance;
    private final float fovDeg = 45f;
    private final float near = 0.05f;
    private final float far = 180f;
    private final float[] eye = new float[3];

    StudioCamera() {
        reset();
    }

    void reset() {
        targetX = DEFAULT_TARGET_X;
        targetY = DEFAULT_TARGET_Y;
        targetZ = DEFAULT_TARGET_Z;
        yaw = DEFAULT_YAW;
        pitch = DEFAULT_PITCH;
        distance = DEFAULT_DISTANCE;
        updateEye();
    }

    float fovRadians() {
        return (float) Math.toRadians(fovDeg);
    }

    float[] eye() {
        return eye;
    }

    float[] target() {
        return new float[]{targetX, targetY, targetZ};
    }

    void orbit(float dxPx, float dyPx) {
        yaw -= dxPx * 0.007f;
        pitch += dyPx * 0.006f;
        if (pitch < MIN_PITCH) pitch = MIN_PITCH;
        if (pitch > MAX_PITCH) pitch = MAX_PITCH;
        // Keep yaw bounded so long sessions do not lose float precision.
        if (yaw > (float) Math.PI * 2f) yaw -= (float) Math.PI * 2f;
        if (yaw < -(float) Math.PI * 2f) yaw += (float) Math.PI * 2f;
        updateEye();
    }

    /** Moves the target in the camera plane so content follows a two-finger drag. */
    void pan(float dxPx, float dyPx, int viewportHeight) {
        if (viewportHeight <= 0) return;
        float unitsPerPx = (float) (2.0 * distance * Math.tan(fovDeg * Math.PI / 360.0) / viewportHeight);
        float cy = (float) Math.cos(yaw), sy = (float) Math.sin(yaw);
        float cp = (float) Math.cos(pitch), sp = (float) Math.sin(pitch);
        // Camera right and up vectors in world space.
        float rx = cy, rz = -sy;
        float ux = -sy * sp, uy = cp, uz = -cy * sp;
        targetX -= rx * dxPx * unitsPerPx;
        targetY += uy * dyPx * unitsPerPx;
        targetZ -= rz * dxPx * unitsPerPx;
        // Keep the camera plane movement exact along the tilted up vector (x/z components).
        targetX += ux * dyPx * unitsPerPx;
        targetZ += uz * dyPx * unitsPerPx;
        // Pan should not sink the pivot far below the floor.
        if (targetY < -6f) targetY = -6f;
        if (targetY > 14f) targetY = 14f;
        updateEye();
    }

    /** factor > 1 zooms in, factor < 1 zooms out. */
    void zoom(float factor) {
        if (factor < 0.05f) factor = 0.05f;
        distance /= factor;
        if (distance < MIN_DISTANCE) distance = MIN_DISTANCE;
        if (distance > MAX_DISTANCE) distance = MAX_DISTANCE;
        updateEye();
    }

    float distance() {
        return distance;
    }

    float yaw() {
        return yaw;
    }

    void setYaw(float value) {
        if (Float.isFinite(value)) yaw = value;
        updateEye();
    }

    /** Snaps to a fixed view direction (radians). Pitch is kept just short of the poles. */
    void snapView(float yawValue, float pitchValue) {
        if (!Float.isFinite(yawValue) || !Float.isFinite(pitchValue)) return;
        yaw = yawValue;
        pitch = Math.max(-1.47f, Math.min(1.47f, pitchValue));
        updateEye();
    }

    /** Frames a point with the given world-space radius. */
    void focus(float tx, float ty, float tz, float radius) {
        if (!Float.isFinite(tx) || !Float.isFinite(ty) || !Float.isFinite(tz)) return;
        targetX = tx;
        targetY = ty;
        targetZ = tz;
        if (Float.isFinite(radius) && radius > 0f) {
            distance = Math.max(2.2f, Math.min(MAX_DISTANCE, radius * 2.8f));
        }
        updateEye();
    }

    float pitch() {
        return pitch;
    }

    /** Camera right vector in world space. */
    float[] right() {
        float sy = (float) Math.sin(yaw), cy = (float) Math.cos(yaw);
        return new float[]{cy, 0f, -sy};
    }

    /** Camera up vector in world space. */
    float[] up() {
        float sy = (float) Math.sin(yaw), cy = (float) Math.cos(yaw);
        float sp = (float) Math.sin(pitch), cp = (float) Math.cos(pitch);
        return new float[]{-sy * sp, cp, -cy * sp};
    }

    /** World units covered by one screen pixel at the camera pivot distance. */
    float unitsPerPixel(int viewportHeight) {
        if (viewportHeight <= 0) return 0f;
        return (float) (2.0 * distance * Math.tan(fovDeg * Math.PI / 360.0) / viewportHeight);
    }

    float[] viewMatrix() {
        float[] up = new float[]{0f, 1f, 0f};
        return Mat4.lookAt(eye, new float[]{targetX, targetY, targetZ}, up);
    }

    float[] projectionMatrix(float aspect) {
        return Mat4.perspective(fovRadians(), aspect, near, far);
    }

    private void updateEye() {
        float cp = (float) Math.cos(pitch), sp = (float) Math.sin(pitch);
        float sy = (float) Math.sin(yaw), cy = (float) Math.cos(yaw);
        eye[0] = targetX + sy * cp * distance;
        eye[1] = targetY + sp * distance;
        eye[2] = targetZ + cy * cp * distance;
    }
}
