package com.lumina.engine.editor.ui.sub;

import com.badlogic.gdx.Gdx;
import com.badlogic.gdx.files.FileHandle;
import com.badlogic.gdx.scenes.scene2d.Actor;
import com.badlogic.gdx.utils.Array;
import com.lumina.engine.Helpers.PropertySet;
import com.lumina.engine.editor.LibgdxEditor;
import com.lumina.engine.editor.TestApp;
import com.lumina.engine.editor.items.EditorItem;
import com.lumina.engine.editor.utils.EditorAction;
import com.lumina.engine.runtime.Utils.Utils;

/**
 * The "commit a property value" logic for every property type, shared by the LibGDX
 * {@link EditorField} and the native Android properties panel so both behave identically
 * (same undo entries, same item refresh calls).
 * All methods must run on the GL thread and act on the editor's selected actor.
 * Methods returning String return null on success or an error message.
 */
public final class PropertyEditing {
    private PropertyEditing() {}

    private static PropertySet<String, Object> ps(LibgdxEditor editor) {
        return PropertySet.getPropertySet(editor.getSelectedActor());
    }

    /** type "script": value from the body-script selector ("name" or "scene/name"). */
    public static void applyScript(TestApp app, String field, String script) {
        try {
            if (script.startsWith("/") && script.length() > 1)
                script = script.substring(1);
            LibgdxEditor editor = app.getEditor();
            PropertySet<String, Object> ps = ps(editor);
            String old = ps.getString(field);
            ps.put(field, script);
            editor.getSaveState();
            EditorAction.propertiesChanged(editor, editor.getSelectedActor().getName(), field, new String[]{field, script}, new String[]{field, old});
        } catch (Exception ignored) {}
    }

    /** type "body": single body name, or "(a)(b)" for Collision. */
    public static String applyBody(TestApp app, String field, String value) {
        try {
            LibgdxEditor editor = app.getEditor();
            if (field.equals("parent")) {
                if (com.lumina.engine.prefab.PrefabSession.isTemp(editor)) {
                    if (com.lumina.engine.prefab.PrefabSession.isRoot(editor.getSelectedActor()) || value.equals(""))
                        return com.lumina.engine.ui.Tr.t("prefab_parent_locked", "Everything in a prefab stays under its root");
                }
                // the world position stays; self and cycles are refused; one undo step
                String err = com.lumina.engine.editor.Hierarchy.setParent(editor, editor.getSelectedActor().getName(), value, true);
                if (err != null) return err;
                editor.getSaveState();
                return null;
            }
            PropertySet<String, Object> ps = ps(editor);
            String old = ps.getString(field);
            ps.put(field, value);
            editor.getSaveState();
            if (field.equals("parent") && app.getControlLayer() != null)
                app.getControlLayer().getBodiesList().update(true);
            EditorAction.propertiesChanged(editor, editor.getSelectedActor().getName(), field, new String[]{field, value}, new String[]{field, old});
        } catch (Exception ignored) {}
        return null;
    }

    /** type "file" (file / font / map), for a path relative to the picker root (starts with "/"). Not for TTF/OTF fonts. */
    public static void applyFile(TestApp app, String field, String path) {
        LibgdxEditor editor = app.getEditor();
        PropertySet<String, Object> propertySet = ps(editor);
        String old = propertySet.getString(field);
        String stored = field.equals("font") ? path : path.replace("/", Utils.seperator);
        propertySet.put(field, stored);
        ((EditorItem) editor.getSelectedActor()).setProperties(propertySet);
        editor.getSaveState();
        EditorAction a = EditorAction.propertiesChanged(editor, editor.getSelectedActor().getName(), field, new String[]{field, stored}, new String[]{field, old});
        if (a != null) a.setItemProperties(); // null when the value did not change
    }

    /** Root folder and extensions used by the "file" type picker for this field. */
    public static String fileRoot(LibgdxEditor editor, String field) {
        if (field.equals("animation")) return editor.getProject().get("anims");
        return field.equals("font") ? editor.getProject().getPath()
                : (field.toLowerCase().equals("map") ? editor.getProject().getImagesPath() : editor.getProject().get("files"));
    }

    public static String[] fileExtensions(String field) {
        if (field.equals("animation")) return new String[0];
        return field.equals("font") ? new String[]{"lmf", "ttf", "otf"}
                : (field.toLowerCase().equals("map") ? new String[]{"tmx"} : new String[]{"p", "particle"});
    }

