package com.lumina.engine.editor.panels;

import com.lumina.engine.editor.BlockEditor;

/**
 * Barra superior inspirada en Godot que contiene herramientas y controles.
 * Equivalente a Godot's "Top Panel" o "Toolbar".
 */
public class ToolbarPanel extends GodotPanel {

    private boolean showPlayButton = true;
    private boolean showDebugButton = true;
    private boolean showConfiguration = true;
    
    public ToolbarPanel(BlockEditor editor) {
        super(editor, PanelType.TOOLBAR, "Barra de herramientas");
    }
    
    @Override
    public void draw() {
        // Dibujar barra superior con botones
        System.out.println("=== Barra de Herramientas ===");
        System.out.println("Tipo: " + type);
        System.out.println("Título: " + title);
        System.out.println("Botones: ");
        System.out.println("  - Play (▶) - Ejecutar juego");
        System.out.println("  - Depurar (bug) - Modo debug");
        System.out.println("  - Configurar (engranaje) - Configuración del proyecto");
        System.out.println("==============================");
    }
    
    @Override
    public boolean handleMouse(double x, double y, int action) {
        // Manejar clics en los botones de la toolbar
        if (action == 1) { // Click izquierdo
            System.out.println("Botón de toolbar presionado");
        }
        return false;
    }
    
    @Override
    public boolean handleKey(int key, int action) {
        // Manejar atajos de teclado relacionados con toolbar
        return false;
    }
}
