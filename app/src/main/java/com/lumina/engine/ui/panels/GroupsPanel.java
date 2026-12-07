package com.lumina.engine.ui.panels;

import android.content.Context;
import android.content.res.ColorStateList;
import android.graphics.Typeface;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.CheckBox;
import android.widget.EditText;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.PopupMenu;
import android.widget.ScrollView;
import android.widget.TextView;

import androidx.appcompat.app.AlertDialog;

import com.badlogic.gdx.Gdx;
import com.badlogic.gdx.files.FileHandle;
import com.badlogic.gdx.scenes.scene2d.Actor;
import com.lumina.engine.Helpers.PropertySet;
import com.lumina.engine.R;
import com.lumina.engine.editor.LibgdxEditor;
import com.lumina.engine.editor.items.EditorItem;
import com.lumina.engine.editor.utils.EditorAction;
import com.lumina.engine.ui.Bridge;
import com.lumina.engine.ui.Dialogs;
import com.lumina.engine.ui.EditorShell;
import com.lumina.engine.ui.PanelHost;
import com.lumina.engine.ui.Tr;
import com.lumina.engine.ui.Ui;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Godot-style Node > Groups dock: scene groups and global groups, with per-node
 * membership, filter, add/rename/delete and copy. Group tags live in the
 * element property "groups" (comma separated), global definitions in groups.json.
 */
public class GroupsPanel implements PanelHost.Panel {
    private final EditorShell shell;
    private LinearLayout root;
    private LinearLayout list;
    private EditText filter;
    private String selected = "";
    private final ArrayList<String[]> sceneGroups = new ArrayList<>();
    private final LinkedHashMap<String, String> globalGroups = new LinkedHashMap<>();

    public GroupsPanel(EditorShell shell) {
        this.shell = shell;
    }

    @Override public String title() { return Tr.t("ui_groups", "Groups"); }
    @Override public int icon() { return R.drawable.ic_lumina_group; }

    @Override
    public View[] headerActions(Context c) {
        ImageView add = Ui.iconButton(c, R.drawable.ic_lumina_add, Tr.t("ui_add_group", "Add group"), v -> addDialog(c));
        ImageView copy = Ui.iconButton(c, R.drawable.ic_lumina_copy, Tr.t("ui_copy_group", "Copy group name"), v -> copySelectedGroup(c));
        return new View[]{add, copy};
    }

