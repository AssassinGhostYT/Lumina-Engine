package com.lumina.engine.ui.modeling;

import android.opengl.GLES20;
import android.opengl.GLSurfaceView;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.FloatBuffer;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;

import javax.microedition.khronos.egl.EGLConfig;
import javax.microedition.khronos.opengles.GL10;

/**
 * OpenGL ES 2.0 renderer for the modeling studio viewport: floor grid, axes, the primitive
 * objects and the selection highlight. All scene mutations run on the GL thread.
 */
public final class StudioRenderer implements GLSurfaceView.Renderer {
    private static final String SOLID_VS =
            "uniform mat4 uMvp;\n" +
            "uniform mat3 uNormalMat;\n" +
            "attribute vec3 aPos;\n" +
            "attribute vec3 aNormal;\n" +
            "varying vec3 vNormal;\n" +
            "void main() {\n" +
            "  vNormal = uNormalMat * aNormal;\n" +
            "  gl_Position = uMvp * vec4(aPos, 1.0);\n" +
            "}\n";

    private static final String SOLID_FS =
            "precision mediump float;\n" +
            "uniform vec3 uColor;\n" +
            "uniform vec3 uLightDir;\n" +
            "varying vec3 vNormal;\n" +
            "void main() {\n" +
            "  vec3 n = normalize(vNormal);\n" +
            "  float diff = max(dot(n, uLightDir), 0.0);\n" +
            "  float sky = 0.5 + 0.5 * n.y;\n" +
            "  float light = 0.24 + 0.16 * sky + 0.68 * diff;\n" +
            "  gl_FragColor = vec4(uColor * light, 1.0);\n" +
            "}\n";

    private static final String LINE_VS =
            "uniform mat4 uMvp;\n" +
            "attribute vec3 aPos;\n" +
            "attribute vec3 aColor;\n" +
            "varying vec3 vColor;\n" +
            "void main() {\n" +
            "  vColor = aColor;\n" +
            "  gl_Position = uMvp * vec4(aPos, 1.0);\n" +
            "}\n";

    private static final String LINE_FS =
            "precision mediump float;\n" +
            "varying vec3 vColor;\n" +
            "void main() {\n" +
            "  gl_FragColor = vec4(vColor, 1.0);\n" +
            "}\n";

    private static final int STRIDE_FLOATS = 6;
    private static final int STRIDE_BYTES = STRIDE_FLOATS * 4;
    private static final int ATTR_POS = 0;
    private static final int ATTR_SECOND = 1;

    /** Snapshot of the scene selection state, handed back to the UI thread. */
    static final class State {
        final int count;
        final int selectedIndex;
        final StudioPrimitive selectedPrimitive;

        State(int count, int selectedIndex, StudioPrimitive selectedPrimitive) {
            this.count = count;
            this.selectedIndex = selectedIndex;
            this.selectedPrimitive = selectedPrimitive;
        }
    }

    private final StudioCamera camera = new StudioCamera();
    private final ArrayList<StudioObject> objects = new ArrayList<>();
    private final HashMap<StudioPrimitive, FloatBuffer> solidBuffers = new HashMap<>();
    private final HashMap<StudioPrimitive, FloatBuffer> wireBuffers = new HashMap<>();
    private final HashMap<StudioPrimitive, FloatBuffer> highlightBuffers = new HashMap<>();
    private final float[] lightDir = Mat4.normalize(new float[]{0.42f, 0.86f, 0.38f});

    private FloatBuffer floorGridBuffer;
    private FloatBuffer axesBuffer;
    private int solidProgram;
    private int lineProgram;
    private int solidMvpUniform;
    private int solidNormalUniform;
    private int solidColorUniform;
    private int solidLightUniform;
    private int lineMvpUniform;
    private int width = 1;
    private int height = 1;
    private int selectedIndex = -1;
    private boolean gridVisible = true;

    // ------------------------------------------------------------ called from the UI thread via queueEvent

    public void addPrimitive(StudioPrimitive primitive) {
        if (primitive == null) return;
        float[] slot = freeSlot();
        objects.add(new StudioObject(primitive, slot[0], primitive.offsetY, slot[1]));
        selectedIndex = objects.size() - 1;
    }