    /** TTF/OTF font: opens the (LibGDX) bitmap font creator, then stores the generated lmf font. */
    public static void applyTtfFont(TestApp app, String field, FileHandle fhandle, String path) {
        LibgdxEditor editor = app.getEditor();
        PropertySet<String, Object> propertySet = ps(editor);
        String old = propertySet.getString(field);
        app.getFileBrowser().getBitmapFontEditor().setData(fhandle.parent(), null).setOnSave((name, p) -> {
            name = (path.contains("/") ? path.substring(0, path.lastIndexOf("/")) : "") + "/" + name;
            while (name.contains("//")) name = name.replace("//", "/");
            propertySet.put(field, name);
            ((EditorItem) (editor.getSelectedActor())).setProperties(propertySet);
            editor.getSaveState();
            EditorAction.propertiesChanged(editor, editor.getSelectedActor().getName(), field, new String[]{field, name}, new String[]{field, old}).setItemProperties();
        }).setTTF("/" + fhandle.name()).show(app.getUiStage());
    }

    /** type "color": hex like "#FFFFFFFF" (LibGDX Color.toString style is also accepted). */
    public static void applyColor(TestApp app, String field, String value) {
        LibgdxEditor editor = app.getEditor();
        if (editor.getEditTargets().size() > 1) { applyValueMulti(editor, field, value, true); return; }
        PropertySet<String, Object> p = ps(editor);
        String old = p.getString(field);
        p.put(field, value);
        ((EditorItem) (editor.getSelectedActor())).setProperties(p);
        editor.updateProperties();
        editor.getSaveState();
        EditorAction.propertiesChanged(editor, editor.getSelectedActor().getName(), field, new String[]{field, value}, new String[]{field, old}).updateEditorProperties().setItemProperties();
    }

    /** type "float". */
    public static void applyFloat(TestApp app, String field, float f) {
        try {
            LibgdxEditor editor = app.getEditor();
            java.util.ArrayList<Actor> targets = editor.getEditTargets();
            if (targets.size() > 1) {
                applyFloatMulti(editor, field, f, targets);
                return;
            }
            Actor selectedNow = editor.getSelectedActor();
            if (selectedNow instanceof com.lumina.engine.editor.items.Editor3DItem && isTransform3D(field)) {
                applyFloat3D(editor, selectedNow, field, f);
                return;
            }
            PropertySet<String, Object> propertySet = ps(editor);
            String old = propertySet.getString(field);
            // x / y / rotation of an element move (rotate) everything inside it too, as one undo step
            java.util.ArrayList<com.badlogic.gdx.scenes.scene2d.Actor> kids = null;
            java.util.ArrayList<String[]> kidsBefore = null;
            if (field.equals("x") || field.equals("y") || field.equals("rotation")) {
                kids = com.lumina.engine.editor.Hierarchy.descendantsOf(editor, editor.getSelectedActor().getName());
                if (kids.isEmpty()) kids = null;
                else kidsBefore = com.lumina.engine.editor.Hierarchy.snapshot(kids);
            }
            propertySet.put(field, f);
            if (kids != null) {
                float oldF = 0;
                try { oldF = Float.parseFloat(old); } catch (Exception ignored) {}
                float d = f - oldF;
                if (field.equals("x")) com.lumina.engine.editor.Hierarchy.move(kids, d, 0);
                else if (field.equals("y")) com.lumina.engine.editor.Hierarchy.move(kids, 0, d);
                else {
                    com.badlogic.gdx.scenes.scene2d.Actor sel = editor.getSelectedActor();
                    com.lumina.engine.editor.Hierarchy.rotate(kids, sel.getX() + sel.getWidth() * 0.5f, sel.getY() + sel.getHeight() * 0.5f, d);
                }
            }
            Array<String> oldValues = new Array<>(), newValues = new Array<>();
            newValues.add(field);
            newValues.add(String.valueOf(f));
            oldValues.add(field);
            oldValues.add(old);
            String[][] mirrors = {{"radius", "Collider Radius"}, {"width", "Collider Width"}, {"height", "Collider Height"}};
            for (String[] m : mirrors) {
                if (field.equals(m[0]) && propertySet.containsKey(m[1])) {
                    oldValues.add(m[1]);
                    oldValues.add(propertySet.getString(m[1]));
                    propertySet.put(m[1], f);
                    newValues.add(m[1]);
                    newValues.add(String.valueOf(f));
                }
            }
            String[] oldArray = new String[oldValues.size], newArray = new String[newValues.size];
            for (int i = 0; i < oldValues.size; i++) {
                oldArray[i] = oldValues.get(i);
                newArray[i] = newValues.get(i);
            }
            EditorAction action = kids == null
                    ? EditorAction.propertiesChanged(editor, editor.getSelectedActor().getName(), field, newArray, oldArray)
                    : EditorAction.propertiesChangedQuiet(editor, editor.getSelectedActor().getName(), field, newArray, oldArray);
            editor.updateProperties();
            editor.getSaveState();
            if (field.equals("tileX") || field.equals("tileY") || field.toLowerCase().contains("progress")) {
                ((EditorItem) (editor.getSelectedActor())).setProperties(propertySet);
                if (action != null) action.setItemProperties();
            } else {
                ((EditorItem) editor.getSelectedActor()).update();
                if (action != null) action.updateItemProperties();
            }
            if (kids != null) com.lumina.engine.editor.Hierarchy.pushMove(editor, action, kidsBefore, field);
            editor.getSaveState();
        } catch (Exception ex) {
            Gdx.files.external("floatUndo.txt").writeString("error : " + Utils.getStackTraceString(ex) + "\n" + "_".repeat(15) + "\n", true);
        }
    }

