package com.lumina.engine.editor.panels;

import com.lumina.engine.editor.BlockEditor;

/**
 * Panel inferior inspirado en Godot que muestra la consola de salida.
 * Equivalente a Godot's "Console Dock".
 */
public class ConsolePanel extends GodotPanel {

    private StringBuilder consoleOutput = new StringBuilder();
    private int maxLines = 100;
    
    public ConsolePanel(BlockEditor editor) {
        super(editor, PanelType.BOTTOM_PANEL, "Consola");
    }
    
    public void log(String message) {
        consoleOutput.append(message).append("\n");
        // Mantener solo las últimas maxLines
        String[] lines = consoleOutput.toString().split("\n");
        if (lines.length > maxLines) {
            StringBuilder trimmed = new StringBuilder();
            for (int i = lines.length - maxLines; i < lines.length; i++) {
                trimmed.append(lines[i]).append("\n");
            }
            consoleOutput = trimmed;
        }
        // Notificar al editor
        if (editor != null) {
            editor.consolaActualizada(consoleOutput.toString());
        }
    }
    
    @Override
    public void draw() {
        // Dibujar panel inferior con consola de salida
        System.out.println("=== Consola ===");
        System.out.println("Tipo: " + type);
        System.out.println("Título: " + title);
        System.out.println("--- Output de consola ---");
        System.out.print(consoleOutput);
        System.out.println("=========================");
    }
    
    @Override
    public boolean handleMouse(double x, double y, int action) {
        // Manejar clics en la consola (para copiar texto, etc.)
        return false;
    }
    
    @Override
    public boolean handleKey(int key, int action) {
        // Manejar atajos de consola (Ctrl+L para limpiar, Up/Down para historial)
        return false;
    }
}