    public void resetView() {
        camera.reset();
    }

    public void orbit(float dxPx, float dyPx) {
        camera.orbit(dxPx, dyPx);
    }

    public void pan(float dxPx, float dyPx, int viewportHeight) {
        camera.pan(dxPx, dyPx, viewportHeight);
    }

    public void zoom(float factor) {
        camera.zoom(factor);
    }

    public void setGridVisible(boolean visible) {
        gridVisible = visible;
    }

    public StudioCamera camera() {
        return camera;
    }

    public State state() {
        StudioPrimitive selected = null;
        if (selectedIndex >= 0 && selectedIndex < objects.size()) {
            selected = objects.get(selectedIndex).primitive;
        }
        return new State(objects.size(), selectedIndex, selected);
    }

    /** Selects the object under a viewport touch, or clears the selection when tapping empty space. */
    public State pick(float screenX, float screenY, int viewWidth, int viewHeight) {
        int w = Math.max(1, viewWidth);
        int h = Math.max(1, viewHeight);
        float aspect = w / (float) h;
        float ndcX = 2f * screenX / w - 1f;
        float ndcY = 1f - 2f * screenY / h;

        float[] eye = camera.eye();
        float[] target = camera.target();
        float[] forward = Mat4.normalize(Mat4.sub(target, eye));
        float[] right = camera.right();
        float[] up = camera.up();
        float tanHalf = (float) Math.tan(camera.fovRadians() * 0.5f);
        float sx = ndcX * aspect * tanHalf;
        float sy = ndcY * tanHalf;
        float[] dir = Mat4.normalize(new float[]{
                forward[0] + right[0] * sx + up[0] * sy,
                forward[1] + right[1] * sx + up[1] * sy,
                forward[2] + right[2] * sx + up[2] * sy
        });

        int best = -1;
        float bestT = Float.MAX_VALUE;
        for (int i = 0; i < objects.size(); i++) {
            float t = objects.get(i).intersectRay(eye[0], eye[1], eye[2], dir[0], dir[1], dir[2]);
            if (t >= 0f && t < bestT) {
                bestT = t;
                best = i;
            }
        }
        selectedIndex = best;
        return state();
    }

    public State deleteSelected() {
        if (selectedIndex >= 0 && selectedIndex < objects.size()) {
            objects.remove(selectedIndex);
        }
        selectedIndex = -1;
        return state();
    }

    public State duplicateSelected() {
        if (selectedIndex < 0 || selectedIndex >= objects.size()) return state();
        StudioObject copy = objects.get(selectedIndex).copy();
        float[] right = camera.right();
        copy.x += right[0] * 0.9f;
        copy.z += right[2] * 0.9f;
        objects.add(copy);
        selectedIndex = objects.size() - 1;
        return state();
    }

