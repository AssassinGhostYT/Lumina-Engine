package com.lumina.engine.ui.modeling;

import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.opengl.GLES20;
import android.opengl.GLSurfaceView;
import android.opengl.GLUtils;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.FloatBuffer;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Locale;

import javax.microedition.khronos.egl.EGLConfig;
import javax.microedition.khronos.opengles.GL10;

/**
 * OpenGL ES 2.0 renderer for the modeling studio viewport: floor grid, axes, primitives,
 * PBR-style materials and textures, scene lights and cameras, the selection highlight and the
 * mesh edit cage with vertex/edge/face overlays. All scene mutations run on the GL thread.
 */
public final class StudioRenderer implements GLSurfaceView.Renderer {
    private static final String SOLID_VS =
            "uniform mat4 uMvp;\n" +
            "uniform mat4 uModel;\n" +
            "uniform mat3 uNormalMat;\n" +
            "attribute vec3 aPos;\n" +
            "attribute vec3 aNormal;\n" +
            "varying vec3 vNormal;\n" +
            "varying vec3 vWorld;\n" +
            "varying vec3 vLocal;\n" +
            "void main() {\n" +
            "  vLocal = aPos;\n" +
            "  vNormal = uNormalMat * aNormal;\n" +
            "  vWorld = (uModel * vec4(aPos, 1.0)).xyz;\n" +
            "  gl_Position = uMvp * vec4(aPos, 1.0);\n" +
            "}\n";

    private static final String SOLID_FS =
            "precision mediump float;\n" +
            "uniform vec3 uColor;\n" +
            "uniform vec3 uCameraPos;\n" +
            "uniform vec3 uKeyDir;\n" +
            "uniform vec3 uKeyColor;\n" +
            "uniform int uLightCount;\n" +
            "uniform vec3 uL0Pos;\n" +
            "uniform vec3 uL0Color;\n" +
            "uniform vec3 uL1Pos;\n" +
            "uniform vec3 uL1Color;\n" +
            "uniform vec3 uL2Pos;\n" +
            "uniform vec3 uL2Color;\n" +
            "uniform vec3 uL3Pos;\n" +
            "uniform vec3 uL3Color;\n" +
            "uniform float uMetallic;\n" +
            "uniform float uRoughness;\n" +
            "uniform float uEmissive;\n" +
            "uniform float uOpacity;\n" +
            "uniform sampler2D uTexture;\n" +
            "uniform float uUseTexture;\n" +
            "varying vec3 vNormal;\n" +
            "varying vec3 vWorld;\n" +
            "varying vec3 vLocal;\n" +
            "vec2 planarUv(vec3 p, vec3 n) {\n" +
            "  vec3 a = abs(n);\n" +
            "  vec2 uv;\n" +
            "  if (a.y >= a.x && a.y >= a.z) uv = p.xz;\n" +
            "  else if (a.x >= a.z) uv = p.zy;\n" +
            "  else uv = p.xy;\n" +
            "  return uv * 0.5 + 0.5;\n" +
            "}\n" +
            "vec3 lightTerm(vec3 n, vec3 v, vec3 l, vec3 lightColor, vec3 diffuseColor,\n" +
            "               vec3 specColor, float shininess, float specStrength) {\n" +
            "  float ndl = max(dot(n, l), 0.0);\n" +
            "  if (ndl <= 0.0) return vec3(0.0);\n" +
            "  vec3 h = normalize(l + v);\n" +
            "  float spec = pow(max(dot(n, h), 0.0), shininess) * specStrength;\n" +
            "  return lightColor * ndl * (diffuseColor + specColor * spec);\n" +
            "}\n" +
            "vec3 pointTerm(vec3 n, vec3 v, vec3 pos, vec3 lightColor, vec3 worldPos,\n" +
            "               vec3 diffuseColor, vec3 specColor, float shininess, float specStrength) {\n" +
            "  vec3 d = pos - worldPos;\n" +
            "  float dist = length(d);\n" +
            "  float att = 1.0 / (1.0 + 0.16 * dist + 0.09 * dist * dist);\n" +
            "  return lightTerm(n, v, d / max(dist, 0.0001), lightColor * att, diffuseColor,\n" +
            "                   specColor, shininess, specStrength);\n" +
            "}\n" +
            "void main() {\n" +
            "  vec3 n = normalize(vNormal);\n" +
            "  if (!gl_FrontFacing) n = -n;\n" +
            "  vec3 v = normalize(uCameraPos - vWorld);\n" +
            "  vec4 texel = vec4(1.0);\n" +
            "  if (uUseTexture > 0.5) texel = texture2D(uTexture, planarUv(vLocal, n));\n" +
            "  vec3 base = uColor * texel.rgb;\n" +
            "  float rough = clamp(uRoughness, 0.05, 1.0);\n" +
            "  float metal = clamp(uMetallic, 0.0, 1.0);\n" +
            "  vec3 diffuseColor = base * (1.0 - metal * 0.75);\n" +
            "  vec3 specColor = mix(vec3(0.04), base, metal);\n" +
            "  float shininess = mix(128.0, 6.0, rough);\n" +
            "  float specStrength = (1.0 - rough * 0.75) * (0.35 + metal * 0.65);\n" +
            "  vec3 result = base * (0.10 + 0.06 * max(n.y, 0.0));\n" +
            "  result += lightTerm(n, v, normalize(uKeyDir), uKeyColor, diffuseColor, specColor,\n" +
            "                      shininess, specStrength);\n" +
            "  if (uLightCount > 0) result += pointTerm(n, v, uL0Pos, uL0Color, vWorld,\n" +
            "      diffuseColor, specColor, shininess, specStrength);\n" +
            "  if (uLightCount > 1) result += pointTerm(n, v, uL1Pos, uL1Color, vWorld,\n" +
            "      diffuseColor, specColor, shininess, specStrength);\n" +
            "  if (uLightCount > 2) result += pointTerm(n, v, uL2Pos, uL2Color, vWorld,\n" +
            "      diffuseColor, specColor, shininess, specStrength);\n" +
            "  if (uLightCount > 3) result += pointTerm(n, v, uL3Pos, uL3Color, vWorld,\n" +
            "      diffuseColor, specColor, shininess, specStrength);\n" +
            "  result += base * uEmissive * 1.4;\n" +
            "  gl_FragColor = vec4(result, clamp(uOpacity * texel.a, 0.0, 1.0));\n" +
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

    private static final String POINT_VS =
            "uniform mat4 uMvp;\n" +
            "uniform float uPointSize;\n" +
            "attribute vec3 aPos;\n" +
            "void main() {\n" +
            "  gl_Position = uMvp * vec4(aPos, 1.0);\n" +
            "  gl_PointSize = uPointSize;\n" +
            "}\n";

    private static final String POINT_FS =
            "precision mediump float;\n" +
            "uniform vec3 uColor;\n" +
            "void main() {\n" +
            "  gl_FragColor = vec4(uColor, 1.0);\n" +
            "}\n";

    private static final String FILL_VS =
            "uniform mat4 uMvp;\n" +
            "attribute vec3 aPos;\n" +
            "void main() {\n" +
            "  gl_Position = uMvp * vec4(aPos, 1.0);\n" +
            "}\n";

    private static final String FILL_FS =
            "precision mediump float;\n" +
            "uniform vec4 uColor;\n" +
            "void main() {\n" +
            "  gl_FragColor = uColor;\n" +
            "}\n";

    private static final int STRIDE_FLOATS = 6;
    private static final int STRIDE_BYTES = STRIDE_FLOATS * 4;
    private static final int ATTR_POS = 0;
    private static final int ATTR_SECOND = 1;
    private static final int EDIT_ACCENT = 0xFF57A0FF;
    private static final int CAGE_COLOR = 0xFF7F95AD;

    public static final int VIEW_PERSPECTIVE = 0;
    public static final int VIEW_FRONT = 1;
    public static final int VIEW_BACK = 2;
    public static final int VIEW_RIGHT = 3;
    public static final int VIEW_LEFT = 4;
    public static final int VIEW_TOP = 5;
    public static final int VIEW_BOTTOM = 6;
    public static final int VIEW_CUSTOM = -1;

    /** Snapshot of the scene selection and mesh edit state, handed back to the UI thread. */
    static final class State {
        final int count;
        final int selectedIndex;
        final StudioPrimitive selectedPrimitive;
        final boolean editing;
        final StudioEdit.Element element;
        final int selectedElement;
        /** Deep copy of the selected object (material/light/text values for the UI), or null. */
        final StudioObject selected;
        /** History availability and snapping state. */
        final int undoCount;
        final int redoCount;
        final boolean snapping;
        /** Scene animation state for the timeline UI. */
        final float animationTime;
        final float animationDuration;
        final boolean animationLoop;
        final boolean playing;
        final int keyframeCount;
        /** Current preset view direction, or -1 after free orbiting. */
        final int viewMode;

        State(int count, int selectedIndex, StudioPrimitive selectedPrimitive,
              boolean editing, StudioEdit.Element element, int selectedElement, StudioObject selected,
              int undoCount, int redoCount, boolean snapping,
              float animationTime, float animationDuration, boolean animationLoop, boolean playing,
              int keyframeCount, int viewMode) {
            this.count = count;
            this.selectedIndex = selectedIndex;
            this.selectedPrimitive = selectedPrimitive;
            this.editing = editing;
            this.element = element;
            this.selectedElement = selectedElement;
            this.selected = selected;
            this.undoCount = undoCount;
            this.redoCount = redoCount;
            this.snapping = snapping;
            this.animationTime = animationTime;
            this.animationDuration = animationDuration;
            this.animationLoop = animationLoop;
            this.playing = playing;
            this.keyframeCount = keyframeCount;
            this.viewMode = viewMode;
        }
    }

    /** Row data for the outliner dialog. */
    static final class OutlinerItem {
        final int index;
        final String name;
        final StudioPrimitive primitive;
        final boolean visible;
        final boolean locked;
        final boolean selected;
        final boolean hasKeyframes;

        OutlinerItem(int index, String name, StudioPrimitive primitive,
                     boolean visible, boolean locked, boolean selected, boolean hasKeyframes) {
            this.index = index;
            this.name = name;
            this.primitive = primitive;
            this.visible = visible;
            this.locked = locked;
            this.selected = selected;
            this.hasKeyframes = hasKeyframes;
        }
    }

    /** Callback invoked on the GL thread when a turntable PNG sequence finishes. */
    interface TurntableCallback {
        void onDone(int frames, File directory, String error);
    }

    private static final class Snapshot {
        final ArrayList<StudioObject> objects;
        final int selectedIndex;

        Snapshot(ArrayList<StudioObject> objects, int selectedIndex) {
            this.objects = objects;
            this.selectedIndex = selectedIndex;
        }
    }

    /** Per-object GPU buffers that depend on the editable mesh or custom shape revision. */
    private static final class ObjectBuffers {
        FloatBuffer solid;
        int solidRevision = -1;
        FloatBuffer customSolid;
        int customShapeRevision = -1;
        FloatBuffer cage;
        int cageRevision = -1;
        FloatBuffer points;
        int pointsRevision = -1;
        FloatBuffer box;
        int boxRevision = -1;
        FloatBuffer customBox;
        int customBoxRevision = -1;
    }

