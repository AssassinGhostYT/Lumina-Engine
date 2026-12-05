package com.lumina.engine.editor.panels;

import com.lumina.engine.editor.BlockEditor;
import com.lumina.engine.core.SceneTree;
import com.lumina.engine.core.Node;

/**
 * Panel base inspirado en Godot que contiene la estructura de paneles.
 * Replica la distribución clásica de Godot:
 * - Panel superior (toolbar)
 * - Panel izquierdo (scene/tree)
 * - Panel derecho (Inspector)
 * - Panel inferior (consola)
 * - Área central de edición
 */
public abstract class GodotPanel {

    // Panel types inspired by Godot
    public enum PanelType {
        TOOLBAR,        // Barra superior
        LEFT_PANEL,     // Panel izquierdo (Scene/Node tree)
        RIGHT_PANEL,    // Panel derecho (Inspector)
        BOTTOM_PANEL,   // Panel inferior (Consola)
        CENTRAL_PANEL   // Área de edición central
    }
    
    protected BlockEditor editor;
    protected PanelType type;
    protected String title;
    protected boolean visible = true;
    
    public GodotPanel(BlockEditor editor, PanelType type, String title) {
        this.editor = editor;
        this.type = type;
        this.title = title;
    }
    
    public PanelType getType() {
        return type;
    }
    
    public String getTitle() {
        return title;
    }
    
    public boolean isVisible() {
        return visible;
    }
    
    public void setVisible(boolean visible) {
        this.visible = visible;
    }
    
    /** Called when panel should draw itself */
    public abstract void draw();
    
    /** Called when panel should handle mouse events */
    public abstract boolean handleMouse(double x, double y, int action);
    
    /** Called when panel should handle keyboard events */
    public abstract boolean handleKey(int key, int action);
}
