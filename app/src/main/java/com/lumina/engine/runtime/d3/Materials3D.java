package com.lumina.engine.runtime.d3;

import com.badlogic.gdx.graphics.Color;
import com.badlogic.gdx.graphics.GL20;
import com.badlogic.gdx.graphics.Texture;
import com.badlogic.gdx.graphics.g3d.Attribute;
import com.badlogic.gdx.graphics.g3d.Material;
import com.badlogic.gdx.graphics.g3d.Model;
import com.badlogic.gdx.graphics.g3d.ModelInstance;
import com.badlogic.gdx.graphics.g3d.attributes.BlendingAttribute;
import com.badlogic.gdx.graphics.g3d.attributes.ColorAttribute;
import com.badlogic.gdx.graphics.g3d.attributes.FloatAttribute;
import com.badlogic.gdx.graphics.g3d.attributes.IntAttribute;
import com.badlogic.gdx.graphics.g3d.attributes.TextureAttribute;

import net.mgsx.gltf.scene3d.attributes.PBRColorAttribute;
import net.mgsx.gltf.scene3d.attributes.PBRFloatAttribute;
import net.mgsx.gltf.scene3d.attributes.PBRTextureAttribute;

/** Material helpers: the element's look (color, texture, opacity, metal, emission) for every render mode. */
public final class Materials3D {
	private Materials3D() {
	}

	public static Color color(String hex, Color fallback) {
		if (hex == null || hex.length() == 0) return new Color(fallback);
		try {
			return Color.valueOf(hex.startsWith("#") ? hex.substring(1) : hex);
		} catch (Exception e) {
			return new Color(fallback);
		}
	}

	/** glTF materials carry their color as PBR base color: copy it to the default shader's diffuse too. */
	public static void fixImported(Model m) {
		for (Material mat : m.materials) {
			Attribute base = mat.get(PBRColorAttribute.BaseColorFactor);
			if (base instanceof ColorAttribute && !mat.has(ColorAttribute.Diffuse))
				mat.set(ColorAttribute.createDiffuse(((ColorAttribute) base).color));
			Attribute em = mat.get(PBRColorAttribute.Emissive);
			if (em instanceof ColorAttribute && !mat.has(ColorAttribute.Emissive))
				mat.set(ColorAttribute.createEmissive(((ColorAttribute) em).color));
			if (!mat.has(ColorAttribute.Specular)) mat.set(ColorAttribute.createSpecular(0.08f, 0.08f, 0.08f, 1f));
		}
	}

	/** Look of a primitive / terrain (replace = also for models that don't keep their own material). */
	public static void apply(ModelInstance mi, Look look, boolean replace) {
		for (Material mat : mi.materials) applyMaterial(mat, look, replace);
	}

	/** Applies the look to one material (also used face by face for per-side cube textures). */
	public static void applyMaterial(Material mat, Look look, boolean replace) {
		if (!replace) {
			// Keep the model's material, but an explicitly assigned texture / normal / RMA still overrides
			// only that slot: "Keep Model Material" keeps the imported maps the user did not replace.
			if (look.opacity < 1f) setOpacity(mat, look.opacity);
			if (look.doubleSided) mat.set(IntAttribute.createCullFace(0));
			if (look.tintModel && look.color != null) {
				ColorAttribute d = (ColorAttribute) mat.get(ColorAttribute.Diffuse);
				if (d != null) d.color.mul(look.color);
			}
			if (look.texture != null) setTexture(mat, look.texture, look.repeatX, look.repeatY);
			if (look.normalMap != null) setNormalMap(mat, look.normalMap, look.repeatX, look.repeatY);
			if (look.rma != null) setRma(mat, look.rma, look.repeatX, look.repeatY);
			return;
		}
		Color c = look.color == null ? Color.WHITE : look.color;
		mat.set(ColorAttribute.createDiffuse(c));
		mat.set(PBRColorAttribute.createBaseColorFactor(c));
		if (look.rma == null) {
			mat.set(PBRFloatAttribute.createMetallic(look.metallic));
			mat.set(PBRFloatAttribute.createRoughness(look.roughness));
		}
		float spec = (1f - look.roughness) * 0.6f + look.metallic * 0.3f;
		mat.set(ColorAttribute.createSpecular(spec, spec, spec, 1f));
		mat.set(FloatAttribute.createShininess(Math.max(1f, look.shininess)));
		if (look.texture != null) setTexture(mat, look.texture, look.repeatX, look.repeatY);
		else mat.remove(TextureAttribute.Diffuse);
		if (look.normalMap != null) setNormalMap(mat, look.normalMap, look.repeatX, look.repeatY);
		else mat.remove(PBRTextureAttribute.NormalTexture);
		if (look.rma != null) setRma(mat, look.rma, look.repeatX, look.repeatY);
		else {
			mat.remove(PBRTextureAttribute.MetallicRoughnessTexture);
			mat.remove(PBRTextureAttribute.OcclusionTexture);
		}
		if (look.emissive != null && (look.emissive.r + look.emissive.g + look.emissive.b) > 0.001f) {
			Color e = new Color(look.emissive).mul(look.emissiveIntensity);
			e.a = 1f;
			mat.set(ColorAttribute.createEmissive(e));
			mat.set(PBRColorAttribute.createEmissive(e));
		} else {
			mat.remove(ColorAttribute.Emissive);
			mat.remove(PBRColorAttribute.Emissive);
		}
		setOpacity(mat, look.opacity);
		if (look.doubleSided) mat.set(IntAttribute.createCullFace(0));
		else mat.remove(IntAttribute.CullFace);
	}

