package com.lumina.engine.editor;

/**
 * The main editor class that manages panels, scenes, and behaviors.
 * The editor is the central class that coordinates between the different
 * editor panels (toolbar, scene tree, inspector, console) and the game engine.
 * 
 * El editor principal que gestiona paneles, escenas y comportamientos.
 * El editor es la clase central que coordina entre los diferentes
 * paneles del editor (toolbar, scene tree, inspector, consola) y el motor del juego.
 */
public class BlockEditor {
    
    /** The current scene being edited. */
    private com.lumina.engine.core.SceneTree currentScene;
    
    /** The currently selected node. */
    private com.lumina.engine.core.Node selectedNode;
    
    /** Reference to the game stage/imp. */
    private com.lumina.engine.runtime.Items.StageImp stageImp;
    
    /** Creates a new editor instance. */
    public BlockEditor() {
        this.currentScene = null;
        this.selectedNode = null;
        this.stageImp = null;
    }
    
    /** Get the current scene. */
    public com.lumina.engine.core.SceneTree getCurrentScene() {
        return currentScene;
    }
    
    /** Set the current scene. */
    public void setCurrentScene(com.lumina.engine.core.SceneTree scene) {
        this.currentScene = scene;
    }
    
    /** Get the currently selected node. */
    public com.lumina.engine.core.Node getSelectedNode() {
        return selectedNode;
    }
    
    /** Set the currently selected node. */
    public void setSelectedNode(com.lumina.engine.core.Node node) {
        this.selectedNode = node;
    }
    
    /** Get the game stage/imp. */
    public com.lumina.engine.runtime.Items.StageImp getStageImp() {
        return stageImp;
    }
    
    /** Set the game stage/imp. */
    public void setStageImp(com.lumina.engine.runtime.Items.StageImp stageImp) {
        this.stageImp = stageImp;
    }
    
    /** Called when the console output has been updated. */
    public void consolaActualizada(String output) {
        // Update console in the UI
        System.out.println("Console output updated: " + output);
    }
    
    /** Called when a node has been selected in the scene tree. */
    public void nodeSelected(com.lumina.engine.core.Node node) {
        this.selectedNode = node;
        // Notify panels
    }
    
    /** Called when properties of a node have been updated. */
    public void propertiesUpdated(java.util.Map<String, Object> properties) {
        // Default implementation - override in subclasses as needed
    }
}