    /** True for the 9 transform keys of a 3D element (children follow only these). */
    private static boolean isTransform3D(String field) {
        if (field == null) return false;
        for (String k : com.lumina.engine.editor.items.Editor3DItem.TRANSFORM_KEYS_3D)
            if (k.equals(field)) return true;
        return false;
    }

    /** 3D scale stays finite and in the safe range (mirroring with a negative value is allowed). */
    private static float clamp3DValue(String field, float value) {
        if (field != null && field.startsWith("Scale ")) return com.lumina.engine.runtime.d3.Object3D.clampScale(value);
        return value;
    }

    private static String clamp3DString(String field, String value) {
        if (field == null || !field.startsWith("Scale ") || value == null) return value;
        try {
            float f = Float.parseFloat(value.trim());
            return String.valueOf(com.lumina.engine.runtime.d3.Object3D.clampScale(f));
        } catch (Exception e) {
            return value;
        }
    }

    /** A 3D transform value (x, y, z, Rotation X/Y/Z, Scale X/Y/Z): children follow, one undo step. */
    private static void applyFloat3D(LibgdxEditor editor, Actor selected, String field, float f) {
        PropertySet<String, Object> ps = PropertySet.getPropertySet(selected);
        if (ps == null) return;
        String name = selected.getName();
        String old = ps.getString(field);
        f = clamp3DValue(field, f);
        java.util.ArrayList<String[]> before = com.lumina.engine.editor.items.Editor3DItem.snapshot3DDescendants(editor, name, null);
        ps.put(field, f);
        ((EditorItem) selected).update();
        com.lumina.engine.editor.items.Editor3DItem.propagate3DChildren(editor, name);
        EditorAction main = EditorAction.propertiesChangedQuiet(editor, name, field, new String[]{field, String.valueOf(f)}, new String[]{field, old});
        if (main != null) main.updateEditorProperties().updateItemProperties();
        java.util.ArrayList<EditorAction> desc = com.lumina.engine.editor.items.Editor3DItem.diff3DActions(editor, before, field);
        com.lumina.engine.editor.items.Editor3DItem.push3DBatch(editor, field, main, desc);
        editor.updateProperties();
        editor.getSaveState();
    }

