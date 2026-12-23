package com.lumina.engine.editor.three;

import com.badlogic.gdx.Gdx;
import com.badlogic.gdx.graphics.Camera;
import com.badlogic.gdx.graphics.Color;
import com.badlogic.gdx.graphics.GL20;
import com.badlogic.gdx.graphics.OrthographicCamera;
import com.badlogic.gdx.graphics.PerspectiveCamera;
import com.badlogic.gdx.graphics.g2d.BitmapFont;
import com.badlogic.gdx.graphics.g2d.GlyphLayout;
import com.badlogic.gdx.graphics.g2d.SpriteBatch;
import com.badlogic.gdx.graphics.glutils.ShapeRenderer;
import com.badlogic.gdx.math.Intersector;
import com.badlogic.gdx.math.MathUtils;
import com.badlogic.gdx.math.Plane;
import com.badlogic.gdx.math.Vector2;
import com.badlogic.gdx.math.Vector3;
import com.badlogic.gdx.math.collision.Ray;
import com.badlogic.gdx.scenes.scene2d.Actor;
import com.lumina.engine.Helpers.PropertySet;
import com.lumina.engine.editor.LibgdxEditor;
import com.lumina.engine.editor.items.Editor3DItem;
import com.lumina.engine.editor.items.EditorItem;
import com.lumina.engine.editor.utils.EditorAction;
import com.lumina.engine.runtime.d3.Assets3D;
import com.lumina.engine.runtime.d3.Object3D;
import com.lumina.engine.runtime.d3.Quality3D;
import com.lumina.engine.runtime.d3.World3D;
import java.util.ArrayList;

/**
 * The 3D viewport of the editor: renders the scene's {@link World3D} with an orbit camera, draws the grid, the icons of
 * lights / cameras and the gizmo of the selected element (move / scale / rotate arrows and rings), and turns touches
 * into camera moves, selection and gizmo drags (with undo).
 *
 * Touch: tap = select (empty = deselect), drag on empty space = orbit, two fingers = pan + pinch zoom,
 * double tap = focus, drag on an arrow / ring = edit along that axis, drag on the center = move on the ground plane.
 */
public class Editor3D {
	public final LibgdxEditor editor;
	public final World3D world;
	public final PerspectiveCamera perspectiveCam = new PerspectiveCamera(60, 16, 9);
	public final OrthographicCamera orthoCam = new OrthographicCamera();
	public Camera cam = perspectiveCam;
	public boolean orthographic = false;
	private final ShapeRenderer shapes = new ShapeRenderer();
	/** Orbit camera: target point, angles (degrees), distance. */
	public final Vector3 target = new Vector3(0, 0.5f, 0);
	public float yaw = 35, pitch = -28, distance = 14;
	/** Snap moves, rotations and scales to the steps below. */
	public boolean snap = false;
	/** Snap steps: meters, degrees and scale factor. */
	public float snapMove = loadSnap("snapMove", 0.25f);
	public float snapRotate = loadSnap("snapRotate", 15f);
	public float snapScale = loadSnap("snapScale", 0.1f);
	/** Gizmo axes follow the element's rotation (move / scale). */
	public boolean localAxes = false;
	/** Touches go to the 2D layer (HUD / UI elements) instead of the 3D world. */
	public boolean edit2D = false;
	/** Drag on the viewport draws a rectangle and selects every element inside it. */
	public boolean boxSelect = false;
	/** Two-finger pinch scales the selected element uniformly instead of zooming the camera (scale tool). */
	public boolean pinchScale = false;
	public boolean showGrid = true;
	/** RGB X / Y / Z orientation gizmo in the top-right corner of the 3D view. */
	public static boolean showOrientation = loadShowOrientation();
	/** Horizontal space covered by the right dock, so the orientation gizmo stays visible. */
	public float gizmoRightInset;
	/** While editing the 2D layer: draw the 3D picture behind it (off = a normal 2D canvas with grid and frame). */
	public boolean show3DBehind = false;
	/** Draw the collider of the selected element (saved for the editor). */
	public static boolean showColliders = true;
	/** Collider editor on: handles on the collider faces instead of the gizmo. */
	public boolean colliderEdit = false;
	private Actor colliderTarget;
	private final ShapeRenderer screen = new ShapeRenderer();
	/** Editor viewport quality (independent of the game's). */
	public static String editorQuality = "MEDIUM";

	public Editor3D(LibgdxEditor editor) {
		this.editor = editor;
		world = new World3D(null);
		world.editor = true;
		world.editorCameraLocked = true;
		cam.near = 0.05f;
		cam.far = 1000f;
		Assets3D.projectPath = editor.getProject().getPath();
		try {
			showColliders = Gdx.app.getPreferences("lumina_editor3d").getBoolean("showColliders", true);
		} catch (Throwable ignored) {
		}
		updateCamera();
	}

	private static float loadSnap(String key, float def) {
		try {
			return Gdx.app.getPreferences("lumina_editor3d").getFloat(key, def);
		} catch (Throwable ignored) {
			return def;
		}
	}

	public void setSnapSteps(float move, float rotate, float scale) {
		snapMove = Math.max(0.001f, move);
		snapRotate = Math.max(0.1f, rotate);
		snapScale = Math.max(0.001f, scale);
		try {
			com.badlogic.gdx.Preferences p = Gdx.app.getPreferences("lumina_editor3d");
			p.putFloat("snapMove", snapMove);
			p.putFloat("snapRotate", snapRotate);
			p.putFloat("snapScale", snapScale);
			p.flush();
		} catch (Throwable ignored) {
		}
	}

	private static boolean loadShowOrientation() {
		try {
			return Gdx.app.getPreferences("lumina_editor3d").getBoolean("showOrientation", true);
		} catch (Throwable ignored) {
			return true;
		}
	}

	public static void setShowOrientation(boolean on) {
		showOrientation = on;
		try {
			com.badlogic.gdx.Preferences p = Gdx.app.getPreferences("lumina_editor3d");
			p.putBoolean("showOrientation", on);
			p.flush();
		} catch (Throwable ignored) {
		}
	}

	public static void setShowColliders(boolean on) {
		showColliders = on;
		try {
			com.badlogic.gdx.Preferences p = Gdx.app.getPreferences("lumina_editor3d");
			p.putBoolean("showColliders", on);
			p.flush();
		} catch (Throwable ignored) {
		}
	}

	/** Switches between editing the 3D world and the 2D layer (HUD / UI); a selected element of the other side is released. */
	public void setEdit2D(boolean on) {
		if (edit2D == on) return;
		edit2D = on;
		if (on) pinchScale = false;
		colliderEdit = false;
		Actor sel = editor.getSelectedActor();
		if (sel != null && ((sel instanceof Editor3DItem) == on)) editor.deselect3D();
	}

	/** Turns the collider editor on / off for the selected element; false when it has no collider. */
	public boolean toggleColliderEdit() {
		Editor3DItem it = selected3D();
		if (colliderEdit || it == null || !hasCollider(it)) {
			colliderEdit = false;
			return false;
		}
		colliderEdit = true;
		colliderTarget = it;
		return true;
	}

	public static boolean hasCollider(Editor3DItem it) {
		return it != null && it.obj != null && it.obj.getDef() != null && it.obj.getDef().Body != null
				&& !"NONE".equalsIgnoreCase(it.obj.getDef().Body) && it.obj.getDef().Mesh != null && !"EMPTY".equalsIgnoreCase(it.obj.getDef().Mesh);
	}

	public void configure(PropertySet<String, Object> config) {
		try {
			com.lumina.engine.runtime.Utils.PropertySet<String, Object> p = new com.lumina.engine.runtime.Utils.PropertySet<String, Object>();
			if (config != null) p.putAll(config);
			world.configure(p);
		} catch (Throwable t) {
			Gdx.app.error("Nebulon-3D", "editor config: " + t);
		}
	}

