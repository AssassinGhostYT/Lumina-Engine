package com.lumina.engine.remote;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.lumina.engine.Helpers.editor.Project;
import com.lumina.engine.ui.tilemap.TileAsset;
import com.lumina.engine.ui.tilemap.TileLayer;
import com.lumina.engine.ui.tilemap.TileMapDoc;
import com.lumina.engine.ui.tilemap.TileMapIO;
import com.lumina.engine.ui.tilemap.TileMapScene;
import com.lumina.engine.ui.tilemap.TileObject;
import com.lumina.engine.ui.tilemap.TilePalette;
import com.lumina.engine.ui.tilemap.TileXform;

import java.io.File;
import java.util.ArrayList;
import java.util.Locale;

/**
 * The `tilemap` tool: manage the project tile palette, create and paint tile maps, export them as TMX and add the
 * result to the current scene. File work runs on the caller's worker thread; only scene integration touches the GL thread.
 */
final class TilemapTools {
    private TilemapTools() {}

    private static JsonObject res(String op, boolean ok, String msg) {
        JsonObject o = new JsonObject();
        o.addProperty("op", op);
        o.addProperty("ok", ok);
        if (msg != null && !msg.isEmpty()) o.addProperty(ok ? "info" : "error", msg);
        return o;
    }

    static ToolResult tilemap(JsonObject a) throws Exception {
        final Project project = Gl.run(Proj::project);
        final String path = project.getPath();
        JsonArray ops = a.has("ops") && a.get("ops").isJsonArray() ? a.getAsJsonArray("ops") : null;
        if (ops == null) {
            ops = new JsonArray();
            ops.add(a);
        }
        JsonArray results = new JsonArray();
        for (JsonElement e : ops) {
            String op = "?";
            try {
                JsonObject o = e.getAsJsonObject();
                op = CoreTools.s(o, "op");
                if (op.isEmpty()) op = "list";
                results.add(one(path, op, o));
            } catch (Throwable t) {
                results.add(res(op, false, t.getMessage() != null ? t.getMessage() : String.valueOf(t)));
            }
        }
        JsonObject all = new JsonObject();
        all.add("results", results);
        return ToolResult.text(all.toString());
    }

    private static String need(JsonObject o, String key) {
        String v = CoreTools.s(o, key);
        if (v.isEmpty()) throw new Gl.ToolError("'" + key + "' is required");
        return v;
    }

    private static int i(JsonObject o, String k, int def) {
        try {
            JsonElement e = o.get(k);
            return e == null || e.isJsonNull() ? def : e.getAsInt();
        } catch (Exception ex) {
            return def;
        }
    }

    private static boolean b(JsonObject o, String k, boolean def) {
        try {
            JsonElement e = o.get(k);
            return e == null || e.isJsonNull() ? def : e.getAsBoolean();
        } catch (Exception ex) {
            return def;
        }
    }

    private static TileMapDoc map(String project, JsonObject o) {
        String name = CoreTools.s(o, "map");
        if (name.isEmpty()) name = CoreTools.s(o, "name");
        if (name.isEmpty()) {
            ArrayList<String> maps = TileMapIO.listMaps(project);
            if (maps.size() == 1) name = maps.get(0);
        }
        if (name.isEmpty()) throw new Gl.ToolError("'map' is required (use op list to see the saved maps)");
        TileMapDoc doc = TileMapIO.loadMap(project, name);
        if (doc == null) throw new Gl.ToolError("map not found: maps/" + name + ".json");
        doc.normalize();
        return doc;
    }

    private static TileLayer layerFor(TileMapDoc doc, String layer, TileAsset asset) {
        String name = layer == null ? "" : layer.trim();
        if (name.isEmpty()) name = asset != null && asset.isObject() ? TileMapDoc.L_OBJECTS : TileMapDoc.L_TERRAIN;
        TileLayer l = doc.layer(name);
        if (l == null) {
            String type = name.equalsIgnoreCase(TileMapDoc.L_COLLISION) || name.toLowerCase(Locale.ROOT).contains("colis")
                    ? "collision" : name.equalsIgnoreCase(TileMapDoc.L_OBJECTS) ? "objects" : "tiles";
            l = new TileLayer(name, type);
            l.ensure(doc.width, doc.height);
            int at = 0;
            while (at < doc.layers.size() && doc.layers.get(at) != null && doc.layers.get(at).isTiles()) at++;
            doc.layers.add(at, l);
        }
        return l;
    }

