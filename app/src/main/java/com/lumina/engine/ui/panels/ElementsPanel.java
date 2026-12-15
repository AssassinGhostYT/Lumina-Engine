package com.lumina.engine.ui.panels;

import android.content.ClipData;
import android.content.Context;
import android.graphics.Typeface;
import android.text.Editable;
import android.text.TextWatcher;
import android.view.DragEvent;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.EditText;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.PopupMenu;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.RecyclerView;

import com.badlogic.gdx.scenes.scene2d.Actor;
import com.lumina.engine.editor.LibgdxEditor;
import com.lumina.engine.editor.ui.ItemActions;
import com.lumina.engine.prefab.PrefabOps;
import com.lumina.engine.R;
import com.lumina.engine.ui.Bridge;
import com.lumina.engine.ui.Dialogs;
import com.lumina.engine.ui.EditorShell;
import com.lumina.engine.ui.PanelHost;
import com.lumina.engine.ui.Tr;
import com.lumina.engine.ui.Ui;

import java.util.ArrayList;
import java.util.Locale;

/** Scene hierarchy: select, show/hide, lock, rename, duplicate, reorder, delete. */
public class ElementsPanel implements PanelHost.Panel {
    private final EditorShell shell;
    private View root;
    private RecyclerView list;
    private TextView empty;
    private EditText search;
    private LinearLayout searchBar;
    private final ArrayList<Bridge.ItemInfo> all = new ArrayList<>();
    private final ArrayList<Bridge.ItemInfo> shown = new ArrayList<>();
    private final Adapter adapter = new Adapter();
    private boolean pending;
    /** Expanded parents per scene (kept while the app runs): every parent starts COLLAPSED. Searching shows everything. */
    private static final java.util.HashMap<String, java.util.HashSet<String>> EXPANDED = new java.util.HashMap<>();
    /** Last selected element seen: when the selection moves into a collapsed parent, its ancestors open. */
    private String lastSelected = "";
    /** Multi-selection mode: tapping rows adds / removes them from the batch. */
    private boolean multiMode;
    private final java.util.LinkedHashSet<String> multi = new java.util.LinkedHashSet<>();
    private String lastTapName = "";
    private long lastTapTime;
    private ImageView multiBtn;
    private static final long ANIM_MS = 200;

    private static java.util.HashSet<String> expandedOf(String scene) {
        String k = scene == null ? "" : scene;
        java.util.HashSet<String> h = EXPANDED.get(k);
        if (h == null) { h = new java.util.HashSet<>(); EXPANDED.put(k, h); }
        return h;
    }

    private static boolean isCollapsed(Bridge.ItemInfo i) {
        return i.children > 0 && !expandedOf(i.scene).contains(i.name);
    }

    public ElementsPanel(EditorShell shell) {
        this.shell = shell;
    }

    @Override public String title() { return Tr.t("ui_scene_tab", "Scene"); }
    @Override public int icon() { return R.drawable.ic_lumina_layers; }

    @Override
    public View[] headerActions(Context c) {
        return new View[0];
    }

    private ImageView toolButton(Context c, int icon, String tooltip) {
        ImageView b = Ui.iconButton(c, icon, tooltip, null);
        int size = Ui.dp(c, 26);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(size, size);
        b.setLayoutParams(lp);
        int pad = Ui.dp(c, 5);
        b.setPadding(pad, pad, pad, pad);
        return b;
    }

    private void showAddNodeMenu(View anchor) {
        Context c = anchor.getContext();
        com.lumina.engine.ui.IconMenu m = new com.lumina.engine.ui.IconMenu(c);
        m.add(R.drawable.ic_lumina_add, Ui.ACCENT, Tr.t("ui_create_new_node", "Create New Node"),
                () -> NodeCreateDialog.show(shell));
        m.divider();
        m.add(R.drawable.ic_lumina_scenes, Ui.ACCENT, Tr.t("ui_new_scene_2d", "2D Scene"),
                () -> shell.newSceneOfType("2D"));
        m.add(R.drawable.ic_lumina_map, 0xFF42E6A0, Tr.t("ui_tilemap_studio", "Tilemap Studio"),
                () -> shell.openTilemapStudio());
        m.add(R.drawable.ic_lumina_view3d, 0xFF42A5F5, Tr.t("ui_new_scene_3d", "3D Scene"),
                () -> shell.newSceneOfType("3D"));
        m.add(R.drawable.ic_lumina_widgets, 0xFFFF9800, Tr.t("ui_user_interface", "User Interface"),
                () -> Bridge.gl(() -> Bridge.controls().actionAddBody(10)));
        m.divider();
        m.add(R.drawable.ic_lumina_add, Tr.t("ui_other_node", "Other Node"), () -> NodeCreateDialog.show(shell));
        m.show(anchor);
    }

    private String currentScene() {
        for (Bridge.ItemInfo i : all)
            if (i.scene != null && !i.scene.isEmpty()) return i.scene;
        return "";
    }

    private void expandAll() {
        String scene = currentScene();
        java.util.HashSet<String> set = expandedOf(scene);
        for (Bridge.ItemInfo i : all)
            if (i.children > 0 && scene.equals(i.scene)) set.add(i.name);
    }

    private void toggleMultiMode() {
        multiMode = !multiMode;
        if (!multiMode) { multi.clear(); syncMulti(); }
        paintMulti();
        adapter.notifyDataSetChanged();
        Context c = root == null ? shell.activity() : root.getContext();
        Ui.toast(c, Tr.t(multiMode ? "ui_multi_select_on" : "ui_multi_select_off",
                multiMode ? "Multi-select: on" : "Multi-select: off"));
    }

