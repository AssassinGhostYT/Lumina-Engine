package com.lumina.engine.runtime.behaviors.lib;

import com.badlogic.gdx.Gdx;
import com.badlogic.gdx.files.FileHandle;
import com.badlogic.gdx.physics.box2d.Body;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.lumina.engine.runtime.behaviors.Behavior;
import com.lumina.engine.runtime.behaviors.BehaviorInfo;
import com.lumina.engine.runtime.behaviors.Block;
import com.lumina.engine.runtime.behaviors.Fx;
import com.lumina.engine.runtime.behaviors.Param;

/**
 * Plays a property timeline stored under anims/player/&lt;clip&gt;.json:
 * <pre>
 * { "length": 2.0, "loop": true,
 *   "tracks": {
 *     "x":        [ {"t":0,"v":120}, {"t":1,"v":360} ],
 *     "rotation": [ {"t":0,"v":0},   {"t":1,"v":90}  ],
 *     "alpha":    [ {"t":0,"v":1},   {"t":1,"v":0.2} ]
 *   } }
 * </pre>
 * Positions are absolute editor pixels (element center), rotation is in degrees and alpha is 0..1.
 */
@BehaviorInfo(name = "TimelinePlayer", icon = "timer-sand", category = "Animation", targets = BehaviorInfo.Target.BOTH,
		events = {"onFinished()"},
		desc = "Plays a keyframe timeline (position, rotation, scale, opacity) made in the Timeline dock.")
public class TimelinePlayer extends Behavior {
	@Param(desc = "Timeline file inside the anims folder, e.g. player/hero_intro.", label = "Timeline")
	public String clip = "";
	@Param(desc = "Restart from the beginning when it reaches the end.")
	public boolean loop = false;
	@Param(desc = "Start playing as soon as the scene starts.")
	public boolean playOnStart = true;
	@Param(desc = "Playback speed. 1 = normal, 2 = twice as fast.", min = 0.05f, max = 20, step = 0.05f)
	public float speed = 1f;

	private static final float DEG = (float) (180.0 / Math.PI);

	private final Fx.Base base = new Fx.Base();
	private Clip data;
	private float time;
	private float baseX, baseY, baseRotation, baseScaleX, baseScaleY, baseAlpha;
	private boolean playing, touchedPosition, touchedRotation;

	public void onStart() {
		captureBase();
		reload();
		if (playOnStart) play(0f);
	}

	public void onUpdate(float dt) {
		if (!playing || data == null) return;
		if (data.length <= 0f) {
			stop();
			fire("onFinished");
			return;
		}
		float next = time + dt * Math.max(0f, speed);
		if (next >= data.length) {
			if (data.loop) next %= data.length;
			else {
				next = data.length;
				playing = false;
				fire("onFinished");
			}
		}
		time = next;
		apply(time);
	}

	public void onEnable() {
		captureBase();
		if (playOnStart) play(0f);
	}

	public void onDisable() {
		playing = false;
		restorePose();
	}

	public void onDestroy() {
		restorePose();
	}

	@Block(label = "play timeline", desc = "Plays the timeline from the start.", labelAr = "شغّل الخط الزمني", descAr = "يشغّل الخط الزمني من البداية.", category = "Timeline")
	public void play() {
		play(0f);
	}

	@Block(label = "stop timeline", desc = "Stops at the current frame.", labelAr = "أوقف الخط الزمني", descAr = "يتوقف عند الإطار الحالي.", category = "Timeline")
	public void stop() {
		playing = false;
	}

	@Block(label = "restart timeline", desc = "Stops and goes back to the saved look.", labelAr = "أعد ضبط الخط الزمني", descAr = "يتوقف ويعيد الشكل المحفوظ.", category = "Timeline")
	public void reset() {
		playing = false;
		time = 0;
		restorePose();
	}

	@Block(label = "play timeline file", desc = "Changes the clip and plays it from the start.", labelAr = "شغّل ملف خط زمني", descAr = "يغيّر المقطع ويشغّله من البداية.", category = "Timeline", args = {"name"})
	public void playClip(String name) {
		clip = name == null ? "" : name;
		reload();
		play(0f);
	}

	@Block(label = "set timeline speed", desc = "Changes the playback speed.", labelAr = "اضبط سرعة الخط الزمني", descAr = "يغيّر سرعة التشغيل.", category = "Timeline", args = {"value"})
	public void setSpeed(float value) {
		speed = Math.max(0f, value);
	}

	@Block(label = "is timeline playing", desc = "True while the timeline is running.", labelAr = "الخط الزمني يعمل", descAr = "صحيح أثناء تشغيل الخط الزمني.", category = "Timeline")
	public boolean isPlaying() {
		return playing;
	}

	private void play(float from) {
		if (data == null) reload();
		if (data == null) return;
		if (loop) data.loop = true;
		time = Math.max(0f, from);
		playing = true;
		apply(time);
	}

	private void captureBase() {
		if (item == null || item.getActor() == null) return;
		base.capture(item);
		baseX = centerX();
		baseY = centerY();
		Body body = body();
		baseRotation = body == null ? item.getActor().getRotation() : body.getAngle() * DEG;
		baseScaleX = item.getActor().getScaleX();
		baseScaleY = item.getActor().getScaleY();
		baseAlpha = item.getActor().getColor().a;
	}

	private void restorePose() {
		if (item == null || item.getActor() == null) return;
		base.restore(this);
		if (touchedRotation) setRotationAbsolute(baseRotation);
		if (touchedPosition) setCenter(baseX, baseY);
		touchedPosition = false;
		touchedRotation = false;
	}