    /** One value for every multi-selected element, as a single undo step. */
    private static void applyFloatMulti(LibgdxEditor editor, String field, float f, java.util.ArrayList<Actor> targets) {
        java.util.ArrayList<EditorAction> subs = new java.util.ArrayList<>();
        java.util.HashSet<String> selected3D = new java.util.HashSet<>();
        for (Actor a : targets) if (a instanceof com.lumina.engine.editor.items.Editor3DItem) selected3D.add(a.getName());
        java.util.LinkedHashMap<Actor, java.util.ArrayList<String[]>> before3D = new java.util.LinkedHashMap<>();
        boolean transform3D = isTransform3D(field);
        for (Actor a : targets) {
            if (transform3D && a instanceof com.lumina.engine.editor.items.Editor3DItem)
                before3D.put(a, com.lumina.engine.editor.items.Editor3DItem.snapshot3DDescendants(editor, a.getName(), selected3D));
            PropertySet<String, Object> ps = PropertySet.getPropertySet(a);
            String old = ps.getString(field);
            float v = a instanceof com.lumina.engine.editor.items.Editor3DItem ? clamp3DValue(field, f) : f;
            ps.put(field, v);
            Array<String> oldValues = new Array<>(), newValues = new Array<>();
            newValues.add(field);
            newValues.add(String.valueOf(v));
            oldValues.add(field);
            oldValues.add(old);
            String[][] mirrors = {{"radius", "Collider Radius"}, {"width", "Collider Width"}, {"height", "Collider Height"}};
            for (String[] m : mirrors) {
                if (field.equals(m[0]) && ps.containsKey(m[1])) {
                    oldValues.add(m[1]);
                    oldValues.add(ps.getString(m[1]));
                    ps.put(m[1], f);
                    newValues.add(m[1]);
                    newValues.add(String.valueOf(f));
                }
            }
            String[] oldArray = new String[oldValues.size], newArray = new String[newValues.size];
            for (int i = 0; i < oldValues.size; i++) {
                oldArray[i] = oldValues.get(i);
                newArray[i] = newValues.get(i);
            }
            ((EditorItem) a).update();
            EditorAction action = EditorAction.propertiesChangedQuiet(editor, a.getName(), field, newArray, oldArray);
            if (action != null) {
                if (a instanceof com.lumina.engine.editor.items.Editor3DItem) action.updateItemProperties();
                subs.add(action);
            }
        }
        // 3D children follow their edited parent, but explicitly selected child targets keep their own value
        for (java.util.Map.Entry<Actor, java.util.ArrayList<String[]>> e : before3D.entrySet()) {
            String name = e.getKey().getName();
            com.lumina.engine.editor.items.Editor3DItem.propagate3DChildren(editor, name, selected3D);
            subs.addAll(com.lumina.engine.editor.items.Editor3DItem.diff3DActions(editor, e.getValue(), field));
        }
        if (!subs.isEmpty()) editor.pushUndoEvent(EditorAction.batch(editor, field, subs));
        editor.updateProperties();
        editor.getSaveState();
    }

    /** Same value for every multi-selected element; {@code setProperties} also rebuilds the item look. */
    private static void applyValueMulti(LibgdxEditor editor, String field, String value, boolean setProperties) {
        java.util.ArrayList<EditorAction> subs = new java.util.ArrayList<>();
        for (Actor a : editor.getEditTargets()) {
            PropertySet<String, Object> ps = PropertySet.getPropertySet(a);
            String old = ps.getString(field);
            ps.put(field, value);
            if (setProperties) ((EditorItem) a).setProperties(ps);
            else ((EditorItem) a).update();
            EditorAction action = EditorAction.propertiesChangedQuiet(editor, a.getName(), field, new String[]{field, value}, new String[]{field, old});
            if (action != null) subs.add(action);
        }
        if (!subs.isEmpty()) editor.pushUndoEvent(EditorAction.batch(editor, field, subs));
        editor.updateProperties();
        editor.getSaveState();
    }

