package com.lumina.engine.editor.panels;

import com.lumina.engine.editor.BlockEditor;

/**
 * Lumina toolbar que contiene herramientas y controles.
 * Lumina top panel o toolbar.
 */
public class ToolbarPanel extends Panel {

    private boolean showPlayButton = true;
    private boolean showDebugButton = true;
    private boolean showConfiguration = true;
    
    public ToolbarPanel(BlockEditor editor) {
        super(editor, PanelType.TOOLBAR, "Barra de herramientas");
    }
    
    @Override
    public void draw() {
        // Dibujar toolbar superior - estilo minimal, sin barra negra decorativa
        System.out.println("Barra de Herramientas");
        System.out.println("Botones: Play ▶ | Debug | Configurar");
        System.out.println("----------------------------------------");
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
