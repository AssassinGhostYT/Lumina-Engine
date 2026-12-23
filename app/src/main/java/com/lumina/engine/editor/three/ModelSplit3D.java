package com.lumina.engine.editor.three;

import com.badlogic.gdx.graphics.Camera;
import com.badlogic.gdx.graphics.Color;
import com.badlogic.gdx.graphics.OrthographicCamera;
import com.badlogic.gdx.graphics.PerspectiveCamera;
import com.badlogic.gdx.graphics.g3d.Model;
import com.badlogic.gdx.graphics.g3d.environment.BaseLight;
import com.badlogic.gdx.graphics.g3d.environment.DirectionalLight;
import com.badlogic.gdx.graphics.g3d.environment.PointLight;
import com.badlogic.gdx.graphics.g3d.environment.SpotLight;
import com.badlogic.gdx.graphics.g3d.model.Node;
import com.badlogic.gdx.graphics.g3d.model.NodePart;
import com.badlogic.gdx.math.MathUtils;
import com.badlogic.gdx.math.Matrix4;
import com.badlogic.gdx.math.Quaternion;
import com.badlogic.gdx.math.Vector3;
import com.badlogic.gdx.scenes.scene2d.Actor;
import com.badlogic.gdx.utils.Array;
import com.badlogic.gdx.utils.ObjectMap;
import com.lumina.engine.Helpers.PropertySet;
import com.lumina.engine.editor.LibgdxEditor;
import com.lumina.engine.editor.items.Editor3DItem;
import com.lumina.engine.runtime.Utils.Utils;
import com.lumina.engine.runtime.d3.Assets3D;

import net.mgsx.gltf.scene3d.lights.DirectionalLightEx;
import net.mgsx.gltf.scene3d.lights.PointLightEx;
import net.mgsx.gltf.scene3d.lights.SpotLightEx;
import net.mgsx.gltf.scene3d.scene.SceneAsset;
import net.mgsx.gltf.scene3d.scene.SceneModel;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.IdentityHashMap;
import java.util.Locale;

/**
 * Splits a multi-part glTF / GLB model into separate editable elements:
 * one OBJ3D per mesh node (using {@code Model Node} + {@code Model Node Only}) and one LIGHT3D / CAMERA3D per light
 * or camera of the file. The original element becomes an EMPTY parent of all created parts.
 *
 * <p>The analysis and matrix math here only use libGDX / gdx-gltf classes; {@link #split} also creates the editor
 * elements and rolls everything back on failure. Models with animations or skins/bones are never split (the parts
 * would lose the skeleton / clips), nor models with more than {@link #MAX_PARTS} parts.</p>
 */
public final class ModelSplit3D {
	private ModelSplit3D() {}

	public static final int MAX_PARTS = 64;
	public static final String ERR_FAIL = "split_model_fail";
	public static final String ERR_SINGLE = "split_model_single";
	public static final String ERR_ANIM = "split_model_anim";
	public static final String ERR_LIMIT = "split_model_limit";
	public static final String ERR_IDS = "split_model_ids";

	/** One part found in the model (a mesh node, a light or a camera). */
	public static class Part {
		/** "OBJ3D" (mesh node), "LIGHT3D" or "CAMERA3D". */
		public String kind = "OBJ3D";
		public String nodeId = "", rawName = "";
		public Node node;
		public final Matrix4 world = new Matrix4();
		// light
		public String lightKind = "POINT", color = "#FFFFFF";
		public float intensity = 1f, range = 10f, coneAngle = 35f, coneSoftness = 0.3f;
		// camera
		public boolean orthographic = false;
		public float fov = 60f, near = 0.1f, far = 400f, orthoSize = 10f;
	}

	/** Result of {@link #analyze}: parts + error key ("" when the model can be split). */
	public static class Analysis {
		public String error = "";
		public SceneAsset asset;
		public SceneModel scene;
		public final ArrayList<Part> parts = new ArrayList<>();
		public int meshCount, lightCount, cameraCount;
	}