    private final StudioCamera camera = new StudioCamera();
    private final ArrayList<StudioObject> objects = new ArrayList<>();
    private final HashMap<StudioPrimitive, FloatBuffer> solidBuffers = new HashMap<>();
    private final HashMap<StudioPrimitive, FloatBuffer> wireBuffers = new HashMap<>();
    private final HashMap<StudioPrimitive, FloatBuffer> highlightBuffers = new HashMap<>();
    private final IdentityHashMap<StudioObject, ObjectBuffers> objectBuffers = new IdentityHashMap<>();
    private final HashMap<String, Integer> textureIds = new HashMap<>();
    private final HashSet<String> failedTextures = new HashSet<>();
    private final float[] lightDir = Mat4.normalize(new float[]{0.42f, 0.86f, 0.38f});
    private final float[] keyDir = new float[3];
    private final float[] keyColor = new float[3];
    private final float[][] lightPos = new float[4][3];
    private final float[][] lightColor = new float[4][3];
    private int activeLightCount;

    private FloatBuffer floorGridBuffer;
    private FloatBuffer axesBuffer;
    private int solidProgram;
    private int lineProgram;
    private int pointProgram;
    private int fillProgram;
    private int solidMvpUniform;
    private int solidModelUniform;
    private int solidNormalUniform;
    private int solidColorUniform;
    private int solidCameraPosUniform;
    private int solidKeyDirUniform;
    private int solidKeyColorUniform;
    private int solidLightCountUniform;
    private final int[] solidLightPosUniform = new int[4];
    private final int[] solidLightColorUniform = new int[4];
    private int solidMetallicUniform;
    private int solidRoughnessUniform;
    private int solidEmissiveUniform;
    private int solidOpacityUniform;
    private int solidTextureUniform;
    private int solidUseTextureUniform;
    private int lineMvpUniform;
    private int pointMvpUniform;
    private int pointSizeUniform;
    private int pointColorUniform;
    private int fillMvpUniform;
    private int fillColorUniform;
    private int width = 1;
    private int height = 1;
    private int selectedIndex = -1;
    private boolean gridVisible = true;
    private boolean editing;
    private StudioEdit.Element editElement = StudioEdit.Element.VERTEX;
    private int selectedElement = -1;
    private float pointScale = 1f;
    private String projectPath = "";
    private final ArrayList<Snapshot> undoStack = new ArrayList<>();
    private final ArrayList<Snapshot> redoStack = new ArrayList<>();
    private static final int MAX_UNDO = 30;
    private static final float SNAP_STEP = 0.25f;
    private boolean snapping = false;
    private float animationTime = 0f;
    private float animationDuration = 5f;
    private boolean animationLoop = true;
    private boolean playing = false;
    private boolean capturing = false;
    private boolean glReady = false;
    private String lastRenderError = "";
    private int viewMode = VIEW_PERSPECTIVE;
    private FloatBuffer orientationGizmoBuffer;
    private java.util.function.Consumer<String> renderErrorListener;

    // ------------------------------------------------------------ called from the UI thread via queueEvent

    public void addPrimitive(StudioPrimitive primitive) {
        if (primitive == null || primitive == StudioPrimitive.IMPORTED) return;
        pushHistory();
        StudioObject o = null;
        for (int i = 0; i < 1000; i++) {
            StudioObject candidate = createAtSlot(primitive, slotFor(i));
            if (placementFree(candidate.x, candidate.z)) {
                o = candidate;
                break;
            }
        }
        if (o == null) o = createAtSlot(primitive, slotFor(0));
        objects.add(o);
        selectedIndex = objects.size() - 1;
        resetEditState();
    }

    /** Adds a ready-made object (for example an imported OBJ mesh) and selects it. */
    public State addObject(StudioObject object) {
        if (object == null || object.primitive == null) return state();
        if (object.primitive == StudioPrimitive.IMPORTED && object.mesh == null) return state();
        pushHistory();
        objects.add(object);
        selectedIndex = objects.size() - 1;
        resetEditState();
        return state();
    }

    private static StudioObject createAtSlot(StudioPrimitive primitive, float[] slot) {
        StudioObject o = new StudioObject(primitive, slot[0], primitive.offsetY, slot[1]);
        if (primitive == StudioPrimitive.CAMERA) {
            o.z += 6.5f;
            aimCameraAt(o, 0f, 0.8f, 0f);
        } else if (primitive == StudioPrimitive.POINT_LIGHT) {
            o.x += 1.8f;
            o.y = Math.max(o.y, 3f);
            o.z += 2.2f;
        } else if (primitive == StudioPrimitive.SUN_LIGHT) {
            o.x += 1.5f;
            o.y = Math.max(o.y, 5f);
            o.z += 1.5f;
            o.rotX = -38f;
            o.rotY = 28f;
        } else if (primitive == StudioPrimitive.AREA_LIGHT) {
            o.x += 1.2f;
            o.y = Math.max(o.y, 3.6f);
            o.z += 1.8f;
        }
        return o;
    }

    private boolean placementFree(float x, float z) {
        for (StudioObject o : objects) {
            float dx = o.x - x;
            float dz = o.z - z;
            if (dx * dx + dz * dz < 2.25f) return false;
        }
        return true;
    }

    private static void aimCameraAt(StudioObject cameraObject, float tx, float ty, float tz) {
        float dx = tx - cameraObject.x;
        float dy = ty - cameraObject.y;
        float dz = tz - cameraObject.z;
        float horizontal = (float) Math.sqrt(dx * dx + dz * dz);
        cameraObject.rotY = (float) Math.toDegrees(Math.atan2(-dx, -dz));
        cameraObject.rotX = (float) Math.toDegrees(Math.atan2(dy, Math.max(1e-4f, horizontal)));
        cameraObject.rotZ = 0f;
    }

    /** Adds the default starter cube; only the studio activity calls this (host renderers start empty). */
    public void ensureStartupScene() {
        if (!objects.isEmpty()) return;
        addPrimitive(StudioPrimitive.CUBE);
        undoStack.clear();
        redoStack.clear();
    }

    /** Centres the orbit camera on the selected object (or the origin when nothing is selected). */
    public void focusSelected() {
        StudioObject o = selectedObject();
        if (o == null) {
            camera.focus(0f, 0.8f, 0f, 2.4f);
            return;
        }
        float[] b = objectBounds(o);
        float cx = (b[0] + b[3]) * 0.5f;
        float cy = (b[1] + b[4]) * 0.5f;
        float cz = (b[2] + b[5]) * 0.5f;
        float[] center = o.localToWorld(cx, cy, cz);
        float lx = (b[3] - b[0]) * Math.abs(o.sx);
        float ly = (b[4] - b[1]) * Math.abs(o.sy);
        float lz = (b[5] - b[2]) * Math.abs(o.sz);
        float radius = (float) Math.sqrt(lx * lx + ly * ly + lz * lz) * 0.5f;
        if (!Float.isFinite(radius) || radius < 0.05f) radius = 0.5f;
        camera.focus(center[0], center[1], center[2], radius);
    }

    private static float[] objectBounds(StudioObject o) {
        if (o == null || o.primitive == null) return new float[]{-1f, -1f, -1f, 1f, 1f, 1f};
        if (o.primitive == StudioPrimitive.IMPORTED) {
            return o.mesh != null ? o.mesh.bounds() : new float[]{-1f, -1f, -1f, 1f, 1f, 1f};
        }
        if (o.meshEdited && o.mesh != null) return o.mesh.bounds();
        return PrimitiveGeometry.bounds(o.primitive, o.text);
    }

    public int viewMode() {
        return viewMode;
    }

    /** Snaps the orbit camera to a named view (front, back, right, left, top, bottom or perspective). */
    public void setViewMode(int mode) {
        switch (mode) {
            case VIEW_FRONT:
                viewMode = VIEW_FRONT;
                camera.snapView(0f, 0f);
                break;
            case VIEW_BACK:
                viewMode = VIEW_BACK;
                camera.snapView((float) Math.PI, 0f);
                break;
            case VIEW_RIGHT:
                viewMode = VIEW_RIGHT;
                camera.snapView((float) (Math.PI * 0.5), 0f);
                break;
            case VIEW_LEFT:
                viewMode = VIEW_LEFT;
                camera.snapView((float) (-Math.PI * 0.5), 0f);
                break;
            case VIEW_TOP:
                viewMode = VIEW_TOP;
                camera.snapView(0f, 1.47f);
                break;
            case VIEW_BOTTOM:
                viewMode = VIEW_BOTTOM;
                camera.snapView(0f, -1.47f);
                break;
            default:
                viewMode = VIEW_PERSPECTIVE;
                camera.snapView(0.62f, 0.44f);
                break;
        }
    }

    public void resetView() {
        camera.reset();
        viewMode = VIEW_PERSPECTIVE;
    }

    public void orbit(float dxPx, float dyPx) {
        camera.orbit(dxPx, dyPx);
        viewMode = VIEW_CUSTOM;
    }

    /** Installs a callback (invoked on the GL thread) when a frame cannot be rendered. */
    public void setRenderErrorListener(java.util.function.Consumer<String> listener) {
        renderErrorListener = listener;
    }

