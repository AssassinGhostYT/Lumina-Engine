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
 * Godot-style bottom dock shared by the build errors console and Logcat. Only one tab is visible
 * at a time and the whole dock can be closed to reclaim the viewport.
 */
public class BottomDock extends LinearLayout {
    private final BuildConsole errors;
    private final LogcatConsole logcat;
    private final FrameLayout body;
    private final TextView errorsTab, logcatTab;
    private final ImageView errorsIcon, logcatIcon;
    private Runnable onVisibilityChanged;
    private int panelHeight;

    public BottomDock(Context c, BuildConsole errors, LogcatConsole logcat) {
        super(c);
        this.errors = errors;
        this.logcat = logcat;
        setOrientation(VERTICAL);
        setBackgroundColor(Ui.SURFACE);
        setClickable(true);
        setVisibility(GONE);

        LinearLayout head = Ui.row(c);
        head.setGravity(Gravity.CENTER_VERTICAL);
        head.setBackgroundColor(Ui.SURFACE_2);
        head.setPadding(Ui.dp(c, 6), Ui.dp(c, 2), Ui.dp(c, 4), Ui.dp(c, 2));
        head.setMinimumHeight(Ui.dp(c, 34));

        errorsTab = Ui.text(c, "", 12.5f, Ui.TEXT_2);
        errorsTab.setTypeface(Typeface.DEFAULT_BOLD);
        errorsTab.setGravity(Gravity.CENTER);
        errorsTab.setPadding(Ui.dp(c, 8), Ui.dp(c, 5), Ui.dp(c, 10), Ui.dp(c, 5));
        errorsIcon = Ui.smallIcon(c, R.drawable.ic_lumina_bug, Ui.TEXT_2, 16);
        LinearLayout err = tab(c, errorsIcon, errorsTab);
        err.setOnClickListener(v -> toggleErrors());
        head.addView(err, Ui.margins(new LinearLayout.LayoutParams(-2, -2), c, 0, 0, 4, 0));

        logcatTab = Ui.text(c, Tr.t("logcat_title", "Logcat"), 12.5f, Ui.TEXT_2);
        logcatTab.setTypeface(Typeface.DEFAULT_BOLD);
        logcatTab.setGravity(Gravity.CENTER);
        logcatTab.setPadding(Ui.dp(c, 8), Ui.dp(c, 5), Ui.dp(c, 10), Ui.dp(c, 5));
        logcatIcon = Ui.smallIcon(c, R.drawable.ic_lumina_terminal, Ui.TEXT_2, 16);
        LinearLayout log = tab(c, logcatIcon, logcatTab);
        log.setOnClickListener(v -> toggleLogcat());
        head.addView(log, new LinearLayout.LayoutParams(-2, -2));

        head.addView(new View(c), new LinearLayout.LayoutParams(0, 1, 1f));
        head.addView(Ui.iconButton(c, R.drawable.ic_lumina_close, Tr.t("close", "Close"), v -> hide()));
        addView(head, Ui.matchWrap());

        View line = new View(c);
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
        body.addView(errors, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        body.addView(logcat, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        paintTabs();
    }

    private LinearLayout tab(Context c, ImageView icon, TextView label) {
        LinearLayout row = Ui.row(c);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(Ui.dp(c, 8), Ui.dp(c, 3), Ui.dp(c, 10), Ui.dp(c, 3));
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

    public boolean isShowingErrors() {
        return getVisibility() == VISIBLE && errors.getVisibility() == VISIBLE;
    }

    public boolean isShowingLogcat() {
        return getVisibility() == VISIBLE && logcat.getVisibility() == VISIBLE;
    }

    public void toggleErrors() {
        if (isShowingErrors()) hide();
        else showErrors();
    }

    public void toggleLogcat() {
        if (isShowingLogcat()) hide();
        else showLogcat();
    }

    public void showErrors() {
        setVisibility(VISIBLE);
        logcat.hide();
        errors.reveal();
        paintTabs();
        notifyVisibility();
    }

    public void showErrors(List<BuildError> es, String plainText) {
        errors.show(es, plainText);
        setVisibility(VISIBLE);
        logcat.hide();
        errors.setVisibility(VISIBLE);
        paintTabs();
        notifyVisibility();
    }

    public void showLogcat() {
        setVisibility(VISIBLE);
        errors.hide();
        logcat.show();
        paintTabs();
        notifyVisibility();
    }

    public void hide() {
        errors.hide();
        logcat.hide();
        setVisibility(GONE);
        paintTabs();
        notifyVisibility();
    }

    public void refreshTabs() {
        paintTabs();
    }

    private void paintTabs() {
        boolean e = isShowingErrors(), l = isShowingLogcat();
        errorsTab.setText(Tr.t("console_title", "Errors") + " (" + errors.count() + ")");
        errorsTab.setTextColor(e ? Ui.ACCENT : Ui.TEXT_2);
        logcatTab.setTextColor(l ? Ui.ACCENT : Ui.TEXT_2);
        errorsIcon.setImageTintList(android.content.res.ColorStateList.valueOf(e ? Ui.ACCENT : Ui.TEXT_2));
        logcatIcon.setImageTintList(android.content.res.ColorStateList.valueOf(l ? Ui.ACCENT : Ui.TEXT_2));
        ((View) errorsTab.getParent()).setSelected(e);
        ((View) logcatTab.getParent()).setSelected(l);
    }

    private void notifyVisibility() {
        if (onVisibilityChanged != null) onVisibilityChanged.run();
    }
}