	/** Decomposed world transform of one part, degrees + meters. */
	public static class Transform3D {
		public float x, y, z, rx, ry, rz, sx = 1f, sy = 1f, sz = 1f;
	}

	/** Result of {@link #split}: error key ("" ok) and the elements created (the parent is {@link #parentItem}). */
	public static class Result {
		public String error = "";
		public Editor3DItem parentItem;
		public final ArrayList<Editor3DItem> children = new ArrayList<>();
	}

	// ------------------------------------------------------------------ analysis

	/** Reads the model and lists its selectable parts. Never changes the scene. */
	public static Analysis analyze(String modelPath) {
		Analysis a = new Analysis();
		String path = modelPath == null ? "" : modelPath.replace(Utils.seperator, "/");
		if (path.isEmpty()) {
			a.error = ERR_FAIL;
			return a;
		}
		SceneAsset asset = Assets3D.model(path);
		if (asset == null) {
			a.error = ERR_FAIL;
			return a;
		}
		a.asset = asset;
		SceneModel sm = asset.scene;
		if ((sm == null || sm.model == null) && asset.scenes != null) {
			for (int i = 0; i < asset.scenes.size; i++) {
				SceneModel s = asset.scenes.get(i);
				if (s != null && s.model != null) {
					sm = s;
					break;
				}
			}
		}
		if (sm == null || sm.model == null) {
			a.error = ERR_FAIL;
			return a;
		}
		a.scene = sm;
		Model model = sm.model;

		if (hasAnimations(asset, model) || hasBones(asset, model)) {
			a.error = ERR_ANIM;
			return a;
		}

		// mesh nodes (every node that carries geometry, at any depth)
		IdentityHashMap<Node, Boolean> seenNodes = new IdentityHashMap<>();
		HashSet<String> meshIds = new HashSet<>();
		if (model.nodes != null) {
			for (int i = 0; i < model.nodes.size; i++) {
				collectMeshes(a, model.nodes.get(i), seenNodes, meshIds);
				if (ERR_IDS.equals(a.error)) return a;
			}
		}

		// glTF lights
		if (sm.lights != null) {
			for (ObjectMap.Entry<Node, BaseLight> e : sm.lights) {
				if (e.value == null) continue;
				Part p = extractLight(e.value, e.key);
				if (p != null) {
					a.parts.add(p);
					a.lightCount++;
				}
			}
		}
		// glTF cameras
		if (sm.cameras != null) {
			for (ObjectMap.Entry<Node, Camera> e : sm.cameras) {
				if (e.value == null) continue;
				Part p = extractCamera(e.value, e.key);
				if (p != null) {
					a.parts.add(p);
					a.cameraCount++;
				}
			}
		}

		if (a.parts.size() > MAX_PARTS) {
			a.error = ERR_LIMIT;
			return a;
		}
		if (a.parts.isEmpty()) {
			a.error = ERR_FAIL;
			return a;
		}
		if (a.meshCount <= 1 && a.lightCount == 0 && a.cameraCount == 0) {
			a.error = ERR_SINGLE;
			return a;
		}
		return a;
	}

	private static void collectMeshes(Analysis a, Node n, IdentityHashMap<Node, Boolean> seen, HashSet<String> ids) {
		if (n == null || seen.put(n, Boolean.TRUE) != null) return;
		if (n.parts != null && n.parts.size > 0) {
			String id = n.id == null ? "" : n.id;
			if (id.trim().isEmpty() || !ids.add(id)) {
				a.error = ERR_IDS;
				return;
			}
			Part p = new Part();
			p.kind = "OBJ3D";
			p.nodeId = id;
			p.rawName = id;
			p.node = n;
			p.world.set(nodeWorld(n));
			a.parts.add(p);
			a.meshCount++;
		}
		int count = n.getChildCount();
		for (int i = 0; i < count; i++) {
			collectMeshes(a, n.getChild(i), seen, ids);
			if (ERR_IDS.equals(a.error)) return;
		}
	}

