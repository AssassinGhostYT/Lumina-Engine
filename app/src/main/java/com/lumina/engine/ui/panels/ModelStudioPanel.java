package com.lumina.engine.ui.panels;
import android.content.Context;
import android.content.res.ColorStateList;
import android.graphics.Bitmap;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.RippleDrawable;
import android.text.Editable;
import android.text.TextUtils;
import android.text.TextWatcher;
import android.util.LruCache;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.EditText;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.appcompat.app.AlertDialog;
import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.RecyclerView;

import com.lumina.engine.R;
import com.lumina.engine.ui.Bridge;
import com.lumina.engine.ui.Dialogs;
import com.lumina.engine.ui.EditorShell;
import com.lumina.engine.ui.IconMenu;
import com.lumina.engine.ui.ModelPreviewGl;
import com.lumina.engine.ui.PanelHost;
import com.lumina.engine.ui.Tr;
import com.lumina.engine.ui.Ui;
import com.lumina.engine.ui.modeling.ModelingStudioActivity;

import java.io.File;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.Locale;
import java.util.Set;

/** Model Studio: browse the project models, preview them and add them to the current 3D scene. */
public class ModelStudioPanel implements PanelHost.Panel {
    private final EditorShell shell;
    private View root;
    private RecyclerView list;
    private TextView empty;
    private LinearLayout fullBtn;
    private ImageView fullIcon;
    private TextView fullLabel;
    private AlertDialog createDlg;
    private String projectPath = "";
    private File modelsDir;
    private boolean pending;
    private final ArrayList<File> all = new ArrayList<>();
    private final ArrayList<File> shown = new ArrayList<>();
    private final Adapter adapter = new Adapter();
    private static final LruCache<String, Bitmap> THUMBS = new LruCache<String, Bitmap>(8 * 1024 * 1024) {
        @Override protected int sizeOf(String key, Bitmap value) { return value.getByteCount(); }
    };
    private static final Set<String> LOADING = new HashSet<>();
    /** Above this size the list keeps the cube icon: opening Model Studio must stay instant with heavy files. */
    private static final long AUTO_THUMB_MAX_BYTES = 2L * 1024 * 1024;
    private final java.util.ArrayDeque<ThumbJob> thumbQueue = new java.util.ArrayDeque<>();
    private boolean thumbRunning;

    private static final class ThumbJob {
        final ImageView view;
        final File file;
        final int px;
        final String key;
        ThumbJob(ImageView view, File file, int px, String key) {
            this.view = view;
            this.file = file;
            this.px = px;
            this.key = key;
        }
    }

    public ModelStudioPanel(EditorShell shell) {
        this.shell = shell;
    }

    @Override public String title() { return Tr.t("ui_model_studio", "Model Studio"); }
    @Override public int icon() { return R.drawable.ic_lumina_view3d; }

    private ImageView toolButton(Context c, int icon, String tooltip) {
        ImageView b = Ui.iconButton(c, icon, tooltip, null);
        int size = Ui.dp(c, 28);
        b.setLayoutParams(new LinearLayout.LayoutParams(size, size));
        int pad = Ui.dp(c, 5);
        b.setPadding(pad, pad, pad, pad);
        return b;
    }