    /** Paste a group of properties into the selected element(s) as one undo step. */
    public static void applyProperties(TestApp app, java.util.Map<String, String> props) {
        try {
            LibgdxEditor editor = app.getEditor();
            java.util.ArrayList<Actor> targets = editor.getEditTargets();
            java.util.ArrayList<EditorAction> subs = new java.util.ArrayList<>();
            java.util.HashSet<String> selected3D = new java.util.HashSet<>();
            for (Actor a : targets) if (a instanceof com.lumina.engine.editor.items.Editor3DItem) selected3D.add(a.getName());
            boolean hasTransform = false;
            for (String k : props.keySet()) if (isTransform3D(k)) { hasTransform = true; break; }
            java.util.LinkedHashMap<Actor, java.util.ArrayList<String[]>> before3D = new java.util.LinkedHashMap<>();
            for (Actor a : targets) {
                if (hasTransform && a instanceof com.lumina.engine.editor.items.Editor3DItem)
                    before3D.put(a, com.lumina.engine.editor.items.Editor3DItem.snapshot3DDescendants(editor, a.getName(), selected3D));
                PropertySet<String, Object> ps = PropertySet.getPropertySet(a);
                Array<String> oldValues = new Array<>(), newValues = new Array<>();
                for (java.util.Map.Entry<String, String> e : props.entrySet()) {
                    String k = e.getKey();
                    if (k == null || k.isEmpty() || k.equals("name") || k.equals("Script") || k.equals("pid") || k.equals("pbase") || k.equals("parent")) continue;
                    String value = a instanceof com.lumina.engine.editor.items.Editor3DItem ? clamp3DString(k, e.getValue()) : e.getValue();
                    oldValues.add(k);
                    oldValues.add(ps.getString(k));
                    ps.put(k, value);
                    newValues.add(k);
                    newValues.add(value);
                }
                if (newValues.size == 0) continue;
                String[] oldArray = new String[oldValues.size], newArray = new String[newValues.size];
                for (int i = 0; i < oldValues.size; i++) { oldArray[i] = oldValues.get(i); newArray[i] = newValues.get(i); }
                ((EditorItem) a).setProperties(ps);
                ((EditorItem) a).update();
                EditorAction action = EditorAction.propertiesChangedQuiet(editor, a.getName(), "paste properties", newArray, oldArray);
                if (action != null) subs.add(action);
            }
            for (java.util.Map.Entry<Actor, java.util.ArrayList<String[]>> e : before3D.entrySet()) {
                String name = e.getKey().getName();
                com.lumina.engine.editor.items.Editor3DItem.propagate3DChildren(editor, name, selected3D);
                subs.addAll(com.lumina.engine.editor.items.Editor3DItem.diff3DActions(editor, e.getValue(), "paste properties"));
            }
            if (!subs.isEmpty()) editor.pushUndoEvent(EditorAction.batch(editor, "paste properties", subs));
            editor.updateProperties();
            editor.getSaveState();
        } catch (Exception ignored) {}
    }

    /** Back to the neutral transform of the selected element(s), as one undo step. */
    public static void resetTransform(TestApp app) {
        try {
            LibgdxEditor editor = app.getEditor();
            java.util.ArrayList<EditorAction> subs = new java.util.ArrayList<>();
            java.util.ArrayList<Actor> targets = editor.getEditTargets();
            java.util.HashSet<String> selected3D = new java.util.HashSet<>();
            for (Actor a : targets) if (a instanceof com.lumina.engine.editor.items.Editor3DItem) selected3D.add(a.getName());
            java.util.LinkedHashMap<Actor, java.util.ArrayList<String[]>> before3D = new java.util.LinkedHashMap<>();
            for (Actor a : targets) {
                PropertySet<String, Object> ps = PropertySet.getPropertySet(a);
                boolean is3d = a instanceof com.lumina.engine.editor.items.Editor3DItem;
                if (is3d) before3D.put(a, com.lumina.engine.editor.items.Editor3DItem.snapshot3DDescendants(editor, a.getName(), selected3D));
                Array<String> olds = new Array<>(), vals = new Array<>();
                String[] keys = is3d ? com.lumina.engine.editor.items.Editor3DItem.TRANSFORM_KEYS_3D
                        : new String[]{"x", "y", "rotation", "Scale X", "Scale Y", "Scale Z"};
                for (String k : keys) {
                    if (!ps.containsKey(k)) continue;
                    olds.add(k);
                    olds.add(ps.getString(k));
                    float v = k.startsWith("Scale") ? 1f : 0f;
                    vals.add(k);
                    vals.add(String.valueOf(v));
                    ps.put(k, String.valueOf(v));
                }
                if (vals.size == 0) continue;
                String[] oldArray = new String[olds.size], newArray = new String[vals.size];
                for (int i = 0; i < olds.size; i++) { oldArray[i] = olds.get(i); newArray[i] = vals.get(i); }
                ((EditorItem) a).update();
                EditorAction action = EditorAction.propertiesChangedQuiet(editor, a.getName(), "reset transform", newArray, oldArray);
                if (action != null) {
                    if (is3d) action.updateItemProperties();
                    subs.add(action);
                }
            }
            for (java.util.Map.Entry<Actor, java.util.ArrayList<String[]>> e : before3D.entrySet()) {
                String name = e.getKey().getName();
                com.lumina.engine.editor.items.Editor3DItem.propagate3DChildren(editor, name, selected3D);
                subs.addAll(com.lumina.engine.editor.items.Editor3DItem.diff3DActions(editor, e.getValue(), "reset transform"));
            }
            if (!subs.isEmpty()) editor.pushUndoEvent(EditorAction.batch(editor, "reset transform", subs));
            editor.updateProperties();
            editor.getSaveState();
        } catch (Exception ignored) {}
    }

