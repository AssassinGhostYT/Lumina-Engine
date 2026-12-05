package com.lumina.engine.core;

/**
 * Base class for all scene nodes in Lumina.
 * Un nodo base para todos los elementos de la escena en Lumina.
 * 
 * Each node has a name and can have a parent-child relationship with other nodes.
 * Cada nodo tiene un nombre y puede tener una relación padre-hijo con otros nodos.
 */
public class Node {
    
    /** The name of this node. */
    private String name;
    
    /** The parent node, or null if this is a root node. */
    private Node parent;
    
    /** The child nodes of this node. */
    private java.util.ArrayList<Node> children = new java.util.ArrayList<>();
    
    public Node(String name) {
        this.name = name;
    }
    
    public String getName() {
        return name;
    }
    
    public void setName(String name) {
        this.name = name;
    }
    
    public Node getParent() {
        return parent;
    }
    
    public void setParent(Node parent) {
        this.parent = parent;
    }
    
    public java.util.ArrayList<Node> getChildren() {
        return children;
    }
    
    public void addChild(Node child) {
        children.add(child);
        child.setParent(this);
    }
    
    public void removeChild(Node child) {
        children.remove(child);
        child.setParent(null);
    }
}
