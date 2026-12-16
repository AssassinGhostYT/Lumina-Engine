package com.lumina.engine.ui.tilemap;

import java.util.ArrayList;
import java.util.HashSet;

/**
 * Tilemap document stored at {@code maps/<name>.json}. Holds map-wide tile size, dimensions, background colour,
 * the layers (Terreno / Deco tiles, Colision, Objetos) and helper methods for collision, resizing and autotiling.
 */
public class TileMapDoc {
    public static final String L_TERRAIN = "Terreno";
    public static final String L_DECO = "Deco";
    public static final String L_COLLISION = "Colision";
    public static final String L_OBJECTS = "Objetos";
    public static final String DEFAULT_BG = "#1B3A42";

    public String name = "mapa";
    public int tileW = 16;
    public int tileH = 16;
    public int width = 30;
    public int height = 18;
    public String background = DEFAULT_BG;
    public ArrayList<TileLayer> layers = new ArrayList<>();

    public TileMapDoc() {}

    public static TileMapDoc create(String name, int width, int height, int tileW, int tileH, String background) {
        TileMapDoc d = new TileMapDoc();
        d.name = name == null || name.trim().isEmpty() ? "mapa" : name.trim();
        d.width = Math.max(1, width);
        d.height = Math.max(1, height);
        d.tileW = Math.max(1, tileW);
        d.tileH = Math.max(1, tileH);
        d.background = validColor(background, DEFAULT_BG);
        d.normalize();
        return d;
    }

    public static String validColor(String value, String fallback) {
        if (value == null) return fallback;
        String c = value.trim();
        if (!c.startsWith("#")) c = "#" + c;
        if (c.matches("#[0-9a-fA-F]{6}")) return c.toUpperCase(java.util.Locale.ROOT);
        return fallback;
    }

    public void normalize() {
        if (name == null || name.trim().isEmpty()) name = "mapa";
        name = name.trim();
        if (tileW <= 0) tileW = 16;
        if (tileH <= 0) tileH = 16;
        if (width <= 0) width = 30;
        if (height <= 0) height = 18;
        background = validColor(background, DEFAULT_BG);
        if (layers == null) layers = new ArrayList<>();
        if (layer(L_TERRAIN) == null) layers.add(0, new TileLayer(L_TERRAIN, "tiles"));
        if (layer(L_DECO) == null) layers.add(indexAfterTiles(), new TileLayer(L_DECO, "tiles"));
        if (layer(L_COLLISION) == null) layers.add(new TileLayer(L_COLLISION, "collision"));
        if (layer(L_OBJECTS) == null) layers.add(new TileLayer(L_OBJECTS, "objects"));
        for (TileLayer l : layers) {
            if (l == null) continue;
            if (l.name == null) l.name = "";
            if (l.type == null) l.type = "tiles";
            if (l.type.equals("tile")) l.type = "tiles";
            if (l.type.equals("colision") || l.name.equals(L_COLLISION)) l.type = "collision";
            if (l.name.equals(L_OBJECTS)) l.type = "objects";
            if (l.isTiles()) {
                if (l.data == null) l.data = new ArrayList<>();
                while (l.data.size() < width * height) l.data.add("");
                while (l.data.size() > width * height) l.data.remove(l.data.size() - 1);
                for (int i = 0; i < l.data.size(); i++) {
                    String v = l.data.get(i);
                    if (v == null || "0".equals(v) || "null".equals(v)) l.data.set(i, "");
                }
                if (l.flags == null) l.flags = new ArrayList<>();
                while (l.flags.size() < width * height) l.flags.add(0);
                while (l.flags.size() > width * height) l.flags.remove(l.flags.size() - 1);
                for (int i = 0; i < l.flags.size(); i++) {
                    Integer f = l.flags.get(i);
                    int v = f == null ? 0 : f & TileXform.MASK;
                    if (l.data.get(i).isEmpty() && v != 0) v = 0;
                    l.flags.set(i, v);
                }
            } else if (l.isCollision()) {
                if (l.data == null) l.data = new ArrayList<>();
                while (l.data.size() < width * height) l.data.add("0");
                while (l.data.size() > width * height) l.data.remove(l.data.size() - 1);
                for (int i = 0; i < l.data.size(); i++) {
                    String v = l.data.get(i);
                    if (!"1".equals(v)) l.data.set(i, "0");
                }
            } else {
                l.type = "objects";
                if (l.objects == null) l.objects = new ArrayList<>();
                if (l.data == null) l.data = new ArrayList<>();
                ArrayList<TileObject> keep = new ArrayList<>();
                for (TileObject o : l.objects) {
                    if (o == null) continue;
                    if (o.assetId == null) o.assetId = "";
                    if (o.role == null) o.role = "";
                    if (o.name == null) o.name = "";
                    o.x = Math.max(0, Math.min(width - 1, o.x));
                    o.y = Math.max(0, Math.min(height - 1, o.y));
                    keep.add(o);
                }
                l.objects = keep;
            }
        }
    }