	private void setRotationAbsolute(float degrees) {
		Body body = body();
		if (body != null) body.setTransform(body.getPosition(), degrees * DEG);
		else item.getActor().setRotation(degrees);
	}

	private void reload() {
		data = null;
		if (clip == null || clip.trim().length() == 0 || stage == null || stage.getProject() == null) return;
		String name = clip.trim().replace('\\', '/');
		if (name.startsWith("anims/")) name = name.substring(6);
		if (name.startsWith("/")) name = name.substring(1);
		if (!name.toLowerCase().endsWith(".json")) name += ".json";
		FileHandle f = Gdx.files.absolute(stage.getProject().get("anims") + name);
		if (!f.exists()) return;
		try {
			data = Clip.parse(JsonParser.parseString(f.readString("UTF-8")).getAsJsonObject());
		} catch (RuntimeException ex) {
			Gdx.app.error("TimelinePlayer", "Bad timeline " + f.path() + ": " + ex);
			data = null;
		}
	}

	private void apply(float at) {
		if (data == null || item == null || item.getActor() == null) return;
		boolean tx = data.has("x"), ty = data.has("y");
		if (tx && ty) setCenter(data.sample("x", at, baseX), data.sample("y", at, baseY));
		else if (tx) setCenterX(data.sample("x", at, baseX));
		else if (ty) setCenterY(data.sample("y", at, baseY));
		if (tx || ty) touchedPosition = true;
		if (data.has("rotation")) {
			setRotationAbsolute(data.sample("rotation", at, baseRotation));
			touchedRotation = true;
		}
		float sx = data.has("scaleX") ? data.sample("scaleX", at, baseScaleX) : baseScaleX;
		float sy = data.has("scaleY") ? data.sample("scaleY", at, baseScaleY) : baseScaleY;
		if (data.has("scaleX") || data.has("scaleY")) {
			base.scale(item, baseScaleX == 0f ? 1f : sx / baseScaleX, baseScaleY == 0f ? 1f : sy / baseScaleY);
		}
		if (data.has("alpha")) {
			float a = clamp(data.sample("alpha", at, baseAlpha), 0f, 1f);
			base.opacity(item, baseAlpha == 0f ? 1f : a / baseAlpha);
		}
	}

	private static final class Key {
		float t, v;
	}

	private static final class Clip {
		float length;
		boolean loop;
		final java.util.LinkedHashMap<String, Key[]> tracks = new java.util.LinkedHashMap<String, Key[]>();

		boolean has(String name) {
			return tracks.containsKey(name);
		}

		float sample(String name, float at, float fallback) {
			Key[] keys = tracks.get(name);
			if (keys == null || keys.length == 0) return fallback;
			if (at <= keys[0].t) return keys[0].v;
			Key last = keys[keys.length - 1];
			if (at >= last.t) return last.v;
			for (int i = 1; i < keys.length; i++) {
				Key b = keys[i];
				if (at > b.t) continue;
				Key a = keys[i - 1];
				float span = b.t - a.t;
				if (span <= 0f) return b.v;
				float f = (at - a.t) / span;
				return a.v + (b.v - a.v) * f;
			}
			return last.v;
		}

		static Clip parse(JsonObject root) {
			Clip c = new Clip();
			c.length = number(root, "length", 1f);
			JsonElement loop = root.get("loop");
			c.loop = loop != null && loop.isJsonPrimitive() && loop.getAsBoolean();
			JsonObject tracks = root.has("tracks") && root.get("tracks").isJsonObject() ? root.getAsJsonObject("tracks") : null;
			if (tracks != null) {
				for (java.util.Map.Entry<String, JsonElement> e : tracks.entrySet()) {
					String name = canonical(e.getKey());
					if (name == null || !e.getValue().isJsonArray()) continue;
					JsonArray array = e.getValue().getAsJsonArray();
					java.util.ArrayList<Key> keys = new java.util.ArrayList<Key>();
					for (JsonElement je : array) {
						if (!je.isJsonObject()) continue;
						JsonObject o = je.getAsJsonObject();
						Key k = new Key();
						k.t = number(o, "t", 0f);
						k.v = number(o, "v", 0f);
						keys.add(k);
					}
					if (keys.isEmpty()) continue;
					java.util.Collections.sort(keys, new java.util.Comparator<Key>() {
						@Override public int compare(Key a, Key b) { return Float.compare(a.t, b.t); }
					});
					c.tracks.put(name, keys.toArray(new Key[0]));
				}
			}
			if (c.length <= 0f) {
				for (Key[] keys : c.tracks.values())
					for (Key k : keys) c.length = Math.max(c.length, k.t);
				if (c.length <= 0f) c.length = 1f;
			}
			return c;
		}

		private static String canonical(String raw) {
			if (raw == null) return null;
			String n = raw.trim().toLowerCase().replace("_", "");
			if (n.equals("x")) return "x";
			if (n.equals("y")) return "y";
			if (n.equals("rotation") || n.equals("angle")) return "rotation";
			if (n.equals("scalex") || n.equals("sx")) return "scaleX";
			if (n.equals("scaley") || n.equals("sy")) return "scaleY";
			if (n.equals("alpha") || n.equals("opacity")) return "alpha";
			return null;
		}

		private static float number(JsonObject o, String name, float fallback) {
			try {
				JsonElement e = o.get(name);
				return e == null || e.isJsonNull() ? fallback : e.getAsFloat();
			} catch (RuntimeException ex) {
				return fallback;
			}
		}
	}
}
