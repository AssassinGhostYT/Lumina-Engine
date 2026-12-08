package com.lumina.engine.runtime;

import com.lumina.engine.runtime.Items.StageImp;

/**
 * Base class for Godot-style autoload singletons. Add the class in Project Settings -> Autoload and it is
 * created once per game process (not once per scene) before the first scene script runs.
 */
public abstract class AutoloadScript {
    /** The scene that was running when the autoload was created. */
    public StageImp stage;

    public void create() {}
    public void update(float delta) {}
    public void pause() {}
    public void resume() {}
    public void destroy() {}
}
