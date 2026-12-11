package com.lumina.engine.runtime.d3;

/**
 * State machine para las animaciones de un modelo 3D.
 * Transiciones soportadas:
 *   idle  <->  run  <->  reload
 *
 * Usa los nombres de animación definidos en Object3DDef.Animation_Idle,
 * Object3DDef.Animation_Run, Object3DDef.Animation_Reload.
 *
 * El caller (ej. un Controlador de entidad o WeaponComponent) debe llamar a
 * update(delta) cada frame y setState(newState) cuando cambie el estado.
 */
public final class AnimationStateMachine {
    // Estados posibles
    public static final String STATE_IDLE = "idle";
    public static final String STATE_RUN  = "run";
    public static final String STATE_RELOAD = "reload";
    public static final String STATE_NONE = ""; // ninguno / inicial

    private String currentState = STATE_NONE;
    private float stateTime = 0f;

    // Nombres de animación provistos por Object3DDef (pueden ser "")
    private final String idleAnimName;
    private final String runAnimName;
    private final String reloadAnimName;

    // Referencia al modelo (sceneAsset) para poder obtener las animaciones reales
    private final net.mgsx.gltf.scene3d.scene.SceneAsset sceneAsset;

    // Callback opcional: cuándo cambia de estado
    public java.util.function.Consumer<String> onStateChange;

    public AnimationStateMachine(net.mgsx.gltf.scene3d.scene.SceneAsset sceneAsset,
                                 String idleAnimName, String runAnimName, String reloadAnimName) {
        this.sceneAsset = sceneAsset;
        this.idleAnimName = idleAnimName != null ? idleAnimName : "";
        this.runAnimName  = runAnimName != null ? runAnimName : "";
        this.reloadAnimName = reloadAnimName != null ? reloadAnimName : "";
        // Empezamos en idle si hay una animación idle definida, sino none
        if (!idleAnimName.isEmpty()) setState(STATE_IDLE);
        else setState(STATE_NONE);
    }

    /** Llena stateTime y actualiza el controlador de animación. */
    public void update(float delta) {
        if (currentState.equals(STATE_NONE)) {
            stateTime = 0f;
            return;
        }
        stateTime += delta;
        // Aquí sería donde se llama al AnimationController de libgdx con stateTime
        // Por ahora solo acumulamos time; el caller usará getStateTime() si lo necesita.
    }

    /** Cambia de estado. Emite onStateChange si es diferente al actual. */
    public void setState(String newState) {
        if (newState == null) return;
        if (currentState == null || !currentState.equals(newState)) {
            String old = currentState;
            currentState = newState;
            if (onStateChange != null) onStateChange.accept(newState);
            // Gdx.app.log("AnimSM", "State change: " + old + " -> " + newState);
        }
    }

    /** Devuelve el estado actual. */
    public String getState() { return currentState; }

    /** Devuelve el tiempo acumulado en el estado actual (útil para el controller). */
    public float getStateTime() { return stateTime; }

    /** Devuelve el nombre de la animación asociada al estado actual. */
    public String getCurrentAnimName() {
        switch (currentState) {
            case STATE_RUN:  return runAnimName.isEmpty() ? "" : runAnimName;
            case STATE_RELOAD: return reloadAnimName.isEmpty() ? "" : reloadAnimName;
            case STATE_IDLE: return idleAnimName.isEmpty() ? "" : idleAnimName;
            default: return "";
        }
    }

    /** Si el modelo tiene animation clips cargados por gdx-gltf, esto devuelve los ids.
     * El caller puede usarlos con AnimationController. */
    public String[] getClipIds() {
        if (sceneAsset == null || sceneAsset.scene == null || sceneAsset.scene.model == null) return null;
        java.util.ArrayList<String> ids = new java.util.ArrayList<>();
        for (int i = 0; i < sceneAsset.scene.model.animations.size; i++) {
            ids.add(sceneAsset.scene.model.animations.get(i).id);
        }
        return ids.isEmpty() ? null : ids.toArray(new String[0]);
    }
}