    /** Small labelled chip used by the studio tools bar. */
    private LinearLayout toolChip(Context c, int icon, String label, Runnable onTap) {
        LinearLayout chip = Ui.row(c);
        chip.setGravity(Gravity.CENTER_VERTICAL);
        chip.setPadding(Ui.dp(c, 8), Ui.dp(c, 5), Ui.dp(c, 10), Ui.dp(c, 5));
        chip.setBackground(Ui.ripple(Ui.SURFACE_2, Ui.dp(c, 14)));
        chip.addView(Ui.smallIcon(c, icon, Ui.ACCENT, 14));
        TextView t = Ui.text(c, label, 11.5f, Ui.TEXT_2);
        t.setPadding(Ui.dp(c, 5), 0, 0, 0);
        t.setMaxLines(1);
        chip.addView(t);
        chip.setOnClickListener(v -> onTap.run());
        chip.setLayoutParams(Ui.margins(new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT), c, 0, 0, 6, 0));
        return chip;
    }

    /** Opens another editor tool; if the studio is the full screen sheet, that tool opens the same way. */
    private void openTool(PanelHost.Panel p) {
        if (p == null) return;
        shell.showPanel(p);
    }

    /** True when the studio is the floating sheet (not the side dock). */
    private boolean inSheet() {
        return shell.panels.current() == this;
    }

    private boolean isFullScreen() {
        return inSheet() && shell.panels.isExpanded();
    }

    /**
     * The studio is a dock tab, and docks cannot cover the screen. This moves it to the floating sheet maximized;
     * a second tap puts it back in its dock at the normal size.
     */
    private void toggleFullScreen() {
        if (isFullScreen()) {
            shell.panels.hide();
            shell.showPanel(this);
        } else {
            shell.panels.show(this);
            shell.panels.setExpanded(true);
        }
        refreshFullButton();
    }

    private void refreshFullButton() {
        if (fullBtn == null || fullLabel == null) return;
        boolean full = isFullScreen();
        fullLabel.setText(Tr.t(full ? "ui_studio_restore" : "ui_studio_full", full ? "Restore" : "Full"));
        fullBtn.setContentDescription(Tr.t("ui_studio_fullscreen", "Full screen"));
        if (fullIcon != null)
            fullIcon.setImageResource(full ? R.drawable.ic_lumina_expand_less : R.drawable.ic_lumina_fit);
    }

    /** Shapes, models and import: the studio creation tools. */
    private void createDialog(Context c) {
        LinearLayout col = Ui.column(c);
        col.setPadding(Ui.dp(c, 14), Ui.dp(c, 6), Ui.dp(c, 14), 0);
        TextView hint = Ui.text(c, Tr.t("ui_studio_create_hint",
                "Pick a shape to add it to the 3D scene. Set its size, texture and animation in the Inspector."), 12, Ui.TEXT_3);
        hint.setPadding(0, 0, 0, Ui.dp(c, 8));
        col.addView(hint);

        android.widget.GridLayout grid = new android.widget.GridLayout(c);
        grid.setColumnCount(2);
        for (String[] s : AddItemPanel.SHAPES_3D) {
            LinearLayout card = shapeCard(c, s);
            android.widget.GridLayout.LayoutParams lp = new android.widget.GridLayout.LayoutParams(
                    android.widget.GridLayout.spec(android.widget.GridLayout.UNDEFINED),
                    android.widget.GridLayout.spec(android.widget.GridLayout.UNDEFINED, 1f));
            lp.width = 0;
            lp.setMargins(Ui.dp(c, 3), Ui.dp(c, 3), Ui.dp(c, 3), Ui.dp(c, 3));
            grid.addView(card, lp);
        }
        col.addView(grid, Ui.matchWrap());

        LinearLayout imp = Ui.button(c, R.drawable.ic_lumina_upload,
                Tr.t("ui_model_import", "Import model"), true, v -> {
                    closeCreate();
                    importModels();
                });
        col.addView(imp, Ui.margins(new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, Ui.dp(c, 42)), c, 3, 8, 3, 4));
        LinearLayout model = Ui.button(c, R.drawable.ic_lumina_view3d,
                Tr.t("ui_studio_custom_model", "Custom model (from Add element)"), false, v -> {
                    closeCreate();
                    openTool(shell.addItem);
                });
        col.addView(model, Ui.margins(new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, Ui.dp(c, 42)), c, 3, 4, 3, 10));

        android.widget.ScrollView scroll = new android.widget.ScrollView(c);
        scroll.addView(col);
        AlertDialog d = new AlertDialog.Builder(c)
                .setTitle(Tr.t("ui_studio_create", "Create"))
                .setView(scroll)
                .setNegativeButton(Tr.t("close", "Close"), null)
                .create();
        createDlg = d;
        d.setOnDismissListener(x -> { if (createDlg == d) createDlg = null; });
        d.show();
    }

    /** Closes the Create sheet before running an action that changes the screen. */
    private void closeCreate() {
        if (createDlg == null) return;
        AlertDialog d = createDlg;
        createDlg = null;
        d.dismiss();
    }

    private LinearLayout shapeCard(Context c, String[] s) {
        LinearLayout card = Ui.row(c);
        card.setGravity(Gravity.CENTER_VERTICAL);
        card.setPadding(Ui.dp(c, 9), Ui.dp(c, 8), Ui.dp(c, 8), Ui.dp(c, 8));
        card.setBackground(Ui.ripple(Ui.SURFACE_2, Ui.dp(c, 10)));
        card.addView(Ui.smallIcon(c, ElementsPanel.typeIcon(s[2]), ElementsPanel.typeColor(s[2]), 22));
        TextView t = Ui.text(c, Tr.t(s[0], s[1]), 12.5f, Ui.TEXT);
        t.setMaxLines(2);
        t.setPadding(Ui.dp(c, 8), 0, 0, 0);
        card.addView(t, Ui.weight(1));
        card.setOnClickListener(v -> addShape(c, s[5], s[6], Tr.t(s[0], s[1])));
        return card;
    }

    private void addShape(Context c, String kind, String preset, String label) {
        closeCreate();
        if (inSheet()) shell.panels.hide(); // reveal the viewport where the new shape appears
        Bridge.gl(() -> Bridge.controls().actionAdd3D(kind, preset));
        Ui.toast(c, Tr.t("ui_added", "Added") + ": " + label);
    }

    @Override
    public View view(Context c) {
        if (root != null) return root;
        LinearLayout col = Ui.column(c);
        col.setPadding(Ui.dp(c, 6), Ui.dp(c, 4), Ui.dp(c, 6), 0);

        LinearLayout head = Ui.row(c);
        TextView title = Ui.text(c, Tr.t("ui_model_studio", "Model Studio").toUpperCase(Locale.ROOT), 10, Ui.ACCENT);
        title.setTypeface(Typeface.DEFAULT_BOLD);
        title.setLetterSpacing(0.06f);
        head.addView(title, Ui.weight(1));

        // Header actions: refresh + import (the dock header already collapses the whole panel).
        ImageView refreshBtn = Ui.iconButton(c, R.drawable.ic_lumina_refresh,
                Tr.t("ui_model_refresh", "Refresh"), v -> refresh());
        refreshBtn.setLayoutParams(new LinearLayout.LayoutParams(Ui.dp(c, 28), Ui.dp(c, 28)));
        refreshBtn.setPadding(Ui.dp(c, 5), Ui.dp(c, 5), Ui.dp(c, 5), Ui.dp(c, 5));
        head.addView(refreshBtn);
        ImageView importBtn = Ui.iconButton(c, R.drawable.ic_lumina_upload,
                Tr.t("ui_model_import", "Import model"), v -> importModels());
        importBtn.setLayoutParams(new LinearLayout.LayoutParams(Ui.dp(c, 28), Ui.dp(c, 28)));
        importBtn.setPadding(Ui.dp(c, 5), Ui.dp(c, 5), Ui.dp(c, 5), Ui.dp(c, 5));
        importBtn.setImageTintList(android.content.res.ColorStateList.valueOf(Ui.ACCENT));
        head.addView(importBtn);
        // Full screen / restore: the studio normally lives in a side dock, so it needs its own maximize button.
        fullBtn = Ui.row(c);
        fullBtn.setGravity(Gravity.CENTER_VERTICAL);
        fullBtn.setPadding(Ui.dp(c, 6), Ui.dp(c, 3), Ui.dp(c, 7), Ui.dp(c, 3));
        fullBtn.setBackground(Ui.ripple(Ui.SURFACE_2, Ui.dp(c, 14)));
        fullBtn.setContentDescription(Tr.t("ui_studio_fullscreen", "Full screen"));
        fullBtn.addView(Ui.smallIcon(c, R.drawable.ic_lumina_fit, Ui.ACCENT, 14));
        fullIcon = (ImageView) fullBtn.getChildAt(0);
        fullLabel = Ui.text(c, "", 11, Ui.TEXT);
        fullLabel.setPadding(Ui.dp(c, 4), 0, 0, 0);
        fullLabel.setMaxLines(1);
        fullBtn.addView(fullLabel);
        fullBtn.setOnClickListener(v -> toggleFullScreen());
        head.addView(fullBtn, Ui.margins(new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT), c, 4, 0, 0, 0));
        col.addView(head, Ui.matchWrap());

        // Studio tools: one tap to the animation, timeline, textures, sound and creation tools.
        android.widget.HorizontalScrollView toolsScroll = new android.widget.HorizontalScrollView(c);
        toolsScroll.setHorizontalScrollBarEnabled(false);
        LinearLayout tools = Ui.row(c);
        tools.setPadding(0, Ui.dp(c, 4), 0, Ui.dp(c, 2));
        tools.addView(toolChip(c, R.drawable.ic_lumina_animation, Tr.t("ui_studio_animate", "Animate"),
                () -> openTool(shell.animation)));
        tools.addView(toolChip(c, R.drawable.ic_lumina_history, Tr.t("ui_studio_timeline", "Timeline"),
                () -> openTool(shell.timeline)));
        tools.addView(toolChip(c, R.drawable.ic_lumina_palette, Tr.t("ui_studio_textures", "Textures"),
                () -> openTool(shell.properties)));
        tools.addView(toolChip(c, R.drawable.ic_lumina_sound, Tr.t("ui_studio_sounds", "Sounds"), () -> {
            shell.files.openFolder("sounds");
            openTool(shell.files);
        }));
        tools.addView(toolChip(c, R.drawable.ic_lumina_add, Tr.t("ui_studio_create", "Create"), () -> createDialog(c)));
        tools.addView(toolChip(c, R.drawable.ic_lumina_folder, Tr.t("ui_studio_files", "Files"), () -> {
            shell.files.openFolder("models");
            openTool(shell.files);
        }));
        toolsScroll.addView(tools);
        col.addView(toolsScroll, Ui.matchWrap());

        // Opens the full-screen modeling studio: empty scene, grid, camera and Add menu.
        LinearLayout studioCard = Ui.row(c);
        studioCard.setPadding(Ui.dp(c, 10), Ui.dp(c, 9), Ui.dp(c, 8), Ui.dp(c, 9));
        GradientDrawable studioBg = Ui.rounded(0xFF202D3E, Ui.dp(c, 11), Ui.ACCENT_DARK, Math.max(1, Ui.dp(c, 0.8f)));
        studioCard.setBackground(new RippleDrawable(ColorStateList.valueOf(0x33FFFFFF), studioBg, null));
        studioCard.setClickable(true);
        studioCard.addView(Ui.smallIcon(c, R.drawable.ic_lumina_view3d, Ui.ACCENT, 24));
        LinearLayout studioTexts = Ui.column(c);
        studioTexts.setPadding(Ui.dp(c, 10), 0, Ui.dp(c, 8), 0);
        TextView studioTitle = Ui.text(c, Tr.t("ui_model_new_studio", "Nuevo modelo 3D"), 13, Ui.TEXT);
        studioTitle.setTypeface(Typeface.DEFAULT_BOLD);
        studioTitle.setSingleLine(true);
        studioTexts.addView(studioTitle);
        TextView studioHint = Ui.text(c, Tr.t("ui_model_new_studio_hint",
                "Abre el estudio de modelado con una escena vacía"), 11, Ui.TEXT_3);
        studioHint.setSingleLine(true);
        studioHint.setEllipsize(TextUtils.TruncateAt.END);
        studioTexts.addView(studioHint);
        studioCard.addView(studioTexts, Ui.weight(1));
        studioCard.addView(Ui.smallIcon(c, R.drawable.ic_lumina_chevron_right, Ui.TEXT_2, 18));
        studioCard.setOnClickListener(v -> {
            String path = shell.projectPath();
            if (path == null || path.isEmpty()) path = projectPath;
            ModelingStudioActivity.open(shell.activity(), path);
        });
        col.addView(studioCard, Ui.margins(Ui.matchWrap(), c, 0, 6, 0, 4));

        empty = Ui.text(c, Tr.t("ui_models_empty",
                "No 3D models yet. Tap the upload arrow to import .glb, .gltf, .fbx, .obj, .pskx..."), 12, Ui.TEXT_3);
        empty.setGravity(Gravity.CENTER);
        empty.setPadding(Ui.dp(c, 12), Ui.dp(c, 24), Ui.dp(c, 12), 0);
        empty.setOnClickListener(v -> importModels());
        col.addView(empty, Ui.matchWrap());

        list = new RecyclerView(c);
        list.setLayoutManager(new LinearLayoutManager(c));
        list.setAdapter(adapter);
        list.setItemAnimator(null);
        col.addView(list, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1));
        root = col;
        shell.panels.setOnExpandedChanged(this::refreshFullButton);
        refreshFullButton();
        return root;
    }

    @Override public void onShown() { refreshFullButton(); refresh(); }

    public void onEditorChanged() {
        if (shell.isPanelShowing(this)) refresh();
    }

    public void refresh() {
        if (!Bridge.ready() || pending) return;
        pending = true;
        Bridge.query(() -> Bridge.editor().getProject().getPath(), p -> {
            pending = false;
            projectPath = p == null ? "" : p;
            modelsDir = projectPath.isEmpty() ? null : new File(projectPath, "models");
            all.clear();
            collect(modelsDir, all, 0);
            Collections.sort(all, (a, b) -> a.getName().compareToIgnoreCase(b.getName()));
            filter();
        });
    }

    private void collect(File dir, ArrayList<File> out, int depth) {
        if (dir == null || depth > 5 || out.size() > 300) return;
        File[] files = dir.listFiles();
        if (files == null) return;
        for (File f : files) {
            if (f.isDirectory()) collect(f, out, depth + 1);
            else if (com.lumina.engine.runtime.d3.ModelFormats.isModel(f.getName()) && !isIntermediate(f)) out.add(f);
        }
    }

    /**
     * One model, one row. The internal {@code *.assimp.glb} fallback is never listed, and a {@code .glb} generated
     * from a raw source next to it ({@code foo.obj} / {@code foo.pskx} -> {@code foo.glb}) is hidden so the list shows
     * the format that was actually imported. Preview and "Add to scene" convert it on demand.
     */
    private static boolean isIntermediate(File f) {
        String name = f.getName();
        String lower = name.toLowerCase(Locale.ROOT);
        if (lower.endsWith(".assimp.glb")) return true;
        if (!lower.endsWith(".glb")) return false;
        int dot = name.lastIndexOf('.');
        if (dot <= 0) return false;
        String base = name.substring(0, dot);
        File dir = f.getParentFile();
        File[] siblings = dir == null ? null : dir.listFiles();
        if (siblings == null) return false;
        for (File s : siblings) {
            if (s == null || !com.lumina.engine.runtime.d3.ModelFormats.isRaw(s.getName())) continue;
            String sn = s.getName();
            int sd = sn.lastIndexOf('.');
            if (sd > 0 && sn.substring(0, sd).equalsIgnoreCase(base)) return true;
        }
        return false;
    }

    private void filter() {
        if (list == null) return;
        // Since search bar is removed, show all models
        shown.clear();
        for (File f : all) shown.add(f);
        adapter.notifyDataSetChanged();
        if (empty != null) empty.setVisibility(shown.isEmpty() ? View.VISIBLE : View.GONE);
    }

    private String modelPath(File f) {
        if (modelsDir == null) return loadable(f).getAbsolutePath();
        File loadable = loadable(f);
        String base = modelsDir.getAbsolutePath();
        String path = loadable.getAbsolutePath();
        if (path.startsWith(base + File.separator))
            return "/" + path.substring(base.length() + 1).replace(File.separatorChar, '/');
        return "/" + loadable.getName();
    }

    /**
     * The file the engine loads: for an imported raw model (.obj, .pskx, .fbx...) that is the converted .glb next to
     * it, so preview and "Add to scene" share one cache entry. The list still shows the imported name.
     */
    private static File loadable(File f) {
        if (f == null || !com.lumina.engine.runtime.d3.ModelFormats.isRaw(f.getName())) return f;
        String name = f.getName();
        int dot = name.lastIndexOf('.');
        if (dot <= 0) return f;
        File glb = new File(f.getParentFile(), name.substring(0, dot) + ".glb");
        return glb.isFile() && glb.length() > 0 ? glb : f;
    }

    private String relative(File f) {
        if (modelsDir == null) return f.getAbsolutePath();
        String base = modelsDir.getAbsolutePath();
        String path = f.getAbsolutePath();
        return path.startsWith(base) ? path.substring(base.length()) : path;
    }

    private static String size(long bytes) {
        if (bytes < 1024) return bytes + " B";
        if (bytes < 1024 * 1024) return String.format(Locale.US, "%.1f KB", bytes / 1024f);
        return String.format(Locale.US, "%.1f MB", bytes / (1024f * 1024f));
    }

    private void importModels() {
        if (modelsDir == null) {
            Ui.toast(shell.activity(), Tr.t("ui_editor_not_ready", "The editor is not ready yet"));
            return;
        }
        modelsDir.mkdirs();
        shell.host().importFiles(modelsDir.getAbsolutePath(), () -> new Thread(() -> {
            try {
                if (com.lumina.engine.runtime.d3.ModelImporter.hasPending(modelsDir))
                    com.lumina.engine.runtime.d3.ModelImporter.prepareAll(modelsDir);
            } catch (Throwable ignored) {
            }
            Ui.ui(this::refresh);
        }, "lumina-model-studio-import").start());
    }

    private void addToScene(Context c, File f) {
        shell.files.addModelToScene(c, f);
    }

    /**
     * Removes a model and the files generated from it, so deleting {@code foo.pskx} does not leave {@code foo.glb}
     * behind (which would be listed as a second model).
     */
    private static void deleteModel(File f) {
        if (f == null) return;
        String name = f.getName();
        int dot = name.lastIndexOf('.');
        String base = dot > 0 ? name.substring(0, dot) : name;
        File dir = f.getParentFile();
        f.delete();
        // Forget cached thumbnails of the deleted file (key = absolutePath@lastModified:size).
        String thumbPrefix = f.getAbsolutePath() + "@";
        for (String k : new HashSet<>(THUMBS.snapshot().keySet()))
            if (k.startsWith(thumbPrefix)) THUMBS.remove(k);
        new File(dir, name + ".texture").delete();
        if (com.lumina.engine.runtime.d3.ModelFormats.isRaw(name)) {
            // Converted output + the .obj bridge used by the .pskx / .psk importer.
            new File(dir, base + ".glb").delete();
            new File(dir, base + ".glb.opt").delete();
            new File(dir, base + ".assimp.glb").delete();
            new File(dir, base + ".assimp.glb.opt").delete();
            new File(dir, base + ".glb.texture").delete();
            if (com.lumina.engine.runtime.d3.ModelFormats.isPskx(name)) new File(dir, base + ".obj").delete();
        } else if (com.lumina.engine.runtime.d3.ModelFormats.isGltf(name)) {
            // Optimized / fallback copies generated for heavy GLB / GLTF.
            new File(dir, base + ".assimp.glb").delete();
            new File(dir, base + ".assimp.glb.opt").delete();
        }
    }

    private void menu(Context c, View anchor, File f) {
        IconMenu m = new IconMenu(c);
        m.add(R.drawable.ic_lumina_add, 0xFF66BB6A, Tr.t("ui_model_add", "Add to scene"), () -> addToScene(c, f));
        m.add(R.drawable.ic_lumina_view3d, Ui.ACCENT, Tr.t("ui_model_preview", "Preview"), () -> preview(c, f));
        m.add(R.drawable.ic_lumina_copy, Tr.t("ui_model_copy_path", "Copy model path"), () -> Dialogs.copy(c, modelPath(f)));
        m.divider();
        m.add(R.drawable.ic_lumina_folder, Tr.t("ui_model_open_folder", "Open models folder"), () -> {
            shell.files.openFolder("models");
            shell.showPanel(shell.files);
        });
        m.add(R.drawable.ic_lumina_refresh, Tr.t("ui_model_refresh", "Refresh models"), this::refresh);
        m.show(anchor);
    }

    private void preview(Context c, File f) {
        LinearLayout col = Ui.column(c);
        col.setPadding(Ui.dp(c, 16), Ui.dp(c, 8), Ui.dp(c, 16), 0);
        ImageView iv = new ImageView(c);
        iv.setScaleType(ImageView.ScaleType.CENTER_INSIDE);
        iv.setBackground(Ui.rounded(0xFF101214, Ui.dp(c, 8)));
        iv.setImageResource(R.drawable.ic_lumina_cube);
        iv.setImageTintList(android.content.res.ColorStateList.valueOf(0xFF42A5F5));
        int px = Math.min(Ui.dp(c, 300), c.getResources().getDisplayMetrics().widthPixels - Ui.dp(c, 64));
        col.addView(iv, new LinearLayout.LayoutParams(-1, px));
        TextView info = Ui.text(c, Tr.t("s3_model", "3D model") + " · " + size(f.length()) + "\n" + relative(f), 12.5f, Ui.TEXT_2);
        info.setPadding(0, Ui.dp(c, 8), 0, 0);
        col.addView(info);
        TextView status = Ui.text(c, "", 12f, 0xFFFF6B6B);
        status.setPadding(0, Ui.dp(c, 8), 0, 0);
        status.setVisibility(View.GONE);
        col.addView(status);
        final java.util.concurrent.atomic.AtomicBoolean open = new java.util.concurrent.atomic.AtomicBoolean(true);
        AlertDialog d = new AlertDialog.Builder(c)
                .setTitle(f.getName())
                .setView(col)
                .setPositiveButton(Tr.t("s3_add_to_scene", "Add to scene"), (x, w) -> addToScene(c, f))
                .setNeutralButton(Tr.t("ui_more", "More"), (x, w) -> menu(c, list, f))
                .setNegativeButton(Tr.t("close", "Close"), null)
                .create();
        d.setOnDismissListener(di -> open.set(false));
        d.show();
        explicitThumb(iv, f, Math.max(Ui.dp(c, 128), px), open, error -> {
            if (!open.get()) return;
            status.setVisibility(View.VISIBLE);
            status.setText(Tr.t("s3_model_error", "The model could not be loaded") + ": " + error);
            iv.setImageTintList(android.content.res.ColorStateList.valueOf(0xFFFF6B6B));
            iv.setImageResource(R.drawable.ic_lumina_cube);
        });
    }

    /** Explicit preview: wait for the dialog layout to settle, then render once on the GL thread. */
    private void explicitThumb(ImageView iv, File f, int px, java.util.concurrent.atomic.AtomicBoolean open,
                               java.util.function.Consumer<String> onError) {
        String key = f.getAbsolutePath() + "@" + f.lastModified() + ":" + px;
        iv.setTag(key);
        Bitmap b = THUMBS.get(key);
        if (b != null) {
            iv.setImageTintList(null);
            iv.setImageBitmap(b);
            return;
        }
        if (!Bridge.ready()) return;
        final String project = projectPath;
        final String path = modelPath(f);
        iv.postDelayed(() -> {
            if (!open.get()) return;
            Bridge.query(() -> {
                if (!open.get()) return null;
                return ModelPreviewGl.renderResult(project, path, px, 0xFF101214, true);
            }, result -> {
                if (!open.get()) return;
                if (result == null || result.pixels == null) {
                    if (onError != null) onError.accept(result == null ? "unknown error" : result.error);
                    return;
                }
                try {
                    Bitmap bm = Bitmap.createBitmap(px, px, Bitmap.Config.ARGB_8888);
                    bm.setPixels(result.pixels, 0, px, 0, 0, px, px);
                    THUMBS.put(key, bm);
                    if (key.equals(iv.getTag())) {
                        iv.setImageTintList(null);
                        iv.setImageBitmap(bm);
                    }
                } catch (Throwable ignored) {
                }
            });
        }, 300L);
    }

    /**
     * List rows only render a thumbnail when it is already cached (or small enough and picked by the serial queue):
     * opening the panel with many / huge models must never queue dozens of full model loads on the GL thread.
     */
    private void listThumb(ImageView iv, File f, int px) {
        String key = f.getAbsolutePath() + "@" + f.lastModified() + ":" + px;
        iv.setTag(key);
        Bitmap b = THUMBS.get(key);
        if (b != null) {
            iv.setImageTintList(null);
            iv.setImageBitmap(b);
            return;
        }
        if (f.length() > AUTO_THUMB_MAX_BYTES || LOADING.contains(key) || thumbQueue.size() >= 24) return;
        LOADING.add(key);
        thumbQueue.add(new ThumbJob(iv, f, px, key));
        pumpThumbs();
    }

    private void pumpThumbs() {
        if (thumbRunning || thumbQueue.isEmpty() || !Bridge.ready()) return;
        thumbRunning = true;
        final ThumbJob job = thumbQueue.poll();
        final String project = projectPath;
        final String path = modelPath(job.file);
        // Space automatic thumbnails out and let layout/input settle between them so the GL thread never stays busy.
        list.postDelayed(() -> {
            if (!Bridge.ready()) {
                thumbRunning = false;
                LOADING.remove(job.key);
                return;
            }
            Bridge.query(() -> ModelPreviewGl.renderResult(project, path, job.px, 0xFF101214, false), result -> {
                thumbRunning = false;
                LOADING.remove(job.key);
                if (result != null && result.pixels != null) {
                    try {
                        Bitmap bm = Bitmap.createBitmap(job.px, job.px, Bitmap.Config.ARGB_8888);
                        bm.setPixels(result.pixels, 0, job.px, 0, 0, job.px, job.px);
                        THUMBS.put(job.key, bm);
                        if (job.key.equals(job.view.getTag())) {
                            job.view.setImageTintList(null);
                            job.view.setImageBitmap(bm);
                        }
                    } catch (Throwable ignored) {
                    }
                }
                if (!thumbQueue.isEmpty() && list != null) list.postDelayed(this::pumpThumbs, 220L);
            });
        }, 260L);
    }

    private class Holder extends RecyclerView.ViewHolder {
        final LinearLayout row;
        final ImageView thumb;
        final TextView name, info;
        final ImageView add, more, delete;

        Holder(LinearLayout row, ImageView thumb, TextView name, TextView info, ImageView add, ImageView more, ImageView delete) {
            super(row);
            this.row = row;
            this.thumb = thumb;
            this.name = name;
            this.info = info;
            this.add = add;
            this.more = more;
            this.delete = delete;
        }
    }

    private class Adapter extends RecyclerView.Adapter<Holder> {
        @NonNull
        @Override
        public Holder onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
            Context c = parent.getContext();
            LinearLayout row = Ui.row(c);
            row.setPadding(Ui.dp(c, 6), Ui.dp(c, 4), Ui.dp(c, 4), Ui.dp(c, 4));
            row.setMinimumHeight(Ui.dp(c, 76));
            row.setBackground(Ui.ripple(0, Ui.dp(c, 8)));

            ImageView thumb = new ImageView(c);
            thumb.setScaleType(ImageView.ScaleType.CENTER_INSIDE);
            thumb.setBackground(Ui.rounded(0xFF101214, Ui.dp(c, 8)));
            thumb.setImageResource(R.drawable.ic_lumina_cube);
            thumb.setImageTintList(android.content.res.ColorStateList.valueOf(0xFF42A5F5));
            thumb.setLayoutParams(new LinearLayout.LayoutParams(Ui.dp(c, 64), Ui.dp(c, 64)));
            row.addView(thumb);

            LinearLayout texts = Ui.column(c);
            texts.setPadding(Ui.dp(c, 8), 0, Ui.dp(c, 4), 0);
            TextView name = Ui.text(c, "", 13, Ui.TEXT);
            name.setTypeface(Typeface.DEFAULT_BOLD);
            name.setMaxLines(1);
            name.setEllipsize(android.text.TextUtils.TruncateAt.END);
            TextView info = Ui.text(c, "", 10.5f, Ui.TEXT_3);
            info.setMaxLines(1);
            info.setEllipsize(android.text.TextUtils.TruncateAt.END);
            texts.addView(name);
            texts.addView(info);
            row.addView(texts, Ui.weight(1));

            ImageView add = Ui.smallIcon(c, R.drawable.ic_lumina_add, 0xFF66BB6A, 18);
            add.setBackground(Ui.ripple(0, Ui.dp(c, 14)));
            add.setPadding(Ui.dp(c, 6), Ui.dp(c, 6), Ui.dp(c, 6), Ui.dp(c, 6));
            add.setLayoutParams(new LinearLayout.LayoutParams(Ui.dp(c, 30), Ui.dp(c, 30)));
            ImageView more = Ui.smallIcon(c, R.drawable.ic_lumina_more, Ui.TEXT_2, 18);
            more.setBackground(Ui.ripple(0, Ui.dp(c, 14)));
            more.setPadding(Ui.dp(c, 6), Ui.dp(c, 6), Ui.dp(c, 6), Ui.dp(c, 6));
            more.setLayoutParams(new LinearLayout.LayoutParams(Ui.dp(c, 30), Ui.dp(c, 30)));
            // Delete button (trash can) – shows a confirmation and refreshes the list
            ImageView delete = new ImageView(c);
            delete.setImageResource(R.drawable.ic_lumina_delete);
            delete.setImageTintList(android.content.res.ColorStateList.valueOf(0xFFFF5252));
            delete.setBackground(Ui.ripple(0, Ui.dp(c, 14)));
            delete.setPadding(Ui.dp(c, 6), Ui.dp(c, 6), Ui.dp(c, 6), Ui.dp(c, 6));
            delete.setLayoutParams(new LinearLayout.LayoutParams(Ui.dp(c, 30), Ui.dp(c, 30)));
            row.addView(delete);

            return new Holder(row, thumb, name, info, add, more, delete);
        }

        @Override
        public void onBindViewHolder(@NonNull Holder h, int position) {
            File f = shown.get(position);
            Context c = h.row.getContext();
            h.name.setText(f.getName());
            h.info.setText(relative(f) + " · " + size(f.length()));
            h.thumb.setTag(null);
            h.thumb.setImageTintList(android.content.res.ColorStateList.valueOf(0xFF42A5F5));
            h.thumb.setImageResource(R.drawable.ic_lumina_cube);
            listThumb(h.thumb, f, Ui.dp(c, 64));
            h.row.setOnClickListener(v -> preview(c, f));

            // Delete button: confirms, removes the model (and its generated files) and refreshes the list
            h.delete.setOnClickListener(v -> {
                Dialogs.confirm(c, Tr.t("ui_delete", "Delete"),
                        Tr.t("ui_delete_model", "Delete this model?") + "\n" + f.getName(),
                        Tr.t("ui_delete", "Delete"), () -> {
                            deleteModel(f);
                            refresh();
                        });
            });

            // Long-click shows the IconMenu with more options
            h.row.setOnLongClickListener(v -> { menu(c, h.more, f); return true; });
            h.add.setOnClickListener(v -> addToScene(c, f));
            h.more.setOnClickListener(v -> menu(c, h.more, f));
        }

        @Override
        public int getItemCount() {
            return shown.size();
        }
    }
}
