package com.lumina.engine.ui.tilemap;

import java.util.ArrayList;

/**
 * A map layer. {@link #type} is "tiles" (Terreno / Deco), "collision" (Colision) or "objects" (Objetos).
 * For tile layers {@link #data} stores the assetId of each cell ("" = empty) in row-major order and
 * {@link #flags} the per-cell {@link TileXform} (mirror / rotation) in the same order.
 * For collision layers it stores "1" or "0". Objects layers keep their items in {@link #objects}.
 */
public class TileLayer {
    public String name = "";
    public String type = "tiles";
    public boolean visible = true;
    public ArrayList<String> data = new ArrayList<>();
    public ArrayList<Integer> flags = new ArrayList<>();
    public ArrayList<TileObject> objects = new ArrayList<>();

    public TileLayer() {}

    public TileLayer(String name, String type) {
        this.name = name == null ? "" : name;
        this.type = type == null ? "tiles" : type;
        if (this.type.equals("objects")) objects = new ArrayList<>();
        else data = new ArrayList<>();
    }

    public boolean isTiles() { return "tiles".equals(type); }
    public boolean isCollision() { return "collision".equals(type); }
    public boolean isObjects() { return "objects".equals(type); }

    public String get(int x, int y, int width, int height) {
        if (x < 0 || y < 0 || x >= width || y >= height) return "";
        int i = y * width + x;
        if (data == null || i < 0 || i >= data.size()) return "";
        String v = data.get(i);
        return v == null ? "" : v;
    }

    public void set(int x, int y, int width, int height, String value) {
        if (x < 0 || y < 0 || x >= width || y >= height) return;
        ensure(width, height);
        data.set(y * width + x, value == null ? "" : value);
    }

    /** Per-cell transform of a tile layer cell (0 when out of bounds or not a tile cell). */
    public int getFlags(int x, int y, int width, int height) {
        if (x < 0 || y < 0 || x >= width || y >= height) return 0;
        if (flags == null) return 0;
        int i = y * width + x;
        if (i < 0 || i >= flags.size() || flags.get(i) == null) return 0;
        return flags.get(i) & TileXform.MASK;
    }

    public void setFlags(int x, int y, int width, int height, int value) {
        if (x < 0 || y < 0 || x >= width || y >= height) return;
        ensure(width, height);
        if (flags == null) return;
        int i = y * width + x;
        if (i < 0 || i >= flags.size()) return;
        flags.set(i, value & TileXform.MASK);
    }

    public void ensure(int width, int height) {
        int size = Math.max(0, width) * Math.max(0, height);
        if (type == null) type = "tiles";
        if ("objects".equals(type)) {
            if (objects == null) objects = new ArrayList<>();
            if (data == null) data = new ArrayList<>();
            return;
        }
        if (data == null) data = new ArrayList<>();
        while (data.size() < size) data.add(isCollision() ? "0" : "");
        while (data.size() > size) data.remove(data.size() - 1);
        for (int i = 0; i < data.size(); i++) if (data.get(i) == null) data.set(i, isCollision() ? "0" : "");
        if (isTiles()) {
            if (flags == null) flags = new ArrayList<>();
            while (flags.size() < size) flags.add(0);
            while (flags.size() > size) flags.remove(flags.size() - 1);
            for (int i = 0; i < flags.size(); i++) {
                Integer f = flags.get(i);
                flags.set(i, f == null ? 0 : f & TileXform.MASK);
            }
        } else if (flags != null && !flags.isEmpty()) {
            flags.clear();
        }
    }

    /** Resizes keeping the overlapping top-left area. */
    public void resize(int oldW, int oldH, int newW, int newH) {
        if (isObjects()) {
            if (objects == null) objects = new ArrayList<>();
            ArrayList<TileObject> keep = new ArrayList<>();
            for (TileObject o : objects) {
                if (o != null && o.x >= 0 && o.y >= 0 && o.x < newW && o.y < newH) keep.add(o);
            }
            objects = keep;
            return;
        }
        ArrayList<String> old = data == null ? new ArrayList<>() : data;
        ArrayList<Integer> oldFlags = flags == null ? new ArrayList<>() : flags;
        ArrayList<String> now = new ArrayList<>();
        ArrayList<Integer> nowFlags = new ArrayList<>();
        for (int y = 0; y < newH; y++) {
            for (int x = 0; x < newW; x++) {
                String v = "";
                int f = 0;
                if (x < oldW && y < oldH) {
                    int i = y * oldW + x;
                    if (i >= 0 && i < old.size() && old.get(i) != null) v = old.get(i);
                    if (isTiles() && i >= 0 && i < oldFlags.size() && oldFlags.get(i) != null)
                        f = oldFlags.get(i) & TileXform.MASK;
                }
                if (isCollision() && !"1".equals(v)) v = "0";
                now.add(v);
                if (isTiles()) nowFlags.add(f);
            }
        }
        data = now;
        if (isTiles()) flags = nowFlags;
    }

    public TileLayer copy() {
        TileLayer l = new TileLayer(name, type);
        l.visible = visible;
        l.data = new ArrayList<>();
        if (data != null) l.data.addAll(data);
        l.flags = new ArrayList<>();
        if (flags != null) l.flags.addAll(flags);
        l.objects = new ArrayList<>();
        if (objects != null) for (TileObject o : objects) if (o != null) l.objects.add(o.copy());
        return l;
    }

    /** Empties every cell of this layer (keeps the name / type / visibility). */
    public void clearAll() {
        if (objects != null) objects.clear();
        if (data != null) {
            for (int i = 0; i < data.size(); i++) data.set(i, isCollision() ? "0" : "");
        }
        if (flags != null) {
            for (int i = 0; i < flags.size(); i++) flags.set(i, 0);
        }
    }

    /** Number of cells with content (tiles / collision / objects), for the layer list. */
    public int usedCells() {
        if (isObjects()) return objects == null ? 0 : objects.size();
        if (data == null) return 0;
        int n = 0;
        for (String v : data) if (v != null && !v.isEmpty() && !"0".equals(v)) n++;
        return n;
    }
}