    private int indexAfterTiles() {
        int i = 0;
        for (; i < layers.size(); i++) {
            TileLayer l = layers.get(i);
            if (l == null || !l.isTiles()) break;
        }
        return Math.max(1, Math.min(i, layers.size()));
    }

    public TileLayer layer(String layerName) {
        if (layerName == null || layers == null) return null;
        for (TileLayer l : layers) if (l != null && layerName.equals(l.name)) return l;
        return null;
    }

    public TileLayer layerOfType(String type) {
        if (layers == null) return null;
        for (TileLayer l : layers) if (l != null && l.type != null && l.type.equals(type)) return l;
        return null;
    }

    /** A layer name based on {@code base} that is not used yet, keeping it within 24 characters. */
    public String uniqueLayerName(String base) {
        String b = base == null || base.trim().isEmpty() ? "Capa" : base.trim();
        if (b.length() > 24) b = b.substring(0, 24);
        if (layer(b) == null) return b;
        int n = 2;
        while (true) {
            String suffix = " " + n;
            String cand = b.length() + suffix.length() > 24
                    ? b.substring(0, Math.max(1, 24 - suffix.length())) + suffix
                    : b + suffix;
            if (layer(cand) == null) return cand;
            n++;
        }
    }

    /** Copies a layer (cells, transforms or objects) and inserts it right above the original. */
    public TileLayer duplicateLayer(TileLayer src, String suffix) {
        if (src == null) return null;
        TileLayer copy = src.copy();
        copy.name = uniqueLayerName(src.name + " " + (suffix == null ? "" : suffix.trim()));
        int at = layers == null ? -1 : layers.indexOf(src);
        if (layers == null) layers = new ArrayList<>();
        layers.add(at < 0 ? layers.size() : at + 1, copy);
        return copy;
    }

    public TileLayer objectLayer() {
        TileLayer l = layer(L_OBJECTS);
        if (l == null) {
            normalize();
            l = layer(L_OBJECTS);
        }
        return l;
    }

    public ArrayList<TileLayer> tileLayers() {
        ArrayList<TileLayer> out = new ArrayList<>();
        if (layers != null) for (TileLayer l : layers) if (l != null && l.isTiles()) out.add(l);
        return out;
    }

    public ArrayList<TileLayer> collisionLayers() {
        ArrayList<TileLayer> out = new ArrayList<>();
        if (layers != null) for (TileLayer l : layers) if (l != null && l.isCollision()) out.add(l);
        return out;
    }

    public ArrayList<TileObject> objects() {
        TileLayer l = objectLayer();
        if (l == null) return new ArrayList<>();
        if (l.objects == null) l.objects = new ArrayList<>();
        return l.objects;
    }

    /** Effective collision: manual collision cells OR visible tile layers containing solid assets. */
    public boolean isSolid(int x, int y, TilePalette palette) {
        if (x < 0 || y < 0 || x >= width || y >= height) return true;
        TileLayer c = layer(L_COLLISION);
        if (c != null && "1".equals(c.get(x, y, width, height))) return true;
        if (palette != null && layers != null) {
            for (TileLayer l : layers) {
                if (l == null || !l.isTiles() || !l.visible) continue;
                String id = l.get(x, y, width, height);
                if (id.isEmpty()) continue;
                TileAsset a = palette.find(id);
                if (a != null && a.solid) return true;
            }
        }
        return false;
    }

    /** Manual + asset solidity grid, row-major. */
    public boolean[] solidGrid(TilePalette palette) {
        boolean[] grid = new boolean[Math.max(0, width) * Math.max(0, height)];
        for (int y = 0; y < height; y++)
            for (int x = 0; x < width; x++)
                grid[y * width + x] = isSolid(x, y, palette);
        return grid;
    }

