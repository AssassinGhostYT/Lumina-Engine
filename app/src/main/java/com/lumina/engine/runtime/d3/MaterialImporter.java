package com.lumina.engine.runtime.d3;

import com.badlogic.gdx.utils.JsonValue;

import java.util.Map;

/**
 * Interface for material JSON importers.
 * Each importer knows how to parse a specific material JSON format
 * and convert it to Lumina Engine material settings.
 */
public interface MaterialImporter {

    /** Returns true if this importer can handle the given JSON structure */
    boolean canHandle(JsonValue json);

    /** Parse the JSON and return Lumina Engine material settings */
    Map<String, Object> parse(JsonValue json);
}