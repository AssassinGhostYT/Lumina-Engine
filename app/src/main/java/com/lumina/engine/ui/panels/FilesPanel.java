package com.lumina.engine.ui.panels;

import android.content.Context;
import android.content.Intent;
import android.content.res.ColorStateList;
import android.graphics.Bitmap;
import android.graphics.Typeface;
import android.net.Uri;
import android.text.Editable;
import android.text.TextWatcher;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.EditText;
import android.widget.HorizontalScrollView;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.PopupMenu;
import android.widget.ScrollView;
import android.widget.TextView;
import android.util.LruCache;

import androidx.annotation.NonNull;
import androidx.appcompat.app.AlertDialog;
import androidx.core.content.FileProvider;
import androidx.recyclerview.widget.GridLayoutManager;
import androidx.recyclerview.widget.RecyclerView;

import com.badlogic.gdx.Gdx;
import com.lumina.engine.R;
import com.lumina.engine.ui.Bridge;
import com.lumina.engine.ui.Dialogs;
import com.lumina.engine.ui.EditorShell;
import com.lumina.engine.ui.FilePickerDialog;
import com.lumina.engine.ui.ModelPreviewGl;
import com.lumina.engine.ui.PanelHost;
import com.lumina.engine.ui.Snack;
import com.lumina.engine.ui.Tr;
import com.lumina.engine.ui.Ui;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Date;
import java.util.HashSet;
import java.util.Locale;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Project assets browser (Unity-like): folder tree (landscape) or breadcrumb (portrait),
 * grid/list view with image thumbnails, search, create, import, rename, duplicate, delete.
 */
public class FilesPanel implements PanelHost.Panel {
    private final EditorShell shell;
    private final ExecutorService io = Executors.newSingleThreadExecutor();
    private LinearLayout root, tree, crumbs;
    private ScrollView treeScroll;
    private RecyclerView grid;
    private GridLayoutManager gridLayout;
    private TextView empty, resPath;
    private EditText search;
    private LinearLayout searchBar;
    private ImageView filterBtn;
    private File rootDir, dir;
    private boolean gridMode = true, logsMode = false;
    private String typeFilter = "";
    private final Set<String> favorites = new HashSet<>();
    private final boolean treeOnly;
    private int lastLayoutWidth = -1;
    private int lastAdapterType = -1;
    private String projectPath;
    private final Set<String> expanded = new HashSet<>();
    private final ArrayList<File> items = new ArrayList<>();
    private final Adapter adapter = new Adapter();
    private static final LruCache<String, Bitmap> MODEL_THUMBS = new LruCache<String, Bitmap>(8 * 1024 * 1024) {
        @Override protected int sizeOf(String key, Bitmap value) { return value.getByteCount(); }
    };

    public FilesPanel(EditorShell shell) {
        this(shell, false);
    }

    public FilesPanel(EditorShell shell, boolean treeOnly) {
        this.shell = shell;
        this.treeOnly = treeOnly;
        gridMode = Ui.prefs(shell.activity()).getBoolean("files_grid", true);
        favorites.addAll(loadFavorites(shell.activity()));
    }

    @Override public String title() {
        if (logsMode) return Tr.t("ui_logs", "Logs");
        return treeOnly ? Tr.t("ui_files", "Files") : Tr.t("ui_import_tab", "Import");
    }
    @Override public int icon() { return treeOnly ? R.drawable.ic_lumina_file : R.drawable.ic_lumina_folder; }

    @Override
    public View[] headerActions(Context c) {
        ImageView view = Ui.iconButton(c, gridMode ? R.drawable.ic_lumina_view_list : R.drawable.ic_lumina_view_grid,
                Tr.t("ui_view", "Grid / list"), null);
        view.setOnClickListener(v -> toggleView(c, view));
        ImageView create = Ui.iconButton(c, R.drawable.ic_lumina_add, Tr.t("create", "Create"), null);
        create.setOnClickListener(v -> createMenu(c, create));
        ImageView imp = Ui.iconButton(c, R.drawable.ic_lumina_upload, Tr.t("import", "Import"), v -> importFiles());
        com.lumina.engine.ui.tutorial.Tut.tag(imp, "files:import");
        ImageView col = Ui.iconButton(c, R.drawable.ic_lumina_collections,
                Tr.t("ui_collections", "Collections (free assets)"), v -> {
                    if (projectPath != null)
                        com.lumina.engine.ui.CollectionsDialog.show(shell.activity(), new File(projectPath), this::reload);
                });
        com.lumina.engine.ui.tutorial.Tut.tag(col, "files:collections");
        return new View[]{col, imp, create, view};
    }

