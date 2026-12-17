package com.lumina.engine.ui.tilemap;

/**
 * One tile or object asset in the project palette. The picture lives under the project (for example
 * {@code tiles/images/foo.png}) and the asset points to a region of it with {@link #sx}/{@link #sy}/{@link #sw}/{@link #sh}.
 * When {@link #autotile} is true, the 4x4 block of {@link #tileW}x{@link #tileH} cells starting at that region is used
 * for the 16 neighbourhood masks (N=1, E=2, S=4, W=8).
 */
public class TileAsset {
    public String id = "";
    public String name = "";
    public String category = "Bloque";
    /** Project-relative path, forward slashes (for example {@code tiles/images/foo.png}). */
    public String image = "";
    public int sx = 0;
    public int sy = 0;
    public int sw = 16;
    public int sh = 16;
    public int tileW = 16;
    public int tileH = 16;
    public boolean solid = false;
    /** "", "player", "enemy", "chest", "flag", "item" or "spawn". */
    public String role = "";
    public boolean autotile = false;
    /**
     * When not null this asset is a saved stamp ("patrón"): it has no picture of its own, it paints the
     * cells of this pattern using other palette assets.
     */
    public TilePattern pattern = null;

    public TileAsset() {}

    public void normalize(int fallbackW, int fallbackH) {
        if (id == null) id = "";
        if (name == null || name.trim().isEmpty()) name = "Tile";
        if (category == null || category.trim().isEmpty()) category = "Bloque";
        if (image == null) image = "";
        image = image.replace('\\', '/');
        while (image.startsWith("/")) image = image.substring(1);
        if (role == null) role = "";
        role = role.trim().toLowerCase(java.util.Locale.ROOT);
        if (!isKnownRole(role)) role = "";
        if (tileW <= 0) tileW = Math.max(1, fallbackW);
        if (tileH <= 0) tileH = Math.max(1, fallbackH);
        if (sw <= 0) sw = tileW;
        if (sh <= 0) sh = tileH;
        if (sx < 0) sx = 0;
        if (sy < 0) sy = 0;
        if (pattern != null) {
            pattern.normalize();
            if (pattern.isEmpty()) pattern = null;
            else {
                if (tileW <= 0) tileW = Math.max(1, fallbackW);
                if (tileH <= 0) tileH = Math.max(1, fallbackH);
                sw = Math.max(1, pattern.w * Math.max(1, tileW));
                sh = Math.max(1, pattern.h * Math.max(1, tileH));
            }
        }
    }

    public static boolean isKnownRole(String r) {
        if (r == null) return false;
        switch (r) {
            case "player":
            case "enemy":
            case "chest":
            case "flag":
            case "item":
            case "spawn":
                return true;
            default:
                return false;
        }
    }

    public boolean isObject() {
        return role != null && !role.isEmpty();
    }

    /** A saved stamp: paints a block of existing tiles instead of a single picture. */
    public boolean isPattern() {
        return pattern != null;
    }

    /** Width/height of the source cell used for one painted tile. */
    public int cellW() {
        if (pattern != null) return Math.max(1, pattern.w * Math.max(1, tileW));
        return autotile ? Math.max(1, tileW) : Math.max(1, sw > 0 ? sw : tileW);
    }

    public int cellH() {
        if (pattern != null) return Math.max(1, pattern.h * Math.max(1, tileH));
        return autotile ? Math.max(1, tileH) : Math.max(1, sh > 0 ? sh : tileH);
    }

    public TileAsset copy() {
        TileAsset a = new TileAsset();
        a.id = id;
        a.name = name;
        a.category = category;
        a.image = image;
        a.sx = sx;
        a.sy = sy;
        a.sw = sw;
        a.sh = sh;
        a.tileW = tileW;
        a.tileH = tileH;
        a.solid = solid;
        a.role = role;
        a.autotile = autotile;
        a.pattern = pattern == null ? null : pattern.copy();
        return a;
    }
}