	private static void setTexture(Material mat, Texture texture, float repeatX, float repeatY) {
		PBRTextureAttribute t = PBRTextureAttribute.createBaseColorTexture(texture);
		t.scaleU = repeatX;
		t.scaleV = repeatY;
		mat.set(t);
	}

	private static void setNormalMap(Material mat, Texture texture, float repeatX, float repeatY) {
		PBRTextureAttribute n = PBRTextureAttribute.createNormalTexture(texture);
		n.scaleU = repeatX;
		n.scaleV = repeatY;
		mat.set(n);
	}

	/**
	 * RMA texture of Unreal (R = roughness, G = metallic, B = ambient occlusion), already swizzled to the glTF
	 * metallic-roughness layout (R = AO, G = roughness, B = metallic) by {@link Assets3D#rmaTexture}.
	 * The factors go to 1 so the packed values are used as written in the texture.
	 */
	private static void setRma(Material mat, Texture texture, float repeatX, float repeatY) {
		PBRTextureAttribute mr = PBRTextureAttribute.createMetallicRoughnessTexture(texture);
		mr.scaleU = repeatX;
		mr.scaleV = repeatY;
		mat.set(mr);
		PBRTextureAttribute oc = PBRTextureAttribute.createOcclusionTexture(texture);
		oc.scaleU = repeatX;
		oc.scaleV = repeatY;
		mat.set(oc);
		mat.set(PBRFloatAttribute.createMetallic(1f));
		mat.set(PBRFloatAttribute.createRoughness(1f));
		mat.set(PBRFloatAttribute.createOcclusionStrength(1f));
	}

	public static void setOpacity(Material mat, float opacity) {
		if (opacity < 0.999f) {
			BlendingAttribute b = (BlendingAttribute) mat.get(BlendingAttribute.Type);
			if (b == null) mat.set(new BlendingAttribute(GL20.GL_SRC_ALPHA, GL20.GL_ONE_MINUS_SRC_ALPHA, opacity));
			else {
				b.blended = true;
				b.opacity = opacity;
			}
		} else {
			BlendingAttribute b = (BlendingAttribute) mat.get(BlendingAttribute.Type);
			if (b != null && b.opacity < 1f) mat.remove(BlendingAttribute.Type);
		}
	}

	/** All the inputs of a look. */
	public static class Look {
		public Color color = new Color(Color.WHITE), emissive;
		public Texture texture, normalMap, rma;
		public float repeatX = 1, repeatY = 1, opacity = 1, metallic = 0, roughness = 0.8f, emissiveIntensity = 1, shininess = 16;
		public boolean doubleSided, tintModel;

		/** Independent copy (per-side cube faces start from the element's look and change texture / repeat). */
		public Look copy() {
			Look l = new Look();
			l.color = color == null ? new Color(Color.WHITE) : new Color(color);
			l.emissive = emissive == null ? null : new Color(emissive);
			l.texture = texture;
			l.normalMap = normalMap;
			l.rma = rma;
			l.repeatX = repeatX;
			l.repeatY = repeatY;
			l.opacity = opacity;
			l.metallic = metallic;
			l.roughness = roughness;
			l.emissiveIntensity = emissiveIntensity;
			l.shininess = shininess;
			l.doubleSided = doubleSided;
			l.tintModel = tintModel;
			return l;
		}
	}
}