	public void updateCamera() {
		pitch = MathUtils.clamp(pitch, -89, 89);
		distance = MathUtils.clamp(distance, 0.5f, 600f);
		float cp = MathUtils.cosDeg(pitch), sp = MathUtils.sinDeg(pitch);
		Vector3 pos = new Vector3(target.x + MathUtils.sinDeg(yaw) * cp * distance, target.y - sp * distance, target.z + MathUtils.cosDeg(yaw) * cp * distance);
		int vw = Math.max(1, Gdx.graphics.getWidth()), vh = Math.max(1, Gdx.graphics.getHeight());
		if (orthographic) {
			orthoCam.position.set(pos);
			orthoCam.up.set(Vector3.Y);
			orthoCam.lookAt(target);
			orthoCam.viewportWidth = vw;
			orthoCam.viewportHeight = vh;
			float worldHeight = 2f * distance * (float) Math.tan(Math.toRadians(30));
			orthoCam.zoom = worldHeight / vh;
			orthoCam.near = 0.05f;
			orthoCam.far = Math.max(200f, distance * 20f);
			orthoCam.update();
			cam = orthoCam;
		} else {
			perspectiveCam.position.set(pos);
			perspectiveCam.up.set(Vector3.Y);
			perspectiveCam.lookAt(target);
			perspectiveCam.viewportWidth = vw;
			perspectiveCam.viewportHeight = vh;
			perspectiveCam.far = Math.max(200f, distance * 20f);
			// a farther near plane = much finer depth: close surfaces (a road on the grass) no longer flicker
			perspectiveCam.near = MathUtils.clamp(distance * 0.02f, 0.05f, 0.6f);
			perspectiveCam.update();
			cam = perspectiveCam;
		}
	}

	public void setOrthographic(boolean on) {
		if (orthographic == on) return;
		orthographic = on;
		updateCamera();
	}

	// ------------------------------------------------------------------ views

	public void viewTop() {
		pitch = -89;
		yaw = 0;
		updateCamera();
	}

	public void viewFront() {
		pitch = -5;
		yaw = 0;
		updateCamera();
	}

	/** 2.5D: straight-on front view (no perspective tilt). */
	public void viewFrontFlat() {
		pitch = 0;
		yaw = 0;
		updateCamera();
	}

	public void viewSide() {
		pitch = -5;
		yaw = 90;
		updateCamera();
	}

	public void viewPerspective() {
		pitch = -28;
		yaw = 35;
		updateCamera();
	}

	public void focusSelected() {
		Editor3DItem it = selected3D();
		if (it == null) {
			target.set(0, 0.5f, 0);
		} else if (it.obj != null) {
			it.obj.center(target);
			distance = Math.max(3f, it.obj.getSizeX() + it.obj.getSizeY() + it.obj.getSizeZ()) * 1.6f;
		} else target.set(it.px(), it.py(), it.pz());
		updateCamera();
	}

	public Editor3DItem selected3D() {
		Actor a = editor.getSelectedActor();
		return a instanceof Editor3DItem ? (Editor3DItem) a : null;
	}

	// ------------------------------------------------------------------ draw

	private final Vector3 tmp = new Vector3(), tmp2 = new Vector3(), tmp3 = new Vector3();

	public void render() {
		float dt = Math.min(0.05f, Gdx.graphics.getDeltaTime());
		updateCamera();
		Object[] gameQuality = Quality3D.snapshot();
		Quality3D.setLevel(editorQuality, false);
		Quality3D.renderScale = 1f;
		for (Actor a : editor.getActors()) {
			if (a instanceof Editor3DItem) {
				Editor3DItem it = (Editor3DItem) a;
				if (it.obj != null) it.obj.selected = (a == editor.getSelectedActor());
			}
		}
		world.camera = cam;
		world.update(dt, false);
		world.render(cam, Gdx.graphics.getWidth(), Gdx.graphics.getHeight(), true);
		Quality3D.restore(gameQuality);
		Gdx.gl.glEnable(GL20.GL_DEPTH_TEST);
		Gdx.gl.glEnable(GL20.GL_BLEND);
		Gdx.gl.glBlendFunc(GL20.GL_SRC_ALPHA, GL20.GL_ONE_MINUS_SRC_ALPHA);
		shapes.setProjectionMatrix(cam.combined);
		if (showGrid) drawGrid();
		drawIcons();
		drawSelectionBounds();
		Gdx.gl.glDisable(GL20.GL_DEPTH_TEST);
		Editor3DItem sel = selected3D();
		if (colliderEdit && (sel == null || sel != colliderTarget || !hasCollider(sel))) colliderEdit = false;
		if ((showColliders || colliderEdit) && hasCollider(sel)) drawCollider(sel);
		if (colliderEdit) drawColliderHandles(sel);
		else drawGizmo();
		if (showOrientation) drawOrientationGizmo();
		drawSelectionBox();
		Gdx.gl.glEnable(GL20.GL_BLEND);
	}

	// ------------------------------------------------------------------ collider

	private static final Color COLLIDER = new Color(0.3f, 1f, 0.55f, 0.95f);
	private static final Color HANDLE_FILL = new Color(1f, 0.6f, 0.1f, 1f);
	private final Vector3 cHalf = new Vector3(), cCenter = new Vector3(), cw = new Vector3(), cw2 = new Vector3();

	/** Local collider point (meters, rotated with the element) to world. */
	private Vector3 cwp(Editor3DItem it, float x, float y, float z, Vector3 out) {
		return out.set(x, y, z).mul(it.obj.rotation).add(it.obj.position);
	}

	private void cline(Editor3DItem it, float x1, float y1, float z1, float x2, float y2, float z2) {
		shapes.line(cwp(it, x1, y1, z1, cw), cwp(it, x2, y2, z2, cw2));
	}

	/** Ring around the local Y axis (axis 1), X axis (0) or Z axis (2). */
	private void cring(Editor3DItem it, float cx, float cy, float cz, float r, int axis, float from, float to) {
		int seg = 28;
		float px = 0, py = 0, pz = 0;
		for (int i = 0; i <= seg; i++) {
			float a = from + (to - from) * i / seg;
			float u = MathUtils.cos(a) * r, v = MathUtils.sin(a) * r;
			float x = cx, y = cy, z = cz;
			if (axis == 1) { x += u; z += v; } else if (axis == 0) { y += v; z += u; } else { x += u; y += v; }
			if (i > 0) cline(it, px, py, pz, x, y, z);
			px = x; py = y; pz = z;
		}
	}

	private void drawCollider(Editor3DItem it) {
		it.obj.colliderBox(cHalf, cCenter);
		String k = it.obj.colliderKind();
		float hx = cHalf.x, hy = cHalf.y, hz = cHalf.z, cx = cCenter.x, cy = cCenter.y, cz = cCenter.z;
		Gdx.gl.glLineWidth(2.5f);
		shapes.begin(ShapeRenderer.ShapeType.Line);
		shapes.setColor(COLLIDER);
		if ("SPHERE".equals(k)) {
			float r = Math.max(hx, Math.max(hy, hz));
			cring(it, cx, cy, cz, r, 0, 0, MathUtils.PI2);
			cring(it, cx, cy, cz, r, 1, 0, MathUtils.PI2);
			cring(it, cx, cy, cz, r, 2, 0, MathUtils.PI2);
		} else if ("CAPSULE".equals(k) || "CYLINDER".equals(k) || "CONE".equals(k)) {
			float r = "CYLINDER".equals(k) ? hx : Math.max(hx, hz);
			float h = "CAPSULE".equals(k) ? Math.max(0.005f, hy - r) : hy;
			if ("CONE".equals(k)) {
				cring(it, cx, cy - h, cz, r, 1, 0, MathUtils.PI2);
				cline(it, cx + r, cy - h, cz, cx, cy + h, cz);
				cline(it, cx - r, cy - h, cz, cx, cy + h, cz);
				cline(it, cx, cy - h, cz + r, cx, cy + h, cz);
				cline(it, cx, cy - h, cz - r, cx, cy + h, cz);
			} else {
				cring(it, cx, cy - h, cz, r, 1, 0, MathUtils.PI2);
				cring(it, cx, cy + h, cz, r, 1, 0, MathUtils.PI2);
				cline(it, cx + r, cy - h, cz, cx + r, cy + h, cz);
				cline(it, cx - r, cy - h, cz, cx - r, cy + h, cz);
				cline(it, cx, cy - h, cz + r, cx, cy + h, cz + r);
				cline(it, cx, cy - h, cz - r, cx, cy + h, cz - r);
				if ("CAPSULE".equals(k)) {
					cring(it, cx, cy + h, cz, r, 2, 0, MathUtils.PI);
					cring(it, cx, cy - h, cz, r, 2, MathUtils.PI, MathUtils.PI2);
					cring(it, cx, cy + h, cz, r, 0, 0, MathUtils.PI);
					cring(it, cx, cy - h, cz, r, 0, MathUtils.PI, MathUtils.PI2);
				}
			}
		} else {
			// BOX, and the bounds of MESH / CONVEX colliders (they follow the model)
			if (!"BOX".equals(k)) shapes.setColor(COLLIDER.r, COLLIDER.g, COLLIDER.b, 0.55f);
			for (int sy = -1; sy <= 1; sy += 2) {
				cline(it, cx - hx, cy + sy * hy, cz - hz, cx + hx, cy + sy * hy, cz - hz);
				cline(it, cx + hx, cy + sy * hy, cz - hz, cx + hx, cy + sy * hy, cz + hz);
				cline(it, cx + hx, cy + sy * hy, cz + hz, cx - hx, cy + sy * hy, cz + hz);
				cline(it, cx - hx, cy + sy * hy, cz + hz, cx - hx, cy + sy * hy, cz - hz);
			}
			cline(it, cx - hx, cy - hy, cz - hz, cx - hx, cy + hy, cz - hz);
			cline(it, cx + hx, cy - hy, cz - hz, cx + hx, cy + hy, cz - hz);
			cline(it, cx + hx, cy - hy, cz + hz, cx + hx, cy + hy, cz + hz);
			cline(it, cx - hx, cy - hy, cz + hz, cx - hx, cy + hy, cz + hz);
		}
		shapes.end();
		Gdx.gl.glLineWidth(1f);
	}

