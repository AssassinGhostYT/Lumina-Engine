package com.lumina.engine.editor;

/**
 * The main editor interface that manages panels, scenes, and behaviors.
 * The editor is the central class that coordinates between the different
 * editor panels (toolbar, scene tree, inspector, console) and the game engine.
 * 
 * Interfaz principal del editor que gestiona paneles, escenas y comportamientos.
 * El editor es la clase central que coordina entre los diferentes
 * paneles del editor (toolbar, scene tree, inspector, consola) y el motor del juego.
 */
public interface BlockEditor {

    /** The current scene being edited. */
    com.lumina.engine.core.SceneTree getCurrentScene();
    
    /** Set the current scene. */
    void setCurrentScene(com.lumina.engine.core.SceneTree scene);
    
    /** Get the currently selected node. */
    com.lumina.engine.core.Node getSelectedNode();
    
    /** Set the currently selected node. */
    void setSelectedNode(com.lumina.engine.core.Node node);
    
    /** Get the game stage/imp. */
    com.lumina.engine.runtime.Items.StageImp getStageImp();
    
    /** Set the game stage/imp. */
    void setStageImp(com.lumina.engine.runtime.Items.StageImp stageImp);
    
    /** Called when the console output has been updated. */
    void consolaActualizada(String output);
    
    /** Called when a node has been selected in the scene tree. */
    void nodeSelected(com.lumina.engine.core.Node node);
    
    /** Called when properties of a node have been updated. */
    void propertiesUpdated(java.util.Map<String, Object> properties);
}
