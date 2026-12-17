package com.lumina.engine.ui.panels;

import android.content.ClipData;
import android.content.ClipDescription;
import android.content.Context;
import android.content.res.ColorStateList;
import android.graphics.Typeface;
import android.os.Build;
import android.text.Editable;
import android.text.InputType;
import android.text.TextUtils;
import android.text.TextWatcher;
import android.view.DragEvent;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ArrayAdapter;
import android.widget.CheckBox;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.HorizontalScrollView;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.Spinner;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.appcompat.app.AlertDialog;
import androidx.recyclerview.widget.GridLayoutManager;
import androidx.recyclerview.widget.RecyclerView;

import com.lumina.engine.R;
import com.lumina.engine.ui.Bridge;
import com.lumina.engine.ui.Dialogs;
import com.lumina.engine.ui.EditorShell;
import com.lumina.engine.ui.IconMenu;
import com.lumina.engine.ui.PanelHost;
import com.lumina.engine.ui.SheetImportDialog;
import com.lumina.engine.ui.Tr;
import com.lumina.engine.ui.Ui;
import com.lumina.engine.ui.tilemap.TileAsset;
import com.lumina.engine.ui.tilemap.TileCanvasView;
import com.lumina.engine.ui.tilemap.TileLayer;
import com.lumina.engine.ui.tilemap.TileMapDoc;
import com.lumina.engine.ui.tilemap.TileMapIO;
import com.lumina.engine.ui.tilemap.TileMapScene;
import com.lumina.engine.ui.tilemap.TilePalette;
import com.lumina.engine.ui.tilemap.TilePattern;
import com.lumina.engine.ui.tilemap.TileXform;

import java.io.File;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.Locale;

/**
 * Tilemap Studio: a full tilemap editor with a project palette, import and slicing, painting / filling / rectangle /
 * eyedropper / selection-move tools, layers, collision, objects, autotiles, undo / redo, map settings, TMX export,
 * scene integration and an in-canvas platformer test mode.
 */
public class TileMapPanel implements PanelHost.Panel {
    private static final int NEON = 0xFF42E6A0;
    private static final int NEON_SOFT = 0x3342E6A0;
    private static final int BG_DARK = 0xFF101418;
    private static final int PANEL_DARK = 0xFF171D23;
    private static final int MAX_UNDO = 80;
    /** Palette category that holds saved stamps. */
    private static final String PATTERN_CATEGORY = "Patrones";

    private final EditorShell shell;
    private Context c;
    private LinearLayout root;
    private HorizontalScrollView toolbarScroll;
    private LinearLayout toolbar;
    private TileCanvasView canvas;
    private FrameLayout canvasWrap, previewOverlay;
    private LinearLayout paletteSheet, layerChip, zoomPill, fullBtn, previewBanner, previewControls;
    private HorizontalScrollView tabScroll;
    private LinearLayout tabRow;
    private RecyclerView grid;
    private TextView infoPill, layerLabel, fullLabel, emptyHint;
    private ImageView fullIcon, undoBtn, redoBtn, previewBtn, flipHBtn, flipVBtn, rotBtn, searchClear;
    private EditText searchField;
    private String searchQuery = "";
    private final AssetAdapter adapter = new AssetAdapter();
    private final ArrayList<LinearLayout> toolChips = new ArrayList<>();
    private final ArrayList<ImageView> toolIcons = new ArrayList<>();
    private final ArrayList<TextView> toolLabels = new ArrayList<>();
    private final ArrayList<TileAsset> shownAssets = new ArrayList<>();

    private TilePalette palette = new TilePalette();
    private TileMapDoc doc;
    private String projectPath = "";
    private String activeCategory = "Bloque";
    private String activeLayer = TileMapDoc.L_TERRAIN;
    private String selectedAssetId = "";
    private String tool = TileCanvasView.TOOL_PAINT;
    private boolean previewOn = false;
    private boolean importBusy = false;
    private boolean exporting = false;
    private boolean addPending = false;
    private int importAddedTotal = 0;
    private final ArrayList<String> importQueue = new ArrayList<>();
    private int importIndex = 0;
    private final ArrayDeque<String> undoStack = new ArrayDeque<>();
    private final ArrayDeque<String> redoStack = new ArrayDeque<>();
    private int paletteHeight = 0;

    public TileMapPanel(EditorShell shell) {
        this.shell = shell;
    }

    @Override public String title() { return Tr.t("ui_tilemap_studio", "Tilemap Studio"); }
    @Override public int icon() { return R.drawable.ic_lumina_map; }

    // ================================================================ view

    private int dp(float v) { return Ui.dp(c, v); }

    @Override
    public View view(Context ctx) {
        if (root != null) return root;
        c = ctx;
        paletteHeight = Math.max(dp(156), Math.min(dp(240), (int) (c.getResources().getDisplayMetrics().heightPixels * 0.34f)));
        root = Ui.column(c);
        root.setBackgroundColor(BG_DARK);

        toolbarScroll = new HorizontalScrollView(c);
        toolbarScroll.setHorizontalScrollBarEnabled(false);
        toolbarScroll.setBackgroundColor(0xFF0E1318);
        buildToolbar(c);
        toolbarScroll.addView(toolbar);
        root.addView(toolbarScroll, Ui.matchWrap());

        buildCanvasArea(c);
        root.addView(canvasWrap, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1));