	/** Handle i (0..5 = +X -X +Y -Y +Z -Z) of the collider, local point. */
	private boolean handleLocal(Editor3DItem it, int i, Vector3 out) {
		it.obj.colliderBox(cHalf, cCenter);
		String k = it.obj.colliderKind();
		float hx = cHalf.x, hy = cHalf.y, hz = cHalf.z;
		if ("SPHERE".equals(k)) hx = hy = hz = Math.max(hx, Math.max(hy, hz));
		else if ("CYLINDER".equals(k)) hz = hx;
		else if ("CAPSULE".equals(k) || "CONE".equals(k)) hx = hz = Math.max(hx, hz);
		int axis = i / 2;
		float sign = i % 2 == 0 ? 1 : -1;
		out.set(cCenter);
		if (axis == 0) out.x += sign * hx;
		else if (axis == 1) out.y += sign * hy;
		else out.z += sign * hz;
		return true;
	}

	private int dragHandle = -1;
	private String[] startCollider;
	private float handleAccum;

	private float handleRadius() {
		return Math.max(16f, Gdx.graphics.getWidth() * 0.016f);
	}

	private void drawColliderHandles(Editor3DItem it) {
		screen.getProjectionMatrix().setToOrtho2D(0, 0, Gdx.graphics.getWidth(), Gdx.graphics.getHeight());
		float r = handleRadius();
		Vector3 p = new Vector3();
		for (int pass = 0; pass < 2; pass++) {
			screen.begin(ShapeRenderer.ShapeType.Filled);
			for (int i = 0; i < 6; i++) {
				handleLocal(it, i, p);
				cwp(it, p.x, p.y, p.z, p);
				cam.project(p);
				if (p.z < 0 || p.z > 1) continue;
				if (pass == 0) {
					// stroke: a white ring around the colored center
					screen.setColor(Color.WHITE);
					screen.circle(p.x, p.y, r + 4f, 24);
				} else {
					screen.setColor(dragHandle == i ? Color.YELLOW : (i / 2 == 0 ? AXIS_COLORS[0] : (i / 2 == 1 ? AXIS_COLORS[1] : AXIS_COLORS[2])));
					screen.circle(p.x, p.y, r, 24);
					screen.setColor(HANDLE_FILL);
					screen.circle(p.x, p.y, r * 0.45f, 16);
				}
			}
			screen.end();
		}
	}

	private int hitHandle(float x, float y) {
		Editor3DItem it = selected3D();
		if (!colliderEdit || it == null || !hasCollider(it)) return -1;
		Vector3 p = new Vector3();
		float best = handleRadius() * 1.9f;
		int hit = -1;
		float sy = Gdx.graphics.getHeight() - y;
		for (int i = 0; i < 6; i++) {
			handleLocal(it, i, p);
			cwp(it, p.x, p.y, p.z, p);
			cam.project(p);
			if (p.z < 0 || p.z > 1) continue;
			float d = Vector2.dst(p.x, p.y, x, sy);
			if (d < best) {
				best = d;
				hit = i;
			}
		}
		return hit;
	}

	private static final String[] COLLIDER_KEYS = {"Collider Scale X", "Collider Scale Y", "Collider Scale Z", "Collider Offset X", "Collider Offset Y", "Collider Offset Z"};

	private static String[] colliderState(PropertySet<String, Object> ps) {
		String[] r = new String[COLLIDER_KEYS.length * 2];
		for (int i = 0; i < COLLIDER_KEYS.length; i++) {
			r[i * 2] = COLLIDER_KEYS[i];
			r[i * 2 + 1] = ps.getString(COLLIDER_KEYS[i]);
		}
		return r;
	}

	/** Moves handle h of the collider by d meters outwards (keeps the opposite face where it is). */
	private void moveHandle(Editor3DItem it, int h, float d) {
		if (Math.abs(d) < 1e-5f) return;
		com.lumina.engine.ElementDefs.Object3DDef def = it.obj.getDef();
		PropertySet<String, Object> ps = it.getPropertySet();
		String k = it.obj.colliderKind();
		com.badlogic.gdx.math.collision.BoundingBox bb = it.obj.localBounds();
		Vector3 bcv = bb.getCenter(new Vector3());
		float[] size = {bb.getWidth(), bb.getHeight(), bb.getDepth()};
		float[] bc = {bcv.x, bcv.y, bcv.z};
		float[] sc = {Math.max(1e-4f, Math.abs(it.obj.scale.x)), Math.max(1e-4f, Math.abs(it.obj.scale.y)), Math.max(1e-4f, Math.abs(it.obj.scale.z))};
		float[] cs = {def.Collider_Scale_X, def.Collider_Scale_Y, def.Collider_Scale_Z};
		float[] off = {def.Collider_Offset_X, def.Collider_Offset_Y, def.Collider_Offset_Z};
		it.obj.colliderBox(cHalf, cCenter);
		float[] half = {cHalf.x, cHalf.y, cHalf.z};
		float[] cen = {cCenter.x, cCenter.y, cCenter.z};
		int axis = h / 2;
		float sign = h % 2 == 0 ? 1 : -1;
		boolean mesh = "MESH".equals(k) || "CONVEX".equals(k);
		boolean round = "SPHERE".equals(k) || (axis != 1 && ("CAPSULE".equals(k) || "CYLINDER".equals(k) || "CONE".equals(k)));
		if (round) {
			// radius: all axes of a sphere, X and Z of a capsule / cylinder / cone, centered
			float r = "SPHERE".equals(k) ? Math.max(half[0], Math.max(half[1], half[2])) : ("CYLINDER".equals(k) ? half[0] : Math.max(half[0], half[2]));
			float nr = Math.max(0.01f, r + d);
			float f = nr / Math.max(1e-4f, r);
			for (int a = 0; a < 3; a++) {
				if (!"SPHERE".equals(k) && a == 1) continue;
				cs[a] = Math.max(0.001f, cs[a] * f);
			}
		} else if (mesh) {
			float nh = Math.max(0.005f, half[axis] + d);
			cs[axis] = Math.max(0.001f, cs[axis] * nh / Math.max(1e-4f, half[axis]));
		} else {
			float nh = Math.max(0.005f, half[axis] + d * 0.5f);
			cen[axis] += sign * (nh - half[axis]);
			cs[axis] = Math.max(0.001f, 2f * nh / Math.max(1e-4f, size[axis] * sc[axis]));
		}
		if (!mesh) for (int a = 0; a < 3; a++) off[a] = cen[a] - bc[a] * sc[a] * cs[a];
		for (int a = 0; a < 3; a++) {
			ps.put(COLLIDER_KEYS[a], String.valueOf(MathUtils.round(cs[a] * 1000f) / 1000f));
			ps.put(COLLIDER_KEYS[a + 3], String.valueOf(MathUtils.round(off[a] * 1000f) / 1000f));
		}
		it.update();
	}

	private void dragHandleBy(float dx, float dy) {
		Editor3DItem it = selected3D();
		if (it == null) return;
		Vector3 a = new Vector3(), b = new Vector3();
		handleLocal(it, dragHandle, a);
		b.set(a);
		int axis = dragHandle / 2;
		float sign = dragHandle % 2 == 0 ? 1 : -1;
		if (axis == 0) b.x += sign; else if (axis == 1) b.y += sign; else b.z += sign;
		cwp(it, a.x, a.y, a.z, a);
		cwp(it, b.x, b.y, b.z, b);
		Vector2 sa = toScreen(a, new Vector2()), sb = toScreen(b, new Vector2());
		Vector2 dir = new Vector2(sb).sub(sa);
		float pxPerMeter = Math.max(2f, dir.len());
		dir.nor();
		float meters = (dx * dir.x + dy * dir.y) / pxPerMeter;
		if (snap) {
			handleAccum += meters;
			float q = MathUtils.round(handleAccum * 10f) / 10f;
			if (q == 0) return;
			handleAccum -= q;
			meters = q;
		}
		moveHandle(it, dragHandle, meters);
	}

