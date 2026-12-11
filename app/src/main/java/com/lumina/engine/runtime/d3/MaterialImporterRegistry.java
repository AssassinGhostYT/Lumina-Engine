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
     * @return null if no importer can handle the structure */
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

        // Try to extract common fields
        JsonValue textures = json.get("Textures");
        if (textures != null && textures.isObject()) {
            String diffuse = textures.get("PM_Diffuse") != null ? textures.get("PM_Diffuse").asString()
                    : textures.get("Diffuse") != null ? textures.get("Diffuse").asString() : null;
            if (diffuse != null) settings.put("diffusePath", diffuse);

            String normals = textures.get("PM_Normals") != null ? textures.get("PM_Normals").asString()
                    : textures.get("Normal") != null ? textures.get("Normal").asString() : null;
            if (normals != null) settings.put("normalPath", normals);
        }

        JsonValue params = json.get("Parameters");
        if (params != null) {
            settings.put("blendMode", params.get("BlendMode", 0));
            settings.put("shadingModel", params.get("ShadingModel", 0));
        }

        JsonValue props = json.get("Properties", JsonValue.Value.nullType).get("BasePropertyOverrides");
        if (props != null && props.isObject()) {
            settings.put("opacityMaskClipValue", props.get("OpacityMaskClipValue", 0.3333f));
        }

        return settings;
    }
}
