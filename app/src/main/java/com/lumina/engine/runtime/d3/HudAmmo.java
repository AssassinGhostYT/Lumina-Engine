package com.lumina.engine.runtime.d3;

import com.badlogic.gdx.Gdx;
import com.badlogic.gdx.graphics.Color;
import com.badlogic.gdx.graphics.GL20;
import com.badlogic.gdx.graphics.g2d.BitmapFont;
import com.badlogic.gdx.graphics.g2d.GlyphLayout;
import com.badlogic.gdx.graphics.g2d.SpriteBatch;

/** Dibuja en pantalla la munición actual/reserva tipo "30/90". */
public final class HudAmmo {
    private static final String TAG = "HudAmmo";

    private final BitmapFont font;
    private final GlyphLayout layout = new GlyphLayout();

    private int currentAmo = 0;
    private int reserveAmo = 0;

    private float x, y; // posición en pantalla (dp)

    private boolean enabled = true;

    public HudAmmo(BitmapFont font) {
        this.font = font;
        // Posición por defecto: esquina superior izquierda, 10dp del borde
        this.x = 10f;
        this.y = font.getCapHeight() + 10f; // un poco arriba de la altura de la letra
    }

    /** Llama cada frame con el estado actual del arma. */
    public void update(int currentAmo, int reserveAmo) {
        this.currentAmo = currentAmo;
        this.reserveAmo = reserveAmo;
    }

    /** Marca el HUD como deshabilitado (por ejemplo, en menús). */
    public void setEnabled(boolean enabled) { this.enabled = enabled; }

    /** Called by the renderer (SpriteBatch). */
    public void render(SpriteBatch batch) {
        if (!enabled) return;
        String text = currentAmo + "/" + reserveAmo;
        layout.setText(font, text);
        // Convertir dp a píxeles si es necesario; aquí usamos valores directos asumiendo densidad media.
        font.draw(batch, text, x, y);
    }
}
