package com.lumina.engine.editor;

import com.lumina.engine.core.Node;
import com.lumina.engine.core.SceneTree;
import com.lumina.engine.editor.panels.*;
import java.util.Map;

/** Editor principal que contiene y organiza todos los panels. */
public class StyleEditor implements BlockEditor {

    private ToolbarPanel toolbarPanel;
    private SceneTreePanel sceneTreePanel;
    private InspectorPanel inspectorPanel;
    private ConsolePanel consolePanel;

    private Node selectedNode;
    private SceneTree currentScene;
    private com.lumina.engine.runtime.Items.StageImp stageImp;

    public StyleEditor() {
        this.toolbarPanel = new ToolbarPanel(this);
        this.sceneTreePanel = new SceneTreePanel(this);
        this.inspectorPanel = new InspectorPanel(this);
        this.consolePanel = new ConsolePanel(this);
    }

    @Override
    public void setCurrentScene(SceneTree scene) {
        initScene(scene);
    }

    @Override
    public void init() {
    }

    public void initScene(SceneTree scene) {
        this.currentScene = scene;
        if (sceneTreePanel != null) {
            sceneTreePanel.setSceneTree(scene);
        }
    }

    @Override
    public void setSelectedNode(Node node) {
        nodeSelected(node);
    }

    public void nodeSelected(Node node) {
        this.selectedNode = node;
        if (inspectorPanel != null) {
            inspectorPanel.setSelectedNode(node);
        }
        if (consolePanel != null) {
            consolePanel.log("Nodo seleccionado: "
                    + (node != null ? node.getName() : "Ninguno"));
        }
    }

    @Override
    public void propertiesUpdated(Map<String, Object> properties) {
        if (consolePanel != null) {
            consolePanel.log("Propiedades actualizadas: "
                    + properties.size() + " propiedades");
        }
    }

    public void onPropertiesUpdated(Map<String, Object> properties) {
        propertiesUpdated(properties);
    }

    public void onNodeSelected(Node node) {
        nodeSelected(node);
    }

    public Panel getPanel(Panel.PanelType type) {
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

    public void drawAllPanels() {
        if (toolbarPanel != null) toolbarPanel.draw();
        if (sceneTreePanel != null) sceneTreePanel.draw();
        drawCentralArea();
        if (inspectorPanel != null) inspectorPanel.draw();
        if (consolePanel != null) consolePanel.draw();
    }

    private void drawCentralArea() {
        System.out.println("--- Área de Edición Central ---");
        if (currentScene != null) {
            Node root = currentScene.getRoot();
            System.out.println("Escena actual: " + (root != null ? root.getName() : "Sin raíz"));
            int nodeCount = root != null ? root.getChildren().size() : 0;
            System.out.println("Nodos en escena: " + nodeCount);
        } else {
            System.out.println("No hay escena cargada");
        }
        System.out.println("Modo: Edición de Nodo - "
                + (selectedNode != null ? selectedNode.getName() : "Ninguno"));
        System.out.println("--- Fin del Área Central ---");
    }

    @Override
    public Node getSelectedNode() {
        return selectedNode;
    }

    @Override
    public SceneTree getCurrentScene() {
        return currentScene;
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
        if (consolePanel != null) {
            consolePanel.log(output);
        }
    }
}
