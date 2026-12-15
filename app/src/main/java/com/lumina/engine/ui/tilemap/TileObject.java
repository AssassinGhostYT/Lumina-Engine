package com.lumina.engine.ui.tilemap;

/** One placed object: grid cell coordinates, asset reference and role copied from the asset when placed. */
public class TileObject {
    public String name = "";
    public String assetId = "";
    public String role = "";
    public int x = 0;
    public int y = 0;

    public TileObject() {}

    public TileObject(String name, String assetId, String role, int x, int y) {
        this.name = name;
        this.assetId = assetId;
        this.role = role == null ? "" : role;
        this.x = x;
        this.y = y;
    }

    public TileObject copy() {
        return new TileObject(name, assetId, role, x, y);
    }
}
