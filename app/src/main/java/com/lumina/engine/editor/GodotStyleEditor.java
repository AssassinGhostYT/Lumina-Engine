package com.lumina.engine.editor;

import com.lumina.engine.editor.panels.*;
import java.util.HashMap;
import java.util.Map;

/**
 * Editor principal inspirado en Godot que contiene y organiza todos los panels.
 * Replica la distribución clásica de Godot en la ventana del editor.
 */
public class GodotStyleEditor {

    // Los 5 panels principales de Godot
    private GodotPanel toolbarPanel;
    private GodotPanel sceneTreePanel;
    private GodotPanel inspectorPanel;
    private GodotPanel consolePanel;
    private GodotPanel centralPanel; // Área de edición central
    
    // Estado actual
    private Node selectedNode = null;
    private SceneTree currentScene = null;
    
    public GodotStyleEditor() {
        // Inicializar todos los panels en el orden de Godot
        this.toolbarPanel = new ToolbarPanel(this);
        this.sceneTreePanel = new SceneTreePanel(this);
        this.inspectorPanel = new InspectorPanel(this);
        this.consolePanel = new ConsolePanel(this);
        
        // El panel central no es un GodotPanel, es el área de edición propia
        this.centralPanel = null;
    }
    
    /** Inicializar la escena */
    public void initScene(SceneTree scene) {
        this.currentScene = scene;
        if (sceneTreePanel != null) {
            sceneTreePanel.setSceneTree(scene);
        }
    }
    
    /** Establecer el nodo seleccionado (se llama cuando el usuario selecciona un nodo en el panel de escena) */
    public void nodeSelected(Node node) {
        this.selectedNode = node;
        if (inspectorPanel != null) {
            inspectorPanel.setSelectedNode(node);
        }
        if (consolePanel != null) {
            consolePanel.log("Nodo seleccionado: " + (node != null ? node.getName() : "Ninguno"));
        }
    }
    
    /** Actualizar propiedades mostradas */
    public void propertiesUpdated(Map<String, Object> properties) {
        // Mostrar propiedades en el inspector
        if (consolePanel != null) {
            consolePanel.log("Propiedades actualizadas: " + properties.size() + " propiedades");
        }
    }
    
    /** Obtener panel tipo */
    public GodotPanel getPanel(PanelType type) {
        switch (type) {
            case TOOLBAR:
                return toolbarPanel;
            case LEFT_PANEL:
                return sceneTreePanel;
            case RIGHT_PANEL:
                return inspectorPanel;
            case BOTTOM_PANEL:
                return consolePanel;
            default:
                return null;
        }
    }
    
    /** Dibujar todos los panels en el orden de Godot */
    public void drawAllPanels() {
        // 1. Panel superior (Toolbar)
        if (toolbarPanel != null) {
            toolbarPanel.draw();
        }
        
        // 2. Panel izquierdo (Scene Tree)
        if (sceneTreePanel != null) {
            sceneTreePanel.draw();
        }
        
        // 3. Panel central (Área de edición)
        // Note: centralPanel no extiende GodotPanel, es el área de dibujo propio
        drawCentralArea();
        
        // 4. Panel derecho (Inspector)
        if (inspectorPanel != null) {
            inspectorPanel.draw();
        }
        
        // 5. Panel inferior (Console)
        if (consolePanel != null) {
            consolePanel.draw();
        }
    }
    
    /** Dibujar el área central de edición */
    private void drawCentralArea() {
        System.out.println("--- Área de Edición Central ---");
        if (currentScene != null) {
            System.out.println("Escena actual: " + currentScene.getName());
            System.out.println("Nodos en escena: " + currentScene.getRoot().getChildren().size());
        } else {
            System.out.println("No hay escena cargada");
        }
        System.out.println("Modo: Edición de Nodo - " + (selectedNode != null ? selectedNode.getName() : "Ninguno"));
        System.out.println("--- Fin del Área Central ---");
    }
    
    /** Manejar evento de nodo seleccionado desde cualquier panel */
    public void onNodeSelected(Node node) {
        nodeSelected(node);
    }
    
    /** Manejar evento de property update */
    public void onPropertiesUpdated(Map<String, Object> properties) {
        propertiesUpdated(properties);
    }
    
    /** Obtener nodo seleccionado */
    public Node getSelectedNode() {
        return selectedNode;
    }
    
    /** Obtener escena actual */
    public SceneTree getCurrentScene() {
        return currentScene;
    }
}