    /** Scale X / Y / Z of the selected 3D model to the same value, as one undo step. */
    public static void applyScaleUniform(TestApp app, float f) {
        try {
            LibgdxEditor editor = app.getEditor();
            Actor selected = editor.getSelectedActor();
            PropertySet<String, Object> propertySet = ps(editor);
            boolean is3d = selected instanceof com.lumina.engine.editor.items.Editor3DItem;
            if (is3d) f = clamp3DValue("Scale X", f);
            String name = selected.getName();
            String[] keys = {"Scale X", "Scale Y", "Scale Z"};
            java.util.ArrayList<String[]> descBefore = is3d
                    ? com.lumina.engine.editor.items.Editor3DItem.snapshot3DDescendants(editor, name, null) : null;
            String[] before = new String[keys.length * 2];
            String[] after = new String[keys.length * 2];
            for (int i = 0; i < keys.length; i++) {
                before[i * 2] = keys[i];
                before[i * 2 + 1] = propertySet.getString(keys[i]);
                propertySet.put(keys[i], String.valueOf(f));
                after[i * 2] = keys[i];
                after[i * 2 + 1] = String.valueOf(f);
            }
            ((EditorItem) selected).update();
            if (is3d) {
                com.lumina.engine.editor.items.Editor3DItem.propagate3DChildren(editor, name);
                EditorAction main = EditorAction.propertiesChangedQuiet(editor, name, "scale", after, before);
                if (main != null) main.updateEditorProperties().updateItemProperties();
                java.util.ArrayList<EditorAction> desc = com.lumina.engine.editor.items.Editor3DItem.diff3DActions(editor, descBefore, "scale");
                com.lumina.engine.editor.items.Editor3DItem.push3DBatch(editor, "scale", main, desc);
                editor.updateProperties();
            } else {
                EditorAction action = EditorAction.propertiesChanged(editor, name, "scale", after, before);
                if (action != null) action.updateEditorProperties().updateItemProperties();
            }
            editor.getSaveState();
        } catch (Exception ignored) {
        }
    }

    /** type "image": path relative to the images folder (starts with "/"). */
    public static void applyImage(TestApp app, String field, String path) {
        LibgdxEditor editor = app.getEditor();
        PropertySet<String, Object> propertySet = ps(editor);
        String old = propertySet.getString(field);
        propertySet.put(field, path.replace(Utils.seperator, "/"));
        String shown = propertySet.getString(field);
        ((EditorItem) (editor.getSelectedActor())).setProperties(propertySet);
        editor.getSaveState();
        EditorAction a = EditorAction.propertiesChanged(editor, editor.getSelectedActor().getName(), field, new String[]{field, shown.replace("/", Utils.seperator)}, new String[]{field, old});
        if (a != null) a.setItemProperties(); // null when the value did not change
    }

    /** New per-side cube fields that change the drawn model and must refresh the selected element live. */
    private static boolean isSideField(String field) {
        if (field == null) return false;
        for (String side : new String[]{"Top ", "Bottom ", "Front ", "Back ", "Left ", "Right "})
            if (field.startsWith(side)) return true;
        return false;
    }

    private static boolean isLiveBoolean(String field) {
        return "Texture Per Side".equals(field)
                || (isSideField(field) && (field.endsWith(" Flip H") || field.endsWith(" Flip V")));
    }

    private static boolean isSideRotation(String field) {
        return isSideField(field) && field.endsWith(" Rotation");
    }

