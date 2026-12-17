package com.lumina.engine.ui.modeling;

import android.app.Activity;
import android.content.Intent;
import android.content.res.ColorStateList;
import android.graphics.Typeface;
import android.opengl.GLSurfaceView;
import android.os.Bundle;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

import androidx.appcompat.app.AppCompatActivity;

import com.lumina.engine.R;
import com.lumina.engine.ui.Tr;
import com.lumina.engine.ui.Ui;

import java.util.Locale;

/**
 * Full-screen modeling studio (phase 1): empty 3D scene with floor grid and axes, orbit/pan/zoom
 * camera, a compact toolbar and the Add menu with search, icon categories and compact rows.
 */
public class ModelingStudioActivity extends AppCompatActivity {
    private static final int GL_BACKGROUND = 0xFF14171B;

    private GLSurfaceView glView;
    private StudioRenderer renderer;
    private FrameLayout root;
    private TextView sceneSubtitle;
    private TextView gestureHint;
    private LinearLayout gridButton;
    private AddMenuOverlay addMenu;

    private boolean gridVisible = true;
    private boolean hintHidden;
    private int objectCount;

    private int activePointerId = -1;
    private float lastX, lastY, lastMidX, lastMidY, lastSpan;

    public static void open(Activity from) {
        if (from == null) return;
        from.startActivity(new Intent(from, ModelingStudioActivity.class));
    }

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        Tr.init(this);
        renderer = new StudioRenderer();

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
        super.onBackPressed();
    }

    // ------------------------------------------------------------ controls

    private void buildOverlayControls() {
        // Top bar: back, studio title / scene state and the primary Add button.
        LinearLayout topWrap = Ui.column(this);
        topWrap.setBackgroundColor(0xF21C2025);
        topWrap.setClickable(true);

        LinearLayout topBar = Ui.row(this);
        topBar.setPadding(Ui.dp(this, 6), Ui.dp(this, 5), Ui.dp(this, 8), Ui.dp(this, 5));
        topBar.setMinimumHeight(Ui.dp(this, 47));

        ImageView back = Ui.iconButton(this, R.drawable.ic_lumina_arrow_back,
                Tr.t("studio_exit", "Salir del estudio"), v -> finish());
        back.setLayoutParams(new LinearLayout.LayoutParams(Ui.dp(this, 36), Ui.dp(this, 36)));
        int backPad = Ui.dp(this, 8);
        back.setPadding(backPad, backPad, backPad, backPad);
        topBar.addView(back);

        LinearLayout titles = Ui.column(this);
        titles.setPadding(Ui.dp(this, 4), 0, Ui.dp(this, 6), 0);
        TextView kicker = Ui.text(this, Tr.t("studio_title", "Estudio de modelos").toUpperCase(Locale.ROOT), 9.5f, Ui.ACCENT);
        kicker.setTypeface(Typeface.DEFAULT_BOLD);
        kicker.setLetterSpacing(0.08f);
        kicker.setSingleLine(true);
        titles.addView(kicker);
        sceneSubtitle = Ui.text(this, "", 13.5f, Ui.TEXT);
        sceneSubtitle.setTypeface(Typeface.DEFAULT_BOLD);
        sceneSubtitle.setSingleLine(true);
        titles.addView(sceneSubtitle);
        topBar.addView(titles, Ui.weight(1));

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

        // Bottom toolbar: view controls that work today.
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
        if (objectCount <= 0) {
            sceneSubtitle.setText(Tr.t("studio_scene_empty", "Escena vacía"));
        } else if (objectCount == 1) {
            sceneSubtitle.setText(Tr.t("studio_objects_one", "1 objeto"));
        } else {
            sceneSubtitle.setText(String.format(Locale.ROOT, Tr.t("studio_objects_n", "%d objetos"), objectCount));
        }
    }

    private void hideGestureHint() {
        if (hintHidden || gestureHint == null) return;
        hintHidden = true;
        gestureHint.animate().alpha(0f).setDuration(300).withEndAction(() -> {
            if (gestureHint != null) gestureHint.setVisibility(View.GONE);
        }).start();
    }

    // ------------------------------------------------------------ add menu

    private void openAddMenu() {
        if (addMenu != null) return;
        addMenu = new AddMenuOverlay(this, new AddMenuOverlay.Listener() {
            @Override
            public void onAdd(StudioPrimitive primitive, String title) {
                queueGl(() -> renderer.addPrimitive(primitive));
                objectCount++;
                refreshSceneLabels();
                hideGestureHint();
                Toast.makeText(ModelingStudioActivity.this,
                        Tr.t("studio_added", "Añadido") + ": " + title, Toast.LENGTH_SHORT).show();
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
                lastX = e.getX(0);
                lastY = e.getY(0);
                lastSpan = 0f;
                lastMidX = lastX;
                lastMidY = lastY;
                return true;

            case MotionEvent.ACTION_POINTER_DOWN:
                if (e.getPointerCount() >= 2) {
                    lastSpan = pointerSpan(e);
                    lastMidX = (e.getX(0) + e.getX(1)) * 0.5f;
                    lastMidY = (e.getY(0) + e.getY(1)) * 0.5f;
                }
                return true;

            case MotionEvent.ACTION_MOVE:
                if (e.getPointerCount() >= 2) {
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
                    final float dx = x - lastX;
                    final float dy = y - lastY;
                    lastX = x;
                    lastY = y;
                    if (dx != 0f || dy != 0f) queueGl(() -> renderer.orbit(dx, dy));
                    hideGestureHint();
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
                return true;

            case MotionEvent.ACTION_UP:
            case MotionEvent.ACTION_CANCEL:
                lastSpan = 0f;
                activePointerId = -1;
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