    private static ArrayList<int[]> cells(JsonObject o) {
        ArrayList<int[]> out = new ArrayList<>();
        JsonElement ce = o.get("cells");
        if (ce != null && ce.isJsonArray()) {
            for (JsonElement e : ce.getAsJsonArray()) {
                if (e == null || e.isJsonNull()) continue;
                if (e.isJsonArray()) {
                    JsonArray p = e.getAsJsonArray();
                    if (p.size() >= 2) out.add(new int[]{p.get(0).getAsInt(), p.get(1).getAsInt()});
                } else if (e.isJsonObject()) {
                    JsonObject p = e.getAsJsonObject();
                    out.add(new int[]{i(p, "x", 0), i(p, "y", 0)});
                }
            }
        }
        JsonElement re = o.get("rect");
        if (re != null && re.isJsonObject()) {
            JsonObject r = re.getAsJsonObject();
            int x = i(r, "x", 0), y = i(r, "y", 0), w = Math.max(1, i(r, "w", 1)), h = Math.max(1, i(r, "h", 1));
            for (int dy = 0; dy < h; dy++) for (int dx = 0; dx < w; dx++) out.add(new int[]{x + dx, y + dy});
        }
        JsonElement le = o.get("line");
        if (le != null && le.isJsonObject()) {
            JsonObject r = le.getAsJsonObject();
            int x0 = i(r, "x0", 0), y0 = i(r, "y0", 0), x1 = i(r, "x1", 0), y1 = i(r, "y1", 0);
            int dx = Math.abs(x1 - x0), sx = x0 < x1 ? 1 : -1;
            int dy = -Math.abs(y1 - y0), sy = y0 < y1 ? 1 : -1;
            int err = dx + dy, guard = 0;
            while (guard++ < 4096) {
                out.add(new int[]{x0, y0});
                if (x0 == x1 && y0 == y1) break;
                int e2 = 2 * err;
                if (e2 >= dy) { err += dy; x0 += sx; }
                if (e2 <= dx) { err += dx; y0 += sy; }
            }
        }
        if (out.isEmpty() && (o.has("x") || o.has("y"))) out.add(new int[]{i(o, "x", 0), i(o, "y", 0)});
        if (out.isEmpty()) throw new Gl.ToolError("'cells' ([[x,y], ...]), 'rect' {x,y,w,h}, 'line' {x0,y0,x1,y1} or 'x'/'y' is required");
        return out;
    }

    private static void check(TileMapDoc doc, int x, int y) {
        if (x < 0 || y < 0 || x >= doc.width || y >= doc.height)
            throw new Gl.ToolError("cell (" + x + "," + y + ") is outside the map (" + doc.width + "x" + doc.height + ")");
    }

