package com.lumina.engine.ui.modeling;

/** Primitives that the modeling studio can add to its scene in this first phase. */
enum StudioPrimitive {
    PLANE("plane", 0.012f, 0xFF95A6B8, false, "plane plano piso floor"),
    CUBE("cube", 1f, 0xFF6FA3E8, false, "cube cubo box caja"),
    CIRCLE("circle", 0.012f, 0xFF62C4B2, false, "circle circulo disco disc"),
    UV_SPHERE("uv_sphere", 1f, 0xFFE39A63, false, "uv sphere esfera bola ball"),
    ICO_SPHERE("ico_sphere", 1f, 0xFFB983E6, false, "ico sphere icoesfera esfera bola"),
    CYLINDER("cylinder", 1f, 0xFF62B8DE, false, "cylinder cilindro tubo tube"),
    CONE("cone", 1f, 0xFFE07070, false, "cone cono"),
    TORUS("torus", 0.36f, 0xFFE0C062, false, "torus toro dona ring anillo"),
    GRID("grid", 0.018f, 0xFF7FB0E6, true, "grid rejilla cuadricula malla");

    final String id;
    final float offsetY;
    final int color;
    final boolean wire;
    final String keywords;

    StudioPrimitive(String id, float offsetY, int color, boolean wire, String keywords) {
        this.id = id;
        this.offsetY = offsetY;
        this.color = color;
        this.wire = wire;
        this.keywords = keywords;
    }

    static StudioPrimitive byId(String id) {
        if (id == null) return null;
        for (StudioPrimitive primitive : values()) {
            if (primitive.id.equals(id)) return primitive;
        }
        return null;
    }
}