    /**
     * Greedy merge of the effective collision grid into rectangles {x, y, w, h} (tile units, y from top).
     * Used for TMX collision objects and for the invisible STATIC BOX colliders added to the scene.
     */
    public ArrayList<int[]> solidRects(TilePalette palette) {
        ArrayList<int[]> out = new ArrayList<>();
        boolean[] g = solidGrid(palette);
        boolean[] used = new boolean[g.length];
        for (int y = 0; y < height; y++) {
            for (int x = 0; x < width; x++) {
                int i = y * width + x;
                if (!g[i] || used[i]) continue;
                int w = 0;
                while (x + w < width && g[y * width + x + w] && !used[y * width + x + w]) w++;
                int h = 1;
                outer:
                while (y + h < height) {
                    for (int k = 0; k < w; k++) {
                        int j = (y + h) * width + x + k;
                        if (!g[j] || used[j]) break outer;
                    }
                    h++;
                }
                for (int dy = 0; dy < h; dy++)
                    for (int dx = 0; dx < w; dx++)
                        used[(y + dy) * width + x + dx] = true;
                out.add(new int[]{x, y, w, h});
            }
        }
        return out;
    }

    public boolean hasSolidCells(TilePalette palette) {
        boolean[] g = solidGrid(palette);
        for (boolean b : g) if (b) return true;
        return false;
    }

    /** Autotile mask for a cell: N=1, E=2, S=4, W=8 when the neighbour uses the same asset. */
    public int autotileMask(TileLayer layer, int x, int y, String assetId) {
        if (layer == null || assetId == null || assetId.isEmpty()) return 0;
        int mask = 0;
        if (assetId.equals(layer.get(x, y - 1, width, height))) mask |= 1;
        if (assetId.equals(layer.get(x + 1, y, width, height))) mask |= 2;
        if (assetId.equals(layer.get(x, y + 1, width, height))) mask |= 4;
        if (assetId.equals(layer.get(x - 1, y, width, height))) mask |= 8;
        return mask;
    }

    public void resize(int newW, int newH) {
        newW = Math.max(1, Math.min(512, newW));
        newH = Math.max(1, Math.min(512, newH));
        if (layers != null) for (TileLayer l : layers) if (l != null) l.resize(width, height, newW, newH);
        width = newW;
        height = newH;
        normalize();
    }

    /** Removes every cell and object referencing removed assets. */
    public HashSet<String> removeAssetReferences(java.util.Set<String> removedIds) {
        HashSet<String> changed = new HashSet<>();
        if (removedIds == null || removedIds.isEmpty() || layers == null) return changed;
        for (TileLayer l : layers) {
            if (l == null) continue;
            if (l.isTiles()) {
                if (l.data != null) for (int i = 0; i < l.data.size(); i++) {
                    if (removedIds.contains(l.data.get(i))) { l.data.set(i, ""); changed.add(l.name); }
                }
            } else if (l.isObjects() && l.objects != null) {
                ArrayList<TileObject> keep = new ArrayList<>();
                for (TileObject o : l.objects) {
                    if (o != null && removedIds.contains(o.assetId)) changed.add(l.name);
                    else keep.add(o);
                }
                l.objects = keep;
            }
        }
        return changed;
    }

    public TileObject objectAt(int x, int y) {
        for (TileObject o : objects()) if (o != null && o.x == x && o.y == y) return o;
        return null;
    }

    public TileMapDoc copy() {
        TileMapDoc d = new TileMapDoc();
        d.name = name;
        d.tileW = tileW;
        d.tileH = tileH;
        d.width = width;
        d.height = height;
        d.background = background;
        d.layers = new ArrayList<>();
        if (layers != null) for (TileLayer l : layers) if (l != null) d.layers.add(l.copy());
        d.normalize();
        return d;
    }

    public String layerDataToString() {
        StringBuilder sb = new StringBuilder();
        for (TileLayer l : tileLayers()) {
            int n = 0;
            for (String c : l.data) if (c != null && !c.isEmpty()) n++;
            sb.append(l.name).append(':').append(n).append(' ');
        }
        return sb.toString().trim();
    }
}
