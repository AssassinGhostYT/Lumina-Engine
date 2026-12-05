package com.lumina.engine.core;

import com.lumina.engine.runtime.behaviors.Behavior;
import com.lumina.engine.runtime.Items.StageImp;
import java.util.ArrayList;

/**
 * La escena que se está editando o mostrando.
 * Contiene la raíz de la escena y todos sus nodos.
 * 
 * The scene being edited or displayed.
 * Contains the scene root and all its nodes.
 */
public class SceneTree {
    
    /** The root node of the scene. */
    private Node root;
    
    /** All nodes in the scene. */
    private java.util.ArrayList<Node> nodes = new java.util.ArrayList<>();
    
    /** The currently selected node. */
    private Node selectedNode;
    
    /** The behavior associated with the root node. */
    private Behavior rootBehavior;
    
    public SceneTree() {
        this.root = null;
        this.selectedNode = null;
    }
    
    public Node getRoot() {
        return root;
    }
    
    public void setRoot(Node root) {
        this.root = root;
    }
    
    public Node getSelectedNode() {
        return selectedNode;
    }
    
    public void setSelectedNode(Node selectedNode) {
        this.selectedNode = selectedNode;
    }
    
    public java.util.ArrayList<Node> getNodes() {
        return nodes;
    }
    
    public void addNode(Node node) {
        nodes.add(node);
    }
    
    public void removeNode(Node node) {
        nodes.remove(node);
    }
    
    public Behavior getRootBehavior() {
        return rootBehavior;
    }
    
    public void setRootBehavior(Behavior rootBehavior) {
        this.rootBehavior = rootBehavior;
    }
}
