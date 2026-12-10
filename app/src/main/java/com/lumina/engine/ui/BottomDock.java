package com.lumina.engine.ui;

import android.content.Context;
import android.graphics.Typeface;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

import com.lumina.engine.CodeEditor.smart.BuildError;
import com.lumina.engine.R;

import java.util.List;

/**
 *  bottom dock shared by the build errors console and Logcat. Only one tab is visible
 * at a time and the whole dock can be closed to reclaim the viewport.
 */
public class BottomDock extends LinearLayout {
    private final BuildConsole errors;
    private final LogcatConsole logcat;
    private final ProfilerConsole profiler;
    private final FrameLayout body;
    private final LinearLayout head;
    private View line;
    private final TextView errorsTab, logcatTab, profilerTab;
    private final ImageView errorsIcon, logcatIcon, profilerIcon;
    private final View grip;
    private final ImageView expandBtn;
    private Runnable onVisibilityChanged;
    private int panelHeight;
    private boolean expanded;
    private boolean lastWasLogcat;
    private float dragStartY;
    private int dragStartHeight;
    private int dockLeft, dockRight;

    public BottomDock(Context c, BuildConsole errors, LogcatConsole logcat, ProfilerConsole profiler) {
        super(c);
        this.errors = errors;
        this.logcat = logcat;
        this.profiler = profiler;
        setOrientation(VERTICAL);
        setBackground(Ui.rounded(0xE61A1D22, Ui.dp(c, 14), Ui.BORDER, 1));
        setClickable(true);
        setVisibility(VISIBLE);

        LinearLayout gripRow = Ui.row(c);
        grip = gripRow;
        gripRow.setGravity(Gravity.CENTER);
        gripRow.setMinimumHeight(Ui.dp(c, 6));
        View bar = new View(c);
        bar.setBackground(Ui.rounded(Ui.TEXT_3, Ui.dp(c, 2)));
        gripRow.addView(bar, new LinearLayout.LayoutParams(Ui.dp(c, 24), Ui.dp(c, 2)));
        gripRow.setOnTouchListener((v, e) -> {
            switch (e.getActionMasked()) {
                case android.view.MotionEvent.ACTION_DOWN:
                    dragStartY = e.getRawY();
                    dragStartHeight = getHeight() > 0 ? getHeight() : panelHeight;
                    return true;
                case android.view.MotionEvent.ACTION_MOVE:
                    int max = getRootView() == null ? 0 : getRootView().getHeight() - Ui.dp(c, 90);
                    int wanted = dragStartHeight + Math.round(dragStartY - e.getRawY());
                    if (max > 0) wanted = Math.min(wanted, max);
                    wanted = Math.max(Ui.dp(c, 140), wanted);
                    applyHeight(wanted);
                    if (onVisibilityChanged != null) onVisibilityChanged.run();
                    return true;
                case android.view.MotionEvent.ACTION_UP:
                case android.view.MotionEvent.ACTION_CANCEL:
                    Ui.prefs(c).edit().putInt("editor_bottom_dock_dp",
                            Math.round(getHeight() / c.getResources().getDisplayMetrics().density)).apply();
                    return true;
                default:
                    return false;
            }
        });
        addView(gripRow, Ui.matchWrap());

        head = Ui.row(c);
        head.setGravity(Gravity.CENTER_VERTICAL);
        head.setBackgroundColor(0);
        head.setPadding(Ui.dp(c, 4), 0, Ui.dp(c, 2), 0);
        head.setMinimumHeight(Ui.dp(c, 24));

        errorsTab = Ui.text(c, "", 10.5f, Ui.TEXT_2);
        errorsTab.setTypeface(Typeface.DEFAULT_BOLD);
        errorsTab.setGravity(Gravity.CENTER);
        errorsTab.setPadding(Ui.dp(c, 5), Ui.dp(c, 2), Ui.dp(c, 6), Ui.dp(c, 2));
        errorsIcon = Ui.smallIcon(c, R.drawable.ic_lumina_bug, Ui.TEXT_2, 12);
        LinearLayout err = tab(c, errorsIcon, errorsTab);
        err.setOnClickListener(v -> toggleErrors());
        head.addView(err, Ui.margins(new LinearLayout.LayoutParams(-2, -2), c, 0, 0, 4, 0));

        logcatTab = Ui.text(c, Tr.t("logcat_title", "Logcat"), 10.5f, Ui.TEXT_2);
        logcatTab.setTypeface(Typeface.DEFAULT_BOLD);
        logcatTab.setGravity(Gravity.CENTER);
        logcatTab.setPadding(Ui.dp(c, 5), Ui.dp(c, 2), Ui.dp(c, 6), Ui.dp(c, 2));
        logcatIcon = Ui.smallIcon(c, R.drawable.ic_lumina_terminal, Ui.TEXT_2, 12);
        LinearLayout log = tab(c, logcatIcon, logcatTab);
        log.setOnClickListener(v -> toggleLogcat());
        head.addView(log, new LinearLayout.LayoutParams(-2, -2));

        profilerTab = Ui.text(c, Tr.t("profiler_title", "Profiler"), 10.5f, Ui.TEXT_2);
        profilerTab.setTypeface(Typeface.DEFAULT_BOLD);
        profilerTab.setGravity(Gravity.CENTER);
        profilerTab.setPadding(Ui.dp(c, 5), Ui.dp(c, 2), Ui.dp(c, 6), Ui.dp(c, 2));
        profilerIcon = Ui.smallIcon(c, R.drawable.ic_lumina_bug, Ui.TEXT_2, 12);
        LinearLayout prof = tab(c, profilerIcon, profilerTab);
        prof.setOnClickListener(v -> toggleProfiler());
        head.addView(prof, Ui.margins(new LinearLayout.LayoutParams(-2, -2), c, 0, 0, 4, 0));

        head.addView(new View(c), new LinearLayout.LayoutParams(0, 1, 1f));
        expandBtn = Ui.iconButton(c, R.drawable.ic_lumina_expand_less, Tr.t("ui_collapse", "Collapse panel"), v -> toggleExpanded());
        head.addView(expandBtn, new LinearLayout.LayoutParams(Ui.dp(c, 22), Ui.dp(c, 20)));
        addView(head, Ui.matchWrap());

        line = new View(c);
        line.setBackgroundColor(Ui.BORDER);
        addView(line, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, Math.max(1, Ui.dp(c, 0.7f))));