	private static boolean hasAnimations(SceneAsset asset, Model model) {
		if (asset.animations != null && asset.animations.size > 0) return true;
		if (model.animations != null && model.animations.size > 0) return true;
		if (asset.scenes != null) {
			for (int i = 0; i < asset.scenes.size; i++) {
				SceneModel s = asset.scenes.get(i);
				if (s != null && s.model != null && s.model.animations != null && s.model.animations.size > 0) return true;
			}
		}
		return false;
	}

	private static boolean hasBones(SceneAsset asset, Model model) {
		if (asset.maxBones > 0) return true;
		if (model == null || model.nodes == null) return false;
		IdentityHashMap<Node, Boolean> seen = new IdentityHashMap<>();
		for (int i = 0; i < model.nodes.size; i++)
			if (nodeHasBones(model.nodes.get(i), seen)) return true;
		return false;
	}

	private static boolean nodeHasBones(Node n, IdentityHashMap<Node, Boolean> seen) {
		if (n == null || seen.put(n, Boolean.TRUE) != null) return false;
		if (n.parts != null) {
			for (int i = 0; i < n.parts.size; i++) {
				NodePart p = n.parts.get(i);
				if (p == null) continue;
				if (p.invBoneBindTransforms != null && p.invBoneBindTransforms.size > 0) return true;
				if (p.bones != null && p.bones.length > 0) return true;
			}
		}
		int count = n.getChildCount();
		for (int i = 0; i < count; i++)
			if (nodeHasBones(n.getChild(i), seen)) return true;
		return false;
	}

	/** World matrix of a model node: root to node, built from local transforms (never stale globalTransform). */
	public static Matrix4 nodeWorld(Node node) {
		Matrix4 out = new Matrix4();
		if (node == null) return out;
		ArrayList<Node> chain = new ArrayList<>();
		IdentityHashMap<Node, Boolean> seen = new IdentityHashMap<>();
		Node cur = node;
		int guard = 0;
		while (cur != null && guard++ < 128 && seen.put(cur, Boolean.TRUE) == null) {
			chain.add(cur);
			cur = cur.getParent();
		}
		out.idt();
		for (int i = chain.size() - 1; i >= 0; i--)
			out.mul(chain.get(i).calculateLocalTransform());
		return out;
	}

	private static final float DEFAULT_RANGE = 10f;

	/**
	 * glTF lights are stored by gdx-gltf with its own scale (directional: raw intensity; point / spot: raw / 10)
	 * and the engine PBR shader multiplies directional by 3 and point / spot by 25 * range. Convert back so an
	 * imported light looks the same as in the glTF file and stays editable with the normal Intensity property.
	 */
	private static Part extractLight(BaseLight<?> light, Node node) {
		Part p = new Part();
		p.kind = "LIGHT3D";
		p.node = node;
		p.rawName = node != null && node.id != null && !node.id.trim().isEmpty() ? node.id : "";
		p.world.set(nodeWorld(node));
		Color c = light.color != null ? light.color : Color.WHITE;
		if (light instanceof DirectionalLightEx) {
			DirectionalLightEx dl = (DirectionalLightEx) light;
			if (dl.baseColor != null) c = dl.baseColor;
			p.lightKind = "DIRECTIONAL";
			p.intensity = dl.intensity / 3f;
		} else if (light instanceof PointLight) {
			PointLight pl = (PointLight) light;
			p.lightKind = "POINT";
			p.range = DEFAULT_RANGE;
			if (light instanceof PointLightEx && ((PointLightEx) light).range != null)
				p.range = validRange(((PointLightEx) light).range);
			p.intensity = pl.intensity / (25f * p.range);
		} else if (light instanceof SpotLight) {
			SpotLight sl = (SpotLight) light;
			p.lightKind = "SPOT";
			p.range = DEFAULT_RANGE;
			if (light instanceof SpotLightEx && ((SpotLightEx) light).range != null)
				p.range = validRange(((SpotLightEx) light).range);
			p.intensity = sl.intensity / (25f * p.range);
			float[] cone = light instanceof SpotLightEx ? spotCone(sl.cutoffAngle, sl.exponent)
					: plainSpotCone(sl.cutoffAngle, sl.exponent);
			p.coneAngle = cone[0];
			p.coneSoftness = cone[1];
		} else if (light instanceof DirectionalLight) {
			p.lightKind = "DIRECTIONAL";
			p.intensity = 1f / 3f;
		} else {
			return null;
		}
		p.color = hex(c);
		return p;
	}

