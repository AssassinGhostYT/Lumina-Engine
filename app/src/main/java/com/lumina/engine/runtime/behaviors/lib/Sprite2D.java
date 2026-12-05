package com.lumina.engine.runtime.behaviors.lib;

import com.lumina.engine.runtime.behaviors.Behavior;
import com.lumina.engine.runtime.behaviors.BlockAnnotation;
import com.lumina.engine.runtime.behaviors.BlockParameter;

/**
 * Sprite2D node ported to Lumina visual scripting.
 * Displays a 2D sprite/texture.
 */
@BlockAnnotation(
    title = "Sprite2D",
    label = "Sprite 2D",
    desc = "Muestra una textura o imagen en 2D",
    category = "Graphics",
    ret = "void",
    params = {
        @BlockParameter(name = "textura", kind = "text", defaultValue = "\"res://logo.png\"", description = "Ruta de la textura"),
        @BlockParameter(name = "ancho", kind = "num", defaultValue = "64", description = "Ancho del sprite"),
        @BlockParameter(name = "alto", kind = "num", defaultValue = "64", description = "Alto del sprite"),
        @BlockParameter(name = "offsetX", kind = "num", defaultValue = "0", description = "Offset X"),
        @BlockParameter(name = "offsetY", kind = "num", defaultValue = "0", description = "Offset Y")
    }
)
public class Sprite2D extends Behavior {

    private String textura = "res://logo.png";
    private float ancho = 64f;
    private float alto = 64f;
    private float offsetX = 0f;
    private float offsetY = 0f;

    @Override
    public void onStart() {
        // Initialize sprite
    }

    public String getParam(String name, String defaultValue) {
        switch (name) {
            case "textura": return textura;
            default: return defaultValue;
        }
    }

    public float getFloatParam(String name, float defaultValue) {
        switch (name) {
            case "ancho": return ancho;
            case "alto": return alto;
            case "offsetX": return offsetX;
            case "offsetY": return offsetY;
            default: return defaultValue;
        }
    }

    // Element reference - in real usage this would be set by the engine
    public Object getOwner() {
        return null; // Placeholder - actual element reference
    }

    @Override
    public String getDescription() {
        return "Muestra una textura o imagen en 2D. Ruta: " + getParam("textura", "res://logo.png");
    }
}