        body = new FrameLayout(c);
        body.setBackgroundColor(Ui.SURFACE);
        addView(body, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));

        errors.setEmbedded(true);
        logcat.setEmbedded(true);
        errors.setOnCloseRequested(this::hide);
        logcat.setOnCloseRequested(this::hide);
        errors.setVisibility(GONE);
        logcat.setVisibility(GONE);
        profiler.setVisibility(GONE);
        body.addView(errors, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        body.addView(logcat, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        body.addView(profiler, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        collapse();
    }

    private LinearLayout tab(Context c, ImageView icon, TextView label) {
        LinearLayout row = Ui.row(c);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(Ui.dp(c, 6), Ui.dp(c, 2), Ui.dp(c, 8), Ui.dp(c, 2));
        row.setBackground(Ui.toggleBg(c));
        row.setClickable(true);
        row.addView(icon);
        row.addView(label);
        return row;
    }

    public void setOnVisibilityChanged(Runnable r) {
        onVisibilityChanged = r;
    }

    public void setPanelHeight(int height) {
        panelHeight = height;
        applyHeight(height);
    }

    /** Applies the saved height, or the orientation default when there is none. */
    public void setDefaultHeight(int fallback) {
        int saved = Ui.prefs(getContext()).getInt("editor_bottom_dock_dp", 0);
        int height = saved > 0 ? Ui.dp(getContext(), saved) : fallback;
        int max = getResources().getDisplayMetrics().heightPixels - Ui.dp(getContext(), 90);
        panelHeight = Math.max(Ui.dp(getContext(), 140), Math.min(height, max));
        if (expanded) applyHeight(panelHeight);
    }

    private void applyHeight(int height) {
        panelHeight = height;
        ViewGroup.LayoutParams raw = getLayoutParams();
        if (raw instanceof FrameLayout.LayoutParams) {
            FrameLayout.LayoutParams lp = (FrameLayout.LayoutParams) raw;
            lp.height = height;
            setLayoutParams(lp);
        }
    }

    public void setBottomInset(int px) {
        ViewGroup.LayoutParams raw = getLayoutParams();
        if (raw instanceof FrameLayout.LayoutParams) {
            FrameLayout.LayoutParams lp = (FrameLayout.LayoutParams) raw;
            lp.bottomMargin = Math.max(0, px);
            setLayoutParams(lp);
        }
    }

    public boolean isExpanded() { return expanded; }

    /** Keeps the expanded console between the side docks; collapsed it floats centered. */
    public void setDockInsets(int left, int right) {
        dockLeft = Math.max(0, left);
        dockRight = Math.max(0, right);
        applyChrome();
    }

    private void applyChrome() {
        ViewGroup.LayoutParams raw = getLayoutParams();
        if (!(raw instanceof FrameLayout.LayoutParams)) return;
        FrameLayout.LayoutParams lp = (FrameLayout.LayoutParams) raw;
        if (expanded) {
            lp.width = ViewGroup.LayoutParams.MATCH_PARENT;
            lp.gravity = Gravity.BOTTOM;
            lp.leftMargin = dockLeft;
            lp.rightMargin = dockRight;
            line.setVisibility(VISIBLE);
            setBackground(Ui.rounded(0xF01A1D22, Ui.dp(getContext(), 12), Ui.BORDER, 1));
        } else {
            lp.width = ViewGroup.LayoutParams.WRAP_CONTENT;
            lp.gravity = Gravity.BOTTOM | Gravity.CENTER_HORIZONTAL;
            lp.leftMargin = 0;
            lp.rightMargin = 0;
            line.setVisibility(GONE);
            setBackground(Ui.rounded(0xE61A1D22, Ui.dp(getContext(), 14), Ui.BORDER, 1));
        }
        setLayoutParams(lp);
    }

    public boolean isShowingErrors() {
        return expanded && errors.getVisibility() == VISIBLE;
    }

    public boolean isShowingLogcat() {
        return expanded && logcat.getVisibility() == VISIBLE;
    }

    public boolean isShowingProfiler() {
        return expanded && profiler.getVisibility() == VISIBLE;
    }

    public void toggleErrors() {
        if (isShowingErrors()) collapse();
        else showErrors();
    }

    public void toggleLogcat() {
        if (isShowingLogcat()) collapse();
        else showLogcat();
    }

    public void toggleProfiler() {
        if (isShowingProfiler()) collapse();
        else showProfiler();
    }

    public void showErrors() {
        setVisibility(VISIBLE);
        lastWasLogcat = false;
        open();
        logcat.hide();
        profiler.hide();
        errors.reveal();
        paintTabs();
        notifyVisibility();
    }

    public void showErrors(List<BuildError> es, String plainText) {
        errors.show(es, plainText);
        setVisibility(VISIBLE);
        lastWasLogcat = false;
        open();
        logcat.hide();
        profiler.hide();
        errors.setVisibility(VISIBLE);
        paintTabs();
        notifyVisibility();
    }

    public void showLogcat() {
        setVisibility(VISIBLE);
        lastWasLogcat = true;
        open();
        errors.hide();
        profiler.hide();
        logcat.show();
        paintTabs();
        notifyVisibility();
    }

    public void showProfiler() {
        setVisibility(VISIBLE);
        open();
        errors.hide();
        logcat.hide();
        profiler.show();
        paintTabs();
        notifyVisibility();
    }

    public void hide() {
        collapse();
    }

    public void collapse() {
        expanded = false;
        grip.setVisibility(GONE);
        body.setVisibility(GONE);
        ViewGroup.LayoutParams raw = getLayoutParams();
        if (raw instanceof FrameLayout.LayoutParams) {
            FrameLayout.LayoutParams lp = (FrameLayout.LayoutParams) raw;
            lp.height = ViewGroup.LayoutParams.WRAP_CONTENT;
            setLayoutParams(lp);
        }
        if (expandBtn != null) {
            expandBtn.setImageResource(R.drawable.ic_lumina_expand_less);
            expandBtn.setContentDescription(Tr.t("ui_expand", "Expand panel"));
        }
        applyChrome();
        paintTabs();
        notifyVisibility();
    }

    private void open() {
        expanded = true;
        grip.setVisibility(VISIBLE);
        body.setVisibility(VISIBLE);
        applyHeight(panelHeight > 0 ? panelHeight : Ui.dp(getContext(), 240));
        if (expandBtn != null) {
            expandBtn.setImageResource(R.drawable.ic_lumina_expand_more);
            expandBtn.setContentDescription(Tr.t("ui_collapse", "Collapse panel"));
        }
        applyChrome();
        paintTabs();
    }

    private void toggleExpanded() {
        if (expanded) collapse();
        else if (lastWasLogcat) showLogcat();
        else showErrors();
    }

    public void refreshTabs() {
        paintTabs();
    }

    private void paintTabs() {
        boolean e = isShowingErrors(), l = isShowingLogcat(), p = isShowingProfiler();
        errorsTab.setText(Tr.t("console_title", "Errors") + " (" + errors.count() + ")");
        errorsTab.setTextColor(e ? Ui.ACCENT : Ui.TEXT_2);
        logcatTab.setTextColor(l ? Ui.ACCENT : Ui.TEXT_2);
        profilerTab.setTextColor(p ? Ui.ACCENT : Ui.TEXT_2);
        errorsIcon.setImageTintList(android.content.res.ColorStateList.valueOf(e ? Ui.ACCENT : Ui.TEXT_2));
        logcatIcon.setImageTintList(android.content.res.ColorStateList.valueOf(l ? Ui.ACCENT : Ui.TEXT_2));
        profilerIcon.setImageTintList(android.content.res.ColorStateList.valueOf(p ? Ui.ACCENT : Ui.TEXT_2));
        ((View) errorsTab.getParent()).setSelected(e);
        ((View) logcatTab.getParent()).setSelected(l);
        ((View) profilerTab.getParent()).setSelected(p);
    }

    private void notifyVisibility() {
        if (onVisibilityChanged != null) onVisibilityChanged.run();
    }
}