	private static float validRange(float r) {
		if (!Float.isFinite(r) || r <= 0f) return DEFAULT_RANGE;
		return MathUtils.clamp(r, 0.01f, 10000f);
	}

	/**
	 * Recovers the engine cone (angle + softness) of a gdx-gltf spot light. gdx-gltf stores
	 * cutoffAngle = -cos(outer) / d and exponent = 1 / d with d = cos(inner) - cos(outer), which inverts exactly to
	 * cos(outer) = -cutoffAngle / exponent, cos(inner) = cos(outer) + 1 / exponent.
	 */
	public static float[] spotCone(float cutoffAngle, float exponent) {
		if (Float.isFinite(cutoffAngle) && Float.isFinite(exponent) && exponent > 0f) {
			float d = 1f / exponent;
			float cosOuter = -cutoffAngle * d;
			float cosInner = cosOuter + d;
			float outer = (float) Math.toDegrees(Math.acos(MathUtils.clamp(cosOuter, -1f, 1f)));
			float inner = (float) Math.toDegrees(Math.acos(MathUtils.clamp(cosInner, -1f, 1f)));
			if (Float.isFinite(outer) && outer > 0.01f && Float.isFinite(inner)) {
				float soft = 1f - inner / outer;
				// World3D clamps the softness to 0.95 when it builds the PBR cone (inner = cone * 0.05 minimum)
				return new float[]{MathUtils.clamp(outer, 0.01f, 179f), MathUtils.clamp(soft, 0f, 0.95f)};
			}
		}
		return new float[]{35f, 0.3f};
	}

	/**
	 * Plain libGDX SpotLight (not from gdx-gltf): the non-PBR shader stores the half angle in degrees and
	 * exponent = 1 + (1 - softness) * 10 (see World3D / Shaders3D.spotFragment).
	 */
	public static float[] plainSpotCone(float cutoffAngle, float exponent) {
		if (Float.isFinite(cutoffAngle) && cutoffAngle > 0.01f && Float.isFinite(exponent) && exponent >= 1f) {
			float angle = MathUtils.clamp(cutoffAngle, 1f, 179f);
			float soft = MathUtils.clamp(1f - (exponent - 1f) / 10f, 0f, 1f);
			return new float[]{angle, soft};
		}
		return new float[]{35f, 0.3f};
	}

	private static Part extractCamera(Camera cam, Node node) {
		Part p = new Part();
		p.kind = "CAMERA3D";
		p.node = node;
		p.rawName = node != null && node.id != null && !node.id.trim().isEmpty() ? node.id : "";
		p.world.set(nodeWorld(node));
		if (cam instanceof PerspectiveCamera) {
			PerspectiveCamera pc = (PerspectiveCamera) cam;
			p.orthographic = false;
			p.fov = Float.isFinite(pc.fieldOfView) && pc.fieldOfView > 0f ? pc.fieldOfView : 60f;
			p.near = Float.isFinite(pc.near) && pc.near > 0f ? pc.near : 0.1f;
			p.far = Float.isFinite(pc.far) && pc.far > p.near ? pc.far : 400f;
			p.orthoSize = 10f;
		} else if (cam instanceof OrthographicCamera) {
			OrthographicCamera oc = (OrthographicCamera) cam;
			p.orthographic = true;
			p.near = Float.isFinite(oc.near) ? oc.near : 0.1f;
			p.far = Float.isFinite(oc.far) && oc.far > p.near ? oc.far : 400f;
			p.orthoSize = Float.isFinite(oc.viewportHeight) && oc.viewportHeight > 0f ? oc.viewportHeight : 10f;
			p.fov = 60f;
		} else {
			return null;
		}
		return p;
	}

