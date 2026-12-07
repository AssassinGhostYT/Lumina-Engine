package com.lumina.engine.ui.panels;

import android.content.Context;
import android.graphics.Typeface;
import android.text.Editable;
import android.text.TextWatcher;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.view.WindowManager;
import android.widget.EditText;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import androidx.appcompat.app.AlertDialog;

import com.badlogic.gdx.scenes.scene2d.Actor;
import com.lumina.engine.R;
import com.lumina.engine.editor.LibgdxEditor;
import com.lumina.engine.editor.ui.ItemActions;
import com.lumina.engine.prefab.PrefabOps;
import com.lumina.engine.ui.Bridge;
import com.lumina.engine.ui.EditorShell;
import com.lumina.engine.ui.PrefabUi;
import com.lumina.engine.ui.Tr;
import com.lumina.engine.ui.Ui;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.Locale;

/** Godot-style "Create New Node" dialog: search, categories, favorites, recent and parent. */
public final class NodeCreateDialog {
    private NodeCreateDialog() {}

    private static final int BODY = 0, LIGHT = 1, NODE_3D = 2, CAMERA_VIEW = 3, SCENE = 4, PREFAB = 5;
    private static final String FAVORITES = "node_favorites";
    private static final String RECENT = "node_recent";

    private static final class NodeType {
        String key, name, desc, category, iconType, kind, preset;
        int action, index;
        NodeType(String key, String name, String desc, String category, String iconType) {
            this.key = key; this.name = name; this.desc = desc; this.category = category; this.iconType = iconType;
        }
        NodeType action(int action, int index) { this.action = action; this.index = index; return this; }
        NodeType threeD(String kind, String preset) { this.kind = kind; this.preset = preset; return this; }
    }

    private interface Create { void run(); }

    public static void show(EditorShell shell) {
        Context c = shell.activity();
        Library lib = new Library(c);
        ArrayList<NodeType> nodes = lib.types();

        LinearLayout root = Ui.column(c);
        root.setPadding(Ui.dp(c, 16), Ui.dp(c, 2), Ui.dp(c, 16), 0);
        TextView parent = Ui.text(c, "", 12, Ui.TEXT_3);
        parent.setPadding(0, 0, 0, Ui.dp(c, 6));
        root.addView(parent, Ui.matchWrap());
        EditText search = Ui.input(c, "", Tr.t("ui_create_node_search", "Search nodes..."));
        root.addView(search, Ui.matchWrap());
        ScrollView scroll = new ScrollView(c);
        LinearLayout list = Ui.column(c);
        list.setPadding(0, Ui.dp(c, 6), 0, Ui.dp(c, 10));
        scroll.addView(list);
        root.addView(scroll, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, Ui.dp(c, 430)));

        AlertDialog dialog = new AlertDialog.Builder(c)
                .setTitle(Tr.t("ui_create_new_node", "Create New Node"))
                .setView(root)
                .setPositiveButton(Tr.t("create", "Create"), null)
                .setNegativeButton(Tr.t("cancel", "Cancel"), null)
                .create();