        buildPaletteSheet(c);
        root.addView(paletteSheet, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, paletteHeight));

        refreshTabs();
        refreshGrid();
        applyCanvasState();
        refreshInfo();
        updateToolChips();
        refreshUndoButtons();
        syncPreviewUi();
        refreshFullButton();
        return root;
    }

    private void buildToolbar(Context c) {
        toolbar = Ui.row(c);
        toolbar.setPadding(dp(4), dp(3), dp(4), dp(3));
        toolbar.addView(barButton(R.drawable.ic_lumina_menu, Tr.t("tm_menu", "Menú"), v -> showMainMenu(v)));
        toolbar.addView(barButton(R.drawable.ic_lumina_new_file, Tr.t("tm_new_map", "Nuevo mapa"), v -> newMapDialog()));
        toolbar.addView(barButton(R.drawable.ic_lumina_folder_open, Tr.t("tm_open_map", "Abrir mapa"), v -> openMapDialog()));
        toolbar.addView(barButton(R.drawable.ic_lumina_save, Tr.t("save", "Guardar"), v -> saveCurrent()));
        undoBtn = barButton(R.drawable.ic_lumina_undo, Tr.t("undo", "Deshacer"), v -> undo());
        redoBtn = barButton(R.drawable.ic_lumina_redo, Tr.t("redo", "Rehacer"), v -> redo());
        toolbar.addView(undoBtn);
        toolbar.addView(redoBtn);
        addToolbarSeparator(c);

        addToolChip(TileCanvasView.TOOL_PAINT, R.drawable.ic_lumina_edit, Tr.t("tm_tool_paint", "Pintar"));
        addToolChip(TileCanvasView.TOOL_ERASE, R.drawable.ic_lumina_delete, Tr.t("tm_tool_erase", "Borrar"));
        addToolChip(TileCanvasView.TOOL_FILL, R.drawable.ic_lumina_palette, Tr.t("tm_tool_fill", "Rellenar"));
        addToolChip(TileCanvasView.TOOL_RECT, R.drawable.ic_lumina_square, Tr.t("tm_tool_rect", "Rect"));
        addToolChip(TileCanvasView.TOOL_LINE, R.drawable.ic_lumina_sort, Tr.t("tm_tool_line", "Línea"));
        addToolChip(TileCanvasView.TOOL_PICK, R.drawable.ic_lumina_pointer, Tr.t("tm_tool_pick", "Gotero"));
        addToolChip(TileCanvasView.TOOL_SELECT, R.drawable.ic_lumina_select_all, Tr.t("tm_tool_select", "Mover"));
        addToolChip(TileCanvasView.TOOL_PAN, R.drawable.ic_lumina_hand, Tr.t("tm_tool_pan", "Vista"));
        addToolbarSeparator(c);

        flipHBtn = barButton(R.drawable.ic_lumina_flip, Tr.t("tm_flip_h", "Voltear horizontal"), v -> toggleBrushXform(0));
        flipVBtn = barButton(R.drawable.ic_lumina_flip, Tr.t("tm_flip_v", "Voltear vertical"), v -> toggleBrushXform(1));
        flipVBtn.setRotation(90f);
        rotBtn = barButton(R.drawable.ic_lumina_rotate, Tr.t("tm_rotate", "Rotar 90°"), v -> toggleBrushXform(2));
        flipHBtn.setOnLongClickListener(v -> { resetBrushXform(); return true; });
        flipVBtn.setOnLongClickListener(v -> { resetBrushXform(); return true; });
        rotBtn.setOnLongClickListener(v -> { resetBrushXform(); return true; });
        toolbar.addView(flipHBtn);
        toolbar.addView(flipVBtn);
        toolbar.addView(rotBtn);
        toolbar.addView(barButton(R.drawable.ic_lumina_copy, Tr.t("tm_save_pattern", "Guardar selección como patrón"), v -> savePattern()));
        addToolbarSeparator(c);

        toolbar.addView(barButton(R.drawable.ic_lumina_upload, Tr.t("tm_import", "Importar imágenes"), v -> startImport()));
        ImageView expBtn = barButton(R.drawable.ic_lumina_export, Tr.t("tm_export", "Exportar TMX"), v -> exportMap());
        expBtn.setImageTintList(ColorStateList.valueOf(0xFF64B5F6));
        toolbar.addView(expBtn);
        ImageView sceneBtn = barButton(R.drawable.ic_lumina_layer2d, Tr.t("tm_add_scene", "Añadir a la escena"), v -> addToScene());
        sceneBtn.setImageTintList(ColorStateList.valueOf(NEON));
        toolbar.addView(sceneBtn);
        previewBtn = barButton(R.drawable.ic_lumina_play, Tr.t("tm_test", "Probar escena"), v -> setPreview(!previewOn));
        previewBtn.setImageTintList(ColorStateList.valueOf(NEON));
        toolbar.addView(previewBtn);
    }

    private ImageView barButton(int icon, String desc, View.OnClickListener click) {
        ImageView b = new ImageView(c);
        b.setImageResource(icon);
        b.setScaleType(ImageView.ScaleType.FIT_CENTER);
        b.setImageTintList(ColorStateList.valueOf(Ui.TEXT));
        b.setBackground(Ui.ripple(Ui.SURFACE_2, dp(10)));
        b.setPadding(dp(7), dp(7), dp(7), dp(7));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(dp(34), dp(34));
        lp.setMargins(dp(2), 0, dp(2), 0);
        b.setLayoutParams(lp);
        b.setContentDescription(desc);
        if (Build.VERSION.SDK_INT >= 26) b.setTooltipText(desc);
        b.setOnClickListener(click);
        return b;
    }

    private void addToolbarSeparator(Context c) {
        View sep = new View(c);
        sep.setBackgroundColor(Ui.BORDER);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(Math.max(1, dp(1)), dp(22));
        lp.setMargins(dp(4), 0, dp(4), 0);
        toolbar.addView(sep, lp);
    }

    private void addToolChip(String toolId, int icon, String label) {
        LinearLayout chip = Ui.row(c);
        chip.setGravity(Gravity.CENTER_VERTICAL);
        chip.setPadding(dp(8), dp(5), dp(10), dp(5));
        chip.setTag(toolId);
        ImageView iv = Ui.smallIcon(c, icon, Ui.TEXT_2, 15);
        TextView tv = Ui.text(c, label, 11.5f, Ui.TEXT_2);
        tv.setPadding(dp(5), 0, 0, 0);
        tv.setMaxLines(1);
        chip.addView(iv);
        chip.addView(tv);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.setMargins(dp(2), 0, dp(2), 0);
        chip.setLayoutParams(lp);
        chip.setOnClickListener(v -> selectTool(toolId));
        toolbar.addView(chip);
        toolChips.add(chip);
        toolIcons.add(iv);
        toolLabels.add(tv);
        updateOneToolChip(toolChips.size() - 1);
    }

    private void updateOneToolChip(int i) {
        if (i < 0 || i >= toolChips.size()) return;
        boolean sel = tool.equals(toolChips.get(i).getTag());
        LinearLayout chip = toolChips.get(i);
        chip.setBackground(Ui.rounded(sel ? NEON_SOFT : Ui.SURFACE_2, dp(14), sel ? NEON : 0x00000000, sel ? Math.max(1, dp(1)) : 0));
        toolIcons.get(i).setImageTintList(ColorStateList.valueOf(sel ? NEON : Ui.TEXT_2));
        toolLabels.get(i).setTextColor(sel ? 0xFFEFFFF7 : Ui.TEXT_2);
    }

    private void updateToolChips() {
        for (int i = 0; i < toolChips.size(); i++) updateOneToolChip(i);
    }

    private void selectTool(String id) {
        tool = id == null ? TileCanvasView.TOOL_PAINT : id;
        if (canvas != null) canvas.setTool(tool);
        updateToolChips();
    }

    private int brushFlags() {
        return canvas == null ? 0 : canvas.getBrushFlags();
    }

    private void toggleBrushXform(int kind) {
        if (canvas == null) return;
        if (kind == 1) canvas.toggleBrushFlipV();
        else if (kind == 2) canvas.rotateBrush();
        else canvas.toggleBrushFlipH();
        refreshTransformButtons();
        refreshInfo();
    }

    private void resetBrushXform() {
        if (canvas == null) return;
        canvas.resetBrushFlags();
        refreshTransformButtons();
        refreshInfo();
        Ui.toast(shell.activity(), Tr.t("tm_xform_reset", "Transformación restablecida"));
    }

    private void refreshTransformButtons() {
        int f = brushFlags();
        tintXform(flipHBtn, TileXform.flipH(f));
        tintXform(flipVBtn, TileXform.flipV(f));
        tintXform(rotBtn, TileXform.rotation(f) != 0);
    }

    private void tintXform(ImageView b, boolean on) {
        if (b == null) return;
        b.setImageTintList(ColorStateList.valueOf(on ? NEON : Ui.TEXT));
        b.setBackground(Ui.ripple(on ? NEON_SOFT : Ui.SURFACE_2, dp(10)));
    }

    private void buildCanvasArea(Context c) {
        canvasWrap = new FrameLayout(c);
        canvasWrap.setBackgroundColor(BG_DARK);

        canvas = new TileCanvasView(c);
        canvas.setListener(new TileCanvasView.Listener() {
            @Override public void onEditStart() { pushUndo(); }
            @Override public void onEdited() {
                refreshInfo();
                layerLabel.setText(layerChipText());
                refreshUndoButtons();
            }
            @Override public void onAssetPicked(String assetId) {
                TileAsset a = palette.find(assetId);
                if (a == null) return;
                selectedAssetId = assetId;
                canvas.setSelectedAssetId(assetId);
                refreshTransformButtons();
                if (a.category != null && !a.category.equals(activeCategory)) {
                    activeCategory = a.category;
                    refreshTabs();
                }
                refreshGrid();
            }
            @Override public void onStatus(String message) {
                if (message != null && !message.isEmpty()) Ui.toast(shell.activity(), message);
            }
        });
        canvas.setOnDragListener((v, event) -> handleCanvasDrag(event));
        canvasWrap.addView(canvas, Ui.match());

        infoPill = Ui.text(c, "", 11.5f, Ui.TEXT);
        infoPill.setBackground(Ui.rounded(0xD90E141A, dp(14), 0x5542E6A0, 1));
        infoPill.setPadding(dp(10), dp(5), dp(10), dp(5));
        infoPill.setMaxLines(1);
        infoPill.setEllipsize(TextUtils.TruncateAt.END);
        FrameLayout.LayoutParams ilp = new FrameLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.TOP | Gravity.START);
        ilp.setMargins(dp(8), dp(8), dp(8), 0);
        canvasWrap.addView(infoPill, ilp);

        buildFullButton(c);
        FrameLayout.LayoutParams flp = new FrameLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.TOP | Gravity.END);
        flp.setMargins(dp(8), dp(8), dp(8), 0);
        canvasWrap.addView(fullBtn, flp);

        layerChip = Ui.row(c);
        layerChip.setPadding(dp(10), dp(6), dp(12), dp(6));
        layerChip.setBackground(Ui.rounded(0xE60E141A, dp(16), 0x5542E6A0, 1));
        layerChip.setClickable(true);
        layerChip.addView(Ui.smallIcon(c, R.drawable.ic_lumina_layers, NEON, 15));
        layerLabel = Ui.text(c, "", 11.5f, Ui.TEXT);
        layerLabel.setPadding(dp(6), 0, 0, 0);
        layerLabel.setMaxLines(1);
        layerChip.addView(layerLabel);
        layerChip.setOnClickListener(this::showLayerMenu);
        FrameLayout.LayoutParams llp = new FrameLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.BOTTOM | Gravity.START);
        llp.setMargins(dp(8), 0, dp(8), dp(8));
        canvasWrap.addView(layerChip, llp);

        zoomPill = Ui.row(c);
        zoomPill.setGravity(Gravity.CENTER_VERTICAL);
        zoomPill.setBackground(Ui.rounded(0xE60E141A, dp(16), 0x443A4A55, 1));
        zoomPill.addView(zoomButton("−", v -> canvas.zoomBy(0.8f)));
        LinearLayout fit = Ui.row(c);
        fit.setGravity(Gravity.CENTER_VERTICAL);
        fit.setPadding(dp(10), dp(6), dp(10), dp(6));
        fit.setBackground(Ui.ripple(0, dp(14)));
        fit.addView(Ui.smallIcon(c, R.drawable.ic_lumina_fit, NEON, 14));
        TextView fitText = Ui.text(c, Tr.t("tm_fit", "Ajustar"), 11.5f, Ui.TEXT);
        fitText.setPadding(dp(5), 0, 0, 0);
        fit.addView(fitText);
        fit.setOnClickListener(v -> canvas.fit());
        zoomPill.addView(fit);
        zoomPill.addView(zoomButton("+", v -> canvas.zoomBy(1.25f)));
        FrameLayout.LayoutParams zlp = new FrameLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.BOTTOM | Gravity.END);
        zlp.setMargins(dp(8), 0, dp(8), dp(8));
        canvasWrap.addView(zoomPill, zlp);

        buildPreviewOverlay(c);
        canvasWrap.addView(previewOverlay, Ui.match());
    }

    private TextView zoomButton(String label, View.OnClickListener click) {
        TextView b = Ui.text(c, label, 17, Ui.TEXT);
        b.setTypeface(Typeface.DEFAULT_BOLD);
        b.setGravity(Gravity.CENTER);
        b.setPadding(dp(11), dp(4), dp(11), dp(6));
        b.setBackground(Ui.ripple(0, dp(14)));
        b.setOnClickListener(click);
        return b;
    }

    private void buildFullButton(Context c) {
        fullBtn = Ui.row(c);
        fullBtn.setGravity(Gravity.CENTER_VERTICAL);
        fullBtn.setPadding(dp(8), dp(5), dp(10), dp(5));
        fullBtn.setBackground(Ui.rounded(0xD90E141A, dp(14), 0x5542E6A0, 1));
        fullBtn.setClickable(true);
        fullIcon = Ui.smallIcon(c, R.drawable.ic_lumina_fit, NEON, 14);
        fullBtn.addView(fullIcon);
        fullLabel = Ui.text(c, "", 11, Ui.TEXT);
        fullLabel.setPadding(dp(4), 0, 0, 0);
        fullLabel.setMaxLines(1);
        fullBtn.addView(fullLabel);
        fullBtn.setOnClickListener(v -> toggleFullScreen());
    }

    private void buildPreviewOverlay(Context c) {
        previewOverlay = new FrameLayout(c);
        previewOverlay.setVisibility(View.GONE);

        previewBanner = Ui.row(c);
        previewBanner.setGravity(Gravity.CENTER_VERTICAL);
        previewBanner.setPadding(dp(14), dp(6), dp(6), dp(6));
        previewBanner.setBackground(Ui.rounded(0xF20E141A, dp(20), NEON, Math.max(1, dp(1))));
        TextView title = Ui.text(c, Tr.t("tm_preview_title", "Modo prueba"), 12, NEON);
        title.setTypeface(Typeface.DEFAULT_BOLD);
        title.setPadding(0, 0, dp(10), 0);
        previewBanner.addView(title);
        TextView exit = Ui.text(c, Tr.t("tm_exit", "Salir"), 11.5f, Ui.TEXT);
        exit.setTypeface(Typeface.DEFAULT_BOLD);
        exit.setPadding(dp(10), dp(4), dp(10), dp(4));
        exit.setBackground(Ui.ripple(0x33FF6B6B, dp(12)));
        exit.setOnClickListener(v -> setPreview(false));
        previewBanner.addView(exit);
        FrameLayout.LayoutParams blp = new FrameLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.TOP | Gravity.CENTER_HORIZONTAL);
        blp.setMargins(0, dp(10), 0, 0);
        previewOverlay.addView(previewBanner, blp);

        previewControls = Ui.row(c);
        previewControls.setGravity(Gravity.CENTER);
        previewControls.addView(previewControl(R.drawable.ic_lumina_arrow_back, null, (v, e) -> {
            int a = e.getActionMasked();
            if (a == MotionEvent.ACTION_DOWN) { v.setPressed(true); canvas.previewInput(-1); }
            else if (a == MotionEvent.ACTION_UP || a == MotionEvent.ACTION_CANCEL) { v.setPressed(false); canvas.previewInput(0); }
            return true;
        }));
        previewControls.addView(previewControl(R.drawable.ic_lumina_arrow_up, Tr.t("tm_jump", "Saltar"), (v, e) -> {
            int a = e.getActionMasked();
            if (a == MotionEvent.ACTION_DOWN) { v.setPressed(true); canvas.previewJump(true); }
            else if (a == MotionEvent.ACTION_UP || a == MotionEvent.ACTION_CANCEL) { v.setPressed(false); canvas.previewJump(false); }
            return true;
        }));
        previewControls.addView(previewControl(R.drawable.ic_lumina_arrow_forward, null, (v, e) -> {
            int a = e.getActionMasked();
            if (a == MotionEvent.ACTION_DOWN) { v.setPressed(true); canvas.previewInput(1); }
            else if (a == MotionEvent.ACTION_UP || a == MotionEvent.ACTION_CANCEL) { v.setPressed(false); canvas.previewInput(0); }
            return true;
        }));
        FrameLayout.LayoutParams clp = new FrameLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.BOTTOM | Gravity.CENTER_HORIZONTAL);
        clp.setMargins(0, 0, 0, dp(14));
        previewOverlay.addView(previewControls, clp);
    }

    private LinearLayout previewControl(int icon, String label, View.OnTouchListener touch) {
        LinearLayout b = Ui.row(c);
        b.setGravity(Gravity.CENTER);
        b.setPadding(dp(13), dp(9), dp(13), dp(9));
        b.setBackground(Ui.rounded(0xE60E1820, dp(26), 0xAA42E6A0, Math.max(1, dp(1))));
        b.addView(Ui.smallIcon(c, icon, NEON, 22));
        if (label != null) {
            TextView t = Ui.text(c, label, 12.5f, Ui.TEXT);
            t.setTypeface(Typeface.DEFAULT_BOLD);
            t.setPadding(dp(6), 0, 0, 0);
            b.addView(t);
        }
        b.setClickable(true);
        b.setOnTouchListener(touch);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.setMargins(dp(6), 0, dp(6), 0);
        b.setLayoutParams(lp);
        return b;
    }

    private void buildPaletteSheet(Context c) {
        paletteSheet = Ui.column(c);
        paletteSheet.setBackground(Ui.rounded(PANEL_DARK, dp(16), 0xFF2B3640, Math.max(1, dp(1))));
        paletteSheet.setElevation(dp(8));

        LinearLayout handleWrap = Ui.row(c);
        handleWrap.setGravity(Gravity.CENTER);
        handleWrap.setPadding(0, dp(6), 0, dp(3));
        View handle = new View(c);
        handle.setBackground(Ui.rounded(Ui.TEXT_3, dp(3)));
        handleWrap.addView(handle, new LinearLayout.LayoutParams(dp(42), dp(4)));
        final float[] startRaw = {0};
        final int[] startH = {0};
        handleWrap.setOnTouchListener((v, e) -> {
            switch (e.getActionMasked()) {
                case MotionEvent.ACTION_DOWN:
                    startRaw[0] = e.getRawY();
                    startH[0] = paletteHeight;
                    return true;
                case MotionEvent.ACTION_MOVE: {
                    int max = Math.max(dp(170), (int) (c.getResources().getDisplayMetrics().heightPixels * 0.55f));
                    paletteHeight = Math.max(dp(132), Math.min(max, startH[0] + (int) (startRaw[0] - e.getRawY())));
                    ViewGroup.LayoutParams lp = paletteSheet.getLayoutParams();
                    if (lp != null) {
                        lp.height = paletteHeight;
                        paletteSheet.setLayoutParams(lp);
                    }
                    return true;
                }
                case MotionEvent.ACTION_UP:
                case MotionEvent.ACTION_CANCEL:
                    return true;
            }
            return false;
        });
        paletteSheet.addView(handleWrap, Ui.matchWrap());

        LinearLayout searchRow = Ui.row(c);
        searchRow.setPadding(dp(10), 0, dp(8), dp(5));
        searchRow.setGravity(Gravity.CENTER_VERTICAL);
        searchRow.addView(Ui.smallIcon(c, R.drawable.ic_lumina_search, Ui.TEXT_3, 15));
        searchField = Ui.input(c, "", Tr.t("tm_search_hint", "Buscar tesela..."));
        searchField.setTextSize(12.5f);
        searchField.setBackground(Ui.rounded(0xFF121A20, dp(9), 0xFF2B3640, Math.max(1, dp(1))));
        searchField.setPadding(dp(9), dp(5), dp(9), dp(5));
        LinearLayout.LayoutParams sfp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1);
        sfp.setMargins(dp(6), 0, dp(6), 0);
        searchRow.addView(searchField, sfp);
        searchClear = Ui.smallIcon(c, R.drawable.ic_lumina_close, Ui.TEXT_3, 15);
        searchClear.setPadding(dp(5), dp(5), dp(5), dp(5));
        searchClear.setBackground(Ui.ripple(0, dp(12)));
        searchClear.setContentDescription(Tr.t("tm_search_clear", "Limpiar búsqueda"));
        searchClear.setVisibility(View.GONE);
        searchClear.setOnClickListener(v -> {
            if (searchField != null) searchField.setText("");
        });
        searchRow.addView(searchClear);
        paletteSheet.addView(searchRow, Ui.matchWrap());
        searchField.addTextChangedListener(new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s, int start, int count, int after) {}
            @Override public void onTextChanged(CharSequence s, int start, int before, int count) {}
            @Override public void afterTextChanged(Editable s) {
                searchQuery = s == null ? "" : s.toString().trim();
                if (searchClear != null) searchClear.setVisibility(searchQuery.isEmpty() ? View.GONE : View.VISIBLE);
                refreshGrid();
                if (grid != null) grid.scrollToPosition(0);
            }
        });

        tabScroll = new HorizontalScrollView(c);
        tabScroll.setHorizontalScrollBarEnabled(false);
        tabRow = Ui.row(c);
        tabRow.setPadding(dp(8), 0, dp(8), 0);
        tabScroll.addView(tabRow);
        paletteSheet.addView(tabScroll, Ui.matchWrap());
        paletteSheet.addView(Ui.divider(c), Ui.matchWrap());

        emptyHint = Ui.text(c, Tr.t("tm_no_results", "Sin resultados"), 12, Ui.TEXT_3);
        emptyHint.setGravity(Gravity.CENTER);
        emptyHint.setPadding(0, dp(10), 0, dp(10));
        emptyHint.setVisibility(View.GONE);
        paletteSheet.addView(emptyHint, Ui.matchWrap());

        grid = new RecyclerView(c);
        grid.setLayoutManager(new GridLayoutManager(c, 6));
        grid.setAdapter(adapter);
        grid.setItemAnimator(null);
        grid.setClipToPadding(false);
        grid.setPadding(dp(4), dp(4), dp(4), dp(6));
        paletteSheet.addView(grid, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1));
    }

    // ================================================================ canvas drag / preview / fullscreen

    private static String dragAssetId(DragEvent event) {
        if (event == null || event.getClipData() == null || event.getClipData().getItemCount() <= 0) return "";
        ClipData clip = event.getClipData();
        CharSequence cs = clip.getItemAt(0).getText();
        if (cs == null) return "";
        String s = cs.toString();
        return s.startsWith("tile:") ? s.substring(5) : "";
    }

    private boolean handleCanvasDrag(DragEvent event) {
        if (doc == null || previewOn) return false;
        switch (event.getAction()) {
            case DragEvent.ACTION_DRAG_STARTED: {
                ClipDescription d = event.getClipDescription();
                if (d == null || !d.hasMimeType(ClipDescription.MIMETYPE_TEXT_PLAIN)) return false;
                return dragAssetId(event).length() > 0 || (d.getLabel() != null && d.getLabel().toString().startsWith("tileasset:"));
            }
            case DragEvent.ACTION_DRAG_ENTERED:
            case DragEvent.ACTION_DRAG_LOCATION:
                canvas.setDragHover(true);
                return true;
            case DragEvent.ACTION_DRAG_EXITED:
                canvas.setDragHover(false);
                return true;
            case DragEvent.ACTION_DROP: {
                canvas.setDragHover(false);
                String id = dragAssetId(event);
                if (id.isEmpty()) return false;
                boolean ok = canvas.dropAsset(id, event.getX(), event.getY());
                if (ok) {
                    TileAsset a = palette.find(id);
                    if (a != null) {
                        selectedAssetId = id;
                        canvas.setSelectedAssetId(id);
                    }
                    refreshInfo();
                    layerLabel.setText(layerChipText());
                    refreshUndoButtons();
                    refreshGrid();
                }
                return ok;
            }
            case DragEvent.ACTION_DRAG_ENDED:
                canvas.setDragHover(false);
                return true;
        }
        return true;
    }

    private void setPreview(boolean on) {
        if (on == previewOn) return;
        if (on && doc == null) {
            Ui.toast(shell.activity(), Tr.t("tm_no_map_create", "Crea o abre un mapa primero"));
            return;
        }
        previewOn = on;
        syncPreviewUi();
        if (canvas != null) {
            canvas.post(() -> {
                if (canvas != null && !previewOn && !canvas.isPreview()) canvas.fit();
                else if (canvas != null && previewOn) canvas.fit();
            });
        }
    }

    private void syncPreviewUi() {
        if (previewOn && doc == null) previewOn = false;
        if (canvas != null && canvas.isPreview() != previewOn) canvas.setPreview(previewOn);
        if (paletteSheet != null) paletteSheet.setVisibility(previewOn ? View.GONE : View.VISIBLE);
        if (previewOverlay != null) previewOverlay.setVisibility(previewOn ? View.VISIBLE : View.GONE);
        if (infoPill != null) infoPill.setVisibility(previewOn ? View.GONE : View.VISIBLE);
        if (fullBtn != null) fullBtn.setVisibility(previewOn ? View.GONE : View.VISIBLE);
        if (layerChip != null) layerChip.setVisibility(previewOn ? View.GONE : View.VISIBLE);
        if (zoomPill != null) zoomPill.setVisibility(previewOn ? View.GONE : View.VISIBLE);
        if (previewBtn != null) {
            previewBtn.setImageTintList(ColorStateList.valueOf(previewOn ? NEON : Ui.TEXT));
            String desc = Tr.t(previewOn ? "tm_exit_test" : "tm_test", previewOn ? "Salir de la prueba" : "Probar escena");
            previewBtn.setContentDescription(desc);
            if (Build.VERSION.SDK_INT >= 26) previewBtn.setTooltipText(desc);
        }
    }

    private boolean inSheet() { return shell.panels.current() == this; }
    private boolean isFullScreen() { return inSheet() && shell.panels.isExpanded(); }

    private void toggleFullScreen() {
        if (isFullScreen()) {
            shell.panels.setExpanded(false);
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
        fullLabel.setText(Tr.t(full ? "ui_studio_restore" : "ui_studio_full", full ? "Restaurar" : "Pantalla completa"));
        if (fullIcon != null) fullIcon.setImageResource(full ? R.drawable.ic_lumina_expand_less : R.drawable.ic_lumina_fit);
    }

    // ================================================================ lifecycle / project

    @Override
    public void onShown() {
        refreshFullButton();
        reloadProject(true, null);
    }

    @Override
    public void onHidden() {
        if (previewOn) {
            previewOn = false;
            syncPreviewUi();
        }
    }

    public void onProjectClosed() {
        projectPath = "";
        palette = new TilePalette();
        doc = null;
        selectedAssetId = "";
        activeCategory = "Bloque";
        activeLayer = TileMapDoc.L_TERRAIN;
        previewOn = false;
        undoStack.clear();
        redoStack.clear();
        if (canvas != null) {
            canvas.setDoc(null);
            canvas.setPalette(palette, "");
            canvas.setProjectPath("");
            canvas.resetBrushFlags();
        }
        if (root != null) {
            refreshTabs();
            refreshGrid();
            refreshInfo();
            refreshUndoButtons();
            refreshTransformButtons();
            syncPreviewUi();
        }
    }

    public void onEditorChanged() {
        if (root == null || !Bridge.ready() || !shell.isPanelShowing(this)) return;
        Bridge.query(() -> {
            com.lumina.engine.editor.LibgdxEditor e = Bridge.editor();
            return e == null || e.getProject() == null ? "" : e.getProject().getPath();
        }, p -> {
            if (root == null) return;
            String path = p == null ? "" : p;
            if (projectPath.isEmpty() || !projectPath.equals(path)) reloadProject(true, path);
        });
    }

    private void reloadProject(boolean openFirst, String knownPath) {
        if (knownPath != null) {
            applyProjectPath(knownPath, openFirst);
            return;
        }
        if (!Bridge.ready()) return;
        Bridge.query(() -> {
            com.lumina.engine.editor.LibgdxEditor e = Bridge.editor();
            return e == null || e.getProject() == null ? "" : e.getProject().getPath();
        }, p -> {
            if (root == null) return;
            applyProjectPath(p == null ? "" : p, openFirst);
        });
    }

    private void applyProjectPath(String path, boolean openFirst) {
        boolean same = path.equals(projectPath);
        if (!same) {
            projectPath = path;
            palette = TileMapIO.loadPalette(projectPath);
            selectedAssetId = "";
            doc = null;
            activeLayer = TileMapDoc.L_TERRAIN;
            undoStack.clear();
            redoStack.clear();
            previewOn = false;
        }
        if (palette == null) palette = new TilePalette();
        palette.normalize();
        if (!palette.categories.contains(activeCategory)) activeCategory = palette.categories.get(0);
        if (openFirst && doc == null && !projectPath.isEmpty()) {
            ArrayList<String> maps = TileMapIO.listMaps(projectPath);
            if (!maps.isEmpty()) {
                TileMapDoc d = TileMapIO.loadMap(projectPath, maps.get(0));
                if (d != null) doc = d;
            }
        }
        if (doc != null) {
            doc.normalize();
            if (doc.layer(activeLayer) == null) activeLayer = TileMapDoc.L_TERRAIN;
            if (palette.find(selectedAssetId) == null) selectedAssetId = "";
        }
        refreshTabs();
        refreshGrid();
        applyCanvasState();
        refreshInfo();
        refreshUndoButtons();
        syncPreviewUi();
    }

    private void applyCanvasState() {
        if (canvas == null) return;
        canvas.setProjectPath(projectPath);
        canvas.setPalette(palette, projectPath);
        canvas.setDoc(doc);
        canvas.setSelectedAssetId(selectedAssetId);
        canvas.setTool(tool);
        canvas.setActiveLayer(activeLayer);
        refreshTransformButtons();
    }

    private void setDocState(TileMapDoc d) {
        doc = d;
        if (doc != null) {
            doc.normalize();
            if (doc.layer(activeLayer) == null) activeLayer = TileMapDoc.L_TERRAIN;
        }
        previewOn = false;
        if (canvas != null) {
            canvas.setDoc(doc);
            canvas.setPalette(palette, projectPath);
            canvas.setSelectedAssetId(selectedAssetId);
            canvas.setTool(tool);
            canvas.setActiveLayer(activeLayer);
        }
        syncPreviewUi();
        refreshInfo();
        refreshUndoButtons();
        refreshGrid();
    }

    private void refreshInfo() {
        if (infoPill != null) {
            if (doc == null) infoPill.setText(Tr.t("tm_no_map_info", "Sin mapa · Nuevo o Abrir"));
            else {
                StringBuilder sb = new StringBuilder();
                sb.append(doc.name).append(" · ").append(doc.width).append("×").append(doc.height)
                        .append(" · ").append(doc.tileW).append("×").append(doc.tileH).append(" px");
                String xf = TileXform.describe(brushFlags());
                if (!xf.isEmpty()) sb.append(" · ").append(xf);
                TileAsset sel = palette == null ? null : palette.find(selectedAssetId);
                if (sel != null && sel.pattern != null) {
                    sb.append(" · ").append(Tr.t("tm_pattern", "Patrón"))
                            .append(" ").append(sel.pattern.w).append("×").append(sel.pattern.h);
                }
                infoPill.setText(sb.toString());
            }
        }
        if (layerLabel != null) layerLabel.setText(layerChipText());
    }

    private String layerChipText() {
        String name = activeLayer == null || activeLayer.isEmpty() ? TileMapDoc.L_TERRAIN : activeLayer;
        if (doc != null) {
            TileLayer l = doc.layer(name);
            if (l != null && !l.visible) name = name + " (" + Tr.t("tm_hidden", "oculta") + ")";
        }
        return Tr.t("tm_layer", "Capa") + ": " + name;
    }

    private void saveDocQuiet() {
        if (doc == null || projectPath.isEmpty()) return;
        doc.normalize();
        TileMapIO.saveMap(projectPath, doc);
    }

    // ================================================================ undo / redo

    private void pushUndo() {
        if (doc == null) return;
        undoStack.push(TileMapIO.docToJson(doc));
        while (undoStack.size() > MAX_UNDO) undoStack.removeLast();
        redoStack.clear();
        refreshUndoButtons();
    }

    private void undo() {
        if (doc == null || undoStack.isEmpty()) return;
        redoStack.push(TileMapIO.docToJson(doc));
        TileMapDoc d = TileMapIO.docFromJson(undoStack.pop());
        if (d == null) {
            refreshUndoButtons();
            return;
        }
        setDocState(d);
    }

    private void redo() {
        if (doc == null || redoStack.isEmpty()) return;
        undoStack.push(TileMapIO.docToJson(doc));
        TileMapDoc d = TileMapIO.docFromJson(redoStack.pop());
        if (d == null) {
            refreshUndoButtons();
            return;
        }
        setDocState(d);
    }

    private void refreshUndoButtons() {
        if (undoBtn == null || redoBtn == null) return;
        undoBtn.setAlpha(doc != null && !undoStack.isEmpty() ? 1f : 0.35f);
        redoBtn.setAlpha(doc != null && !redoStack.isEmpty() ? 1f : 0.35f);
    }

    // ================================================================ maps: new / open / save / settings

    private EditText dialogField(LinearLayout col, String label, String value, boolean numeric) {
        TextView lbl = Ui.text(c, label, 11.5f, Ui.TEXT_3);
        lbl.setPadding(0, dp(7), 0, dp(2));
        col.addView(lbl);
        EditText e = Ui.input(c, value, "");
        if (numeric) e.setInputType(InputType.TYPE_CLASS_NUMBER);
        col.addView(e, Ui.matchWrap());
        return e;
    }

    private static int parseInt(EditText e, int fallback) {
        try {
            return Integer.parseInt(e.getText().toString().trim());
        } catch (Exception ex) {
            return fallback;
        }
    }

    private void newMapDialog() {
        if (projectPath.isEmpty()) {
            Ui.toast(shell.activity(), Tr.t("ui_no_project", "No project open"));
            return;
        }
        ArrayList<String> existing = TileMapIO.listMaps(projectPath);
        String defName = "mapa";
        int n = 2;
        while (existing.contains(defName)) defName = "mapa" + (n++);
        LinearLayout col = Ui.column(c);
        col.setPadding(dp(18), dp(4), dp(18), 0);
        final EditText name = dialogField(col, Tr.t("tm_name", "Nombre"), defName, false);
        final EditText w = dialogField(col, Tr.t("tm_width", "Ancho (celdas)"), "30", true);
        final EditText h = dialogField(col, Tr.t("tm_height", "Alto (celdas)"), "18", true);
        final EditText tw = dialogField(col, Tr.t("tm_tile_w", "Tesela ancho px"), String.valueOf(palette.tileW > 0 ? palette.tileW : 16), true);
        final EditText th = dialogField(col, Tr.t("tm_tile_h", "Tesela alto px"), String.valueOf(palette.tileH > 0 ? palette.tileH : 16), true);
        final EditText bg = dialogField(col, Tr.t("tm_bg", "Color de fondo (#RRGGBB)"), TileMapDoc.DEFAULT_BG, false);
        ScrollView scroll = new ScrollView(c);
        scroll.addView(col);
        final AlertDialog d = new AlertDialog.Builder(c)
                .setTitle(Tr.t("tm_new_map", "Nuevo mapa"))
                .setView(scroll)
                .setPositiveButton(Tr.t("create", "Crear"), null)
                .setNegativeButton(Tr.t("cancel", "Cancelar"), null)
                .create();
        d.setOnShowListener(x -> d.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(v -> {
            String nm = name.getText().toString().trim();
            String err = Dialogs.checkName(nm);
            if (err != null) { name.setError(err); return; }
            if (TileMapIO.mapFile(projectPath, nm).exists()) {
                name.setError(Tr.t("tm_exists", "Ya existe un mapa con ese nombre"));
                return;
            }
            int ww = parseInt(w, 0), hh = parseInt(h, 0), wTile = parseInt(tw, 0), hTile = parseInt(th, 0);
            if (ww < 1 || ww > 512) { w.setError("1..512"); return; }
            if (hh < 1 || hh > 512) { h.setError("1..512"); return; }
            if (wTile < 1 || wTile > 256) { tw.setError("1..256"); return; }
            if (hTile < 1 || hTile > 256) { th.setError("1..256"); return; }
            String bgRaw = bg.getText().toString().trim();
            if (!bgRaw.matches("#?[0-9a-fA-F]{6}")) { bg.setError("#RRGGBB"); return; }
            TileMapDoc nd = TileMapDoc.create(nm, ww, hh, wTile, hTile, bgRaw);
            if (!TileMapIO.saveMap(projectPath, nd)) {
                Ui.toast(shell.activity(), Tr.t("tm_save_error", "No se pudo guardar el mapa"));
                return;
            }
            activeLayer = TileMapDoc.L_TERRAIN;
            selectedAssetId = "";
            undoStack.clear();
            redoStack.clear();
            setDocState(TileMapIO.loadMap(projectPath, nm));
            d.dismiss();
            Ui.toast(shell.activity(), Tr.t("tm_map_created", "Mapa creado"));
        }));
        d.show();
    }

    private void openMapDialog() {
        if (projectPath.isEmpty()) {
            Ui.toast(shell.activity(), Tr.t("ui_no_project", "No project open"));
            return;
        }
        final ArrayList<String> maps = TileMapIO.listMaps(projectPath);
        if (maps.isEmpty()) {
            Ui.toast(shell.activity(), Tr.t("tm_no_maps", "Aún no hay mapas guardados"));
            return;
        }
        Dialogs.choose(c, Tr.t("tm_open_map", "Abrir mapa"), maps.toArray(new String[0]), idx -> {
            if (idx < 0 || idx >= maps.size()) return;
            String nm = maps.get(idx);
            TileMapDoc d = TileMapIO.loadMap(projectPath, nm);
            if (d == null) {
                Ui.toast(shell.activity(), Tr.t("tm_load_error", "No se pudo abrir el mapa"));
                return;
            }
            if (palette.find(selectedAssetId) == null) selectedAssetId = "";
            undoStack.clear();
            redoStack.clear();
            if (d.layer(TileMapDoc.L_TERRAIN) != null) activeLayer = TileMapDoc.L_TERRAIN;
            setDocState(d);
            Ui.toast(shell.activity(), nm);
        });
    }

    private void saveCurrent() {
        if (doc == null) {
            Ui.toast(shell.activity(), Tr.t("tm_no_map_create", "Crea o abre un mapa primero"));
            return;
        }
        if (projectPath.isEmpty()) {
            Ui.toast(shell.activity(), Tr.t("ui_no_project", "No project open"));
            return;
        }
        doc.normalize();
        boolean ok = TileMapIO.savePalette(projectPath, palette) && TileMapIO.saveMap(projectPath, doc);
        if (ok) {
            Ui.toast(shell.activity(), Tr.t("saved", "Guardado"));
            refreshInfo();
        } else {
            Ui.toast(shell.activity(), Tr.t("tm_save_error", "No se pudo guardar el mapa"));
        }
    }

    private void mapSettingsDialog() {
        if (doc == null) {
            Ui.toast(shell.activity(), Tr.t("tm_no_map_create", "Crea o abre un mapa primero"));
            return;
        }
        LinearLayout col = Ui.column(c);
        col.setPadding(dp(18), dp(4), dp(18), 0);
        final EditText w = dialogField(col, Tr.t("tm_width", "Ancho (celdas)"), String.valueOf(doc.width), true);
        final EditText h = dialogField(col, Tr.t("tm_height", "Alto (celdas)"), String.valueOf(doc.height), true);
        final EditText tw = dialogField(col, Tr.t("tm_tile_w", "Tesela ancho px"), String.valueOf(doc.tileW), true);
        final EditText th = dialogField(col, Tr.t("tm_tile_h", "Tesela alto px"), String.valueOf(doc.tileH), true);
        final EditText bg = dialogField(col, Tr.t("tm_bg", "Color de fondo (#RRGGBB)"), doc.background, false);
        ScrollView scroll = new ScrollView(c);
        scroll.addView(col);
        final AlertDialog d = new AlertDialog.Builder(c)
                .setTitle(Tr.t("tm_map_settings", "Ajustes del mapa"))
                .setView(scroll)
                .setPositiveButton(Tr.t("tm_apply", "Aplicar"), null)
                .setNegativeButton(Tr.t("cancel", "Cancelar"), null)
                .create();
        d.setOnShowListener(x -> d.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(v -> {
            int ww = parseInt(w, 0), hh = parseInt(h, 0), wTile = parseInt(tw, 0), hTile = parseInt(th, 0);
            if (ww < 1 || ww > 512) { w.setError("1..512"); return; }
            if (hh < 1 || hh > 512) { h.setError("1..512"); return; }
            if (wTile < 1 || wTile > 256) { tw.setError("1..256"); return; }
            if (hTile < 1 || hTile > 256) { th.setError("1..256"); return; }
            String bgRaw = bg.getText().toString().trim();
            if (!bgRaw.matches("#?[0-9a-fA-F]{6}")) { bg.setError("#RRGGBB"); return; }
            pushUndo();
            doc.resize(ww, hh);
            doc.tileW = wTile;
            doc.tileH = hTile;
            doc.background = TileMapDoc.validColor(bgRaw, doc.background);
            doc.normalize();
            TileMapIO.saveMap(projectPath, doc);
            setDocState(doc);
            d.dismiss();
            Ui.toast(shell.activity(), Tr.t("tm_map_updated", "Mapa actualizado"));
        }));
        d.show();
    }

    // ================================================================ palette tabs / grid

    private void refreshTabs() {
        if (tabRow == null) return;
        if (palette == null) palette = new TilePalette();
        palette.normalize();
        if (!palette.categories.contains(activeCategory)) activeCategory = palette.categories.get(0);
        tabRow.removeAllViews();
        for (int i = 0; i < palette.categories.size(); i++) {
            final String cat = palette.categories.get(i);
            final boolean on = cat.equals(activeCategory);
            LinearLayout tab = Ui.column(c);
            tab.setGravity(Gravity.CENTER_HORIZONTAL);
            tab.setPadding(dp(8), dp(6), dp(8), 0);
            tab.setBackground(Ui.ripple(0, dp(8)));
            TextView tv = Ui.text(c, cat, 12.5f, on ? NEON : Ui.TEXT_2);
            if (on) tv.setTypeface(Typeface.DEFAULT_BOLD);
            tv.setMaxLines(1);
            tab.addView(tv);
            View underline = new View(c);
            underline.setBackgroundColor(on ? NEON : 0x00000000);
            LinearLayout.LayoutParams ulp = new LinearLayout.LayoutParams(dp(36), Math.max(2, dp(2)));
            ulp.topMargin = dp(5);
            tab.addView(underline, ulp);
            tab.setOnClickListener(v -> {
                if (cat.equals(activeCategory)) return;
                activeCategory = cat;
                refreshTabs();
                refreshGrid();
                if (grid != null) grid.scrollToPosition(0);
            });
            LinearLayout.LayoutParams tlp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            tlp.setMargins(dp(2), 0, dp(2), 0);
            tabRow.addView(tab, tlp);
        }
        LinearLayout add = Ui.column(c);
        add.setGravity(Gravity.CENTER_HORIZONTAL);
        add.setPadding(dp(10), dp(6), dp(10), 0);
        add.setBackground(Ui.ripple(0, dp(8)));
        TextView plus = Ui.text(c, "+", 16, NEON);
        plus.setTypeface(Typeface.DEFAULT_BOLD);
        add.addView(plus);
        View ul = new View(c);
        LinearLayout.LayoutParams ulp2 = new LinearLayout.LayoutParams(dp(24), Math.max(2, dp(2)));
        ulp2.topMargin = dp(5);
        add.addView(ul, ulp2);
        add.setOnClickListener(v -> addCategoryDialog());
        LinearLayout.LayoutParams alp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        alp.setMargins(dp(2), 0, dp(2), 0);
        tabRow.addView(add, alp);
    }

    private boolean searching() {
        return searchQuery != null && !searchQuery.trim().isEmpty();
    }

    private void refreshGrid() {
        if (grid == null) return;
        shownAssets.clear();
        if (palette != null) {
            if (!searching()) {
                shownAssets.addAll(palette.byCategory(activeCategory));
            } else {
                String q = searchQuery.toLowerCase(Locale.ROOT);
                for (TileAsset a : palette.assets) {
                    if (a == null) continue;
                    String name = a.name == null ? "" : a.name.toLowerCase(Locale.ROOT);
                    String cat = a.category == null ? "" : a.category.toLowerCase(Locale.ROOT);
                    if (name.contains(q) || cat.contains(q)) shownAssets.add(a);
                }
            }
        }
        if (emptyHint != null) emptyHint.setVisibility(searching() && shownAssets.isEmpty() ? View.VISIBLE : View.GONE);
        adapter.notifyDataSetChanged();
    }

    private void addCategoryDialog() {
        Dialogs.input(c, Tr.t("tm_new_category", "Nueva categoría"), Tr.t("tm_category_name", "Nombre de la categoría"), "", value -> {
            String s = value == null ? "" : value.trim();
            if (s.isEmpty()) return Tr.t("emptyError", "Escribe un nombre");
            if (s.length() > 20) return Tr.t("tm_category_long", "Máximo 20 caracteres");
            for (String cat : palette.categories) if (cat.equalsIgnoreCase(s)) return Tr.t("tm_category_exists", "Ya existe esa categoría");
            return null;
        }, value -> {
            String s = value.trim();
            palette.categories.add(s);
            TileMapIO.savePalette(projectPath, palette);
            activeCategory = s;
            refreshTabs();
            refreshGrid();
            if (grid != null) grid.scrollToPosition(0);
        });
    }

    // ================================================================ menu

    private void showMainMenu(View anchor) {
        IconMenu m = new IconMenu(c);
        m.add(R.drawable.ic_lumina_new_file, NEON, Tr.t("tm_new_map", "Nuevo mapa"), this::newMapDialog);
        m.add(R.drawable.ic_lumina_folder_open, 0xFF64B5F6, Tr.t("tm_open_map", "Abrir mapa"), this::openMapDialog);
        m.add(R.drawable.ic_lumina_save, Ui.TEXT_2, Tr.t("save", "Guardar"), this::saveCurrent);
        m.add(R.drawable.ic_lumina_settings, Ui.TEXT_2, Tr.t("tm_map_settings", "Ajustes del mapa"), this::mapSettingsDialog);
        m.divider();
        m.add(R.drawable.ic_lumina_upload, 0xFFCE93D8, Tr.t("tm_import", "Importar imágenes"), this::startImport);
        m.add(R.drawable.ic_lumina_export, 0xFF64B5F6, Tr.t("tm_export", "Exportar TMX"), this::exportMap);
        m.add(R.drawable.ic_lumina_layer2d, NEON, Tr.t("tm_add_scene", "Añadir a la escena"), this::addToScene);
        m.add(R.drawable.ic_lumina_copy, NEON, Tr.t("tm_save_pattern", "Guardar selección como patrón"), this::savePattern);
        m.divider();
        m.add(R.drawable.ic_lumina_layers, 0xFF49C7D4, Tr.t("tm_layers_title", "Capas del mapa"), this::showLayersDialog);
        m.add(R.drawable.ic_lumina_fit, Ui.TEXT_2, Tr.t("tm_fit", "Ajustar vista"), () -> canvas.fit());
        m.show(anchor);
    }

    // ================================================================ import

    private static void deleteTree(File f) {
        if (f == null || !f.exists()) return;
        if (f.isDirectory()) {
            File[] children = f.listFiles();
            if (children != null) for (File ch : children) deleteTree(ch);
        }
        try { f.delete(); } catch (Throwable ignored) {}
    }

    private static void collectImages(File dir, ArrayList<File> out, int depth) {
        if (dir == null || depth > 6 || out.size() >= 120) return;
        File[] files = dir.listFiles();
        if (files == null) return;
        for (File f : files) {
            if (f == null || f.getName().startsWith(".")) continue;
            if (f.isDirectory()) collectImages(f, out, depth + 1);
            else if (TileMapIO.isImageFile(f)) out.add(f);
        }
    }

    private void startImport() {
        if (projectPath.isEmpty()) {
            Ui.toast(shell.activity(), Tr.t("ui_no_project", "No project open"));
            return;
        }
        if (importBusy) {
            Ui.toast(shell.activity(), Tr.t("tm_import_wait", "Termina la importación actual"));
            return;
        }
        final String project = projectPath;
        final File tmp = new File(project, ".tilemap_import");
        deleteTree(tmp);
        if (!tmp.mkdirs()) {
            Ui.toast(shell.activity(), Tr.t("tm_import_error", "No se pudo preparar la importación"));
            return;
        }
        importBusy = true;
        importAddedTotal = 0;
        importQueue.clear();
        importIndex = 0;
        shell.host().importFiles(tmp.getAbsolutePath(), () -> new Thread(() -> {
            final ArrayList<File> found = new ArrayList<>();
            collectImages(tmp, found, 0);
            Collections.sort(found, (a, b) -> a.getName().compareToIgnoreCase(b.getName()));
            Ui.ui(() -> {
                if (root == null) {
                    importBusy = false;
                    deleteTree(tmp);
                    return;
                }
                if (found.isEmpty()) {
                    importBusy = false;
                    deleteTree(tmp);
                    Ui.toast(shell.activity(), Tr.t("tm_import_none", "No se eligieron imágenes"));
                    return;
                }
                importQueue.clear();
                for (File f : found) importQueue.add(f.getAbsolutePath());
                importIndex = 0;
                processNextImport(project, tmp);
            });
        }, "lumina-tilemap-import").start());
    }

    private void processNextImport(final String project, final File tmp) {
        if (root == null) {
            importBusy = false;
            deleteTree(tmp);
            return;
        }
        if (importIndex >= importQueue.size()) {
            importBusy = false;
            deleteTree(tmp);
            if (importAddedTotal > 0) {
                Ui.toast(shell.activity(), Tr.t("tm_imported", "Importadas") + ": " + importAddedTotal);
            }
            return;
        }
        final File src = new File(importQueue.get(importIndex++));
        final String rel;
        try {
            rel = TileMapIO.copyImageIntoLibrary(project, src);
        } catch (Throwable t) {
            Ui.toast(shell.activity(), Tr.t("tm_import_bad", "No se pudo importar") + ": " + src.getName());
            root.postDelayed(() -> processNextImport(project, tmp), 80);
            return;
        }
        final File image = new File(project, rel);
        if (TileMapIO.imageSize(image) == null) {
            Ui.toast(shell.activity(), Tr.t("ui_tilemap_bad_image", "No se pudo leer la imagen") + ": " + src.getName());
            root.postDelayed(() -> processNextImport(project, tmp), 80);
            return;
        }
        String raw = src.getName();
        int dot = raw.lastIndexOf('.');
        final String baseName = dot > 0 ? raw.substring(0, dot) : raw;
        final Runnable next = () -> {
            if (root != null) root.postDelayed(() -> processNextImport(project, tmp), 160);
        };
        SheetImportDialog.show(c, image, regions -> {
            if (regions != null && !regions.isEmpty()) {
                int added = 0;
                for (int i = 0; i < regions.size(); i++) {
                    int[] r = regions.get(i);
                    if (r == null || r.length < 4) continue;
                    int w = r[2], h = r[3];
                    if (w <= 0 || h <= 0) continue;
                    added++;
                    TileAsset a = new TileAsset();
                    a.id = palette.nextAssetId();
                    a.name = palette.uniqueName(regions.size() > 1 ? baseName + "_" + added : baseName);
                    a.category = activeCategory;
                    a.image = rel;
                    a.sx = Math.max(0, r[0]);
                    a.sy = Math.max(0, r[1]);
                    a.sw = w;
                    a.sh = h;
                    a.tileW = w;
                    a.tileH = h;
                    a.solid = "Bloque".equals(activeCategory);
                    a.role = "";
                    a.autotile = false;
                    palette.assets.add(a);
                    selectedAssetId = a.id;
                    importAddedTotal++;
                }
                if (added > 0) {
                    palette.normalize();
                    TileMapIO.savePalette(project, palette);
                    if (canvas != null) canvas.setSelectedAssetId(selectedAssetId);
                    refreshTabs();
                    refreshGrid();
                }
            }
            next.run();
        }, next);
    }

    // ================================================================ export / scene

    private void exportMap() {
        if (doc == null) {
            Ui.toast(shell.activity(), Tr.t("tm_no_map_create", "Crea o abre un mapa primero"));
            return;
        }
        if (projectPath.isEmpty()) {
            Ui.toast(shell.activity(), Tr.t("ui_no_project", "No project open"));
            return;
        }
        if (exporting) {
            Ui.toast(shell.activity(), Tr.t("tm_export_wait", "Espera a que termine la exportación"));
            return;
        }
        final String project = projectPath;
        final TileMapDoc copy = doc.copy();
        final TilePalette paletteCopy = TileMapIO.copyPalette(palette);
        exporting = true;
        Ui.toast(shell.activity(), Tr.t("tm_exporting", "Exportando mapa..."));
        new Thread(() -> {
            final TileMapIO.ExportResult result = TileMapIO.export(project, copy, paletteCopy);
            Ui.ui(() -> {
                exporting = false;
                if (root == null) return;
                if (result == null || !result.ok) {
                    Ui.toast(shell.activity(), Tr.t("tm_export_error", "No se pudo exportar")
                            + (result == null || result.error == null || result.error.isEmpty() ? "" : ": " + result.error));
                    return;
                }
                refreshInfo();
                String text = Tr.t("tm_export_done", "Mapa exportado") + "\n\n"
                        + Tr.t("tm_tmx_file", "TMX") + ": " + result.tmxPath + "\n"
                        + Tr.t("tm_atlas_file", "Atlas") + ": " + result.atlasPath + "\n\n"
                        + Tr.t("tm_export_counts", "Teselas") + ": " + result.atlasTiles + " · "
                        + Tr.t("tm_colliders", "Colisionadores") + ": " + result.solidRects.size() + " · "
                        + Tr.t("tm_objects", "Objetos") + ": " + result.objects.size();
                Dialogs.longText(c, Tr.t("tm_export", "Exportar TMX"), text);
            });
        }, "lumina-tilemap-export").start();
    }

    private void addToScene() {
        if (doc == null) {
            Ui.toast(shell.activity(), Tr.t("tm_no_map_create", "Crea o abre un mapa primero"));
            return;
        }
        if (projectPath.isEmpty()) {
            Ui.toast(shell.activity(), Tr.t("ui_no_project", "No project open"));
            return;
        }
        if (addPending || exporting) {
            Ui.toast(shell.activity(), Tr.t("tm_wait", "Espera a que termine la operación"));
            return;
        }
        final String project = projectPath;
        final TileMapDoc copy = doc.copy();
        final TilePalette paletteCopy = TileMapIO.copyPalette(palette);
        addPending = true;
        Ui.toast(shell.activity(), Tr.t("tm_preparing_scene", "Preparando el mapa para la escena..."));
        new Thread(() -> {
            final TileMapIO.ExportResult result = TileMapIO.export(project, copy, paletteCopy);
            if (result == null || !result.ok) {
                Ui.ui(() -> {
                    addPending = false;
                    Ui.toast(shell.activity(), Tr.t("tm_export_error", "No se pudo exportar")
                            + (result == null || result.error == null || result.error.isEmpty() ? "" : ": " + result.error));
                });
                return;
            }
            Bridge.query(() -> TileMapScene.addToScene(copy, paletteCopy, result), r -> {
                addPending = false;
                if (root == null) return;
                if (r != null && r.ok) {
                    Ui.toast(shell.activity(), Tr.t("tm_added_scene", "Mapa añadido a la escena") + ": "
                            + r.mapElement + " · " + r.colliders + " " + Tr.t("tm_colliders", "colisionadores")
                            + " · " + r.objects + " " + Tr.t("tm_objects", "objetos"));
                } else {
                    Ui.toast(shell.activity(), Tr.t("tm_scene_error", "No se pudo añadir a la escena")
                            + (r == null || r.error == null || r.error.isEmpty() ? "" : ": " + r.error));
                }
            });
        }, "lumina-tilemap-scene").start();
    }

    // ================================================================ layers

    private void layerUiChanged(boolean save) {
        if (save) saveDocQuiet();
        if (canvas != null) {
            canvas.setPalette(palette, projectPath);
            canvas.setActiveLayer(activeLayer);
        }
        refreshInfo();
        refreshUndoButtons();
    }

    private void showLayerMenu(View anchor) {
        if (doc == null) {
            Ui.toast(shell.activity(), Tr.t("tm_no_map_create", "Crea o abre un mapa primero"));
            return;
        }
        doc.normalize();
        IconMenu m = new IconMenu(c);
        for (final TileLayer l : doc.layers) {
            if (l == null) continue;
            int icon = l.isObjects() ? R.drawable.ic_lumina_group
                    : l.isCollision() ? R.drawable.ic_lumina_collider : R.drawable.ic_lumina_grid;
            int color = l.name.equals(activeLayer) ? NEON
                    : l.isCollision() ? 0xFFFFB74D : l.isObjects() ? 0xFFE879F9 : 0xFF49C7D4;
            String label = l.name + (l.visible ? "" : " · " + Tr.t("tm_hidden", "oculta"));
            m.add(icon, color, label, () -> {
                activeLayer = l.name;
                if (!l.visible) {
                    pushUndo();
                    l.visible = true;
                    saveDocQuiet();
                }
                if (canvas != null) {
                    canvas.setActiveLayer(activeLayer);
                    canvas.setPalette(palette, projectPath);
                }
                refreshInfo();
                refreshUndoButtons();
            });
        }
        m.divider();
        final TileLayer active = doc.layer(activeLayer);
        if (active != null) {
            if (!active.isObjects()) {
                m.add(R.drawable.ic_lumina_copy, 0xFF49C7D4, Tr.t("tm_dup_layer", "Duplicar capa"), () -> duplicateLayer(active));
            }
            m.add(R.drawable.ic_lumina_backspace, 0xFFFFB74D, Tr.t("tm_clear_layer", "Limpiar capa"), () -> clearLayerDialog(active, null));
            m.divider();
        }
        m.add(R.drawable.ic_lumina_layers, NEON, Tr.t("tm_layers_manage", "Gestionar capas..."), this::showLayersDialog);
        m.add(R.drawable.ic_lumina_fit, Ui.TEXT_2, Tr.t("tm_fit", "Ajustar vista"), () -> canvas.fit());
        m.show(anchor);
    }

    private void showLayersDialog() {
        if (doc == null) {
            Ui.toast(shell.activity(), Tr.t("tm_no_map_create", "Crea o abre un mapa primero"));
            return;
        }
        doc.normalize();
        final LinearLayout box = Ui.column(c);
        box.setPadding(dp(16), dp(6), dp(16), 0);
        ScrollView scroll = new ScrollView(c);
        scroll.addView(box);
        final AlertDialog d = new AlertDialog.Builder(c)
                .setTitle(Tr.t("tm_layers_title", "Capas del mapa"))
                .setView(scroll)
                .setPositiveButton(Tr.t("tm_add_layer", "Añadir capa"), null)
                .setNegativeButton(Tr.t("close", "Cerrar"), null)
                .create();
        final Runnable[] rebuild = new Runnable[1];
        rebuild[0] = () -> {
            box.removeAllViews();
            TextView hint = Ui.text(c, Tr.t("tm_layers_hint", "Toca una capa para editarla. El ojo la muestra u oculta."), 11.5f, Ui.TEXT_3);
            hint.setPadding(dp(2), 0, dp(2), dp(8));
            box.addView(hint);
            if (doc == null) return;
            for (int i = 0; i < doc.layers.size(); i++) {
                final TileLayer l = doc.layers.get(i);
                if (l == null) continue;
                final boolean active = l.name.equals(activeLayer);
                LinearLayout row = Ui.row(c);
                row.setPadding(dp(4), dp(5), dp(4), dp(5));
                row.setBackground(Ui.ripple(active ? NEON_SOFT : 0, dp(8)));
                ImageView eye = Ui.smallIcon(c, l.visible ? R.drawable.ic_lumina_visible : R.drawable.ic_lumina_visible_off,
                        l.visible ? NEON : Ui.TEXT_3, 20);
                eye.setPadding(dp(5), dp(5), dp(5), dp(5));
                eye.setBackground(Ui.ripple(0, dp(12)));
                eye.setContentDescription(Tr.t("tm_toggle_layer", "Mostrar u ocultar capa"));
                eye.setOnClickListener(v -> {
                    pushUndo();
                    l.visible = !l.visible;
                    saveDocQuiet();
                    layerUiChanged(false);
                    rebuild[0].run();
                });
                row.addView(eye);
                ImageView typeIcon = Ui.smallIcon(c,
                        l.isObjects() ? R.drawable.ic_lumina_group
                                : l.isCollision() ? R.drawable.ic_lumina_collider : R.drawable.ic_lumina_grid,
                        l.isCollision() ? 0xFFFFB74D : l.isObjects() ? 0xFFE879F9 : 0xFF49C7D4, 18);
                LinearLayout.LayoutParams tilp = new LinearLayout.LayoutParams(dp(18), dp(18));
                tilp.setMargins(dp(4), 0, dp(6), 0);
                row.addView(typeIcon, tilp);
                LinearLayout texts = Ui.column(c);
                TextView nm = Ui.text(c, l.name + (active ? "  ●" : ""), 13.5f, active ? NEON : Ui.TEXT);
                if (active) nm.setTypeface(Typeface.DEFAULT_BOLD);
                String typeLabel = l.isObjects() ? Tr.t("tm_type_objects", "Objetos")
                        : l.isCollision() ? Tr.t("tm_type_collision", "Colisión") : Tr.t("tm_type_tiles", "Teselas");
                TextView tp = Ui.text(c, typeLabel + " · " + (l.visible ? Tr.t("tm_visible", "visible") : Tr.t("tm_hidden", "oculta"))
                        + " · " + l.usedCells() + " " + Tr.t("tm_cells", "celdas"), 10.5f, Ui.TEXT_3);
                texts.addView(nm);
                texts.addView(tp);
                row.addView(texts, Ui.weight(1));
                boolean builtin = l.name.equals(TileMapDoc.L_TERRAIN) || l.name.equals(TileMapDoc.L_DECO)
                        || l.name.equals(TileMapDoc.L_COLLISION) || l.name.equals(TileMapDoc.L_OBJECTS);
                if (!l.isObjects()) {
                    ImageView dup = Ui.smallIcon(c, R.drawable.ic_lumina_copy, Ui.TEXT_2, 17);
                    dup.setPadding(dp(6), dp(6), dp(6), dp(6));
                    dup.setBackground(Ui.ripple(0, dp(12)));
                    dup.setContentDescription(Tr.t("tm_dup_layer", "Duplicar capa"));
                    dup.setOnClickListener(v -> {
                        duplicateLayer(l);
                        rebuild[0].run();
                    });
                    row.addView(dup);
                }
                ImageView clearBtn = Ui.smallIcon(c, R.drawable.ic_lumina_backspace, 0xFFFFB74D, 17);
                clearBtn.setPadding(dp(6), dp(6), dp(6), dp(6));
                clearBtn.setBackground(Ui.ripple(0, dp(12)));
                clearBtn.setContentDescription(Tr.t("tm_clear_layer", "Limpiar capa"));
                clearBtn.setOnClickListener(v -> clearLayerDialog(l, rebuild[0]));
                row.addView(clearBtn);
                if (!builtin) {
                    ImageView del = Ui.smallIcon(c, R.drawable.ic_lumina_delete, Ui.DANGER, 18);
                    del.setPadding(dp(6), dp(6), dp(6), dp(6));
                    del.setBackground(Ui.ripple(0, dp(12)));
                    del.setContentDescription(Tr.t("delete", "Eliminar"));
                    del.setOnClickListener(v -> Dialogs.confirm(c, Tr.t("delete", "Eliminar"),
                            Tr.t("tm_delete_layer_q", "¿Eliminar esta capa?") + "\n" + l.name,
                            Tr.t("delete", "Eliminar"), () -> {
                                pushUndo();
                                doc.layers.remove(l);
                                if (activeLayer.equals(l.name)) activeLayer = TileMapDoc.L_TERRAIN;
                                saveDocQuiet();
                                layerUiChanged(false);
                                rebuild[0].run();
                            }));
                    row.addView(del);
                }
                row.setOnClickListener(v -> {
                    activeLayer = l.name;
                    if (!l.visible) {
                        pushUndo();
                        l.visible = true;
                        saveDocQuiet();
                    }
                    layerUiChanged(false);
                    rebuild[0].run();
                });
                box.addView(row, Ui.matchWrap());
            }
        };
        rebuild[0].run();
        d.setOnShowListener(x -> d.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(v -> addLayerDialog(rebuild[0])));
        d.show();
    }

    private void addLayerDialog(final Runnable rebuild) {
        if (doc == null) return;
        Dialogs.input(c, Tr.t("tm_add_layer", "Añadir capa"),
                Tr.t("tm_add_layer_hint", "Nombre de la nueva capa de teselas"), "Capa", value -> {
                    String s = value == null ? "" : value.trim();
                    if (s.isEmpty()) return Tr.t("emptyError", "Escribe un nombre");
                    if (s.length() > 24) return Tr.t("tm_layer_long", "Máximo 24 caracteres");
                    if (doc.layer(s) != null) return Tr.t("tm_layer_exists", "Ya existe una capa con ese nombre");
                    return null;
                }, value -> {
                    String s = value.trim();
                    pushUndo();
                    TileLayer nl = new TileLayer(s, "tiles");
                    nl.ensure(doc.width, doc.height);
                    int at = 0;
                    while (at < doc.layers.size() && doc.layers.get(at) != null && doc.layers.get(at).isTiles()) at++;
                    doc.layers.add(at, nl);
                    activeLayer = nl.name;
                    saveDocQuiet();
                    layerUiChanged(false);
                    if (rebuild != null) rebuild.run();
                });
    }

    private void duplicateLayer(final TileLayer src) {
        if (doc == null || src == null) return;
        if (src.isObjects()) {
            Ui.toast(shell.activity(), Tr.t("tm_dup_objects_no", "La capa de objetos no se puede duplicar"));
            return;
        }
        pushUndo();
        TileLayer copy = doc.duplicateLayer(src, Tr.t("tm_layer_copy", "copia"));
        if (copy == null) {
            refreshUndoButtons();
            return;
        }
        activeLayer = copy.name;
        saveDocQuiet();
        layerUiChanged(false);
        Ui.toast(shell.activity(), Tr.t("tm_layer_duplicated", "Capa duplicada") + ": " + copy.name);
    }

    private void clearLayerDialog(final TileLayer l, final Runnable rebuild) {
        if (doc == null || l == null) return;
        int used = l.usedCells();
        StringBuilder msg = new StringBuilder(Tr.t("tm_clear_layer_q", "¿Vaciar esta capa?"));
        msg.append('\n').append(l.name);
        if (used > 0) msg.append('\n').append(used).append(' ').append(Tr.t("tm_cells", "celdas"));
        Dialogs.confirm(c, Tr.t("tm_clear_layer", "Limpiar capa"), msg.toString(),
                Tr.t("tm_clear", "Limpiar"), () -> {
                    pushUndo();
                    l.clearAll();
                    saveDocQuiet();
                    layerUiChanged(false);
                    if (canvas != null) canvas.setPalette(palette, projectPath);
                    refreshGrid();
                    if (rebuild != null) rebuild.run();
                    Ui.toast(shell.activity(), Tr.t("tm_layer_cleared", "Capa vaciada"));
                });
    }

    // ================================================================ asset settings / delete

    private Spinner spinner(String[] labels, int selected) {
        Spinner s = new Spinner(c);
        ArrayAdapter<String> a = new ArrayAdapter<String>(c, android.R.layout.simple_spinner_item, labels);
        a.setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item);
        s.setAdapter(a);
        s.setSelection(Math.max(0, Math.min(selected, labels.length - 1)));
        return s;
    }

    // ================================================================ stamps ("patrones")

    /** Saves the current Mover selection as a reusable stamp in the {@code Patrones} palette category. */
    private void savePattern() {
        if (doc == null) {
            Ui.toast(shell.activity(), Tr.t("tm_no_map_create", "Crea o abre un mapa primero"));
            return;
        }
        if (canvas == null) return;
        final TilePattern pattern = canvas.copySelection();
        if (pattern == null) {
            Ui.toast(shell.activity(), Tr.t("tm_pattern_empty",
                    "Selecciona una zona con la herramienta Mover y vuelve a intentarlo"));
            return;
        }
        final String base = Tr.t("tm_pattern", "Patrón");
        Dialogs.input(c, Tr.t("tm_save_pattern", "Guardar selección como patrón"),
                Tr.t("tm_pattern_name_field", "Nombre del patrón"), palette.uniqueName(base), value -> {
                    String s = value == null ? "" : value.trim();
                    if (s.isEmpty()) return Tr.t("emptyError", "Escribe un nombre");
                    if (s.length() > 32) return Tr.t("tm_category_long", "Máximo 32 caracteres");
                    return null;
                }, value -> {
                    TileAsset a = new TileAsset();
                    a.id = palette.nextAssetId();
                    a.name = palette.uniqueName(value.trim());
                    a.category = PATTERN_CATEGORY;
                    a.image = "";
                    a.tileW = doc == null ? 16 : doc.tileW;
                    a.tileH = doc == null ? 16 : doc.tileH;
                    a.pattern = pattern.copy();
                    if (!palette.categories.contains(PATTERN_CATEGORY)) palette.categories.add(PATTERN_CATEGORY);
                    palette.assets.add(a);
                    palette.normalize();
                    TileMapIO.savePalette(projectPath, palette);
                    activeCategory = PATTERN_CATEGORY;
                    selectedAssetId = a.id;
                    if (canvas != null) {
                        canvas.setPalette(palette, projectPath);
                        canvas.setSelectedAssetId(a.id);
                    }
                    selectTool(TileCanvasView.TOOL_PAINT);
                    refreshTabs();
                    refreshGrid();
                    refreshInfo();
                    if (grid != null) grid.scrollToPosition(0);
                    Ui.toast(shell.activity(), Tr.t("tm_pattern_saved", "Patrón guardado")
                            + " · " + pattern.w + "×" + pattern.h);
                });
    }

    /** Stamp settings: rename / move category / delete (the picture comes from the pattern cells, not a crop). */
    private void editPatternAsset(final TileAsset asset) {
        if (asset == null || asset.pattern == null) return;
        LinearLayout col = Ui.column(c);
        col.setPadding(dp(18), dp(4), dp(18), 0);
        final EditText name = dialogField(col, Tr.t("tm_asset_name", "Nombre"), asset.name, false);

        TextView catLabel = Ui.text(c, Tr.t("tm_category", "Categoría"), 11.5f, Ui.TEXT_3);
        catLabel.setPadding(0, dp(7), 0, dp(2));
        col.addView(catLabel);
        final Spinner cat = spinner(palette.categories.toArray(new String[0]),
                Math.max(0, palette.categories.indexOf(asset.category)));
        col.addView(cat, Ui.matchWrap());

        TextView info = Ui.text(c, Tr.t("tm_pattern_info", "Patrón de teselas") + " · "
                + asset.pattern.w + "×" + asset.pattern.h, 11.5f, Ui.TEXT_3);
        info.setPadding(0, dp(9), 0, 0);
        col.addView(info);

        ScrollView scroll = new ScrollView(c);
        scroll.addView(col);
        final AlertDialog d = new AlertDialog.Builder(c)
                .setTitle(Tr.t("tm_pattern", "Patrón"))
                .setView(scroll)
                .setPositiveButton(Tr.t("save", "Guardar"), null)
                .setNeutralButton(Tr.t("delete", "Eliminar"), null)
                .setNegativeButton(Tr.t("cancel", "Cancelar"), null)
                .create();
        d.setOnShowListener(x -> {
            d.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(v -> {
                String nm = name.getText().toString().trim();
                if (nm.isEmpty()) { name.setError(Tr.t("emptyError", "Escribe un nombre")); return; }
                String category = cat.getSelectedItem() == null ? asset.category : cat.getSelectedItem().toString();
                if (category == null || category.trim().isEmpty()) category = palette.categories.get(0);
                asset.name = palette.uniqueName(nm, asset.id);
                asset.category = category;
                if (!palette.categories.contains(asset.category)) palette.categories.add(asset.category);
                palette.normalize();
                TileMapIO.savePalette(projectPath, palette);
                activeCategory = asset.category;
                refreshTabs();
                refreshGrid();
                refreshInfo();
                d.dismiss();
                Ui.toast(shell.activity(), Tr.t("tm_asset_saved", "Asset actualizado"));
            });
            d.getButton(AlertDialog.BUTTON_NEUTRAL).setOnClickListener(v -> {
                d.dismiss();
                deleteAsset(asset);
            });
        });
        d.show();
    }

    private void editAsset(final TileAsset asset) {
        if (asset == null) return;
        if (asset.pattern != null) {
            editPatternAsset(asset);
            return;
        }
        LinearLayout col = Ui.column(c);
        col.setPadding(dp(18), dp(4), dp(18), 0);
        final EditText name = dialogField(col, Tr.t("tm_asset_name", "Nombre"), asset.name, false);

        TextView catLabel = Ui.text(c, Tr.t("tm_category", "Categoría"), 11.5f, Ui.TEXT_3);
        catLabel.setPadding(0, dp(7), 0, dp(2));
        col.addView(catLabel);
        final Spinner cat = spinner(palette.categories.toArray(new String[0]), Math.max(0, palette.categories.indexOf(asset.category)));
        col.addView(cat, Ui.matchWrap());

        final String[] roleValues = {"", "player", "enemy", "chest", "flag", "item", "spawn"};
        String[] roleLabels = {
                Tr.t("tm_role_none", "Sin rol"),
                Tr.t("tm_role_player", "Jugador (player)"),
                Tr.t("tm_role_enemy", "Enemigo (enemy)"),
                Tr.t("tm_role_chest", "Cofre (chest)"),
                Tr.t("tm_role_flag", "Meta / bandera (flag)"),
                Tr.t("tm_role_item", "Objeto recogible (item)"),
                Tr.t("tm_role_spawn", "Punto de aparición (spawn)")
        };
        int roleSel = 0;
        for (int i = 0; i < roleValues.length; i++) if (roleValues[i].equals(asset.role)) { roleSel = i; break; }
        TextView roleLabel = Ui.text(c, Tr.t("tm_role", "Rol del objeto"), 11.5f, Ui.TEXT_3);
        roleLabel.setPadding(0, dp(7), 0, dp(2));
        col.addView(roleLabel);
        final Spinner role = spinner(roleLabels, roleSel);
        col.addView(role, Ui.matchWrap());

        final CheckBox solid = new CheckBox(c);
        solid.setText(Tr.t("tm_solid", "Sólido (bloquea el paso)"));
        solid.setTextColor(Ui.TEXT);
        solid.setChecked(asset.solid);
        col.addView(solid, Ui.matchWrap());
        final CheckBox auto = new CheckBox(c);
        auto.setText(Tr.t("tm_autotile", "Autotile 4×4 (16 variantes)"));
        auto.setTextColor(Ui.TEXT);
        auto.setChecked(asset.autotile);
        col.addView(auto, Ui.matchWrap());

        final EditText sx = dialogField(col, Tr.t("tm_sx", "Recorte X (px)"), String.valueOf(asset.sx), true);
        final EditText sy = dialogField(col, Tr.t("tm_sy", "Recorte Y (px)"), String.valueOf(asset.sy), true);
        final EditText sw = dialogField(col, Tr.t("tm_sw", "Ancho del recorte"), String.valueOf(asset.sw), true);
        final EditText sh = dialogField(col, Tr.t("tm_sh", "Alto del recorte"), String.valueOf(asset.sh), true);
        final EditText tw = dialogField(col, Tr.t("tm_cell_w", "Ancho de celda"), String.valueOf(asset.tileW), true);
        final EditText th = dialogField(col, Tr.t("tm_cell_h", "Alto de celda"), String.valueOf(asset.tileH), true);
        TextView path = Ui.text(c, asset.image, 10.5f, Ui.TEXT_3);
        path.setPadding(0, dp(8), 0, 0);
        path.setMaxLines(2);
        path.setEllipsize(TextUtils.TruncateAt.MIDDLE);
        col.addView(path);

        ScrollView scroll = new ScrollView(c);
        scroll.addView(col);
        final AlertDialog d = new AlertDialog.Builder(c)
                .setTitle(Tr.t("tm_asset_settings", "Ajustes del asset"))
                .setView(scroll)
                .setPositiveButton(Tr.t("save", "Guardar"), null)
                .setNeutralButton(Tr.t("delete", "Eliminar"), null)
                .setNegativeButton(Tr.t("cancel", "Cancelar"), null)
                .create();
        d.setOnShowListener(x -> {
            d.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(v -> {
                String nm = name.getText().toString().trim();
                if (nm.isEmpty()) { name.setError(Tr.t("emptyError", "Escribe un nombre")); return; }
                int nsx = parseInt(sx, -1), nsy = parseInt(sy, -1), nsw = parseInt(sw, 0), nsh = parseInt(sh, 0);
                int ntw = parseInt(tw, 0), nth = parseInt(th, 0);
                if (nsx < 0) { sx.setError("0+"); return; }
                if (nsy < 0) { sy.setError("0+"); return; }
                if (nsw < 1) { sw.setError("1+"); return; }
                if (nsh < 1) { sh.setError("1+"); return; }
                if (ntw < 1) { tw.setError("1+"); return; }
                if (nth < 1) { th.setError("1+"); return; }
                asset.name = nm;
                String category = cat.getSelectedItem() == null ? asset.category : cat.getSelectedItem().toString();
                if (category == null || category.trim().isEmpty()) category = palette.categories.get(0);
                asset.category = category;
                int ri = role.getSelectedItemPosition();
                asset.role = ri >= 0 && ri < roleValues.length ? roleValues[ri] : "";
                asset.solid = solid.isChecked();
                asset.autotile = auto.isChecked();
                asset.sx = nsx;
                asset.sy = nsy;
                asset.sw = nsw;
                asset.sh = nsh;
                asset.tileW = ntw;
                asset.tileH = nth;
                if (!palette.categories.contains(asset.category)) palette.categories.add(asset.category);
                palette.normalize();
                TileMapIO.savePalette(projectPath, palette);
                activeCategory = asset.category;
                if (canvas != null) {
                    canvas.setPalette(palette, projectPath);
                    canvas.setSelectedAssetId(selectedAssetId);
                }
                refreshTabs();
                refreshGrid();
                refreshInfo();
                d.dismiss();
                Ui.toast(shell.activity(), Tr.t("tm_asset_saved", "Asset actualizado"));
            });
            d.getButton(AlertDialog.BUTTON_NEUTRAL).setOnClickListener(v -> {
                d.dismiss();
                deleteAsset(asset);
            });
        });
        d.show();
    }

    private void deleteAsset(final TileAsset asset) {
        if (asset == null) return;
        Dialogs.confirm(c, Tr.t("delete", "Eliminar"),
                Tr.t("tm_delete_asset_q", "¿Eliminar este asset de la paleta y del mapa?") + "\n" + asset.name,
                Tr.t("delete", "Eliminar"), () -> {
                    palette.assets.remove(asset);
                    if (selectedAssetId.equals(asset.id)) selectedAssetId = "";
                    if (doc != null) {
                        HashSet<String> ids = new HashSet<>();
                        ids.add(asset.id);
                        doc.removeAssetReferences(ids);
                        saveDocQuiet();
                    }
                    palette.normalize();
                    TileMapIO.savePalette(projectPath, palette);
                    if (canvas != null) {
                        canvas.setSelectedAssetId(selectedAssetId);
                        canvas.setPalette(palette, projectPath);
                    }
                    refreshTabs();
                    refreshGrid();
                    refreshInfo();
                    refreshUndoButtons();
                    Ui.toast(shell.activity(), Tr.t("tm_asset_deleted", "Asset eliminado"));
                });
    }

    private void selectAsset(TileAsset a) {
        if (a == null) return;
        selectedAssetId = a.id;
        if (a.isObject()) {
            activeLayer = TileMapDoc.L_OBJECTS;
            if (canvas != null) canvas.setActiveLayer(activeLayer);
        } else if (TileMapDoc.L_OBJECTS.equals(activeLayer)) {
            activeLayer = TileMapDoc.L_TERRAIN;
            if (canvas != null) canvas.setActiveLayer(activeLayer);
        }
        if (canvas != null) canvas.setSelectedAssetId(a.id);
        refreshInfo();
        adapter.notifyDataSetChanged();
    }

    private boolean startAssetDrag(View view, TileAsset a) {
        if (a == null) return false;
        ClipData data = ClipData.newPlainText("tileasset:" + a.name, "tile:" + a.id);
        View.DragShadowBuilder shadow = new View.DragShadowBuilder(view);
        view.startDragAndDrop(data, shadow, null, 0);
        return true;
    }

    // ================================================================ palette adapter

    private class AssetHolder extends RecyclerView.ViewHolder {
        final FrameLayout outer;
        final LinearLayout card;
        final FrameLayout thumbWrap;
        final ImageView thumb, gear;
        final TextView name;

        AssetHolder(FrameLayout outer, LinearLayout card, FrameLayout thumbWrap, ImageView thumb, ImageView gear, TextView name) {
            super(outer);
            this.outer = outer;
            this.card = card;
            this.thumbWrap = thumbWrap;
            this.thumb = thumb;
            this.gear = gear;
            this.name = name;
        }
    }

    private class AssetAdapter extends RecyclerView.Adapter<AssetHolder> {
        @NonNull
        @Override
        public AssetHolder onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
            Context pc = parent.getContext();
            FrameLayout outer = new FrameLayout(pc);
            outer.setPadding(Ui.dp(pc, 3), Ui.dp(pc, 3), Ui.dp(pc, 3), Ui.dp(pc, 3));
            LinearLayout card = Ui.column(pc);
            card.setGravity(Gravity.CENTER_HORIZONTAL);
            card.setPadding(Ui.dp(pc, 3), Ui.dp(pc, 3), Ui.dp(pc, 3), Ui.dp(pc, 5));
            outer.addView(card, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

            FrameLayout thumbWrap = new FrameLayout(pc);
            thumbWrap.setBackground(Ui.rounded(0xFF11161B, Ui.dp(pc, 7)));
            card.addView(thumbWrap, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, Ui.dp(pc, 54)));
            ImageView thumb = new ImageView(pc);
            thumb.setScaleType(ImageView.ScaleType.CENTER_INSIDE);
            thumb.setPadding(Ui.dp(pc, 2), Ui.dp(pc, 2), Ui.dp(pc, 2), Ui.dp(pc, 2));
            thumbWrap.addView(thumb, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

            ImageView gear = Ui.smallIcon(pc, R.drawable.ic_lumina_settings, 0xCCE6E8EB, 12);
            gear.setPadding(Ui.dp(pc, 5), Ui.dp(pc, 5), Ui.dp(pc, 5), Ui.dp(pc, 5));
            gear.setBackground(Ui.ripple(0x99000000, Ui.dp(pc, 11)));
            gear.setContentDescription(Tr.t("tm_asset_settings", "Ajustes del asset"));
            FrameLayout.LayoutParams glp = new FrameLayout.LayoutParams(Ui.dp(pc, 22), Ui.dp(pc, 22), Gravity.TOP | Gravity.END);
            thumbWrap.addView(gear, glp);

            TextView name = Ui.text(pc, "", 9.5f, Ui.TEXT_2);
            name.setGravity(Gravity.CENTER);
            name.setMaxLines(1);
            name.setEllipsize(TextUtils.TruncateAt.END);
            name.setPadding(0, Ui.dp(pc, 3), 0, 0);
            card.addView(name, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

            AssetHolder h = new AssetHolder(outer, card, thumbWrap, thumb, gear, name);
            outer.setLayoutParams(new RecyclerView.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
            return h;
        }

        @Override
        public void onBindViewHolder(@NonNull AssetHolder h, int position) {
            int offset = searching() || PATTERN_CATEGORY.equals(activeCategory) ? 0 : 1;
            if (offset == 1 && position == 0) {
                h.card.setBackground(Ui.rounded(Ui.SURFACE_2, Ui.dp(c, 8), 0x5542E6A0, Math.max(1, Ui.dp(c, 1))));
                h.thumbWrap.setBackground(Ui.rounded(0xFF11161B, Ui.dp(c, 7)));
                h.thumb.setImageTintList(ColorStateList.valueOf(NEON));
                h.thumb.setImageResource(R.drawable.ic_lumina_add);
                h.thumb.setPadding(Ui.dp(c, 14), Ui.dp(c, 14), Ui.dp(c, 14), Ui.dp(c, 14));
                h.gear.setVisibility(View.GONE);
                h.name.setText(Tr.t("tm_import_card", "Importar"));
                h.name.setTextColor(NEON);
                h.outer.setOnClickListener(v -> startImport());
                h.outer.setOnLongClickListener(null);
                return;
            }
            int index = position - offset;
            if (index < 0 || index >= shownAssets.size()) return;
            final TileAsset a = shownAssets.get(index);
            boolean sel = a.id != null && a.id.equals(selectedAssetId);
            h.card.setBackground(Ui.rounded(sel ? 0x2642E6A0 : 0xFF20262B, Ui.dp(c, 8),
                    sel ? NEON : 0xFF2E3840, Math.max(1, Ui.dp(c, 1))));
            h.thumbWrap.setBackground(Ui.rounded(0xFF11161B, Ui.dp(c, 7)));
            h.thumb.setImageTintList(null);
            h.thumb.setPadding(Ui.dp(c, 2), Ui.dp(c, 2), Ui.dp(c, 2), Ui.dp(c, 2));
            android.graphics.Bitmap bmp = a.pattern != null
                    ? TileMapIO.patternBitmap(projectPath, palette, a)
                    : TileMapIO.regionBitmap(projectPath, a, a.autotile ? 0 : -1);
            if (bmp != null) h.thumb.setImageBitmap(bmp);
            else {
                h.thumb.setImageResource(R.drawable.ic_lumina_image);
                h.thumb.setImageTintList(ColorStateList.valueOf(Ui.TEXT_3));
            }
            h.gear.setVisibility(View.VISIBLE);
            h.name.setText(a.name == null ? "" : a.name);
            h.name.setTextColor(sel ? 0xFFEFFFF7 : Ui.TEXT_2);
            h.outer.setOnClickListener(v -> selectAsset(a));
            h.gear.setOnClickListener(v -> editAsset(a));
            h.outer.setOnLongClickListener(v -> startAssetDrag(v, a));
        }

        @Override
        public int getItemCount() {
            return shownAssets.size() + (searching() || PATTERN_CATEGORY.equals(activeCategory) ? 0 : 1);
        }
    }
}
