package com.lumina.engine.runtime.behaviors.lib;

import com.lumina.engine.runtime.behaviors.Behavior;
import com.lumina.engine.runtime.behaviors.BlockAnnotation;
import com.lumina.engine.runtime.behaviors.BlockParameter;

 /**
 * Player/CharacterBody2D node ported to Lumina visual scripting.
 * Player character con movimiento y física básica.
 */
@BlockAnnotation(
    title = "Player",
    label = "Jugador",
    desc = "Personaje jugable con movimiento y física básica.",
    category = "Characters",
    ret = "void",
    params = {
        @BlockParameter(name = "velocidad", kind = "num", defaultValue = "200", description = "Velocidad de movimiento"),
        @BlockParameter(name = "salto", kind = "num", defaultValue = "400", description = "Fuerza del salto"),
        @BlockParameter(name = "rótulo", kind = "text", defaultValue = "\"Jugador\"", description = "Identificador del jugador")
    }
)
public class Player extends Behavior {

    private float velocidad = 200f;
    private float salto = 400f;
    private String rótulo = "Jugador";

    @Override
    public void onStart() {
        // Initialize player
    }

    public String getParam(String name, String defaultValue) {
        switch (name) {
            case "rótulo": return rótulo;
            default: return defaultValue;
        }
    }

    public float getFloatParam(String name, float defaultValue) {
        switch (name) {
            case "velocidad": return velocidad;
            case "salto": return salto;
            default: return defaultValue;
        }
    }

    // Element reference - in real usage this would be set by the engine
    public Object getOwner() {
        return null; // Placeholder - actual element reference
    }

    @Override
    public String getDescription() {
        return "Personaje jugable con movimiento y física. Velocidad: " + getFloatParam("velocidad", 200) + ", Salto: " + getFloatParam("salto", 400);
    }
}
