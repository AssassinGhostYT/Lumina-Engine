package com.lumina.engine.runtime.behaviors.lib;

import com.lumina.engine.runtime.behaviors.Block;
import com.lumina.engine.runtime.behaviors.BlockAnnotation;
import com.lumina.engine.runtime.behaviors.BlockParameter;

/**
 * Godot-style Button node ported to Lumina visual scripting.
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
public class Button extends Block {

    @Override
    public void execute() {
        // Emite evento de clic en el botón
        String texto = getParam("texto", "Presionar");
        float ancho = getFloatParam("ancho", 150f);
        float alto = getFloatParam("alto", 50f);
        
        // Disparar evento "clicked" que otros nodes puedan escuchar
        getOwner().sendEvent("clicked", texto, ancho, alto);
    }
    
    @Override
    public String getDescription() {
        return "Botón de interfaz que emite evento al hacer clic. Texto: " + getParam("texto", "Presionar");
    }
}
)
