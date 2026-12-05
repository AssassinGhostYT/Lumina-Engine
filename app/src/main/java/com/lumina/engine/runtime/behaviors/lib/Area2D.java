package com.lumina.engine.runtime.behaviors.lib;

import com.lumina.engine.runtime.behaviors.Behavior;
import com.lumina.engine.runtime.behaviors.BlockAnnotation;
import com.lumina.engine.runtime.behaviors.BlockParameter;

/**
 * Area2D node ported to Lumina visual scripting.
 * Área de detección para colisiones y activación de eventos.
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
public class Area2D extends Behavior {

    private float tamaño = 50f;
    private String módulo = "area";
    private boolean detectar_enemigos = false;
    private boolean detectar_jugador = true;

    @Override
    public void onStart() {
        // Initialize area
    }

    public String getParam(String name, String defaultValue) {
        switch (name) {
            case "módulo": return módulo;
            default: return defaultValue;
        }
    }

    public boolean getBoolParam(String name, boolean defaultValue) {
        switch (name) {
            case "detectar_enemigos": return detectar_enemigos;
            case "detectar_jugador": return detectar_jugador;
            default: return defaultValue;
        }
    }

    // Element reference - in real usage this would be set by the engine
    public Object getOwner() {
        return null; // Placeholder - actual element reference
    }

    @Override
    public String getDescription() {
        return "Área de detección: tamaño=" + tamaño + ", módulo=" + módulo + ", detecta enemigos=" + detectar_enemigos;
    }
}
