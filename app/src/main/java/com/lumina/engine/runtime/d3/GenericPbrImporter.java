package com.lumina.engine.runtime.d3;

import com.badlogic.gdx.utils.JsonValue;

import java.util.HashMap;
import java.util.Map;

/**
 * Generic PBR material importer that supports multiple JSON formats.
 * Can parse various material definition formats from different engines.
 * <p>
 * Supported formats:
 * <ul>
 *   <li>Format A: PM_ prefixed textures, BlendMode/ShadingModel scalars</li>
 *   <li>Format B: Albedo/Roughness/Normal texture keys, different scalar names</li>
 *   <li>Format C: Custom property overrides, various blend modes</li>
 * </ul>
 * </p>
 */
public class GenericPbrImporter implements MaterialImporter {

    @Override
    public boolean canHandle(JsonValue json) {
        if (json == null) return false;

        // Format A / B: a "Textures" object with any known PBR texture key
        JsonValue textures = json.get("Textures");
        if (textures != null && textures.isObject()) {
            if (textures.get("PM_Diffuse") != null
                    || textures.get("Albedo") != null
                    || textures.get("Roughness") != null
                    || textures.get("Normal") != null) {
                return true;
            }
        }

        // Format C: Properties with BasePropertyOverrides
        JsonValue properties = json.get("Properties");
        if (properties != null && properties.isObject()) {
            JsonValue overrides = properties.get("BasePropertyOverrides");
            if (overrides != null && overrides.isObject()) return true;
        }

        return false;
    }

    @Override
    public Map<String, Object> parse(JsonValue json) {
        Map<String, Object> settings = new HashMap<>();
        if (json == null) return settings;

        // Textures (Format A: PM_*, Format B: Albedo/Roughness/Normal)
        JsonValue textures = json.get("Textures");
        if (textures != null && textures.isObject()) {
            settings.put("diffusePath", firstString(textures, "PM_Diffuse", "Albedo", "Diffuse"));
            settings.put("normalPath", firstString(textures, "PM_Normals", "Normal"));
            settings.put("rmaPath", firstString(textures, "PM_SpecularMasks", "RMA", "Roughness"));
        }

        // Parameters
        JsonValue params = json.get("Parameters");
        if (params != null && params.isObject()) {
            settings.put("blendMode", params.getInt("BlendMode", 0));
            settings.put("shadingModel", params.getInt("ShadingModel", 0));

            JsonValue scalars = params.get("Scalars");
            if (scalars != null && scalars.isObject()) {
                settings.put("rougnessGamma", scalars.getFloat("RougnessGamma", 10.0f));
                settings.put("zMaskContrast", scalars.getFloat("ZMaskContrast", 5.0f));
                settings.put("refractionDepthBias", scalars.getFloat("RefractionDepthBias", 0.0f));
            }
        }

        // Properties / BasePropertyOverrides
        JsonValue props = json.get("Properties");
        if (props != null && props.isObject()) {
            JsonValue overrides = props.get("BasePropertyOverrides");
            if (overrides != null && overrides.isObject()) {
                settings.put("opacityMaskClipValue", overrides.getFloat("OpacityMaskClipValue", 0.3333f));
                settings.put("ditheredLODTransition", overrides.getBoolean("DitheredLODTransition", true));
            }
        }

        return settings;
    }

    /** Returns the first non-null string value among the given child keys. */
    private static String firstString(JsonValue obj, String... keys) {
        for (String key : keys) {
            JsonValue v = obj.get(key);
            if (v != null && v.isString()) return v.asString();
        }
        return null;
    }
}