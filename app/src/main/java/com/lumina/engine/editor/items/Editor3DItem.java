package com.lumina.engine.editor.items;

import com.badlogic.gdx.graphics.g2d.Batch;
import com.badlogic.gdx.scenes.scene2d.Actor;
import com.lumina.engine.ElementDefs.Camera3DDef;
import com.lumina.engine.ElementDefs.Light3DDef;
import com.lumina.engine.ElementDefs.Object3DDef;
import com.lumina.engine.Helpers.PropertySet;
import com.lumina.engine.editor.Hierarchy;
import com.lumina.engine.editor.LibgdxEditor;
import com.lumina.engine.editor.three.Editor3D;
import com.lumina.engine.editor.three.ModelSplit3D;
import com.lumina.engine.editor.utils.EditorAction;
import com.lumina.engine.runtime.d3.Camera3D;
import com.lumina.engine.runtime.d3.Light3D;
import com.lumina.engine.runtime.d3.Object3D;
import com.lumina.engine.runtime.d3.World3D;

import java.lang.reflect.Field;
import java.lang.reflect.Modifier;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashSet;

/**
 * Editor element of a 3D scene (OBJ3D, LIGHT3D, CAMERA3D). It is a size-0 actor of the editor (so lists, selection,
 * undo, copy and save work like for 2D elements) holding the PropertySet; the picture is the real runtime object drawn
 * by the editor's 3D viewport ({@link Editor3D}).
 */
public class Editor3DItem extends Actor implements EditorItem {
	PropertySet<String, Object> propertySet;
	final LibgdxEditor editor;
	public String kind;
	public Object3D obj;
	public Light3D light;
	public Camera3D camera;
	private String meshSig = "";
	private String lookSig = "";

	/** Used by duplicate / copy (the kind comes from the properties' TYPE). */
	public Editor3DItem(LibgdxEditor editor) {
		this(editor, "OBJ3D");
	}

	public Editor3DItem(LibgdxEditor editor, String kind) {
		this.editor = editor;
		this.kind = kind;
		setSize(0, 0);
		editor.addActor(this);
	}

	public static String defaultsFile(String kind) {
		if ("LIGHT3D".equals(kind)) return "light3d.json";
		if ("CAMERA3D".equals(kind)) return "camera3d.json";
		return "obj3d.json";
	}

	@Override
	public PropertySet<String, Object> getPropertySet() {
		return propertySet;
	}

	public Editor3DItem setDefault() {
		propertySet = PropertySet.getDefualt(this, defaultsFile(kind));
		return this;
	}

	@Override
	public void setProperties(PropertySet<String, Object> ps) {
		propertySet = ps;
		if (ps == null) return;
		String t = ps.getString("TYPE");
		if (("OBJ3D".equals(t) || "LIGHT3D".equals(t) || "CAMERA3D".equals(t)) && !t.equals(kind)) {
			detachForKind();
			kind = t;
		}
		PropertySet<String, Object> temp = PropertySet.getDefualt(this, defaultsFile(kind));
		for (String s : temp.keySet()) if (!ps.containsKey(s)) ps.put(s, temp.get(s));
		ArrayList<String> del = new ArrayList<>();
		for (String k : ps.keySet()) if (!temp.containsKey(k)) del.add(k);
		for (String k : del) ps.remove(k);
		update();
	}

	@Override
	public String getTypeName() {
		return kind;
	}

	/** Copies the PropertySet into a definition object (same rules as the code generator). */
	public static void fill(Object def, PropertySet<String, Object> ps) {
		for (Field f : def.getClass().getFields()) {
			if (Modifier.isStatic(f.getModifiers()) || Modifier.isFinal(f.getModifiers())) continue;
			String key = f.getName().replace('_', ' ');
			Object v = ps.get(key);
			if (v == null) v = ps.get(f.getName());
			if (v == null) continue;
			String s = v.toString();
			try {
				Class<?> t = f.getType();
				if (t == float.class) f.setFloat(def, s.isEmpty() ? 0 : Float.parseFloat(s));
				else if (t == boolean.class) f.setBoolean(def, "true".equals(s));
				else if (t == String.class) f.set(def, s.replace(com.lumina.engine.runtime.Utils.Utils.seperator, "/"));
			} catch (Exception ignored) {
			}
		}
	}

	private World3D world() {
		Editor3D e = editor.get3D();
		return e == null ? null : e.world;
	}