    /** Applies an incremental drag to the selected object. */
    public void transformSelected(StudioTransform.Mode mode, StudioTransform.Axis axis,
                                  float dxPx, float dyPx, int viewportHeight) {
        if (mode == null || mode == StudioTransform.Mode.NONE) return;
        if (axis == null) axis = StudioTransform.Axis.FREE;
        if (selectedIndex < 0 || selectedIndex >= objects.size()) return;
        StudioObject o = objects.get(selectedIndex);
        float unitsPerPx = camera.unitsPerPixel(viewportHeight);
        if (unitsPerPx <= 0f) return;

        if (mode == StudioTransform.Mode.MOVE) {
            if (axis == StudioTransform.Axis.FREE) {
                float[] right = camera.right();
                float[] up = camera.up();
                o.x += right[0] * dxPx * unitsPerPx - up[0] * dyPx * unitsPerPx;
                o.y += right[1] * dxPx * unitsPerPx - up[1] * dyPx * unitsPerPx;
                o.z += right[2] * dxPx * unitsPerPx - up[2] * dyPx * unitsPerPx;
            } else {
                float[] dir = axisVector(axis);
                float rx = Mat4.dot(dir, camera.right());
                float ry = -Mat4.dot(dir, camera.up());
                float len2 = rx * rx + ry * ry;
                if (len2 < 0.0001f) return;
                float amount = (dxPx * rx + dyPx * ry) / len2 * unitsPerPx;
                o.x += dir[0] * amount;
                o.y += dir[1] * amount;
                o.z += dir[2] * amount;
            }
        } else if (mode == StudioTransform.Mode.ROTATE) {
            float degPerPx = 0.55f;
            if (axis == StudioTransform.Axis.FREE) {
                o.rotY = wrapDegrees(o.rotY + dxPx * degPerPx);
                o.rotX = wrapDegrees(o.rotX + dyPx * degPerPx);
            } else if (axis == StudioTransform.Axis.X) {
                o.rotX = wrapDegrees(o.rotX + dyPx * degPerPx);
            } else if (axis == StudioTransform.Axis.Y) {
                o.rotY = wrapDegrees(o.rotY + dxPx * degPerPx);
            } else {
                o.rotZ = wrapDegrees(o.rotZ + dxPx * degPerPx);
            }
        } else if (mode == StudioTransform.Mode.SCALE) {
            float factor = (float) Math.exp((dxPx - dyPx) * 0.006f);
            if (axis == StudioTransform.Axis.FREE || axis == StudioTransform.Axis.X) {
                o.sx = clampScale(o.sx * factor);
            }
            if (axis == StudioTransform.Axis.FREE || axis == StudioTransform.Axis.Y) {
                o.sy = clampScale(o.sy * factor);
            }
            if (axis == StudioTransform.Axis.FREE || axis == StudioTransform.Axis.Z) {
                o.sz = clampScale(o.sz * factor);
            }
        }
    }

    /** Replaces the scene contents (used when opening a saved scene). */
    public void loadObjects(List<StudioObject> loaded) {
        objects.clear();
        if (loaded != null) {
            for (StudioObject o : loaded) {
                if (o != null && o.primitive != null) objects.add(o);
            }
        }
        selectedIndex = -1;
        camera.reset();
    }

    /** Deep copies of the current objects, safe to serialize off the GL thread. */
    public ArrayList<StudioObject> snapshot() {
        ArrayList<StudioObject> copy = new ArrayList<>(objects.size());
        for (StudioObject o : objects) copy.add(o.copy());
        return copy;
    }

    private static float[] axisVector(StudioTransform.Axis axis) {
        switch (axis) {
            case X: return new float[]{1f, 0f, 0f};
            case Y: return new float[]{0f, 1f, 0f};
            case Z: return new float[]{0f, 0f, 1f};
            default: return new float[]{0f, 0f, 0f};
        }
    }

    private static float wrapDegrees(float value) {
        while (value > 180f) value -= 360f;
        while (value < -180f) value += 360f;
        return value;
    }

    private static float clampScale(float value) {
        if (!Float.isFinite(value)) return 1f;
        if (value < 0.05f) return 0.05f;
        if (value > 50f) return 50f;
        return value;
    }

    /** First primitive lands in the middle; later ones fill a small grid around it. */
    private static float[] slotFor(int index) {
        if (index == 0) return new float[]{0f, 0f};
        int k = index - 1;
        int col = k % 3;
        int row = k / 3 + 1;
        float x = (col - 1) * 2.7f;
        int band = (row + 1) / 2;
        float z = (row % 2 == 1 ? band : -band) * 2.7f;
        return new float[]{x, z};
    }

    private float[] freeSlot() {
        for (int i = 0; i < 1000; i++) {
            float[] slot = slotFor(i);
            boolean free = true;
            for (StudioObject o : objects) {
                float dx = o.x - slot[0];
                float dz = o.z - slot[1];
                if (dx * dx + dz * dz < 2.25f) {
                    free = false;
                    break;
                }
            }
            if (free) return slot;
        }
        return new float[]{0f, 0f};
    }

    // ------------------------------------------------------------ GLSurfaceView.Renderer