	// ------------------------------------------------------------------ math helpers

	/** Matrix of an element's transform properties: T * R(y, x, z) * S (same order the engine uses). */
	public static Matrix4 elementMatrix(PropertySet<String, Object> ps) {
		float x = ps.getFloat("x"), y = ps.getFloat("y"), z = ps.getFloat("z");
		float rx = ps.getFloat("Rotation X"), ry = ps.getFloat("Rotation Y"), rz = ps.getFloat("Rotation Z");
		float sx = ps.getFloat("Scale X"), sy = ps.getFloat("Scale Y"), sz = ps.getFloat("Scale Z");
		if (sx == 0f) sx = 1f;
		if (sy == 0f) sy = 1f;
		if (sz == 0f) sz = 1f;
		Quaternion q = new Quaternion().setEulerAngles(ry, rx, rz);
		return new Matrix4().set(new Vector3(x, y, z), q, new Vector3(sx, sy, sz));
	}

	/** Decomposes a world matrix into the element transform properties (rounded). */
	public static Transform3D decompose(Matrix4 m) {
		Transform3D t = new Transform3D();
		if (m == null) return t;
		float[] v = m.val;
		float x = v[Matrix4.M03], y = v[Matrix4.M13], z = v[Matrix4.M23];
		// Scale = length of each basis vector (column of the 3x3 part). libGDX getScale() returns the row
		// lengths, which is only right without rotation or with a uniform scale.
		float sx = len3(v[0], v[1], v[2]);
		float sy = len3(v[4], v[5], v[6]);
		float sz = len3(v[8], v[9], v[10]);
		float det = v[0] * (v[5] * v[10] - v[6] * v[9]) - v[4] * (v[1] * v[10] - v[2] * v[9])
				+ v[8] * (v[1] * v[6] - v[2] * v[5]);
		if (det < 0f) sx = -sx;
		float cx = Math.abs(sx) > 1e-8f ? sx : 1f;
		float cy = sy > 1e-8f ? sy : 1f;
		float cz = sz > 1e-8f ? sz : 1f;
		// normalized rotation matrix: unit columns, no translation / projection
		Matrix4 rm = new Matrix4();
		rm.val[0] = v[0] / cx; rm.val[1] = v[1] / cx; rm.val[2] = v[2] / cx;
		rm.val[4] = v[4] / cy; rm.val[5] = v[5] / cy; rm.val[6] = v[6] / cy;
		rm.val[8] = v[8] / cz; rm.val[9] = v[9] / cz; rm.val[10] = v[10] / cz;
		rm.val[15] = 1f;
		Quaternion q = new Quaternion().setFromMatrix(rm);
		t.x = round(x);
		t.y = round(y);
		t.z = round(z);
		t.rx = roundEuler(q.getPitch());
		t.ry = roundEuler(q.getYaw());
		t.rz = roundEuler(q.getRoll());
		t.sx = safeScale(round(sx));
		t.sy = safeScale(round(sy));
		t.sz = safeScale(round(sz));
		return t;
	}

	private static float len3(float x, float y, float z) {
		float l = (float) Math.sqrt(x * x + y * y + z * z);
		return Float.isFinite(l) ? l : 0f;
	}

	private static float round(float v) {
		if (!Float.isFinite(v)) return 0f;
		float r = Math.round(v * 10000f) / 10000f;
		return r == 0f ? 0f : r;
	}

	/** Degrees rounded to 3 decimals: clean 90 / -30 instead of -29.9999 from float trig. */
	private static float roundEuler(float v) {
		if (!Float.isFinite(v)) return 0f;
		float r = Math.round(v * 1000f) / 1000f;
		return r == 0f ? 0f : r;
	}

