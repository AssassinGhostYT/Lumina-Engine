package com.lumina.engine.ui.tilemap;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/** Project tile palette ({@code tiles/palette.json}): default tile size, categories and assets. */
public class TilePalette {
    public int tileW = 16;
    public int tileH = 16;
    public ArrayList<String> categories = new ArrayList<>(Arrays.asList("Bloque", "Deco", "Actor", "Útil", "Ítem", "Arma"));
    public ArrayList<TileAsset> assets = new ArrayList<>();

    public TilePalette() {}

    public void normalize() {
        if (tileW <= 0) tileW = 16;
        if (tileH <= 0) tileH = 16;
        if (categories == null) categories = new ArrayList<>();
        if (categories.isEmpty()) categories.addAll(Arrays.asList("Bloque", "Deco", "Actor", "Útil", "Ítem", "Arma"));
        ArrayList<String> cleanCats = new ArrayList<>();
        for (String c : categories) {
            if (c == null) continue;
            String s = c.trim();
            if (!s.isEmpty() && !cleanCats.contains(s)) cleanCats.add(s);
        }
        if (cleanCats.isEmpty()) cleanCats.addAll(Arrays.asList("Bloque", "Deco", "Actor", "Útil", "Ítem", "Arma"));
        categories = cleanCats;
        if (assets == null) assets = new ArrayList<>();
        ArrayList<TileAsset> cleanAssets = new ArrayList<>();
        java.util.HashSet<String> ids = new java.util.HashSet<>();
        int n = 1;
        for (TileAsset a : assets) {
            if (a == null) continue;
            a.normalize(tileW, tileH);
            if (a.id.isEmpty() || !ids.add(a.id)) {
                while (ids.contains("a" + n)) n++;
                a.id = "a" + n;
                ids.add(a.id);
            }
            if (!categories.contains(a.category)) categories.add(a.category);
            cleanAssets.add(a);
        }
        assets = cleanAssets;
    }

    public TileAsset find(String id) {
        if (id == null || id.isEmpty() || assets == null) return null;
        for (TileAsset a : assets) if (id.equals(a.id)) return a;
        return null;
    }

    public TileAsset findByName(String name) {
        if (name == null || name.isEmpty() || assets == null) return null;
        for (TileAsset a : assets) if (a != null && name.equalsIgnoreCase(a.name)) return a;
        return null;
    }

    /** Finds by id first, then by name (case insensitive). */
    public TileAsset resolve(String key) {
        TileAsset a = find(key);
        return a != null ? a : findByName(key);
    }

    public String nextAssetId() {
        int n = 1;
        java.util.HashSet<String> ids = new java.util.HashSet<>();
        if (assets != null) for (TileAsset a : assets) if (a != null) ids.add(a.id);
        while (ids.contains("asset_" + n)) n++;
        return "asset_" + n;
    }

    /** Unique display name from a base (adds 2, 3... when used). */
    public String uniqueName(String base) {
        return uniqueName(base, null);
    }

    /** Unique display name, ignoring the asset that already owns {@code exceptId} (used when renaming). */
    public String uniqueName(String base, String exceptId) {
        String b = base == null || base.trim().isEmpty() ? "Tile" : base.trim();
        java.util.HashSet<String> names = new java.util.HashSet<>();
        if (assets != null) for (TileAsset a : assets)
            if (a != null && (exceptId == null || !exceptId.equals(a.id)))
                names.add(a.name.toLowerCase(java.util.Locale.ROOT));
        if (!names.contains(b.toLowerCase(java.util.Locale.ROOT))) return b;
        int n = 2;
        while (names.contains((b + "_" + n).toLowerCase(java.util.Locale.ROOT))) n++;
        return b + "_" + n;
    }

    public ArrayList<TileAsset> byCategory(String category) {
        ArrayList<TileAsset> out = new ArrayList<>();
        if (assets == null) return out;
        for (TileAsset a : assets) if (a != null && category != null && category.equals(a.category)) out.add(a);
        return out;
    }

    public List<String> categoryList() {
        if (categories == null) categories = new ArrayList<>(Arrays.asList("Bloque", "Deco", "Actor", "Útil", "Ítem", "Arma"));
        return categories;
    }
}
