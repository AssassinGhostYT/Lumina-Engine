package com.lumina.engine.runtime.d3;

import com.badlogic.gdx.utils.JsonValue;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Registry that automatically detects and uses the appropriate MaterialImporter
 * based on the JSON structure analysis.
 * <p>
 * Importers are registered and the registry tries each one until it finds
 * one that claims it can handle the given JSON structure.
 * </p>
 */
public class MaterialImporterRegistry {

    private final List<MaterialImporter> importers = new ArrayList<>();

    /** Register a new importer */
    public void registerImporter(MaterialImporter importer) {
        importers.add(importer);
    }

    /** Remove an importer */
    public void unregisterImporter(MaterialImporter importer) {
        importers.remove(importer);
    }

    /** Get all registered importers */
    public List<MaterialImporter> getImporters() {
        return new ArrayList<>(importers);
    }

    /** Parse JSON using the appropriate importer.
     * @return the parsed settings (never null; falls back to a basic parse) */
    public Map<String, Object> parse(JsonValue json) {
        for (MaterialImporter importer : importers) {
            if (importer.canHandle(json)) {
                return importer.parse(json);
            }
        }
        // Fallback: basic parsing if no specific importer matches
        return basicParse(json);
    }

    /** Basic fallback parsing - handles generic material structures */
    private Map<String, Object> basicParse(JsonValue json) {
        Map<String, Object> settings = new HashMap<>();
        if (json == null) return settings;

        // Try to extract common texture fields
        JsonValue textures = json.get("Textures");
        if (textures != null && textures.isObject()) {
            String diffuse = firstString(textures, "PM_Diffuse", "Diffuse", "Albedo");
            if (diffuse != null) settings.put("diffusePath", diffuse);

            String normals = firstString(textures, "PM_Normals", "Normal");
            if (normals != null) settings.put("normalPath", normals);
        }

        JsonValue params = json.get("Parameters");
        if (params != null && params.isObject()) {
            settings.put("blendMode", params.getInt("BlendMode", 0));
            settings.put("shadingModel", params.getInt("ShadingModel", 0));
        }

        JsonValue properties = json.get("Properties");
        if (properties != null && properties.isObject()) {
            JsonValue overrides = properties.get("BasePropertyOverrides");
            if (overrides != null && overrides.isObject()) {
                settings.put("opacityMaskClipValue", overrides.getFloat("OpacityMaskClipValue", 0.3333f));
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