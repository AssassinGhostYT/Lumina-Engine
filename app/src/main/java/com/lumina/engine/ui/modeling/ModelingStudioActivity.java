package com.lumina.engine.ui.modeling;

import android.app.Activity;
import android.content.Intent;
import android.content.res.ColorStateList;
import android.graphics.Typeface;
import android.opengl.GLSurfaceView;
import android.os.Bundle;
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
    private LinearLayout gridButton;
    private LinearLayout transformBar;
    private LinearLayout editBar;
    private LinearLayout editButtonChip;
    private LinearLayout duplicateButton;
    private LinearLayout deleteButton;
    private AddMenuOverlay addMenu;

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

        // Bottom toolbar: view controls.
        LinearLayout toolbar = Ui.row(this);
        toolbar.setBackground(Ui.rounded(0xF224272C, Ui.dp(this, 16), Ui.BORDER, 1));
        toolbar.setElevation(Ui.dp(this, 8));
        toolbar.setPadding(Ui.dp(this, 4), Ui.dp(this, 4), Ui.dp(this, 4), Ui.dp(this, 4));
        toolbar.setClickable(true);

        LinearLayout reset = toolButton(R.drawable.ic_lumina_fit, Tr.t("studio_reset_view", "Centrar vista"), false,
                v -> queueGl(renderer::resetView));
        toolbar.addView(reset);
        gridButton = toolButton(R.drawable.ic_lumina_grid, Tr.t("studio_grid", "Rejilla"), true, null);
        gridButton.setOnClickListener(v -> toggleGrid());
        toolbar.addView(gridButton);

        FrameLayout.LayoutParams toolbarLp = new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT,
                Gravity.BOTTOM | Gravity.CENTER_HORIZONTAL);
        toolbarLp.bottomMargin = Ui.dp(this, 10);
        root.addView(toolbar, toolbarLp);

        buildTransformBar();
        buildEditBar();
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
        boolean wasEditing = editing;
        editing = state.editing;
        editElement = state.element == null ? StudioEdit.Element.VERTEX : state.element;
        selectedElementIndex = state.selectedElement;
        selectedPrimitive = state.selectedPrimitive;
        selectedSnapshot = state.selected;
        selectedTitle = state.selectedPrimitive == null ? null : titleOf(state.selectedPrimitive);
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
            runOnUiThread(() -> {
                if (isFinishing() || isDestroyed()) return;
                try {
                    StudioSceneIO.save(file, snapshot);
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
        final ArrayList<StudioObject> loaded;
        try {
            loaded = StudioSceneIO.load(file);
        } catch (Throwable ignored) {
            toast(Tr.t("studio_open_error", "No se pudo abrir la escena"));
            return;
        }
        final String name = sceneBaseName(file.getName());
        if (glView == null) return;
        glView.queueEvent(() -> {
            renderer.loadObjects(loaded);
            final StudioRenderer.State state = renderer.state();
            glView.requestRender();
            runOnUiThread(() -> {
                if (isFinishing() || isDestroyed()) return;
                sceneName = name;
                transformMode = StudioTransform.Mode.NONE;
                transformAxis = StudioTransform.Axis.FREE;
                applyState(state);
                toast(Tr.t("studio_opened_scene", "Escena abierta") + ": " + name);
            });
        });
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
                return true;

            case MotionEvent.ACTION_POINTER_DOWN:
                if (e.getPointerCount() >= 2) {
                    multiTouch = true;
                    touchMoved = true;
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
                            queueGl(() -> renderer.transformSelected(mode, axis, fdx, fdy, viewportHeight));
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
                return true;

            case MotionEvent.ACTION_UP:
            case MotionEvent.ACTION_CANCEL:
                boolean tap = e.getActionMasked() == MotionEvent.ACTION_UP && !multiTouch && !touchMoved;
                lastSpan = 0f;
                activePointerId = -1;
                multiTouch = false;
                touchMoved = false;
                if (tap) {
                    if (editing) pickElementAt(downX, downY);
                    else pickAt(downX, downY);
                }
                return true;

            default:
                return true;
        }
    }

    private static float pointerSpan(MotionEvent e) {
        float dx = e.getX(0) - e.getX(1);
        float dy = e.getY(0) - e.getY(1);
        return (float) Math.sqrt(dx * dx + dy * dy);
    }
}
