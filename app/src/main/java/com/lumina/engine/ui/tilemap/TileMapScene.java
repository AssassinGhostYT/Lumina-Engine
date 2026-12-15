package com.lumina.engine.ui.tilemap;

import com.badlogic.gdx.scenes.scene2d.Actor;
import com.lumina.engine.editor.LibgdxEditor;
import com.lumina.engine.editor.TestApp;
import com.lumina.engine.editor.ui.ControlLayer;
import com.lumina.engine.editor.ui.sub.PropertyEditing;
import com.lumina.engine.ui.Bridge;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Adds an exported map to the current scene: a MAP element (TMX), merged invisible STATIC BOX colliders for the
 * effective collision grid, and one BOX per map object (player/enemy DYNAMIC, chest/flag/item/spawn sensor STATIC).
 * Every method here must run on the GL thread.
 */
public final class TileMapScene {
    private TileMapScene() {}

    public static class Result {
        public boolean ok = false;
        public String error = "";
        public String message = "";
        public String mapElement = "";
        public int colliders = 0;
        public int objects = 0;
    }

    private static HashSet<String> names(LibgdxEditor ed, Actor first) {
        HashSet<String> out = new HashSet<>();
        ArrayList<String> bodies = ed.getBodiesList();
        if (bodies != null) out.addAll(bodies);
        if (first != null && first.getName() != null) out.add(first.getName());
        return out;
    }

    private static String uniqueName(LibgdxEditor ed, HashSet<String> used, String base) {
        String b = base == null || base.trim().isEmpty() ? "Map" : base.trim().replaceAll("[^A-Za-z0-9_]", "_");
        if (b.isEmpty() || !Character.isLetter(b.charAt(0))) b = "M_" + b;
        String name = b;
        int n = 2;
        while (used.contains(name)) name = b + n++;
        used.add(name);
        return name;
    }

    private static String nameOf(TestApp app, Actor a, HashSet<String> used, String base) {
        String want = uniqueName(Bridge.editor(), used, base);
        PropertyEditing.applyString(app, "name", want);
        // applyString changes the actor name; fall back to the requested name if anything went wrong
        return a.getName() != null && !a.getName().isEmpty() ? a.getName() : want;
    }

    /**
     * Adds the exported map to the scene and saves the project. {@code export} must come from
     * {@link TileMapIO#export} for the same doc/palette.
     */
    public static Result addToScene(TileMapDoc doc, TilePalette palette, TileMapIO.ExportResult export) {
        Result r = new Result();
        try {
            TestApp app = Bridge.app();
            LibgdxEditor ed = Bridge.editor();
            ControlLayer controls = Bridge.controls();
            if (app == null || ed == null || controls == null) {
                r.error = "No project open";
                return r;
            }
            if (doc == null) {
                r.error = "No map open";
                return r;
            }
            if (export == null || !export.ok || export.tmxRel == null || export.tmxRel.isEmpty()) {
                r.error = export != null && export.error != null && !export.error.isEmpty() ? export.error : "Export failed";
                return r;
            }
            doc.normalize();
            HashSet<String> used = names(ed, ed.getSelectedActor());

            // 1) MAP element
            controls.actionAddBody(8);
            Actor mapActor = ed.getSelectedActor();
            if (mapActor == null) {
                r.error = "The editor could not create the MAP element";
                return r;
            }
            String mapName = nameOf(app, mapActor, used, doc.name);
            LinkedHashMap<String, String> mapProps = new LinkedHashMap<>();
            mapProps.put("Map", export.tmxRel);
            mapProps.put("x", "0");
            mapProps.put("y", "0");
            mapProps.put("z", "0");
            mapProps.put("Visible", "true");
            PropertyEditing.applyProperties(app, mapProps);
            r.mapElement = mapName;

            // 2) merged invisible static collision boxes (editor pixels, y up)
            int index = 0;
            for (int[] rect : export.solidRects) {
                index++;
                controls.actionAddBody(0);
                Actor box = ed.getSelectedActor();
                if (box == null) continue;
                String boxName = nameOf(app, box, used, doc.name + "_col_" + index);
                LinkedHashMap<String, String> p = new LinkedHashMap<>();
                p.put("type", "STATIC");
                p.put("Visible", "false");
                p.put("x", String.valueOf(rect[0] * doc.tileW));
                p.put("y", String.valueOf((doc.height - rect[1] - rect[3]) * doc.tileH));
                p.put("width", String.valueOf(rect[2] * doc.tileW));
                p.put("height", String.valueOf(rect[3] * doc.tileH));
                p.put("ColliderX", "0");
                p.put("ColliderY", "0");
                p.put("Collider Width", String.valueOf(rect[2] * doc.tileW));
                p.put("Collider Height", String.valueOf(rect[3] * doc.tileH));
                p.put("isSensor", "false");
                p.put("Active", "true");
                p.put("image", "");
                p.put("z", "0");
                PropertyEditing.applyProperties(app, p);
                r.colliders++;
            }

            // 3) objects
            int objIndex = 0;
            for (TileMapIO.ExportObject eo : export.objects) {
                if (eo == null) continue;
                objIndex++;
                String role = eo.role == null ? "" : eo.role.toLowerCase(java.util.Locale.ROOT);
                controls.actionAddBody(0);
                Actor actor = ed.getSelectedActor();
                if (actor == null) continue;
                String base = doc.name + "_" + (role.isEmpty() ? "obj" : role) + "_" + objIndex;
                nameOf(app, actor, used, base);
                boolean dynamic = role.equals("player") || role.equals("enemy");
                boolean spawn = role.equals("spawn");
                LinkedHashMap<String, String> p = new LinkedHashMap<>();
                p.put("type", dynamic ? "DYNAMIC" : "STATIC");
                p.put("isSensor", dynamic ? "false" : "true");
                p.put("Active", "true");
                p.put("Visible", "true");
                p.put("image", eo.spriteRel == null ? "" : eo.spriteRel);
                p.put("x", String.valueOf(eo.x));
                p.put("y", String.valueOf(eo.y));
                p.put("z", spawn ? "4" : "5");
                p.put("width", String.valueOf(eo.w));
                p.put("height", String.valueOf(eo.h));
                p.put("ColliderX", "0");
                p.put("ColliderY", "0");
                p.put("Collider Width", String.valueOf(eo.w));
                p.put("Collider Height", String.valueOf(eo.h));
                p.put("Fixed Rotation", role.equals("player") || role.equals("enemy") ? "true" : "false");
                PropertyEditing.applyProperties(app, p);
                r.objects++;
            }

            // leave the map selected
            Actor sel = Bridge.actor(mapName);
            if (sel != null) ed.selectActor(sel);
            ed.getProject().save(ed);
            r.ok = true;
            r.message = "Map '" + mapName + "' added to scene: 1 MAP, " + r.colliders + " colliders, " + r.objects + " objects";
            return r;
        } catch (Throwable t) {
            r.ok = false;
            r.error = t.getMessage() == null ? String.valueOf(t) : t.getMessage();
            return r;
        }
    }
}