    @Override
    public void onSurfaceCreated(GL10 gl, EGLConfig config) {
        GLES20.glClearColor(0.078f, 0.09f, 0.105f, 1f);
        GLES20.glEnable(GLES20.GL_DEPTH_TEST);
        GLES20.glDepthFunc(GLES20.GL_LEQUAL);
        GLES20.glDisable(GLES20.GL_CULL_FACE);

        solidProgram = buildProgram(SOLID_VS, SOLID_FS);
        solidMvpUniform = GLES20.glGetUniformLocation(solidProgram, "uMvp");
        solidNormalUniform = GLES20.glGetUniformLocation(solidProgram, "uNormalMat");
        solidColorUniform = GLES20.glGetUniformLocation(solidProgram, "uColor");
        solidLightUniform = GLES20.glGetUniformLocation(solidProgram, "uLightDir");

        lineProgram = buildProgram(LINE_VS, LINE_FS);
        lineMvpUniform = GLES20.glGetUniformLocation(lineProgram, "uMvp");

        // The GL context may be new after a pause: re-upload every buffer.
        solidBuffers.clear();
        wireBuffers.clear();
        highlightBuffers.clear();
        floorGridBuffer = toBuffer(PrimitiveGeometry.floorGrid());
        axesBuffer = toBuffer(PrimitiveGeometry.axes());
    }

    @Override
    public void onSurfaceChanged(GL10 gl, int w, int h) {
        width = Math.max(1, w);
        height = Math.max(1, h);
        GLES20.glViewport(0, 0, width, height);
    }

    @Override
    public void onDrawFrame(GL10 gl) {
        GLES20.glViewport(0, 0, width, height);
        GLES20.glClear(GLES20.GL_COLOR_BUFFER_BIT | GLES20.GL_DEPTH_BUFFER_BIT);

        float aspect = width / (float) height;
        float[] projection = camera.projectionMatrix(aspect);
        float[] view = camera.viewMatrix();
        float[] viewProjection = Mat4.multiply(projection, view);

        if (gridVisible) {
            GLES20.glUseProgram(lineProgram);
            GLES20.glUniformMatrix4fv(lineMvpUniform, 1, false, viewProjection, 0);
            drawWireBuffer(floorGridBuffer, lineMvpUniform, viewProjection, 1f);
            drawWireBuffer(axesBuffer, lineMvpUniform, viewProjection, 1f);
        }

        GLES20.glUseProgram(solidProgram);
        GLES20.glUniform3f(solidLightUniform, lightDir[0], lightDir[1], lightDir[2]);
        for (StudioObject object : objects) {
            float[] model = object.modelMatrix();
            float[] mvp = Mat4.multiply(viewProjection, model);
            if (object.primitive.wire) {
                FloatBuffer buffer = wireBuffers.get(object.primitive);
                if (buffer == null) {
                    buffer = toBuffer(PrimitiveGeometry.wire(object.primitive));
                    wireBuffers.put(object.primitive, buffer);
                }
                GLES20.glUseProgram(lineProgram);
                drawWireBuffer(buffer, lineMvpUniform, mvp, 1f);
                GLES20.glUseProgram(solidProgram);
            } else {
                FloatBuffer buffer = solidBuffers.get(object.primitive);
                if (buffer == null) {
                    buffer = toBuffer(PrimitiveGeometry.solid(object.primitive));
                    solidBuffers.put(object.primitive, buffer);
                }
                GLES20.glUniformMatrix4fv(solidMvpUniform, 1, false, mvp, 0);
                GLES20.glUniformMatrix3fv(solidNormalUniform, 1, false, object.normalMatrix(), 0);
                GLES20.glUniform3f(solidColorUniform, object.r, object.g, object.b);
                drawSolidBuffer(buffer);
            }
        }

        if (selectedIndex >= 0 && selectedIndex < objects.size()) {
            StudioObject selected = objects.get(selectedIndex);
            FloatBuffer box = highlightBuffers.get(selected.primitive);
            if (box == null) {
                box = toBuffer(PrimitiveGeometry.selectionBox(selected.primitive));
                highlightBuffers.put(selected.primitive, box);
            }
            float[] mvp = Mat4.multiply(viewProjection, selected.modelMatrix());
            GLES20.glUseProgram(lineProgram);
            GLES20.glDisable(GLES20.GL_DEPTH_TEST);
            drawWireBuffer(box, lineMvpUniform, mvp, 2f);
            GLES20.glEnable(GLES20.GL_DEPTH_TEST);
        }
        GLES20.glUseProgram(0);
    }

