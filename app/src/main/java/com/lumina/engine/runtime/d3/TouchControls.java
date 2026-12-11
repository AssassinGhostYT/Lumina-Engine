package com.lumina.engine.runtime.d3;

import com.badlogic.gdx.Gdx;
import com.badlogic.gdx.graphics.Color;
import com.badlogic.gdx.graphics.GL20;
import com.badlogic.gdx.graphics.glutils.ShapeRenderer;
import com.badlogic.gdx.math.Circle;
import com.badlogic.gdx.math.Vector2;

public final class TouchControls {
    // --- Botón de disparo (floating action button) ---
    private static final float BTN_SIZE = 64f; // 64x64 dp aproximadamente
    private static final float MARGIN = 20f;

    private Circle shootBtnBounds; // área táctil circular
    private boolean shootPressed = false;

    // --- Botón de recarga ---
    private Circle reloadBtnBounds;
    private boolean reloadPressed = false;

    // --- Joystick virtual para movimiento (opcional) ---
    private Circle joystickBgBounds;
    private Circle joystickBallBounds;
    private Vector2 joystickDir = Vector2.Zero; // -1..1 en X e Y
    private boolean joystickActive = false;
    private float joystickRadius = 80f;

    public TouchControls() {
        // Posición del botón de disparo: esquina inferior derecha
        float screenW = Gdx.graphics.getWidth();
        float screenH = Gdx.graphics.getHeight();
        shootBtnBounds = new Circle(
                screenW - BTN_SIZE - MARGIN,
                screenH - BTN_SIZE - MARGIN,
                BTN_SIZE / 2f
        );

        // Posición del botón de recarga: abajo del botón de disparo, alineado a la izquierda
        reloadBtnBounds = new Circle(
                MARGIN,
                MARGIN,
                BTN_SIZE / 2f
        );

        // Joystick: centro de la pantalla
        joystickBgBounds = new Circle(screenW / 2f, screenH / 2f, joystickRadius);
        joystickBallBounds = new Circle(screenW / 2f, screenH / 2f, 30f);
    }

    /** Llama cada frame con el delta de tiempo (no usado directamente aquí, solo para estado). */
    public void update(float delta) {
        // No acumulamos tiempo; los estados se leen por isPressed / getDir
    }

    /** Called cuando el usuario toca la pantalla en (x, y) (pantalla en píxeles). */
    public void touchDown(int x, int y) {
        if (shootBtnBounds.contains(x, y)) {
            shootPressed = true;
        } else if (reloadBtnBounds.contains(x, y)) {
            reloadPressed = true;
        } else {
            // Posible activación de joystick
            if (joystickBgBounds.contains(x, y)) {
                joystickActive = true;
                joystickDir.set(
                        (x - joystickBgBounds.center.x) / joystickRadius,
                        (y - joystickBgBounds.center.y) / joystickRadius
                );
                // Clamp a -1..1
                if (joystickDir.len() > 1f) {
                    joystickDir.scl(1f / joystickDir.len());
                }
            }
        }
    }

    /** Called cuando el usuario suelta el dedo. */
    public void touchUp(int x, int y) {
        shootPressed = false;
        reloadPressed = false;
        joystickActive = false;
        joystickDir.set(0, 0);
    }

    /** Called cuando el usuario Arrastra el dedo (para joystick). */
    public void touchDragged(int x, int y) {
        if (!joystickActive) return;
        joystickDir.set(
                (x - joystickBgBounds.center.x) / joystickRadius,
                (y - joystickBgBounds.center.y) / joystickRadius
        );
        if (joystickDir.len() > 1f) {
            joystickDir.scl(1f / joystickDir.len());
        }
    }

    /** GETTERS */

    public boolean isShootPressed() { return shootPressed; }
    public boolean isReloadPressed() { return reloadPressed; }
    public Vector2 getJoystickDir() { return joystickDir.cpy(); }
    public boolean isJoystickActive() { return joystickActive; }
}