    private ImageView toolButton(Context c, int icon, String tooltip) {
        ImageView b = Ui.iconButton(c, icon, tooltip, null);
        int size = Ui.dp(c, 24);
        b.setLayoutParams(new LinearLayout.LayoutParams(size, size));
        int pad = Ui.dp(c, 4);
        b.setPadding(pad, pad, pad, pad);
        return b;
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

    private void toggleView(Context c, ImageView view) {
        gridMode = !gridMode;
        Ui.prefs(c).edit().putBoolean("files_grid", gridMode).apply();
        view.setImageResource(gridMode ? R.drawable.ic_lumina_view_list : R.drawable.ic_lumina_view_grid);
        applyLayout(c);
    }

    private void importFiles() {
        if (dir == null) return;
        final File target = dir;
        shell.host().importFiles(target.getAbsolutePath(), () -> {
            String targetPath = target.getAbsolutePath().replace('\\', '/');
            if (target.isDirectory() && (targetPath.endsWith("/models") || targetPath.contains("/models/"))
                    && com.lumina.engine.runtime.d3.ModelImporter.hasPending(target)) {
                new Thread(() -> {
                    final int n = com.lumina.engine.runtime.d3.ModelImporter.prepareAll(target);
                    Ui.ui(() -> {
                        reload();
                        if (n > 0) Ui.toast(shell.activity(), Tr.t("s3_import_done", "Imported") + ": " + n);
                    });
                }, "lumina-model-convert").start();
            } else reload();
        });
    }

    private void toggleFavorite(Context c) {
        if (dir == null) return;
        String path = dir.getAbsolutePath();
        boolean removed = favorites.remove(path);
        if (!removed) favorites.add(path);
        saveFavorites(c);
        Ui.toast(c, Tr.t(removed ? "ui_favorite_removed" : "ui_favorite_added",
                removed ? "Removed from favorites" : "Added to favorites"));
        reload();
    }

    private void setTypeFilter(String filter) {
        typeFilter = filter == null ? "" : filter;
        if (filterBtn != null)
            filterBtn.setImageTintList(ColorStateList.valueOf(typeFilter.isEmpty() ? Ui.TEXT : Ui.ACCENT));
        reload();
    }

    private void showFileFilter(Context c, ImageView anchor) {
        com.lumina.engine.ui.IconMenu m = new com.lumina.engine.ui.IconMenu(c);
        m.add(R.drawable.ic_lumina_file, Tr.t("ui_filter_all", "All files"), () -> setTypeFilter(""));
        m.add(R.drawable.ic_lumina_image, Tr.t("ui_filter_images", "Images"), () -> setTypeFilter("images"));
        m.add(R.drawable.ic_lumina_cube, Tr.t("ui_filter_models", "3D models"), () -> setTypeFilter("models"));
        m.add(R.drawable.ic_lumina_sound, Tr.t("ui_filter_sounds", "Sounds"), () -> setTypeFilter("sounds"));
        m.add(R.drawable.ic_lumina_code, Tr.t("ui_filter_scripts", "Scripts"), () -> setTypeFilter("scripts"));
        m.add(R.drawable.ic_lumina_scenes, Tr.t("ui_filter_scenes", "Scenes"), () -> setTypeFilter("scenes"));
        m.add(com.lumina.engine.ui.PrefabUi.ICON, Tr.t("ui_filter_prefabs", "Prefabs"), () -> setTypeFilter("prefabs"));
        m.show(anchor);
    }

    private void showFilesMore(Context c, ImageView anchor) {
        com.lumina.engine.ui.IconMenu m = new com.lumina.engine.ui.IconMenu(c);
        m.add(R.drawable.ic_lumina_collections, Tr.t("ui_collections", "Collections (free assets)"), () -> {
            if (projectPath != null) com.lumina.engine.ui.CollectionsDialog.show(shell.activity(), new File(projectPath), this::reload);
        });
        m.add(R.drawable.ic_lumina_refresh, Tr.t("ui_refresh_list", "Refresh"), this::reload);
        m.divider();
        m.add(R.drawable.ic_lumina_folder, Tr.t("ui_go_project", "Go to project folder"), () -> {
            if (rootDir == null) return;
            logsMode = false;
            dir = rootDir;
            expandTo(rootDir);
            reload();
        });
        m.add(R.drawable.ic_lumina_check, Tr.t(favorites.contains(dir == null ? "" : dir.getAbsolutePath())
                ? "ui_remove_favorite" : "ui_add_favorite",
                favorites.contains(dir == null ? "" : dir.getAbsolutePath()) ? "Remove from favorites" : "Add to favorites"),
                () -> toggleFavorite(c));
        m.show(anchor);
    }

    private Set<String> loadFavorites(Context c) {
        Set<String> out = new HashSet<>();
        String raw = Ui.prefs(c).getString("files_favorites", "");
        for (String s : raw.split("\n")) if (!s.trim().isEmpty()) out.add(s);
        return out;
    }

    private void saveFavorites(Context c) {
        StringBuilder b = new StringBuilder();
        for (String s : favorites) {
            if (b.length() > 0) b.append('\n');
            b.append(s);
        }
        Ui.prefs(c).edit().putString("files_favorites", b.toString()).apply();
    }

    public void onEditorChanged() {
        if (!Bridge.ready()) return;
        Bridge.query(() -> Bridge.editor().getProject().getPath(), p -> {
            if (p.equals(projectPath)) return;
            projectPath = p;
            logsMode = false;
            rootDir = new File(p);
            dir = rootDir;
            expanded.clear();
            expandTo(rootDir);
            if (shell.isPanelShowing(this)) reload();
        });
    }

    /** Open a folder of the project (e.g. "images"). */
    public void openFolder(String rel) {
        if (projectPath == null) return;
        logsMode = false;
        rootDir = new File(projectPath);
        File f = new File(rootDir, rel);
        f.mkdirs();
        dir = f;
        expandTo(f);
        if (root != null) reload();
    }

    public void refreshList() {
        if (root != null && dir != null) reload();
    }

    /** Show the engine logs folder (compile errors etc.). */
    public void openLogs() {
        File logs = shell.activity().getExternalFilesDir("logs");
        if (logs == null) return;
        logs.mkdirs();
        logsMode = true;
        rootDir = logs;
        dir = logs;
        expanded.clear();
        expandTo(logs);
        if (root != null) reload();
    }

    private void expandTo(File f) {
        if (rootDir == null || f == null) return;
        ArrayList<File> chain = new ArrayList<>();
        for (File cur = f; cur != null; cur = cur.getParentFile()) {
            chain.add(0, cur);
            if (cur.equals(rootDir)) break;
        }
        for (File cur : chain) expanded.add(cur.getAbsolutePath());
    }

    /** Back key: go to parent folder. Returns false at root. */
    public boolean goUp() {
        if (dir == null || rootDir == null || dir.equals(rootDir)) {
            if (logsMode && projectPath != null) {
                logsMode = false;
                rootDir = new File(projectPath);
                dir = rootDir;
                expanded.clear();
                expandTo(rootDir);
                reload();
                return true;
            }
            return false;
        }
        dir = dir.getParentFile();
        expandTo(dir);
        reload();
        return true;
    }

    @Override
    public View view(Context c) {
        if (root != null) {
            applyLayout(c);
            return root;
        }
        root = Ui.column(c);
        root.setPadding(Ui.dp(c, treeOnly ? 0 : 6), Ui.dp(c, treeOnly ? 0 : 2), Ui.dp(c, treeOnly ? 0 : 6), 0);

        if (treeOnly) {
            LinearLayout head = Ui.row(c);
            head.setGravity(Gravity.CENTER_VERTICAL);
            head.setPadding(Ui.dp(c, 8), Ui.dp(c, 5), Ui.dp(c, 3), Ui.dp(c, 3));
            TextView title = Ui.text(c, "PROJECT EXPLORER", 10, Ui.ACCENT);
            title.setTypeface(Typeface.DEFAULT_BOLD);
            title.setLetterSpacing(0.06f);
            head.addView(title, Ui.weight(1));
            ImageView refresh = Ui.iconButton(c, R.drawable.ic_lumina_refresh, Tr.t("ui_refresh", "Refresh"), v -> reload());
            head.addView(refresh);
            root.addView(head, Ui.matchWrap());
            root.addView(Ui.divider(c), Ui.matchWrap());
        } else {
            LinearLayout fsHead = Ui.row(c);
            fsHead.setPadding(Ui.dp(c, 1), 0, Ui.dp(c, 1), 0);
            TextView fsTitle = Ui.text(c, Tr.t("ui_file_system", "File System").toUpperCase(Locale.ROOT), 10, Ui.ACCENT);
            fsTitle.setTypeface(Typeface.DEFAULT_BOLD);
            fsTitle.setLetterSpacing(0.06f);
            fsHead.addView(fsTitle, Ui.weight(1));
            root.addView(fsHead, Ui.matchWrap());

            LinearLayout bar = Ui.row(c);
            ImageView up = Ui.iconButton(c, R.drawable.ic_lumina_arrow_back, Tr.t("back", "Up"), v -> goUp());
            up.setScaleX(Ui.isRtl(c) ? -1 : 1);
            bar.addView(up);
            HorizontalScrollView hs = new HorizontalScrollView(c);
            hs.setHorizontalScrollBarEnabled(false);
            crumbs = Ui.row(c);
            hs.addView(crumbs);
            bar.addView(hs, Ui.weight(1));
            root.addView(bar, Ui.matchWrap());

            resPath = Ui.text(c, "res://", 10, Ui.ACCENT);
            resPath.setSingleLine(true);
            resPath.setEllipsize(android.text.TextUtils.TruncateAt.MIDDLE);
            resPath.setPadding(Ui.dp(c, 2), 0, Ui.dp(c, 2), 0);
            root.addView(resPath, Ui.matchWrap());

            LinearLayout tools = Ui.row(c);
            tools.setPadding(0, 0, 0, Ui.dp(c, 2));
            ImageView createBtn = toolButton(c, R.drawable.ic_lumina_add, Tr.t("create", "Create"));
            createBtn.setOnClickListener(v -> createMenu(c, createBtn));
            ImageView impBtn = toolButton(c, R.drawable.ic_lumina_upload, Tr.t("import", "Import"));
            impBtn.setOnClickListener(v -> importFiles());
            com.lumina.engine.ui.tutorial.Tut.tag(impBtn, "files:import");
            ImageView searchBtn = toolButton(c, R.drawable.ic_lumina_search, Tr.t("ui_search", "Search..."));
            searchBtn.setOnClickListener(v -> setSearchOpen(searchBar == null || searchBar.getVisibility() != View.VISIBLE));
            ImageView favBtn = toolButton(c, R.drawable.ic_lumina_check, Tr.t("ui_favorites", "Favorites"));
            favBtn.setOnClickListener(v -> toggleFavorite(c));
            filterBtn = toolButton(c, R.drawable.ic_lumina_sort, Tr.t("ui_filter_files", "Filter files"));
            filterBtn.setOnClickListener(v -> showFileFilter(c, filterBtn));
            ImageView viewBtn = toolButton(c, gridMode ? R.drawable.ic_lumina_view_list : R.drawable.ic_lumina_view_grid,
                    Tr.t("ui_view", "Grid / list"));
            viewBtn.setOnClickListener(v -> toggleView(c, viewBtn));
            ImageView moreBtn = toolButton(c, R.drawable.ic_lumina_more, Tr.t("ui_menu_main", "Main menu"));
            moreBtn.setOnClickListener(v -> showFilesMore(c, moreBtn));
            tools.addView(createBtn);
            tools.addView(impBtn);
            tools.addView(new View(c), new LinearLayout.LayoutParams(0, 1, 1f));
            tools.addView(searchBtn);
            tools.addView(favBtn);
            tools.addView(filterBtn);
            tools.addView(viewBtn);
            tools.addView(moreBtn);
            root.addView(tools, Ui.matchWrap());

            search = Ui.input(c, "", Tr.t("ui_search", "Search..."));
            search.addTextChangedListener(new TextWatcher() {
                @Override public void beforeTextChanged(CharSequence s, int a, int b, int d) {}
                @Override public void onTextChanged(CharSequence s, int a, int b, int d) {}
                @Override public void afterTextChanged(Editable s) { reload(); }
            });
            searchBar = Ui.row(c);
            searchBar.setVisibility(View.GONE);
            searchBar.addView(search, Ui.weight(1));
            searchBar.addView(Ui.iconButton(c, R.drawable.ic_lumina_close, Tr.t("close", "Close"), v -> setSearchOpen(false)));
            root.addView(searchBar, Ui.margins(Ui.matchWrap(), c, 2, 1, 2, 4));
            root.removeView(tools);
            root.addView(tools, 0);
        }

        LinearLayout body = Ui.row(c);
        body.setGravity(Gravity.TOP);
        treeScroll = new ScrollView(c);
        tree = Ui.column(c);
        tree.setPadding(0, 0, Ui.dp(c, 4), 0);
        treeScroll.addView(tree);
        if (!treeOnly) {
            body.addView(treeScroll, new LinearLayout.LayoutParams(Ui.dp(c, 148), ViewGroup.LayoutParams.MATCH_PARENT));
            LinearLayout right = Ui.column(c);
            empty = Ui.text(c, Tr.t("ui_empty_folder", "This folder is empty. Use Import to add images, sounds and more."), 13, Ui.TEXT_3);
            empty.setGravity(Gravity.CENTER);
            empty.setPadding(Ui.dp(c, 10), Ui.dp(c, 20), Ui.dp(c, 10), 0);
            right.addView(empty, Ui.matchWrap());
            grid = new RecyclerView(c);
            grid.setAdapter(adapter);
            gridLayout = new GridLayoutManager(c, 1);
            grid.setLayoutManager(gridLayout);
            grid.setItemAnimator(null);
            right.addView(grid, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1));
            body.addView(right, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1));
        } else {
            body.addView(treeScroll, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        }
        root.addView(body, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1));
        root.addOnLayoutChangeListener((v, l, t, r, b, ol, ot, or, ob) -> {
            int width = r - l;
            if (width > 0 && width != lastLayoutWidth) applyLayout(c);
        });
        applyLayout(c);
        return root;
    }

    private void applyLayout(Context c) {
        if (treeScroll == null) return;
        if (treeOnly) {
            ViewGroup.LayoutParams tlp = treeScroll.getLayoutParams();
            if (tlp != null) {
                tlp.width = ViewGroup.LayoutParams.MATCH_PARENT;
                treeScroll.setLayoutParams(tlp);
            }
            return;
        }
        if (grid == null) return;
        int available = root.getWidth() - root.getPaddingLeft() - root.getPaddingRight();
        if (available <= 0) {
            if (lastLayoutWidth < 0) root.post(() -> applyLayout(c));
            return;
        }
        lastLayoutWidth = available;
        boolean showTree = true;
        treeScroll.setVisibility(showTree ? View.VISIBLE : View.GONE);
        int panelW = available;
        if (showTree) {
            int treeW = Math.min(Ui.dp(c, 180), Math.max(Ui.dp(c, 120), Math.round(available * 0.40f)));
            ViewGroup.LayoutParams tlp = treeScroll.getLayoutParams();
            if (tlp != null && tlp.width != treeW) {
                tlp.width = treeW;
                treeScroll.setLayoutParams(tlp);
            }
            panelW = Math.max(Ui.dp(c, 80), available - treeW);
        }
        int span = gridMode ? Math.max(1, panelW / Ui.dp(c, 92)) : 1;
        boolean spanChanged = gridLayout == null || gridLayout.getSpanCount() != span;
        if (spanChanged && gridLayout != null) gridLayout.setSpanCount(span);
        int type = gridMode ? 1 : 0;
        if (spanChanged || lastAdapterType != type) {
            lastAdapterType = type;
            adapter.notifyDataSetChanged();
        }
    }

    @Override
    public void onShown() {
        if (rootDir == null) onEditorChanged();
        reload();
    }

    /** C++ and C# projects still contain the engine's generated Java bridge internally,
     * but keep that implementation detail out of the user's project tree. */
    private boolean hideJavaBackend(File f) {
        if (logsMode || projectPath == null) return false;
        try {
            File cfg = new File(projectPath, "configs/project.json");
            if (!cfg.isFile()) return false;
            String raw = com.lumina.engine.Helpers.FileUtil.readFile(cfg.getAbsolutePath());
            if (!raw.contains("\"language\": \"cpp\"") && !raw.contains("\"language\": \"csharp\"")) return false;
            String rel = f.getAbsolutePath().substring(new File(projectPath).getAbsolutePath().length()).replace(File.separatorChar, '/');
            return rel.equals("/java") || rel.startsWith("/java/") || f.getName().toLowerCase(Locale.ROOT).endsWith(".java");
        } catch (Throwable ignored) { return false; }
    }

    public void reload() {
        if (root == null || dir == null) return;
        Context c = root.getContext();
        if (!dir.exists()) dir = rootDir;
        String q = search == null ? "" : search.getText().toString().trim().toLowerCase(Locale.ROOT);
        items.clear();
        if (q.isEmpty()) {
            File[] l = dir.listFiles();
            if (l != null) for (File f : l)
                if (!hideJavaBackend(f) && (f.isDirectory() || matchesType(f))) items.add(f);
        } else collect(dir, q, items, 0);
        java.util.Collections.sort(items, (a, b) -> a.isDirectory() != b.isDirectory() ? (a.isDirectory() ? -1 : 1) : a.getName().compareToIgnoreCase(b.getName()));
        if (!treeOnly) adapter.notifyDataSetChanged();
        if (empty != null) empty.setVisibility(items.isEmpty() ? View.VISIBLE : View.GONE);
        if (resPath != null) {
            String base = rootDir.getAbsolutePath();
            String abs = dir.getAbsolutePath();
            String rel = abs.startsWith(base) ? abs.substring(base.length()) : abs;
            rel = rel.replace('\\', '/');
            if (!rel.startsWith("/")) rel = "/" + rel;
            resPath.setText((logsMode ? "logs://" : "res://") + (rel.equals("/") ? "" : rel));
        }
        // breadcrumb
        if (crumbs == null) {
            buildTree(c);
            return;
        }
        crumbs.removeAllViews();
        ArrayList<File> chain = new ArrayList<>();
        for (File f = dir; f != null; f = f.getParentFile()) {
            chain.add(0, f);
            if (f.equals(rootDir)) break;
        }
        for (int i = 0; i < chain.size(); i++) {
            File f = chain.get(i);
            TextView t = Ui.text(c, i == 0 ? (logsMode ? "logs://" : "res://") : f.getName(), 12, i == chain.size() - 1 ? Ui.TEXT : Ui.ACCENT);
            t.setTypeface(i == chain.size() - 1 ? Typeface.DEFAULT_BOLD : Typeface.DEFAULT);
            t.setPadding(Ui.dp(c, 4), Ui.dp(c, 4), Ui.dp(c, 4), Ui.dp(c, 4));
            t.setOnClickListener(v -> { dir = f; expandTo(f); reload(); });
            crumbs.addView(t);
            if (i < chain.size() - 1) crumbs.addView(Ui.text(c, "›", 14, Ui.TEXT_3));
        }
        buildTree(c);
    }

    private void collect(File d, String q, ArrayList<File> out, int depth) {
        File[] l = d.listFiles();
        if (l == null || depth > 6 || out.size() > 300) return;
        for (File f : l) {
            if (!hideJavaBackend(f) && matchesType(f) && f.getName().toLowerCase(Locale.ROOT).contains(q)) out.add(f);
            if (f.isDirectory()) collect(f, q, out, depth + 1);
        }
    }

    private boolean matchesType(File f) {
        if (typeFilter.isEmpty() || f.isDirectory()) return true;
        String n = f.getName().toLowerCase(Locale.ROOT);
        switch (typeFilter) {
            case "images":
                return FilePickerDialog.isImage(n) || n.endsWith(".svg");
            case "models":
                return FilePickerDialog.isModel(n);
            case "sounds":
                return isSound(n);
            case "scripts":
                return n.endsWith(".java") || n.endsWith(".cpp") || n.endsWith(".cc") || n.endsWith(".cxx")
                        || n.endsWith(".h") || n.endsWith(".hpp") || n.endsWith(".cs")
                        || n.endsWith(".code") || n.endsWith(".visual");
            case "scenes":
                File parent = f.getParentFile();
                return n.endsWith(".scene") || (n.endsWith(".json") && parent != null && "configs".equals(parent.getName()));
            case "prefabs":
                return n.endsWith(".prefab");
        }
        return true;
    }

    private void buildTree(Context c) {
        if (tree == null || rootDir == null) return;
        tree.removeAllViews();
        if (!favorites.isEmpty()) {
            TextView title = Ui.text(c, Tr.t("ui_favorites", "Favorites").toUpperCase(Locale.ROOT), 9.5f, Ui.ACCENT);
            title.setTypeface(Typeface.DEFAULT_BOLD);
            title.setLetterSpacing(0.06f);
            title.setPadding(Ui.dp(c, 6), Ui.dp(c, 3), 0, Ui.dp(c, 1));
            tree.addView(title, Ui.matchWrap());
            for (String path : favorites) {
                File fav = new File(path);
                if (fav.exists() && isUnderRoot(fav)) addFavoriteNode(c, fav);
            }
            tree.addView(Ui.divider(c), Ui.margins(Ui.matchWrap(), c, 4, 4, 4, 4));
        }
        addTreeNode(c, rootDir, 0);
    }

    private boolean isUnderRoot(File f) {
        if (rootDir == null || f == null) return false;
        String base = rootDir.getAbsolutePath();
        String path = f.getAbsolutePath();
        return path.equals(base) || path.startsWith(base + File.separator);
    }

    private void addFavoriteNode(Context c, File f) {
        final boolean current = dir != null && dir.equals(f);
        LinearLayout row = Ui.row(c);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(Ui.dp(c, 6), 0, Ui.dp(c, 5), 0);
        row.setBackground(current
                ? Ui.rounded(Ui.ACCENT_SOFT, Ui.dp(c, 8), Ui.ACCENT_DARK, Ui.dp(c, 1))
                : Ui.ripple(0, Ui.dp(c, 8)));
        ImageView star = Ui.smallIcon(c, R.drawable.ic_lumina_check, 0xFFFFC107, 12);
        row.addView(star);
        TextView t = Ui.text(c, f.getName(), 11, current ? Ui.TEXT : Ui.TEXT_2);
        t.setMaxLines(1);
        t.setEllipsize(android.text.TextUtils.TruncateAt.END);
        t.setPadding(Ui.dp(c, 6), 0, 0, 0);
        row.addView(t, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1));
        row.setOnClickListener(v -> {
            if (f.isDirectory()) {
                dir = f;
                expandTo(f);
                reload();
            } else {
                open(c, f);
            }
        });
        row.setOnLongClickListener(v -> { menu(c, v, f); return true; });
        tree.addView(row, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, Ui.dp(c, 30)));
    }

    private void addTreeNode(Context c, File f, int depth) {
        final boolean isDir = f.isDirectory();
        final String path = f.getAbsolutePath();
        final boolean open = isDir && expanded.contains(path);
        final boolean current = dir != null && dir.equals(f);

        LinearLayout row = Ui.row(c);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(Ui.dp(c, 5 + depth * 13), 0, Ui.dp(c, 5), 0);
        row.setBackground(current
                ? Ui.rounded(Ui.ACCENT_SOFT, Ui.dp(c, 8), Ui.ACCENT_DARK, Ui.dp(c, 1))
                : Ui.ripple(0, Ui.dp(c, 8)));
        row.setClickable(true);

        if (isDir) {
            ImageView caret = Ui.smallIcon(c, R.drawable.ic_lumina_chevron_right, Ui.TEXT_3, 11);
            caret.setRotation(open ? 90 : 0);
            LinearLayout.LayoutParams clp = (LinearLayout.LayoutParams) caret.getLayoutParams();
            clp.setMarginEnd(Ui.dp(c, 3));
            row.addView(caret, clp);
            ImageView icon = Ui.smallIcon(c, open ? R.drawable.ic_lumina_folder_open : R.drawable.ic_lumina_folder, folderColor(f.getName()), 13);
            row.addView(icon);
        } else {
            row.addView(new View(c), new LinearLayout.LayoutParams(Ui.dp(c, 13), 1));
            ImageView icon = Ui.smallIcon(c, fileIcon(f), fileColor(f), 13);
            row.addView(icon);
        }

        String label = depth == 0 ? (logsMode ? "logs" : Tr.t("ui_project_folder", "Project folder") + " · " + rootDir.getName()) : f.getName();
        TextView t = Ui.text(c, label, 11, current ? Ui.TEXT : (isDir ? Ui.TEXT : Ui.TEXT_2));
        if (depth == 0) t.setTypeface(Typeface.DEFAULT_BOLD);
        t.setMaxLines(1);
        t.setEllipsize(android.text.TextUtils.TruncateAt.END);
        t.setPadding(Ui.dp(c, 6), 0, 0, 0);
        row.addView(t, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1));

        row.setOnClickListener(v -> {
            if (isDir) {
                if (open && current) {
                    expanded.remove(path);
                } else {
                    expanded.add(path);
                    dir = f;
                }
                reload();
            } else {
                open(c, f);
            }
        });
        row.setOnLongClickListener(v -> {
            menu(c, v, f);
            return true;
        });
        tree.addView(row, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, Ui.dp(c, 30)));

        if (isDir && open) {
            File[] children = f.listFiles(x -> !hideJavaBackend(x));
            if (children == null) return;
            Arrays.sort(children, (a, b) -> {
                if (a.isDirectory() != b.isDirectory()) return a.isDirectory() ? -1 : 1;
                return a.getName().compareToIgnoreCase(b.getName());
            });
            for (File child : children) addTreeNode(c, child, depth + 1);
        }
    }

    // ------------------------------------------------------------ icons

    static int folderColor(String name) {
        switch (name.toLowerCase(Locale.ROOT)) {
            case "images": return 0xFF66BB6A;
            case "sounds": return 0xFFFFA726;
            case "anims": return 0xFFAB47BC;
            case "java": return 0xFF42A5F5;
            case "scenes": return 0xFF26C6DA;
            case "files": return 0xFF8D6E63;
            case "events": return 0xFFFFCA28;
            case "prefabs": return com.lumina.engine.ui.PrefabUi.COLOR;
        }
        return 0xFFFFCA28;
    }

    static int fileIcon(File f) {
        String n = f.getName().toLowerCase(Locale.ROOT);
        if (f.isDirectory()) return R.drawable.ic_lumina_folder;
        if (n.endsWith(".prefab")) return com.lumina.engine.ui.PrefabUi.ICON;
        if (n.endsWith(".svg")) return R.drawable.ic_lumina_image;
        if (FilePickerDialog.isImage(n)) return R.drawable.ic_lumina_image;
        if (FilePickerDialog.isModel(n)) return R.drawable.ic_lumina_cube;
        if (n.endsWith(".java") || n.endsWith(".cpp") || n.endsWith(".cc") || n.endsWith(".cxx") || n.endsWith(".h") || n.endsWith(".hpp") || n.endsWith(".code") || n.endsWith(".json") || n.endsWith(".cs") || n.endsWith(".visual") || n.endsWith(".xml")) return R.drawable.ic_lumina_code;
        if (n.endsWith(".ui")) return R.drawable.ic_lumina_widgets;
        if (isSound(n)) return f.getAbsolutePath().equals(playingPath) ? R.drawable.ic_lumina_stop : R.drawable.ic_lumina_sound;
        if (n.endsWith(".ttf") || n.endsWith(".otf") || n.endsWith(".lmf") || n.endsWith(".fnt")) return R.drawable.ic_lumina_font;
        if (n.endsWith(".tmx") || n.endsWith(".tsx")) return R.drawable.ic_lumina_map;
        if (n.endsWith(".zip") || n.endsWith(".jar") || n.endsWith(".dex")) return R.drawable.ic_lumina_zip;
        if (n.endsWith(".p") || n.endsWith(".particle")) return R.drawable.ic_lumina_particle;
        if (n.endsWith(".txt") || n.endsWith(".log")) return R.drawable.ic_lumina_file;
        return R.drawable.ic_lumina_file;
    }

    static int fileColor(File f) {
        if (f.isDirectory()) return folderColor(f.getName());
        int i = fileIcon(f);
        if (i == com.lumina.engine.ui.PrefabUi.ICON) return com.lumina.engine.ui.PrefabUi.COLOR;
        if (i == R.drawable.ic_lumina_code) return 0xFF42A5F5;
        if (i == R.drawable.ic_lumina_image && f.getName().toLowerCase(Locale.ROOT).endsWith(".svg")) return 0xFF66BB6A;
        if (i == R.drawable.ic_lumina_cube) return 0xFF42A5F5;
        if (i == R.drawable.ic_lumina_sound) return 0xFFFFA726;
        if (i == R.drawable.ic_lumina_stop && isSound(f.getName().toLowerCase(Locale.ROOT))) return 0xFF66BB6A;
        if (i == R.drawable.ic_lumina_font) return 0xFFEC407A;
        if (i == R.drawable.ic_lumina_map) return 0xFF8D6E63;
        if (i == R.drawable.ic_lumina_particle) return 0xFFEF5350;
        return Ui.TEXT_2;
    }

    // ------------------------------------------------------------ prefabs

    private File prefabsDir() {
        return rootDir == null || logsMode ? null : new File(rootDir, "prefabs");
    }

    /** Path relative to prefabs/ ("enemies/Slime") for a .prefab file or a folder inside prefabs/; null otherwise. */
    private String prefabRel(File f) {
        File pd = prefabsDir();
        if (pd == null) return null;
        String base = pd.getAbsolutePath(), p = f.getAbsolutePath();
        if (p.equals(base)) return f.isDirectory() ? "" : null;
        if (!p.startsWith(base + "/")) return null;
        String rel = p.substring(base.length() + 1);
        if (f.isDirectory()) return rel;
        return rel.endsWith(".prefab") ? rel.substring(0, rel.length() - ".prefab".length()) : null;
    }

    private boolean inPrefabs(File d) {
        return prefabRel(d) != null && d.isDirectory();
    }

    private com.lumina.engine.Helpers.editor.Project proj() {
        return new com.lumina.engine.Helpers.editor.Project(projectPath);
    }

    /** Create an empty prefab (in the folder being browsed when it is inside prefabs/) and open it in the prefab editor. */
    private void createPrefab(Context c) {
        File pd = prefabsDir();
        if (pd == null) return;
        final String folder = inPrefabs(dir) ? prefabRel(dir) : "";
        Dialogs.input(c, Tr.t("prefab_new", "New prefab"), Tr.t("name", "Name"), "Prefab", v -> {
            String n = v.trim();
            if (n.isEmpty() || n.contains("/") || n.contains("\\")) return Tr.t("ui_bad_char", "Not allowed");
            if (com.lumina.engine.prefab.PrefabStore.exists(proj(), (folder.isEmpty() ? "" : folder + "/") + n)) return Tr.t("ui_name_used", "Name already used");
            return null;
        }, v -> {
            try {
                String path = com.lumina.engine.prefab.PrefabStore.create(proj(), (folder.isEmpty() ? "" : folder + "/") + v.trim());
                dir = pd;
                File target = new File(pd, path).getParentFile();
                if (target != null && target.isDirectory()) dir = target;
                reload();
                shell.panels.hide();
                shell.openPrefab(path);
            } catch (Exception e) {
                Ui.toast(c, e.getMessage() == null ? e.toString() : e.getMessage());
            }
        });
    }

    /** Rename / move a prefab or a prefab folder; every instance in the scenes follows. */
    private void renamePrefab(Context c, File f, String rel) {
        String name = f.isDirectory() ? f.getName() : f.getName().substring(0, f.getName().length() - ".prefab".length());
        String parent = rel.contains("/") ? rel.substring(0, rel.lastIndexOf('/')) : "";
        Dialogs.input(c, Tr.t("rename", "Rename"), Tr.t("name", "Name"), name, v -> {
            if (v.trim().isEmpty() || v.contains("/") || v.contains("\\")) return Tr.t("ui_bad_char", "Not allowed");
            String np = (parent.isEmpty() ? "" : parent + "/") + v.trim();
            if (!np.equals(rel) && (new File(f.getParentFile(), v.trim() + (f.isDirectory() ? "" : ".prefab")).exists())) return Tr.t("ui_name_used", "Name already used");
            return null;
        }, v -> {
            String np = (parent.isEmpty() ? "" : parent + "/") + v.trim();
            com.lumina.engine.ui.PrefabUi.run(shell, null, () -> {
                com.lumina.engine.prefab.PrefabStore.rename(Bridge.editor().getProject(), rel, np);
                return Boolean.TRUE;
            }, ok -> reload());
        });
    }

    private void deletePrefab(Context c, File f, String rel) {
        Dialogs.confirm(c, Tr.t("delete", "Delete"), f.getName() + "\n" + Tr.t("prefab_delete_msg", "Instances in scenes stay as normal elements.") + "\n" + Tr.t("areYouSure", "Are you sure?"), Tr.t("delete", "Delete"), () ->
                com.lumina.engine.ui.PrefabUi.run(shell, null, () -> {
                    com.lumina.engine.prefab.PrefabStore.delete(Bridge.editor().getProject(), rel);
                    return Boolean.TRUE;
                }, ok -> reload()));
    }

    // ------------------------------------------------------------ actions

    // ------------------------------------------------------------ sounds: tap = play, tap again = stop, another sound = stops this one

    private static android.media.MediaPlayer player;
    private static String playingPath;

    static boolean isSound(String lowerName) {
        return lowerName.endsWith(".mp3") || lowerName.endsWith(".wav") || lowerName.endsWith(".ogg") || lowerName.endsWith(".m4a");
    }

    private static void stopSound() {
        android.media.MediaPlayer p = player;
        player = null;
        playingPath = null;
        if (p != null) {
            try { p.stop(); } catch (Throwable ignored) {}
            try { p.release(); } catch (Throwable ignored) {}
        }
    }

    /** Plays the file; tapping the one that is playing stops it, tapping another one stops the first and plays the new one. */
    private void toggleSound(Context c, File f) {
        boolean same = f.getAbsolutePath().equals(playingPath);
        stopSound();
        if (!same) {
            try {
                android.media.MediaPlayer p = new android.media.MediaPlayer();
                p.setDataSource(f.getAbsolutePath());
                p.setOnCompletionListener(mp -> {
                    if (player == mp) {
                        stopSound();
                        if (adapter != null) adapter.notifyDataSetChanged();
                    }
                });
                p.setOnErrorListener((mp, what, extra) -> {
                    if (player == mp) stopSound();
                    if (adapter != null) adapter.notifyDataSetChanged();
                    return true;
                });
                p.prepare();
                p.start();
                player = p;
                playingPath = f.getAbsolutePath();
            } catch (Throwable t) {
                stopSound();
                Snack.show(Tr.t("ui_sound_error", "This sound can't be played") + ": " + f.getName());
            }
        }
        if (adapter != null) adapter.notifyDataSetChanged();
    }

    @Override
    public void onHidden() {
        stopSound();
        if (adapter != null) adapter.notifyDataSetChanged();
    }

    private void open(Context c, File f) {
        if (!f.isDirectory() && isSound(f.getName().toLowerCase(Locale.ROOT))) {
            toggleSound(c, f);
            return;
        }
        if (f.isDirectory()) {
            dir = f;
            search.setText("");
            expandTo(f);
            reload();
            return;
        }
        String n = f.getName().toLowerCase(Locale.ROOT);
        String prel = prefabRel(f);
        if (prel != null) {
            shell.panels.hide();
            shell.openPrefab(prel);
            return;
        }
        String parent = f.getParentFile() == null ? "" : f.getParentFile().getName().toLowerCase(Locale.ROOT);
        if (!logsMode && parent.equals("anims") && f.getParentFile().getParentFile() != null
                && f.getParentFile().getParentFile().getAbsolutePath().equals(rootDir.getAbsolutePath())) {
            shell.panels.hide();
            com.lumina.engine.ui.AnimationEditorActivity.open(shell.activity(), f.getAbsolutePath(), new File(rootDir, "images").getAbsolutePath());
        } else if (n.endsWith(".ui") && uiName(f) != null) {
            shell.panels.hide();
            com.lumina.engine.ui.UiMakerLauncher.open(shell.activity(), rootDir.getAbsolutePath(), uiName(f), this::reload);
        } else if (n.endsWith(".lmf")) {
            shell.panels.hide();
            Bridge.gl(() -> Bridge.app().getFileBrowser().openFontEditor(Gdx.files.absolute(f.getParent()), Gdx.files.absolute(f.getAbsolutePath())));
        } else if ((n.endsWith(".java") || n.endsWith(".cpp") || n.endsWith(".cc") || n.endsWith(".cxx") || n.endsWith(".h") || n.endsWith(".hpp") || n.endsWith(".cs") || n.endsWith(".json")) && !logsMode) {
            shell.host().openJava(f.getAbsolutePath());
        } else if (FilePickerDialog.isImage(n)) {
            imagePreview(c, f);
        } else if (FilePickerDialog.isModel(n)) {
            modelPreview(c, f);
        } else if (com.lumina.engine.ui.PagedFileDialog.needsPaging(f)) {
            com.lumina.engine.ui.PagedFileDialog.show(c, f, this::reload);
        } else textEditor(c, f);
    }

    private void imagePreview(Context c, File f) {
        LinearLayout col = Ui.column(c);
        col.setPadding(Ui.dp(c, 16), Ui.dp(c, 8), Ui.dp(c, 16), 0);
        ImageView iv = new ImageView(c);
        iv.setAdjustViewBounds(true);
        iv.setBackground(Ui.rounded(0xFF101214, Ui.dp(c, 8)));
        col.addView(iv, new LinearLayout.LayoutParams(-1, Ui.dp(c, 240)));
        FilePickerDialog.thumb(iv, f, Ui.dp(c, 320));
        android.graphics.BitmapFactory.Options o = new android.graphics.BitmapFactory.Options();
        o.inJustDecodeBounds = true;
        android.graphics.BitmapFactory.decodeFile(f.getAbsolutePath(), o);
        boolean nine = f.getName().toLowerCase(java.util.Locale.ROOT).endsWith(".9.png");
        int iw = nine ? Math.max(0, o.outWidth - 2) : o.outWidth, ih = nine ? Math.max(0, o.outHeight - 2) : o.outHeight;
        TextView info = Ui.text(c, iw + " × " + ih + " px" + (nine ? " · 9-patch" : "") + " · " + size(f.length()) + "\n" + relative(f), 12.5f, Ui.TEXT_2);
        info.setPadding(0, Ui.dp(c, 8), 0, 0);
        col.addView(info);
        AlertDialog d = new AlertDialog.Builder(c)
                .setTitle(f.getName())
                .setView(col)
                .setPositiveButton(Tr.t("close", "Close"), null)
                .setNeutralButton(Tr.t("ui_copy_path", "Copy path"), (x, w) -> Dialogs.copy(c, imagePath(f)))
                .setNegativeButton(Tr.t("ui_more", "More"), (x, w) -> menu(c, grid, f))
                .create();
        d.show();
    }

    private void modelPreview(Context c, File f) {
        LinearLayout col = Ui.column(c);
        col.setPadding(Ui.dp(c, 16), Ui.dp(c, 8), Ui.dp(c, 16), 0);
        ImageView iv = new ImageView(c);
        iv.setScaleType(ImageView.ScaleType.CENTER_INSIDE);
        iv.setBackground(Ui.rounded(0xFF101214, Ui.dp(c, 8)));
        iv.setImageResource(R.drawable.ic_lumina_cube);
        iv.setImageTintList(ColorStateList.valueOf(0xFF42A5F5));
        int px = Math.min(Ui.dp(c, 300), c.getResources().getDisplayMetrics().widthPixels - Ui.dp(c, 64));
        col.addView(iv, new LinearLayout.LayoutParams(-1, px));
        TextView info = Ui.text(c, Tr.t("s3_model", "3D model") + " · " + size(f.length()) + "\n" + relative(f), 12.5f, Ui.TEXT_2);
        info.setPadding(0, Ui.dp(c, 8), 0, 0);
        col.addView(info);
        TextView status = Ui.text(c, Tr.t("s3_model_preparing", "Preparando vista previa..."), 12f, Ui.TEXT_3);
        status.setPadding(0, Ui.dp(c, 8), 0, 0);
        col.addView(status);
        final java.util.concurrent.atomic.AtomicBoolean open = new java.util.concurrent.atomic.AtomicBoolean(true);
        AlertDialog d = new AlertDialog.Builder(c)
                .setTitle(f.getName())
                .setView(col)
                .setPositiveButton(Tr.t("s3_add_to_scene", "Add to scene"), (x, w) -> addModelToScene(c, f))
                .setNeutralButton(Tr.t("ui_more", "More"), (x, w) -> menu(c, grid, f))
                .setNegativeButton(Tr.t("close", "Close"), null)
                .create();
        d.setOnDismissListener(di -> open.set(false));
        d.show();
        renderModelPreview(iv, status, c, f, Math.max(Ui.dp(c, 128), px), d, open);
    }

    /** Explicit preview render: pre-convert / optimize on a worker, then render once on the GL thread. */
    private void renderModelPreview(ImageView iv, TextView status, Context c, File f, int px, AlertDialog dialog,
                                    java.util.concurrent.atomic.AtomicBoolean open) {
        final String key = thumbKey(f, px);
        iv.setTag(key);
        Bitmap cached = MODEL_THUMBS.get(key);
        if (cached != null) {
            iv.setImageTintList(null);
            iv.setImageBitmap(cached);
            status.setVisibility(View.GONE);
            return;
        }
        if (!Bridge.ready()) {
            showPreviewError(iv, status, Tr.t("ui_editor_not_ready", "The editor is not ready yet"), dialog);
            return;
        }
        final String project = projectPath;
        final String path = modelPath(f);
        new Thread(() -> {
            String prepError = null;
            try {
                File source = f;
                if (com.lumina.engine.runtime.d3.ModelImporter.isRaw(source)) {
                    File glb = com.lumina.engine.runtime.d3.ModelImporter.convert(source);
                    if (glb == null) prepError = com.lumina.engine.runtime.d3.ModelImporter.lastError();
                }
            } catch (Throwable t) {
                prepError = String.valueOf(t);
            }
            final String err = prepError;
            Ui.ui(() -> {
                if (!open.get()) return;
                if (err != null && !err.isEmpty()) {
                    showPreviewError(iv, status, err, dialog);
                    return;
                }
                // Let the dialog finish its enter/resize layout before the GL thread starts loading the model:
                // blocking the GL thread while the window relayouts is what ANR traces show as a freeze.
                iv.postDelayed(() -> {
                    if (!open.get()) return;
                    Bridge.query(() -> {
                        if (!open.get()) return null;
                        return ModelPreviewGl.renderResult(project, path, px, 0xFF101214, true);
                    }, result -> {
                        if (!open.get()) return;
                        if (result == null || result.pixels == null) {
                            showPreviewError(iv, status, result == null ? "unknown error" : result.error, dialog);
                            return;
                        }
                        try {
                            Bitmap bm = Bitmap.createBitmap(px, px, Bitmap.Config.ARGB_8888);
                            bm.setPixels(result.pixels, 0, px, 0, 0, px, px);
                            MODEL_THUMBS.put(key, bm);
                            iv.setImageTintList(null);
                            iv.setImageBitmap(bm);
                            status.setVisibility(View.GONE);
                        } catch (Throwable ignored) {
                            showPreviewError(iv, status, result.error, dialog);
                        }
                    });
                }, 300L);
            });
        }, "lumina-model-preview").start();
    }

    private void showPreviewError(ImageView iv, TextView status, String detail, AlertDialog dialog) {
        if (dialog != null && !dialog.isShowing()) return;
        if (status != null) {
            status.setVisibility(View.VISIBLE);
            status.setTextColor(0xFFFF6B6B);
            String base = Tr.t("s3_model_error", "The model could not be loaded");
            status.setText(base + (detail == null || detail.isEmpty() ? "" : ": " + detail));
        }
        if (iv != null) {
            iv.setImageTintList(ColorStateList.valueOf(0xFFFF6B6B));
            iv.setImageResource(R.drawable.ic_lumina_cube);
        }
    }

    private static String thumbKey(File f, int px) {
        return f.getAbsolutePath() + "@" + f.lastModified() + ":" + f.length() + ":" + px;
    }

    /** List/grid cells only show cached thumbnails; rendering is reserved for the explicit preview dialog. */
    private boolean modelThumbCached(ImageView iv, File f, int px) {
        String key = thumbKey(f, px);
        Bitmap b = MODEL_THUMBS.get(key);
        if (b == null) return false;
        iv.setTag(key);
        iv.setImageTintList(null);
        iv.setImageBitmap(b);
        return true;
    }

    private String modelPath(File f) {
        if (rootDir == null) return f.getAbsolutePath();
        File models = new File(rootDir, "models");
        String base = models.getAbsolutePath();
        String p = f.getAbsolutePath();
        if (p.startsWith(base + File.separator)) return "/" + p.substring(base.length() + 1).replace(File.separatorChar, '/');
        return relative(f);
    }

    /** Drag a model / prefab / image out of the browser (used by the viewport drop target). */
    private void startAssetDrag(View v, File f) {
        android.content.ClipData data = android.content.ClipData.newPlainText("lumina-asset", f.getAbsolutePath());
        v.startDragAndDrop(data, new View.DragShadowBuilder(v), f, 0);
    }

    public void addModelToScene(Context c, File f) {
        if (!Bridge.ready()) {
            Ui.toast(c, Tr.t("ui_editor_not_ready", "The editor is not ready yet"));
            return;
        }
        if (shell == null) {
            addModelToSceneNow(c, f);
            return;
        }
        // In a 2D scene this offers to convert it to 3D (or create a new 3D scene) and retries after conversion.
        shell.offer3DForModel(c, () -> addModelToSceneNow(c, f));
    }

    private void addModelToSceneNow(final Context c, final File f) {
        if (!Bridge.ready()) {
            Ui.toast(c, Tr.t("ui_editor_not_ready", "The editor is not ready yet"));
            return;
        }
        if (shell != null) {
            shell.panels.hide();
            shell.showBusy(Tr.t("importing", "Importing") + ": " + f.getName());
        }
        Ui.toast(c, Tr.t("importing", "Importing") + ": " + f.getName());
        new Thread(() -> {
            File source = f;
            String prepError = null;
            try {
                if (com.lumina.engine.runtime.d3.ModelImporter.isRaw(source)) {
                    File glb = com.lumina.engine.runtime.d3.ModelImporter.convert(source);
                    if (glb == null) {
                        prepError = com.lumina.engine.runtime.d3.ModelImporter.lastError();
                    } else {
                        source = glb;
                    }
                }
            } catch (Throwable t) {
                prepError = String.valueOf(t);
            }
            if (prepError != null) {
                final String err = prepError;
                Ui.ui(() -> {
                    if (shell != null) shell.hideBusy();
                    Ui.toast(c, Tr.t("s3_import_none", "The model could not be imported") + (err.isEmpty() ? "" : ": " + err));
                });
                return;
            }
            final String path = modelPath(source);
            Ui.ui(() -> Bridge.gl(() -> {
                try {
                    // Only refresh when the file really changed: unchanged models reuse their cached asset
                    // and keep working even if previous instances are already in the scene.
                    com.lumina.engine.runtime.d3.Assets3D.refreshIfChanged(path);
                    if (com.lumina.engine.runtime.d3.Assets3D.model(path) == null) {
                        final String err = com.lumina.engine.runtime.d3.Assets3D.error(path);
                        Ui.ui(() -> {
                            if (shell != null) shell.hideBusy();
                            Ui.toast(c, Tr.t("s3_model_error", "The model could not be loaded")
                                    + (err == null || err.isEmpty() ? "" : ": " + err));
                        });
                        return;
                    }
                    Bridge.controls().actionAdd3D("OBJ3D", "MODEL", path);
                    com.lumina.engine.editor.LibgdxEditor ed = Bridge.editor();
                    if (ed != null && ed.get3D() != null) ed.get3D().focusSelected();
                    Ui.ui(() -> {
                        if (shell != null) shell.hideBusy();
                        Ui.toast(c, Tr.t("ui_added", "Added") + ": " + f.getName());
                    });
                } catch (Throwable t) {
                    final String err = t.getMessage();
                    Ui.ui(() -> {
                        if (shell != null) shell.hideBusy();
                        String base = Tr.t("s3_model_error", "The model could not be loaded");
                        Ui.toast(c, base + (err == null || err.isEmpty() ? "" : ": " + err));
                    });
                }
            }));
        }, "lumina-model-add").start();
    }

    /** Path as used by setImage / properties ("/x.png" relative to images). */
    private String imagePath(File f) {
        String imgs = new File(rootDir, "images").getAbsolutePath();
        String p = f.getAbsolutePath();
        return p.startsWith(imgs) ? p.substring(imgs.length()) : relative(f);
    }

    private String relative(File f) {
        String r = f.getAbsolutePath().substring(rootDir.getAbsolutePath().length());
        return r.isEmpty() ? "/" : r;
    }

    private void textEditor(Context c, File f) {
        String text;
        try (InputStream in = new FileInputStream(f)) {
            byte[] b = new byte[(int) f.length()];
            int r = in.read(b);
            text = new String(b, 0, Math.max(0, r), StandardCharsets.UTF_8);
        } catch (Exception e) {
            Ui.toast(c, e.toString());
            return;
        }
        EditText e = Ui.input(c, text, "");
        e.setSingleLine(false);
        e.setTypeface(Typeface.MONOSPACE);
        e.setTextSize(12.5f);
        e.setGravity(Gravity.TOP | Gravity.START);
        e.setHorizontallyScrolling(true);
        e.setMinLines(10);
        LinearLayout box = Ui.column(c);
        box.setPadding(Ui.dp(c, 12), Ui.dp(c, 4), Ui.dp(c, 12), 0);
        box.addView(e, new LinearLayout.LayoutParams(-1, (int) (c.getResources().getDisplayMetrics().heightPixels * 0.55f)));
        new AlertDialog.Builder(c)
                .setTitle(f.getName())
                .setView(box)
                .setPositiveButton(Tr.t("save", "Save"), (d, w) -> {
                    try (OutputStream out = new FileOutputStream(f)) {
                        out.write(e.getText().toString().getBytes(StandardCharsets.UTF_8));
                        Ui.toast(c, Tr.t("saved", "Saved"));
                    } catch (Exception ex) {
                        Ui.toast(c, ex.toString());
                    }
                })
                .setNegativeButton(Tr.t("close", "Close"), null)
                .setNeutralButton(Tr.t("copy", "Copy"), (d, w) -> Dialogs.copy(c, e.getText().toString()))
                .show();
    }

    private void info(Context c, File f) {
        new AlertDialog.Builder(c)
                .setTitle(f.getName())
                .setMessage(relative(f) + "\n" + size(f.length()) + "\n" + new SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.ENGLISH).format(new Date(f.lastModified())))
                .setPositiveButton(Tr.t("ok", "OK"), null)
                .show();
    }

    private void menu(Context c, View anchor, File f) {
        PopupMenu m = new PopupMenu(c, anchor);
        m.getMenu().add(0, 1, 0, Tr.t("open", "Open"));
        m.getMenu().add(0, 2, 1, Tr.t("rename", "Rename"));
        m.getMenu().add(0, 3, 2, Tr.t("ui_duplicate", "Duplicate"));
        m.getMenu().add(0, 4, 3, Tr.t("ui_copy_path", "Copy path"));
        if (!f.isDirectory() && FilePickerDialog.isModel(f.getName())) m.getMenu().add(0, 9, 4, Tr.t("s3_add_to_scene", "Add to scene"));
        if (!f.isDirectory()) m.getMenu().add(0, 6, 4, Tr.t("ui_share", "Share"));
        m.getMenu().add(0, 5, 5, Tr.t("delete", "Delete"));
        final String prel = prefabRel(f);
        if (!f.isDirectory() && isButtonImage(f)) m.getMenu().add(0, 8, 6, Tr.t("bm_edit", "Edit in Button Maker"));
        m.setOnMenuItemClickListener(it -> {
            switch (it.getItemId()) {
                case 8: openButtonMaker(c, f); break;
                case 9: addModelToScene(c, f); break;
                case 1: open(c, f); break;
                case 2:
                    if (prel != null && !prel.isEmpty()) {
                        renamePrefab(c, f, prel);
                        break;
                    }
                    Dialogs.input(c, Tr.t("rename", "Rename"), Tr.t("name", "Name"), f.getName(), v -> {
                        if (v.trim().isEmpty() || v.contains("/")) return Tr.t("ui_bad_char", "Not allowed");
                        if (new File(f.getParentFile(), v).exists()) return Tr.t("ui_name_used", "Name already used");
                        return null;
                    }, v -> {
                        if (!f.renameTo(new File(f.getParentFile(), v.trim()))) Ui.toast(c, Tr.t("ui_failed", "Failed"));
                        reload();
                    });
                    break;
                case 3:
                    if (prel != null && !prel.isEmpty() && !f.isDirectory()) {
                        String parentRel = prel.contains("/") ? prel.substring(0, prel.lastIndexOf('/') + 1) : "";
                        String nm = prel.substring(parentRel.length());
                        String to = parentRel + nm + "_copy";
                        int k = 2;
                        while (com.lumina.engine.prefab.PrefabStore.exists(proj(), to)) to = parentRel + nm + "_copy" + (k++);
                        final String dest = to;
                        try {
                            com.lumina.engine.prefab.PrefabStore.duplicate(proj(), prel, dest);
                        } catch (Exception e) {
                            Ui.toast(c, e.getMessage() == null ? e.toString() : e.getMessage());
                        }
                        reload();
                        break;
                    }
                    io.execute(() -> {
                        try {
                            String base = f.getName(), ext = "";
                            int dot = base.lastIndexOf('.');
                            if (dot > 0 && !f.isDirectory()) { ext = base.substring(dot); base = base.substring(0, dot); }
                            File t = new File(f.getParentFile(), base + "_copy" + ext);
                            int i = 2;
                            while (t.exists()) t = new File(f.getParentFile(), base + "_copy" + (i++) + ext);
                            copy(f, t);
                        } catch (Exception e) {
                            Ui.toast(c, e.toString());
                        }
                        Ui.ui(this::reload);
                    });
                    break;
                case 4: Dialogs.copy(c, FilePickerDialog.isImage(f.getName()) ? imagePath(f) : relative(f)); break;
                case 5:
                    if (prel != null && !prel.isEmpty()) {
                        deletePrefab(c, f, prel);
                        break;
                    }
                    Dialogs.confirm(c, Tr.t("delete", "Delete"), f.getName() + "\n" + Tr.t("areYouSure", "Are you sure?"), Tr.t("delete", "Delete"), () -> {
                        deleteRec(f);
                        reload();
                    });
                    break;
                case 6:
                    try {
                        Uri uri = FileProvider.getUriForFile(c, c.getPackageName() + ".fileprovider", f);
                        Intent s = new Intent(Intent.ACTION_SEND).setType("*/*").putExtra(Intent.EXTRA_STREAM, uri).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
                        c.startActivity(Intent.createChooser(s, f.getName()));
                    } catch (Exception e) {
                        Ui.toast(c, e.toString());
                    }
                    break;
            }
            return true;
        });
        m.show();
    }

    /** An image made by the Button Maker (its settings are stored inside the PNG) that is not a generated _pressed twin. */
    private static boolean isButtonImage(File f) {
        String n = f.getName().toLowerCase(Locale.ROOT);
        if (!n.endsWith(".png") || n.endsWith("_pressed.9.png") || n.endsWith("_pressed.png")) return false;
        return com.lumina.engine.buttons.ButtonStore.loadSpec(f) != null;
    }

    /** Opens the Button Maker (new button, or editing the settings stored in {@code existing}). */
    private void openButtonMaker(Context c, File existing) {
        if (rootDir == null) return;
        File images = new File(rootDir, "images");
        images.mkdirs();
        com.lumina.engine.buttons.ButtonSpec spec = null;
        String name = null;
        if (existing != null) {
            spec = com.lumina.engine.buttons.ButtonStore.loadSpec(existing);
            name = existing.getName().replaceAll("\\.9\\.png$|\\.png$", "");
        }
        shell.panels.show(new ButtonMakerPanel(shell, images, spec, name, null));
    }

    /** "folder/name" of a .ui file anywhere under the project's UI folder, or null when the file is not inside it. */
    private String uiName(File f) {
        String root = new File(rootDir, "UI").getAbsolutePath() + File.separator;
        String p = f.getAbsolutePath();
        if (!p.startsWith(root) || !p.toLowerCase(Locale.ROOT).endsWith(".ui")) return null;
        return p.substring(root.length(), p.length() - 3).replace(File.separatorChar, '/');
    }

    /** Asks for a name (and a folder) and opens the UI Maker on a new {@code UI/<folder>/<name>.ui}. */
    private void newUi(Context c) {
        com.lumina.engine.ui.uimaker.UiFolders.newUiDialog(c, rootDir.getAbsolutePath(), Tr.t("ui_new_title", "New UI"), "", "",
                full -> com.lumina.engine.ui.UiMakerLauncher.open(shell.activity(), rootDir.getAbsolutePath(), full, this::reload));
    }

    private void createMenu(Context c, View anchor) {
        PopupMenu m = new PopupMenu(c, anchor);
        m.getMenu().add(0, 1, 0, Tr.t("folder", "Folder"));
        m.getMenu().add(0, 2, 1, Tr.t("file", "File"));
        m.getMenu().add(0, 3, 2, Tr.t("ui_animation", "Animation (in anims)"));
        m.getMenu().add(0, 4, 3, Tr.t("bitmapFont", "Bitmap font"));
        m.getMenu().add(0, 5, 4, Tr.t("prefab_new", "New prefab"));
        m.getMenu().add(0, 7, 5, Tr.t("bm_menu", "Button Maker"));
        m.getMenu().add(0, 8, 6, Tr.t("icn_title", "Icons"));
        m.getMenu().add(0, 9, 7, Tr.t("uim_new", "New UI (UI Maker)"));
        m.getMenu().add(0, 10, 8, "Nuevo archivo C++");
        m.getMenu().add(0, 11, 9, "Nuevo encabezado C++");
        m.getMenu().add(0, 12, 10, "Nuevo script C#");
        m.getMenu().add(0, 31, 90, Tr.t("bhv_new", "New behavior"));
        m.getMenu().add(0, 32, 91, Tr.t("bhv_import", "Import behavior (.lmb)"));
        m.getMenu().add(0, 33, 89, Tr.t("pbh_title", "Project behaviors"));
        m.setOnMenuItemClickListener(it -> {
            int id = it.getItemId();
            if (id == 33) {
                if (projectPath != null)
                    com.lumina.engine.ui.behaviors.ProjectBehaviorsDialog.show(c, projectPath, path -> shell.host().openJava(path), this::reload);
                return true;
            }
            if (id == 31 || id == 32) {
                if (projectPath == null) return true;
                if (id == 31) com.lumina.engine.ui.behaviors.BehaviorShare.create(shell, projectPath, this::reload);
                else com.lumina.engine.ui.behaviors.BehaviorShare.importPicker(shell, projectPath, this::reload);
                return true;
            }
            if (id == 9) {
                newUi(c);
                return true;
            }
            if (id == 8) {
                if (projectPath != null)
                    com.lumina.engine.ui.IconBrowser.show(shell.activity(), new File(projectPath), false, (useAs, f) -> reload());
                return true;
            }
            if (id == 5) {
                createPrefab(c);
                return true;
            }
            if (id == 7) {
                openButtonMaker(c, null);
                return true;
            }
            if (id == 4) {
                shell.panels.hide();
                File d = dir;
                Bridge.gl(() -> Bridge.app().getFileBrowser().openFontEditor(Gdx.files.absolute(d.getAbsolutePath()), null));
                return true;
            }
            File target = id == 3 ? new File(rootDir, "anims") : (id == 10 || id == 11 ? new File(rootDir, "cpp") : dir);
            String defaultName = id == 10 ? "main.cpp" : (id == 11 ? "main.h" : (id == 12 ? "Player.cs" : (id == 1 ? "folder" : (id == 3 ? "walk" : "file.txt"))));
            Dialogs.input(c, it.getTitle().toString(), Tr.t("name", "Name"), defaultName, v -> {
                if (v.trim().isEmpty() || v.contains("/")) return Tr.t("ui_bad_char", "Not allowed");
                String candidate = v.trim();
                if (id == 12 && !candidate.toLowerCase(Locale.ROOT).endsWith(".cs")) candidate += ".cs";
                if (new File(target, candidate).exists()) return Tr.t("ui_name_used", "Name already used");
                return null;
            }, v -> {
                String name = v.trim();
                if (id == 12 && !name.toLowerCase(Locale.ROOT).endsWith(".cs")) name += ".cs";
                File f = new File(target, name);
                try {
                    if (id == 1) f.mkdirs();
                    else {
                        target.mkdirs();
                        String starter = id == 10 ? "#include \"lumina_game.h\"\n\nvoid update() {\n    // Escribe aquí la lógica de tu juego\n}\n" : (id == 11 ? "#pragma once\n\n// Declaraciones del juego\n" : (id == 12 ? "using System;\n\npublic class Player\n{\n    void Start()\n    {\n    }\n\n    void Update()\n    {\n    }\n}\n" : (id == 3 ? "[]" : "")));
                        try (OutputStream o = new FileOutputStream(f)) { o.write(starter.getBytes(StandardCharsets.UTF_8)); }
                    }
                } catch (Exception e) {
                    Ui.toast(c, e.toString());
                }
                if (id == 3 || id == 10 || id == 11 || id == 12) {
                    dir = target;
                    open(c, f);
                }
                reload();
            });
            return true;
        });
        m.show();
    }

    public static void copy(File from, File to) throws Exception {
        if (from.isDirectory()) {
            to.mkdirs();
            File[] l = from.listFiles();
            if (l != null) for (File f : l) copy(f, new File(to, f.getName()));
            return;
        }
        try (InputStream in = new FileInputStream(from); OutputStream out = new FileOutputStream(to)) {
            byte[] b = new byte[16384];
            int r;
            while ((r = in.read(b)) != -1) out.write(b, 0, r);
        }
    }

    static void deleteRec(File f) {
        File[] l = f.listFiles();
        if (l != null) for (File s : l) deleteRec(s);
        f.delete();
    }

    static String size(long b) {
        if (b < 1024) return b + " B";
        if (b < 1024 * 1024) return String.format(Locale.ENGLISH, "%.1f KB", b / 1024f);
        return String.format(Locale.ENGLISH, "%.1f MB", b / 1048576f);
    }

    // ------------------------------------------------------------ adapter

    private class Adapter extends RecyclerView.Adapter<RecyclerView.ViewHolder> {
        @Override public int getItemViewType(int p) { return gridMode ? 1 : 0; }

        @NonNull
        @Override
        public RecyclerView.ViewHolder onCreateViewHolder(@NonNull ViewGroup p, int type) {
            Context c = p.getContext();
            LinearLayout cell = type == 1 ? Ui.column(c) : Ui.row(c);
            cell.setGravity(type == 1 ? Gravity.CENTER_HORIZONTAL : Gravity.CENTER_VERTICAL);
            cell.setPadding(Ui.dp(c, 4), Ui.dp(c, 5), Ui.dp(c, 4), Ui.dp(c, 5));
            cell.setBackground(Ui.ripple(0, Ui.dp(c, 8)));
            ImageView iv = new ImageView(c);
            iv.setScaleType(ImageView.ScaleType.FIT_CENTER);
            int s = Ui.dp(c, type == 1 ? 44 : 26);
            cell.addView(iv, new LinearLayout.LayoutParams(s, s));
            LinearLayout texts = Ui.column(c);
            TextView name = Ui.text(c, "", type == 1 ? 10.5f : 12.5f, Ui.TEXT);
            name.setMaxLines(2);
            name.setGravity(type == 1 ? Gravity.CENTER : Gravity.START);
            TextView sub = Ui.text(c, "", 10, Ui.TEXT_3);
            texts.addView(name);
            if (type == 0) texts.addView(sub);
            texts.setPadding(type == 1 ? 0 : Ui.dp(c, 7), type == 1 ? Ui.dp(c, 3) : 0, 0, 0);
            cell.addView(texts, type == 1 ? new LinearLayout.LayoutParams(-1, -2) : Ui.weight(1));
            ImageView grip = Ui.smallIcon(c, R.drawable.ic_lumina_drag, Ui.TEXT_3, 16);
            grip.setPadding(Ui.dp(c, 4), Ui.dp(c, 2), Ui.dp(c, 4), Ui.dp(c, 2));
            grip.setContentDescription(Tr.t("ui_drag_asset", "Drag to the viewport"));
            cell.addView(grip, new LinearLayout.LayoutParams(Ui.dp(c, 24), Ui.dp(c, 22)));
            cell.setLayoutParams(new RecyclerView.LayoutParams(-1, -2));
            return new RecyclerView.ViewHolder(cell) {};
        }

        @Override
        public void onBindViewHolder(@NonNull RecyclerView.ViewHolder h, int pos) {
            File f = items.get(pos);
            Context c = h.itemView.getContext();
            LinearLayout cell = (LinearLayout) h.itemView;
            ImageView iv = (ImageView) cell.getChildAt(0);
            LinearLayout texts = (LinearLayout) cell.getChildAt(1);
            ((TextView) texts.getChildAt(0)).setText(f.getName());
            com.lumina.engine.ui.tutorial.Tut.tag(cell, "file:" + f.getName());
            if (texts.getChildCount() > 1) {
                String sub = f.isDirectory() ? "" : size(f.length());
                if (!search.getText().toString().isEmpty()) sub = relative(f.getParentFile()) + (sub.isEmpty() ? "" : " · " + sub);
                ((TextView) texts.getChildAt(1)).setText(sub);
            }
            iv.setTag(null);
            iv.setImageResource(fileIcon(f));
            iv.setImageTintList(ColorStateList.valueOf(fileColor(f)));
            if (!f.isDirectory() && FilePickerDialog.isImage(f.getName())) FilePickerDialog.thumb(iv, f, Ui.dp(c, 64));
            else if (!f.isDirectory() && FilePickerDialog.isModel(f.getName())) modelThumbCached(iv, f, Ui.dp(c, 64));
            ImageView grip = (ImageView) cell.getChildAt(2);
            boolean canDrag = !f.isDirectory() && (FilePickerDialog.isModel(f.getName()) || FilePickerDialog.isImage(f.getName()) || prefabRel(f) != null);
            grip.setVisibility(canDrag ? View.VISIBLE : View.GONE);
            grip.setOnLongClickListener(canDrag ? v -> { startAssetDrag(grip, f); return true; } : null);
            grip.setOnClickListener(canDrag ? v -> menu(c, grip, f) : null);
            cell.setOnClickListener(v -> open(c, f));
            cell.setOnLongClickListener(v -> { menu(c, v, f); return true; });
        }

        @Override public int getItemCount() { return items.size(); }
    }
}