    private void drawWireBuffer(FloatBuffer buffer, int mvpUniform, float[] mvp, float lineWidth) {
        if (buffer == null || buffer.capacity() == 0) return;
        if (mvpUniform == lineMvpUniform) GLES20.glUniformMatrix4fv(mvpUniform, 1, false, mvp, 0);
        buffer.position(0);
        GLES20.glEnableVertexAttribArray(ATTR_POS);
        GLES20.glVertexAttribPointer(ATTR_POS, 3, GLES20.GL_FLOAT, false, STRIDE_BYTES, buffer);
        buffer.position(3);
        GLES20.glEnableVertexAttribArray(ATTR_SECOND);
        GLES20.glVertexAttribPointer(ATTR_SECOND, 3, GLES20.GL_FLOAT, false, STRIDE_BYTES, buffer);
        GLES20.glLineWidth(lineWidth);
        GLES20.glDrawArrays(GLES20.GL_LINES, 0, buffer.capacity() / STRIDE_FLOATS);
    }

    private void drawSolidBuffer(FloatBuffer buffer) {
        if (buffer == null || buffer.capacity() == 0) return;
        buffer.position(0);
        GLES20.glEnableVertexAttribArray(ATTR_POS);
        GLES20.glVertexAttribPointer(ATTR_POS, 3, GLES20.GL_FLOAT, false, STRIDE_BYTES, buffer);
        buffer.position(3);
        GLES20.glEnableVertexAttribArray(ATTR_SECOND);
        GLES20.glVertexAttribPointer(ATTR_SECOND, 3, GLES20.GL_FLOAT, false, STRIDE_BYTES, buffer);
        GLES20.glDrawArrays(GLES20.GL_TRIANGLES, 0, buffer.capacity() / STRIDE_FLOATS);
    }

    private static FloatBuffer toBuffer(float[] data) {
        FloatBuffer buffer = ByteBuffer.allocateDirect(data.length * 4)
                .order(ByteOrder.nativeOrder())
                .asFloatBuffer();
        buffer.put(data);
        buffer.position(0);
        return buffer;
    }

    private static int buildProgram(String vertexSource, String fragmentSource) {
        int vertex = compileShader(GLES20.GL_VERTEX_SHADER, vertexSource);
        int fragment = compileShader(GLES20.GL_FRAGMENT_SHADER, fragmentSource);
        int program = GLES20.glCreateProgram();
        GLES20.glAttachShader(program, vertex);
        GLES20.glAttachShader(program, fragment);
        GLES20.glBindAttribLocation(program, ATTR_POS, "aPos");
        GLES20.glBindAttribLocation(program, ATTR_SECOND, vertexSource.contains("aNormal") ? "aNormal" : "aColor");
        GLES20.glLinkProgram(program);
        int[] linked = new int[1];
        GLES20.glGetProgramiv(program, GLES20.GL_LINK_STATUS, linked, 0);
        GLES20.glDeleteShader(vertex);
        GLES20.glDeleteShader(fragment);
        if (linked[0] == 0) {
            String log = GLES20.glGetProgramInfoLog(program);
            GLES20.glDeleteProgram(program);
            throw new RuntimeException("Modeling studio program link failed: " + log);
        }
        return program;
    }

    private static int compileShader(int type, String source) {
        int shader = GLES20.glCreateShader(type);
        GLES20.glShaderSource(shader, source);
        GLES20.glCompileShader(shader);
        int[] compiled = new int[1];
        GLES20.glGetShaderiv(shader, GLES20.GL_COMPILE_STATUS, compiled, 0);
        if (compiled[0] == 0) {
            String log = GLES20.glGetShaderInfoLog(shader);
            GLES20.glDeleteShader(shader);
            throw new RuntimeException("Modeling studio shader compile failed: " + log);
        }
        return shader;
    }
}
