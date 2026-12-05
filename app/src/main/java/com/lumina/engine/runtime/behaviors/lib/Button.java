package com.lumina.engine.runtime.behaviors.lib;

import com.lumina.engine.runtime.behaviors.Behavior;
import com.lumina.engine.runtime.behaviors.BlockAnnotation;
import com.lumina.engine.runtime.behaviors.BlockParameter;

/**
 * Button node ported to Lumina visual scripting.
 * Creates a clickable button that can trigger events.
 */
@BlockAnnotation(
    title = "Button",
    label = "Botón",
    desc = "Botón de interfaz que emite un evento al hacer clic",
    category = "UI",
    ret = "void",
    params = {
        @BlockParameter(name = "texto", kind = "text", defaultValue = "\"Presionar\"", description = "Texto del botón"),
        @BlockParameter(name = "ancho", kind = "num", defaultValue = "150", description = "Ancho del botón"),
        @BlockParameter(name = "alto", kind = "num", defaultValue = "50", description = "Alto del botón")
    }
)
public class Button extends Behavior {

    private String texto = "Presionar";
    private float ancho = 150f;
    private float alto = 50f;

    @Override
    public void onStart() {
        // Initialize button
    }

    public String getParam(String name, String defaultValue) {
        switch (name) {
            case "texto": return texto;
            default: return defaultValue;
        }
    }

    public float getFloatParam(String name, float defaultValue) {
        switch (name) {
            case "ancho": return ancho;
            case "alto": return alto;
            default: return defaultValue;
        }
    }

    @Override
    public String getDescription() {
        return "Botón de interfaz que emite evento al hacer clic. Texto: " + getParam("texto", "Presionar");
    }
}
