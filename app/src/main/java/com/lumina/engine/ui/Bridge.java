package com.lumina.engine.ui;

import com.badlogic.gdx.Gdx;
import com.badlogic.gdx.scenes.scene2d.Actor;
import com.lumina.engine.Helpers.PropertySet;
import com.lumina.engine.editor.LibgdxEditor;
import com.lumina.engine.editor.TestApp;
import com.lumina.engine.editor.items.EditorItem;
import com.lumina.engine.editor.ui.ControlLayer;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Bridge from the Android UI thread to the LibGDX editor (GL thread).
 * UI code never touches actors directly: it posts work with {@link #gl} and gets
 * plain-data snapshots back on the UI thread with {@link #query}.
 */
public final class Bridge {
    private Bridge() {}

    public interface Work<T> { T run() throws Exception; }
    public interface Result<T> { void on(T value); }

    public static TestApp app() { return TestApp.getCurrentApp(); }

    public static LibgdxEditor editor() {
        TestApp a = app();
        return a == null ? null : a.getEditor();
    }

    public static ControlLayer controls() {
        TestApp a = app();
        return a == null ? null : a.getControlLayer();
    }

    public static boolean ready() {
        return Gdx.app != null && app() != null && editor() != null && controls() != null;
    }

    /** Run on the GL thread; errors are reported as a toast instead of crashing. */
    public static void gl(Runnable r) {
        if (Gdx.app == null) return;
        Gdx.app.postRunnable(() -> {
            try {
                r.run();
            } catch (Throwable t) {
                report(t);
            }
        });
    }

    /** Compute on the GL thread, deliver the result on the UI thread. */
    public static <T> void query(Work<T> work, Result<T> result) {
        if (Gdx.app == null) return;
        Gdx.app.postRunnable(() -> {
            T v;
            try {
                v = work.run();
            } catch (Throwable t) {
                report(t);
                return;
            }
            final T value = v;
            Ui.ui(() -> result.on(value));
        });
    }

    private static void report(Throwable t) {
        try {
            Gdx.files.external("logs/native_ui_errors.txt").writeString(android.util.Log.getStackTraceString(t) + "\n----\n", true);
        } catch (Throwable ignored) {}
        if (com.lumina.engine.NebulonApp.getContext() != null)
            Ui.toast(com.lumina.engine.NebulonApp.getContext(), "Error: " + t);
    }

    // ---------------------------------------------------------------- snapshots (call on GL thread)

    /** Plain copy of a property set (all values as strings). */
    public static LinkedHashMap<String, String> snapshot(PropertySet<String, Object> ps) {
        LinkedHashMap<String, String> m = new LinkedHashMap<>();
        if (ps == null) return m;
        for (Map.Entry<String, Object> e : ps.entrySet())
            m.put(e.getKey(), e.getValue() == null ? "" : String.valueOf(e.getValue()));
        return m;
    }

    /** One row of the elements list. */
    public static class ItemInfo {
        public String name, type, parent, image;
        /** Prefab instance marks: pid of this element within its prefab ("" = not part of one), prefab path on the instance root. */
        public String pid = "", prefab = "";
        public boolean visible, locked, selected, isLight;
        public int depth;
        /** direct children, and whether a parent above is hidden / locked (then this one is too, visually) */
        public int children;
        public boolean ancHidden, ancLocked;
        public String scene = "";
    }

    /** Elements in display order (roots then their children), on the GL thread. */
    public static ArrayList<ItemInfo> items() {
        ArrayList<ItemInfo> out = new ArrayList<>();
        LibgdxEditor ed = editor();
        if (ed == null) return out;
        Actor sel = ed.getSelectedActor();
        HashMap<String, PropertySet<String, Object>> byName = new HashMap<>();
        ArrayList<PropertySet<String, Object>> order = new ArrayList<>();
        HashMap<String, String> types = new HashMap<>();
        for (Actor a : ed.getActors()) {
            if (!(a instanceof EditorItem)) continue;
            PropertySet<String, Object> ps = PropertySet.getPropertySet(a);
            if (ps == null || !ps.containsKey("name")) continue;
            String name = ps.getString("name");
            if (name == null) continue;
            byName.put(name, ps);
            order.add(ps);
            String t;
            try { t = ((EditorItem) a).getTypeName(); } catch (Throwable e) { t = a.getClass().getSimpleName(); }
            types.put(name, t);
        }
        // sort by z like the editor does
        java.util.Collections.sort(order, (x, y) -> Float.compare(num(x.getString("z")), num(y.getString("z"))));
        // Build the hierarchy once (O(n)) instead of scanning every element for each parent on the GL thread.
        HashMap<String, ArrayList<PropertySet<String, Object>>> children = new HashMap<>();
        ArrayList<PropertySet<String, Object>> roots = new ArrayList<>();
        for (PropertySet<String, Object> ps : order) {
            String name = ps.getString("name");
            if (name == null) continue;
            String parent = ps.getString("parent");
            if (parent != null && !parent.isEmpty() && !parent.equals(name) && byName.containsKey(parent)) {
                ArrayList<PropertySet<String, Object>> list = children.get(parent);
                if (list == null) {
                    list = new ArrayList<>();
                    children.put(parent, list);
                }
                list.add(ps);
            } else {
                roots.add(ps);
            }
        }
        String scene = ed.getScene();
        java.util.HashSet<String> seen = new java.util.HashSet<>();
        for (PropertySet<String, Object> ps : roots)
            addTree(ps, 0, children, types, sel, out, seen, false, false, scene);
        return out;
    }

    private static void addTree(PropertySet<String, Object> ps, int depth,
                                HashMap<String, ArrayList<PropertySet<String, Object>>> children,
                                HashMap<String, String> types, Actor sel, ArrayList<ItemInfo> out, java.util.HashSet<String> seen,
                                boolean ancHidden, boolean ancLocked, String scene) {
        String name = ps.getString("name");
        if (name == null || depth > 256 || !seen.add(name)) return;
        ItemInfo i = new ItemInfo();
        i.name = name;
        i.type = types.get(name);
        String parent = ps.getString("parent");
        i.parent = parent == null ? "" : parent;
        i.image = ps.containsKey("image") ? ps.getString("image") : "";
        i.pid = ps.containsKey("pid") ? ps.getString("pid") : "";
        i.prefab = ps.containsKey("prefab") ? ps.getString("prefab") : "";
        i.visible = !"false".equals(ps.getString("Visible"));
        i.locked = "true".equals(ps.getString("lock"));
        i.selected = sel != null && name.equals(sel.getName());
        i.isLight = i.type != null && i.type.toLowerCase().contains("light");
        i.depth = depth;
        i.ancHidden = ancHidden;
        i.ancLocked = ancLocked;
        i.scene = scene == null ? "" : scene;
        ArrayList<PropertySet<String, Object>> kids = children.get(name);
        i.children = kids == null ? 0 : kids.size();
        out.add(i);
        if (kids == null) return;
        for (PropertySet<String, Object> c : kids) {
            String childName = c.getString("name");
            if (childName == null || name.equals(childName)) continue;
            if (!name.equals(c.getString("parent"))) continue;
            addTree(c, depth + 1, children, types, sel, out, seen, ancHidden || !i.visible, ancLocked || i.locked, scene);
        }
    }

    public static float num(String s) {
        if (s == null) return 0;
        try { return Float.parseFloat(s); } catch (Exception e) { return 0; }
    }

    /** Find an editor item by name (GL thread). */
    public static Actor actor(String name) {
        LibgdxEditor ed = editor();
        if (ed == null) return null;
        for (Actor a : ed.getActors())
            if (a instanceof EditorItem && name.equals(a.getName())) return a;
        return null;
    }

    // ---------------------------------------------------------------- tutorial snapshots (GL thread)

    /** One element with all its properties and its rectangle on the GL view (pixels, y down). */
    public static class ElemState {
        public String name, type;
        public LinkedHashMap<String, String> props;
        public float l, t, r, b;
        public boolean selected;
    }

    public static ArrayList<ElemState> elements() {
        ArrayList<ElemState> out = new ArrayList<>();
        LibgdxEditor ed = editor();
        if (ed == null) return out;
        Actor sel = ed.getSelectedActor();
        for (Actor a : ed.getActors()) {
            if (!(a instanceof EditorItem)) continue;
            PropertySet<String, Object> ps = PropertySet.getPropertySet(a);
            if (ps == null || !ps.containsKey("name")) continue;
            ElemState e = new ElemState();
            e.name = ps.getString("name");
            try { e.type = ((EditorItem) a).getTypeName(); } catch (Throwable t) { e.type = a.getClass().getSimpleName(); }
            e.props = snapshot(ps);
            e.selected = a == sel;
            try {
                com.badlogic.gdx.math.Vector2 p0 = a.localToStageCoordinates(new com.badlogic.gdx.math.Vector2(0, 0));
                com.badlogic.gdx.math.Vector2 p1 = a.localToStageCoordinates(new com.badlogic.gdx.math.Vector2(a.getWidth(), a.getHeight()));
                ed.stageToScreenCoordinates(p0);
                ed.stageToScreenCoordinates(p1);
                e.l = Math.min(p0.x, p1.x);
                e.r = Math.max(p0.x, p1.x);
                e.t = Math.min(p0.y, p1.y);
                e.b = Math.max(p0.y, p1.y);
            } catch (Throwable ignored) {}
            out.add(e);
        }
        return out;
    }
}
