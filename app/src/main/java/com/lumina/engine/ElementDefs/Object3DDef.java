package com.lumina.engine.ElementDefs;

import com.lumina.engine.runtime.Items.StageImp;
import com.lumina.engine.runtime.d3.Object3D;

/**
 * A 3D element (scene type 3D): a ready-made shape, an imported glTF / GLB model, a terrain or a water surface.
 * Units are meters, Y is up, rotations are degrees (applied Y, then X, then Z). Generated code fills the public fields
 * like every other element definition.
 */
public class Object3DDef extends ItemDef {
	public ElementEvent elementEvents;
	public static final String TYPE = "OBJ3D";
	public String name = "", parentName = "", Script = "", type = "STATIC";

	// ---- what it is
	/** CUBE SPHERE CYLINDER CAPSULE CONE PLANE TORUS RAMP STAIRS PYRAMID HEMISPHERE TUBE WEDGE QUAD DISC, MODEL, TERRAIN, WATER, EMPTY */
	public String Mesh = "CUBE";
	/** MODEL: project path of a .glb / .gltf (or an .fbx / .obj / .blend the editor converts to .glb). */
	public String Model = "";
	/** MODEL: only this node of the model ("" = all). */
	public String Model_Node = "";
	/** MODEL with Model_Node: draw only that node, without its child nodes (set by Split into parts). */
	public boolean Model_Node_Only = false;
	/** Round shapes: 0 low, 1 normal, 2 high. STAIRS: number of steps. */
	public float Detail = 1, Steps = 6;

	// ---- transform
	public float x = 0, y = 0, z = 0, Rotation_X = 0, Rotation_Y = 0, Rotation_Z = 0, Scale_X = 1, Scale_Y = 1, Scale_Z = 1;
	public boolean Visible = true, Active = true;

	// ---- material
	public String Color = "#FFFFFF", Texture = "", Normal_Map = "", RMA_Map = "", Emissive = "#000000";
	public float Texture_Repeat_X = 1, Texture_Repeat_Y = 1, Opacity = 1, Metallic = 0, Roughness = 0.8f, Emissive_Intensity = 1, Shininess = 16;
	/** Keep the colors / textures of the imported model (false = replace them with Color / Texture). */
	public boolean Keep_Model_Material = true;
	public boolean Unlit = false, Double_Sided = false;

	// ---- per-side textures (CUBE only: false = one texture for all sides, true = one texture for each side)
	/** Cube: false = one texture for all sides, true = a different texture / transform for each side. */
	public boolean Texture_Per_Side = false;
	/** One texture per side, "" falls back to Texture. */
	public String Top_Texture = "", Bottom_Texture = "", Front_Texture = "", Back_Texture = "", Left_Texture = "", Right_Texture = "";
	/** Mirror the side texture horizontally / vertically. */
	public boolean Top_Flip_H = false, Top_Flip_V = false, Bottom_Flip_H = false, Bottom_Flip_V = false;
	public boolean Front_Flip_H = false, Front_Flip_V = false, Back_Flip_H = false, Back_Flip_V = false;
	public boolean Left_Flip_H = false, Left_Flip_V = false, Right_Flip_H = false, Right_Flip_V = false;
	/** Side texture rotation in degrees (0, 90, 180, 270 clockwise). */
	public float Top_Rotation = 0, Bottom_Rotation = 0, Front_Rotation = 0, Back_Rotation = 0, Left_Rotation = 0, Right_Rotation = 0;
	/** Side texture repeat / tiling (1 = once). */
	public float Top_Repeat_X = 1, Top_Repeat_Y = 1, Bottom_Repeat_X = 1, Bottom_Repeat_Y = 1;
	public float Front_Repeat_X = 1, Front_Repeat_Y = 1, Back_Repeat_X = 1, Back_Repeat_Y = 1;
	public float Left_Repeat_X = 1, Left_Repeat_Y = 1, Right_Repeat_X = 1, Right_Repeat_Y = 1;

	// ---- rendering
	public boolean Cast_Shadows = true, Receive_Shadows = true, Outline = false, Static_Object = false, Billboard = false;
	public String Outline_Color = "#FFFFFF";
	public float Outline_Width = 0.03f;
	/** Not drawn farther than this (meters, 0 = the quality's view distance). */
	public float Draw_Distance = 0;
	/** Round shapes switch to low detail farther than this (meters, 0 = never). */
	public float LOD_Distance = 0;
	/** Custom shader of the project ("shaders/name", "" = the scene's render mode) and its values "a=1;tint=#ff0000". */
	public String Shader = "", Shader_Params = "";
	/** Drawing order of transparent objects (higher = later). */
	public float Render_Order = 0;

