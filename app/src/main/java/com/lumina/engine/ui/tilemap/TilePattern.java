package com.lumina.engine.ui.tilemap;

import java.util.ArrayList;

/**
 * A reusable stamp ("patrón"): a small rectangle of tile ids and per-cell transforms that can be painted
 * on any tile layer. Patterns do not own an image: every cell points to an existing palette asset, so the
 * TMX/atlas export keeps working untouched (painting a pattern just writes those assets in the layer).
 */
public class TilePattern {
    /** Maximum stamp side, to keep the JSON (and the undo snapshots) small. */
    public static final int MAX_SIDE = 64;

    public int w = 1;
    public int h = 1;
    /** Row-major cells; "" means a hole (leave the painted cell untouched). */
    public ArrayList<String> cells = new ArrayList<>();
    /** Transform flags of each cell (see {@link TileXform}). */
    public ArrayList<Integer> flags = new ArrayList<>();

    public TilePattern() {}

    public TilePattern(int w, int h) {
        this.w = Math.max(1, Math.min(MAX_SIDE, w));
        this.h = Math.max(1, Math.min(MAX_SIDE, h));
        clear();
    }

    public void clear() {
        cells = new ArrayList<>();
        flags = new ArrayList<>();
        int n = Math.max(1, w) * Math.max(1, h);
        for (int i = 0; i < n; i++) {
            cells.add("");
            flags.add(0);
        }
    }

    public void normalize() {
        if (w <= 0) w = 1;
        if (h <= 0) h = 1;
        if (w > MAX_SIDE) w = MAX_SIDE;
        if (h > MAX_SIDE) h = MAX_SIDE;
        if (cells == null) cells = new ArrayList<>();
        if (flags == null) flags = new ArrayList<>();
        int n = w * h;
        while (cells.size() < n) cells.add("");
        while (cells.size() > n) cells.remove(cells.size() - 1);
        while (flags.size() < n) flags.add(0);
        while (flags.size() > n) flags.remove(flags.size() - 1);
        for (int i = 0; i < n; i++) {
            String id = cells.get(i);
            if (id == null) id = "";
            cells.set(i, id);
            Integer f = flags.get(i);
            int v = f == null ? 0 : f & TileXform.MASK;
            if (id.isEmpty()) v = 0;
            flags.set(i, v);
        }
    }

    public String get(int x, int y) {
        int i = index(x, y);
        return i < 0 ? "" : cells.get(i);
    }

    public int flags(int x, int y) {
        int i = index(x, y);
        if (i < 0) return 0;
        Integer f = flags.get(i);
        return f == null ? 0 : f;
    }

    public void set(int x, int y, String id, int flags) {
        int i = index(x, y);
        if (i < 0) return;
        cells.set(i, id == null ? "" : id);
        this.flags.set(i, TileXform.normalize(flags));
    }

    private int index(int x, int y) {
        if (x < 0 || y < 0 || x >= w || y >= h) return -1;
        int i = y * w + x;
        return i < 0 || i >= cells.size() ? -1 : i;
    }

    /** True when no cell holds an asset (a fully erased stamp). */
    public boolean isEmpty() {
        for (String c : cells) if (c != null && !c.isEmpty()) return false;
        return true;
    }

    /** First non-empty cell, used as the fill target when a pattern is selected. */
    public String firstTile() {
        for (String c : cells) if (c != null && !c.isEmpty()) return c;
        return "";
    }

    public TilePattern copy() {
        TilePattern p = new TilePattern(w, h);
        p.w = w;
        p.h = h;
        p.cells = new ArrayList<>(cells);
        p.flags = new ArrayList<>(flags);
        return p;
    }
}
