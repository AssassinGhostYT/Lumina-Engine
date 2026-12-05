package com.lumina.engine.runtime.behaviors.lib;

import com.lumina.engine.runtime.behaviors.Block;
import com.lumina.engine.runtime.behaviors.BlockAnnotation;
import com.lumina.engine.runtime.behaviors.BlockParameter;

/**
 * Godot-style Area2D node ported to Lumina visual scripting.
 * Área de detección para colisiones, zonas activables, etc.
 */
@BlockAnnotation(
    title = "Area2D",
    label = "Área 2D",
    desc = "Área de detección para colisiones y activación de eventos",
    category = "Physics",
    ret = "void",
    params = {
        @BlockParameter(name = "tamaño", kind = "num", defaultValue = "50", description = "Tamaño del área (radio/dimension)"),
        @BlockParameter(name = "módulo", kind = "text", defaultValue = "\"area\"", description = "Módulo/Tag del área"),
        @BlockParameter(name = "detectar_enemigos", kind = "bool", defaultValue = "false", description = "¿Detecta enemigos?"),
        @BlockParameter(name = "detectar_jugador", kind = "bool", defaultValue = "true", description = "¿Detecta jugador?")
}
)
public class Area2D extends Block {

    @Override
    public void execute() {
        float tamaño = getFloatParam("tamaño", 50f);
        String módulo = getParam("módulo", "area");
        boolean detectar_enemigos = getBoolParam("detectar_enemigos", false);
        boolean detectar_jugador = getBoolParam("detectar_jugador", true);
        
        // Configurar área de detección
        getOwner().setAreaSize(tamaño);
        getOwner().setAreaTag(modulo);
        getOwner().setDetectEnemies(detectar_enemigos);
        getOwner().setDetectPlayer(detectar_jugador);
        
        // Emitir evento de área configurada
        getOwner().sendEvent("area_configured", tamaño, módulo, detectar_enemigos, detectar_jugador);
    }
    
    @Override
    public String getDescription() {
        return "Área de detección: tamaño=" + getFloatParam("tamaño", 50) + ", módulo=" + getParam("módulo", "area") + ", detecta enemigos=" + isBoolParam("detectar_enemigos", false);
    }
}
)