    @Override
    public View view(Context c) {
        if (root != null) return root;
        LinearLayout col = Ui.column(c);
        col.setPadding(Ui.dp(c, 6), Ui.dp(c, 4), Ui.dp(c, 6), 0);
        EditText search = Ui.input(c, "", Tr.t("ui_filter_groups", "Filter groups..."));
        search.addTextChangedListener(new android.text.TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s, int a, int b, int d) {}
            @Override public void onTextChanged(CharSequence s, int a, int b, int d) {}
            @Override public void afterTextChanged(android.text.Editable s) { render(); }
        });
        filter = search;
        col.addView(search, Ui.matchWrap());
        ScrollView scroll = new ScrollView(c);
        list = Ui.column(c);
        list.setPadding(Ui.dp(c, 2), Ui.dp(c, 6), Ui.dp(c, 2), Ui.dp(c, 16));
        scroll.addView(list);
        col.addView(scroll, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1));
        root = col;
        return root;
    }

    @Override public void onShown() { refresh(); }

    public void onSelectionChanged() {
        if (shell.isPanelShowing(this)) refresh();
    }

    /** [selected name, scene groups (name,count,member), global groups (name,description,member)] on the GL thread. */
    private Object[] state() {
        LibgdxEditor ed = Bridge.editor();
        if (ed == null) return null;
        Actor sel = ed.getSelectedActor();
        String selName = "";
        HashSet<String> selGroups = new HashSet<>();
        if (sel != null) {
            PropertySet<String, Object> ps = PropertySet.getPropertySet(sel);
            if (ps != null) {
                selName = ps.getString("name");
                selGroups.addAll(split(ps.getString("groups")));
            }
        }
        LinkedHashMap<String, Integer> scene = new LinkedHashMap<>();
        for (Actor a : ed.getActors()) {
            if (!(a instanceof EditorItem)) continue;
            PropertySet<String, Object> ps = PropertySet.getPropertySet(a);
            if (ps == null) continue;
            for (String g : split(ps.getString("groups"))) {
                Integer n = scene.get(g);
                scene.put(g, n == null ? 1 : n + 1);
            }
        }
        ArrayList<String[]> sceneRows = new ArrayList<>();
        for (Map.Entry<String, Integer> e : scene.entrySet())
            sceneRows.add(new String[]{e.getKey(), String.valueOf(e.getValue()), selGroups.contains(e.getKey()) ? "1" : ""});
        LinkedHashMap<String, String> global = readGlobal(ed);
        ArrayList<String[]> globalRows = new ArrayList<>();
        for (Map.Entry<String, String> e : global.entrySet())
            globalRows.add(new String[]{e.getKey(), e.getValue(), selGroups.contains(e.getKey()) ? "1" : ""});
        return new Object[]{selName, sceneRows, globalRows};
    }

    public void refresh() {
        if (list == null || !Bridge.ready()) return;
        Bridge.query(this::state, value -> {
            if (value == null || list == null) return;
            @SuppressWarnings("unchecked") ArrayList<String[]> scene = (ArrayList<String[]>) ((Object[]) value)[1];
            @SuppressWarnings("unchecked") ArrayList<String[]> global = (ArrayList<String[]>) ((Object[]) value)[2];
            selected = (String) ((Object[]) value)[0];
            sceneGroups.clear();
            sceneGroups.addAll(scene);
            globalGroups.clear();
            for (String[] row : global) globalGroups.put(row[0], row[1]);
            render();
        });
    }

    private void render() {
        if (list == null) return;
        Context c = list.getContext();
        list.removeAllViews();
        String q = filter == null ? "" : filter.getText().toString().trim().toLowerCase(java.util.Locale.ROOT);
        TextView hint = Ui.text(c, Tr.t("ui_groups_hint",
                "Groups let you find and affect several elements at once. Check a group to add the selected element."), 12.5f, Ui.TEXT_3);
        hint.setPadding(Ui.dp(c, 6), Ui.dp(c, 4), Ui.dp(c, 6), Ui.dp(c, 4));
        list.addView(hint);
        if (selected.isEmpty())
            list.addView(note(c, Tr.t("ui_groups_no_selection", "Select an element in the Scene panel to edit its groups."), Ui.WARNING));
        list.addView(section(c, Tr.t("ui_scene_groups", "Scene Groups"), R.drawable.ic_lumina_scenes, Ui.ACCENT,
                sceneGroups, q, false));
        list.addView(section(c, Tr.t("ui_global_groups", "Global Groups"), R.drawable.ic_lumina_group, 0xFF42A5F5,
                new ArrayList<>(globalRows()), q, true));
        if (sceneGroups.isEmpty() && globalGroups.isEmpty())
            list.addView(note(c, Tr.t("ui_groups_empty", "No groups yet. Tap + to create one."), Ui.TEXT_3));
        LinearLayout add = Ui.button(c, R.drawable.ic_lumina_add, Tr.t("ui_add_group", "Add group"), true, v -> addDialog(c));
        com.lumina.engine.ui.tutorial.Tut.tag(add, "groups:add");
        list.addView(add, Ui.margins(Ui.matchWrap(), c, 0, 12, 0, 0));
    }

    private ArrayList<String[]> globalRows() {
        ArrayList<String[]> out = new ArrayList<>();
        for (Map.Entry<String, String> e : globalGroups.entrySet())
            out.add(new String[]{e.getKey(), e.getValue(), isMember(e.getKey()) ? "1" : ""});
        return out;
    }

    private boolean isMember(String group) {
        for (String[] row : sceneGroups) if (row[0].equals(group)) return "1".equals(row[2]);
        return false;
    }

    private View section(Context c, String title, int icon, int color, ArrayList<String[]> rows, String q, boolean global) {
        LinearLayout col = Ui.column(c);
        LinearLayout head = Ui.row(c);
        head.setGravity(Gravity.CENTER_VERTICAL);
        head.setPadding(Ui.dp(c, 6), Ui.dp(c, 12), Ui.dp(c, 6), Ui.dp(c, 6));
        head.addView(Ui.smallIcon(c, icon, color, 16));
        TextView label = Ui.text(c, title.toUpperCase(), 11.5f, Ui.TEXT_3);
        label.setTypeface(Typeface.DEFAULT_BOLD);
        label.setLetterSpacing(0.06f);
        label.setPadding(Ui.dp(c, 8), 0, 0, 0);
        head.addView(label, Ui.weight(1));
        TextView count = Ui.text(c, String.valueOf(rows.size()), 11.5f, color);
        count.setTypeface(Typeface.DEFAULT_BOLD);
        head.addView(count);
        col.addView(head, Ui.matchWrap());
        int shown = 0;
        for (String[] row : rows) {
            if (!q.isEmpty() && !row[0].toLowerCase(java.util.Locale.ROOT).contains(q)) continue;
            col.addView(row(c, row, global));
            shown++;
        }
        if (shown == 0) col.addView(note(c, q.isEmpty()
                ? Tr.t("ui_groups_none", "None")
                : Tr.t("ui_groups_no_match", "No matches"), Ui.TEXT_3));
        return col;
    }

    private View row(Context c, String[] data, boolean global) {
        String name = data[0];
        String detail = data[1];
        boolean member = "1".equals(data[2]);
        LinearLayout row = Ui.row(c);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(Ui.dp(c, 8), Ui.dp(c, 5), Ui.dp(c, 6), Ui.dp(c, 5));
        row.setBackground(Ui.ripple(0, Ui.dp(c, 8)));
        CheckBox cb = new CheckBox(c);
        cb.setChecked(member);
        cb.setEnabled(!selected.isEmpty());
        cb.setButtonTintList(ColorStateList.valueOf(global ? 0xFF42A5F5 : Ui.ACCENT));
        cb.setOnCheckedChangeListener((b, checked) -> toggle(name, checked));
        row.addView(cb, new LinearLayout.LayoutParams(Ui.dp(c, 38), Ui.dp(c, 38)));
        LinearLayout texts = Ui.column(c);
        TextView n = Ui.text(c, name, 14, Ui.TEXT);
        n.setTypeface(Typeface.DEFAULT_BOLD);
        n.setMaxLines(1);
        texts.addView(n);
        String sub;
        if (global) sub = detail == null || detail.isEmpty() ? Tr.t("ui_global_group", "Global") : detail;
        else sub = detail + " " + Tr.t("ui_groups_nodes", "element(s)");
        TextView d = Ui.text(c, sub, 11.5f, Ui.TEXT_3);
        d.setMaxLines(1);
        texts.addView(d);
        row.addView(texts, Ui.weight(1));
        ImageView more = Ui.iconButton(c, R.drawable.ic_lumina_more, Tr.t("ui_group_menu", "Group options"), null);
        more.setLayoutParams(new LinearLayout.LayoutParams(Ui.dp(c, 30), Ui.dp(c, 30)));
        more.setPadding(Ui.dp(c, 6), Ui.dp(c, 6), Ui.dp(c, 6), Ui.dp(c, 6));
        more.setOnClickListener(v -> menu(v, name, global));
        row.addView(more);
        com.lumina.engine.ui.tutorial.Tut.tag(row, "group:" + name);
        return row;
    }

    private View note(Context c, String text, int color) {
        TextView t = Ui.text(c, text, 12.5f, color);
        t.setPadding(Ui.dp(c, 10), Ui.dp(c, 6), Ui.dp(c, 10), Ui.dp(c, 6));
        return t;
    }

    private void menu(View anchor, String group, boolean global) {
        Context c = anchor.getContext();
        PopupMenu pm = new PopupMenu(c, anchor);
        pm.getMenu().add(0, 1, 0, Tr.t("ui_copy_group", "Copy group name"));
        pm.getMenu().add(0, 2, 1, Tr.t("rename", "Rename"));
        pm.getMenu().add(0, 3, 2, Tr.t("delete", "Delete"));
        pm.setOnMenuItemClickListener(it -> {
            if (it.getItemId() == 1) Dialogs.copy(c, group);
            else if (it.getItemId() == 2) renameDialog(c, group);
            else deleteGroup(group, global);
            return true;
        });
        pm.show();
    }

    private void copySelectedGroup(Context c) {
        if (selected.isEmpty()) {
            Ui.toast(c, Tr.t("ui_select_element_first", "Select an element first"));
            return;
        }
        Bridge.query(() -> {
            LibgdxEditor ed = Bridge.editor();
            Actor a = ed == null ? null : ed.getSelectedActor();
            return a == null ? "" : PropertySet.getPropertySet(a).getString("groups");
        }, value -> {
            if (value == null || value.isEmpty()) Ui.toast(c, Tr.t("ui_groups_none_selected", "The selected element has no groups"));
            else Dialogs.copy(c, value);
        });
    }

    private void toggle(String group, boolean on) {
        if (selected.isEmpty()) {
            Ui.toast(contentContext(), Tr.t("ui_select_element_first", "Select an element first"));
            refresh();
            return;
        }
        Bridge.gl(() -> {
            LibgdxEditor ed = Bridge.editor();
            Actor a = ed == null ? null : ed.getSelectedActor();
            if (ed == null || a == null) return;
            PropertySet<String, Object> ps = PropertySet.getPropertySet(a);
            if (ps == null) return;
            String name = ps.getString("name");
            String old = ps.getString("groups");
            HashSet<String> set = new HashSet<>(split(old));
            if (on) set.add(group); else set.remove(group);
            String now = join(set);
            if (now.equals(old)) return;
            ps.put("groups", now);
            ed.pushUndoEvent(EditorAction.propertyChangedQuiet(ed, name,
                    on ? "Add to group" : "Remove from group", "groups", now, old));
            ed.getProject().save(ed);
        });
        refresh();
    }

    private void addDialog(Context c) {
        LinearLayout col = Ui.column(c);
        col.setPadding(Ui.dp(c, 20), Ui.dp(c, 8), Ui.dp(c, 20), 0);
        col.addView(Ui.text(c, Tr.t("ui_group_name", "Group name"), 12.5f, Ui.TEXT_3));
        EditText name = Ui.input(c, "", Tr.t("ui_group_name", "Group name"));
        col.addView(name, Ui.matchWrap());
        col.addView(Ui.text(c, Tr.t("ui_group_description", "Description (optional)"), 12.5f, Ui.TEXT_3));
        EditText desc = Ui.input(c, "", Tr.t("ui_group_description", "Description"));
        col.addView(desc, Ui.matchWrap());
        CheckBox global = new CheckBox(c);
        global.setText(Tr.t("ui_global_group", "Global group"));
        global.setTextColor(Ui.TEXT_2);
        global.setButtonTintList(ColorStateList.valueOf(0xFF42A5F5));
        col.addView(global, Ui.matchWrap());
        AlertDialog d = new AlertDialog.Builder(c)
                .setTitle(Tr.t("ui_add_group", "Add group"))
                .setView(col)
                .setPositiveButton(Tr.t("create", "Create"), null)
                .setNegativeButton(Tr.t("cancel", "Cancel"), null)
                .create();
        d.setOnShowListener(x -> d.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(v -> {
            String n = name.getText().toString().trim();
            String err = checkGroup(n);
            if (err != null) { name.setError(err); return; }
            d.dismiss();
            addGroup(n, desc.getText().toString().trim(), global.isChecked());
        }));
        d.show();
        name.requestFocus();
        name.selectAll();
    }

    private void renameDialog(Context c, String oldName) {
        Dialogs.input(c, Tr.t("rename", "Rename"), Tr.t("ui_group_name", "Group name"), oldName,
                v -> v.trim().equals(oldName) ? null : checkGroup(v),
                newName -> renameGroup(oldName, newName.trim()));
    }

    private String checkGroup(String name) {
        if (name == null || name.trim().isEmpty()) return Tr.t("ui_group_required", "Enter a group name");
        if (name.indexOf(',') >= 0 || name.indexOf('\t') >= 0 || name.indexOf('\n') >= 0)
            return Tr.t("ui_group_invalid", "Commas and line breaks are not allowed");
        String key = name.trim();
        for (String[] row : sceneGroups) if (row[0].equalsIgnoreCase(key)) return Tr.t("ui_group_exists", "That group already exists");
        for (String row : globalGroups.keySet()) if (row.equalsIgnoreCase(key)) return Tr.t("ui_group_exists", "That group already exists");
        return null;
    }

    private void addGroup(String name, String description, boolean global) {
        Bridge.gl(() -> {
            LibgdxEditor ed = Bridge.editor();
            if (ed == null) return;
            if (global) writeGlobal(ed, name, description, true);
            Actor a = ed.getSelectedActor();
            if (a != null) {
                PropertySet<String, Object> ps = PropertySet.getPropertySet(a);
                if (ps != null) {
                    String element = ps.getString("name");
                    String old = ps.getString("groups");
                    HashSet<String> set = new HashSet<>(split(old));
                    set.add(name);
                    String now = join(set);
                    if (!now.equals(old)) {
                        ps.put("groups", now);
                        ed.pushUndoEvent(EditorAction.propertyChangedQuiet(ed, element, "Add to group", "groups", now, old));
                    }
                }
            }
            ed.getProject().save(ed);
        });
        Ui.ui(this::refresh);
    }

    private void renameGroup(String oldName, String newName) {
        Bridge.gl(() -> {
            LibgdxEditor ed = Bridge.editor();
            if (ed == null) return;
            ArrayList<EditorAction> actions = new ArrayList<>();
            for (Actor a : ed.getActors()) {
                if (!(a instanceof EditorItem)) continue;
                PropertySet<String, Object> ps = PropertySet.getPropertySet(a);
                if (ps == null) continue;
                String old = ps.getString("groups");
                HashSet<String> set = new HashSet<>(split(old));
                if (!set.remove(oldName)) continue;
                set.add(newName);
                String now = join(set);
                ps.put("groups", now);
                EditorAction act = EditorAction.propertyChangedQuiet(ed, ps.getString("name"),
                        "Rename group", "groups", now, old);
                if (act != null) actions.add(act);
            }
            if (globalGroups.containsKey(oldName)) {
                String desc = globalGroups.get(oldName);
                writeGlobal(ed, oldName, "", false);
                writeGlobal(ed, newName, desc, true);
            }
            if (!actions.isEmpty()) ed.pushUndoEvent(EditorAction.batch(ed, "Rename group " + oldName, actions));
            ed.getProject().save(ed);
        });
        Ui.ui(this::refresh);
    }

    private void deleteGroup(String name, boolean global) {
        Context c = contentContext();
        Dialogs.confirm(c, Tr.t("delete", "Delete"), name + "\n" + Tr.t("ui_group_delete_confirm",
                "Remove this group from every element?"), Tr.t("delete", "Delete"), () -> {
            Bridge.gl(() -> {
                LibgdxEditor ed = Bridge.editor();
                if (ed == null) return;
                ArrayList<EditorAction> actions = new ArrayList<>();
                for (Actor a : ed.getActors()) {
                    if (!(a instanceof EditorItem)) continue;
                    PropertySet<String, Object> ps = PropertySet.getPropertySet(a);
                    if (ps == null) continue;
                    String old = ps.getString("groups");
                    HashSet<String> set = new HashSet<>(split(old));
                    if (!set.remove(name)) continue;
                    String now = join(set);
                    ps.put("groups", now);
                    EditorAction act = EditorAction.propertyChangedQuiet(ed, ps.getString("name"),
                            "Remove from group", "groups", now, old);
                    if (act != null) actions.add(act);
                }
                if (global) writeGlobal(ed, name, "", false);
                if (!actions.isEmpty()) ed.pushUndoEvent(EditorAction.batch(ed, "Delete group " + name, actions));
                ed.getProject().save(ed);
            });
            Ui.ui(this::refresh);
        });
    }

    private Context contentContext() {
        return root == null ? shell.activity() : root.getContext();
    }

    // ---------------------------------------------------------------- storage

    private static ArrayList<String> split(String csv) {
        ArrayList<String> out = new ArrayList<>();
        if (csv == null) return out;
        for (String s : csv.split(",")) {
            String v = s.trim();
            if (!v.isEmpty() && !out.contains(v)) out.add(v);
        }
        return out;
    }

    private static String join(HashSet<String> set) {
        ArrayList<String> list = new ArrayList<>(set);
        Collections.sort(list, String.CASE_INSENSITIVE_ORDER);
        StringBuilder sb = new StringBuilder();
        for (String s : list) {
            if (sb.length() > 0) sb.append(',');
            sb.append(s);
        }
        return sb.toString();
    }

    private static FileHandle globalFile(LibgdxEditor ed) {
        return Gdx.files.absolute(ed.getProject().getPath() + "/groups.json");
    }

    private static LinkedHashMap<String, String> readGlobal(LibgdxEditor ed) {
        LinkedHashMap<String, String> out = new LinkedHashMap<>();
        try {
            FileHandle f = globalFile(ed);
            if (!f.exists()) return out;
            for (String line : f.readString().split("\\n")) {
                if (line.trim().isEmpty()) continue;
                String[] p = line.split("\\t", 2);
                out.put(p[0], p.length > 1 ? p[1] : "");
            }
        } catch (Throwable ignored) {}
        return out;
    }

    private static void writeGlobal(LibgdxEditor ed, String name, String description, boolean add) {
        LinkedHashMap<String, String> groups = readGlobal(ed);
        if (add) groups.put(name, description == null ? "" : description);
        else groups.remove(name);
        StringBuilder sb = new StringBuilder();
        for (Map.Entry<String, String> e : groups.entrySet())
            sb.append(e.getKey()).append('\t').append(e.getValue()).append('\n');
        try { globalFile(ed).writeString(sb.toString(), false); } catch (Throwable ignored) {}
    }
}
