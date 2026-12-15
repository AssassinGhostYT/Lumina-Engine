package com.lumina.engine.ui.tilemap;

import java.util.ArrayList;

/**
 * A map layer. {@link #type} is "tiles" (Terreno / Deco), "collision" (Colision) or "objects" (Objetos).
 * For tile layers {@link #data} stores the assetId of each cell ("" = empty) in row-major order.
 * For collision layers it stores "1" or "0". Objects layers keep their items in {@link #objects}.
 */
public class TileLayer {
    public String name = "";
    public String type = "tiles";
    public boolean visible = true;
    public ArrayList<String> data = new ArrayList<>();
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
        ArrayList<String> now = new ArrayList<>();
        for (int y = 0; y < newH; y++) {
            for (int x = 0; x < newW; x++) {
                String v = "";
                if (x < oldW && y < oldH) {
                    int i = y * oldW + x;
                    if (i >= 0 && i < old.size() && old.get(i) != null) v = old.get(i);
                }
                if (isCollision() && !"1".equals(v)) v = "0";
                now.add(v);
            }
        }
        data = now;
    }

    public TileLayer copy() {
        TileLayer l = new TileLayer(name, type);
        l.visible = visible;
        l.data = new ArrayList<>();
        if (data != null) l.data.addAll(data);
        l.objects = new ArrayList<>();
        if (objects != null) for (TileObject o : objects) if (o != null) l.objects.add(o.copy());
        return l;
    }
}
