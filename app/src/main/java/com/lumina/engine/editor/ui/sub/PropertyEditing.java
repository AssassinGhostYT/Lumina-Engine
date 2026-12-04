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

    /** Scale X / Y / Z of the selected 3D model to the same value, as one undo step. */
    public static void applyScaleUniform(TestApp app, float f) {
        try {
            LibgdxEditor editor = app.getEditor();
            PropertySet<String, Object> propertySet = ps(editor);
            String[] keys = {"Scale X", "Scale Y", "Scale Z"};
            String[] before = new String[keys.length * 2];
            String[] after = new String[keys.length * 2];
            for (int i = 0; i < keys.length; i++) {
                before[i * 2] = keys[i];
                before[i * 2 + 1] = propertySet.getString(keys[i]);
                propertySet.put(keys[i], String.valueOf(f));
                after[i * 2] = keys[i];
                after[i * 2 + 1] = String.valueOf(f);
            }
            ((EditorItem) editor.getSelectedActor()).update();
            EditorAction action = EditorAction.propertiesChanged(editor, editor.getSelectedActor().getName(), "scale", after, before);
            if (action != null) action.updateEditorProperties().updateItemProperties();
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

    /** type "boolean": "true" / "false". */
    public static void applyBoolean(TestApp app, String field, String value) {
        LibgdxEditor editor = app.getEditor();
        PropertySet<String, Object> propertySet = ps(editor);
        String old = propertySet.getString(field);
        propertySet.put(field, value);
        EditorAction action = EditorAction.propertiesChanged(editor, editor.getSelectedActor().getName(), field, new String[]{field, value}, new String[]{field, old});
        if (field.equals("Visible")) {
            ((EditorItem) editor.getSelectedActor()).update();
            if (action != null) action.updateItemProperties();
        }
    }

    /** type "spinner". (Like the original, setItemProperties() is always flagged.) */
    public static void applySpinner(TestApp app, String field, String value) {
        LibgdxEditor editor = app.getEditor();
        PropertySet<String, Object> p = ps(editor);
        String old = p.getString(field);
        p.put(field, value);
        EditorAction action = EditorAction.propertiesChanged(editor, editor.getSelectedActor().getName(), field, new String[]{field, value}, new String[]{field, old});
        if (field.equals("Light Type") || field.equals("Shape"))
            ((EditorItem) (editor.getSelectedActor())).setProperties(ps(editor));
        if (action != null) action.setItemProperties();
        editor.getSaveState();
    }

    /** type "string" (name / Text). Returns an error message, or null when applied. */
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