    /** Screen rectangle {left, top, right, bottom} (top-origin pixels) of the GL orientation gizmo. */
    public static int[] orientationGizmoScreenRect(int w, int h, float density) {
        float d = Math.max(1f, density);
        int size = Math.max(24, Math.round(58f * d));
        int margin = Math.max(4, Math.round(12f * d));
        int top = Math.min(Math.max(margin, Math.round(Math.max(96f * d, 70f * d + 26f * d))), Math.max(margin, h - size - margin));
        int left = Math.max(margin, w - size - margin);
        return new int[]{left, top, left + size, top + size};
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

    /** Project folder used to resolve project-relative material textures. */
    public void setProjectPath(String path) {
        projectPath = path == null ? "" : path;
        failedTextures.clear();
    }

    /** Screen density multiplier so vertex handles keep a comfortable touch size. */
    public void setPointScale(float scale) {
        if (Float.isFinite(scale) && scale > 0f) pointScale = scale;
    }

    public StudioCamera camera() {
        return camera;
    }

    public State state() {
        StudioPrimitive selected = null;
        StudioObject snapshot = null;
        boolean canEdit = false;
        if (selectedIndex >= 0 && selectedIndex < objects.size()) {
            StudioObject o = objects.get(selectedIndex);
            selected = o.primitive;
            snapshot = o.copyForSnapshot();
            canEdit = editing && o.mesh != null && !o.primitive.wire;
        }
        return new State(objects.size(), selectedIndex, selected,
                canEdit,
                canEdit ? editElement : StudioEdit.Element.VERTEX,
                canEdit ? selectedElement : -1,
                snapshot,
                undoStack.size(), redoStack.size(), snapping,
                animationTime, animationDuration, animationLoop, playing,
                snapshot == null ? 0 : snapshot.keyframeCount(), viewMode);
    }

    // ------------------------------------------------------------ history, snapping, outliner

    private ArrayList<StudioObject> copyObjects() {
        ArrayList<StudioObject> copy = new ArrayList<>(objects.size());
        // History snapshots share editable meshes (see StudioObject.copyForSnapshot); edits that mutate
        // vertex positions in place clone the live mesh first in beginTransform.
        for (StudioObject o : objects) copy.add(o.copyForSnapshot());
        return copy;
    }

    private void pushHistory() {
        if (undoStack.size() >= MAX_UNDO) undoStack.remove(0);
        undoStack.add(new Snapshot(copyObjects(), selectedIndex));
        redoStack.clear();
    }

    private void restoreSnapshot(Snapshot snapshot) {
        objects.clear();
        objectBuffers.clear();
        if (snapshot != null && snapshot.objects != null) {
            for (StudioObject o : snapshot.objects) {
                if (o != null && o.primitive != null) objects.add(o);
            }
        }
        int index = snapshot == null ? -1 : snapshot.selectedIndex;
        selectedIndex = (index >= 0 && index < objects.size()) ? index : -1;
        resetEditState();
    }

    /** Records one undo step. Called when a drag gesture starts. */
    public void beginTransform() {
        if (selectedIndex < 0 || selectedIndex >= objects.size()) return;
        StudioObject o = objects.get(selectedIndex);
        if (o.locked || !o.visible) return;
        if (editing && selectedElement < 0) return;
        pushHistory();
        // Element drags mutate positions in place: give the live object a private mesh after the history
        // snapshot took its reference, keeping the undo state intact without copying on every refresh.
        if (editing && selectedElement >= 0 && o.mesh != null) {
            EditableMesh old = o.mesh;
            EditableMesh live = old.copy();
            live.revision = old.revision;
            o.mesh = live;
        }
    }

    public State undo() {
        if (undoStack.isEmpty()) return state();
        redoStack.add(new Snapshot(copyObjects(), selectedIndex));
        if (redoStack.size() > MAX_UNDO) redoStack.remove(0);
        Snapshot snapshot = undoStack.remove(undoStack.size() - 1);
        restoreSnapshot(snapshot);
        return state();
    }

    public State redo() {
        if (redoStack.isEmpty()) return state();
        undoStack.add(new Snapshot(copyObjects(), selectedIndex));
        if (undoStack.size() > MAX_UNDO) undoStack.remove(0);
        Snapshot snapshot = redoStack.remove(redoStack.size() - 1);
        restoreSnapshot(snapshot);
        return state();
    }

    public State setSnapping(boolean enabled) {
        snapping = enabled;
        return state();
    }

    public boolean snapping() {
        return snapping;
    }

    public ArrayList<OutlinerItem> outliner() {
        ArrayList<OutlinerItem> items = new ArrayList<>(objects.size());
        for (int i = 0; i < objects.size(); i++) {
            StudioObject o = objects.get(i);
            items.add(new OutlinerItem(i, o.displayName(o.primitive, i), o.primitive,
                    o.visible, o.locked, i == selectedIndex, o.hasKeyframes()));
        }
        return items;
    }

    public State selectObject(int index) {
        if (index < 0 || index >= objects.size()) return state();
        selectedIndex = index;
        resetEditState();
        return state();
    }

    public State setObjectVisible(int index, boolean visible) {
        if (index < 0 || index >= objects.size()) return state();
        StudioObject o = objects.get(index);
        if (o.visible == visible) return state();
        pushHistory();
        o.visible = visible;
        if (!visible && index == selectedIndex) {
            selectedIndex = -1;
            resetEditState();
        }
        return state();
    }

    public State setObjectLocked(int index, boolean locked) {
        if (index < 0 || index >= objects.size()) return state();
        StudioObject o = objects.get(index);
        if (o.locked == locked) return state();
        pushHistory();
        o.locked = locked;
        return state();
    }

    public State renameObject(int index, String name) {
        if (index < 0 || index >= objects.size()) return state();
        StudioObject o = objects.get(index);
        String clean = StudioImport.sanitizeName(name);
        if (clean.equals(o.name == null ? "" : o.name)) return state();
        pushHistory();
        o.name = clean;
        return state();
    }

    /** Selects the object under a viewport touch, or clears the selection when tapping empty space. */
    public State pick(float screenX, float screenY, int viewWidth, int viewHeight) {
        float[] ray = screenRay(screenX, screenY, viewWidth, viewHeight);
        StudioObject activeCam = activeCameraObject();
        int best = -1;
        float bestT = Float.MAX_VALUE;
        for (int i = 0; i < objects.size(); i++) {
            StudioObject candidate = objects.get(i);
            if (!candidate.visible) continue;
            // The active camera eye sits inside its own gizmo bounds; never let it block picking.
            if (activeCam != null && candidate == activeCam) continue;
            float t = candidate.intersectRay(ray[0], ray[1], ray[2], ray[3], ray[4], ray[5]);
            if (t >= 0f && t < bestT) {
                bestT = t;
                best = i;
            }
        }
        selectedIndex = best;
        resetEditState();
        return state();
    }

    public State deleteSelected() {
        if (selectedIndex >= 0 && selectedIndex < objects.size()) {
            StudioObject target = objects.get(selectedIndex);
            if (target.locked) return state();
            pushHistory();
            StudioObject removed = objects.remove(selectedIndex);
            objectBuffers.remove(removed);
        }
        selectedIndex = -1;
        resetEditState();
        return state();
    }

    public State duplicateSelected() {
        if (editing || selectedIndex < 0 || selectedIndex >= objects.size()) return state();
        StudioObject source = objects.get(selectedIndex);
        if (!source.visible) return state();
        pushHistory();
        StudioObject copy = source.copy();
        copy.cameraActive = false;
        copy.locked = false;
        float[] right = camera.right();
        copy.x += right[0] * 0.9f;
        copy.z += right[2] * 0.9f;
        objects.add(copy);
        selectedIndex = objects.size() - 1;
        resetEditState();
        return state();
    }

    private StudioObject selectedObject() {
        if (selectedIndex < 0 || selectedIndex >= objects.size()) return null;
        return objects.get(selectedIndex);
    }

    // ------------------------------------------------------------ object properties

    public State setSelectedColor(int rgb) {
        StudioObject o = selectedObject();
        if (o == null || o.locked) return state();
        pushHistory();
        o.setColorRgb(rgb & 0xFFFFFF);
        return state();
    }

    public State setSelectedMaterial(float metallic, float roughness, float emissive, float opacity) {
        StudioObject o = selectedObject();
        if (o == null || o.locked) return state();
        pushHistory();
        o.metallic = clamp01(metallic);
        o.roughness = clamp01(roughness);
        o.emissive = clamp01(emissive);
        o.opacity = clamp01(opacity);
        return state();
    }

    public State setSelectedTexture(String path) {
        StudioObject o = selectedObject();
        if (o == null || o.locked) return state();
        String clean = path == null ? "" : path.trim().replace('\\', '/');
        if (clean.contains("..")) clean = "";
        if (!clean.isEmpty() && !clean.startsWith("/")) clean = "/" + clean;
        pushHistory();
        o.texturePath = clean;
        failedTextures.remove(clean);
        return state();
    }

    public State resetSelectedMaterial() {
        StudioObject o = selectedObject();
        if (o == null || o.locked) return state();
        pushHistory();
        o.setColorRgb(o.primitive.color);
        o.metallic = 0f;
        o.roughness = 0.55f;
        o.emissive = 0f;
        o.opacity = 1f;
        o.texturePath = "";
        return state();
    }

    public State setSelectedLight(int rgb, float intensity) {
        StudioObject o = selectedObject();
        if (o == null || o.locked || !isLight(o.primitive)) return state();
        pushHistory();
        o.setLightColorRgb(rgb & 0xFFFFFF);
        o.lightIntensity = Math.max(0f, Math.min(20f, Float.isFinite(intensity) ? intensity : 1.5f));
        return state();
    }

    public State setSelectedCameraActive(boolean active) {
        StudioObject o = selectedObject();
        if (o == null || o.locked || o.primitive != StudioPrimitive.CAMERA) return state();
        if (active) {
            boolean changed = !o.cameraActive;
            for (StudioObject other : objects) {
                if (other.primitive == StudioPrimitive.CAMERA && other != o && other.cameraActive) changed = true;
            }
            if (!changed) return state();
            pushHistory();
            for (StudioObject other : objects) {
                if (other.primitive == StudioPrimitive.CAMERA) other.cameraActive = false;
            }
            o.cameraActive = true;
        } else if (o.cameraActive) {
            pushHistory();
            o.cameraActive = false;
        }
        return state();
    }

    public State setSelectedText(String text) {
        StudioObject o = selectedObject();
        if (o == null || o.locked || o.primitive != StudioPrimitive.TEXT_3D) return state();
        String clean = StudioObject.sanitizeText(text);
        if (clean.equals(o.text)) return state();
        pushHistory();
        o.setText(clean);
        resetEditState();
        return state();
    }

    /** Applies one advanced mesh tool to the selected element of the mesh being edited. */
    public State applyMeshOperation(MeshOperations.Operation operation) {
        if (!editing || operation == null) return state();
        StudioObject o = selectedObject();
        if (o == null || o.locked || !o.visible || o.primitive.wire) return state();
        EditableMesh mesh = o.mesh != null ? o.mesh : o.ensureMesh();
        if (mesh == null) return state();
        EditableMesh updated = MeshOperations.apply(mesh, editElement, selectedElement, operation);
        if (updated == null) return state();
        pushHistory();
        o.mesh = updated;
        o.meshEdited = true;
        o.meshTopologyEdited = true;
        selectedElement = -1;
        return state();
    }

    // ------------------------------------------------------------ destructive modifiers and booleans

    /** Returns the object mesh without lazily materializing it into the object state. */
    private static EditableMesh editableMeshOf(StudioObject o) {
        if (o == null || o.primitive == null || o.primitive.wire) return null;
        if (o.mesh != null) return o.mesh;
        if (o.primitive == StudioPrimitive.IMPORTED) return null;
        float[] geo = PrimitiveGeometry.solid(o.primitive, o.text);
        return EditableMesh.fromSolid(o.primitive, geo, null);
    }

    private EditableMesh selectedEditableMesh() {
        StudioObject o = selectedObject();
        if (o == null || o.locked || !o.visible) return null;
        return editableMeshOf(o);
    }

    private State applyModifiedMesh(EditableMesh updated) {
        if (updated == null) return state();
        StudioObject o = selectedObject();
        if (o == null) return state();
        pushHistory();
        o.mesh = updated;
        o.meshEdited = true;
        o.meshTopologyEdited = true;
        if (editing) selectedElement = -1;
        return state();
    }

    public State mirrorSelected(int axis, boolean merge) {
        EditableMesh result = MeshModifiers.mirror(selectedEditableMesh(), axis, merge);
        return applyModifiedMesh(result);
    }

    public State arraySelected(int count, float dx, float dy, float dz) {
        EditableMesh result = MeshModifiers.array(selectedEditableMesh(), count, dx, dy, dz);
        return applyModifiedMesh(result);
    }

    public State solidifySelected(float thickness) {
        EditableMesh result = MeshModifiers.solidify(selectedEditableMesh(), thickness);
        return applyModifiedMesh(result);
    }

    public State setSelectedSmooth(boolean smooth) {
        EditableMesh result = MeshModifiers.setSmooth(selectedEditableMesh(), smooth);
        return applyModifiedMesh(result);
    }

    /** Combines the selected object (A) with another object (B), replacing A and removing B. */
    public State applyBoolean(MeshBoolean.Op op, int otherIndex) {
        if (op == null) return state();
        StudioObject a = selectedObject();
        if (a == null || a.locked || !a.visible || a.primitive == null || a.primitive.wire) return state();
        if (otherIndex < 0 || otherIndex >= objects.size() || otherIndex == selectedIndex) return state();
        StudioObject b = objects.get(otherIndex);
        if (b == null || b.locked || !b.visible || b.primitive == null || b.primitive.wire) return state();
        EditableMesh meshA = editableMeshOf(a);
        EditableMesh meshB = editableMeshOf(b);
        if (meshA == null || meshB == null) return state();
        int countB = meshB.vertexCount();
        float[] localB = new float[countB * 3];
        for (int i = 0; i < countB; i++) {
            int p = i * 3;
            float[] world = b.localToWorld(meshB.positions[p], meshB.positions[p + 1], meshB.positions[p + 2]);
            float[] local = a.worldToLocal(world[0], world[1], world[2]);
            if (!Float.isFinite(local[0]) || !Float.isFinite(local[1]) || !Float.isFinite(local[2])) {
                return state();
            }
            localB[p] = local[0];
            localB[p + 1] = local[1];
            localB[p + 2] = local[2];
        }
        int[][] facesB = meshB.faces;
        if (bToADeterminant(a, b) < 0f) facesB = reverseFaces(facesB);
        EditableMesh transformedB = EditableMesh.fromPolygons(b.primitive, localB, facesB, meshB.smooth);
        if (transformedB == null) return state();
        EditableMesh result = MeshBoolean.apply(meshA, transformedB, op);
        if (result == null) return state();
        pushHistory();
        a.mesh = result;
        a.meshEdited = true;
        a.meshTopologyEdited = true;
        StudioObject removed = objects.remove(otherIndex);
        objectBuffers.remove(removed);
        if (otherIndex < selectedIndex) selectedIndex--;
        resetEditState();
        return state();
    }

    /** Determinant of the linear map from B local space into A local space. */
    private static float bToADeterminant(StudioObject a, StudioObject b) {
        float[] originWorld = b.localToWorld(0f, 0f, 0f);
        float[] originA = a.worldToLocal(originWorld[0], originWorld[1], originWorld[2]);
        float[][] e = new float[3][];
        for (int axis = 0; axis < 3; axis++) {
            float x = axis == 0 ? 1f : 0f;
            float y = axis == 1 ? 1f : 0f;
            float z = axis == 2 ? 1f : 0f;
            float[] w = b.localToWorld(x, y, z);
            float[] l = a.worldToLocal(w[0], w[1], w[2]);
            e[axis] = new float[]{l[0] - originA[0], l[1] - originA[1], l[2] - originA[2]};
        }
        return e[0][0] * (e[1][1] * e[2][2] - e[1][2] * e[2][1])
                - e[1][0] * (e[0][1] * e[2][2] - e[0][2] * e[2][1])
                + e[2][0] * (e[0][1] * e[1][2] - e[0][2] * e[1][1]);
    }

    private static int[][] reverseFaces(int[][] faces) {
        int[][] out = new int[faces.length][];
        for (int f = 0; f < faces.length; f++) {
            int[] face = faces[f];
            if (face == null) continue;
            int[] reversed = new int[face.length];
            for (int i = 0; i < face.length; i++) reversed[i] = face[face.length - 1 - i];
            out[f] = reversed;
        }
        return out;
    }

    // ------------------------------------------------------------ animation

    public float animationDuration() {
        return animationDuration;
    }

    public boolean animationLoop() {
        return animationLoop;
    }

    public State setAnimationDuration(float duration) {
        if (!Float.isFinite(duration)) return state();
        animationDuration = Math.max(0.5f, Math.min(600f, duration));
        if (animationTime > animationDuration) animationTime = animationDuration;
        return state();
    }

    public State setAnimationLoop(boolean loop) {
        animationLoop = loop;
        return state();
    }

    private void applyAnimations() {
        for (StudioObject o : objects) {
            if (o != null && o.hasKeyframes()) o.applyAnimation(animationTime);
        }
    }

    public State setAnimationTime(float time) {
        animationTime = StudioKeyframe.clampTime(time);
        if (animationTime > animationDuration) animationTime = animationDuration;
        applyAnimations();
        return state();
    }

    public State setAnimationPlaying(boolean play) {
        if (play) {
            if (animationTime >= animationDuration - 1e-4f) animationTime = 0f;
            playing = true;
            applyAnimations();
        } else {
            playing = false;
        }
        return state();
    }

    /** Advances playback by delta seconds; call from the UI tick loop. */
    public void advanceAnimation(float deltaSeconds) {
        if (!playing || !Float.isFinite(deltaSeconds) || deltaSeconds <= 0f) return;
        animationTime += Math.min(1f, deltaSeconds);
        if (animationTime >= animationDuration) {
            if (animationLoop) {
                animationTime = animationTime % animationDuration;
            } else {
                animationTime = animationDuration;
                playing = false;
            }
        }
        applyAnimations();
    }

    public State addKeyframe() {
        StudioObject o = selectedObject();
        if (o == null || o.locked || !o.visible) return state();
        pushHistory();
        o.setKeyframe(animationTime);
        return state();
    }

    public State removeKeyframe() {
        StudioObject o = selectedObject();
        if (o == null || o.locked || !o.visible) return state();
        if (!o.hasKeyframeNear(animationTime, 0.15f)) return state();
        pushHistory();
        o.removeKeyframeNear(animationTime, 0.15f);
        return state();
    }

    public State clearKeyframes() {
        StudioObject o = selectedObject();
        if (o == null || o.locked || o.keyframes.isEmpty()) return state();
        pushHistory();
        o.clearKeyframes();
        return state();
    }

    private static float snapValue(float value) {
        if (!Float.isFinite(value)) return 0f;
        return Math.round(value / SNAP_STEP) * SNAP_STEP;
    }

    private static boolean isLight(StudioPrimitive primitive) {
        return primitive == StudioPrimitive.POINT_LIGHT
                || primitive == StudioPrimitive.SUN_LIGHT
                || primitive == StudioPrimitive.AREA_LIGHT;
    }

    private static float clamp01(float value) {
        if (!Float.isFinite(value)) return 0f;
        return Math.max(0f, Math.min(1f, value));
    }

    // ------------------------------------------------------------ mesh edit mode

    /** Enters mesh edit mode on the selected object. Wire objects cannot be edited. */
    public State enterEditMode() {
        if (selectedIndex < 0 || selectedIndex >= objects.size()) return state();
        StudioObject o = objects.get(selectedIndex);
        if (o.primitive.wire || o.locked || !o.visible) return state();
        if (o.primitive == StudioPrimitive.IMPORTED && o.mesh == null) return state();
        EditableMesh mesh = o.ensureMesh();
        if (mesh == null) return state();
        editing = true;
        editElement = StudioEdit.Element.VERTEX;
        selectedElement = -1;
        return state();
    }

    public State exitEditMode() {
        resetEditState();
        return state();
    }

    public State setEditElement(StudioEdit.Element element) {
        if (!editing || element == null) return state();
        if (editElement != element) {
            editElement = element;
            selectedElement = -1;
        }
        return state();
    }

    /** Picks a vertex, edge or face on the object being edited, or clears the element selection. */
    public State pickElement(float screenX, float screenY, int viewWidth, int viewHeight, float thresholdPx) {
        if (!editing || selectedIndex < 0 || selectedIndex >= objects.size()) return state();
        StudioObject o = objects.get(selectedIndex);
        EditableMesh mesh = o.mesh;
        if (mesh == null || o.primitive.wire || o.locked || !o.visible) {
            resetEditState();
            return state();
        }
        int w = Math.max(1, viewWidth);
        int h = Math.max(1, viewHeight);
        float[] viewProjection = viewProjection(w, h);
        float[] mvp = Mat4.multiply(viewProjection, o.modelMatrix());
        float threshold = Math.max(1f, thresholdPx);
        if (editElement == StudioEdit.Element.VERTEX) {
            selectedElement = pickVertex(mesh, mvp, screenX, screenY, w, h, threshold);
        } else if (editElement == StudioEdit.Element.EDGE) {
            selectedElement = pickEdge(mesh, mvp, screenX, screenY, w, h, threshold);
        } else {
            float[] ray = screenRay(screenX, screenY, w, h);
            float[] localOrigin = o.worldToLocal(ray[0], ray[1], ray[2]);
            float[] localDir = o.worldDirectionToLocal(ray[3], ray[4], ray[5]);
            selectedElement = mesh.pickFace(localOrigin[0], localOrigin[1], localOrigin[2],
                    localDir[0], localDir[1], localDir[2]);
        }
        return state();
    }

    /** Applies an incremental drag to the selected object or, in edit mode, selected mesh elements. */
    public void transformSelected(StudioTransform.Mode mode, StudioTransform.Axis axis,
                                  float dxPx, float dyPx, int viewportHeight) {
        if (mode == null || mode == StudioTransform.Mode.NONE) return;
        if (axis == null) axis = StudioTransform.Axis.FREE;
        if (selectedIndex < 0 || selectedIndex >= objects.size()) return;
        if (editing) {
            transformSelectedElements(mode, axis, dxPx, dyPx, viewportHeight);
            return;
        }
        StudioObject o = objects.get(selectedIndex);
        if (o.locked || !o.visible) return;
        float unitsPerPx = camera.unitsPerPixel(viewportHeight);
        if (unitsPerPx <= 0f) return;

        if (mode == StudioTransform.Mode.MOVE) {
            float[] delta = worldMoveDelta(axis, dxPx, dyPx, unitsPerPx);
            if (delta == null) return;
            float nx = o.x + delta[0];
            float ny = o.y + delta[1];
            float nz = o.z + delta[2];
            if (snapping) {
                nx = snapValue(nx);
                ny = snapValue(ny);
                nz = snapValue(nz);
            }
            o.x = nx;
            o.y = ny;
            o.z = nz;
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

    private void transformSelectedElements(StudioTransform.Mode mode, StudioTransform.Axis axis,
                                           float dxPx, float dyPx, int viewportHeight) {
        if (selectedElement < 0) return;
        StudioObject o = objects.get(selectedIndex);
        if (o.locked || !o.visible) return;
        EditableMesh mesh = o.mesh;
        if (mesh == null) return;
        int[] indices = selectedVertexIndices(mesh);
        if (indices == null || indices.length == 0) return;
        float unitsPerPx = camera.unitsPerPixel(viewportHeight);
        if (unitsPerPx <= 0f) return;

        int n = indices.length;
        float[] world = new float[n * 3];
        float pivotX = 0f, pivotY = 0f, pivotZ = 0f;
        for (int i = 0; i < n; i++) {
            int po = indices[i] * 3;
            float[] w = o.localToWorld(mesh.positions[po], mesh.positions[po + 1], mesh.positions[po + 2]);
            world[i * 3] = w[0];
            world[i * 3 + 1] = w[1];
            world[i * 3 + 2] = w[2];
            pivotX += w[0];
            pivotY += w[1];
            pivotZ += w[2];
        }
        pivotX /= n;
        pivotY /= n;
        pivotZ /= n;

        if (mode == StudioTransform.Mode.MOVE) {
            float[] delta = worldMoveDelta(axis, dxPx, dyPx, unitsPerPx);
            if (delta == null) return;
            for (int i = 0; i < n; i++) {
                world[i * 3] += delta[0];
                world[i * 3 + 1] += delta[1];
                world[i * 3 + 2] += delta[2];
                if (snapping) {
                    world[i * 3] = snapValue(world[i * 3]);
                    world[i * 3 + 1] = snapValue(world[i * 3 + 1]);
                    world[i * 3 + 2] = snapValue(world[i * 3 + 2]);
                }
            }
        } else if (mode == StudioTransform.Mode.ROTATE) {
            float degPerPx = 0.55f;
            float[][] basis = viewBasis();
            if (axis == StudioTransform.Axis.FREE) {
                rotatePoints(world, pivotX, pivotY, pivotZ, new float[]{0f, 1f, 0f}, dxPx * degPerPx);
                rotatePoints(world, pivotX, pivotY, pivotZ, basis[2], dyPx * degPerPx);
            } else {
                float angle = axis == StudioTransform.Axis.X ? dyPx * degPerPx : dxPx * degPerPx;
                rotatePoints(world, pivotX, pivotY, pivotZ, axisVector(axis), angle);
            }
        } else if (mode == StudioTransform.Mode.SCALE) {
            float factor = (float) Math.exp((dxPx - dyPx) * 0.006f);
            if (!Float.isFinite(factor)) return;
            factor = Math.max(0.2f, Math.min(5f, factor));
            for (int i = 0; i < n; i++) {
                float vx = world[i * 3] - pivotX;
                float vy = world[i * 3 + 1] - pivotY;
                float vz = world[i * 3 + 2] - pivotZ;
                if (axis == StudioTransform.Axis.FREE || axis == StudioTransform.Axis.X) vx *= factor;
                if (axis == StudioTransform.Axis.FREE || axis == StudioTransform.Axis.Y) vy *= factor;
                if (axis == StudioTransform.Axis.FREE || axis == StudioTransform.Axis.Z) vz *= factor;
                world[i * 3] = pivotX + vx;
                world[i * 3 + 1] = pivotY + vy;
                world[i * 3 + 2] = pivotZ + vz;
            }
        }

        float[] local = new float[n * 3];
        for (int i = 0; i < n; i++) {
            float[] l = o.worldToLocal(world[i * 3], world[i * 3 + 1], world[i * 3 + 2]);
            if (!Float.isFinite(l[0]) || !Float.isFinite(l[1]) || !Float.isFinite(l[2])) return;
            local[i * 3] = l[0];
            local[i * 3 + 1] = l[1];
            local[i * 3 + 2] = l[2];
        }
        for (int i = 0; i < n; i++) {
            int po = indices[i] * 3;
            mesh.positions[po] = local[i * 3];
            mesh.positions[po + 1] = local[i * 3 + 1];
            mesh.positions[po + 2] = local[i * 3 + 2];
        }
        mesh.revision++;
        o.meshEdited = true;
    }

    private int[] selectedVertexIndices(EditableMesh mesh) {
        if (editElement == StudioEdit.Element.VERTEX) {
            if (selectedElement < 0 || selectedElement >= mesh.vertexCount()) return null;
            return new int[]{selectedElement};
        }
        if (editElement == StudioEdit.Element.EDGE) {
            if (selectedElement < 0 || selectedElement >= mesh.edgeCount()) return null;
            return new int[]{mesh.edges[selectedElement * 2], mesh.edges[selectedElement * 2 + 1]};
        }
        if (selectedElement < 0 || selectedElement >= mesh.faceCount()) return null;
        return mesh.faceVertices[selectedElement];
    }

    private float[] worldMoveDelta(StudioTransform.Axis axis, float dxPx, float dyPx, float unitsPerPx) {
        float[][] basis = viewBasis();
        float[] right = basis[2];
        float[] up = basis[3];
        if (axis == StudioTransform.Axis.FREE) {
            return new float[]{
                    (right[0] * dxPx - up[0] * dyPx) * unitsPerPx,
                    (right[1] * dxPx - up[1] * dyPx) * unitsPerPx,
                    (right[2] * dxPx - up[2] * dyPx) * unitsPerPx
            };
        }
        float[] dir = axisVector(axis);
        float rx = Mat4.dot(dir, right);
        float ry = -Mat4.dot(dir, up);
        float len2 = rx * rx + ry * ry;
        if (len2 < 0.0001f) return null;
        float amount = (dxPx * rx + dyPx * ry) / len2 * unitsPerPx;
        return new float[]{dir[0] * amount, dir[1] * amount, dir[2] * amount};
    }

    private static void rotatePoints(float[] points, float px, float py, float pz,
                                     float[] axis, float degrees) {
        if (Math.abs(degrees) < 1e-6f) return;
        float len = (float) Math.sqrt(axis[0] * axis[0] + axis[1] * axis[1] + axis[2] * axis[2]);
        if (len < 1e-8f) return;
        float ax = axis[0] / len, ay = axis[1] / len, az = axis[2] / len;
        double rad = Math.toRadians(degrees);
        float cos = (float) Math.cos(rad), sin = (float) Math.sin(rad), oneMinus = 1f - cos;
        for (int i = 0; i < points.length; i += 3) {
            float vx = points[i] - px, vy = points[i + 1] - py, vz = points[i + 2] - pz;
            float dot = ax * vx + ay * vy + az * vz;
            float cx = ay * vz - az * vy;
            float cy = az * vx - ax * vz;
            float cz = ax * vy - ay * vx;
            points[i] = px + vx * cos + cx * sin + ax * dot * oneMinus;
            points[i + 1] = py + vy * cos + cy * sin + ay * dot * oneMinus;
            points[i + 2] = pz + vz * cos + cz * sin + az * dot * oneMinus;
        }
    }

    private int pickVertex(EditableMesh mesh, float[] mvp, float screenX, float screenY,
                           int w, int h, float threshold) {
        float limit2 = threshold * threshold;
        float bestDist2 = limit2;
        float bestDepth = Float.MAX_VALUE;
        int best = -1;
        int count = mesh.vertexCount();
        for (int i = 0; i < count; i++) {
            int o = i * 3;
            float[] p = projectPoint(mvp, mesh.positions[o], mesh.positions[o + 1], mesh.positions[o + 2], w, h);
            if (p == null) continue;
            float dx = p[0] - screenX, dy = p[1] - screenY;
            float d2 = dx * dx + dy * dy;
            if (d2 > limit2) continue;
            if (best < 0 || d2 < bestDist2 - 4f
                    || (Math.abs(d2 - bestDist2) <= 4f && p[2] < bestDepth)) {
                best = i;
                bestDist2 = d2;
                bestDepth = p[2];
            }
        }
        return best;
    }

    private int pickEdge(EditableMesh mesh, float[] mvp, float screenX, float screenY,
                         int w, int h, float threshold) {
        float limit2 = threshold * threshold;
        float bestDist2 = limit2;
        float bestDepth = Float.MAX_VALUE;
        int best = -1;
        int count = mesh.edgeCount();
        for (int i = 0; i < count; i++) {
            int a = mesh.edges[i * 2] * 3;
            int b = mesh.edges[i * 2 + 1] * 3;
            float[] pa = projectPoint(mvp, mesh.positions[a], mesh.positions[a + 1], mesh.positions[a + 2], w, h);
            float[] pb = projectPoint(mvp, mesh.positions[b], mesh.positions[b + 1], mesh.positions[b + 2], w, h);
            if (pa == null || pb == null) continue;
            float vx = pb[0] - pa[0], vy = pb[1] - pa[1];
            float len2 = vx * vx + vy * vy;
            float t = len2 > 1e-6f
                    ? ((screenX - pa[0]) * vx + (screenY - pa[1]) * vy) / len2
                    : 0f;
            if (t < 0f) t = 0f;
            if (t > 1f) t = 1f;
            float px = pa[0] + vx * t, py = pa[1] + vy * t;
            float dx = screenX - px, dy = screenY - py;
            float d2 = dx * dx + dy * dy;
            if (d2 > limit2) continue;
            float depth = pa[2] + (pb[2] - pa[2]) * t;
            if (best < 0 || d2 < bestDist2 - 4f
                    || (Math.abs(d2 - bestDist2) <= 4f && depth < bestDepth)) {
                best = i;
                bestDist2 = d2;
                bestDepth = depth;
            }
        }
        return best;
    }

    /** Replaces the scene contents (used when opening a saved scene). */
    public void loadObjects(List<StudioObject> loaded) {
        objects.clear();
        objectBuffers.clear();
        if (loaded != null) {
            for (StudioObject o : loaded) {
                if (o != null && o.primitive != null) objects.add(o);
            }
        }
        selectedIndex = -1;
        undoStack.clear();
        redoStack.clear();
        animationTime = 0f;
        playing = false;
        resetEditState();
        camera.reset();
    }

    /** Replaces the scene contents and scene-level animation settings from a loaded file. */
    public void loadScene(StudioSceneIO.SceneData data) {
        loadObjects(data == null ? null : data.objects);
        if (data != null) {
            animationDuration = data.duration;
            animationLoop = data.loop;
        }
        animationTime = 0f;
        playing = false;
    }

    /** Deep copies of the current objects, safe to serialize off the GL thread. */
    public ArrayList<StudioObject> snapshot() {
        ArrayList<StudioObject> copy = new ArrayList<>(objects.size());
        for (StudioObject o : objects) copy.add(o.copy());
        return copy;
    }

    private void resetEditState() {
        editing = false;
        editElement = StudioEdit.Element.VERTEX;
        selectedElement = -1;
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

    // ------------------------------------------------------------ picking helpers

    private StudioObject activeCameraObject() {
        for (StudioObject o : objects) {
            if (o != null && o.primitive == StudioPrimitive.CAMERA && o.cameraActive && o.visible) return o;
        }
        return null;
    }

    private float[] activeCameraEye() {
        StudioObject cam = activeCameraObject();
        if (cam != null) return new float[]{cam.x, cam.y, cam.z};
        return camera.eye();
    }

    private float[][] viewBasis() {
        StudioObject cam = activeCameraObject();
        if (cam != null) {
            float[] rot = cam.rotationMatrix();
            float[] right = Mat4.normalize(new float[]{rot[0], rot[1], rot[2]});
            float[] up = Mat4.normalize(new float[]{rot[4], rot[5], rot[6]});
            float[] forward = Mat4.normalize(new float[]{-rot[8], -rot[9], -rot[10]});
            if (Mat4.dot(right, right) > 0.5f && Mat4.dot(up, up) > 0.5f
                    && Mat4.dot(forward, forward) > 0.5f) {
                return new float[][]{{cam.x, cam.y, cam.z}, forward, right, up};
            }
        }
        float[] eye = camera.eye();
        float[] forward = Mat4.normalize(Mat4.sub(camera.target(), eye));
        return new float[][]{eye, forward, camera.right(), camera.up()};
    }

    private float[] viewProjection(int w, int h) {
        float aspect = w / (float) Math.max(1, h);
        float[] projection = camera.projectionMatrix(aspect);
        StudioObject cam = activeCameraObject();
        if (cam != null) {
            float[][] b = viewBasis();
            float[] eye = b[0], f = b[1], up = b[3];
            float[] target = new float[]{eye[0] + f[0], eye[1] + f[1], eye[2] + f[2]};
            float[] view = Mat4.lookAt(eye, target, up);
            return Mat4.multiply(projection, view);
        }
        return Mat4.multiply(projection, camera.viewMatrix());
    }

    /** Screen ray as origin xyz + normalized direction xyz. */
    private float[] screenRay(float screenX, float screenY, int viewWidth, int viewHeight) {
        int w = Math.max(1, viewWidth);
        int h = Math.max(1, viewHeight);
        float aspect = w / (float) h;
        float ndcX = 2f * screenX / w - 1f;
        float ndcY = 1f - 2f * screenY / h;

        float[][] basis = viewBasis();
        float[] eye = basis[0], forward = basis[1], right = basis[2], up = basis[3];
        float tanHalf = (float) Math.tan(camera.fovRadians() * 0.5f);
        float sx = ndcX * aspect * tanHalf;
        float sy = ndcY * tanHalf;
        float[] dir = Mat4.normalize(new float[]{
                forward[0] + right[0] * sx + up[0] * sy,
                forward[1] + right[1] * sx + up[1] * sy,
                forward[2] + right[2] * sx + up[2] * sy
        });
        return new float[]{eye[0], eye[1], eye[2], dir[0], dir[1], dir[2]};
    }

    /** Projects a local-space point through the mvp; returns screen x, screen y and clip w, or null. */
    private static float[] projectPoint(float[] mvp, float x, float y, float z, int w, int h) {
        float cx = mvp[0] * x + mvp[4] * y + mvp[8] * z + mvp[12];
        float cy = mvp[1] * x + mvp[5] * y + mvp[9] * z + mvp[13];
        float cw = mvp[3] * x + mvp[7] * y + mvp[11] * z + mvp[15];
        if (cw <= 1e-5f) return null;
        float sx = (cx / cw * 0.5f + 0.5f) * w;
        float sy = (0.5f - cy / cw * 0.5f) * h;
        return new float[]{sx, sy, cw};
    }

    // ------------------------------------------------------------ GLSurfaceView.Renderer

    @Override
    public void onSurfaceCreated(GL10 gl, EGLConfig config) {
        glReady = false;
        try {
            GLES20.glClearColor(0.078f, 0.09f, 0.105f, 1f);
            GLES20.glEnable(GLES20.GL_DEPTH_TEST);
            GLES20.glDepthFunc(GLES20.GL_LEQUAL);
            GLES20.glDisable(GLES20.GL_CULL_FACE);

            solidProgram = buildProgram(SOLID_VS, SOLID_FS);
        solidMvpUniform = GLES20.glGetUniformLocation(solidProgram, "uMvp");
        solidModelUniform = GLES20.glGetUniformLocation(solidProgram, "uModel");
        solidNormalUniform = GLES20.glGetUniformLocation(solidProgram, "uNormalMat");
        solidColorUniform = GLES20.glGetUniformLocation(solidProgram, "uColor");
        solidCameraPosUniform = GLES20.glGetUniformLocation(solidProgram, "uCameraPos");
        solidKeyDirUniform = GLES20.glGetUniformLocation(solidProgram, "uKeyDir");
        solidKeyColorUniform = GLES20.glGetUniformLocation(solidProgram, "uKeyColor");
        solidLightCountUniform = GLES20.glGetUniformLocation(solidProgram, "uLightCount");
        for (int i = 0; i < 4; i++) {
            solidLightPosUniform[i] = GLES20.glGetUniformLocation(solidProgram, "uL" + i + "Pos");
            solidLightColorUniform[i] = GLES20.glGetUniformLocation(solidProgram, "uL" + i + "Color");
        }
        solidMetallicUniform = GLES20.glGetUniformLocation(solidProgram, "uMetallic");
        solidRoughnessUniform = GLES20.glGetUniformLocation(solidProgram, "uRoughness");
        solidEmissiveUniform = GLES20.glGetUniformLocation(solidProgram, "uEmissive");
        solidOpacityUniform = GLES20.glGetUniformLocation(solidProgram, "uOpacity");
        solidTextureUniform = GLES20.glGetUniformLocation(solidProgram, "uTexture");
        solidUseTextureUniform = GLES20.glGetUniformLocation(solidProgram, "uUseTexture");

        lineProgram = buildProgram(LINE_VS, LINE_FS);
        lineMvpUniform = GLES20.glGetUniformLocation(lineProgram, "uMvp");

        pointProgram = buildProgram(POINT_VS, POINT_FS);
        pointMvpUniform = GLES20.glGetUniformLocation(pointProgram, "uMvp");
        pointSizeUniform = GLES20.glGetUniformLocation(pointProgram, "uPointSize");
        pointColorUniform = GLES20.glGetUniformLocation(pointProgram, "uColor");

        fillProgram = buildProgram(FILL_VS, FILL_FS);
        fillMvpUniform = GLES20.glGetUniformLocation(fillProgram, "uMvp");
        fillColorUniform = GLES20.glGetUniformLocation(fillProgram, "uColor");

        // The GL context may be new after a pause: re-upload every buffer and texture.
        if (!textureIds.isEmpty()) {
            int[] ids = new int[textureIds.size()];
            int i = 0;
            for (Integer id : textureIds.values()) ids[i++] = id;
            GLES20.glDeleteTextures(ids.length, ids, 0);
            textureIds.clear();
        }
        failedTextures.clear();
        solidBuffers.clear();
        wireBuffers.clear();
        highlightBuffers.clear();
        objectBuffers.clear();
            floorGridBuffer = toBuffer(PrimitiveGeometry.floorGrid());
            axesBuffer = toBuffer(PrimitiveGeometry.axes());
            updateLighting();
            glReady = true;
            lastRenderError = "";
        } catch (Throwable t) {
            glReady = false;
            reportRenderError(t);
            try {
                GLES20.glClearColor(0.078f, 0.09f, 0.105f, 1f);
                GLES20.glClear(GLES20.GL_COLOR_BUFFER_BIT | GLES20.GL_DEPTH_BUFFER_BIT);
            } catch (Throwable ignored) {
            }
        }
    }

    @Override
    public void onSurfaceChanged(GL10 gl, int w, int h) {
        width = Math.max(1, w);
        height = Math.max(1, h);
        GLES20.glViewport(0, 0, width, height);
    }

    @Override
    public void onDrawFrame(GL10 gl) {
        if (!glReady) {
            try {
                GLES20.glClearColor(0.078f, 0.09f, 0.105f, 1f);
                GLES20.glClear(GLES20.GL_COLOR_BUFFER_BIT | GLES20.GL_DEPTH_BUFFER_BIT);
            } catch (Throwable ignored) {
            }
            return;
        }
        try {
            drawScene(width, height);
            lastRenderError = "";
        } catch (Throwable t) {
            reportRenderError(t);
            try {
                GLES20.glUseProgram(0);
                GLES20.glDisable(GLES20.GL_DEPTH_TEST);
                GLES20.glDisable(GLES20.GL_BLEND);
                GLES20.glClearColor(0.078f, 0.09f, 0.105f, 1f);
                GLES20.glClear(GLES20.GL_COLOR_BUFFER_BIT | GLES20.GL_DEPTH_BUFFER_BIT);
            } catch (Throwable ignored) {
            }
        }
    }

    private void reportRenderError(Throwable t) {
        String detail = t == null ? "render error"
                : (t.getClass().getSimpleName() + (t.getMessage() == null ? "" : ": " + t.getMessage()));
        if (detail.equals(lastRenderError)) return;
        lastRenderError = detail;
        java.util.function.Consumer<String> listener = renderErrorListener;
        if (listener != null) {
            try {
                listener.accept(detail);
            } catch (Throwable ignored) {
            }
        }
    }

    private void drawScene(int w, int h) {
        int vw = Math.max(1, w);
        int vh = Math.max(1, h);
        GLES20.glViewport(0, 0, vw, vh);
        GLES20.glClear(GLES20.GL_COLOR_BUFFER_BIT | GLES20.GL_DEPTH_BUFFER_BIT);

        float[] viewProjection = viewProjection(vw, vh);

        if (gridVisible && !capturing) {
            GLES20.glUseProgram(lineProgram);
            drawWireBuffer(floorGridBuffer, lineMvpUniform, viewProjection, 1f);
            drawWireBuffer(axesBuffer, lineMvpUniform, viewProjection, 1f);
        }

        updateLighting();
        float[] camPos = activeCameraEye();

        GLES20.glUseProgram(solidProgram);
        uploadLighting(camPos);
        for (StudioObject object : objects) {
            if (!object.visible || object.primitive.wire) continue;
            float alpha = clamp01(object.opacity);
            if (alpha < 0.999f) continue;
            drawSolidObject(object, viewProjection);
        }

        GLES20.glUseProgram(lineProgram);
        for (StudioObject object : objects) {
            if (!object.visible || !object.primitive.wire) continue;
            FloatBuffer buffer = wireBuffers.get(object.primitive);
            if (buffer == null) {
                buffer = toBuffer(PrimitiveGeometry.wire(object.primitive));
                wireBuffers.put(object.primitive, buffer);
            }
            float[] mvp = Mat4.multiply(viewProjection, object.modelMatrix());
            drawWireBuffer(buffer, lineMvpUniform, mvp, 1f);
        }

        boolean hasTransparent = false;
        for (StudioObject object : objects) {
            if (object.visible && !object.primitive.wire && clamp01(object.opacity) < 0.999f) {
                hasTransparent = true;
                break;
            }
        }
        if (hasTransparent) {
            GLES20.glUseProgram(solidProgram);
            uploadLighting(camPos);
            GLES20.glEnable(GLES20.GL_BLEND);
            GLES20.glBlendFunc(GLES20.GL_SRC_ALPHA, GLES20.GL_ONE_MINUS_SRC_ALPHA);
            GLES20.glDepthMask(false);
            for (StudioObject object : objects) {
                if (!object.visible || object.primitive.wire) continue;
                if (clamp01(object.opacity) >= 0.999f) continue;
                drawSolidObject(object, viewProjection);
            }
            GLES20.glDepthMask(true);
            GLES20.glDisable(GLES20.GL_BLEND);
        }

        if (!capturing && selectedIndex >= 0 && selectedIndex < objects.size()) {
            StudioObject selected = objects.get(selectedIndex);
            if (selected.visible) {
                if (editing && selected.mesh != null && !selected.primitive.wire) {
                    drawEditOverlay(viewProjection, selected, selected.mesh);
                } else {
                    FloatBuffer box;
                    if (selected.meshEdited && selected.mesh != null
                            && selected.primitive != StudioPrimitive.IMPORTED) {
                        ObjectBuffers buffers = buffers(selected);
                        if (buffers.box == null || buffers.boxRevision != selected.mesh.revision) {
                            buffers.box = toBuffer(PrimitiveGeometry.selectionBox(selected.mesh.bounds()));
                            buffers.boxRevision = selected.mesh.revision;
                        }
                        box = buffers.box;
                    } else if (selected.primitive == StudioPrimitive.TEXT_3D) {
                        ObjectBuffers buffers = buffers(selected);
                        if (buffers.customBox == null || buffers.customBoxRevision != selected.shapeRevision) {
                            buffers.customBox = toBuffer(PrimitiveGeometry.selectionBox(
                                    PrimitiveGeometry.bounds(selected.primitive, selected.text)));
                            buffers.customBoxRevision = selected.shapeRevision;
                        }
                        box = buffers.customBox;
                    } else if (selected.primitive == StudioPrimitive.IMPORTED) {
                        ObjectBuffers buffers = buffers(selected);
                        if (buffers.box == null || buffers.boxRevision != selected.mesh.revision) {
                            buffers.box = toBuffer(PrimitiveGeometry.selectionBox(selected.mesh.bounds()));
                            buffers.boxRevision = selected.mesh.revision;
                        }
                        box = buffers.box;
                    } else {
                        box = highlightBuffers.get(selected.primitive);
                        if (box == null) {
                            box = toBuffer(PrimitiveGeometry.selectionBox(selected.primitive));
                            highlightBuffers.put(selected.primitive, box);
                        }
                    }
                    if (box != null) {
                        float[] mvp = Mat4.multiply(viewProjection, selected.modelMatrix());
                        GLES20.glUseProgram(lineProgram);
                        GLES20.glDisable(GLES20.GL_DEPTH_TEST);
                        drawWireBuffer(box, lineMvpUniform, mvp, 2f);
                        GLES20.glEnable(GLES20.GL_DEPTH_TEST);
                    }
                }
            }
        }
        if (!capturing) drawOrientationGizmo(vw, vh);
        GLES20.glUseProgram(0);
    }

    /** Small coloured XYZ axis widget in the corner, clickable from the studio activity. */
    private void drawOrientationGizmo(int vw, int vh) {
        if (lineProgram == 0) return;
        float density = pointScale > 0f ? pointScale : 1f;
        int[] rect = orientationGizmoScreenRect(vw, vh, density);
        float size = Math.max(1f, rect[2] - rect[0]);
        float cx = ((rect[0] + rect[2]) * 0.5f / vw) * 2f - 1f;
        float cy = 1f - ((rect[1] + rect[3]) * 0.5f / vh) * 2f;
        float halfX = size / vw;
        float halfY = size / vh;
        float[][] basis = viewBasis();
        float[] right = basis[2], up = basis[3];
        float[][] axes = {{1f, 0f, 0f}, {0f, 1f, 0f}, {0f, 0f, 1f}};
        int[] posColors = {0xFFF26A6A, 0xFF73E598, 0xFF6FAEFF};
        int[] negColors = {0xFF7A3434, 0xFF356E48, 0xFF345580};
        float[] data = new float[72];
        int p = 0;
        float len = 0.78f;
        for (int a = 0; a < 3; a++) {
            float dx = axes[a][0] * right[0] + axes[a][1] * right[1] + axes[a][2] * right[2];
            float dy = axes[a][0] * up[0] + axes[a][1] * up[1] + axes[a][2] * up[2];
            p = putGizmoLine(data, p, cx, cy, cx + dx * halfX * len, cy + dy * halfY * len, posColors[a]);
            p = putGizmoLine(data, p, cx, cy, cx - dx * halfX * len, cy - dy * halfY * len, negColors[a]);
        }
        if (orientationGizmoBuffer == null || orientationGizmoBuffer.capacity() < data.length) {
            orientationGizmoBuffer = ByteBuffer.allocateDirect(data.length * 4)
                    .order(ByteOrder.nativeOrder()).asFloatBuffer();
        }
        orientationGizmoBuffer.clear();
        orientationGizmoBuffer.put(data);
        orientationGizmoBuffer.position(0);
        GLES20.glUseProgram(lineProgram);
        GLES20.glDisable(GLES20.GL_DEPTH_TEST);
        drawWireBuffer(orientationGizmoBuffer, lineMvpUniform, Mat4.identity(), 2f);
        GLES20.glEnable(GLES20.GL_DEPTH_TEST);
    }

    private static int putGizmoLine(float[] data, int offset, float x1, float y1, float x2, float y2, int rgb) {
        float r = ((rgb >> 16) & 0xFF) / 255f;
        float g = ((rgb >> 8) & 0xFF) / 255f;
        float b = (rgb & 0xFF) / 255f;
        float[] values = {x1, y1, 0f, r, g, b, x2, y2, 0f, r, g, b};
        System.arraycopy(values, 0, data, offset, values.length);
        return offset + values.length;
    }

    /**
     * Renders an orbiting PNG sequence into the project's models/renders folder.
     * Must be called on the GL thread (for example through GLSurfaceView.queueEvent).
     */
    public void renderTurntable(int frames, int size, TurntableCallback callback) {
        if (callback == null) return;
        if (projectPath == null || projectPath.isEmpty()) {
            callback.onDone(0, null, "no_project");
            return;
        }
        int count = Math.max(1, Math.min(240, frames));
        int dim = Math.max(64, Math.min(2048, size));
        String stamp = new java.text.SimpleDateFormat("yyyyMMdd_HHmmss", Locale.ROOT)
                .format(new java.util.Date());
        File base = new File(new File(projectPath, "models"), "renders");
        if (!base.exists() && !base.mkdirs()) {
            callback.onDone(0, null, "io_error");
            return;
        }
        File dir = new File(base, "turntable_" + stamp);
        int suffix = 1;
        while (dir.exists()) {
            dir = new File(base, "turntable_" + stamp + "_" + suffix++);
        }
        if (!dir.mkdirs()) {
            callback.onDone(0, null, "io_error");
            return;
        }
        int[] fbo = new int[1];
        int[] colorTex = new int[1];
        int[] depthRbo = new int[1];
        boolean previousCapture = capturing;
        float previousYaw = camera.yaw();
        String error = null;
        int written = 0;
        try {
            GLES20.glGenFramebuffers(1, fbo, 0);
            GLES20.glGenTextures(1, colorTex, 0);
            GLES20.glGenRenderbuffers(1, depthRbo, 0);
            GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, colorTex[0]);
            GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_MIN_FILTER, GLES20.GL_LINEAR);
            GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_MAG_FILTER, GLES20.GL_LINEAR);
            GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_WRAP_S, GLES20.GL_CLAMP_TO_EDGE);
            GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_WRAP_T, GLES20.GL_CLAMP_TO_EDGE);
            GLES20.glTexImage2D(GLES20.GL_TEXTURE_2D, 0, GLES20.GL_RGBA, dim, dim, 0,
                    GLES20.GL_RGBA, GLES20.GL_UNSIGNED_BYTE, null);
            GLES20.glBindRenderbuffer(GLES20.GL_RENDERBUFFER, depthRbo[0]);
            GLES20.glRenderbufferStorage(GLES20.GL_RENDERBUFFER, GLES20.GL_DEPTH_COMPONENT16, dim, dim);
            GLES20.glBindFramebuffer(GLES20.GL_FRAMEBUFFER, fbo[0]);
            GLES20.glFramebufferTexture2D(GLES20.GL_FRAMEBUFFER, GLES20.GL_COLOR_ATTACHMENT0,
                    GLES20.GL_TEXTURE_2D, colorTex[0], 0);
            GLES20.glFramebufferRenderbuffer(GLES20.GL_FRAMEBUFFER, GLES20.GL_DEPTH_ATTACHMENT,
                    GLES20.GL_RENDERBUFFER, depthRbo[0]);
            int status = GLES20.glCheckFramebufferStatus(GLES20.GL_FRAMEBUFFER);
            if (status != GLES20.GL_FRAMEBUFFER_COMPLETE) {
                error = "gl_error";
            } else {
                capturing = true;
                ByteBuffer pixels = ByteBuffer.allocateDirect(dim * dim * 4).order(ByteOrder.nativeOrder());
                int[] argb = new int[dim * dim];
                for (int frame = 0; frame < count && error == null; frame++) {
                    float angle = previousYaw + (float) (Math.PI * 2.0 * frame / count);
                    camera.setYaw(angle);
                    pixels.clear();
                    drawScene(dim, dim);
                    GLES20.glReadPixels(0, 0, dim, dim, GLES20.GL_RGBA, GLES20.GL_UNSIGNED_BYTE, pixels);
                    pixels.rewind();
                    for (int y = 0; y < dim; y++) {
                        int srcRow = (dim - 1 - y) * dim * 4;
                        int dstRow = y * dim;
                        for (int x = 0; x < dim; x++) {
                            int o = srcRow + x * 4;
                            int r = pixels.get(o) & 0xFF;
                            int g = pixels.get(o + 1) & 0xFF;
                            int b = pixels.get(o + 2) & 0xFF;
                            argb[dstRow + x] = 0xFF000000 | (r << 16) | (g << 8) | b;
                        }
                    }
                    Bitmap bitmap = Bitmap.createBitmap(argb, dim, dim, Bitmap.Config.ARGB_8888);
                    File out = new File(dir, String.format(Locale.ROOT, "frame_%03d.png", frame));
                    try (FileOutputStream fos = new FileOutputStream(out)) {
                        if (!bitmap.compress(Bitmap.CompressFormat.PNG, 100, fos)) error = "io_error";
                    } finally {
                        bitmap.recycle();
                    }
                    if (error == null) written++;
                }
            }
        } catch (Throwable t) {
            error = "render_error";
        } finally {
            capturing = previousCapture;
            camera.setYaw(previousYaw);
            GLES20.glBindFramebuffer(GLES20.GL_FRAMEBUFFER, 0);
            GLES20.glViewport(0, 0, width, height);
            if (fbo[0] != 0) GLES20.glDeleteFramebuffers(1, fbo, 0);
            if (colorTex[0] != 0) GLES20.glDeleteTextures(1, colorTex, 0);
            if (depthRbo[0] != 0) GLES20.glDeleteRenderbuffers(1, depthRbo, 0);
        }
        callback.onDone(written, dir, error);
    }

    private void updateLighting() {
        System.arraycopy(lightDir, 0, keyDir, 0, 3);
        keyColor[0] = 0.82f; keyColor[1] = 0.84f; keyColor[2] = 0.88f;
        activeLightCount = 0;
        boolean sunSet = false;
        for (StudioObject o : objects) {
            if (o == null || o.primitive == null || !o.visible) continue;
            if (o.primitive == StudioPrimitive.SUN_LIGHT) {
                if (sunSet) continue;
                float[] rot = o.rotationMatrix();
                float[] dir = Mat4.normalize(new float[]{rot[4], rot[5], rot[6]});
                if (Mat4.dot(dir, dir) > 0.5f) {
                    keyDir[0] = dir[0]; keyDir[1] = dir[1]; keyDir[2] = dir[2];
                    float intensity = Math.max(0f, Math.min(6f, o.lightIntensity));
                    keyColor[0] = o.lightR * intensity;
                    keyColor[1] = o.lightG * intensity;
                    keyColor[2] = o.lightB * intensity;
                    sunSet = true;
                }
            } else if (o.primitive == StudioPrimitive.POINT_LIGHT || o.primitive == StudioPrimitive.AREA_LIGHT) {
                if (activeLightCount >= 4) continue;
                int i = activeLightCount++;
                lightPos[i][0] = o.x;
                lightPos[i][1] = o.y;
                lightPos[i][2] = o.z;
                float intensity = Math.max(0f, Math.min(8f, o.lightIntensity));
                lightColor[i][0] = o.lightR * intensity;
                lightColor[i][1] = o.lightG * intensity;
                lightColor[i][2] = o.lightB * intensity;
            }
        }
    }

    private void uploadLighting(float[] camPos) {
        GLES20.glUniform3f(solidCameraPosUniform, camPos[0], camPos[1], camPos[2]);
        GLES20.glUniform3f(solidKeyDirUniform, keyDir[0], keyDir[1], keyDir[2]);
        GLES20.glUniform3f(solidKeyColorUniform, keyColor[0], keyColor[1], keyColor[2]);
        GLES20.glUniform1i(solidLightCountUniform, activeLightCount);
        for (int i = 0; i < 4; i++) {
            GLES20.glUniform3f(solidLightPosUniform[i], lightPos[i][0], lightPos[i][1], lightPos[i][2]);
            GLES20.glUniform3f(solidLightColorUniform[i], lightColor[i][0], lightColor[i][1], lightColor[i][2]);
        }
    }

    private void drawSolidObject(StudioObject object, float[] viewProjection) {
        float[] model = object.modelMatrix();
        float[] mvp = Mat4.multiply(viewProjection, model);
        FloatBuffer buffer;
        if (object.meshEdited && object.mesh != null) {
            ObjectBuffers buffers = buffers(object);
            if (buffers.solid == null || buffers.solidRevision != object.mesh.revision) {
                buffers.solid = toBuffer(object.mesh.solidGeometry());
                buffers.solidRevision = object.mesh.revision;
            }
            buffer = buffers.solid;
        } else if (object.primitive == StudioPrimitive.TEXT_3D) {
            ObjectBuffers buffers = buffers(object);
            if (buffers.customSolid == null || buffers.customShapeRevision != object.shapeRevision) {
                buffers.customSolid = toBuffer(PrimitiveGeometry.solid(object.primitive, object.text));
                buffers.customShapeRevision = object.shapeRevision;
            }
            buffer = buffers.customSolid;
        } else {
            buffer = solidBuffers.get(object.primitive);
            if (buffer == null) {
                buffer = toBuffer(PrimitiveGeometry.solid(object.primitive, object.text));
                solidBuffers.put(object.primitive, buffer);
            }
        }
        if (buffer == null || buffer.capacity() == 0) return;
        GLES20.glUniformMatrix4fv(solidMvpUniform, 1, false, mvp, 0);
        GLES20.glUniformMatrix4fv(solidModelUniform, 1, false, model, 0);
        GLES20.glUniformMatrix3fv(solidNormalUniform, 1, false, object.normalMatrix(), 0);
        GLES20.glUniform3f(solidColorUniform, object.r, object.g, object.b);
        GLES20.glUniform1f(solidMetallicUniform, clamp01(object.metallic));
        GLES20.glUniform1f(solidRoughnessUniform, clamp01(object.roughness));
        GLES20.glUniform1f(solidEmissiveUniform, clamp01(object.emissive));
        GLES20.glUniform1f(solidOpacityUniform, clamp01(object.opacity));
        boolean textured = bindTexture(object.texturePath);
        GLES20.glUniform1i(solidTextureUniform, 0);
        GLES20.glUniform1f(solidUseTextureUniform, textured ? 1f : 0f);
        drawSolidBuffer(buffer);
    }

    private File resolveTextureFile(String path) {
        if (path == null || path.isEmpty() || projectPath.isEmpty()) return null;
        String relative = path.startsWith("/") ? path.substring(1) : path;
        try {
            File root = new File(projectPath).getCanonicalFile();
            File file = new File(root, relative).getCanonicalFile();
            String rootPath = root.getPath();
            String filePath = file.getPath();
            if (!filePath.equals(rootPath) && !filePath.startsWith(rootPath + File.separator)) return null;
            return file;
        } catch (Throwable ignored) {
            return null;
        }
    }

    private boolean bindTexture(String path) {
        File file = resolveTextureFile(path);
        if (file == null || !file.isFile()) return false;
        String key = file.getAbsolutePath();
        Integer id = textureIds.get(key);
        if (id == null) {
            if (failedTextures.contains(key)) return false;
            id = loadTexture(file);
            if (id == null) {
                failedTextures.add(key);
                return false;
            }
            textureIds.put(key, id);
        }
        GLES20.glActiveTexture(GLES20.GL_TEXTURE0);
        GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, id);
        return true;
    }

    private Integer loadTexture(File file) {
        Bitmap bitmap = null;
        try {
            BitmapFactory.Options bounds = new BitmapFactory.Options();
            bounds.inJustDecodeBounds = true;
            BitmapFactory.decodeFile(file.getAbsolutePath(), bounds);
            if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null;
            int sample = 1;
            while (bounds.outWidth / (sample * 2) >= 1024 && bounds.outHeight / (sample * 2) >= 1024) {
                sample *= 2;
            }
            BitmapFactory.Options options = new BitmapFactory.Options();
            options.inSampleSize = sample;
            bitmap = BitmapFactory.decodeFile(file.getAbsolutePath(), options);
            if (bitmap == null) return null;
            int[] ids = new int[1];
            GLES20.glGenTextures(1, ids, 0);
            if (ids[0] == 0) return null;
            GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, ids[0]);
            GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_MIN_FILTER, GLES20.GL_LINEAR);
            GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_MAG_FILTER, GLES20.GL_LINEAR);
            GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_WRAP_S, GLES20.GL_CLAMP_TO_EDGE);
            GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_WRAP_T, GLES20.GL_CLAMP_TO_EDGE);
            GLUtils.texImage2D(GLES20.GL_TEXTURE_2D, 0, bitmap, 0);
            return ids[0];
        } catch (Throwable ignored) {
            return null;
        } finally {
            if (bitmap != null) bitmap.recycle();
        }
    }

    private void drawEditOverlay(float[] viewProjection, StudioObject object, EditableMesh mesh) {
        float[] mvp = Mat4.multiply(viewProjection, object.modelMatrix());
        ObjectBuffers buffers = buffers(object);
        if (buffers.cage == null || buffers.cageRevision != mesh.revision) {
            buffers.cage = toBuffer(mesh.cageLines(CAGE_COLOR));
            buffers.cageRevision = mesh.revision;
        }

        GLES20.glDisable(GLES20.GL_DEPTH_TEST);
        GLES20.glUseProgram(lineProgram);
        drawWireBuffer(buffers.cage, lineMvpUniform, mvp, 1.5f);

        if (editElement == StudioEdit.Element.VERTEX) {
            GLES20.glUseProgram(pointProgram);
            GLES20.glUniformMatrix4fv(pointMvpUniform, 1, false, mvp, 0);
            GLES20.glUniform3f(pointColorUniform, 0.86f, 0.90f, 0.95f);
            GLES20.glUniform1f(pointSizeUniform, 7f * pointScale);
            if (buffers.points == null || buffers.pointsRevision != mesh.revision) {
                buffers.points = toBuffer(mesh.positions);
                buffers.pointsRevision = mesh.revision;
            }
            drawPointsBuffer(buffers.points);
            if (selectedElement >= 0 && selectedElement < mesh.vertexCount()) {
                GLES20.glUniform3f(pointColorUniform, 0.34f, 0.63f, 1.0f);
                GLES20.glUniform1f(pointSizeUniform, 16f * pointScale);
                drawPointsBuffer(toBuffer(mesh.vertex(selectedElement)));
            }
        } else if (editElement == StudioEdit.Element.EDGE) {
            if (selectedElement >= 0 && selectedElement < mesh.edgeCount()) {
                GLES20.glUseProgram(lineProgram);
                drawWireBuffer(toBuffer(mesh.edgeLineData(selectedElement, EDIT_ACCENT)),
                        lineMvpUniform, mvp, 4f);
            }
        } else if (selectedElement >= 0 && selectedElement < mesh.faceCount()) {
            float[] fill = mesh.faceFillData(selectedElement);
            if (fill.length > 0) {
                GLES20.glUseProgram(fillProgram);
                GLES20.glUniformMatrix4fv(fillMvpUniform, 1, false, mvp, 0);
                GLES20.glUniform4f(fillColorUniform, 0.34f, 0.63f, 1.0f, 0.32f);
                GLES20.glEnable(GLES20.GL_BLEND);
                GLES20.glBlendFunc(GLES20.GL_SRC_ALPHA, GLES20.GL_ONE_MINUS_SRC_ALPHA);
                drawRawPositions(toBuffer(fill));
                GLES20.glDisable(GLES20.GL_BLEND);
            }
            GLES20.glUseProgram(lineProgram);
            drawWireBuffer(toBuffer(mesh.faceOutlineData(selectedElement, EDIT_ACCENT)),
                    lineMvpUniform, mvp, 4f);
        }
        GLES20.glEnable(GLES20.GL_DEPTH_TEST);
        GLES20.glUseProgram(0);
    }

    private ObjectBuffers buffers(StudioObject object) {
        ObjectBuffers buffers = objectBuffers.get(object);
        if (buffers == null) {
            buffers = new ObjectBuffers();
            objectBuffers.put(object, buffers);
        }
        return buffers;
    }

    private void drawWireBuffer(FloatBuffer buffer, int mvpUniform, float[] mvp, float lineWidth) {
        if (buffer == null || buffer.capacity() == 0) return;
        GLES20.glUniformMatrix4fv(mvpUniform, 1, false, mvp, 0);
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

    private static void drawRawPositions(FloatBuffer buffer) {
        if (buffer == null || buffer.capacity() == 0) return;
        buffer.position(0);
        GLES20.glEnableVertexAttribArray(ATTR_POS);
        GLES20.glVertexAttribPointer(ATTR_POS, 3, GLES20.GL_FLOAT, false, 12, buffer);
        GLES20.glDisableVertexAttribArray(ATTR_SECOND);
        GLES20.glDrawArrays(GLES20.GL_TRIANGLES, 0, buffer.capacity() / 3);
    }

    private static void drawPointsBuffer(FloatBuffer buffer) {
        if (buffer == null || buffer.capacity() == 0) return;
        buffer.position(0);
        GLES20.glEnableVertexAttribArray(ATTR_POS);
        GLES20.glVertexAttribPointer(ATTR_POS, 3, GLES20.GL_FLOAT, false, 12, buffer);
        GLES20.glDisableVertexAttribArray(ATTR_SECOND);
        GLES20.glDrawArrays(GLES20.GL_POINTS, 0, buffer.capacity() / 3);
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
        if (vertexSource.contains("aNormal")) {
            GLES20.glBindAttribLocation(program, ATTR_SECOND, "aNormal");
        } else if (vertexSource.contains("aColor")) {
            GLES20.glBindAttribLocation(program, ATTR_SECOND, "aColor");
        }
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
