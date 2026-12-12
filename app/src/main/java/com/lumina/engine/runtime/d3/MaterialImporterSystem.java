package com.lumina.engine.runtime.d3;

import com.badlogic.gdx.Gdx;
import com.badlogic.gdx.files.FileHandle;
import com.badlogic.gdx.utils.JsonReader;
import com.badlogic.gdx.utils.JsonValue;

import java.util.HashMap;
import java.util.Map;

/**
 * System that manages material importers.
 * Holds the registry and provides convenience methods.
 */
public class MaterialImporterSystem {

    private static MaterialImporterRegistry registry = new MaterialImporterRegistry();

    static {
        // Generic PBR material JSON is the default format; other importers can
        // be registered later from application startup.
        registry.registerImporter(new GenericPbrImporter());
    }

    /** Register an importer at application startup */
    public static void registerImporter(MaterialImporter importer) {
        registry.registerImporter(importer);
    }

    /** Parse a material JSON file using the appropriate importer */
    public static Map<String, Object> parseMaterialFile(FileHandle file) {
        try {
            String json = file.readString();
            JsonValue root = new JsonReader().parse(json);
            return registry.parse(root);
        } catch (Exception e) {
            if (Gdx.app != null) {
                Gdx.app.error("MaterialImporterSystem", "Failed to parse material file: " + file.name(), e);
            }
            return new HashMap<>();
        }
    }

    /** Get the current registry (for advanced usage) */
    public static MaterialImporterRegistry getRegistry() {
        return registry;
    }
}