    private void setSearchOpen(boolean open) {
        if (searchBar == null) return;
        searchBar.setVisibility(open ? View.VISIBLE : View.GONE);
        if (open) {
            search.requestFocus();
            search.setSelection(search.getText().length());
            android.view.inputmethod.InputMethodManager imm =
                    (android.view.inputmethod.InputMethodManager) search.getContext().getSystemService(Context.INPUT_METHOD_SERVICE);
            if (imm != null) imm.showSoftInput(search, 0);
        } else {
            search.setText("");
            android.view.inputmethod.InputMethodManager imm =
                    (android.view.inputmethod.InputMethodManager) search.getContext().getSystemService(Context.INPUT_METHOD_SERVICE);
            if (imm != null) imm.hideSoftInputFromWindow(search.getWindowToken(), 0);
        }
    }

    private void linkChild(View anchor) {
        Bridge.query(Bridge::items, items -> {
            String selected = null;
            for (Bridge.ItemInfo i : items) if (i.selected) { selected = i.name; break; }
            if (selected == null) {
                Ui.toast(anchor.getContext(), Tr.t("ui_select_element_first", "Select an element first"));
                return;
            }
            NodeCreateDialog.show(shell);
        });
    }

    private void showMoreMenu(View anchor) {
        Context c = anchor.getContext();
        com.lumina.engine.ui.IconMenu m = new com.lumina.engine.ui.IconMenu(c);
        m.add(R.drawable.ic_lumina_select_all, multiMode ? Ui.ACCENT : Ui.TEXT_2,
                Tr.t(multiMode ? "ui_multi_select_on" : "ui_multi_select_off",
                        multiMode ? "Multi-select: on" : "Multi-select: off"), this::toggleMultiMode);
        m.divider();
        m.add(R.drawable.ic_lumina_expand_less, Tr.t("ui_collapse_all", "Collapse all"), () -> {
            expandedOf(currentScene()).clear();
            filter();
        });
        m.add(R.drawable.ic_lumina_expand_more, Tr.t("ui_expand_all", "Expand all"), () -> {
            expandAll();
            filter();
        });
        m.divider();
        m.add(R.drawable.ic_lumina_link, Tr.t("ui_link_child", "Add child to selected"), () -> linkChild(anchor));
        m.add(R.drawable.ic_lumina_add, Tr.t("ui_other_node", "Other Node"), () -> NodeCreateDialog.show(shell));
        m.show(anchor);
    }

    private void paintMulti() {
        if (multiBtn == null) return;
        multiBtn.setSelected(multiMode);
        multiBtn.setImageTintList(android.content.res.ColorStateList.valueOf(multiMode ? Ui.ACCENT : Ui.TEXT));
    }

    private void syncMulti() {
        final java.util.ArrayList<String> names = new java.util.ArrayList<>(multi);
        Bridge.gl(() -> {
            com.lumina.engine.editor.LibgdxEditor ed = Bridge.editor();
            if (ed == null) return;
            ed.setMultiSelection(names);
            if (!names.isEmpty()) {
                Actor a = Bridge.actor(names.iterator().next());
                if (a != null) ed.selectActor(a);
            }
        });
        if (shell.properties != null) shell.properties.onSelectionChanged();
    }

    private void toggleMulti(String name) {
        if (!multi.remove(name)) multi.add(name);
        if (multi.isEmpty()) {
            Bridge.gl(() -> { if (Bridge.editor() != null) Bridge.editor().selectActor(null); });
        }
        syncMulti();
        if (multi.contains(name)) Bridge.gl(() -> {
            Actor a = Bridge.actor(name);
            if (a != null) Bridge.editor().selectActor(a);
        });
        adapter.notifyDataSetChanged();
    }

    private void clearMulti() {
        multi.clear();
        multiMode = false;
        syncMulti();
        paintMulti();
        adapter.notifyDataSetChanged();
    }