	private void endHandleDrag() {
		Editor3DItem it = selected3D();
		if (it != null && startCollider != null) {
			try {
				EditorAction a = EditorAction.propertiesChanged(editor, it.getName(), "collider", colliderState(it.getPropertySet()), startCollider);
				if (a != null) a.updateEditorProperties().updateItemProperties();
			} catch (Throwable ignored) {
			}
			editor.getSaveState();
			editor.afterEdit3D();
		}
		startCollider = null;
		dragHandle = -1;
	}

	private SpriteBatch axisBatch;
	private BitmapFont axisFont;
	private final GlyphLayout axisLayout = new GlyphLayout();
	/** Axis under the finger on the orientation gizmo; -1 none, -2 the ball. */
	private int gizmoTouchAxis = -1;

	private float gizmoRadius() {
		int w = Gdx.graphics.getWidth(), h = Gdx.graphics.getHeight();
		return Math.max(24f, Math.min(w, h) * 0.045f);
	}

	private float gizmoMargin() {
		return Math.max(16f, 14f * Math.max(1f, Gdx.graphics.getDensity()));
	}

	private float gizmoCx(float r) {
		int w = Gdx.graphics.getWidth();
		float margin = gizmoMargin();
		return Math.max(r + margin, w - r - margin - Math.max(0f, gizmoRightInset));
	}

	private float gizmoCy(float r) {
		int h = Gdx.graphics.getHeight();
		return h - r - Math.max(80f, 64f * Math.max(1f, Gdx.graphics.getDensity()));
	}

	/**  ball: coloured circles are clickable and snap the camera to that axis. */
	private void drawOrientationGizmo() {
		int w = Gdx.graphics.getWidth(), h = Gdx.graphics.getHeight();
		float r = gizmoRadius();
		float cx = gizmoCx(r), cy = gizmoCy(r);
		Vector3 right = new Vector3(cam.direction).crs(cam.up).nor();
		Vector3 up = new Vector3(right).crs(cam.direction).nor();
		Vector3[] world = {Vector3.X, Vector3.Y, Vector3.Z};
		String[] names = {"X", "Y", "Z"};
		float len = r * 0.78f;
		float posR = Math.max(6f, r * 0.20f), negR = Math.max(4f, r * 0.14f);
		screen.getProjectionMatrix().setToOrtho2D(0, 0, w, h);
		Gdx.gl.glEnable(GL20.GL_BLEND);
		Gdx.gl.glBlendFunc(GL20.GL_SRC_ALPHA, GL20.GL_ONE_MINUS_SRC_ALPHA);
		screen.begin(ShapeRenderer.ShapeType.Line);
		screen.setColor(1f, 1f, 1f, 0.12f);
		screen.circle(cx, cy, r, 40);
		for (int i = 0; i < 3; i++) {
			screen.setColor(AXIS_COLORS[i]);
			screen.line(cx, cy, cx + world[i].dot(right) * len, cy + world[i].dot(up) * len);
		}
		screen.end();
		screen.begin(ShapeRenderer.ShapeType.Filled);
		for (int i = 0; i < 3; i++) {
			screen.setColor(AXIS_COLORS[i].r, AXIS_COLORS[i].g, AXIS_COLORS[i].b, 0.28f);
			screen.circle(cx - world[i].dot(right) * len, cy - world[i].dot(up) * len, negR, 16);
		}
		for (int i = 0; i < 3; i++) {
			screen.setColor(AXIS_COLORS[i]);
			screen.circle(cx + world[i].dot(right) * len, cy + world[i].dot(up) * len, posR, 20);
		}
		screen.setColor(0.12f, 0.13f, 0.16f, 0.92f);
		screen.circle(cx, cy, Math.max(3f, r * 0.08f), 16);
		screen.end();
		if (axisBatch == null) {
			try {
				axisBatch = new SpriteBatch();
				axisFont = com.lumina.engine.runtime.Utils.Utils.defaultFont();
			} catch (Throwable ignored) {
			}
		}
		if (axisBatch != null && axisFont != null) {
			BitmapFont.BitmapFontData fd = axisFont.getData();
			float oldScaleX = fd.scaleX, oldScaleY = fd.scaleY;
			Color oldColor = new Color(axisFont.getColor());
			try {
				fd.setScale(com.lumina.engine.runtime.Utils.Utils.legacyFontScale(axisFont, Math.max(0.7f, Math.min(1.3f, r / 30f))));
				axisFont.setColor(0.07f, 0.08f, 0.10f, 0.92f);
				axisBatch.setProjectionMatrix(screen.getProjectionMatrix());
				axisBatch.begin();
				try {
					for (int i = 0; i < 3; i++) {
						float lx = cx + world[i].dot(right) * len;
						float ly = cy + world[i].dot(up) * len;
						axisLayout.setText(axisFont, names[i]);
						axisFont.draw(axisBatch, names[i], lx - axisLayout.width * 0.5f, ly + axisLayout.height * 0.5f);
					}
				} finally {
					axisBatch.end();
				}
			} finally {
				fd.setScale(oldScaleX, oldScaleY);
				axisFont.setColor(oldColor);
			}
		}
	}

	private int hitOrientationGizmo(float x, float y) {
		int w = Gdx.graphics.getWidth(), h = Gdx.graphics.getHeight();
		float d = Math.max(1f, Gdx.graphics.getDensity());
		float r = gizmoRadius();
		float cx = gizmoCx(r), cy = gizmoCy(r);
		float gx = x, gy = h - y;
		float dist = Vector2.dst(gx, gy, cx, cy);
		if (dist > r * 1.25f) return -1;
		Vector3 right = new Vector3(cam.direction).crs(cam.up).nor();
		Vector3 up = new Vector3(right).crs(cam.direction).nor();
		Vector3[] world = {Vector3.X, Vector3.Y, Vector3.Z};
		float len = r * 0.78f;
		float hit = Math.max(12f * d, r * 0.26f);
		int best = -1;
		float bestD = hit;
		for (int i = 0; i < 3; i++) {
			for (int sign = 1; sign >= -1; sign -= 2) {
				float ex = cx + sign * world[i].dot(right) * len;
				float ey = cy + sign * world[i].dot(up) * len;
				float dd = Vector2.dst(gx, gy, ex, ey);
				if (dd < bestD) {
					bestD = dd;
					best = i * 2 + (sign < 0 ? 1 : 0);
				}
			}
		}
		return best >= 0 ? best : -2;
	}

	/** Snap the orbit camera to look along an axis: 0 +X, 1 -X, 2 +Y, ... */
	private void setOrientationView(int id) {
		int axis = id / 2;
		boolean positive = id % 2 == 0;
		if (axis == 0) {
			yaw = positive ? 90 : -90;
			pitch = 0;
		} else if (axis == 1) {
			yaw = 0;
			pitch = positive ? -89 : 89;
		} else {
			yaw = positive ? 0 : 180;
			pitch = 0;
		}
		updateCamera();
	}

	/** Thin neon wireframe box around the selected 3D element (replaces the old white inverted-hull outline). */
	private static final Color SELECTION_LINE = new Color(0.26f, 0.90f, 0.63f, 0.9f);
	private final Vector3[] selCorners = {new Vector3(), new Vector3(), new Vector3(), new Vector3(), new Vector3(), new Vector3(), new Vector3(), new Vector3()};

