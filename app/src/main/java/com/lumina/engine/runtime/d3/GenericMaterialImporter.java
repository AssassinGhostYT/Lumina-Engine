package com.lumina.engine.runtime.d3;

import com.badlogic.gdx.Gdx;
import com.badlogic.gdx.files.FileHandle;
import com.badlogic.gdx.utils.JsonReader;
import com.badlogic.gdx.utils.JsonValue;

import java.util.HashMap;
import java.util.Map;

/**
 * Generic material JSON importer.
 * Parses material definition JSON files and creates Lumina Engine material settings.
 * Supports standard material parameters found in modern 3D engines.
 * <p>
 * Example JSON structure supported:
 * {
 *   "Textures": { "PM_Diffuse": "...", "PM_Normals": "...", ... },
 *   "Parameters": { "BlendMode": 0, "ShadingModel": 0, "Scalars": {...} },
 *   "Properties": { "PhysMaterial": {...}, "BasePropertyOverrides": {...} }
 * }
 * </p>
 */
public class GenericMaterialImporter {

    /** Parse material parameters JSON and return a map of settings */
    public static Map<String, Object> parseMaterialParameters(JsonValue params) {
        Map<String, Object> settings = new HashMap<>();
        if (params == null) return settings;

        // Blend mode / shading model
        settings.put("blendMode", params.getInt("BlendMode", 0));
        settings.put("shadingModel", params.getInt("ShadingModel", 0));

        // Scalars
        JsonValue scalars = params.get("Scalars");
        if (scalars != null && scalars.isObject()) {
            settings.put("zMaskContrast", scalars.getFloat("ZMaskContrast", 5.0f));
            settings.put("zMaskPowerMultiplier", scalars.getFloat("ZMaskPowerMultiplier", 1.0f));
            settings.put("refractionDepthBias", scalars.getFloat("RefractionDepthBias", 0.0f));
        }

        // BasePropertyOverrides (may live under Parameters.Properties)
        JsonValue properties = params.get("Properties");
        if (properties != null && properties.isObject()) {
            JsonValue overrides = properties.get("BasePropertyOverrides");
            if (overrides != null && overrides.isObject()) {
                settings.put("ditheredLODTransition", overrides.getBoolean("DitheredLODTransition", true));
                settings.put("opacityMaskClipValue", overrides.getFloat("OpacityMaskClipValue", 0.3333f));
            }
        }

        return settings;
    }

    /** Parse texture references from JSON Textures section.
     * @return array of texture paths: [diffuse, normal, rma] (missing entries omitted) */
    public static String[] parseTexturePaths(JsonValue textures) {
        if (textures == null) return new String[0];

        java.util.List<String> paths = new java.util.ArrayList<>();
        String diffuse = firstString(textures, "PM_Diffuse", "Albedo", "Diffuse");
        if (diffuse != null) paths.add(diffuse);
        String normals = firstString(textures, "PM_Normals", "Normal");
        if (normals != null) paths.add(normals);
        String rma = firstString(textures, "PM_SpecularMasks", "RMA");
        if (rma != null) paths.add(rma);

        return paths.toArray(new String[0]);
    }

    /** Parse full material JSON and extract all settings */
    public static Map<String, Object> parseMaterialJson(FileHandle file) {
        Map<String, Object> result = new HashMap<>();

        try {
            String json = file.readString();
            JsonValue root = new JsonReader().parse(json);

            if (root != null) {
                // Parse textures
                JsonValue textures = root.get("Textures");
                if (textures != null && textures.isObject()) {
                    result.put("diffusePath", firstString(textures, "PM_Diffuse", "Albedo", "Diffuse"));
                    result.put("normalPath", firstString(textures, "PM_Normals", "Normal"));
                    result.put("rmaPath", firstString(textures, "PM_SpecularMasks", "RMA"));
                }

                // Parse parameters
                JsonValue params = root.get("Parameters");
                if (params != null && params.isObject()) {
                    result.putAll(parseMaterialParameters(params));
                }
            }
        } catch (Exception e) {
            if (Gdx.app != null) {
                Gdx.app.error("GenericMaterialImporter", "Failed to parse material JSON: " + file.name(), e);
            }
        }

        return result;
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