    private static JsonObject one(String project, String op, JsonObject o) throws Exception {
        switch (op) {
            case "list": {
                JsonObject r = res(op, true, null);
                JsonArray maps = new JsonArray();
                for (String m : TileMapIO.listMaps(project)) maps.add(m);
                r.add("maps", maps);
                TilePalette p = TileMapIO.loadPalette(project);
                p.normalize();
                JsonArray cats = new JsonArray();
                for (String c : p.categories) cats.add(c);
                r.add("categories", cats);
                JsonArray assets = new JsonArray();
                for (TileAsset a : p.assets) {
                    if (a.pattern != null) continue; // stamps are editor-only; the map stores normal asset ids
                    JsonObject j = new JsonObject();
                    j.addProperty("id", a.id);
                    j.addProperty("name", a.name);
                    j.addProperty("category", a.category);
                    j.addProperty("image", a.image);
                    j.addProperty("solid", a.solid);
                    j.addProperty("role", a.role);
                    j.addProperty("autotile", a.autotile);
                    assets.add(j);
                }
                r.add("assets", assets);
                r.addProperty("tileW", p.tileW);
                r.addProperty("tileH", p.tileH);
                return r;
            }
            case "create": {
                String name = need(o, "name");
                String safe = TileMapIO.safeFileName(name);
                File f = TileMapIO.mapFile(project, safe);
                if (f.exists() && !b(o, "overwrite", false))
                    throw new Gl.ToolError("maps/" + safe + ".json already exists (set overwrite:true to replace it)");
                TilePalette p = TileMapIO.loadPalette(project);
                p.normalize();
                int tw = i(o, "tile_w", p.tileW), th = i(o, "tile_h", p.tileH);
                TileMapDoc d = TileMapDoc.create(safe, i(o, "width", 30), i(o, "height", 18), tw, th,
                        CoreTools.s(o, "background"));
                if (!TileMapIO.saveMap(project, d)) throw new Gl.ToolError("could not save maps/" + safe + ".json");
                JsonObject r = res(op, true, "created maps/" + safe + ".json");
                r.addProperty("map", d.name);
                r.addProperty("width", d.width);
                r.addProperty("height", d.height);
                r.addProperty("tileW", d.tileW);
                r.addProperty("tileH", d.tileH);
                return r;
            }
            case "paint":
            case "erase": {
                TileMapDoc d = map(project, o);
                TilePalette p = TileMapIO.loadPalette(project);
                p.normalize();
                boolean erase = op.equals("erase");
                String key = CoreTools.s(o, "asset");
                TileAsset asset = key.isEmpty() ? null : p.resolve(key);
                if (!erase && asset == null)
                    throw new Gl.ToolError("'asset' is required for paint (id or name; use op list to see the palette)");
                TileLayer l = layerFor(d, CoreTools.s(o, "layer"), asset);
                if (l == null) throw new Gl.ToolError("could not create the target layer");
                ArrayList<int[]> list = cells(o);
                int flags = 0;
                if (b(o, "flip_h", false)) flags |= TileXform.FLIP_H;
                if (b(o, "flip_v", false)) flags |= TileXform.FLIP_V;
                int rot = ((i(o, "rotate", 0) % 4) + 4) % 4;
                flags |= rot << 2;
                int changed = 0;
                for (int[] xy : list) {
                    int x = xy[0], y = xy[1];
                    check(d, x, y);
                    if (l.isCollision()) {
                        l.set(x, y, d.width, d.height, erase ? "0" : "1");
                    } else if (l.isObjects()) {
                        ArrayList<TileObject> keep = new ArrayList<>();
                        for (TileObject ob : l.objects) if (ob == null || ob.x != x || ob.y != y) keep.add(ob);
                        l.objects = keep;
                        if (!erase) {
                            TileObject ob = new TileObject(asset.name, asset.id, asset.role, x, y);
                            l.objects.add(ob);
                        }
                    } else {
                        l.set(x, y, d.width, d.height, erase ? "" : asset.id);
                        l.setFlags(x, y, d.width, d.height, erase ? 0 : flags);
                    }
                    changed++;
                }
                if (!TileMapIO.saveMap(project, d)) throw new Gl.ToolError("could not save maps/" + d.name + ".json");
                JsonObject r = res(op, true, null);
                r.addProperty("map", d.name);
                r.addProperty("layer", l.name);
                r.addProperty("cells", changed);
                if (asset != null) {
                    r.addProperty("asset", asset.id);
                    if (!asset.role.isEmpty()) r.addProperty("role", asset.role);
                }
                if (l.isTiles() && !erase) r.addProperty("flags", flags);
                return r;
            }
            case "import": {
                String source = CoreTools.s(o, "source");
                if (source.isEmpty()) source = CoreTools.s(o, "path");
                if (source.isEmpty()) throw new Gl.ToolError("'source' is required (project-relative or absolute image path)");
                File src = new File(source);
                if (!src.isAbsolute()) src = new File(project, source);
                if (!src.exists() || !src.isFile()) throw new Gl.ToolError("image not found: " + source);
                if (!TileMapIO.isImageFile(src)) throw new Gl.ToolError("not a supported image (png, jpg, jpeg, webp): " + source);
                int[] size = TileMapIO.imageSize(src);
                if (size == null) throw new Gl.ToolError("could not read the image: " + source);
                TilePalette p = TileMapIO.loadPalette(project);
                p.normalize();
                String rel = TileMapIO.copyImageIntoLibrary(project, src);
                String base = src.getName();
                int dot = base.lastIndexOf('.');
                if (dot > 0) base = base.substring(0, dot);
                int tw = Math.max(1, i(o, "tile_w", size[0]));
                int th = Math.max(1, i(o, "tile_h", size[1]));
                int sw = Math.max(1, i(o, "sw", tw));
                int sh = Math.max(1, i(o, "sh", th));
                String category = CoreTools.s(o, "category");
                if (category.isEmpty()) category = "Bloque";
                TileAsset a = new TileAsset();
                a.id = p.nextAssetId();
                a.name = p.uniqueName(CoreTools.s(o, "name").isEmpty() ? base : CoreTools.s(o, "name"));
                a.category = category;
                a.image = rel;
                a.sx = Math.max(0, i(o, "sx", 0));
                a.sy = Math.max(0, i(o, "sy", 0));
                a.sw = sw;
                a.sh = sh;
                a.tileW = tw;
                a.tileH = th;
                a.solid = b(o, "solid", category.equals("Bloque"));
                a.role = CoreTools.s(o, "role");
                a.autotile = b(o, "autotile", false);
                p.assets.add(a);
                p.normalize();
                if (!TileMapIO.savePalette(project, p)) throw new Gl.ToolError("could not save tiles/palette.json");
                JsonObject r = res(op, true, "imported tiles/images/" + new File(rel).getName());
                r.addProperty("id", a.id);
                r.addProperty("name", a.name);
                r.addProperty("category", a.category);
                r.addProperty("image", a.image);
                r.addProperty("solid", a.solid);
                r.addProperty("role", a.role);
                return r;
            }
            case "export": {
                TileMapDoc d = map(project, o);
                TilePalette p = TileMapIO.loadPalette(project);
                p.normalize();
                TileMapIO.ExportResult ex = TileMapIO.export(project, d, p);
                if (ex == null || !ex.ok) throw new Gl.ToolError(ex == null || ex.error == null || ex.error.isEmpty() ? "export failed" : ex.error);
                JsonObject r = res(op, true, "exported maps/" + d.name);
                r.addProperty("map", d.name);
                r.addProperty("tmx", ex.tmxPath);
                r.addProperty("atlas", ex.atlasPath);
                r.addProperty("tiles", ex.atlasTiles);
                r.addProperty("colliders", ex.solidRects.size());
                r.addProperty("objects", ex.objects.size());
                return r;
            }
            case "add_to_scene": {
                final TileMapDoc d = map(project, o);
                final TilePalette p = TileMapIO.loadPalette(project);
                p.normalize();
                final TileMapIO.ExportResult ex = TileMapIO.export(project, d, p);
                if (ex == null || !ex.ok) throw new Gl.ToolError(ex == null || ex.error == null || ex.error.isEmpty() ? "export failed" : ex.error);
                TileMapScene.Result added = Gl.run(() -> TileMapScene.addToScene(d, p, ex));
                if (added == null || !added.ok) throw new Gl.ToolError(added == null || added.error == null || added.error.isEmpty() ? "could not add the map to the scene" : added.error);
                JsonObject r = res(op, true, added.message);
                r.addProperty("map", d.name);
                r.addProperty("element", added.mapElement);
                r.addProperty("colliders", added.colliders);
                r.addProperty("objects", added.objects);
                return r;
            }
            default:
                return res(op, false, "unknown op (list|create|paint|erase|import|export|add_to_scene)");
        }
    }
}