	private void drawSelectionBounds() {
		Editor3DItem it = selected3D();
		if (it == null || it.obj == null || it.obj.instance == null || it.obj.transform == null) return;
		com.badlogic.gdx.math.collision.BoundingBox bb = it.obj.localBounds();
		if (bb == null || !bb.isValid()) return;
		float cx = (bb.min.x + bb.max.x) * 0.5f, cy = (bb.min.y + bb.max.y) * 0.5f, cz = (bb.min.z + bb.max.z) * 0.5f;
		float hx = (bb.max.x - bb.min.x) * 0.5f * 1.003f, hy = (bb.max.y - bb.min.y) * 0.5f * 1.003f, hz = (bb.max.z - bb.min.z) * 0.5f * 1.003f;
		int i = 0;
		for (int x = 0; x < 2; x++) {
			for (int y = 0; y < 2; y++) {
				for (int z = 0; z < 2; z++) {
					selCorners[i++].set(cx + (x == 0 ? -hx : hx), cy + (y == 0 ? -hy : hy), cz + (z == 0 ? -hz : hz))
						.mul(it.obj.transform);
				}
			}
		}
		Gdx.gl.glLineWidth(2f);
		shapes.begin(ShapeRenderer.ShapeType.Line);
		shapes.setColor(SELECTION_LINE);
		// 12 edges: pairs of corners that differ in exactly one coordinate
		for (int a = 0; a < 8; a++) {
			for (int b = a + 1; b < 8; b++) {
				int diff = a ^ b;
				if (diff == 1 || diff == 2 || diff == 4) shapes.line(selCorners[a], selCorners[b]);
			}
		}
		shapes.end();
		Gdx.gl.glLineWidth(1f);
	}

	private void drawSelectionBox() {
		if (!boxDragging) return;
		int w = Gdx.graphics.getWidth(), h = Gdx.graphics.getHeight();
		float x1 = Math.min(boxDownX, boxX), x2 = Math.max(boxDownX, boxX);
		float y1 = Math.min(boxDownY, boxY), y2 = Math.max(boxDownY, boxY);
		screen.getProjectionMatrix().setToOrtho2D(0, 0, w, h);
		Gdx.gl.glEnable(GL20.GL_BLEND);
		screen.begin(ShapeRenderer.ShapeType.Line);
		screen.setColor(0.36f, 0.65f, 1f, 0.95f);
		screen.rect(x1, h - y2, Math.max(1f, x2 - x1), Math.max(1f, y2 - y1));
		screen.end();
	}

	private void drawGrid() {
		float step = distance > 60 ? 10 : (distance > 25 ? 2 : 1);
		int n = 40;
		float cx = MathUtils.round(target.x / step) * step, cz = MathUtils.round(target.z / step) * step;
		// a little above y = 0 and without depth writes: the lines no longer fight with a ground / road at 0
		float gy = Math.min(0.05f, 0.0015f * distance);
		shapes.translate(0, gy, 0);
		Gdx.gl.glDepthMask(false);
		shapes.begin(ShapeRenderer.ShapeType.Line);
		for (int i = -n; i <= n; i++) {
			float a = i % 5 == 0 ? 0.5f : 0.24f;
			shapes.setColor(0.82f, 0.85f, 0.92f, a);
			shapes.line(cx + i * step, 0, cz - n * step, cx + i * step, 0, cz + n * step);
			shapes.line(cx - n * step, 0, cz + i * step, cx + n * step, 0, cz + i * step);
		}
		shapes.setColor(0.95f, 0.3f, 0.3f, 0.8f);
		shapes.line(cx - n * step, 0, 0, cx + n * step, 0, 0);
		shapes.setColor(0.3f, 0.5f, 0.95f, 0.8f);
		shapes.line(0, 0, cz - n * step, 0, 0, cz + n * step);
		shapes.end();
		shapes.translate(0, -gy, 0);
		Gdx.gl.glDepthMask(true);
	}

	private void drawIcons() {
		shapes.begin(ShapeRenderer.ShapeType.Line);
		for (Actor a : editor.getActors()) {
			if (!(a instanceof Editor3DItem)) continue;
			Editor3DItem it = (Editor3DItem) a;
			boolean sel = a == editor.getSelectedActor();
			float s = iconSize(it.px(), it.py(), it.pz());
			if (it.light != null) {
				Color c = it.light.color;
				shapes.setColor(sel ? Color.WHITE : c);
				Vector3 p = it.light.position;
				shapes.box(p.x - s * 0.5f, p.y - s * 0.5f, p.z + s * 0.5f, s, s, s);
				if (!"POINT".equals(it.light.type)) {
					tmp.set(it.light.direction).scl(s * 4f).add(p);
					shapes.line(p, tmp);
				} else {
					shapes.circle(p.x, p.y, s, 12);
				}
			} else if (it.camera != null) {
				shapes.setColor(sel ? Color.WHITE : new Color(1f, 0.75f, 0.2f, 1f));
				it.camera.resize(16, 9);
				it.camera.cam.position.set(it.camera.position);
				com.badlogic.gdx.math.Quaternion qq = new com.badlogic.gdx.math.Quaternion().setEulerAngles(it.camera.yaw, it.camera.pitch, it.camera.roll);
				it.camera.cam.direction.set(0, 0, -1).mul(qq);
				it.camera.cam.up.set(0, 1, 0).mul(qq);
				float far = it.camera.cam.far;
				it.camera.cam.far = s * 6f;
				it.camera.cam.update();
				Vector3[] pts = it.camera.cam.frustum.planePoints;
				Vector3 o = it.camera.position;
				for (int i = 4; i < 8; i++) shapes.line(o, pts[i]);
				shapes.line(pts[4], pts[5]);
				shapes.line(pts[5], pts[6]);
				shapes.line(pts[6], pts[7]);
				shapes.line(pts[7], pts[4]);
				it.camera.cam.far = far;
			} else if (it.obj != null && it.obj.instance == null) {
				// EMPTY: a small cross
				shapes.setColor(sel ? Color.WHITE : Color.LIGHT_GRAY);
				Vector3 p = it.obj.position;
				shapes.line(p.x - s, p.y, p.z, p.x + s, p.y, p.z);
				shapes.line(p.x, p.y - s, p.z, p.x, p.y + s, p.z);
				shapes.line(p.x, p.y, p.z - s, p.x, p.y, p.z + s);
			}
		}
		shapes.end();
	}

	private float iconSize(float x, float y, float z) {
		return Math.max(0.05f, cam.position.dst(x, y, z) * 0.035f);
	}

	// ------------------------------------------------------------------ gizmo

	/** MOVE, SCALE, ROTATE or NONE (from the editor's touch mode). */
	private String mode() {
		String m = editor.getTouchModeName();
		return m == null ? "MOVE" : m;
	}

	private final Vector3 origin = new Vector3();
	private final Vector3[] axes = {new Vector3(), new Vector3(), new Vector3()};
	/** Plane handles: 4 = XY, 5 = XZ, 6 = YZ. */
	private static final int[][] PLANE_AXES = {{0, 1}, {0, 2}, {1, 2}};
	private static final Color[] AXIS_COLORS = {new Color(0.95f, 0.3f, 0.3f, 1), new Color(0.35f, 0.85f, 0.35f, 1), new Color(0.3f, 0.55f, 1f, 1)};
	private float gizmoLen;

	private boolean gizmoFrame() {
		Editor3DItem it = selected3D();
		if (it == null || "GRID".equals(mode())) return false;
		origin.set(it.px(), it.py(), it.pz());
		if (it.obj != null && it.obj.instance != null) it.obj.center(origin);
		gizmoLen = cam.position.dst(origin) * 0.18f;
		boolean local = (localAxes || "SCALE".equals(mode())) && it.obj != null;
		axes[0].set(1, 0, 0);
		axes[1].set(0, 1, 0);
		axes[2].set(0, 0, 1);
		if (local) for (Vector3 a : axes) a.mul(it.obj.rotation);
		return true;
	}

