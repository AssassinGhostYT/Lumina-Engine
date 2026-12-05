package com.lumina.engine.runtime.behaviors.lib;

import com.lumina.engine.runtime.behaviors.Block;
import com.lumina.engine.runtime.behaviors.BlockAnnotation;
import com.lumina.engine.runtime.behaviors.BlockParameter;

/**
 * Godot-style Sprite2D node ported to Lumina visual scripting.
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
public class Sprite2D extends Block {

    @Override
    public void execute() {
        String textura = getParam("textura", "res://logo.png");
        float ancho = getFloatParam("ancho", 64f);
        float alto = getFloatParam("alto", 64f);
        float offsetX = getFloatParam("offsetX", 0f);
        float offsetY = getFloatParam("offsetY", 0f);
        
        // Configurar sprite en el nodo padre
        getOwner().setTexture(textura);
        getOwner().setSize(ancho, alto);
        getOwner().setOffset(offsetX, offsetY);
        
        // Emitir evento de setup completado
        getOwner().sendEvent("sprite_ready", textura, ancho, alto);
    }
    
    @Override
    public String getDescription() {
        return "Muestra una textura o imagen en 2D. Ruta: " + getParam("textura", "res://logo.png");
    }
}
)
