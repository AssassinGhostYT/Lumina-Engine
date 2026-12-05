package com.lumina.engine.editor;

import com.lumina.engine.editor.panels.*;
import java.util.HashMap;
import java.util.Map;

/**
 * Editor principal que contiene y organiza todos los panels.
 * Replica la distribución clásica en la ventana del editor.
 * Implementa BlockEditor para integrarse en el sistema de editor de Lumina.
 */
public class StyleEditor implements BlockEditor {

    // Los 5 panels principales
    private ToolbarPanel toolbarPanel;
    private SceneTreePanel sceneTreePanel;
    private InspectorPanel inspectorPanel;
    private ConsolePanel consolePanel;
    private Panel centralPanel; // Área de edición central
    
    // Estado actual
    private Node selectedNode = null;
    private SceneTree currentScene = null;
    
    public StyleEditor() {
        // Inicializar todos los panels en el orden clásico
        this.toolbarPanel = new ToolbarPanel(this);
        this.sceneTreePanel = new SceneTreePanel(this);
        this.inspectorPanel = new InspectorPanel(this);
        this.consolePanel = new ConsolePanel(this);
        
        // El panel central no es un Panel, es el área de edición propia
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
    public Panel getPanel(PanelType type) {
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
    
    /** Dibujar todos los panels en orden clásica con distribución optimizada */
    public void drawAllPanels() {
        // 1. Panel superior (Toolbar) - Barra superior del editor
        if (toolbarPanel != null) {
            toolbarPanel.draw();
        }
        
        // 2. Panel izquierdo (Scene Tree) - Panel lateral mínimo
        if (sceneTreePanel != null) {
            // Resumen compacto del árbol de escenas
            sceneTreePanel.draw();
        }
        
        // 3. Panel central (Área de edición) - Área principal de trabajo
        drawCentralArea();
        
        // 4. Panel derecho (Inspector) - Panel de propiedades
        if (inspectorPanel != null) {
            inspectorPanel.draw();
        }
        
        // 5. Panel inferior (Console) - Consola de salida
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

    // --- Bloque BlockEditor interface methods ---
    
    private com.lumina.engine.core.SceneTree currentSceneProp;
    
    private com.lumina.engine.core.Node selectedNodeProp;
    
    private com.lumina.engine.runtime.Items.StageImp stageImp;
    
    @Override
    public void init() {
        this.currentSceneProp = null;
        this.selectedNodeProp = null;
        this.stageImp = null;
    }
    
    @Override
    public com.lumina.engine.core.SceneTree getCurrentScene() {
        return currentSceneProp;
    }
    
    @Override
    public void setCurrentScene(com.lumina.engine.core.SceneTree scene) {
        this.currentSceneProp = scene;
    }
    
    @Override
    public com.lumina.engine.core.Node getSelectedNode() {
        return selectedNodeProp;
    }
    
    @Override
    public void setSelectedNode(com.lumina.engine.core.Node node) {
        this.selectedNodeProp = node;
    }
    
    @Override
    public com.lumina.engine.runtime.Items.StageImp getStageImp() {
        return stageImp;
    }
    
    @Override
    public void setStageImp(com.lumina.engine.runtime.Items.StageImp stageImp) {
        this.stageImp = stageImp;
    }
    
    @Override
    public void consolaActualizada(String output) {
        // Update console in the UI
        System.out.println("Console output updated: " + output);
    }
    
    @Override
    public void nodeSelected(com.lumina.engine.core.Node node) {
        this.selectedNodeProp = node;
        // Notify panels
    }
    
    @Override
    public void propertiesUpdated(java.util.Map<String, Object> properties) {
        // Implementation - call the StyleEditor's propertiesUpdated method
        this.propertiesUpdated(properties);
    }
}
