package com.lumina.engine.ui.modeling;

import android.app.Activity;
import android.content.Intent;
import android.content.res.ColorStateList;
import android.graphics.Typeface;
import android.opengl.GLSurfaceView;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.text.InputType;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.widget.CheckBox;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.SeekBar;
import android.widget.TextView;
import android.widget.Toast;

import androidx.appcompat.app.AlertDialog;
import androidx.appcompat.app.AppCompatActivity;

import com.lumina.engine.R;
import com.lumina.engine.ui.Dialogs;
import com.lumina.engine.ui.FilePickerDialog;
import com.lumina.engine.ui.Tr;
import com.lumina.engine.ui.Ui;

import java.io.File;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.HashMap;
import java.util.Locale;
import java.util.Map;
import java.util.function.Supplier;

/**
 * Full-screen modeling studio: empty 3D scene with floor grid and axes, orbit/pan/zoom camera,
 * object selection and transforms, mesh edit mode (vertex, edge and face), scene files and the
 * Add menu with search and compact categories.
 */
public class ModelingStudioActivity extends AppCompatActivity {
    private static final int GL_BACKGROUND = 0xFF14171B;
    private static final String EXTRA_PROJECT_PATH = "project_path";

    private GLSurfaceView glView;
    private StudioRenderer renderer;
    private FrameLayout root;
    private TextView sceneSubtitle;
    private TextView gestureHint;
    private TextView viewLabel;
    private ImageView viewButton;
    private LinearLayout gridButton;
    private LinearLayout transformBar;
    private LinearLayout editBar;
    private LinearLayout editButtonChip;
    private LinearLayout duplicateButton;
    private LinearLayout deleteButton;
    private LinearLayout snapButton;
    private ImageView undoButton;
    private ImageView redoButton;
    private ImageView playButton;
    private LinearLayout timelineBar;
    private SeekBar timelineSeek;
    private TextView timelineLabel;
    private LinearLayout loopChip;
    private AddMenuOverlay addMenu;
    private AlertDialog outlinerDialog;
    private final Handler uiHandler = new Handler(Looper.getMainLooper());
    private Runnable animationTick;
    private boolean tickScheduled;

    private final HashMap<StudioTransform.Mode, LinearLayout> modeButtons = new HashMap<>();
    private final HashMap<StudioTransform.Axis, LinearLayout> axisButtons = new HashMap<>();
    private final HashMap<StudioEdit.Element, LinearLayout> elementButtons = new HashMap<>();
    private StudioTransform.Mode transformMode = StudioTransform.Mode.NONE;
    private StudioTransform.Axis transformAxis = StudioTransform.Axis.FREE;
    private StudioEdit.Element editElement = StudioEdit.Element.VERTEX;

    private boolean gridVisible = true;
    private boolean hintHidden;
    private boolean editing;
    private int objectCount;
    private int selectedElementIndex = -1;
    private StudioPrimitive selectedPrimitive;
    private StudioObject selectedSnapshot;
    private String selectedTitle;
    private String sceneName = "";
    private String projectPath = "";
    private int touchSlop;
    private int pickRadiusPx;

    private int activePointerId = -1;
    private float downX, downY;
    private float lastX, lastY, lastMidX, lastMidY, lastSpan;
    private boolean multiTouch;
    private boolean touchMoved;
    private boolean transformHistoryRecorded;
    private boolean snapping;
    private boolean animationPlaying;
    private float animationTime;
    private float animationDuration = 5f;
    private boolean animationLoop = true;
    private int keyframeCount;
    private int selectedIndex = -1;
    private int viewMode = StudioRenderer.VIEW_PERSPECTIVE;
    private boolean suppressTimeline;

    public static void open(Activity from) {
        open(from, "");
    }

    public static void open(Activity from, String projectPath) {
        if (from == null) return;
        Intent intent = new Intent(from, ModelingStudioActivity.class);
        if (projectPath != null && !projectPath.isEmpty()) {
            intent.putExtra(EXTRA_PROJECT_PATH, projectPath);
        }
        from.startActivity(intent);
    }

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        Tr.init(this);
        touchSlop = Ui.dp(this, 8);
        pickRadiusPx = Ui.dp(this, 22);
        Intent intent = getIntent();
        projectPath = intent == null ? "" : intent.getStringExtra(EXTRA_PROJECT_PATH);
        if (projectPath == null) projectPath = "";
        renderer = new StudioRenderer();
        renderer.setPointScale(getResources().getDisplayMetrics().density);
        renderer.setProjectPath(projectPath);
        renderer.setRenderErrorListener(detail -> runOnUiThread(() -> {
            if (isFinishing() || isDestroyed()) return;
            String base = Tr.t("studio_render_error", "No se pudo dibujar la vista 3D");
            toast(detail == null || detail.isEmpty() ? base : base + ": " + detail);
        }));
        renderer.ensureStartupScene();

        root = new FrameLayout(this);
        root.setBackgroundColor(GL_BACKGROUND);

        glView = new GLSurfaceView(this);
        glView.setEGLContextClientVersion(2);
        glView.setEGLConfigChooser(8, 8, 8, 8, 16, 0);
        glView.setRenderer(renderer);
        glView.setRenderMode(GLSurfaceView.RENDERMODE_WHEN_DIRTY);
        glView.setPreserveEGLContextOnPause(true);
        glView.setContentDescription(Tr.t("studio_viewport", "Vista 3D"));
        glView.setOnTouchListener(this::onViewportTouch);
        root.addView(glView, Ui.match());

        buildOverlayControls();

