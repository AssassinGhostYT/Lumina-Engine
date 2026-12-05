package com.lumina.engine.editor.panels;

import com.lumina.engine.editor.BlockEditor;
import com.lumina.engine.core.Node;
import java.util.HashMap;
import java.util.Map;

/**
 * Panel derecho inspirado en Godot que muestra las propiedades del nodo seleccionado.
 * Equivalente a Godot's "Inspector Dock".
 */
public class InspectorPanel extends GodotPanel {

    private Node selectedNode;
    private Map<String, Object> properties = new HashMap<>();
    
    public InspectorPanel(BlockEditor editor) {
        super(editor, PanelType.RIGHT_PANEL, "Inspector");
    }
    
    public void setSelectedNode(Node node) {
        this.selectedNode = node;
        // Cargar propiedades del nodo
        if (node != null) {
            properties.clear();
            // Collect properties from the node
            properties.put("nombre", node.getName());
            properties.put("posición", node.getPosition());
            properties.put("rotación", node.getRotation());
            properties.put("escala", node.getScale());
            // Add behavior-specific properties
            // properties.put("tint", node.getColor());
            // etc.
        }
        // Notificar al editor
        if (editor != null) {
            editor.propertiesUpdated(properties);
        }
    }
    
    @Override
    public void draw() {
        // Dibujar panel derecho con propiedades
        // Título: "Inspector"
        // Lista de propiedades editables
        // Campos de texto, combos, toggles, etc.
        
        // Simular dibujo del panel
        System.out.println("=== Panel Inspector ===");
        System.out.println("Tipo: " + type);
        System.out.println("Título: " + title);
        if (selectedNode != null) {
            System.out.println("Nodo: " + selectedNode.getName());
            System.out.println("Propiedades:");
            for (Map.Entry<String, Object> entry : properties.entrySet()) {
                System.out.println("  - " + entry.getKey() + ": " + entry.getValue());
            }
        } else {
            System.out.println("Nodo seleccionado: Ninguno");
        }
        System.out.println("===================");
    }
    
    @Override
    public boolean handleMouse(double x, double y, int action) {
        // Manejar clics en los campos de propiedad
        return false;
    }
    
    @Override
    public boolean handleKey(int key, int action) {
        // Manejar atajos para editar propiedades
        return false;
    }
}