	@Override
	public void update() {
		if (propertySet == null) return;
		String name = propertySet.getString("name");
		if (!name.isEmpty()) setName(name);
		World3D w = world();
		if (w == null) return;
		try {
			if ("LIGHT3D".equals(kind)) {
				Light3DDef d = light != null ? light.getDef() : new Light3DDef();
				fill(d, propertySet);
				d.name = getName();
				if (light == null) light = Light3D.forWorld(w, d);
				else light.apply();
				light.setVisible(d.Visible && !com.lumina.engine.editor.Hierarchy.isHidden(propertySet));
			} else if ("CAMERA3D".equals(kind)) {
				Camera3DDef d = camera != null ? camera.getDef() : new Camera3DDef();
				fill(d, propertySet);
				d.name = getName();
				if (camera == null) camera = Camera3D.forWorld(w, d);
				else camera.apply();
			} else {
				Object3DDef d = obj != null ? obj.getDef() : new Object3DDef();
				fill(d, propertySet);
				d.name = getName();
				float csx = Object3D.clampScale(d.Scale_X), csy = Object3D.clampScale(d.Scale_Y), csz = Object3D.clampScale(d.Scale_Z);
				if (csx != d.Scale_X) { d.Scale_X = csx; propertySet.put("Scale X", String.valueOf(csx)); }
				if (csy != d.Scale_Y) { d.Scale_Y = csy; propertySet.put("Scale Y", String.valueOf(csy)); }
				if (csz != d.Scale_Z) { d.Scale_Z = csz; propertySet.put("Scale Z", String.valueOf(csz)); }
				String sig = d.Mesh + "|" + d.Model + "|" + d.Model_Node + "|" + d.Model_Node_Only + "|" + d.Detail + "|" + d.Steps + "|" + d.Heightmap + "|" + d.Terrain_Height + "|" + d.Terrain_Resolution
						+ "|" + d.Terrain_Noise + "|" + d.Terrain_Seed + "|" + d.Water_Resolution + "|" + d.Water_Quality + "|" + d.LOD_Distance + "|" + d.Animation
						+ "|" + d.Texture_Per_Side
						+ "|" + d.Top_Flip_H + "," + d.Top_Flip_V + "," + d.Bottom_Flip_H + "," + d.Bottom_Flip_V + "," + d.Front_Flip_H + "," + d.Front_Flip_V
						+ "," + d.Back_Flip_H + "," + d.Back_Flip_V + "," + d.Left_Flip_H + "," + d.Left_Flip_V + "," + d.Right_Flip_H + "," + d.Right_Flip_V
						+ "|" + d.Top_Rotation + "," + d.Bottom_Rotation + "," + d.Front_Rotation + "," + d.Back_Rotation + "," + d.Left_Rotation + "," + d.Right_Rotation;
				String lsig = lookSignature(d);
				if (obj == null) {
					obj = Object3D.forWorld(w, d);
					meshSig = sig;
					lookSig = lsig;
				} else if (!sig.equals(meshSig)) {
					meshSig = sig;
					lookSig = lsig;
					obj.buildModel();
				} else if (!lsig.equals(lookSig)) {
					lookSig = lsig;
					if (obj.isWater()) obj.buildModel();
					else obj.applyLook();
				}
				obj.setPosition3(d.x, d.y, d.z);
				obj.setRotation3(d.Rotation_X, d.Rotation_Y, d.Rotation_Z);
				obj.setScale3(d.Scale_X, d.Scale_Y, d.Scale_Z);
				obj.setOutline(d.Outline, d.Outline_Color, d.Outline_Width);
				obj.setVisible(d.Visible && !com.lumina.engine.editor.Hierarchy.isHidden(propertySet));
				linkRuntime(obj);
			}
		} catch (Throwable t) {
			com.badlogic.gdx.Gdx.app.error("Nebulon-3D", "editor item " + getName() + ": " + t);
		}
	}

	/** Every property the look (materials, textures, shader, water colors) reads: unchanged = no need to reapply it. */
	private static String lookSignature(Object3DDef d) {
		StringBuilder s = new StringBuilder(256);
		s.append(d.Color).append('|').append(d.Texture).append('|').append(d.Normal_Map).append('|').append(d.RMA_Map)
				.append('|').append(d.Emissive).append('|').append(d.Texture_Repeat_X).append(',').append(d.Texture_Repeat_Y)
				.append('|').append(d.Opacity).append(',').append(d.Metallic).append(',').append(d.Roughness)
				.append(',').append(d.Emissive_Intensity).append(',').append(d.Shininess)
				.append('|').append(d.Double_Sided).append(',').append(d.Keep_Model_Material).append(',').append(d.Texture_Per_Side)
				.append('|').append(d.Shader).append('|').append(d.Shader_Params);
		// per-side cube textures and their tiling
		s.append('|').append(d.Top_Texture).append(',').append(d.Top_Repeat_X).append(',').append(d.Top_Repeat_Y)
				.append(';').append(d.Bottom_Texture).append(',').append(d.Bottom_Repeat_X).append(',').append(d.Bottom_Repeat_Y)
				.append(';').append(d.Front_Texture).append(',').append(d.Front_Repeat_X).append(',').append(d.Front_Repeat_Y)
				.append(';').append(d.Back_Texture).append(',').append(d.Back_Repeat_X).append(',').append(d.Back_Repeat_Y)
				.append(';').append(d.Left_Texture).append(',').append(d.Left_Repeat_X).append(',').append(d.Left_Repeat_Y)
				.append(';').append(d.Right_Texture).append(',').append(d.Right_Repeat_X).append(',').append(d.Right_Repeat_Y);
		// water rebuilt by buildModel (colors, waves, resolution)
		s.append('|').append(d.Water_Color).append(',').append(d.Water_Deep_Color).append(',').append(d.Foam_Color)
				.append(',').append(d.Wave_Height).append(',').append(d.Wave_Speed).append(',').append(d.Wave_Length)
				.append(',').append(d.Wave_Direction).append(',').append(d.Water_Clarity).append(',').append(d.Water_Resolution)
				.append(',').append(d.Foam).append(',').append(d.Water_Quality);
		return s.toString();
	}