    /** type "boolean": "true" / "false". */
    public static void applyBoolean(TestApp app, String field, String value) {
        LibgdxEditor editor = app.getEditor();
        boolean live = field.equals("Visible") || isLiveBoolean(field);
        if (editor.getEditTargets().size() > 1) { applyValueMulti(editor, field, value, live); return; }
        PropertySet<String, Object> propertySet = ps(editor);
        String old = propertySet.getString(field);
        propertySet.put(field, value);
        EditorAction action = EditorAction.propertiesChanged(editor, editor.getSelectedActor().getName(), field, new String[]{field, value}, new String[]{field, old});
        if (live) {
            ((EditorItem) editor.getSelectedActor()).update();
            if (action != null) action.updateItemProperties();
        }
    }

    /** type "spinner". (Like the original, setItemProperties() is always flagged.) */
    public static void applySpinner(TestApp app, String field, String value) {
        LibgdxEditor editor = app.getEditor();
        boolean live = isSideRotation(field);
        if (editor.getEditTargets().size() > 1) { applyValueMulti(editor, field, value, field.equals("Light Type") || field.equals("Shape") || live); return; }
        PropertySet<String, Object> p = ps(editor);
        String old = p.getString(field);
        p.put(field, value);
        EditorAction action = EditorAction.propertiesChanged(editor, editor.getSelectedActor().getName(), field, new String[]{field, value}, new String[]{field, old});
        if (field.equals("Light Type") || field.equals("Shape"))
            ((EditorItem) (editor.getSelectedActor())).setProperties(ps(editor));
        else if (live)
            ((EditorItem) editor.getSelectedActor()).update();
        if (action != null) {
            action.setItemProperties();
            if (live) action.updateItemProperties();
        }
        editor.getSaveState();
    }

    /** type "string" (name / Text). Returns an error message, or null when applied. */
    public static void applyInteger(TestApp app, String field, int i) {
        try {
            LibgdxEditor editor = app.getEditor();
            PropertySet<String, Object> propertySet = ps(editor);
            String old = propertySet.getString(field);
            propertySet.put(field, i);
            String[] oldValues = new String[] {field, old};
            String[] newValues = new String[] {field, String.valueOf(i)};
            EditorAction action;
            java.util.List<Actor> kids = editor.getEditTargets();
            action = kids == null
                    ? EditorAction.propertiesChanged(editor, editor.getSelectedActor().getName(), field, newValues, oldValues)
                    : EditorAction.propertiesChangedQuiet(editor, editor.getSelectedActor().getName(), field, newValues, oldValues);
            editor.updateProperties();
            editor.getSaveState();
            if (action != null) action.updateItemProperties();
        } catch (Exception ignored) {}
    }

    public static String applyString(TestApp app, String field, String value) {
        LibgdxEditor editor = app.getEditor();
        if (field.equals("name")) {
            if (editor.getBodiesList().contains(value))
                return "Name already used by another element!";
            for (char c : value.toCharArray())
                if (!EditorField.allowedChars.contains(String.valueOf(c)))
                    return "Use A-Z a-z 0-9 or _ , not allowed: " + c;
        }
        PropertySet<String, Object> ps = ps(editor);
        String scr = ps.getString("Script");
        if ((scr.contains("/") && scr.split("/")[0].equals(editor.getScene()) && scr.split("/")[1].equals(ps.getString("name")))
                || (field.equals("name") && scr.equals(ps.getString("name")) && !ps.getString("name").equals(value))) {
            ps.put("Script", value);
        }
        String old = ps.getString(field);
        try {
            if (field.equals("name")) {
                FileHandle newHandle = Gdx.files.absolute(editor.getProject().getBodyScriptPath(value, editor.getScene()));
                Gdx.files.absolute(editor.getProject().getBodyScriptPath(ps.getString("name"), editor.getScene())).moveTo(newHandle);
                newHandle.writeString(newHandle.readString().replace(old + "Script", value + "Script"), false);
                if (app.getControlLayer() != null) app.getControlLayer().getBodiesList().update(false);
            }
        } catch (Exception ignored) {}
        ps.put(field, value);
        ((EditorItem) editor.getSelectedActor()).update();
        editor.getSaveState();
        if (field.equals("name")) {
            editor.getSelectedActor().setName(value);
            EditorAction.itemRenamed(editor, old, value).updateEditorProperties();
        } else {
            EditorAction a = EditorAction.propertiesChanged(editor, editor.getSelectedActor().getName(), field, new String[]{field, value}, new String[]{field, old});
            if (a != null) a.updateItemProperties();
        }
        return null;
    }
}