        setContentView(root);
        Ui.insets(this, GL_BACKGROUND);
        refreshSceneLabels();
        updateTimelineUi();
        applyState(renderer.state());
    }

    @Override
    protected void onResume() {
        super.onResume();
        if (glView != null) {
            glView.onResume();
            glView.requestRender();
        }
    }

    @Override
    protected void onPause() {
        if (animationTick != null) uiHandler.removeCallbacks(animationTick);
        tickScheduled = false;
        if (animationPlaying && glView != null) {
            glView.queueEvent(() -> renderer.setAnimationPlaying(false));
        }
        animationPlaying = false;
        if (glView != null) glView.onPause();
        super.onPause();
    }

    @Override
    public void onBackPressed() {
        if (addMenu != null) {
            closeAddMenu();
            return;
        }
        if (editing) {
            queueStateAction(renderer::exitEditMode, null);
            return;
        }
        super.onBackPressed();
    }

    // ------------------------------------------------------------ controls

    private void buildOverlayControls() {
        // Top bar: back, studio title / scene state, open/save and the primary Add button.
        LinearLayout topWrap = Ui.column(this);
        topWrap.setBackgroundColor(0xF21C2025);
        topWrap.setClickable(true);

        LinearLayout topBar = Ui.row(this);
        topBar.setPadding(Ui.dp(this, 6), Ui.dp(this, 5), Ui.dp(this, 8), Ui.dp(this, 5));
        topBar.setMinimumHeight(Ui.dp(this, 47));

        ImageView back = topIconButton(R.drawable.ic_lumina_arrow_back,
                Tr.t("studio_exit", "Salir del estudio"), v -> finish());
        topBar.addView(back);

        LinearLayout titles = Ui.column(this);
        titles.setPadding(Ui.dp(this, 4), 0, Ui.dp(this, 6), 0);
        TextView kicker = Ui.text(this, Tr.t("studio_title", "Estudio de modelos").toUpperCase(Locale.ROOT), 9.5f, Ui.ACCENT);
        kicker.setTypeface(Typeface.DEFAULT_BOLD);
        kicker.setLetterSpacing(0.08f);
        kicker.setSingleLine(true);
        kicker.setEllipsize(TextUtils.TruncateAt.END);
        titles.addView(kicker);
        sceneSubtitle = Ui.text(this, "", 13.5f, Ui.TEXT);
        sceneSubtitle.setTypeface(Typeface.DEFAULT_BOLD);
        sceneSubtitle.setSingleLine(true);
        sceneSubtitle.setEllipsize(TextUtils.TruncateAt.END);
        titles.addView(sceneSubtitle);
        topBar.addView(titles, Ui.weight(1));

        undoButton = topIconButton(R.drawable.ic_lumina_undo,
                Tr.t("studio_undo", "Deshacer"), v -> undoAction());
        topBar.addView(undoButton);
        redoButton = topIconButton(R.drawable.ic_lumina_redo,
                Tr.t("studio_redo", "Rehacer"), v -> redoAction());
        topBar.addView(redoButton);
        ImageView more = topIconButton(R.drawable.ic_lumina_more,
                Tr.t("studio_more", "Más acciones"), v -> openStudioMenu());
        topBar.addView(more);

        ImageView open = topIconButton(R.drawable.ic_lumina_folder_open,
                Tr.t("studio_open", "Abrir escena"), v -> promptOpenScene());
        topBar.addView(open);
        ImageView save = topIconButton(R.drawable.ic_lumina_save,
                Tr.t("studio_save", "Guardar escena"), v -> promptSaveScene());
        topBar.addView(save);

        LinearLayout addButton = Ui.button(this, R.drawable.ic_lumina_add,
                Tr.t("studio_add", "Añadir"), true, v -> openAddMenu());
        addButton.setMinimumHeight(Ui.dp(this, 36));
        addButton.setPadding(Ui.dp(this, 10), 0, Ui.dp(this, 12), 0);
        topBar.addView(addButton);

        topWrap.addView(topBar, Ui.matchWrap());
        topWrap.addView(Ui.divider(this), Ui.matchWrap());
        root.addView(topWrap, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.TOP));

        // Gesture hint pill just above the bottom toolbar.
        gestureHint = Ui.text(this, Tr.t("studio_gesture_hint", "1 dedo: orbitar · 2 dedos: mover y zoom"), 11f, Ui.TEXT_3);
        gestureHint.setSingleLine(true);
        gestureHint.setBackground(Ui.rounded(0xCC1B1E23, Ui.dp(this, 14), Ui.BORDER, 1));
        gestureHint.setPadding(Ui.dp(this, 12), Ui.dp(this, 5), Ui.dp(this, 12), Ui.dp(this, 5));
        FrameLayout.LayoutParams hintLp = new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT,
                Gravity.BOTTOM | Gravity.CENTER_HORIZONTAL);
        hintLp.bottomMargin = Ui.dp(this, 62);
        root.addView(gestureHint, hintLp);
        gestureHint.postDelayed(() -> {
            if (!isFinishing() && !isDestroyed()) hideGestureHint();
        }, 12000);

        // Current camera view chip (left of the orientation gizmo).
        viewLabel = Ui.text(this, viewModeLabel(StudioRenderer.VIEW_PERSPECTIVE), 11f, Ui.TEXT_2);
        viewLabel.setSingleLine(true);
        viewLabel.setGravity(Gravity.CENTER);
        viewLabel.setBackground(Ui.rounded(0xCC1B1E23, Ui.dp(this, 12), Ui.BORDER, 1));
        viewLabel.setPadding(Ui.dp(this, 10), Ui.dp(this, 5), Ui.dp(this, 10), Ui.dp(this, 5));
        viewLabel.setClickable(true);
        viewLabel.setContentDescription(Tr.t("studio_view_menu", "Vista de cámara"));
        viewLabel.setOnClickListener(v -> openViewDialog());
        FrameLayout.LayoutParams viewLabelLp = new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT,
                Gravity.TOP | Gravity.END);
        float density = getResources().getDisplayMetrics().density;
        viewLabelLp.topMargin = Math.round(96f * density);
        viewLabelLp.rightMargin = Math.round((12f + 58f + 8f) * density);
        root.addView(viewLabel, viewLabelLp);

        // Bottom toolbar: view controls.
        LinearLayout toolbar = Ui.row(this);
        toolbar.setBackground(Ui.rounded(0xF224272C, Ui.dp(this, 16), Ui.BORDER, 1));
        toolbar.setElevation(Ui.dp(this, 8));
        toolbar.setPadding(Ui.dp(this, 4), Ui.dp(this, 4), Ui.dp(this, 4), Ui.dp(this, 4));
        toolbar.setClickable(true);

        viewButton = Ui.iconButton(this, R.drawable.ic_lumina_view3d,
                Tr.t("studio_view_menu", "Vista de cámara"), v -> openViewDialog());
        viewButton.setLayoutParams(new LinearLayout.LayoutParams(Ui.dp(this, 36), Ui.dp(this, 36)));
        int viewPad = Ui.dp(this, 8);
        viewButton.setPadding(viewPad, viewPad, viewPad, viewPad);
        toolbar.addView(viewButton);
        LinearLayout reset = toolButton(R.drawable.ic_lumina_fit, Tr.t("studio_reset_view", "Centrar vista"), false,
                v -> queueStateAction(() -> {
                    renderer.resetView();
                    return renderer.state();
                }, null));
        toolbar.addView(reset);
        gridButton = toolButton(R.drawable.ic_lumina_grid, Tr.t("studio_grid", "Rejilla"), true, null);
        gridButton.setOnClickListener(v -> toggleGrid());
        toolbar.addView(gridButton);
        snapButton = toolButton(R.drawable.ic_lumina_link, Tr.t("studio_snap", "Imán"), false, null);
        snapButton.setOnClickListener(v -> toggleSnapping());
        toolbar.addView(snapButton);

        FrameLayout.LayoutParams toolbarLp = new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT,
                Gravity.BOTTOM | Gravity.CENTER_HORIZONTAL);
        toolbarLp.bottomMargin = Ui.dp(this, 10);
        root.addView(toolbar, toolbarLp);

        buildTransformBar();
        buildEditBar();
        buildTimelineBar();
    }

    private ImageView topIconButton(int iconRes, String label, View.OnClickListener click) {
        ImageView button = Ui.iconButton(this, iconRes, label, click);
        button.setLayoutParams(new LinearLayout.LayoutParams(Ui.dp(this, 36), Ui.dp(this, 36)));
        int pad = Ui.dp(this, 8);
        button.setPadding(pad, pad, pad, pad);
        return button;
    }

    private LinearLayout toolButton(int iconRes, String label, boolean selected, View.OnClickListener click) {
        LinearLayout button = Ui.row(this);
        button.setMinimumHeight(Ui.dp(this, 36));
        button.setPadding(Ui.dp(this, 10), 0, Ui.dp(this, 12), 0);
        button.setClickable(true);
        button.setSelected(selected);
        button.setBackground(Ui.toggleBg(this));

        ImageView icon = Ui.smallIcon(this, iconRes, selected ? Ui.ACCENT : Ui.TEXT_2, 17);
        button.addView(icon);
        TextView text = Ui.text(this, label, 12.5f, selected ? Ui.TEXT : Ui.TEXT_2);
        text.setSingleLine(true);
        text.setPadding(Ui.dp(this, 6), 0, 0, 0);
        button.addView(text);
        button.setContentDescription(label);
        if (click != null) button.setOnClickListener(click);
        return button;
    }

    private LinearLayout labelledChip(int iconRes, String label) {
        LinearLayout chip = Ui.row(this);
        chip.setMinimumHeight(Ui.dp(this, 32));
        chip.setPadding(Ui.dp(this, 8), 0, Ui.dp(this, 9), 0);
        chip.setClickable(true);
        chip.setBackground(Ui.toggleBg(this));
        chip.setContentDescription(label);
        chip.addView(Ui.smallIcon(this, iconRes, Ui.TEXT_3, 15));
        TextView text = Ui.text(this, label, 11.5f, Ui.TEXT_2);
        text.setSingleLine(true);
        text.setPadding(Ui.dp(this, 4), 0, 0, 0);
        chip.addView(text);
        return chip;
    }

    private void buildTransformBar() {
        transformBar = Ui.row(this);
        transformBar.setBackground(Ui.rounded(0xF224272C, Ui.dp(this, 16), Ui.BORDER, 1));
        transformBar.setElevation(Ui.dp(this, 8));
        transformBar.setPadding(Ui.dp(this, 4), Ui.dp(this, 4), Ui.dp(this, 4), Ui.dp(this, 4));
        transformBar.setClickable(true);
        transformBar.setVisibility(View.GONE);

        addModeButton(StudioTransform.Mode.MOVE, R.drawable.ic_lumina_move,
                Tr.t("studio_tool_move", "Mover"));
        addModeButton(StudioTransform.Mode.ROTATE, R.drawable.ic_lumina_rotate,
                Tr.t("studio_tool_rotate", "Rotar"));
        addModeButton(StudioTransform.Mode.SCALE, R.drawable.ic_lumina_scale,
                Tr.t("studio_tool_scale", "Escalar"));
        addBarDivider(transformBar);
        addAxisButton(StudioTransform.Axis.FREE, Tr.t("studio_axis_free", "Libre"));
        addAxisButton(StudioTransform.Axis.X, "X");
        addAxisButton(StudioTransform.Axis.Y, "Y");
        addAxisButton(StudioTransform.Axis.Z, "Z");
        addBarDivider(transformBar);

        editButtonChip = labelledChip(R.drawable.ic_lumina_edit, Tr.t("studio_edit_mesh", "Editar malla"));
        editButtonChip.setOnClickListener(v -> toggleEditMode());
        transformBar.addView(editButtonChip);

        transformBar.addView(makeTransformIconButton(R.drawable.ic_lumina_properties,
                Tr.t("studio_properties", "Propiedades"), Ui.ACCENT, v -> openPropertiesDialog()));

        duplicateButton = makeTransformIconButton(R.drawable.ic_lumina_copy,
                Tr.t("studio_duplicate", "Duplicar"), Ui.ACCENT, v -> duplicateSelected());
        transformBar.addView(duplicateButton);

        deleteButton = makeTransformIconButton(R.drawable.ic_lumina_delete,
                Tr.t("studio_delete", "Eliminar"), Ui.DANGER, v -> deleteSelected());
        transformBar.addView(deleteButton);

        FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT,
                Gravity.BOTTOM | Gravity.CENTER_HORIZONTAL);
        lp.bottomMargin = Ui.dp(this, 58);
        root.addView(transformBar, lp);
    }

    private LinearLayout makeTransformIconButton(int iconRes, String label, int tint, View.OnClickListener click) {
        ImageView button = Ui.iconButton(this, iconRes, label, click);
        button.setLayoutParams(new LinearLayout.LayoutParams(Ui.dp(this, 32), Ui.dp(this, 32)));
        int pad = Ui.dp(this, 7);
        button.setPadding(pad, pad, pad, pad);
        button.setImageTintList(ColorStateList.valueOf(tint));
        button.setBackground(Ui.ripple(0, Ui.dp(this, 16)));
        // Wrap in a LinearLayout so visibility handling matches the other bar chips.
        LinearLayout holder = Ui.row(this);
        holder.addView(button);
        return holder;
    }

    private void buildEditBar() {
        editBar = Ui.row(this);
        editBar.setBackground(Ui.rounded(0xF224272C, Ui.dp(this, 16), Ui.BORDER, 1));
        editBar.setElevation(Ui.dp(this, 8));
        editBar.setPadding(Ui.dp(this, 4), Ui.dp(this, 4), Ui.dp(this, 4), Ui.dp(this, 4));
        editBar.setClickable(true);
        editBar.setVisibility(View.GONE);

        addElementButton(StudioEdit.Element.VERTEX);
        addElementButton(StudioEdit.Element.EDGE);
        addElementButton(StudioEdit.Element.FACE);
        addBarDivider(editBar);
        addMeshOpButton(MeshOperations.Operation.EXTRUDE, Tr.t("studio_op_extrude", "Extruir"));
        addMeshOpButton(MeshOperations.Operation.INSET, Tr.t("studio_op_inset", "Inset"));
        addMeshOpButton(MeshOperations.Operation.BEVEL, Tr.t("studio_op_bevel", "Bisel"));
        addMeshOpButton(MeshOperations.Operation.SUBDIVIDE, Tr.t("studio_op_subdivide", "Subdividir"));
        addMeshOpButton(MeshOperations.Operation.LOOP_CUT, Tr.t("studio_op_loop_cut", "Corte bucle"));

        FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT,
                Gravity.BOTTOM | Gravity.CENTER_HORIZONTAL);
        lp.bottomMargin = Ui.dp(this, 102);
        root.addView(editBar, lp);
    }

    private void addElementButton(StudioEdit.Element element) {
        String label = elementLabel(element);
        LinearLayout chip = Ui.row(this);
        chip.setMinimumHeight(Ui.dp(this, 32));
        chip.setPadding(Ui.dp(this, 12), 0, Ui.dp(this, 12), 0);
        chip.setClickable(true);
        chip.setBackground(Ui.toggleBg(this));
        chip.setContentDescription(label);
        TextView text = Ui.text(this, label, 12f, Ui.TEXT_2);
        text.setSingleLine(true);
        chip.addView(text);
        chip.setOnClickListener(v -> selectElementMode(element));
        elementButtons.put(element, chip);
        editBar.addView(chip);
    }

    private void addMeshOpButton(MeshOperations.Operation operation, String label) {
        LinearLayout chip = Ui.row(this);
        chip.setMinimumHeight(Ui.dp(this, 32));
        chip.setPadding(Ui.dp(this, 10), 0, Ui.dp(this, 10), 0);
        chip.setClickable(true);
        chip.setBackground(Ui.toggleBg(this));
        chip.setContentDescription(label);
        TextView text = Ui.text(this, label, 12f, Ui.TEXT_2);
        text.setSingleLine(true);
        chip.addView(text);
        chip.setOnClickListener(v -> applyMeshOperation(operation));
        editBar.addView(chip);
    }

    private void applyMeshOperation(MeshOperations.Operation operation) {
        if (!editing || operation == null) return;
        if (selectedElementIndex < 0) {
            toast(Tr.t("studio_op_select_first", "Selecciona un vértice, arista o cara"));
            return;
        }
        if (operation == MeshOperations.Operation.INSET && editElement != StudioEdit.Element.FACE) {
            toast(Tr.t("studio_op_face_only", "Inset necesita una cara seleccionada"));
            return;
        }
        queueStateAction(() -> renderer.applyMeshOperation(operation), Tr.t("studio_op_applied", "Malla actualizada"));
    }

    private void addModeButton(StudioTransform.Mode mode, int iconRes, String label) {
        LinearLayout chip = labelledChip(iconRes, label);
        chip.setOnClickListener(v -> {
            transformMode = transformMode == mode ? StudioTransform.Mode.NONE : mode;
            updateTransformBar();
        });
        modeButtons.put(mode, chip);
        transformBar.addView(chip);
    }

    private void addAxisButton(StudioTransform.Axis axis, String label) {
        LinearLayout chip = Ui.row(this);
        chip.setMinimumHeight(Ui.dp(this, 32));
        chip.setPadding(Ui.dp(this, 8), 0, Ui.dp(this, 8), 0);
        chip.setClickable(true);
        chip.setBackground(Ui.toggleBg(this));
        chip.setContentDescription(label);
        TextView text = Ui.text(this, label, 12f, Ui.TEXT_2);
        text.setSingleLine(true);
        chip.addView(text);
        chip.setOnClickListener(v -> {
            transformAxis = axis;
            updateTransformBar();
        });
        axisButtons.put(axis, chip);
        transformBar.addView(chip);
    }

    private void addBarDivider(LinearLayout bar) {
        View divider = new View(this);
        divider.setBackgroundColor(Ui.BORDER);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                Math.max(1, Ui.dp(this, 1)), Ui.dp(this, 20));
        lp.setMargins(Ui.dp(this, 4), 0, Ui.dp(this, 4), 0);
        bar.addView(divider, lp);
    }

    private void styleChip(LinearLayout chip, boolean selected) {
        if (chip == null) return;
        chip.setSelected(selected);
        View first = chip.getChildCount() > 0 ? chip.getChildAt(0) : null;
        if (first instanceof ImageView) {
            ((ImageView) first).setImageTintList(ColorStateList.valueOf(selected ? Ui.ACCENT : Ui.TEXT_3));
            if (chip.getChildCount() > 1 && chip.getChildAt(1) instanceof TextView) {
                ((TextView) chip.getChildAt(1)).setTextColor(selected ? Ui.TEXT : Ui.TEXT_2);
            }
        } else if (first instanceof TextView) {
            ((TextView) first).setTextColor(selected ? Ui.TEXT : Ui.TEXT_2);
        }
    }

    private static String elementLabel(StudioEdit.Element element) {
        if (element == StudioEdit.Element.EDGE) return Tr.t("studio_edit_edge", "Arista");
        if (element == StudioEdit.Element.FACE) return Tr.t("studio_edit_face", "Cara");
        return Tr.t("studio_edit_vertex", "Vértice");
    }

    private static String elementIndexLabel(StudioEdit.Element element, int index) {
        String pattern;
        String fallback;
        if (element == StudioEdit.Element.EDGE) {
            pattern = Tr.t("studio_edit_edge_n", "Arista %d");
            fallback = "Arista %d";
        } else if (element == StudioEdit.Element.FACE) {
            pattern = Tr.t("studio_edit_face_n", "Cara %d");
            fallback = "Cara %d";
        } else {
            pattern = Tr.t("studio_edit_vertex_n", "Vértice %d");
            fallback = "Vértice %d";
        }
        if (pattern == null || !pattern.contains("%d")) pattern = fallback;
        return String.format(Locale.ROOT, pattern, index + 1);
    }

    private void updateTransformBar() {
        boolean hasSelection = selectedTitle != null;
        if (transformBar != null) transformBar.setVisibility(hasSelection ? View.VISIBLE : View.GONE);
        if (editBar != null) editBar.setVisibility(hasSelection && editing ? View.VISIBLE : View.GONE);
        if (!hasSelection) return;
        if (duplicateButton != null) duplicateButton.setVisibility(editing ? View.GONE : View.VISIBLE);
        if (deleteButton != null) deleteButton.setVisibility(editing ? View.GONE : View.VISIBLE);
        if (editButtonChip != null) {
            String editLabel = editing
                    ? Tr.t("studio_edit_done", "Listo")
                    : Tr.t("studio_edit_mesh", "Editar malla");
            View labelView = editButtonChip.getChildCount() > 1 ? editButtonChip.getChildAt(1) : null;
            if (labelView instanceof TextView) ((TextView) labelView).setText(editLabel);
            editButtonChip.setContentDescription(editLabel);
            styleChip(editButtonChip, editing);
        }
        for (Map.Entry<StudioTransform.Mode, LinearLayout> entry : modeButtons.entrySet()) {
            styleChip(entry.getValue(), transformMode == entry.getKey());
        }
        for (Map.Entry<StudioTransform.Axis, LinearLayout> entry : axisButtons.entrySet()) {
            styleChip(entry.getValue(), transformAxis == entry.getKey());
        }
        if (editing) {
            for (Map.Entry<StudioEdit.Element, LinearLayout> entry : elementButtons.entrySet()) {
                styleChip(entry.getValue(), editElement == entry.getKey());
            }
        }
    }

    private void toggleGrid() {
        gridVisible = !gridVisible;
        gridButton.setSelected(gridVisible);
        ImageView icon = (ImageView) gridButton.getChildAt(0);
        TextView label = (TextView) gridButton.getChildAt(1);
        icon.setImageTintList(ColorStateList.valueOf(gridVisible ? Ui.ACCENT : Ui.TEXT_3));
        label.setTextColor(gridVisible ? Ui.TEXT : Ui.TEXT_3);
        queueGl(() -> renderer.setGridVisible(gridVisible));
    }

    private void refreshSceneLabels() {
        if (sceneSubtitle == null) return;
        String state;
        if (objectCount <= 0) {
            state = Tr.t("studio_scene_empty", "Escena vacía");
        } else if (objectCount == 1) {
            state = Tr.t("studio_objects_one", "1 objeto");
        } else {
            state = String.format(Locale.ROOT, Tr.t("studio_objects_n", "%d objetos"), objectCount);
        }
        if (selectedTitle != null) state = state + " · " + selectedTitle;
        if (editing) {
            String elementText = selectedElementIndex >= 0
                    ? elementIndexLabel(editElement, selectedElementIndex)
                    : elementLabel(editElement);
            state = state + " · " + elementText;
        }
        if (sceneName != null && !sceneName.isEmpty()) state = sceneName + " · " + state;
        sceneSubtitle.setText(state);
    }

    private void applyState(StudioRenderer.State state) {
        if (state == null) return;
        objectCount = state.count;
        selectedIndex = state.selectedIndex;
        boolean wasEditing = editing;
        editing = state.editing;
        editElement = state.element == null ? StudioEdit.Element.VERTEX : state.element;
        selectedElementIndex = state.selectedElement;
        selectedPrimitive = state.selectedPrimitive;
        selectedSnapshot = state.selected;
        selectedTitle = state.selectedPrimitive == null ? null : titleOf(state.selectedPrimitive);
        snapping = state.snapping;
        animationTime = state.animationTime;
        animationDuration = state.animationDuration;
        animationLoop = state.animationLoop;
        animationPlaying = state.playing;
        keyframeCount = state.keyframeCount;
        viewMode = state.viewMode;
        updateViewLabel();
        if (undoButton != null) {
            undoButton.setAlpha(state.undoCount > 0 ? 1f : 0.35f);
            undoButton.setEnabled(state.undoCount > 0);
        }
        if (redoButton != null) {
            redoButton.setAlpha(state.redoCount > 0 ? 1f : 0.35f);
            redoButton.setEnabled(state.redoCount > 0);
        }
        updateSnapButton();
        updateTimelineUi();
        if (selectedTitle == null) {
            transformMode = StudioTransform.Mode.NONE;
            transformAxis = StudioTransform.Axis.FREE;
        } else {
            if (editing != wasEditing) {
                transformMode = editing ? StudioTransform.Mode.MOVE : StudioTransform.Mode.NONE;
                transformAxis = StudioTransform.Axis.FREE;
            }
            hideGestureHint();
        }
        updateTransformBar();
        refreshSceneLabels();
        if (animationPlaying) scheduleAnimationTick();
    }

    private static String titleOf(StudioPrimitive primitive) {
        return Tr.t("studio_prim_" + primitive.id, primitive.id);
    }

    private void hideGestureHint() {
        if (hintHidden || gestureHint == null) return;
        hintHidden = true;
        gestureHint.animate().alpha(0f).setDuration(300).withEndAction(() -> {
            if (gestureHint != null) gestureHint.setVisibility(View.GONE);
        }).start();
    }

    private static String viewModeLabel(int mode) {
        switch (mode) {
            case StudioRenderer.VIEW_FRONT:
                return Tr.t("studio_view_front", "Frente");
            case StudioRenderer.VIEW_BACK:
                return Tr.t("studio_view_back", "Atrás");
            case StudioRenderer.VIEW_RIGHT:
                return Tr.t("studio_view_right", "Derecha");
            case StudioRenderer.VIEW_LEFT:
                return Tr.t("studio_view_left", "Izquierda");
            case StudioRenderer.VIEW_TOP:
                return Tr.t("studio_view_top", "Superior");
            case StudioRenderer.VIEW_BOTTOM:
                return Tr.t("studio_view_bottom", "Inferior");
            case StudioRenderer.VIEW_CUSTOM:
                return Tr.t("studio_view_free", "Libre");
            default:
                return Tr.t("studio_view_perspective", "Perspectiva");
        }
    }

    private void updateViewLabel() {
        String label = viewModeLabel(viewMode);
        if (viewLabel != null) viewLabel.setText(label);
        if (viewButton != null) {
            viewButton.setContentDescription(Tr.t("studio_view_menu", "Vista de cámara") + ": " + label);
        }
    }

    private void openViewDialog() {
        final int[] modes = {
                StudioRenderer.VIEW_PERSPECTIVE,
                StudioRenderer.VIEW_FRONT,
                StudioRenderer.VIEW_BACK,
                StudioRenderer.VIEW_RIGHT,
                StudioRenderer.VIEW_LEFT,
                StudioRenderer.VIEW_TOP,
                StudioRenderer.VIEW_BOTTOM
        };
        final String[] labels = new String[modes.length];
        for (int i = 0; i < modes.length; i++) labels[i] = viewModeLabel(modes[i]);
        Dialogs.choose(this, Tr.t("studio_view_title", "Vista de cámara"), labels, index -> {
            if (index < 0 || index >= modes.length) return;
            final int mode = modes[index];
            queueStateAction(() -> {
                renderer.setViewMode(mode);
                return renderer.state();
            }, null);
        });
    }

    private void toast(String message) {
        Toast.makeText(this, message, Toast.LENGTH_SHORT).show();
    }

    // ------------------------------------------------------------ object properties

    private void openPropertiesDialog() {
        final StudioObject data = selectedSnapshot;
        final StudioPrimitive primitive = selectedPrimitive;
        if (data == null || primitive == null) {
            toast(Tr.t("studio_props_no_selection", "Selecciona un objeto primero"));
            return;
        }
        boolean light = isLightPrimitive(primitive);
        boolean camera = primitive == StudioPrimitive.CAMERA;
        boolean text = primitive == StudioPrimitive.TEXT_3D;
        boolean material = !primitive.wire;
        if (!material && !light && !camera) {
            toast(Tr.t("studio_props_none", "Este objeto no tiene propiedades editables"));
            return;
        }

        LinearLayout content = Ui.column(this);
        int pad = Ui.dp(this, 18);
        content.setPadding(pad, Ui.dp(this, 2), pad, Ui.dp(this, 10));

        if (text) {
            content.addView(Ui.sectionLabel(this, Tr.t("studio_props_text", "Texto 3D")));
            final EditText textInput = Ui.input(this, data.text == null ? "" : data.text, "Texto");
            content.addView(textInput, Ui.matchWrap());
            LinearLayout textRow = Ui.row(this);
            textRow.addView(Ui.button(this, R.drawable.ic_lumina_font, Tr.t("studio_apply_text", "Aplicar texto"), false,
                    v -> {
                        final String value = textInput.getText().toString();
                        queueStateAction(() -> renderer.setSelectedText(value), Tr.t("studio_text_applied", "Texto actualizado"));
                    }));
            content.addView(textRow, Ui.matchWrap());
        }

        if (material) {
            content.addView(Ui.sectionLabel(this, Tr.t("studio_props_material", "Material")));
            final EditText colorInput = Ui.input(this,
                    String.format(Locale.ROOT, "#%06X", data.colorRgb()), "#RRGGBB");
            colorInput.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS);
            content.addView(colorInput, Ui.matchWrap());

            LinearLayout colorRow = Ui.row(this);
            LinearLayout applyColor = Ui.button(this, R.drawable.ic_lumina_palette, Tr.t("studio_apply_color", "Aplicar color"), false,
                    v -> {
                        int rgb = parseHexColor(colorInput.getText().toString());
                        if (rgb < 0) {
                            toast(Tr.t("studio_invalid_color", "Color no válido (usa #RRGGBB)"));
                            return;
                        }
                        queueStateAction(() -> renderer.setSelectedColor(rgb), Tr.t("studio_color_applied", "Color aplicado"));
                    });
            colorRow.addView(applyColor);
            content.addView(colorRow, Ui.matchWrap());

            LinearLayout swatchRow = Ui.row(this);
            final int[] presets = {0x6FA3E8, 0xE39A63, 0xB983E6, 0x62C4B2, 0xE07070, 0xE0C062, 0xE6E8EB};
            for (final int preset : presets) {
                View swatch = new View(this);
                swatch.setBackground(Ui.rounded(0xFF000000 | preset, Ui.dp(this, 9), Ui.BORDER, 1));
                swatch.setClickable(true);
                swatch.setContentDescription(String.format(Locale.ROOT, "#%06X", preset));
                swatch.setOnClickListener(v -> {
                    colorInput.setText(String.format(Locale.ROOT, "#%06X", preset));
                    queueStateAction(() -> renderer.setSelectedColor(preset), Tr.t("studio_color_applied", "Color aplicado"));
                });
                int size = Ui.dp(this, 24);
                LinearLayout.LayoutParams slp = new LinearLayout.LayoutParams(size, size);
                slp.setMarginEnd(Ui.dp(this, 6));
                swatchRow.addView(swatch, slp);
            }
            content.addView(swatchRow, Ui.matchWrap());

            final SeekBar[] pbrBars = new SeekBar[4];
            pbrBars[0] = addPropSlider(content, Tr.t("studio_pbr_metallic", "Metálico"), 100,
                    Math.round(clamp01(data.metallic) * 100f), true, () -> applyPbrBars(pbrBars));
            pbrBars[1] = addPropSlider(content, Tr.t("studio_pbr_roughness", "Rugosidad"), 100,
                    Math.round(clamp01(data.roughness) * 100f), true, () -> applyPbrBars(pbrBars));
            pbrBars[2] = addPropSlider(content, Tr.t("studio_pbr_emissive", "Emisivo"), 100,
                    Math.round(clamp01(data.emissive) * 100f), true, () -> applyPbrBars(pbrBars));
            pbrBars[3] = addPropSlider(content, Tr.t("studio_pbr_opacity", "Opacidad"), 100,
                    Math.round(clamp01(data.opacity) * 100f), true, () -> applyPbrBars(pbrBars));

            content.addView(Ui.sectionLabel(this, Tr.t("studio_props_texture", "Textura")));
            boolean hasTexture = data.texturePath != null && !data.texturePath.isEmpty();
            TextView texState = Ui.text(this, hasTexture ? data.texturePath : Tr.t("studio_no_texture", "Sin textura"),
                    12f, hasTexture ? Ui.TEXT : Ui.TEXT_3);
            texState.setSingleLine(true);
            texState.setEllipsize(TextUtils.TruncateAt.MIDDLE);
            content.addView(texState, Ui.matchWrap());
            LinearLayout textureRow = Ui.row(this);
            textureRow.addView(Ui.button(this, R.drawable.ic_lumina_image, Tr.t("studio_pick_texture", "Elegir textura"), false,
                    v -> pickTextureForSelected()));
            textureRow.addView(Ui.button(this, R.drawable.ic_lumina_close, Tr.t("studio_clear_texture", "Quitar textura"), false,
                    v -> queueStateAction(() -> renderer.setSelectedTexture(""), Tr.t("studio_texture_cleared", "Textura quitada"))));
            content.addView(textureRow, Ui.matchWrap());

            LinearLayout resetRow = Ui.row(this);
            resetRow.addView(Ui.button(this, R.drawable.ic_lumina_refresh, Tr.t("studio_material_reset", "Restablecer material"), false,
                    v -> queueStateAction(renderer::resetSelectedMaterial, Tr.t("studio_material_reset_done", "Material restablecido"))));
            content.addView(resetRow, Ui.matchWrap());
        }

        if (light) {
            content.addView(Ui.sectionLabel(this, Tr.t("studio_props_light", "Luz")));
            final EditText lightColor = Ui.input(this,
                    String.format(Locale.ROOT, "#%06X", data.lightColorRgb()), "#RRGGBB");
            content.addView(lightColor, Ui.matchWrap());
            final SeekBar[] lightBar = new SeekBar[1];
            final Runnable applyLight = () -> {
                int rgb = parseHexColor(lightColor.getText().toString());
                if (rgb < 0) {
                    toast(Tr.t("studio_invalid_color", "Color no válido (usa #RRGGBB)"));
                    return;
                }
                if (lightBar[0] == null) return;
                final float intensity = lightBar[0].getProgress() / 100f;
                queueStateAction(() -> renderer.setSelectedLight(rgb, intensity), null);
            };
            int initialIntensity = Math.round(Math.max(0f, Math.min(20f, data.lightIntensity)) * 100f);
            lightBar[0] = addPropSlider(content, Tr.t("studio_light_intensity", "Intensidad"), 2000,
                    initialIntensity, false, applyLight);
            LinearLayout lightRow = Ui.row(this);
            lightRow.addView(Ui.button(this, R.drawable.ic_lumina_light, Tr.t("studio_apply_light", "Aplicar luz"), false,
                    v -> applyLight.run()));
            content.addView(lightRow, Ui.matchWrap());
        }

        if (camera) {
            content.addView(Ui.sectionLabel(this, Tr.t("studio_props_camera", "Cámara")));
            CheckBox active = new CheckBox(this);
            active.setText(Tr.t("studio_camera_active", "Usar como cámara activa"));
            active.setTextColor(Ui.TEXT);
            active.setChecked(data.cameraActive);
            active.setOnCheckedChangeListener((buttonView, checked) -> {
                String message = checked
                        ? Tr.t("studio_camera_activated", "Cámara activa actualizada")
                        : Tr.t("studio_camera_deactivated", "Vista libre");
                queueStateAction(() -> renderer.setSelectedCameraActive(checked), message);
            });
            content.addView(active, Ui.matchWrap());
            content.addView(Ui.text(this, Tr.t("studio_camera_hint", "La vista usa la cámara activa."),
                    11.5f, Ui.TEXT_3), Ui.matchWrap());
        }

        ScrollView scroll = new ScrollView(this);
        scroll.addView(content, new ScrollView.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        int maxH = Math.min(Ui.dp(this, 460), (int) (getResources().getDisplayMetrics().heightPixels * 0.66f));
        scroll.setLayoutParams(new ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, Math.max(Ui.dp(this, 180), maxH)));
        AlertDialog dialog = Dialogs.custom(this,
                Tr.t("studio_properties", "Propiedades") + " · " + selectedTitle, scroll, null, null);
        if (dialog != null) dialog.setCanceledOnTouchOutside(true);
    }

    private SeekBar addPropSlider(LinearLayout parent, String label, int max, int progress,
                                  boolean percent, Runnable onStop) {
        LinearLayout header = Ui.row(this);
        header.addView(Ui.text(this, label, 12.5f, Ui.TEXT_2), Ui.weight(1));
        final TextView value = Ui.text(this,
                percent ? (progress + "%") : String.format(Locale.ROOT, "%.2f", progress / 100f),
                12.5f, Ui.TEXT);
        header.addView(value);
        parent.addView(header, Ui.matchWrap());
        final SeekBar bar = new SeekBar(this);
        bar.setMax(Math.max(1, max));
        bar.setProgress(Math.max(0, Math.min(max, progress)));
        parent.addView(bar, Ui.matchWrap());
        bar.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override
            public void onProgressChanged(SeekBar seekBar, int p, boolean fromUser) {
                value.setText(percent ? (p + "%") : String.format(Locale.ROOT, "%.2f", p / 100f));
            }

            @Override
            public void onStartTrackingTouch(SeekBar seekBar) {}

            @Override
            public void onStopTrackingTouch(SeekBar seekBar) {
                if (onStop != null) onStop.run();
            }
        });
        return bar;
    }

    private void applyPbrBars(SeekBar[] bars) {
        if (bars == null || bars.length < 4) return;
        for (SeekBar bar : bars) if (bar == null) return;
        final float metallic = bars[0].getProgress() / 100f;
        final float roughness = bars[1].getProgress() / 100f;
        final float emissive = bars[2].getProgress() / 100f;
        final float opacity = bars[3].getProgress() / 100f;
        queueStateAction(() -> renderer.setSelectedMaterial(metallic, roughness, emissive, opacity), null);
    }

    private void pickTextureForSelected() {
        if (projectPath == null || projectPath.isEmpty()) {
            toast(Tr.t("studio_texture_need_project", "Abre un proyecto para asignar texturas"));
            return;
        }
        FilePickerDialog.show(this, Tr.t("studio_pick_texture", "Elegir textura"), projectPath,
                new String[]{"png", "jpg", "jpeg", "webp", "bmp"}, true,
                (file, relativePath) -> queueStateAction(
                        () -> renderer.setSelectedTexture(relativePath),
                        Tr.t("studio_texture_applied", "Textura asignada")));
    }

    private static boolean isLightPrimitive(StudioPrimitive primitive) {
        return primitive == StudioPrimitive.POINT_LIGHT
                || primitive == StudioPrimitive.SUN_LIGHT
                || primitive == StudioPrimitive.AREA_LIGHT;
    }

    private static float clamp01(float value) {
        if (!Float.isFinite(value)) return 0f;
        return Math.max(0f, Math.min(1f, value));
    }

    private static int parseHexColor(String raw) {
        if (raw == null) return -1;
        String s = raw.trim();
        if (s.startsWith("#")) s = s.substring(1);
        else if (s.startsWith("0x") || s.startsWith("0X")) s = s.substring(2);
        if (s.length() != 6) return -1;
        for (int i = 0; i < 6; i++) {
            char ch = s.charAt(i);
            boolean hex = (ch >= '0' && ch <= '9') || (ch >= 'a' && ch <= 'f') || (ch >= 'A' && ch <= 'F');
            if (!hex) return -1;
        }
        try {
            return Integer.parseInt(s, 16) & 0xFFFFFF;
        } catch (NumberFormatException e) {
            return -1;
        }
    }

    // ------------------------------------------------------------ add menu

    private void openAddMenu() {
        if (addMenu != null) return;
        addMenu = new AddMenuOverlay(this, new AddMenuOverlay.Listener() {
            @Override
            public void onAdd(StudioPrimitive primitive, String title) {
                queueStateAction(() -> {
                    renderer.addPrimitive(primitive);
                    renderer.focusSelected();
                    return renderer.state();
                }, null);
                hideGestureHint();
                toast(Tr.t("studio_added", "Añadido") + ": " + title);
            }

            @Override
            public void onDismissed() {
                if (addMenu != null) {
                    root.removeView(addMenu);
                    addMenu = null;
                }
            }
        });
        root.addView(addMenu, Ui.match());
    }

    private void closeAddMenu() {
        if (addMenu != null) addMenu.close();
    }

    // ------------------------------------------------------------ selection, mesh edit and transforms

    private void toggleEditMode() {
        if (selectedTitle == null) return;
        if (editing) {
            queueStateAction(renderer::exitEditMode, null);
        } else {
            if (selectedPrimitive == null || selectedPrimitive.wire) {
                toast(Tr.t("studio_edit_unavailable", "Este objeto no tiene una malla editable"));
                return;
            }
            queueStateAction(renderer::enterEditMode, null);
        }
        hideGestureHint();
    }

    private void selectElementMode(StudioEdit.Element element) {
        if (!editing || element == null) return;
        queueStateAction(() -> renderer.setEditElement(element), null);
    }

    private void pickAt(float x, float y) {
        if (glView == null) return;
        final int viewW = Math.max(1, glView.getWidth());
        final int viewH = Math.max(1, glView.getHeight());
        glView.queueEvent(() -> {
            final StudioRenderer.State state = renderer.pick(x, y, viewW, viewH);
            glView.requestRender();
            runOnUiThread(() -> {
                if (isFinishing() || isDestroyed()) return;
                applyState(state);
            });
        });
    }

    private void pickElementAt(float x, float y) {
        if (glView == null) return;
        final int viewW = Math.max(1, glView.getWidth());
        final int viewH = Math.max(1, glView.getHeight());
        final int radius = Math.max(1, pickRadiusPx);
        glView.queueEvent(() -> {
            final StudioRenderer.State state = renderer.pickElement(x, y, viewW, viewH, radius);
            glView.requestRender();
            runOnUiThread(() -> {
                if (isFinishing() || isDestroyed()) return;
                applyState(state);
            });
        });
    }

    private void duplicateSelected() {
        if (editing || selectedTitle == null) return;
        queueStateAction(renderer::duplicateSelected, Tr.t("studio_duplicated", "Duplicado"));
    }

    private void deleteSelected() {
        if (editing || selectedTitle == null) return;
        queueStateAction(renderer::deleteSelected, Tr.t("studio_deleted", "Eliminado"));
    }

    private void queueStateAction(Supplier<StudioRenderer.State> action, String successToast) {
        if (glView == null || action == null) return;
        glView.queueEvent(() -> {
            final StudioRenderer.State state = action.get();
            glView.requestRender();
            runOnUiThread(() -> {
                if (isFinishing() || isDestroyed()) return;
                applyState(state);
                if (successToast != null) toast(successToast);
            });
        });
    }

    // ------------------------------------------------------------ save / open scenes

    private File sceneDirectory() {
        if (projectPath == null || projectPath.isEmpty()) return null;
        return new File(new File(projectPath, "models"), "studio");
    }

    private void promptSaveScene() {
        final File dir = sceneDirectory();
        if (dir == null) {
            toast(Tr.t("studio_need_project", "Abre un proyecto para guardar y abrir escenas"));
            return;
        }
        String initial = sceneName.isEmpty() ? Tr.t("studio_default_scene", "escena") : sceneName;
        Dialogs.input(this, Tr.t("studio_save_title", "Guardar escena"),
                Tr.t("studio_save_hint", "Solo letras, números y guion bajo"),
                initial, value -> {
                    String name = value == null ? "" : value.trim();
                    return Dialogs.checkName(name);
                }, value -> {
                    final String name = value == null ? "" : value.trim();
                    final File file = new File(dir, name + "." + StudioSceneIO.EXTENSION);
                    if (file.exists() && !name.equals(sceneName)) {
                        Dialogs.confirm(this, Tr.t("studio_overwrite_title", "¿Sobrescribir escena?"),
                                Tr.t("studio_overwrite_message", "Ya existe una escena con ese nombre."),
                                Tr.t("studio_overwrite", "Sobrescribir"), () -> writeScene(file, name));
                    } else {
                        writeScene(file, name);
                    }
                });
    }

    private void writeScene(File file, String name) {
        if (glView == null) return;
        glView.queueEvent(() -> {
            final ArrayList<StudioObject> snapshot = renderer.snapshot();
            final float duration = renderer.animationDuration();
            final boolean loop = renderer.animationLoop();
            runOnUiThread(() -> {
                if (isFinishing() || isDestroyed()) return;
                try {
                    StudioSceneIO.save(file, snapshot, duration, loop);
                    sceneName = name;
                    refreshSceneLabels();
                    toast(Tr.t("studio_saved_scene", "Escena guardada") + ": " + name);
                } catch (Throwable ignored) {
                    toast(Tr.t("studio_save_error", "No se pudo guardar la escena"));
                }
            });
        });
    }

    private void promptOpenScene() {
        final File dir = sceneDirectory();
        if (dir == null) {
            toast(Tr.t("studio_need_project", "Abre un proyecto para guardar y abrir escenas"));
            return;
        }
        String suffix = "." + StudioSceneIO.EXTENSION;
        File[] files = dir.listFiles((d, n) -> n != null && n.toLowerCase(Locale.ROOT).endsWith(suffix));
        if (files == null || files.length == 0) {
            toast(Tr.t("studio_no_scenes", "No hay escenas guardadas"));
            return;
        }
        Arrays.sort(files, Comparator.comparing(File::getName, String.CASE_INSENSITIVE_ORDER));
        String[] names = new String[files.length];
        for (int i = 0; i < files.length; i++) names[i] = sceneBaseName(files[i].getName());
        Dialogs.choose(this, Tr.t("studio_open_title", "Abrir escena"), names, index -> {
            if (index >= 0 && index < files.length) loadScene(files[index]);
        });
    }

    private static String sceneBaseName(String fileName) {
        String suffix = "." + StudioSceneIO.EXTENSION;
        if (fileName.toLowerCase(Locale.ROOT).endsWith(suffix)) {
            return fileName.substring(0, fileName.length() - suffix.length());
        }
        return fileName;
    }

    private void loadScene(File file) {
        final StudioSceneIO.SceneData data;
        try {
            data = StudioSceneIO.loadData(file);
        } catch (Throwable ignored) {
            toast(Tr.t("studio_open_error", "No se pudo abrir la escena"));
            return;
        }
        final String name = sceneBaseName(file.getName());
        if (glView == null) return;
        glView.queueEvent(() -> {
            renderer.loadScene(data);
            final StudioRenderer.State state = renderer.state();
            glView.requestRender();
            runOnUiThread(() -> {
                if (isFinishing() || isDestroyed()) return;
                sceneName = name;
                transformMode = StudioTransform.Mode.NONE;
                transformAxis = StudioTransform.Axis.FREE;
                animationPlaying = false;
                applyState(state);
                toast(Tr.t("studio_opened_scene", "Escena abierta") + ": " + name);
            });
        });
    }

    // ------------------------------------------------------------ phase 5 studio tools

    private void undoAction() {
        if (glView == null) return;
        queueStateAction(renderer::undo, null);
    }

    private void redoAction() {
        if (glView == null) return;
        queueStateAction(renderer::redo, null);
    }

    private void toggleSnapping() {
        if (glView == null) return;
        final boolean target = !snapping;
        glView.queueEvent(() -> {
            final StudioRenderer.State state = renderer.setSnapping(target);
            glView.requestRender();
            runOnUiThread(() -> {
                if (isFinishing() || isDestroyed()) return;
                applyState(state);
            });
        });
    }

    private void updateSnapButton() {
        if (snapButton == null) return;
        snapButton.setSelected(snapping);
        View icon = snapButton.getChildAt(0);
        if (icon instanceof ImageView) {
            ((ImageView) icon).setImageTintList(ColorStateList.valueOf(snapping ? Ui.ACCENT : Ui.TEXT_3));
        }
        View label = snapButton.getChildAt(1);
        if (label instanceof TextView) {
            ((TextView) label).setTextColor(snapping ? Ui.TEXT : Ui.TEXT_3);
        }
    }

    private TextView actionChip(String label, View.OnClickListener click) {
        TextView chip = Ui.text(this, label, 12f, Ui.TEXT);
        chip.setSingleLine(true);
        chip.setGravity(Gravity.CENTER);
        chip.setPadding(Ui.dp(this, 10), Ui.dp(this, 7), Ui.dp(this, 10), Ui.dp(this, 7));
        chip.setBackground(Ui.rounded(Ui.SURFACE_2, Ui.dp(this, 10), Ui.BORDER, 1));
        chip.setClickable(true);
        chip.setOnClickListener(click);
        return chip;
    }

    private void openStudioMenu() {
        String[] items = {
                Tr.t("studio_menu_outliner", "Esquema de escena"),
                Tr.t("studio_menu_modifiers", "Modificadores"),
                Tr.t("studio_menu_booleans", "Operaciones booleanas"),
                Tr.t("studio_menu_rename", "Renombrar objeto"),
                Tr.t("studio_menu_import_obj", "Importar OBJ"),
                Tr.t("studio_menu_export", "Exportar escena"),
                Tr.t("studio_menu_turntable", "Render turntable (PNG)")
        };
        Dialogs.choose(this, Tr.t("studio_more", "Más acciones"), items, index -> {
            if (index == 0) openOutlinerDialog();
            else if (index == 1) openModifiersDialog();
            else if (index == 2) openBooleansDialog();
            else if (index == 3) openRenameSelected();
            else if (index == 4) promptImportObj();
            else if (index == 5) promptExport();
            else if (index == 6) openTurntableDialog();
        });
    }

    // ------------------------------------------------------------ outliner

    private void openOutlinerDialog() {
        if (glView == null) return;
        glView.queueEvent(() -> {
            final ArrayList<StudioRenderer.OutlinerItem> items = renderer.outliner();
            runOnUiThread(() -> {
                if (isFinishing() || isDestroyed()) return;
                showOutlinerDialog(items);
            });
        });
    }

    private void showOutlinerDialog(ArrayList<StudioRenderer.OutlinerItem> items) {
        if (items == null || items.isEmpty()) {
            toast(Tr.t("studio_scene_empty", "Escena vacía"));
            return;
        }
        final AlertDialog[] holder = new AlertDialog[1];
        LinearLayout content = Ui.column(this);
        int pad = Ui.dp(this, 12);
        content.setPadding(pad, Ui.dp(this, 4), pad, Ui.dp(this, 4));
        for (final StudioRenderer.OutlinerItem item : items) {
            LinearLayout row = Ui.row(this);
            row.setMinimumHeight(Ui.dp(this, 42));
            row.setPadding(Ui.dp(this, 8), Ui.dp(this, 4), Ui.dp(this, 4), Ui.dp(this, 4));
            row.setBackground(item.selected
                    ? Ui.rounded(0x2257A0FF, Ui.dp(this, 10), Ui.ACCENT, 1)
                    : Ui.ripple(0, Ui.dp(this, 10)));
            row.setClickable(true);
            row.setContentDescription(item.name);
            String label = (item.index + 1) + ". " + item.name
                    + (item.hasKeyframes ? "  ◆" : "")
                    + (item.locked ? "  🔒" : "");
            TextView name = Ui.text(this, label, 13f,
                    !item.visible ? Ui.TEXT_3 : (item.selected ? Ui.ACCENT : Ui.TEXT));
            name.setSingleLine(true);
            name.setEllipsize(TextUtils.TruncateAt.END);
            name.setPadding(Ui.dp(this, 4), 0, Ui.dp(this, 6), 0);
            row.addView(name, Ui.weight(1));
            row.setOnClickListener(v -> {
                if (holder[0] != null) holder[0].dismiss();
                queueObjectAction(() -> renderer.selectObject(item.index), null, false);
            });
            ImageView eye = topIconButton(item.visible ? R.drawable.ic_lumina_visible : R.drawable.ic_lumina_visible_off,
                    Tr.t("studio_outliner_visible", "Visibilidad"),
                    v -> {
                        if (holder[0] != null) holder[0].dismiss();
                        queueObjectAction(() -> renderer.setObjectVisible(item.index, !item.visible), null, true);
                    });
            row.addView(eye);
            ImageView lock = topIconButton(item.locked ? R.drawable.ic_lumina_lock : R.drawable.ic_lumina_lock_open,
                    Tr.t("studio_outliner_lock", "Bloqueo"),
                    v -> {
                        if (holder[0] != null) holder[0].dismiss();
                        queueObjectAction(() -> renderer.setObjectLocked(item.index, !item.locked), null, true);
                    });
            row.addView(lock);
            ImageView rename = topIconButton(R.drawable.ic_lumina_edit,
                    Tr.t("studio_outliner_rename", "Renombrar"), v -> {
                        if (holder[0] != null) holder[0].dismiss();
                        showRenameDialog(item.index, item.name, true);
                    });
            row.addView(rename);
            content.addView(row, Ui.matchWrap());
        }
        ScrollView scroll = new ScrollView(this);
        scroll.addView(content, new ScrollView.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        AlertDialog dialog = new AlertDialog.Builder(this)
                .setTitle(Tr.t("studio_outliner", "Esquema de escena"))
                .setView(scroll)
                .setNegativeButton(Tr.t("studio_close", "Cerrar"), null)
                .create();
        holder[0] = dialog;
        outlinerDialog = dialog;
        dialog.setCanceledOnTouchOutside(true);
        dialog.show();
    }

    private void queueObjectAction(Supplier<StudioRenderer.State> action, String message, boolean reopenOutliner) {
        if (glView == null || action == null) return;
        glView.queueEvent(() -> {
            final StudioRenderer.State state = action.get();
            glView.requestRender();
            runOnUiThread(() -> {
                if (isFinishing() || isDestroyed()) return;
                applyState(state);
                if (message != null) toast(message);
                if (reopenOutliner) openOutlinerDialog();
            });
        });
    }

    private void openRenameSelected() {
        if (selectedTitle == null) {
            toast(Tr.t("studio_props_no_selection", "Selecciona un objeto primero"));
            return;
        }
        String current = selectedSnapshot != null && selectedSnapshot.name != null ? selectedSnapshot.name : "";
        showRenameDialog(selectedIndex, current, false);
    }

    private void showRenameDialog(final int index, String current, final boolean reopen) {
        Dialogs.input(this, Tr.t("studio_rename_title", "Renombrar objeto"),
                Tr.t("studio_rename_hint", "Nombre visible en el esquema (vacío = automático)"),
                current == null ? "" : current, value -> null, value ->
                        queueObjectAction(() -> renderer.renameObject(index, value),
                                Tr.t("studio_renamed", "Objeto renombrado"), reopen));
    }

    // ------------------------------------------------------------ modifiers and booleans

    private void openModifiersDialog() {
        if (selectedTitle == null) {
            toast(Tr.t("studio_props_no_selection", "Selecciona un objeto primero"));
            return;
        }
        LinearLayout content = Ui.column(this);
        int pad = Ui.dp(this, 16);
        content.setPadding(pad, Ui.dp(this, 4), pad, Ui.dp(this, 8));

        content.addView(Ui.sectionLabel(this, Tr.t("studio_mod_mirror", "Espejo")));
        LinearLayout mirrorRow = Ui.row(this);
        String[] axisLabels = {"X", "Y", "Z"};
        for (int axis = 0; axis < 3; axis++) {
            final int a = axis;
            TextView chip = actionChip(axisLabels[axis], v ->
                    queueStateAction(() -> renderer.mirrorSelected(a, true),
                            Tr.t("studio_mod_applied", "Modificador aplicado")));
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            lp.setMarginEnd(Ui.dp(this, 8));
            mirrorRow.addView(chip, lp);
        }
        content.addView(mirrorRow, Ui.matchWrap());

        content.addView(Ui.sectionLabel(this, Tr.t("studio_mod_array", "Matriz")));
        LinearLayout arrayRow = Ui.row(this);
        final EditText countInput = Ui.input(this, "3", "N");
        final EditText dxInput = Ui.input(this, "1.5", "dx");
        final EditText dyInput = Ui.input(this, "0", "dy");
        final EditText dzInput = Ui.input(this, "0", "dz");
        arrayRow.addView(countInput, Ui.weight(1));
        arrayRow.addView(dxInput, Ui.weight(1));
        arrayRow.addView(dyInput, Ui.weight(1));
        arrayRow.addView(dzInput, Ui.weight(1));
        content.addView(arrayRow, Ui.matchWrap());
        TextView arrayApply = actionChip(Tr.t("studio_apply", "Aplicar"), v -> {
            int count = parseIntValue(countInput.getText().toString());
            float dx = parseFloatValue(dxInput.getText().toString());
            float dy = parseFloatValue(dyInput.getText().toString());
            float dz = parseFloatValue(dzInput.getText().toString());
            if (count < 2 || !Float.isFinite(dx) || !Float.isFinite(dy) || !Float.isFinite(dz)
                    || Math.abs(dx) + Math.abs(dy) + Math.abs(dz) < 1e-5f) {
                toast(Tr.t("studio_mod_invalid", "Valores no válidos"));
                return;
            }
            queueStateAction(() -> renderer.arraySelected(count, dx, dy, dz),
                    Tr.t("studio_mod_applied", "Modificador aplicado"));
        });
        content.addView(arrayApply, Ui.matchWrap());

        content.addView(Ui.sectionLabel(this, Tr.t("studio_mod_solidify", "Solidificar")));
        LinearLayout solidRow = Ui.row(this);
        final EditText thicknessInput = Ui.input(this, "0.1", Tr.t("studio_mod_thickness", "Grosor"));
        solidRow.addView(thicknessInput, Ui.weight(1));
        TextView solidApply = actionChip(Tr.t("studio_apply", "Aplicar"), v -> {
            float thickness = parseFloatValue(thicknessInput.getText().toString());
            if (!Float.isFinite(thickness) || thickness <= 0f) {
                toast(Tr.t("studio_mod_invalid", "Valores no válidos"));
                return;
            }
            queueStateAction(() -> renderer.solidifySelected(thickness),
                    Tr.t("studio_mod_applied", "Modificador aplicado"));
        });
        solidRow.addView(solidApply);
        content.addView(solidRow, Ui.matchWrap());

        content.addView(Ui.sectionLabel(this, Tr.t("studio_mod_shading", "Sombreado")));
        LinearLayout shadeRow = Ui.row(this);
        TextView smooth = actionChip(Tr.t("studio_mod_smooth", "Suavizar"), v ->
                queueStateAction(() -> renderer.setSelectedSmooth(true),
                        Tr.t("studio_mod_applied", "Modificador aplicado")));
        TextView flat = actionChip(Tr.t("studio_mod_flat", "Plano"), v ->
                queueStateAction(() -> renderer.setSelectedSmooth(false),
                        Tr.t("studio_mod_applied", "Modificador aplicado")));
        LinearLayout.LayoutParams margin = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        margin.setMarginEnd(Ui.dp(this, 8));
        shadeRow.addView(smooth, margin);
        shadeRow.addView(flat);
        content.addView(shadeRow, Ui.matchWrap());

        ScrollView scroll = new ScrollView(this);
        scroll.addView(content, new ScrollView.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        AlertDialog dialog = new AlertDialog.Builder(this)
                .setTitle(Tr.t("studio_modifiers", "Modificadores"))
                .setView(scroll)
                .setNegativeButton(Tr.t("studio_close", "Cerrar"), null)
                .create();
        dialog.setCanceledOnTouchOutside(true);
        dialog.show();
    }

    private void openBooleansDialog() {
        if (selectedTitle == null) {
            toast(Tr.t("studio_props_no_selection", "Selecciona un objeto primero"));
            return;
        }
        if (glView == null) return;
        glView.queueEvent(() -> {
            final ArrayList<StudioRenderer.OutlinerItem> items = renderer.outliner();
            runOnUiThread(() -> {
                if (isFinishing() || isDestroyed()) return;
                showBooleansDialog(items);
            });
        });
    }

    private void showBooleansDialog(ArrayList<StudioRenderer.OutlinerItem> items) {
        if (items == null || items.size() < 2) {
            toast(Tr.t("studio_bool_need_two", "Añade otro objeto sólido para combinar"));
            return;
        }
        final AlertDialog[] holder = new AlertDialog[1];
        LinearLayout content = Ui.column(this);
        int pad = Ui.dp(this, 16);
        content.setPadding(pad, Ui.dp(this, 4), pad, Ui.dp(this, 8));
        content.addView(Ui.text(this, Tr.t("studio_bool_hint",
                "Elige otro objeto y la operación booleana (ambos deben ser mallas cerradas)."),
                11.5f, Ui.TEXT_3), Ui.matchWrap());
        int candidates = 0;
        for (final StudioRenderer.OutlinerItem item : items) {
            if (item.index == selectedIndex || item.primitive == null || item.primitive.wire) continue;
            candidates++;
            LinearLayout card = Ui.column(this);
            card.setBackground(Ui.rounded(Ui.SURFACE_2, Ui.dp(this, 10), Ui.BORDER, 1));
            card.setPadding(Ui.dp(this, 10), Ui.dp(this, 8), Ui.dp(this, 10), Ui.dp(this, 8));
            TextView name = Ui.text(this, (item.index + 1) + ". " + item.name, 12.5f, Ui.TEXT);
            name.setSingleLine(true);
            name.setEllipsize(TextUtils.TruncateAt.END);
            card.addView(name, Ui.matchWrap());
            LinearLayout ops = Ui.row(this);
            String[] labels = {
                    Tr.t("studio_bool_union", "Unión"),
                    Tr.t("studio_bool_difference", "Diferencia"),
                    Tr.t("studio_bool_intersection", "Intersección")
            };
            for (int opIndex = 0; opIndex < 3; opIndex++) {
                final MeshBoolean.Op op = opIndex == 0 ? MeshBoolean.Op.UNION
                        : (opIndex == 1 ? MeshBoolean.Op.DIFFERENCE : MeshBoolean.Op.INTERSECTION);
                TextView opChip = actionChip(labels[opIndex], v -> {
                    if (holder[0] != null) holder[0].dismiss();
                    applyBooleanFromDialog(op, item.index);
                });
                LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
                lp.setMarginEnd(Ui.dp(this, 6));
                lp.topMargin = Ui.dp(this, 4);
                ops.addView(opChip, lp);
            }
            card.addView(ops, Ui.matchWrap());
            LinearLayout.LayoutParams cardLp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            cardLp.bottomMargin = Ui.dp(this, 8);
            content.addView(card, cardLp);
        }
        if (candidates == 0) {
            toast(Tr.t("studio_bool_need_two", "Añade otro objeto sólido para combinar"));
            return;
        }
        ScrollView scroll = new ScrollView(this);
        scroll.addView(content, new ScrollView.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        AlertDialog dialog = new AlertDialog.Builder(this)
                .setTitle(Tr.t("studio_booleans", "Operaciones booleanas"))
                .setView(scroll)
                .setNegativeButton(Tr.t("studio_close", "Cerrar"), null)
                .create();
        holder[0] = dialog;
        dialog.setCanceledOnTouchOutside(true);
        dialog.show();
    }

    private void applyBooleanFromDialog(final MeshBoolean.Op op, final int otherIndex) {
        if (glView == null) return;
        final int beforeCount = objectCount;
        glView.queueEvent(() -> {
            final StudioRenderer.State state = renderer.applyBoolean(op, otherIndex);
            final boolean ok = state != null && state.count < beforeCount;
            glView.requestRender();
            runOnUiThread(() -> {
                if (isFinishing() || isDestroyed()) return;
                if (state != null) applyState(state);
                toast(ok ? Tr.t("studio_bool_applied", "Operación booleana aplicada")
                        : Tr.t("studio_bool_failed", "Ambos objetos deben ser mallas cerradas"));
            });
        });
    }

    // ------------------------------------------------------------ import / export / turntable

    private void promptImportObj() {
        if (projectPath == null || projectPath.isEmpty()) {
            toast(Tr.t("studio_need_project", "Abre un proyecto para guardar y abrir escenas"));
            return;
        }
        FilePickerDialog.show(this, Tr.t("studio_import_obj", "Importar OBJ"), projectPath,
                new String[]{"obj"}, false, (file, relativePath) -> {
                    if (file == null) return;
                    toast(Tr.t("studio_importing", "Importando OBJ..."));
                    new Thread(() -> {
                        try {
                            final StudioObject imported = StudioImport.importObj(file);
                            normalizeImported(imported);
                            // Build normals and the interleaved solid buffer off the GL thread.
                            if (imported != null && imported.mesh != null) imported.mesh.solidGeometry();
                            runOnUiThread(() -> {
                                if (isFinishing() || isDestroyed()) return;
                                queueStateAction(() -> {
                                    StudioRenderer.State state = renderer.addObject(imported);
                                    renderer.focusSelected();
                                    return renderer.state();
                                }, Tr.t("studio_imported", "Modelo OBJ importado"));
                            });
                        } catch (Throwable error) {
                            final String detail = error.getMessage();
                            runOnUiThread(() -> {
                                if (isFinishing() || isDestroyed()) return;
                                String base = Tr.t("studio_import_error", "No se pudo importar el OBJ");
                                toast(detail == null || detail.isEmpty() ? base : base + ": " + detail);
                            });
                        }
                    }, "studio-obj-import").start();
                });
    }

    /** Centres and scales an imported mesh to a friendly studio size (2 units, resting on the floor). */
    private static void normalizeImported(StudioObject object) {
        if (object == null || object.mesh == null) return;
        float[] b = object.mesh.bounds();
        float width = b[3] - b[0];
        float height = b[4] - b[1];
        float depth = b[5] - b[2];
        float max = Math.max(width, Math.max(height, depth));
        if (!Float.isFinite(max) || max <= 1e-6f) return;
        float scale = 2f / max;
        object.sx = scale;
        object.sy = scale;
        object.sz = scale;
        object.x = -((b[0] + b[3]) * 0.5f) * scale;
        object.y = -b[1] * scale;
        object.z = -((b[2] + b[5]) * 0.5f) * scale;
    }

    private void promptExport() {
        if (projectPath == null || projectPath.isEmpty()) {
            toast(Tr.t("studio_need_project", "Abre un proyecto para guardar y abrir escenas"));
            return;
        }
        String[] formats = {
                Tr.t("studio_export_obj", "OBJ (.obj)"),
                Tr.t("studio_export_glb", "GLB (.glb)")
        };
        Dialogs.choose(this, Tr.t("studio_export_title", "Exportar escena"), formats, index -> {
            if (index != 0 && index != 1) return;
            final int format = index;
            String initial = sceneName == null || sceneName.isEmpty()
                    ? Tr.t("studio_default_scene", "escena") : sceneName;
            Dialogs.input(this, Tr.t("studio_export_name", "Nombre del archivo"),
                    Tr.t("studio_save_hint", "Solo letras, números y guion bajo"), initial, value -> {
                        String name = value == null ? "" : value.trim();
                        return Dialogs.checkName(name);
                    }, value -> {
                        final String name = value == null ? "" : value.trim();
                        final String ext = format == 0 ? "obj" : "glb";
                        final File dir = new File(new File(projectPath, "models"), "exports");
                        final File file = new File(dir, name + "." + ext);
                        if (file.exists()) {
                            Dialogs.confirm(this, Tr.t("studio_export_overwrite_title", "¿Sobrescribir archivo?"),
                                    Tr.t("studio_export_overwrite_message", "Ya existe un archivo exportado con ese nombre."),
                                    Tr.t("studio_overwrite", "Sobrescribir"),
                                    () -> exportToFile(file, format, name));
                        } else {
                            exportToFile(file, format, name);
                        }
                    });
        });
    }

    private void exportToFile(final File file, final int format, final String displayName) {
        if (glView == null) return;
        glView.queueEvent(() -> {
            final ArrayList<StudioObject> snapshot = renderer.snapshot();
            runOnUiThread(() -> {
                if (isFinishing() || isDestroyed()) return;
                new Thread(() -> {
                    try {
                        final int count = format == 0
                                ? StudioExport.exportObj(file, snapshot)
                                : StudioExport.exportGlb(file, snapshot);
                        runOnUiThread(() -> {
                            if (isFinishing() || isDestroyed()) return;
                            String pattern = Tr.t("studio_export_done", "Exportado (%d objetos)");
                            if (pattern == null || !pattern.contains("%d")) pattern = "Exportado (%d objetos)";
                            toast(String.format(Locale.ROOT, pattern, count) + ": " + displayName);
                        });
                    } catch (Throwable ignored) {
                        runOnUiThread(() -> {
                            if (isFinishing() || isDestroyed()) return;
                            toast(Tr.t("studio_export_error", "No se pudo exportar la escena"));
                        });
                    }
                }, "studio-export").start();
            });
        });
    }

    private void openTurntableDialog() {
        if (projectPath == null || projectPath.isEmpty()) {
            toast(Tr.t("studio_need_project", "Abre un proyecto para guardar y abrir escenas"));
            return;
        }
        Dialogs.input(this, Tr.t("studio_turntable_title", "Render turntable"),
                Tr.t("studio_turntable_hint", "Fotogramas (1-120) a 512x512 PNG"),
                "36", value -> {
                    int frames = parseIntValue(value);
                    if (frames < 1 || frames > 120) {
                        return Tr.t("studio_turntable_invalid", "Usa un número entre 1 y 120");
                    }
                    return null;
                }, value -> startTurntable(parseIntValue(value)));
    }

    private void startTurntable(final int frames) {
        if (glView == null) return;
        toast(Tr.t("studio_turntable_started", "Generando secuencia PNG..."));
        glView.queueEvent(() -> renderer.renderTurntable(frames, 512, (count, directory, error) -> {
            glView.requestRender();
            runOnUiThread(() -> {
                if (isFinishing() || isDestroyed()) return;
                if (error != null || count <= 0 || directory == null) {
                    toast(Tr.t("studio_turntable_error", "No se pudo generar la secuencia PNG"));
                } else {
                    String pattern = Tr.t("studio_turntable_done", "Secuencia PNG lista (%d fotogramas)");
                    if (pattern == null || !pattern.contains("%d")) {
                        pattern = "Secuencia PNG lista (%d fotogramas)";
                    }
                    toast(String.format(Locale.ROOT, pattern, count) + ": " + directory.getName());
                }
            });
        }));
    }

    // ------------------------------------------------------------ timeline

    private void buildTimelineBar() {
        timelineBar = Ui.row(this);
        timelineBar.setBackground(Ui.rounded(0xF224272C, Ui.dp(this, 16), Ui.BORDER, 1));
        timelineBar.setElevation(Ui.dp(this, 6));
        timelineBar.setPadding(Ui.dp(this, 4), Ui.dp(this, 3), Ui.dp(this, 6), Ui.dp(this, 3));
        timelineBar.setClickable(true);

        playButton = topIconButton(R.drawable.ic_lumina_play,
                Tr.t("studio_anim_play", "Reproducir"), v -> togglePlayback());
        timelineBar.addView(playButton);

        timelineSeek = new SeekBar(this);
        timelineSeek.setMax(1000);
        timelineSeek.setContentDescription(Tr.t("studio_timeline", "Línea de tiempo"));
        timelineSeek.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override
            public void onProgressChanged(SeekBar seekBar, int progress, boolean fromUser) {
                if (!fromUser || suppressTimeline) return;
                final float time = animationDuration * (progress / 1000f);
                animationTime = Math.max(0f, Math.min(animationDuration, time));
                updateTimelineText();
                if (glView != null) {
                    glView.queueEvent(() -> {
                        renderer.setAnimationTime(animationTime);
                        glView.requestRender();
                    });
                }
            }

            @Override
            public void onStartTrackingTouch(SeekBar seekBar) {
                if (animationPlaying) {
                    animationPlaying = false;
                    if (glView != null) glView.queueEvent(() -> renderer.setAnimationPlaying(false));
                    updateTimelineUi();
                }
            }

            @Override
            public void onStopTrackingTouch(SeekBar seekBar) {
            }
        });
        timelineBar.addView(timelineSeek, Ui.weight(1));

        timelineLabel = Ui.text(this, "", 11.5f, Ui.TEXT_2);
        timelineLabel.setSingleLine(true);
        timelineLabel.setPadding(Ui.dp(this, 4), 0, Ui.dp(this, 8), 0);
        timelineLabel.setContentDescription(Tr.t("studio_anim_duration", "Duración de animación"));
        timelineLabel.setOnClickListener(v -> openAnimationDurationDialog());
        timelineBar.addView(timelineLabel);

        TextView addKey = actionChip(Tr.t("studio_anim_add_key", "+ Clave"), v -> addKeyframeAtPlayhead());
        timelineBar.addView(addKey);
        TextView removeKey = actionChip(Tr.t("studio_anim_remove_key", "− Clave"), v -> removeKeyframeAtPlayhead());
        timelineBar.addView(removeKey);
        loopChip = labelledChip(R.drawable.ic_lumina_refresh, Tr.t("studio_anim_loop", "Bucle"));
        loopChip.setOnClickListener(v -> {
            if (glView == null) return;
            final boolean target = !animationLoop;
            queueStateAction(() -> renderer.setAnimationLoop(target), null);
        });
        timelineBar.addView(loopChip);

        FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT,
                Gravity.TOP | Gravity.CENTER_HORIZONTAL);
        lp.topMargin = Ui.dp(this, 54);
        lp.leftMargin = Ui.dp(this, 8);
        lp.rightMargin = Ui.dp(this, 8);
        root.addView(timelineBar, lp);
    }

    private void updateTimelineUi() {
        if (timelineSeek == null || timelineLabel == null) return;
        float duration = Math.max(0.5f, animationDuration);
        float ratio = Math.max(0f, Math.min(1f, animationTime / duration));
        suppressTimeline = true;
        timelineSeek.setProgress(Math.round(ratio * 1000f));
        suppressTimeline = false;
        updateTimelineText();
        if (playButton != null) {
            playButton.setImageResource(animationPlaying ? R.drawable.ic_lumina_pause : R.drawable.ic_lumina_play);
            playButton.setContentDescription(animationPlaying
                    ? Tr.t("studio_anim_pause", "Pausar") : Tr.t("studio_anim_play", "Reproducir"));
        }
        styleChip(loopChip, animationLoop);
    }

    private void updateTimelineText() {
        if (timelineLabel == null) return;
        String pattern = Tr.t("studio_anim_keys", "%d claves");
        if (pattern == null || !pattern.contains("%d")) pattern = "%d claves";
        timelineLabel.setText(String.format(Locale.ROOT, "%.1f / %.1f s", animationTime, animationDuration)
                + " · " + String.format(Locale.ROOT, pattern, keyframeCount));
    }

    private void togglePlayback() {
        if (glView == null) return;
        final boolean target = !animationPlaying;
        queueStateAction(() -> renderer.setAnimationPlaying(target), null);
    }

    private void addKeyframeAtPlayhead() {
        if (selectedTitle == null) {
            toast(Tr.t("studio_props_no_selection", "Selecciona un objeto primero"));
            return;
        }
        queueStateAction(renderer::addKeyframe, Tr.t("studio_anim_key_added", "Clave añadida"));
    }

    private void removeKeyframeAtPlayhead() {
        if (selectedTitle == null) {
            toast(Tr.t("studio_props_no_selection", "Selecciona un objeto primero"));
            return;
        }
        if (keyframeCount <= 0) {
            toast(Tr.t("studio_anim_no_keys", "El objeto no tiene claves"));
            return;
        }
        queueStateAction(renderer::removeKeyframe, Tr.t("studio_anim_key_removed", "Clave eliminada"));
    }

    private void openAnimationDurationDialog() {
        Dialogs.input(this, Tr.t("studio_anim_duration", "Duración de animación"),
                Tr.t("studio_anim_duration_hint", "Segundos (0.5 - 600)"),
                String.format(Locale.ROOT, "%.1f", animationDuration), value -> {
                    float duration = parseFloatValue(value);
                    if (!Float.isFinite(duration) || duration < 0.5f || duration > 600f) {
                        return Tr.t("studio_anim_duration_invalid", "Usa un número entre 0.5 y 600");
                    }
                    return null;
                }, value -> {
                    final float duration = parseFloatValue(value);
                    queueStateAction(() -> renderer.setAnimationDuration(duration), null);
                });
    }

    private void scheduleAnimationTick() {
        if (tickScheduled || !animationPlaying) return;
        tickScheduled = true;
        if (animationTick == null) {
            animationTick = () -> {
                tickScheduled = false;
                if (!animationPlaying || glView == null) return;
                glView.queueEvent(() -> {
                    if (!animationPlaying) return;
                    renderer.advanceAnimation(0.033f);
                    final StudioRenderer.State state = renderer.state();
                    glView.requestRender();
                    runOnUiThread(() -> {
                        if (isFinishing() || isDestroyed()) return;
                        applyState(state);
                    });
                });
            };
        }
        uiHandler.postDelayed(animationTick, 33);
    }

    private static float parseFloatValue(String raw) {
        if (raw == null) return Float.NaN;
        try {
            float value = Float.parseFloat(raw.trim().replace(',', '.'));
            return Float.isFinite(value) ? value : Float.NaN;
        } catch (NumberFormatException e) {
            return Float.NaN;
        }
    }

    private static int parseIntValue(String raw) {
        if (raw == null) return -1;
        try {
            return Integer.parseInt(raw.trim());
        } catch (NumberFormatException e) {
            return -1;
        }
    }

    // ------------------------------------------------------------ viewport gestures

    private void queueGl(Runnable action) {
        if (glView == null || action == null) return;
        glView.queueEvent(() -> {
            action.run();
            glView.requestRender();
        });
    }

    private boolean onViewportTouch(View v, MotionEvent e) {
        switch (e.getActionMasked()) {
            case MotionEvent.ACTION_DOWN:
                activePointerId = e.getPointerId(0);
                downX = lastX = e.getX(0);
                downY = lastY = e.getY(0);
                lastMidX = downX;
                lastMidY = downY;
                lastSpan = 0f;
                multiTouch = false;
                touchMoved = false;
                transformHistoryRecorded = false;
                return true;

            case MotionEvent.ACTION_POINTER_DOWN:
                if (e.getPointerCount() >= 2) {
                    multiTouch = true;
                    touchMoved = true;
                    transformHistoryRecorded = false;
                    lastSpan = pointerSpan(e);
                    lastMidX = (e.getX(0) + e.getX(1)) * 0.5f;
                    lastMidY = (e.getY(0) + e.getY(1)) * 0.5f;
                }
                return true;

            case MotionEvent.ACTION_MOVE:
                if (e.getPointerCount() >= 2) {
                    multiTouch = true;
                    touchMoved = true;
                    float span = pointerSpan(e);
                    float midX = (e.getX(0) + e.getX(1)) * 0.5f;
                    float midY = (e.getY(0) + e.getY(1)) * 0.5f;
                    if (lastSpan > 0.01f && span > 0.01f) {
                        final float factor = span / lastSpan;
                        if (Math.abs(factor - 1f) > 0.001f) queueGl(() -> renderer.zoom(factor));
                    }
                    final float dx = midX - lastMidX;
                    final float dy = midY - lastMidY;
                    if (dx != 0f || dy != 0f) {
                        final int viewportHeight = Math.max(1, glView.getHeight());
                        queueGl(() -> renderer.pan(dx, dy, viewportHeight));
                    }
                    lastSpan = span;
                    lastMidX = midX;
                    lastMidY = midY;
                    hideGestureHint();
                } else if (e.getPointerCount() == 1) {
                    int index = e.findPointerIndex(activePointerId);
                    if (index < 0) index = 0;
                    float x = e.getX(index);
                    float y = e.getY(index);
                    if (multiTouch) {
                        lastX = x;
                        lastY = y;
                        return true;
                    }
                    float dx = x - lastX;
                    float dy = y - lastY;
                    if (!touchMoved && (Math.abs(x - downX) > touchSlop || Math.abs(y - downY) > touchSlop)) {
                        touchMoved = true;
                        dx = x - downX;
                        dy = y - downY;
                    }
                    lastX = x;
                    lastY = y;
                    if (touchMoved && (dx != 0f || dy != 0f)) {
                        boolean canTransform = editing
                                ? selectedElementIndex >= 0 && transformMode != StudioTransform.Mode.NONE
                                : selectedTitle != null && transformMode != StudioTransform.Mode.NONE;
                        if (canTransform) {
                            final float fdx = dx, fdy = dy;
                            final StudioTransform.Mode mode = transformMode;
                            final StudioTransform.Axis axis = transformAxis;
                            final int viewportHeight = Math.max(1, glView.getHeight());
                            final boolean recordHistory = !transformHistoryRecorded;
                            transformHistoryRecorded = true;
                            queueGl(() -> {
                                if (recordHistory) renderer.beginTransform();
                                renderer.transformSelected(mode, axis, fdx, fdy, viewportHeight);
                            });
                        } else {
                            final float fdx = dx, fdy = dy;
                            queueGl(() -> renderer.orbit(fdx, fdy));
                        }
                        hideGestureHint();
                    }
                }
                return true;

            case MotionEvent.ACTION_POINTER_UP:
                int upIndex = e.getActionIndex();
                int newIndex = upIndex == 0 ? 1 : 0;
                if (newIndex < e.getPointerCount()) {
                    activePointerId = e.getPointerId(newIndex);
                    lastX = e.getX(newIndex);
                    lastY = e.getY(newIndex);
                }
                lastSpan = 0f;
                multiTouch = true;
                transformHistoryRecorded = false;
                return true;

            case MotionEvent.ACTION_UP:
            case MotionEvent.ACTION_CANCEL:
                boolean tap = e.getActionMasked() == MotionEvent.ACTION_UP && !multiTouch && !touchMoved;
                lastSpan = 0f;
                activePointerId = -1;
                multiTouch = false;
                touchMoved = false;
                transformHistoryRecorded = false;
                if (tap) {
                    if (hitsOrientationGizmo(downX, downY)) {
                        openViewDialog();
                    } else if (editing) {
                        pickElementAt(downX, downY);
                    } else {
                        pickAt(downX, downY);
                    }
                }
                return true;

            default:
                return true;
        }
    }

    private boolean hitsOrientationGizmo(float x, float y) {
        if (glView == null) return false;
        int w = Math.max(1, glView.getWidth());
        int h = Math.max(1, glView.getHeight());
        float density = getResources().getDisplayMetrics().density;
        int[] rect = StudioRenderer.orientationGizmoScreenRect(w, h, density);
        float slop = Ui.dp(this, 10);
        return x >= rect[0] - slop && x <= rect[2] + slop
                && y >= rect[1] - slop && y <= rect[3] + slop;
    }

    private static float pointerSpan(MotionEvent e) {
        float dx = e.getX(0) - e.getX(1);
        float dy = e.getY(0) - e.getY(1);
        return (float) Math.sqrt(dx * dx + dy * dy);
    }
}