	// ---- physics (Bullet)
	/** NONE STATIC DYNAMIC KINEMATIC TRIGGER */
	public String Body = "NONE";
	/** AUTO BOX SPHERE CAPSULE CYLINDER CONE MESH CONVEX */
	public String Collider = "AUTO";
	public float Mass = 1, Friction = 0.5f, Restitution = 0.1f, Linear_Damping = 0.05f, Angular_Damping = 0.1f, Gravity_Scale = 1;
	public float Collider_Scale_X = 1, Collider_Scale_Y = 1, Collider_Scale_Z = 1, Collider_Offset_X = 0, Collider_Offset_Y = 0, Collider_Offset_Z = 0;
	public boolean Lock_Rotation_X = false, Lock_Rotation_Y = false, Lock_Rotation_Z = false, Lock_Move_X = false, Lock_Move_Y = false, Lock_Move_Z = false;
	public boolean Continuous_Collision = false, Sleep = true;
	/** Collision layer name ("" = default) and the layers it ignores, comma separated. */
	public String Layer = "", Ignore_Layers = "";

	// ---- animation (models)
	/** Clip played at start ("" = none, "*" = the first clip). */
	public String Animation = "";
	public boolean Animation_Loop = true;
	public float Animation_Speed = 1;
	/** Sound of the sounds folder played when the clip starts and each time it loops ("" = none). */
	public String Animation_Sound = "";
	/** Name of the idle animation (empty = use Animation clip or default). */
	public String Animation_Idle = "";
	/** Name of the run/walk animation (empty = use Animation clip or default). */
	public String Animation_Run = "";
	/** Name of the reload animation (empty = use Animation clip or default). */
	public String Animation_Reload = "";

	// ---- weapon
	/** Magazine size (bullets per reload). Default 30. */
	public int Weapon_Magazine = 30;
	/** Reserve ammo outside the magazine. Default 90. */
	public int Weapon_Reserve = 90;
	/** Current ammo inside the magazine (filled at start if >= 0). */
	public int Weapon_CurrentAmo = -1;
	/** Which weapon index this is, for hotkey switching (0..N). */
	public int Weapon_Index = 0;
	/** Per-clip sounds: "walk=steps.mp3;run=run.mp3" (the single Animation Sound is the fallback). */
	public String Animation_Sounds = "";
	public float Animation_Sound_Volume = 1, Animation_Sound_Distance = 30;
	/** Play the sound again when a looping clip starts a new lap. */
	public boolean Animation_Sound_On_Loop = true;

	// ---- terrain
	public String Heightmap = "";
	public float Terrain_Height = 4, Terrain_Resolution = 64, Terrain_Noise = 0, Terrain_Seed = 1;

	// ---- water
	public String Water_Color = "#2E8FD8", Water_Deep_Color = "#0B3D6B", Foam_Color = "#FFFFFF";
	public float Wave_Height = 0.25f, Wave_Speed = 1, Wave_Length = 8, Wave_Direction = 30, Water_Clarity = 0.6f, Water_Resolution = 48, Foam = 0.5f;
	/** AUTO (follow the graphics quality), LOW, MEDIUM, HIGH */
	public String Water_Quality = "AUTO";
	/** Elements floating on this water get this much lift (0 = none). */
	public float Buoyancy = 1;

	public Object3DDef() {
	}

	public Object3D build(StageImp stage) {
		if (name.equals("")) throw new RuntimeException("Object3DDef error : set name to the item..!!");
		if (parentName != null && parentName.equals("")) parentName = name;
		return Object3D.create(stage, this, elementEvents);
	}

	public Object3DDef getClone(String newName) {
		Object3DDef c = new Object3DDef();
		copyInto(c);
		c.name = newName;
		c.parentName = (parentName != null && !parentName.equals("")) ? parentName : name;
		return c;
	}

	/** Copies every public field (reflection: keeps the clone in sync with new fields). */
	public void copyInto(Object3DDef c) {
		for (java.lang.reflect.Field f : Object3DDef.class.getFields()) {
			if (java.lang.reflect.Modifier.isStatic(f.getModifiers()) || java.lang.reflect.Modifier.isFinal(f.getModifiers())) continue;
			try {
				f.set(c, f.get(this));
			} catch (Exception ignored) {
			}
		}
		c.Pivot = Pivot;
		c.Pivot_X = Pivot_X;
		c.Pivot_Y = Pivot_Y;
		c.Version = Version;
	}
}