	/** Links this runtime Object3D to its 3D parent (if the "parent" property names a 3D element with an Object3D). */
	private void linkRuntime(Object3D o) {
		if (o == null) return;
		String pn = propertySet == null ? "" : propertySet.getString("parent");
		Actor pa = pn == null || pn.isEmpty() ? null : editor.findActor(pn);
		Object3D po = (pa instanceof Editor3DItem && pa != this) ? ((Editor3DItem) pa).obj : null;
		if (po != null) {
			o.getChildsHolder().setParent(po.getChildsHolder());
			po.syncNow();
			o.attachTo(po);
			o.syncNow();
		} else {
			o.getChildsHolder().setParent(null);
			o.attachTo(null);
			o.syncNow();
		}
	}

	/** Rebuilds every runtime 3D parent link of the scene, parents first (after load, undo / redo, split). */
	public static void relinkAll3D(LibgdxEditor ed) {
		if (ed == null) return;
		ArrayList<Editor3DItem> items = new ArrayList<>();
		for (Actor a : ed.getActors()) if (a instanceof Editor3DItem) items.add((Editor3DItem) a);
		for (Editor3DItem it : items) {
			if (it.obj != null) {
				it.obj.getChildsHolder().setParent(null);
				it.obj.attachTo(null);
			}
		}
		HashSet<String> done = new HashSet<>();
		boolean progress = true;
		int guard = 0;
		while (progress && guard++ <= items.size() + 2) {
			progress = false;
			for (Editor3DItem it : items) {
				if (it.obj == null) continue;
				String n = it.getName();
				if (n == null || n.isEmpty() || done.contains(n)) continue;
				String pn = it.propertySet == null ? "" : it.propertySet.getString("parent");
				if (pn != null && !pn.isEmpty() && !done.contains(pn)) {
					Actor pa = ed.findActor(pn);
					if (pa instanceof Editor3DItem && ((Editor3DItem) pa).obj != null) continue;
				}
				it.linkRuntime(it.obj);
				done.add(n);
				progress = true;
			}
		}
		for (Editor3DItem it : items) {
			if (it.obj == null) continue;
			String n = it.getName();
			if (n == null || !done.contains(n)) it.linkRuntime(it.obj);
		}
	}

	/** The 9 transform properties that move a 3D element (and its descendants). */
	public static final String[] TRANSFORM_KEYS_3D = {"x", "y", "z", "Rotation X", "Rotation Y", "Rotation Z", "Scale X", "Scale Y", "Scale Z"};

	/** Snapshot of a 3D element's descendants: name + the 9 transform values, parents before children. */
	public static ArrayList<String[]> snapshot3DDescendants(LibgdxEditor ed, String name, Collection<String> skip) {
		ArrayList<String[]> out = new ArrayList<>();
		if (ed == null || name == null || name.isEmpty()) return out;
		HashSet<String> seen = new HashSet<>();
		for (Actor a : Hierarchy.descendantsOf(ed, name)) {
			if (!(a instanceof Editor3DItem)) continue;
			String n = a.getName();
			if (n == null || n.isEmpty() || !seen.add(n) || skip != null && skip.contains(n)) continue;
			PropertySet<String, Object> ps = ((Editor3DItem) a).getPropertySet();
			if (ps == null) continue;
			String[] row = new String[10];
			row[0] = n;
			for (int i = 0; i < 9; i++) row[i + 1] = ps.getString(TRANSFORM_KEYS_3D[i]);
			out.add(row);
		}
		return out;
	}

	/** Moves every 3D descendant after its parent changed, writing the followed world pose into its properties. */
	public static void propagate3DChildren(LibgdxEditor ed, String name) {
		propagate3DChildren(ed, name, null);
	}