	private static float safeScale(float v) {
		if (!Float.isFinite(v) || Math.abs(v) < 0.0001f) return v < 0 ? -0.0001f : 0.0001f;
		return v;
	}

	/** Number formatted for a property string (up to 4 decimals, no trailing zeros). */
	public static String format(float v) {
		float r = round(v);
		if (r == 0f) return "0";
		String s = String.format(Locale.US, "%.4f", r);
		while (s.endsWith("0")) s = s.substring(0, s.length() - 1);
		if (s.endsWith(".")) s = s.substring(0, s.length() - 1);
		return s;
	}

	/** Number formatted for the light Intensity (keeps very small values, e.g. 4e-5, instead of rounding to 0). */
	public static String formatSmall(float v) {
		if (!Float.isFinite(v) || v == 0f) return "0";
		if (Math.abs(v) < 0.0001f) return String.format(Locale.US, "%.4g", v);
		return format(v);
	}

	public static String hex(Color c) {
		if (c == null) return "#FFFFFF";
		int r = Math.round(MathUtils.clamp(c.r, 0f, 1f) * 255f);
		int g = Math.round(MathUtils.clamp(c.g, 0f, 1f) * 255f);
		int b = Math.round(MathUtils.clamp(c.b, 0f, 1f) * 255f);
		return String.format(Locale.US, "#%02X%02X%02X", r, g, b);
	}

	public static void setTransformProps(PropertySet<String, Object> ps, Transform3D t) {
		ps.put("x", format(t.x));
		ps.put("y", format(t.y));
		ps.put("z", format(t.z));
		ps.put("Rotation X", format(t.rx));
		ps.put("Rotation Y", format(t.ry));
		ps.put("Rotation Z", format(t.rz));
		ps.put("Scale X", format(t.sx));
		ps.put("Scale Y", format(t.sy));
		ps.put("Scale Z", format(t.sz));
	}

	// ------------------------------------------------------------------ names

	/** Editor-safe unique base name from a node id ("a wall.01" -> "a_wall_01"). */
	public static String sanitizeName(String raw, String fallback) {
		String fb = clean(fallback);
		if (fb.isEmpty()) fb = "Part";
		String s = clean(raw);
		if (s.isEmpty()) return fb;
		if (Character.isDigit(s.charAt(0))) s = fb + "_" + s;
		if (s.length() > 48) s = s.substring(0, 48);
		return s.isEmpty() ? "Part" : s;
	}

	private static String clean(String v) {
		if (v == null) return "";
		return v.trim().replaceAll("[^A-Za-z0-9_]", "_").replaceAll("_+", "_");
	}

	/** base, or base_2, base_3... when already used. */
	public static String uniqueName(String base, java.util.Set<String> used) {
		String s = base;
		if (!used.contains(s)) return s;
		int n = 2;
		while (used.contains(base + "_" + n)) n++;
		return base + "_" + n;
	}

	// ------------------------------------------------------------------ editor apply

