package com.lumina.engine.runtime.behaviors.lib;

import com.lumina.engine.runtime.behaviors.Block;
import com.lumina.engine.runtime.behaviors.BlockAnnotation;
import com.lumina.engine.runtime.behaviors.BlockParameter;

/**
 * Godot-style Player/CharacterBody2D node ported to Lumina visual scripting.
 * Player character con movimiento y física básica.
 */
@BlockAnnotation(
    title = "Player",
    label = "Jugador",
    desc = "Personaje jugable con movimiento y detección de colisiones",
    category = "Characters",
    ret = "void",
    params = {
        @BlockParameter(name = "velocidad", kind = "num", defaultValue = "200", description = "Velocidad de movimiento"),
        @BlockParameter(name = "salto", kind = "num", defaultValue = "400", description = "Fuerza del salto"),
        @BlockParameter(name = "rótulo", kind = "text", defaultValue = "\"Jugador\"", description = "Identificador del jugador")
}
)
public class Player extends Block {

    @Override
    public void execute() {
        float velocidad = getFloatParam("velocidad", 200f);
        float salto = getFloatParam("salto", 400f);
        String rótulo = getParam("rótulo", "Jugador");
        
        // Configurar propiedades del jugador
        getOwner().setVelocity(velocidad);
        getOwner().setJumpForce(salto);
        getOwner().setLabel(rótulo);
        
        // Emitir evento de jugador listo
        getOwner().sendEvent("player_ready", velocidad, salto, rótulo);
    }
    
    @Override
    public String getDescription() {
        return "Personaje jugable con movimiento y física. Velocidad: " + getFloatParam("velocidad", 200) + ", Salto: " + getFloatParam("salto", 400);
    }
}
)