    @Override
    public View view(Context c) {
        if (root != null) return root;
        LinearLayout col = Ui.column(c);
        col.setPadding(Ui.dp(c, 6), Ui.dp(c, 4), Ui.dp(c, 6), 0);
        LinearLayout tools = Ui.row(c);
        tools.setPadding(0, 0, 0, Ui.dp(c, 2));
        ImageView addBtn = toolButton(c, R.drawable.ic_lumina_add, Tr.t("ui_add_element", "Add element"));
        addBtn.setOnClickListener(v -> showAddNodeMenu(addBtn));
        ImageView linkBtn = toolButton(c, R.drawable.ic_lumina_link, Tr.t("ui_link_child", "Add child to selected"));
        linkBtn.setOnClickListener(v -> linkChild(linkBtn));
        ImageView filterBtn = toolButton(c, R.drawable.ic_lumina_search, Tr.t("ui_filter_nodes", "Filter nodes"));
        filterBtn.setOnClickListener(v -> setSearchOpen(searchBar == null || searchBar.getVisibility() != View.VISIBLE));
        ImageView moreBtn = toolButton(c, R.drawable.ic_lumina_more, Tr.t("ui_node_menu", "Node options"));
        moreBtn.setOnClickListener(v -> showMoreMenu(moreBtn));
        tools.addView(addBtn);
        tools.addView(linkBtn);
        tools.addView(new View(c), new LinearLayout.LayoutParams(0, 1, 1f));
        tools.addView(filterBtn);
        tools.addView(moreBtn);
        col.addView(tools, Ui.matchWrap());
        search = Ui.input(c, "", Tr.t("ui_search", "Search..."));
        search.addTextChangedListener(new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s, int a, int b, int d) {}
            @Override public void onTextChanged(CharSequence s, int a, int b, int d) {}
            @Override public void afterTextChanged(Editable s) { filter(); }
        });
        searchBar = Ui.row(c);
        searchBar.setVisibility(View.GONE);
        searchBar.addView(search, Ui.weight(1));
        searchBar.addView(Ui.iconButton(c, R.drawable.ic_lumina_close, Tr.t("close", "Close"), v -> setSearchOpen(false)));
        col.addView(searchBar, Ui.matchWrap());
        empty = Ui.text(c, Tr.t("ui_no_elements", "No elements yet.\nTap + to add your first one."), 12, Ui.TEXT_3);
        empty.setGravity(Gravity.CENTER);
        empty.setPadding(0, Ui.dp(c, 30), 0, 0);
        col.addView(empty, Ui.matchWrap());
        list = new RecyclerView(c);
        list.setLayoutManager(new LinearLayoutManager(c));
        list.setAdapter(adapter);
        // expand / collapse: the rows fade in / out and the ones below slide (insert / remove range, no full rebuild)
        androidx.recyclerview.widget.DefaultItemAnimator anim = new androidx.recyclerview.widget.DefaultItemAnimator();
        anim.setSupportsChangeAnimations(false);
        anim.setAddDuration(ANIM_MS);
        anim.setRemoveDuration(ANIM_MS * 3 / 4);
        anim.setMoveDuration(ANIM_MS);
        anim.setChangeDuration(0);
        list.setItemAnimator(anim);
        col.addView(list, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1));
        root = col;
        return root;
    }

    @Override public void onShown() { refresh(); }

    /** Selection / undo / scene changed. */
    public void onEditorChanged() {
        if (shell.isPanelShowing(this)) refresh();
    }

    private String imagesPath;

    public void refresh() {
        if (!Bridge.ready() || pending) return;
        pending = true;
        if (imagesPath == null) Bridge.query(() -> Bridge.editor().getProject().getImagesPath(), p -> {
            imagesPath = p;
            adapter.notifyDataSetChanged();
        });
        Bridge.query(Bridge::items, items -> {
            pending = false;
            all.clear();
            all.addAll(items);
            boolean reveal = revealSelection();
            filter();
            if (reveal) scrollToSelected();
        });
    }

    private void filter() {
        if (list == null) return;
        buildShown();
        adapter.notifyDataSetChanged();
        empty.setVisibility(all.isEmpty() ? View.VISIBLE : View.GONE);
    }

    private boolean searching() {
        return search != null && !search.getText().toString().trim().isEmpty();
    }

    /** Fills `shown` (+ tree guides) from `all`: collapsed parents hide their children, a search shows every match. */
    private void buildShown() {
        String q = search.getText().toString().toLowerCase(Locale.ROOT).trim();
        shown.clear();
        if (q.isEmpty()) {
            int skipBelow = -1;
            for (Bridge.ItemInfo i : all) {
                if (skipBelow >= 0 && i.depth > skipBelow) continue;
                skipBelow = -1;
                shown.add(i);
                if (isCollapsed(i)) skipBelow = i.depth;
            }
        } else {
            for (Bridge.ItemInfo i : all)
                if (i.name.toLowerCase(Locale.ROOT).contains(q)) shown.add(i);
        }
        computeTree(q.isEmpty());
    }

    /** Expand / collapse one parent with an animation: only the rows below it are inserted or removed. */
    private void toggle(Bridge.ItemInfo info, Holder h) {
        if (searching()) return;
        int pos = h.getAdapterPosition();
        if (pos < 0 || pos >= shown.size() || shown.get(pos) != info) { filter(); return; }
        java.util.HashSet<String> set = expandedOf(info.scene);
        boolean open = set.contains(info.name);
        if (open) set.remove(info.name); else set.add(info.name);
        int before = shown.size();
        buildShown();
        int diff = shown.size() - before;
        h.chevron.animate().cancel();
        h.chevron.animate().rotation(chevronRotation(!open)).setDuration(ANIM_MS)
                .setInterpolator(new android.view.animation.DecelerateInterpolator()).start();
        if (diff > 0) adapter.notifyItemRangeInserted(pos + 1, diff);
        else if (diff < 0) adapter.notifyItemRangeRemoved(pos + 1, -diff);
    }

    /** Down arrow when open; turned toward the reading direction when closed (mirrored for Arabic). */
    private float chevronRotation(boolean open) {
        if (open) return 0f;
        return Ui.isRtl(root != null ? root.getContext() : list.getContext()) ? 90f : -90f;
    }

    /** A new selection inside collapsed parents opens them (true when the selection changed and is now reachable). */
    private boolean revealSelection() {
        String sel = "";
        Bridge.ItemInfo selInfo = null;
        for (Bridge.ItemInfo i : all) if (i.selected) { sel = i.name; selInfo = i; break; }
        if (sel.equals(lastSelected)) return false;
        lastSelected = sel;
        if (selInfo == null) return false;
        java.util.HashMap<String, Bridge.ItemInfo> byName = new java.util.HashMap<>();
        for (Bridge.ItemInfo i : all) byName.put(i.name, i);
        java.util.HashSet<String> seen = new java.util.HashSet<>();
        Bridge.ItemInfo p = byName.get(selInfo.parent);
        while (p != null && seen.add(p.name)) {
            expandedOf(p.scene).add(p.name);
            p = byName.get(p.parent);
        }
        return true;
    }

    private void scrollToSelected() {
        for (int k = 0; k < shown.size(); k++) {
            if (!shown.get(k).selected) continue;
            final int idx = k;
            list.post(() -> {
                androidx.recyclerview.widget.LinearLayoutManager lm = (androidx.recyclerview.widget.LinearLayoutManager) list.getLayoutManager();
                if (lm == null) return;
                if (idx < lm.findFirstCompletelyVisibleItemPosition() || idx > lm.findLastCompletelyVisibleItemPosition()) lm.scrollToPositionWithOffset(idx, Ui.dp(list.getContext(), 60));
            });
            return;
        }
    }

    /** Per shown row: bit L set = draw a vertical guide in column L; bit 31 = last child. */
    private int[] guides = new int[0];

    private void computeTree(boolean tree) {
        int n = shown.size();
        guides = new int[n];
        if (!tree) return;
        boolean[] last = new boolean[n];
        for (int k = 0; k < n; k++) {
            int d = shown.get(k).depth;
            last[k] = true;
            for (int j = k + 1; j < n; j++) {
                int dj = shown.get(j).depth;
                if (dj < d) break;
                if (dj == d) { last[k] = false; break; }
            }
        }
        boolean[] open = new boolean[64]; // open[L] = ancestor at depth L+1 still has siblings below
        for (int k = 0; k < n; k++) {
            int d = Math.min(shown.get(k).depth, 30);
            int g = 0;
            for (int L = 0; L < d - 1; L++) if (open[L]) g |= 1 << L;
            if (d > 0) {
                if (last[k]) g |= 1 << 31;
                open[d - 1] = !last[k];
            }
            guides[k] = g;
        }
    }

    /** Draws "│ ├── └──" connectors from parents to children. */
    static class TreeLines extends View {
        int depth, bits;
        final android.graphics.Paint p = new android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG);
        final int step;
        TreeLines(Context c) {
            super(c);
            step = Ui.dp(c, 18);
            p.setColor(0x66A0A8B4);
            p.setStrokeWidth(Ui.dp(c, 1.5f));
            p.setStyle(android.graphics.Paint.Style.STROKE);
            p.setStrokeCap(android.graphics.Paint.Cap.ROUND);
        }
        void set(int depth, int bits) {
            this.depth = depth;
            this.bits = bits;
            getLayoutParams().width = step * depth;
            requestLayout();
            invalidate();
        }
        @Override
        protected void onDraw(android.graphics.Canvas cv) {
            if (depth == 0) return;
            boolean rtl = getLayoutDirection() == LAYOUT_DIRECTION_RTL;
            float h = getHeight(), mid = h / 2f, r = Ui.dp(getContext(), 5);
            float top = 0, bottom = h;
            int w = getWidth();
            for (int L = 0; L < depth; L++) {
                float x = L * step + step / 2f;
                if (rtl) x = w - x;
                if (L < depth - 1) {
                    if ((bits & (1 << L)) != 0) cv.drawLine(x, top, x, bottom, p);
                    continue;
                }
                boolean isLast = (bits & (1 << 31)) != 0;
                float end = rtl ? 0 : w;
                float dir = rtl ? -1 : 1;
                android.graphics.Path path = new android.graphics.Path();
                path.moveTo(x, top);
                path.lineTo(x, mid - r);
                path.quadTo(x, mid, x + dir * r, mid);
                path.lineTo(end - dir * Ui.dp(getContext(), 2), mid);
                cv.drawPath(path, p);
                if (!isLast) cv.drawLine(x, mid - r, x, bottom, p);
            }
        }
    }

    public static int typeIcon(String type) {
        if (type == null) return R.drawable.ic_lumina_square;
        switch (type) {
            case "Box": return R.drawable.ic_lumina_square;
            case "Circle": return R.drawable.ic_lumina_circle;
            case "Text": return R.drawable.ic_lumina_text;
            case "Joystick": return R.drawable.ic_lumina_gamepad;
            case "Progress": return R.drawable.ic_lumina_progress;
            case "Custom": return R.drawable.ic_lumina_collider;
            case "Particle": return R.drawable.ic_lumina_particle;
            case "Camera": return R.drawable.ic_lumina_videocam;
            case "Map": return R.drawable.ic_lumina_map;
            case "Group": return R.drawable.ic_lumina_container;
            case "UIHolder": return R.drawable.ic_lumina_widgets;
            case "Light": return R.drawable.ic_lumina_light;
            case "OBJ3D": case "Cube": case "Obj3d": return R.drawable.ic_lumina_cube;
            case "Sphere": return R.drawable.ic_lumina_sphere;
            case "Cylinder": return R.drawable.ic_lumina_cylinder;
            case "Terrain": return R.drawable.ic_lumina_terrain;
            case "Water": return R.drawable.ic_lumina_water;
            case "Model": return R.drawable.ic_lumina_view3d;
            case "LIGHT3D": case "Light3d": return R.drawable.ic_lumina_light;
            case "CAMERA3D": case "Camera3d": return R.drawable.ic_lumina_videocam;
            case "CAMERAVIEW": case "Cameraview": return R.drawable.ic_lumina_camera;
        }
        return R.drawable.ic_lumina_square;
    }

    public static int typeColor(String type) {
        if (type == null) return Ui.ACCENT;
        switch (type) {
            case "Circle": return 0xFF26C6DA;
            case "Text": return 0xFFFFCA28;
            case "Joystick": return 0xFFAB47BC;
            case "Progress": return 0xFF66BB6A;
            case "Custom": return 0xFFFF7043;
            case "Particle": return 0xFFEC407A;
            case "Camera": return 0xFF78909C;
            case "Map": return 0xFF8D6E63;
            case "Group": return 0xFFFFC107;
            case "UIHolder": return 0xFFFF9800;
            case "Light": return 0xFFFFEE58;
            case "OBJ3D": case "Cube": case "Obj3d": return 0xFF42A5F5;
            case "Sphere": return 0xFF26A69A;
            case "Cylinder": return 0xFF7E57C2;
            case "Terrain": return 0xFF9CCC65;
            case "Water": return 0xFF29B6F6;
            case "Model": return 0xFFFF8A65;
            case "LIGHT3D": case "Light3d": return 0xFFFFD54F;
            case "CAMERA3D": case "Camera3d": return 0xFFB0BEC5;
            case "CAMERAVIEW": case "Cameraview": return 0xFF90A4AE;
        }
        return Ui.ACCENT;
    }

    private void select(String name) {
        if (multiMode) { toggleMulti(name); return; }
        multi.clear();
        syncMulti();
        Bridge.gl(() -> {
            Actor a = Bridge.actor(name);
            if (a != null) Bridge.editor().selectActor(a);
        });
    }

    private void menu(View anchor, Bridge.ItemInfo info) {
        Context c = anchor.getContext();
        com.lumina.engine.ui.IconMenu m = new com.lumina.engine.ui.IconMenu(c);
        if (multiMode && multi.size() > 1 && multi.contains(info.name)) {
            batchMenu(m, c);
            m.show(anchor);
            return;
        }
        m.add(R.drawable.ic_lumina_properties, Ui.ACCENT, Tr.t("properties", "Properties"), () -> { select(info.name); shell.showPanel(shell.properties); });
        m.add(R.drawable.ic_lumina_add, 0xFF66BB6A, Tr.t("ui_add_child", "Add child"), () -> {
            select(info.name);
            NodeCreateDialog.show(shell);
        });
        m.add(com.lumina.engine.ui.PrefabUi.ICON, com.lumina.engine.ui.PrefabUi.COLOR, Tr.t("ui_instance_child_scene", "Instantiate child scene"), () -> {
            select(info.name);
            com.lumina.engine.ui.PrefabUi.pickPrefab(shell, Tr.t("ui_instance_child_scene", "Instantiate child scene"),
                    path -> instanceChild(c, info.name, path));
        });
        m.add(R.drawable.ic_lumina_code, 0xFFAB47BC, Tr.t("events", "Events"), () -> { select(info.name); shell.showPanel(shell.events); });
        m.add(R.drawable.ic_lumina_group, 0xFF42A5F5, Tr.t("ui_groups", "Groups"), () -> { select(info.name); shell.showPanel(shell.groups); });
        m.add(R.drawable.ic_lumina_link, Tr.t("ui_copy_node_path", "Copy Node Path"), () -> Dialogs.copy(c, nodePath(info.name)));
        m.add(R.drawable.ic_lumina_edit, 0xFFFFB74D, Tr.t("rename", "Rename"), () ->
                Dialogs.input(c, Tr.t("rename", "Rename"), Tr.t("name", "Name"), info.name, Dialogs::checkName, v ->
                        Bridge.query(() -> {
                            Actor a = Bridge.actor(info.name);
                            return a == null ? "?" : ItemActions.rename(Bridge.app(), a, v);
                        }, err -> { if (err != null) Ui.toast(c, err); refresh(); })));
        final boolean fixedRoot = shell.inPrefabMode() && "root".equals(info.pid)
                && (info.prefab == null || info.prefab.isEmpty());
        if (!fixedRoot) m.add(R.drawable.ic_lumina_copy, Tr.t("ui_duplicate", "Duplicate"), () -> {
            Bridge.gl(() -> {
                try { ItemActions.duplicate(Bridge.app(), Bridge.actor(info.name)); } catch (Exception e) { throw new RuntimeException(e); }
            });
            refreshLater();
        });
        if (info.prefab != null && !info.prefab.isEmpty()) {
            if (!shell.inPrefabMode())
                m.add(com.lumina.engine.ui.PrefabUi.ICON, com.lumina.engine.ui.PrefabUi.COLOR, Tr.t("prefab_open", "Open prefab"), () -> shell.openPrefab(info.prefab));
            // nested prefab instances can be unpacked while editing another prefab
            m.add(R.drawable.ic_lumina_link, Ui.TEXT_2, Tr.t("prefab_unpack", "Unpack"), () -> com.lumina.engine.ui.PrefabUi.unpack(shell, info.name));
        } else if (!shell.inPrefabMode() && (info.pid == null || info.pid.isEmpty())) {
            m.add(com.lumina.engine.ui.PrefabUi.ICON, com.lumina.engine.ui.PrefabUi.COLOR, Tr.t("prefab_save_as", "Save as prefab"), () -> com.lumina.engine.ui.PrefabUi.saveAsPrefab(shell, info.name));
        }
        m.add(R.drawable.ic_lumina_link, Tr.t("ui_move_into", "Move into..."), () -> moveInto(c, info));
        if ("Group".equals(info.type)) {
            m.add(R.drawable.ic_lumina_merge, Tr.t("ui_ungroup", "Ungroup"), () -> {
                Bridge.gl(() -> {
                    Actor a = Bridge.actor(info.name);
                    if (a != null) ItemActions.ungroup(Bridge.app(), a);
                });
                refreshLater();
            });
        } else {
            m.add(R.drawable.ic_lumina_container, Tr.t("ui_wrap_group", "Wrap in new group"), () -> {
                Bridge.gl(() -> {
                    Actor a = Bridge.actor(info.name);
                    if (a != null) ItemActions.wrapInGroup(Bridge.app(), a);
                });
                refreshLater();
            });
        }
        m.add(R.drawable.ic_lumina_arrow_up, Tr.t("ui_bring_forward", "Bring forward"), () -> { Bridge.gl(() -> ItemActions.changeZ(Bridge.app(), Bridge.actor(info.name), 1)); refreshLater(); });
        m.add(R.drawable.ic_lumina_arrow_down, Tr.t("ui_send_backward", "Send backward"), () -> { Bridge.gl(() -> ItemActions.changeZ(Bridge.app(), Bridge.actor(info.name), -1)); refreshLater(); });
        m.divider();
        if (!fixedRoot) m.add(R.drawable.ic_lumina_delete, 0xFFFF8A80, Tr.t("delete", "Delete"), () ->
                Dialogs.confirm(c, Tr.t("delete", "Delete"), Tr.t("areYouSure", "Are you sure?") + "\n" + info.name, Tr.t("delete", "Delete"),
                        () -> { Bridge.gl(() -> {
                            Actor a = Bridge.actor(info.name);
                            if (a != null) ItemActions.delete(Bridge.app(), a);
                        }); refreshLater(); }));
        m.show(anchor);
    }

    private void instanceChild(Context c, String parent, String path) {
        com.lumina.engine.ui.PrefabUi.run(shell, Tr.t("prefab_adding", "Adding prefab…"), () -> {
            LibgdxEditor ed = Bridge.editor();
            if (ed == null) return null;
            float x = ed.getCamera().position.x, y = ed.getCamera().position.y;
            return PrefabOps.instantiate(ed.getProject(), ed.getScene(), path, x, y, null, parent);
        }, r -> {
            if (r == null) return;
            Ui.toast(c, Tr.t("ui_added", "Added") + ": " + com.lumina.engine.ui.PrefabUi.shortName(path));
            com.lumina.engine.ui.PrefabUi.selectWhenReady(r.root, 40);
        });
    }

    private String nodePath(String name) {
        java.util.HashMap<String, String> parents = new java.util.HashMap<>();
        for (Bridge.ItemInfo i : all) parents.put(i.name, i.parent == null ? "" : i.parent);
        java.util.ArrayList<String> parts = new java.util.ArrayList<>();
        java.util.HashSet<String> seen = new java.util.HashSet<>();
        String cur = name;
        while (cur != null && !cur.isEmpty() && seen.add(cur)) {
            parts.add(0, cur);
            cur = parents.get(cur);
        }
        return String.join("/", parts);
    }

    /** Actions that run on the whole multi-selection. */
    private void batchMenu(com.lumina.engine.ui.IconMenu m, Context c) {
        final int n = multi.size();
        m.add(R.drawable.ic_lumina_copy, Tr.t("ui_duplicate", "Duplicate") + " (" + n + ")", () -> {
            final java.util.ArrayList<String> names = new java.util.ArrayList<>(multi);
            Bridge.gl(() -> {
                for (String name : names) {
                    Actor a = Bridge.actor(name);
                    if (a != null) try { ItemActions.duplicate(Bridge.app(), a); } catch (Exception ignored) {}
                }
            });
            refreshLater();
        });
        m.add(R.drawable.ic_lumina_container, 0xFFFFC107, Tr.t("ui_group_selected", "Group selected") + " (" + n + ")", () -> {
            final java.util.ArrayList<String> names = new java.util.ArrayList<>(multi);
            Bridge.gl(() -> {
                Actor first = Bridge.actor(names.get(0));
                if (first == null) return;
                Actor g = ItemActions.wrapInGroup(Bridge.app(), first);
                if (g != null) for (int i = 1; i < names.size(); i++) ItemActions.moveInto(Bridge.app(), names.get(i), g.getName());
            });
            clearMulti();
            refreshLater();
        });
        m.add(R.drawable.ic_lumina_visible_off, 0xFFFFB74D, Tr.t("ui_hide_selected", "Hide selected"), () -> {
            final java.util.ArrayList<String> names = new java.util.ArrayList<>(multi);
            Bridge.gl(() -> { for (String name : names) { Actor a = Bridge.actor(name); if (a != null) ItemActions.toggleVisible(Bridge.app(), a, name); } });
            refreshLater();
        });
        m.add(R.drawable.ic_lumina_lock, 0xFF90A4AE, Tr.t("ui_lock_selected", "Lock selected"), () -> {
            final java.util.ArrayList<String> names = new java.util.ArrayList<>(multi);
            Bridge.gl(() -> { for (String name : names) { Actor a = Bridge.actor(name); if (a != null) ItemActions.toggleLock(Bridge.app(), a, name); } });
            refreshLater();
        });
        m.divider();
        m.add(R.drawable.ic_lumina_delete, 0xFFFF8A80, Tr.t("delete", "Delete") + " (" + n + ")", () -> {
            final java.util.ArrayList<String> names = new java.util.ArrayList<>(multi);
            Bridge.gl(() -> {
                for (String name : names) {
                    Actor a = Bridge.actor(name);
                    if (a != null) ItemActions.delete(Bridge.app(), a);
                }
            });
            clearMulti();
            refreshLater();
        });
    }

    /** Picker: put the element inside another one (or back to the top level). */
    private void moveInto(Context c, Bridge.ItemInfo info) {
        Bridge.query(() -> {
            com.lumina.engine.editor.LibgdxEditor ed = Bridge.editor();
            ArrayList<String> names = new ArrayList<>();
            java.util.HashSet<String> banned = new java.util.HashSet<>();
            banned.add(info.name);
            for (Actor a : com.lumina.engine.editor.Hierarchy.descendantsOf(ed, info.name)) banned.add(a.getName());
            for (Bridge.ItemInfo it : Bridge.items())
                if (!banned.contains(it.name) && !it.isLight) names.add(it.name);
            return names;
        }, names -> {
            String[] items = new String[names.size() + 1];
            items[0] = Tr.t("ui_parent_none", "None (root)");
            for (int k = 0; k < names.size(); k++) items[k + 1] = names.get(k);
            Dialogs.choose(c, Tr.t("ui_move_into", "Move into...") + " - " + info.name, items, which -> {
                String parent = which == 0 ? "" : names.get(which - 1);
                Bridge.query(() -> ItemActions.moveInto(Bridge.app(), info.name, parent), err -> {
                    if (err != null) Ui.toast(c, err);
                    refresh();
                });
            });
        });
    }

    private void refreshLater() {
        if (list != null) list.postDelayed(this::refresh, 150);
    }

    // ------------------------------------------------------------------ adapter

    private class Holder extends RecyclerView.ViewHolder {
        final LinearLayout row, texts;
        final ImageView icon, eye, lock, more, chevron;
        final TextView name, type;
        final TreeLines indent;
        EditText inline;
        Holder(LinearLayout row, LinearLayout texts, TreeLines indent, ImageView chevron, ImageView icon, TextView name, TextView type, ImageView eye, ImageView lock, ImageView more) {
            super(row);
            this.row = row; this.texts = texts; this.indent = indent; this.chevron = chevron; this.icon = icon; this.name = name; this.type = type;
            this.eye = eye; this.lock = lock; this.more = more;
        }
    }

    private class Adapter extends RecyclerView.Adapter<Holder> {
        @NonNull
        @Override
        public Holder onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
            Context c = parent.getContext();
            LinearLayout row = Ui.row(c);
            row.setPadding(Ui.dp(c, 5), 0, Ui.dp(c, 2), 0);
            row.setMinimumHeight(Ui.dp(c, 32));
            row.setLayoutParams(new RecyclerView.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
            TreeLines indent = new TreeLines(c);
            row.addView(indent, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT));
            ImageView chevron = Ui.smallIcon(c, R.drawable.ic_lumina_expand_more, Ui.TEXT_2, 14);
            chevron.setLayoutParams(new LinearLayout.LayoutParams(Ui.dp(c, 20), Ui.dp(c, 26)));
            chevron.setPadding(Ui.dp(c, 3), Ui.dp(c, 6), Ui.dp(c, 3), Ui.dp(c, 6));
            chevron.setBackground(Ui.ripple(0, Ui.dp(c, 10)));
            row.addView(chevron);
            ImageView icon = Ui.smallIcon(c, R.drawable.ic_lumina_square, Ui.ACCENT, 14);
            icon.setBackground(Ui.rounded(0x22FFFFFF, Ui.dp(c, 4)));
            icon.setPadding(Ui.dp(c, 3), Ui.dp(c, 3), Ui.dp(c, 3), Ui.dp(c, 3));
            icon.setLayoutParams(new LinearLayout.LayoutParams(Ui.dp(c, 20), Ui.dp(c, 20)));
            row.addView(icon);
            LinearLayout texts = Ui.column(c);
            texts.setPadding(Ui.dp(c, 6), 0, Ui.dp(c, 2), 0);
            TextView name = Ui.text(c, "", 12, Ui.TEXT);
            name.setTypeface(Typeface.DEFAULT_BOLD);
            name.setMaxLines(1);
            TextView type = Ui.text(c, "", 9, Ui.TEXT_3);
            texts.addView(name);
            texts.addView(type);
            row.addView(texts, Ui.weight(1));
            ImageView eye = small(c, R.drawable.ic_lumina_visible);
            ImageView lock = small(c, R.drawable.ic_lumina_lock_open);
            ImageView more = small(c, R.drawable.ic_lumina_more);
            row.addView(eye);
            row.addView(lock);
            row.addView(more);
            return new Holder(row, texts, indent, chevron, icon, name, type, eye, lock, more);
        }

        private ImageView small(Context c, int res) {
            ImageView i = Ui.smallIcon(c, res, Ui.TEXT_2, 13);
            int s = Ui.dp(c, 24);
            i.setLayoutParams(new LinearLayout.LayoutParams(s, s));
            int p = Ui.dp(c, 5);
            i.setPadding(p, p, p, p);
            i.setBackground(Ui.ripple(0, Ui.dp(c, 14)));
            return i;
        }

        @Override
        public void onBindViewHolder(@NonNull Holder h, int position) {
            Bridge.ItemInfo i = shown.get(position);
            Context c = h.row.getContext();
            h.indent.set(i.depth, position < guides.length ? guides[position] : 0);
            h.icon.setTag(null);
            h.icon.setImageResource(typeIcon(i.type));
            h.icon.setImageTintList(android.content.res.ColorStateList.valueOf(typeColor(i.type)));
            // elements with a picture show it
            if (imagesPath != null && i.image != null && !i.image.isEmpty()) {
                java.io.File img = new java.io.File((imagesPath + "/" + i.image).replace("//", "/"));
                if (img.isFile()) com.lumina.engine.ui.FilePickerDialog.thumb(h.icon, img, Ui.dp(c, 32));
            }
            h.name.setText(i.name);
            boolean searching = searching();
            boolean hiddenNow = !i.visible || i.ancHidden;
            h.name.setAlpha(hiddenNow ? 0.5f : 1f);
            String typeLabel = i.type == null ? "" : Tr.t("ui_type_" + i.type.toLowerCase(Locale.ROOT), i.type);
            if (i.children > 0) typeLabel += " · " + String.format(Locale.US, Tr.t("ui_n_children", "%d inside"), i.children);
            // group chevron: open / closed
            h.chevron.animate().cancel();
            if (i.children > 0 && !searching) {
                h.chevron.setVisibility(View.VISIBLE);
                h.chevron.setImageResource(R.drawable.ic_lumina_expand_more);
                h.chevron.setRotation(chevronRotation(!isCollapsed(i)));
                h.chevron.setOnClickListener(v -> toggle(i, h));
            } else {
                h.chevron.setVisibility(View.INVISIBLE);
                h.chevron.setOnClickListener(null);
            }
            // prefab instances: the name is tinted, the root also shows which prefab it is
            boolean inst = i.pid != null && !i.pid.isEmpty();
            h.name.setTextColor(inst ? com.lumina.engine.ui.PrefabUi.COLOR : Ui.TEXT);
            if (i.prefab != null && !i.prefab.isEmpty()) typeLabel += "  ·  " + Tr.t("prefab", "Prefab") + ": " + com.lumina.engine.ui.PrefabUi.shortName(i.prefab);
            else if (inst && "root".equals(i.pid)) typeLabel += "  ·  " + Tr.t("prefab_root", "prefab root");
            h.type.setText(typeLabel);
            boolean picked = i.selected || multi.contains(i.name);
            h.row.setBackground(picked ? Ui.rounded(Ui.ACCENT_SOFT, Ui.dp(c, 8), Ui.ACCENT, Ui.dp(c, 1)) : Ui.ripple(0, Ui.dp(c, 8)));
            // inside a hidden / locked group the element is hidden / locked too (its own flag is untouched): shown dimmed
            boolean lockedNow = i.locked || i.ancLocked;
            h.eye.setImageResource(hiddenNow ? R.drawable.ic_lumina_visible_off : R.drawable.ic_lumina_visible);
            h.eye.setAlpha(i.visible && i.ancHidden ? 0.45f : 1f);
            h.lock.setImageResource(lockedNow ? R.drawable.ic_lumina_lock : R.drawable.ic_lumina_lock_open);
            h.lock.setImageTintList(android.content.res.ColorStateList.valueOf(lockedNow ? Ui.WARNING : Ui.TEXT_3));
            h.lock.setAlpha(!i.locked && i.ancLocked ? 0.45f : 1f);
            if (h.inline != null) {
                h.row.removeView(h.inline);
                h.inline = null;
                h.texts.setVisibility(View.VISIBLE);
            }
            h.row.setOnClickListener(v -> {
                long now = android.os.SystemClock.uptimeMillis();
                if (now - lastTapTime < 350 && i.name.equals(lastTapName)) {
                    lastTapName = "";
                    beginInlineRename(h, i);
                    return;
                }
                lastTapTime = now;
                lastTapName = i.name;
                select(i.name);
            });
            h.icon.setOnLongClickListener(v -> { startElementDrag(h.icon, i); return true; });
            h.row.setOnDragListener((v, e) -> onRowDrag(e, i, h));
            com.lumina.engine.ui.tutorial.Tut.tag(h.row, "elem:" + i.name);
            h.row.setOnLongClickListener(v -> { menu(h.more, i); return true; });
            h.more.setOnClickListener(v -> menu(h.more, i));
            h.eye.setOnClickListener(v -> {
                Bridge.gl(() -> {
                    Actor a = Bridge.actor(i.name);
                    if (a != null) ItemActions.toggleVisible(Bridge.app(), a, i.name);
                });
                refreshLater();
            });
            h.lock.setOnClickListener(v -> {
                Bridge.gl(() -> {
                    Actor a = Bridge.actor(i.name);
                    if (a != null) ItemActions.toggleLock(Bridge.app(), a, i.name);
                });
                refreshLater();
            });
        }

        @Override
        public int getItemCount() {
            return shown.size();
        }
    }

    private void startElementDrag(View v, Bridge.ItemInfo i) {
        ClipData data = ClipData.newPlainText("lumina-element", i.name);
        v.startDragAndDrop(data, new View.DragShadowBuilder(v), null, 0);
    }

    private boolean onRowDrag(DragEvent e, Bridge.ItemInfo target, Holder h) {
        int action = e.getAction();
        if (action == DragEvent.ACTION_DRAG_STARTED)
            return e.getClipDescription() != null && "lumina-element".contentEquals(e.getClipDescription().getLabel());
        if (action == DragEvent.ACTION_DRAG_ENTERED) { h.row.setAlpha(0.55f); return true; }
        if (action == DragEvent.ACTION_DRAG_EXITED) { h.row.setAlpha(1f); return true; }
        if (action == DragEvent.ACTION_DRAG_ENDED) { h.row.setAlpha(1f); return true; }
        if (action == DragEvent.ACTION_DROP) {
            h.row.setAlpha(1f);
            CharSequence text = e.getClipData() == null || e.getClipData().getItemCount() == 0 ? null : e.getClipData().getItemAt(0).getText();
            if (text == null) return false;
            final String dragged = text.toString();
            if (dragged.equals(target.name)) return true;
            Bridge.query(() -> ItemActions.moveInto(Bridge.app(), dragged, target.name), err -> {
                if (err != null) Ui.toast(h.row.getContext(), err);
                refreshLater();
            });
            return true;
        }
        return false;
    }

    private void beginInlineRename(Holder h, Bridge.ItemInfo i) {
        if (h.inline != null) return;
        Context c = h.row.getContext();
        EditText e = Ui.input(c, i.name, "");
        e.setSingleLine(true);
        e.setImeOptions(android.view.inputmethod.EditorInfo.IME_ACTION_DONE);
        e.setTextSize(15);
        int idx = h.row.indexOfChild(h.texts);
        h.texts.setVisibility(View.GONE);
        h.row.addView(e, idx, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        h.inline = e;
        e.setSelection(e.getText().length());
        e.requestFocus();
        android.view.inputmethod.InputMethodManager imm = (android.view.inputmethod.InputMethodManager) c.getSystemService(Context.INPUT_METHOD_SERVICE);
        if (imm != null) imm.showSoftInput(e, 0);
        e.setOnEditorActionListener((v, action, event) -> {
            if (action == android.view.inputmethod.EditorInfo.IME_ACTION_DONE) { commitInline(h, i, e); return true; }
            return false;
        });
        e.setOnFocusChangeListener((v, has) -> { if (!has) commitInline(h, i, e); });
    }

    private void commitInline(Holder h, Bridge.ItemInfo i, EditText e) {
        if (h.inline != e) return;
        h.inline = null;
        String value = e.getText().toString().trim();
        h.row.removeView(e);
        h.texts.setVisibility(View.VISIBLE);
        android.view.inputmethod.InputMethodManager imm = (android.view.inputmethod.InputMethodManager) h.row.getContext().getSystemService(Context.INPUT_METHOD_SERVICE);
        if (imm != null) imm.hideSoftInputFromWindow(e.getWindowToken(), 0);
        if (value.isEmpty() || value.equals(i.name)) return;
        Bridge.query(() -> {
            Actor a = Bridge.actor(i.name);
            return a == null ? "?" : ItemActions.rename(Bridge.app(), a, value);
        }, err -> { if (err != null) Ui.toast(h.row.getContext(), err); refreshLater(); });
    }
}
