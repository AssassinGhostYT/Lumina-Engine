package com.lumina.engine.runtime.d3;

import com.badlogic.gdx.Gdx;
import com.badlogic.gdx.graphics.Color;
import com.badlogic.gdx.graphics.Material;
import com.badlogic.gdx.graphics.Mesh;
import com.badlogic.gdx.graphics.glutils.ShaderProgram;
import com.badlogic.gdx.files.FileHandle;
import com.badlogic.gdx.utils.JsonValue;
import com.badlogic.gdx.utils.SerializationException;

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

        // Blend mode
        int blendMode = params.get("BlendMode", 0);
        settings.put("blendMode", blendMode);

        // Shading model
        int shadingModel = params.get("ShadingModel", 0);
        settings.put("shadingModel", shadingModel);

        // Scalars
        JsonValue scalars = params.get("Scalars");
        if (scalars != null && scalars.isObject()) {
            settings.put("zMaskContrast", scalars.get("ZMaskContrast", 5.0f));
            settings.put("zMaskPowerMultiplier", scalars.get("ZMaskPowerMultiplier", 1.0f));
            settings.put("refractionDepthBias", scalars.get("RefractionDepthBias", 0.0f));
        }

        // Colors (empty by default, can be extended)
        JsonValue colors = params.get("Colors");
        if (colors != null && colors.isObject()) {
            // Placeholder for future color parsing
        }

        // Parse BasePropertyOverrides
        JsonValue props = params.get("Properties", JsonValue.Value.nullType).get("BasePropertyOverrides");
        if (props != null && props.isObject()) {
            settings.put("ditheredLODTransition", props.get("DitheredLODTransition", true));
            settings.put("opacityMaskClipValue", props.get("OpacityMaskClipValue", 0.3333f));
        }

        return settings;
    }

    /** Parse texture references from JSON Textures section */
    public static String[] parseTexturePaths(JsonValue textures) {
        if (textures == null) return new String[0];

        HashMap<String, String> texMap = new HashMap<>();

        // Use PM_ prefixed textures first, fall back to generic names
        String diffuse = textures.get("PM_Diffuse") != null ? textures.get("PM_Diffuse").asString()
                : textures.get("Diffuse") != null ? textures.get("Diffuse").asString() : null;
        if (diffuse != null) texMap.put("diffuse", diffuse);

        String normals = textures.get("PM_Normals") != null ? textures.get("PM_Normals").asString()
                : textures.get("Normal") != null ? textures.get("Normal").asString() : null;
        if (normals != null) texMap.put("normal", normals);

        String rma = textures.get("PM_SpecularMasks") != null ? textures.get("PM_SpecularMasks").asString()
                : null;
        if (rma != null) texMap.put("rma", rma);

        String[] result = new String[texMap.size()];
        int i = 0;
        for (String key : texMap.keySet()) {
            result[i++] = texMap.get(key);
        }
        return result;
    }

    /** Parse full material JSON and extract all settings */
    public static Map<String, Object> parseMaterialJson(FileHandle file) {
        Map<String, Object> result = new HashMap<>();

        try {
            String json = file.readString();
            JsonValue root = new JsonValue(json);

            if (root != null) {
                // Parse textures
                JsonValue textures = root.get("Textures");
                if (textures != null) {
                    String[] texPaths = parseTexturePaths(textures);
                    result.put("diffusePath", texPaths.length > 0 ? texPaths[0] : null);
                    result.put("normalPath", texPaths.length > 1 ? texPaths[1] : null);
                    result.put("rmaPath", texPaths.length > 2 ? texPaths[2] : null);
                }

                // Parse parameters
                JsonValue params = root.get("Parameters");
                if (params != null) {
                    Map<String, Object> pSettings = parseMaterialParameters(params);
                    result.putAll(pSettings);
                }

                // Extract blend mode for quick access
                if (params != null) {
                    result.put("blendMode", params.get("BlendMode", 0));
                }
            }
        } catch (Exception e) {
            Gdx.app.error("GenericMaterialImporter", "Failed to parse material JSON: " + file.fileName(), e);
        }

        return result;
    }
}
