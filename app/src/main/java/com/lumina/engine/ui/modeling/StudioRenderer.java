package com.lumina.engine.ui.modeling;

import android.opengl.GLES20;
import android.opengl.GLSurfaceView;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.FloatBuffer;
import java.util.ArrayList;
import java.util.HashMap;

import javax.microedition.khronos.egl.EGLConfig;
import javax.microedition.khronos.opengles.GL10;

/**
 * OpenGL ES 2.0 renderer for the modeling studio viewport: floor grid, axes and
 * the primitive objects added from the Add menu. All scene mutations run on the GL thread.
 */
public final class StudioRenderer implements GLSurfaceView.Renderer {
    private static final String SOLID_VS =
            "uniform mat4 uMvp;\n" +
            "attribute vec3 aPos;\n" +
            "attribute vec3 aNormal;\n" +
            "varying vec3 vNormal;\n" +
            "void main() {\n" +
            "  vNormal = aNormal;\n" +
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

    private static final class SceneObject {
        final StudioPrimitive primitive;
        final float x, y, z;
        final float r, g, b;

        SceneObject(StudioPrimitive primitive, float x, float y, float z) {
            this.primitive = primitive;
            this.x = x;
            this.y = y;
            this.z = z;
            this.r = ((primitive.color >> 16) & 0xFF) / 255f;
            this.g = ((primitive.color >> 8) & 0xFF) / 255f;
            this.b = (primitive.color & 0xFF) / 255f;
        }
    }

    private final StudioCamera camera = new StudioCamera();
    private final ArrayList<SceneObject> objects = new ArrayList<>();
    private final HashMap<StudioPrimitive, FloatBuffer> solidBuffers = new HashMap<>();
    private final HashMap<StudioPrimitive, FloatBuffer> wireBuffers = new HashMap<>();
    private final float[] lightDir = Mat4.normalize(new float[]{0.42f, 0.86f, 0.38f});

    private FloatBuffer floorGridBuffer;
    private FloatBuffer axesBuffer;
    private int solidProgram;
    private int lineProgram;
    private int solidMvpUniform;
    private int solidColorUniform;
    private int solidLightUniform;
    private int lineMvpUniform;
    private int width = 1;
    private int height = 1;
    private boolean gridVisible = true;

    // ------------------------------------------------------------ called from the UI thread via queueEvent

    public void addPrimitive(StudioPrimitive primitive) {
        if (primitive == null) return;
        float[] slot = slotFor(objects.size());
        objects.add(new SceneObject(primitive, slot[0], primitive.offsetY, slot[1]));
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

    // ------------------------------------------------------------ GLSurfaceView.Renderer

    @Override
    public void onSurfaceCreated(GL10 gl, EGLConfig config) {
        GLES20.glClearColor(0.078f, 0.09f, 0.105f, 1f);
        GLES20.glEnable(GLES20.GL_DEPTH_TEST);
        GLES20.glDepthFunc(GLES20.GL_LEQUAL);
        GLES20.glDisable(GLES20.GL_CULL_FACE);

        solidProgram = buildProgram(SOLID_VS, SOLID_FS);
        solidMvpUniform = GLES20.glGetUniformLocation(solidProgram, "uMvp");
        solidColorUniform = GLES20.glGetUniformLocation(solidProgram, "uColor");
        solidLightUniform = GLES20.glGetUniformLocation(solidProgram, "uLightDir");

        lineProgram = buildProgram(LINE_VS, LINE_FS);
        lineMvpUniform = GLES20.glGetUniformLocation(lineProgram, "uMvp");

        // The GL context may be new after a pause: re-upload every buffer.
        solidBuffers.clear();
        wireBuffers.clear();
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
            drawWireBuffer(floorGridBuffer, lineMvpUniform, viewProjection);
            drawWireBuffer(axesBuffer, lineMvpUniform, viewProjection);
        }

        GLES20.glUseProgram(solidProgram);
        GLES20.glUniform3f(solidLightUniform, lightDir[0], lightDir[1], lightDir[2]);
        for (SceneObject object : objects) {
            float[] model = Mat4.translation(object.x, object.y, object.z);
            float[] mvp = Mat4.multiply(viewProjection, model);
            if (object.primitive.wire) {
                FloatBuffer buffer = wireBuffers.get(object.primitive);
                if (buffer == null) {
                    buffer = toBuffer(PrimitiveGeometry.wire(object.primitive));
                    wireBuffers.put(object.primitive, buffer);
                }
                GLES20.glUseProgram(lineProgram);
                drawWireBuffer(buffer, lineMvpUniform, mvp);
                GLES20.glUseProgram(solidProgram);
            } else {
                FloatBuffer buffer = solidBuffers.get(object.primitive);
                if (buffer == null) {
                    buffer = toBuffer(PrimitiveGeometry.solid(object.primitive));
                    solidBuffers.put(object.primitive, buffer);
                }
                GLES20.glUniformMatrix4fv(solidMvpUniform, 1, false, mvp, 0);
                GLES20.glUniform3f(solidColorUniform, object.r, object.g, object.b);
                drawSolidBuffer(buffer);
            }
        }
        GLES20.glUseProgram(0);
    }

    private void drawWireBuffer(FloatBuffer buffer, int mvpUniform, float[] mvp) {
        if (buffer == null || buffer.capacity() == 0) return;
        if (mvpUniform == lineMvpUniform) GLES20.glUniformMatrix4fv(mvpUniform, 1, false, mvp, 0);
        buffer.position(0);
        GLES20.glEnableVertexAttribArray(ATTR_POS);
        GLES20.glVertexAttribPointer(ATTR_POS, 3, GLES20.GL_FLOAT, false, STRIDE_BYTES, buffer);
        buffer.position(3);
        GLES20.glEnableVertexAttribArray(ATTR_SECOND);
        GLES20.glVertexAttribPointer(ATTR_SECOND, 3, GLES20.GL_FLOAT, false, STRIDE_BYTES, buffer);
        GLES20.glLineWidth(1f);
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