	private void drawGizmo() {
		if (!gizmoFrame()) return;
		String m = mode();
		Gdx.gl.glLineWidth(4f);
		shapes.begin(ShapeRenderer.ShapeType.Line);
		for (int i = 0; i < 3; i++) {
			Color c = dragAxis == i ? Color.YELLOW : AXIS_COLORS[i];
			shapes.setColor(c);
			if ("ROTATE".equals(m)) {
				ring(origin, axes[i], gizmoLen * 0.9f, 40);
			} else {
				tmp.set(axes[i]).scl(gizmoLen).add(origin);
				shapes.line(origin, tmp);
				float h = gizmoLen * 0.08f;
				if ("SCALE".equals(m)) shapes.box(tmp.x - h, tmp.y - h, tmp.z + h, h * 2, h * 2, h * 2);
				else {
					// arrow head
					Vector3 side = tmp2.set(axes[i]).crs(Math.abs(axes[i].y) > 0.9f ? Vector3.X : Vector3.Y).nor().scl(h);
					tmp3.set(axes[i]).scl(-h * 2.2f).add(tmp);
					shapes.line(tmp, tmp3.cpy().add(side));
					shapes.line(tmp, tmp3.cpy().sub(side));
				}
			}
		}
		if ("MOVE".equals(m)) {
			for (int pi = 0; pi < 3; pi++) {
				int a = PLANE_AXES[pi][0], b = PLANE_AXES[pi][1];
				Color base = AXIS_COLORS[3 - a - b];
				if (dragAxis == 4 + pi) shapes.setColor(Color.YELLOW);
				else shapes.setColor(base.r, base.g, base.b, 0.42f);
				Vector3 c = planeCenter(pi, new Vector3());
				Vector3 sa = new Vector3(axes[a]).scl(gizmoLen * 0.10f);
				Vector3 sb = new Vector3(axes[b]).scl(gizmoLen * 0.10f);
				Vector3 p0 = new Vector3(c).add(sa).add(sb);
				Vector3 p1 = new Vector3(c).add(sa).sub(sb);
				Vector3 p2 = new Vector3(c).sub(sa).sub(sb);
				Vector3 p3 = new Vector3(c).sub(sa).add(sb);
				shapes.line(p0, p1);
				shapes.line(p1, p2);
				shapes.line(p2, p3);
				shapes.line(p3, p0);
			}
		}
		if (!"ROTATE".equals(m)) {
			shapes.setColor(dragAxis == 3 ? Color.YELLOW : Color.WHITE);
			float h = gizmoLen * 0.1f;
			shapes.box(origin.x - h, origin.y - h, origin.z + h, h * 2, h * 2, h * 2);
		}
		shapes.end();
		Gdx.gl.glLineWidth(1f);
	}

	private Vector3 planeCenter(int pi, Vector3 out) {
		int a = PLANE_AXES[pi][0], b = PLANE_AXES[pi][1];
		return out.set(origin).mulAdd(axes[a], gizmoLen * 0.34f).mulAdd(axes[b], gizmoLen * 0.34f);
	}

	private void ring(Vector3 c, Vector3 axis, float r, int seg) {
		Vector3 u = new Vector3(axis).crs(Math.abs(axis.y) > 0.9f ? Vector3.X : Vector3.Y).nor();
		Vector3 v = new Vector3(axis).crs(u).nor();
		Vector3 prev = null;
		for (int i = 0; i <= seg; i++) {
			float a = (float) i / seg * MathUtils.PI2;
			Vector3 p = new Vector3(u).scl(MathUtils.cos(a) * r).add(new Vector3(v).scl(MathUtils.sin(a) * r)).add(c);
			if (prev != null) shapes.line(prev, p);
			prev = p;
		}
	}

	// ------------------------------------------------------------------ touch

	private int dragAxis = -1; // 0..2 axis, 3 = center (free), -1 none
	private boolean orbiting, panning, moved;
	private float lastX, lastY, downX, downY, pinchDist = -1;
	private final Vector2 lastF0 = new Vector2(), lastF1 = new Vector2();
	private float pinchStartDist = -1, pinchStartZoom = 1;
	private boolean scalingPinch;
	private float scalingPinchDist = -1;
	private long lastTap;
	private boolean boxDragging;
	private float boxDownX, boxDownY, boxX, boxY;
	private String[] startTransform;
	private ArrayList<String[]> startDescendants;
	private final Vector3 dragStartWorld = new Vector3(), startPos = new Vector3(), startScale = new Vector3(), startRot = new Vector3();
	private float accum;

	private Ray pickRay(float x, float y) {
		if (cam instanceof PerspectiveCamera) return ((PerspectiveCamera) cam).getPickRay(x, y);
		Vector3 near = new Vector3(x, y, 0);
		Vector3 far = new Vector3(x, y, 1);
		cam.unproject(near);
		cam.unproject(far);
		return new Ray(near, far.sub(near).nor());
	}

	private Vector2 toScreen(Vector3 world, Vector2 out) {
		Vector3 p = tmp3.set(world);
		cam.project(p);
		return out.set(p.x, Gdx.graphics.getHeight() - p.y);
	}

	/** Distance (pixels) from point p to segment ab. */
	private static float segDist(Vector2 p, Vector2 a, Vector2 b) {
		return Intersector.distanceSegmentPoint(a, b, p);
	}

	private int hitGizmo(float x, float y) {
		if (!gizmoFrame()) return -1;
		String m = mode();
		Vector2 p = new Vector2(x, y), o = toScreen(origin, new Vector2());
		float tol = Math.max(28f, Gdx.graphics.getWidth() * 0.025f);
		if (!"ROTATE".equals(m) && p.dst(o) < tol * 1.1f) return 3;
		if ("MOVE".equals(m)) {
			for (int pi = 0; pi < 3; pi++) {
				if (toScreen(planeCenter(pi, new Vector3()), new Vector2()).dst(p) < tol * 0.85f) return 4 + pi;
			}
		}
		int best = -1;
		float bestD = tol;
		for (int i = 0; i < 3; i++) {
			if ("ROTATE".equals(m)) {
				// sample the ring
				Vector3 u = new Vector3(axes[i]).crs(Math.abs(axes[i].y) > 0.9f ? Vector3.X : Vector3.Y).nor();
				Vector3 v = new Vector3(axes[i]).crs(u).nor();
				for (int k = 0; k < 32; k++) {
					float a = (float) k / 32 * MathUtils.PI2;
					Vector3 w = new Vector3(u).scl(MathUtils.cos(a) * gizmoLen * 0.9f).add(new Vector3(v).scl(MathUtils.sin(a) * gizmoLen * 0.9f)).add(origin);
					float d = toScreen(w, new Vector2()).dst(p);
					if (d < bestD) {
						bestD = d;
						best = i;
					}
				}
			} else {
				Vector2 e = toScreen(new Vector3(axes[i]).scl(gizmoLen).add(origin), new Vector2());
				float d = segDist(p, o, e);
				if (d < bestD) {
					bestD = d;
					best = i;
				}
			}
		}
		return best;
	}

	public boolean touchDown(int x, int y, int pointer) {
		moved = false;
		if (pointer == 1) {
			if (pinchScale && "SCALE".equals(mode()) && selected3D() != null && !colliderEdit && !boxDragging && !editor.isLocked3D()) {
				// two fingers scale the selected element uniformly
				gizmoTouchAxis = -1;
				if (dragAxis >= 0) cancelDrag();
				if (dragHandle >= 0) endHandleDrag();
				dragAxis = -1;
				orbiting = false;
				panning = false;
				scalingPinch = true;
				scalingPinchDist = Math.max(1f, Vector2.dst(Gdx.input.getX(0), Gdx.input.getY(0), Gdx.input.getX(1), Gdx.input.getY(1)));
				Editor3DItem it = selected3D();
				PropertySet<String, Object> ps = it.getPropertySet();
				startTransform = transform(ps);
				startDescendants = Editor3DItem.snapshot3DDescendants(editor, it.getName(), null);
				startScale.set(ps.getFloat("Scale X"), ps.getFloat("Scale Y"), ps.getFloat("Scale Z"));
				return true;
			}
			// second finger: pan + pinch, cancel a gizmo drag
			gizmoTouchAxis = -1;
			cancelDrag();
			if (dragHandle >= 0) endHandleDrag();
			orbiting = false;
			panning = true;
			// a new two-finger gesture starts from the zoom the camera has NOW
			pinchDist = Vector2.dst(Gdx.input.getX(0), Gdx.input.getY(0), Gdx.input.getX(1), Gdx.input.getY(1));
			pinchStartDist = pinchDist;
			pinchStartZoom = distance;
			lastF0.set(Gdx.input.getX(0), Gdx.input.getY(0));
			lastF1.set(Gdx.input.getX(1), Gdx.input.getY(1));
			return true;
		}
		if (pointer > 1) return true;
		gizmoTouchAxis = -1;
		lastX = downX = x;
		lastY = downY = y;
		if (showOrientation) {
			int g = hitOrientationGizmo(x, y);
			if (g != -1) {
				gizmoTouchAxis = g;
				orbiting = true;
				return true;
			}
		}
		if (boxSelect && !editor.isLocked3D()) {
			boxDragging = true;
			boxDownX = boxX = x;
			boxDownY = boxY = y;
			return true;
		}
		dragHandle = editor.isLocked3D() ? -1 : hitHandle(x, y);
		if (dragHandle >= 0) {
			startCollider = colliderState(selected3D().getPropertySet());
			handleAccum = 0;
			dragAxis = -1;
			return true;
		}
		dragAxis = editor.isLocked3D() || colliderEdit ? -1 : hitGizmo(x, y);
		if (dragAxis >= 0) beginDrag(x, y);
		else orbiting = true;
		return true;
	}

