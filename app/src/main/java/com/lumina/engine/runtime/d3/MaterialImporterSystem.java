package com.lumina.engine.runtime.d3;

import com.badlogic.gdx.utils.JsonValue;

/**
 * System that manages material importers.
 * Holds the registry and provides convenience methods.
 */
public class MaterialImporterSystem {

    private static MaterialImporterRegistry registry = new MaterialImporterRegistry();

    /** Register an importer at application startup */
    public static void registerImporter(MaterialImporter importer) {
        registry.registerImporter(importer);
    }

    /** Parse a material JSON file using the appropriate importer */
    public static Map<String, Object> parseMaterialFile(FileHandle file) {
        try {
            String json = file.readString();
            JsonValue root = new JsonValue(json);
            return registry.parse(root);
        } catch (Exception e) {
            Gdx.app.error("MaterialImporterSystem", "Failed to parse material file: " + file.fileName(), e);
            return new HashMap<>();
        }
    }

    /** Get the current registry (for advanced usage) */
    public static MaterialImporterRegistry getRegistry() {
        return registry;
    }
}
