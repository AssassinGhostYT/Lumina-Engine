package com.lumina.engine.blocks;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import java.io.File;
import java.util.Locale;

/**
 * 2D / 3D filter of the blocks. A block (or a category, a custom block, a section of the block creator) is made for 2D
 * scenes, 3D scenes or both ("dims": "2D", "3D", "BOTH"; missing = BOTH so old files keep working). A scene is 3D when
 * {@code <project>/configs/<scene>.json} has {@code "sceneType": "3D"}; "2.5D" is a 3D world with a 2D layer, so it
 * shows both kinds of blocks. Missing = 2D. No Android code.
 */
public final class SceneDims {
	private SceneDims() {
	}

	/** Bit flags: a block for 2D scenes, for 3D scenes, or both. */
	public static final int D2 = 1, D3 = 2, BOTH = 3;

	/** Scene type stored in {@code configs/<scene>.json}. */
	public static final String TYPE_2D = "2D", TYPE_3D = "3D", TYPE_25D = "2.5D";

	/** True for a 3D world: "3D" and "2.5D". */
	public static boolean is3DType(String type) {
		return type != null && (TYPE_3D.equalsIgnoreCase(type.trim()) || TYPE_25D.equalsIgnoreCase(type.trim()));
	}

	/** True only for "2.5D". */
	public static boolean is25DType(String type) {
		return type != null && TYPE_25D.equalsIgnoreCase(type.trim());
	}

	/** "2D", "3D", "BOTH" (also "ALL", "2D3D", "2D/3D", "any") -> flags; null / empty / unknown -> BOTH. */
	public static int parse(String s) {
		if (s == null) return BOTH;
		String t = s.trim().toUpperCase(Locale.ROOT).replace(" ", "");
		if (t.equals("2D") || t.equals("2")) return D2;
		if (t.equals("3D") || t.equals("3")) return D3;
		return BOTH;
	}

	/** Stored value (a string, or null / missing) -> flags. */
	public static int parse(JsonElement e) {
		try {
			if (e == null || e.isJsonNull() || !e.isJsonPrimitive()) return BOTH;
			return parse(e.getAsString());
		} catch (Exception ex) {
			return BOTH;
		}
	}

	/** "dims" of a stored block / section object, else {@code fallback}. */
	public static int of(JsonObject o, int fallback) {
		if (o == null || !o.has("dims")) return fallback;
		return parse(o.get("dims"));
	}

	public static String name(int dims) {
		return dims == D2 ? "2D" : dims == D3 ? "3D" : "BOTH";
	}

	/**
	 * Is a block with these flags shown in a scene of this mode? {@code sceneMode} 0 = unknown (no filter: everything shows),
	 * {@link #D2} or {@link #D3}. Flags 0 count as BOTH.
	 */
	public static boolean visible(int dims, int sceneMode) {
		if (sceneMode != D2 && sceneMode != D3) return true;
		if (dims == 0) dims = BOTH;
		return (dims & sceneMode) != 0;
	}

	/** Scene type of {@code configs/<scene>.json}: "2.5D", "3D" or "2D" (missing / unreadable). */
	public static String typeOf(String projectPath, String scene) {
		if (projectPath == null || scene == null || scene.length() == 0) return TYPE_2D;
		try {
			File f = new File(new File(projectPath, "configs"), scene + ".json");
			if (!f.isFile()) return TYPE_2D;
			String text = BehaviorBlocks.readFile(f);
			JsonElement root = JsonParser.parseString(text);
			if (!root.isJsonObject()) return TYPE_2D;
			JsonElement t = root.getAsJsonObject().get("sceneType");
			if (t == null || !t.isJsonPrimitive()) return TYPE_2D;
			String type = t.getAsString().trim();
			return is25DType(type) ? TYPE_25D : TYPE_3D.equalsIgnoreCase(type) ? TYPE_3D : TYPE_2D;
		} catch (Throwable e) {
			return TYPE_2D;
		}
	}

	/** True when {@code configs/<scene>.json} of the project is a 3D world ("3D" or "2.5D"). */
	public static boolean is3D(String projectPath, String scene) {
		return is3DType(typeOf(projectPath, scene));
	}

	/** {@link #D3}, {@link #D2}, or {@link #BOTH} for a 2.5D scene (3D world + 2D layer). */
	public static int modeOf(String projectPath, String scene) {
		String type = typeOf(projectPath, scene);
		return is25DType(type) ? BOTH : is3DType(type) ? D3 : D2;
	}

	/** Mode of the scene of an event file (".../Events/<scene>/..."); {@link #D2} when it can't be told. */
	public static int modeOfEventPath(String visualPath) {
		return modeOf(SceneBehaviors.projectOfEventPath(visualPath), SceneBehaviors.sceneOfEventPath(visualPath));
	}
}