	public boolean touchDragged(int x, int y, int pointer) {
		if (scalingPinch) {
			if (Gdx.input.isTouched(0) && Gdx.input.isTouched(1)) {
				float d = Vector2.dst(Gdx.input.getX(0), Gdx.input.getY(0), Gdx.input.getX(1), Gdx.input.getY(1));
				Editor3DItem it = selected3D();
				if (it != null && scalingPinchDist > 1f && d > 1f) {
					float k = MathUtils.clamp(d / scalingPinchDist, 0.02f, 50f);
					// snap the single factor, not each axis: the model keeps its exact proportions
					if (snap && snapScale > 0f) k = Math.max(0.01f, MathUtils.round(k / snapScale) * snapScale);
					PropertySet<String, Object> ps = it.getPropertySet();
					put(ps, "Scale X", Object3D.clampScale(Math.max(0.01f, MathUtils.round(startScale.x * k * 1000f) / 1000f)));
					put(ps, "Scale Y", Object3D.clampScale(Math.max(0.01f, MathUtils.round(startScale.y * k * 1000f) / 1000f)));
					put(ps, "Scale Z", Object3D.clampScale(Math.max(0.01f, MathUtils.round(startScale.z * k * 1000f) / 1000f)));
					it.update();
					Editor3DItem.propagate3DChildren(editor, it.getName());
					com.lumina.engine.team.TeamSceneSync.touch(editor, it, "scale", false);
				}
				moved = true;
			}
			return true;
		}
		if (Gdx.input.isTouched(1) && Gdx.input.isTouched(0) && panning) {
			float x0 = Gdx.input.getX(0), y0 = Gdx.input.getY(0), x1 = Gdx.input.getX(1), y1 = Gdx.input.getY(1);
			float d = Vector2.dst(x0, y0, x1, y1);
			// zoom: the finger distance now against the distance when this gesture began (applied to the zoom of that moment)
			if (pinchStartDist > 1f && d > 1f) distance = MathUtils.clamp(pinchStartZoom * pinchStartDist / d, 0.5f, 600f);
			// pan: only the movement both fingers share; one finger moving alone (held finger + dragging finger) is a pure zoom
			float d0x = x0 - lastF0.x, d0y = y0 - lastF0.y, d1x = x1 - lastF1.x, d1y = y1 - lastF1.y;
			if (d0x * d1x + d0y * d1y > 0) {
				float mx = Math.abs(d0x) < Math.abs(d1x) ? d0x : d1x, my = Math.abs(d0y) < Math.abs(d1y) ? d0y : d1y;
				float k = distance / Math.max(1, Gdx.graphics.getHeight()) * 1.1f;
				Vector3 right = new Vector3(cam.direction).crs(cam.up).nor();
				Vector3 up = new Vector3(right).crs(cam.direction).nor();
				target.add(right.scl(-mx * k)).add(up.scl(my * k));
			}
			lastF0.set(x0, y0);
			lastF1.set(x1, y1);
			moved = true;
			updateCamera();
			return true;
		}
		if (pointer != 0) return true;
		if (boxDragging) {
			boxX = x;
			boxY = y;
			moved = true;
			return true;
		}
		float dx = x - lastX, dy = y - lastY;
		if (Math.abs(x - downX) > 8 || Math.abs(y - downY) > 8) moved = true;
		lastX = x;
		lastY = y;
		if (dragHandle >= 0) {
			dragHandleBy(dx, dy);
			return true;
		}
		if (dragAxis >= 0) {
			drag(x, y, dx, dy);
			return true;
		}
		if (orbiting && moved) {
			yaw -= dx * 0.3f;
			pitch -= dy * 0.3f;
			updateCamera();
		}
		return true;
	}

	private void finishBoxSelect() {
		float x1 = Math.min(boxDownX, boxX), x2 = Math.max(boxDownX, boxX);
		float y1 = Math.min(boxDownY, boxY), y2 = Math.max(boxDownY, boxY);
		if (x2 - x1 < 8 && y2 - y1 < 8) {
			Actor hit = pick(x1, y1);
			if (hit != null) editor.selectActor(hit);
			else editor.deselect3D();
			return;
		}
		java.util.ArrayList<String> names = new java.util.ArrayList<>();
		com.badlogic.gdx.math.Vector2 p = new com.badlogic.gdx.math.Vector2();
		for (Actor a : editor.getActors()) {
			if (!(a instanceof Editor3DItem)) continue;
			Editor3DItem it = (Editor3DItem) a;
			if (it.obj == null && it.light == null && it.camera == null) continue;
			toScreen(tmp.set(it.px(), it.py(), it.pz()), p);
			if (p.x >= x1 && p.x <= x2 && p.y >= y1 && p.y <= y2) names.add(a.getName());
		}
		if (names.isEmpty()) {
			editor.deselect3D();
			return;
		}
		editor.setMultiSelection(names);
		Actor first = editor.findActor(names.get(0));
		if (first != null) editor.selectActor(first);
	}

	public boolean touchUp(int x, int y, int pointer) {
		if (scalingPinch) {
			scalingPinch = false;
			scalingPinchDist = -1;
			panning = false;
			orbiting = false;
			endDrag();
			return true;
		}
		if (pointer == 1 || panning) {
			// any finger up ends the two-finger gesture (the other finger does not orbit by accident)
			panning = false;
			pinchDist = -1;
			pinchStartDist = -1;
			orbiting = false;
			return true;
		}
		if (gizmoTouchAxis != -1) {
			int g = gizmoTouchAxis;
			gizmoTouchAxis = -1;
			orbiting = false;
			if (!moved && g >= 0) setOrientationView(g);
			return true;
		}
		if (boxDragging) {
			boxDragging = false;
			finishBoxSelect();
			return true;
		}
		if (dragHandle >= 0) {
			endHandleDrag();
			return true;
		}
		if (dragAxis >= 0) {
			endDrag();
			dragAxis = -1;
			return true;
		}
		orbiting = false;
		if (!moved) {
			long now = System.currentTimeMillis();
			Actor hit = pick(x, y);
			if (now - lastTap < 320 && hit != null && hit == editor.getSelectedActor()) {
				focusSelected();
			} else if (hit != null) {
				editor.selectActor(hit);
			} else {
				editor.deselect3D();
			}
			lastTap = now;
		}
		return true;
	}

	/** Element under a screen point: lights / cameras icons first, then models, then EMPTY pivot icons. */
	public Actor pick(float x, float y) {
		Ray ray = pickRay(x, y);
		Actor best = null;
		float bestD = Float.MAX_VALUE;
		for (Actor a : editor.getActors()) {
			if (!(a instanceof Editor3DItem)) continue;
			Editor3DItem it = (Editor3DItem) a;
			if (it.light == null && it.camera == null) continue;
			Vector3 p = tmp.set(it.px(), it.py(), it.pz());
			float s = iconSize(p.x, p.y, p.z) * 1.4f;
			if (Intersector.intersectRaySphere(ray, p, s, tmp2)) {
				float d = tmp2.dst2(ray.origin);
				if (d < bestD) {
					bestD = d;
					best = a;
				}
			}
		}
		if (best != null) return best;
		Object3D o = world.pickRay(ray, null);
		if (o != null) {
			for (Actor a : editor.getActors()) if (a instanceof Editor3DItem && ((Editor3DItem) a).obj == o) return a;
		}
		// no model under the finger: pick an EMPTY pivot icon (its parts are picked as models)
		best = null;
		bestD = Float.MAX_VALUE;
		for (Actor a : editor.getActors()) {
			if (!(a instanceof Editor3DItem)) continue;
			Editor3DItem it = (Editor3DItem) a;
			if (it.obj == null || it.obj.instance != null) continue;
			Vector3 p = tmp.set(it.px(), it.py(), it.pz());
			float s = iconSize(p.x, p.y, p.z) * 1.4f;
			if (Intersector.intersectRaySphere(ray, p, s, tmp2)) {
				float d = tmp2.dst2(ray.origin);
				if (d < bestD) {
					bestD = d;
					best = a;
				}
			}
		}
		return best;
	}

