package com.lumina.engine.core;

/**
 * Base class for all scene nodes in Lumina.
 * Un nodo base para todos los elementos de la escena en Lumina.
 * 
 * Each node has a name, position, rotation, and scale, and can have a parent-child relationship with other nodes.
 * Cada nodo tiene un nombre, posición, rotación y escala, y puede tener una relación padre-hijo con otros nodos.
 */
public class Node {
    
    /** The name of this node. */
    private String name;
    
    /** The position of this node (x, y in pixels). */
    private float[] position = {0f, 0f};
    
    /** The rotation of this node in degrees. */
    private float rotation = 0f;
    
    /** The scale of this node (x, y). */
    private float[] scale = {1f, 1f};
    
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
    
    public float[] getPosition() {
        return position;
    }
    
    public void setPosition(float x, float y) {
        this.position[0] = x;
        this.position[1] = y;
    }
    
    public float getRotation() {
        return rotation;
    }
    
    public void setRotation(float rotation) {
        this.rotation = rotation;
    }
    
    public float[] getScale() {
        return scale;
    }
    
    public void setScale(float x, float y) {
        this.scale[0] = x;
        this.scale[1] = y;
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