        final String[] parentName = {""};
        final NodeType[] selected = {null};
        final Runnable[] render = new Runnable[1];
        render[0] = () -> {
            list.removeAllViews();
            String q = search.getText().toString().trim();
            ArrayList<NodeType> shown = new ArrayList<>();
            if (!q.isEmpty()) {
                for (NodeType n : nodes) if (matches(n, q)) shown.add(n);
                section(c, list, Tr.t("ui_search_results", "Results"), shown, selected, dialog, shell, render);
            } else {
                section(c, list, Tr.t("ui_recent", "Recent"), recent(c, nodes), selected, dialog, shell, render);
                section(c, list, Tr.t("ui_favorites", "Favorites"), favorites(c, nodes), selected, dialog, shell, render);
                String[] cats = {"Scenes", "Prefabs", "2D", "2.5D", "3D", "UI", "Lights", "Cameras", "Other"};
                for (String cat : cats) {
                    ArrayList<NodeType> catNodes = new ArrayList<>();
                    for (NodeType n : nodes) if (n.category.equals(cat)) catNodes.add(n);
                    if (catNodes.isEmpty()) continue;
                    section(c, list, categoryName(cat), catNodes, selected, dialog, shell, render);
                }
            }
            TextView none = Ui.text(c, Tr.t("ui_no_results", "No results"), 13, Ui.TEXT_3);
            none.setGravity(Gravity.CENTER);
            none.setPadding(0, Ui.dp(c, 24), 0, Ui.dp(c, 24));
            if (list.getChildCount() == 0) list.addView(none);
            if (dialog.isShowing())
                dialog.getButton(AlertDialog.BUTTON_POSITIVE).setEnabled(selected[0] != null);
        };
        search.addTextChangedListener(new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s, int a, int b, int d) {}
            @Override public void onTextChanged(CharSequence s, int a, int b, int d) {}
            @Override public void afterTextChanged(Editable s) { render[0].run(); }
        });
        dialog.setOnShowListener(x -> {
            dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(v -> {
                NodeType n = selected[0];
                if (n == null) return;
                dialog.dismiss();
                create(shell, n, c, parentName[0]);
            });
            dialog.getButton(AlertDialog.BUTTON_POSITIVE).setEnabled(false);
            Bridge.query(Bridge::items, items -> {
                for (Bridge.ItemInfo i : items) if (i.selected) { parentName[0] = i.name; break; }
                parent.setText(parentName[0].isEmpty()
                        ? Tr.t("ui_parent_scene_root", "Parent: Scene root")
                        : Tr.t("ui_parent_selected", "Parent: selected element") + " · " + parentName[0]);
            });
            render[0].run();
        });
        dialog.setOnDismissListener(x -> { selected[0] = null; });
        dialog.show();
        Window w = dialog.getWindow();
        if (w != null) {
            android.util.DisplayMetrics dm = c.getResources().getDisplayMetrics();
            w.setLayout(Math.min(dm.widthPixels - Ui.dp(c, 24), Ui.dp(c, 620)), WindowManager.LayoutParams.WRAP_CONTENT);
            w.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_STATE_VISIBLE);
        }
    }

    private static void section(Context c, LinearLayout list, String title, ArrayList<NodeType> nodes,
                                NodeType[] selected, AlertDialog dialog, EditorShell shell, Runnable[] render) {
        if (nodes.isEmpty()) return;
        TextView head = Ui.sectionLabel(c, title);
        head.setPadding(Ui.dp(c, 4), Ui.dp(c, 10), Ui.dp(c, 4), Ui.dp(c, 4));
        list.addView(head);
        for (NodeType n : nodes) list.addView(row(c, n, selected, dialog, shell, render));
    }

    private static View row(Context c, NodeType n, NodeType[] selected, AlertDialog dialog,
                            EditorShell shell, Runnable[] render) {
        LinearLayout row = Ui.row(c);
        boolean isSel = selected[0] == n;
        row.setPadding(Ui.dp(c, 8), Ui.dp(c, 7), Ui.dp(c, 4), Ui.dp(c, 7));
        row.setBackground(isSel ? Ui.rounded(Ui.ACCENT_SOFT, Ui.dp(c, 8))
                : Ui.ripple(0, Ui.dp(c, 8)));
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.addView(Ui.smallIcon(c, ElementsPanel.typeIcon(n.iconType), ElementsPanel.typeColor(n.iconType), 22));
        LinearLayout texts = Ui.column(c);
        texts.setPadding(Ui.dp(c, 10), 0, Ui.dp(c, 4), 0);
        TextView name = Ui.text(c, n.name, 14.5f, isSel ? Ui.ACCENT : Ui.TEXT);
        name.setTypeface(Typeface.DEFAULT_BOLD);
        name.setMaxLines(1);
        TextView desc = Ui.text(c, n.desc, 11.5f, Ui.TEXT_3);
        desc.setMaxLines(2);
        texts.addView(name);
        texts.addView(desc);
        row.addView(texts, Ui.weight(1));
        boolean fav = favorites(c).contains(n.key);
        ImageView star = Ui.iconButton(c, R.drawable.ic_lumina_check,
                Tr.t("ui_favorite", "Favorite"), null);
        star.setLayoutParams(new LinearLayout.LayoutParams(Ui.dp(c, 30), Ui.dp(c, 30)));
        star.setPadding(Ui.dp(c, 6), Ui.dp(c, 6), Ui.dp(c, 6), Ui.dp(c, 6));
        star.setImageTintList(android.content.res.ColorStateList.valueOf(fav ? Ui.WARNING : Ui.TEXT_3));
        star.setAlpha(fav ? 1f : 0.35f);
        star.setOnClickListener(v -> {
            LinkedHashSet<String> f = favorites(c);
            if (!f.remove(n.key)) f.add(n.key);
            saveSet(c, FAVORITES, f);
            render[0].run();
        });
        row.addView(star);
        row.setOnClickListener(v -> {
            selected[0] = n;
            render[0].run();
        });
        row.setOnLongClickListener(v -> {
            selected[0] = n;
            render[0].run();
            return true;
        });
        return row;
    }

    private static boolean matches(NodeType n, String q) {
        String s = q.toLowerCase(Locale.ROOT);
        return n.name.toLowerCase(Locale.ROOT).contains(s)
                || n.desc.toLowerCase(Locale.ROOT).contains(s)
                || n.category.toLowerCase(Locale.ROOT).contains(s);
    }

    private static String categoryName(String cat) {
        if (cat.equals("Scenes")) return Tr.t("ui_scenes", "Scenes");
        if (cat.equals("Prefabs")) return Tr.t("prefabs", "Prefabs");
        if (cat.equals("2D")) return Tr.t("ui_2d_nodes", "2D");
        if (cat.equals("2.5D")) return Tr.t("ui_25d_nodes", "2.5D");
        if (cat.equals("3D")) return Tr.t("ui_3d_nodes", "3D");
        if (cat.equals("UI")) return Tr.t("ui_ui_nodes", "User Interface");
        if (cat.equals("Lights")) return Tr.t("ui_lights", "Lights");
        if (cat.equals("Cameras")) return Tr.t("ui_cameras", "Cameras");
        return Tr.t("ui_other_nodes", "Other");
    }

    private static void create(EditorShell shell, NodeType n, Context c, String parent) {
        if (n.action == SCENE) {
            shell.newSceneOfType(n.kind);
            return;
        }
        if (n.action == PREFAB) {
            final String into = parent == null ? "" : parent;
            PrefabUi.pickPrefab(shell, Tr.t("ui_instance_prefab", "Instance Prefab"), path -> addPrefab(shell, path, into, c));
            return;
        }
        final String parentName = parent == null ? "" : parent;
        Bridge.gl(() -> {
            LibgdxEditor ed = Bridge.editor();
            if (ed == null) return;
            if (n.action == BODY) Bridge.controls().actionAddBody(n.index);
            else if (n.action == LIGHT) Bridge.controls().actionAddLight(n.index);
            else if (n.action == CAMERA_VIEW) Bridge.controls().actionAddCameraView();
            else if (n.action == NODE_3D) Bridge.controls().actionAdd3D(n.kind, n.preset == null || n.preset.isEmpty() ? null : n.preset);
            Actor made = ed.getSelectedActor();
            if (!parentName.isEmpty() && made != null && !parentName.equals(made.getName()))
                ItemActions.moveInto(Bridge.app(), made.getName(), parentName);
        });
        Ui.toast(c, Tr.t("ui_added", "Added") + ": " + n.name);
        remember(c, n.key);
    }

    private static void addPrefab(EditorShell shell, String path, String parent, Context c) {
        PrefabUi.run(shell, Tr.t("prefab_adding", "Adding prefab…"), () -> {
            LibgdxEditor ed = Bridge.editor();
            if (ed == null) return null;
            float x = ed.getCamera().position.x, y = ed.getCamera().position.y;
            return PrefabOps.instantiate(ed.getProject(), ed.getScene(), path, x, y, null, parent);
        }, r -> {
            if (r == null) return;
            Ui.toast(c, Tr.t("ui_added", "Added") + ": " + PrefabUi.shortName(path));
            PrefabUi.selectWhenReady(r.root, 40);
        });
    }

    // ---------------------------------------------------------------- library

    private static final class Library {
        final Context c;
        final ArrayList<NodeType> all = new ArrayList<>();
        Library(Context c) { this.c = c; build(); }

        ArrayList<NodeType> types() { return all; }

        void build() {
            addScene("SCENE2D", Tr.t("ui_new_scene_2d", "2D Scene"), Tr.t("ui_new_scene_2d_desc", "New scene with 2D elements."), "2D");
            addScene("SCENE25D", Tr.t("ui_new_scene_25d", "2.5D Scene"), Tr.t("ui_new_scene_25d_desc", "New 3D scene with sprites."), "2.5D");
            addScene("SCENE3D", Tr.t("ui_new_scene_3d", "3D Scene"), Tr.t("ui_new_scene_3d_desc", "New scene with 3D elements."), "3D");

            NodeType prefab = new NodeType("prefab_instance", Tr.t("ui_instance_prefab", "Instance Prefab"),
                    Tr.t("ui_instance_prefab_desc", "Instance a saved prefab as a child of the selected node."), "Prefabs", "Group");
            prefab.action(PREFAB, 0);
            all.add(prefab);

            for (int i = 0; i < AddItemPanel.BODIES.length; i++) {
                String[] it = AddItemPanel.BODIES[i];
                String cat = "2D";
                if ("Group".equals(it[2])) cat = "Other";
                else if ("UIHolder".equals(it[2])) cat = "UI";
                NodeType n = new NodeType(it[0], Tr.t(it[0], it[1]), Tr.t("ui_add_desc_" + it[0], it[3]), cat, it[2]);
                n.action(BODY, i);
                all.add(n);
            }
            for (int i = 0; i < AddItemPanel.SPRITES_25D.length; i++) {
                String[] it = AddItemPanel.SPRITES_25D[i];
                NodeType n = new NodeType(it[0], Tr.t(it[0], it[1]), Tr.t(it[0] + "_desc", it[3]), "2.5D", it[2]);
                n.action(NODE_3D, 0).threeD(it[5], it[6]);
                all.add(n);
            }
            add3D(AddItemPanel.SHAPES_3D, "3D");
            add3D(AddItemPanel.SPECIAL_3D, "3D");
            for (int i = 0; i < AddItemPanel.LIGHTS.length; i++) {
                String[] it = AddItemPanel.LIGHTS[i];
                NodeType n = new NodeType(it[0], Tr.t(it[0], it[1]), Tr.t("ui_add_desc_" + it[0], it[3]), "Lights", it[2]);
                n.action(LIGHT, i);
                all.add(n);
            }
            for (int i = 0; i < AddItemPanel.LIGHTS_3D.length; i++) {
                String[] it = AddItemPanel.LIGHTS_3D[i];
                NodeType n = new NodeType(it[0], Tr.t(it[0], it[1]), Tr.t(it[0] + "_desc", it[3]), "Lights", it[2]);
                n.action(NODE_3D, 0).threeD(it[5], it[6]);
                all.add(n);
            }
            for (int i = 0; i < AddItemPanel.CAMERAS_3D.length; i++) {
                String[] it = AddItemPanel.CAMERAS_3D[i];
                NodeType n = new NodeType(it[0], Tr.t(it[0], it[1]), Tr.t(it[0] + "_desc", it[3]), "Cameras", it[2]);
                if ("CAMERAVIEW".equals(it[5])) n.action(CAMERA_VIEW, 0);
                else n.action(NODE_3D, 0).threeD(it[5], it[6]);
                all.add(n);
            }
        }

        void addScene(String key, String name, String desc, String type) {
            NodeType n = new NodeType(key, name, desc, "Scenes", "Scenes");
            n.action(SCENE, 0).threeD(type, null);
            all.add(n);
        }

        void add3D(String[][] list, String cat) {
            for (String[] it : list) {
                NodeType n = new NodeType(it[0], Tr.t(it[0], it[1]), Tr.t(it[0] + "_desc", it[3]), cat, it[2]);
                n.action(NODE_3D, 0).threeD(it[5], it[6]);
                all.add(n);
            }
        }
    }

    // ---------------------------------------------------------------- favorites / recent

    private static LinkedHashSet<String> favorites(Context c) {
        return loadSet(c, FAVORITES);
    }

    private static ArrayList<NodeType> favorites(Context c, ArrayList<NodeType> all) {
        return pick(c, FAVORITES, all);
    }

    private static ArrayList<NodeType> recent(Context c, ArrayList<NodeType> all) {
        return pick(c, RECENT, all);
    }

    private static ArrayList<NodeType> pick(Context c, String key, ArrayList<NodeType> all) {
        ArrayList<NodeType> out = new ArrayList<>();
        for (String k : loadSet(c, key)) for (NodeType n : all) if (n.key.equals(k)) out.add(n);
        return out;
    }

    private static LinkedHashSet<String> loadSet(Context c, String key) {
        LinkedHashSet<String> out = new LinkedHashSet<>();
        for (String s : Ui.prefs(c).getString(key, "").split("\\n")) if (!s.trim().isEmpty()) out.add(s);
        return out;
    }

    private static void saveSet(Context c, String key, LinkedHashSet<String> set) {
        StringBuilder b = new StringBuilder();
        for (String s : set) {
            if (b.length() > 0) b.append('\n');
            b.append(s);
        }
        Ui.prefs(c).edit().putString(key, b.toString()).apply();
    }

    private static void remember(Context c, String key) {
        ArrayList<String> list = new ArrayList<>(loadSet(c, RECENT));
        list.remove(key);
        list.add(0, key);
        while (list.size() > 8) list.remove(list.size() - 1);
        saveSet(c, RECENT, new LinkedHashSet<>(list));
    }
}