	private void beginDrag(float x, float y) {
		Editor3DItem it = selected3D();
		if (it == null) {
			dragAxis = -1;
			return;
		}
		PropertySet<String, Object> ps = it.getPropertySet();
		startTransform = transform(ps);
		startDescendants = Editor3DItem.snapshot3DDescendants(editor, it.getName(), null);
		startPos.set(ps.getFloat("x"), ps.getFloat("y"), ps.getFloat("z"));
		startRot.set(ps.getFloat("Rotation X"), ps.getFloat("Rotation Y"), ps.getFloat("Rotation Z"));
		startScale.set(ps.getFloat("Scale X"), ps.getFloat("Scale Y"), ps.getFloat("Scale Z"));
		accum = 0;
		if (dragAxis >= 4) {
			int[] pa = PLANE_AXES[dragAxis - 4];
			planePoint(3 - pa[0] - pa[1], startPos, x, y, dragStartWorld);
		} else groundPoint(x, y, startPos.y, dragStartWorld);
	}

	private boolean groundPoint(float x, float y, float height, Vector3 out) {
		Ray r = pickRay(x, y);
		Plane p = new Plane(Vector3.Y, -height);
		return Intersector.intersectRayPlane(r, p, out);
	}

	private boolean planePoint(int normalAxis, Vector3 onPlane, float x, float y, Vector3 out) {
		Ray r = pickRay(x, y);
		Vector3 n = axes[normalAxis];
		return Intersector.intersectRayPlane(r, new Plane(n, -n.dot(onPlane)), out);
	}

	private void drag(float x, float y, float dx, float dy) {
		Editor3DItem it = selected3D();
		if (it == null) return;
		PropertySet<String, Object> ps = it.getPropertySet();
		String m = mode();
		if (dragAxis >= 4) {
			int[] pa = PLANE_AXES[dragAxis - 4];
			Vector3 now = new Vector3();
			if (planePoint(3 - pa[0] - pa[1], startPos, x, y, now)) {
				Vector3 d = now.sub(dragStartWorld);
				Vector3 np = new Vector3(startPos).mulAdd(axes[pa[0]], d.dot(axes[pa[0]])).mulAdd(axes[pa[1]], d.dot(axes[pa[1]]));
				put(ps, "x", snapM(np.x));
				put(ps, "y", snapM(np.y));
				put(ps, "z", snapM(np.z));
			}
		} else if (dragAxis == 3) {
			if ("SCALE".equals(m)) {
				accum += (dx - dy) * 0.01f;
				float k = Math.max(0.01f, 1f + accum);
				put(ps, "Scale X", snapS(startScale.x * k));
				put(ps, "Scale Y", snapS(startScale.y * k));
				put(ps, "Scale Z", snapS(startScale.z * k));
			} else {
				Vector3 now = new Vector3();
				if (groundPoint(x, y, startPos.y, now)) {
					now.sub(dragStartWorld);
					put(ps, "x", snapM(startPos.x + now.x));
					put(ps, "z", snapM(startPos.z + now.z));
				}
			}
		} else {
			Vector3 axis = axes[dragAxis];
			Vector2 o = toScreen(origin, new Vector2()), e = toScreen(new Vector3(axis).scl(gizmoLen).add(origin), new Vector2());
			Vector2 sdir = new Vector2(e).sub(o);
			float slen = Math.max(1f, sdir.len());
			sdir.scl(1f / slen);
			float along = dx * sdir.x + dy * sdir.y; // pixels along the axis on screen
			if ("ROTATE".equals(m)) {
				accum += (dx - dy) * 0.5f;
				String key = dragAxis == 0 ? "Rotation X" : (dragAxis == 1 ? "Rotation Y" : "Rotation Z");
				float base = dragAxis == 0 ? startRot.x : (dragAxis == 1 ? startRot.y : startRot.z);
				put(ps, key, snapR(base + accum));
			} else if ("SCALE".equals(m)) {
				accum += along / slen;
				String key = dragAxis == 0 ? "Scale X" : (dragAxis == 1 ? "Scale Y" : "Scale Z");
				float base = dragAxis == 0 ? startScale.x : (dragAxis == 1 ? startScale.y : startScale.z);
				put(ps, key, snapS(base * Math.max(0.01f, 1f + accum)));
			} else {
				accum += along / slen * gizmoLen;
				Vector3 np = new Vector3(axis).scl(accum).add(startPos);
				put(ps, "x", snapM(np.x));
				put(ps, "y", snapM(np.y));
				put(ps, "z", snapM(np.z));
			}
		}
		it.update();
		Editor3DItem.propagate3DChildren(editor, it.getName());
		com.lumina.engine.team.TeamSceneSync.touch(editor, it,
				"ROTATE".equals(m) ? "rotate" : ("SCALE".equals(m) ? "scale" : "move"), false);
	}

	private float snapM(float v) {
		return snap ? MathUtils.round(v / snapMove) * snapMove : MathUtils.round(v * 1000f) / 1000f;
	}

	private float snapR(float v) {
		return snap ? MathUtils.round(v / snapRotate) * snapRotate : MathUtils.round(v * 10f) / 10f;
	}

	private float snapS(float v) {
		float out = snap ? Math.max(snapScale, MathUtils.round(v / snapScale) * snapScale) : MathUtils.round(v * 1000f) / 1000f;
		return Object3D.clampScale(out);
	}

	private static void put(PropertySet<String, Object> ps, String k, float v) {
		ps.put(k, String.valueOf(v));
	}

	private static String[] transform(PropertySet<String, Object> ps) {
		return new String[]{"x", ps.getString("x"), "y", ps.getString("y"), "z", ps.getString("z"), "Rotation X", ps.getString("Rotation X"), "Rotation Y", ps.getString("Rotation Y"),
				"Rotation Z", ps.getString("Rotation Z"), "Scale X", ps.getString("Scale X"), "Scale Y", ps.getString("Scale Y"), "Scale Z", ps.getString("Scale Z")};
	}

	private void endDrag() {
		Editor3DItem it = selected3D();
		if (it == null || startTransform == null) return;
		String[] end = transform(it.getPropertySet());
		String m = mode();
		String msg = "ROTATE".equals(m) ? "rotation" : ("SCALE".equals(m) ? "scale" : "position");
		try {
			EditorAction main = EditorAction.propertiesChangedQuiet(editor, it.getName(), msg, end, startTransform);
			if (main != null) main.updateEditorProperties().updateItemProperties();
			ArrayList<EditorAction> desc = Editor3DItem.diff3DActions(editor, startDescendants, msg);
			Editor3DItem.push3DBatch(editor, msg, main, desc);
		} catch (Throwable ignored) {
		}
		editor.getSaveState();
		editor.afterEdit3D();
		com.lumina.engine.team.TeamSceneSync.touch(editor, it,
				"ROTATE".equals(m) ? "rotate" : ("SCALE".equals(m) ? "scale" : "move"), true);
		startTransform = null;
		startDescendants = null;
	}

	private void cancelDrag() {
		if (dragAxis < 0) return;
		Editor3DItem it = selected3D();
		if (it != null && startTransform != null) {
			PropertySet<String, Object> ps = it.getPropertySet();
			for (int i = 0; i < startTransform.length; i += 2) ps.put(startTransform[i], startTransform[i + 1]);
			it.update();
		}
		if (startDescendants != null) {
			for (String[] row : startDescendants) {
				if (row == null || row.length < 10) continue;
				Actor a = editor.findActor(row[0]);
				if (!(a instanceof Editor3DItem)) continue;
				PropertySet<String, Object> ps = ((Editor3DItem) a).getPropertySet();
				if (ps == null) continue;
				for (int i = 0; i < 9; i++) ps.put(Editor3DItem.TRANSFORM_KEYS_3D[i], row[i + 1] == null ? "0" : row[i + 1]);
				((Editor3DItem) a).update();
			}
		}
		Editor3DItem.relinkAll3D(editor);
		dragAxis = -1;
		startTransform = null;
		startDescendants = null;
	}

	/** A point in front of the camera on the ground (new elements appear there). */
	public Vector3 spawnPoint() {
		Vector3 p = new Vector3(target);
		p.y = Math.max(0, p.y);
		return p;
	}

	public void dispose() {
		world.dispose();
		shapes.dispose();
		screen.dispose();
		if (axisBatch != null) axisBatch.dispose();
		if (axisFont != null && !com.lumina.engine.runtime.Utils.Utils.isDefaultFont(axisFont)) axisFont.dispose();
		axisFont = null;
	}

	/** Editor element of a 3D element by name (blocks / lists). */
	public static boolean is3DItem(Actor a) {
		return a instanceof Editor3DItem;
	}

	public static boolean is3DType(String type) {
		return "OBJ3D".equals(type) || "LIGHT3D".equals(type) || "CAMERA3D".equals(type);
	}

	static boolean isEditorItem(Actor a) {
		return a instanceof EditorItem;
	}
}