	/** Splits the element in place: children created, parent converted to EMPTY. Does not push undo. */
	public static Result split(LibgdxEditor ed, Editor3DItem parent) {
		Result r = new Result();
		r.parentItem = parent;
		if (ed == null || parent == null || parent.getPropertySet() == null || !"OBJ3D".equals(parent.kind)) {
			r.error = ERR_FAIL;
			return r;
		}
		PropertySet<String, Object> pps = parent.getPropertySet();
		if (!"MODEL".equalsIgnoreCase(pps.getString("Mesh")) || pps.getString("Model").trim().isEmpty()
				|| !pps.getString("Model Node").trim().isEmpty()) {
			r.error = ERR_FAIL;
			return r;
		}
		String model = pps.getString("Model");
		Analysis an = analyze(model);
		if (!an.error.isEmpty()) {
			r.error = an.error;
			return r;
		}

		PropertySet<String, Object> template = new PropertySet<>();
		template.putAll(pps);
		Matrix4 element = elementMatrix(template);

		HashSet<String> used = new HashSet<>();
		for (Actor a : ed.getActors())
			if (a != null && a.getName() != null && !a.getName().isEmpty()) used.add(a.getName());
		String parentName = parent.getName();

		ArrayList<Editor3DItem> created = new ArrayList<>();
		try {
			for (Part part : an.parts) {
				Transform3D tr = decompose(new Matrix4().set(element).mul(part.world));
				String prefix = "OBJ3D".equals(part.kind) ? "Part" : ("LIGHT3D".equals(part.kind) ? "Light" : "Camera");
				String childName = uniqueName(sanitizeName(part.rawName, prefix), used);
				used.add(childName);

				Editor3DItem child = new Editor3DItem(ed, part.kind);
				created.add(child);
				child.setName(childName);

				PropertySet<String, Object> cps;
				if ("OBJ3D".equals(part.kind)) {
					cps = new PropertySet<>();
					cps.putAll(template);
					for (String k : new String[]{"name", "Script", "parent", "behaviors", "scriptVars", "pid", "pbase", "prefab", "lock"})
						cps.remove(k);
					cps.put("TYPE", "OBJ3D");
					cps.put("name", childName);
					cps.put("Script", childName);
					cps.put("parent", parentName);
					cps.put("Mesh", "MODEL");
					cps.put("Model", model);
					cps.put("Model Node", part.nodeId);
					cps.put("Model Node Only", "true");
					setTransformProps(cps, tr);
				} else if ("LIGHT3D".equals(part.kind)) {
					cps = new PropertySet<>();
					cps.put("TYPE", "LIGHT3D");
					cps.put("name", childName);
					cps.put("Script", childName);
					cps.put("parent", "");
					setTransformProps(cps, tr);
					cps.put("Light Kind", part.lightKind);
					cps.put("Color", part.color);
					cps.put("Intensity", formatSmall(part.intensity));
					cps.put("Range", format(part.range));
					cps.put("Cone Angle", format(part.coneAngle));
					cps.put("Cone Softness", format(part.coneSoftness));
					cps.put("Cast Shadows", "false");
					cps.put("Active", "true");
					cps.put("Attach To", "");
				} else {
					cps = new PropertySet<>();
					cps.put("TYPE", "CAMERA3D");
					cps.put("name", childName);
					cps.put("Script", childName);
					cps.put("parent", "");
					setTransformProps(cps, tr);
					cps.put("FOV", format(part.fov));
					cps.put("Near", format(part.near));
					cps.put("Far", format(part.far));
					cps.put("Ortho Size", format(part.orthoSize));
					cps.put("Orthographic", String.valueOf(part.orthographic));
					cps.put("Active", "false");
				}
				child.setProperties(cps);
				r.children.add(child);
			}

			// the original element becomes the (movable) EMPTY parent of every part
			pps.put("Mesh", "EMPTY");
			pps.put("Model", "");
			pps.put("Model Node", "");
			pps.put("Model Node Only", "false");
			pps.put("Body", "NONE");
			parent.update();
			relinkEditor(ed);
			return r;
		} catch (Throwable t) {
			for (Editor3DItem child : created) {
				try {
					child.remove();
				} catch (Throwable ignored) {
				}
			}
			try {
				pps.clear();
				pps.putAll(template);
				parent.update();
				relinkEditor(ed);
			} catch (Throwable ignored) {
			}
			r.children.clear();
			r.error = ERR_FAIL;
			return r;
		}
	}

	/** Parent / child PropertySet links, hierarchy lists and runtime 3D parent links after a split or rollback. */
	private static void relinkEditor(LibgdxEditor ed) {
		try {
			com.lumina.engine.editor.Hierarchy.relink(ed);
			com.lumina.engine.editor.Hierarchy.refreshLists(ed);
		} catch (Throwable ignored) {
		}
		try {
			Editor3DItem.relinkAll3D(ed);
		} catch (Throwable ignored) {
		}
	}
}