	public static void propagate3DChildren(LibgdxEditor ed, String name, Collection<String> skip) {
		if (ed == null || name == null || name.isEmpty()) return;
		for (Actor a : Hierarchy.descendantsOf(ed, name)) {
			if (!(a instanceof Editor3DItem)) continue;
			Editor3DItem ch = (Editor3DItem) a;
			if (ch.obj == null) continue;
			if (skip != null && skip.contains(ch.getName())) continue;
			PropertySet<String, Object> ps = ch.getPropertySet();
			if (ps == null) continue;
			ch.obj.syncNow();
			ps.put("x", fmt3(ch.obj.position.x));
			ps.put("y", fmt3(ch.obj.position.y));
			ps.put("z", fmt3(ch.obj.position.z));
			ps.put("Rotation X", fmt3(ch.obj.euler.x));
			ps.put("Rotation Y", fmt3(ch.obj.euler.y));
			ps.put("Rotation Z", fmt3(ch.obj.euler.z));
			ps.put("Scale X", fmt3(ch.obj.scale.x));
			ps.put("Scale Y", fmt3(ch.obj.scale.y));
			ps.put("Scale Z", fmt3(ch.obj.scale.z));
			ch.update();
			if (ch.obj != null) ch.obj.syncNow();
		}
	}

	/** Undo actions for each descendant whose transform changed since its snapshot row. */
	public static ArrayList<EditorAction> diff3DActions(LibgdxEditor ed, ArrayList<String[]> before, String message) {
		ArrayList<EditorAction> subs = new ArrayList<>();
		if (ed == null || before == null) return subs;
		HashSet<String> done = new HashSet<>();
		for (String[] b : before) {
			if (b == null || b.length < 10) continue;
			String n = b[0];
			if (n == null || n.isEmpty() || !done.add(n)) continue;
			Actor a = ed.findActor(n);
			if (!(a instanceof Editor3DItem)) continue;
			PropertySet<String, Object> ps = ((Editor3DItem) a).getPropertySet();
			if (ps == null) continue;
			ArrayList<String> newVals = new ArrayList<>(), oldVals = new ArrayList<>();
			for (int i = 0; i < 9; i++) {
				String nv = ps.getString(TRANSFORM_KEYS_3D[i]);
				String ov = b[i + 1] == null ? "" : b[i + 1];
				if (nv.equals(ov)) continue;
				newVals.add(TRANSFORM_KEYS_3D[i]);
				newVals.add(nv);
				oldVals.add(TRANSFORM_KEYS_3D[i]);
				oldVals.add(ov);
			}
			if (newVals.isEmpty()) continue;
			String[] nv = new String[newVals.size()], ov = new String[oldVals.size()];
			for (int i = 0; i < nv.length; i++) {
				nv[i] = newVals.get(i);
				ov[i] = oldVals.get(i);
			}
			EditorAction act = EditorAction.propertiesChangedQuiet(ed, n, message, nv, ov);
			if (act != null) subs.add(act.updateItemProperties());
		}
		return subs;
	}

	/** Pushes a main action + descendant actions as one undo step (a batch only when there is more than one). */
	public static void push3DBatch(LibgdxEditor ed, String message, EditorAction main, ArrayList<EditorAction> desc) {
		if (ed == null) return;
		ArrayList<EditorAction> subs = new ArrayList<>();
		if (main != null) subs.add(main);
		if (desc != null) for (EditorAction a : desc) if (a != null) subs.add(a);
		if (subs.isEmpty()) return;
		if (subs.size() == 1) ed.pushUndoEvent(subs.get(0));
		else ed.pushUndoEvent(EditorAction.batch(ed, message, subs));
	}

	public static String fmt3(float v) {
		return ModelSplit3D.format(v);
	}

	/** Position of the element (meters). */
	public float px() {
		return propertySet == null ? 0 : propertySet.getFloat("x");
	}

	public float py() {
		return propertySet == null ? 0 : propertySet.getFloat("y");
	}

	public float pz() {
		return propertySet == null ? 0 : propertySet.getFloat("z");
	}

	private void detachForKind() {
		detach();
	}

	private void detach() {
		World3D w = world();
		if (w != null) {
			if (obj != null) w.remove(obj);
			if (light != null) w.removeLight(light);
			if (camera != null) w.cameras.removeValue(camera, true);
		}
		obj = null;
		light = null;
		camera = null;
		meshSig = "";
		lookSig = "";
	}

	@Override
	protected void setStage(com.badlogic.gdx.scenes.scene2d.Stage stage) {
		super.setStage(stage);
		if (stage == null) detach();
		// back in the editor (undo of a delete): rebuild the runtime object
		else if (obj == null && light == null && camera == null && propertySet != null) update();
	}

	@Override
	public void draw(Batch batch, float parentAlpha) {
		// drawn by the 3D viewport
	}
}
