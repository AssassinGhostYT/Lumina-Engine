package com.lumina.engine.editor.panels;

import com.lumina.engine.editor.BlockEditor;
import com.lumina.engine.core.SceneTree;
import com.lumina.engine.core.Node;
import java.util.ArrayList;
import java.util.List;

/**
 * Panel izquierdo inspirado en Godot que muestra la árbol de escenas y nodos.
 * Equivalente a Godot's "Scene/Node Dock".
 */
public class SceneTreePanel extends GodotPanel {

    private SceneTree sceneTree;
    private List<Node> nodes = new ArrayList<>();
    private Node selectedNode;
    
    public SceneTreePanel(BlockEditor editor) {
        super(editor, PanelType.LEFT_PANEL, "Escena");
    }
    
    public void setSceneTree(SceneTree tree) {
        this.sceneTree = tree;
        // Cargar nodos de la escena
        if (tree != null) {
            nodes.addAll(tree.getRoot().getChildren());
        }
    }
    
    public void setSelectedNode(Node node) {
        this.selectedNode = node;
        // Notificar al editor sobre el cambio de selección
        if (editor != null) {
            editor.nodeSelected(selectedNode);
        }
    }
    
    @Override
    public void draw() {
        // Dibujar panel izquierdo con árbol de nodos
        // Título: "Escena"
        // Lista de nodos con sus nombres
        // Botones: + (añadir nodo), seleccionar, etc.
        
        // Simular dibujo del panel
        System.out.println("=== Panel Escena ===");
        System.out.println("Tipo: " + type);
        System.out.println("Título: " + title);
        System.out.println("Nodos activos: " + nodes.size());
        if (selectedNode != null) {
            System.out.println("Nodo seleccionado: " + selectedNode.getName());
        }
        System.out.println("===================");
    }
    
    @Override
    public boolean handleMouse(double x, double y, int action) {
        // Manejar clics en el árbol de nodos
        // Permitir arrastre, selección, etc.
        return false;
    }
    
    @Override
    public boolean handleKey(int key, int action) {
        // Manejar atajos de teclado (F2 para renombrar, Delete para borrar, etc.)
        return false;
    }
}
