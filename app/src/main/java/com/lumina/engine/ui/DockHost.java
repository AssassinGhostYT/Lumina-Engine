package com.lumina.engine.ui;

import android.content.Context;
import android.graphics.Color;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.ViewParent;
import android.widget.FrameLayout;
import android.widget.HorizontalScrollView;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

import com.lumina.engine.ui.tutorial.Tut;

import java.util.ArrayList;

/**
 * Godot-style tabbed dock. Holds several editor panels in one column and keeps only the selected
 * panel visible, so the centre viewport stays as wide as possible. Used by the landscape editor.
 */
public class DockHost extends LinearLayout {

    private final LinearLayout tabRow;
    private final LinearLayout collapsedRail;
    private final FrameLayout body;
    private final ArrayList<PanelHost.Panel> panels = new ArrayList<>();
    private final ArrayList<LinearLayout> tabs = new ArrayList<>();
    private final ArrayList<ImageView> railIcons = new ArrayList<>();
    private final boolean right;
    private final ImageView collapseBtn;
    private final HorizontalScrollView scroll;
    private PanelHost.Panel current;
    private boolean collapsed;
    private int expandedWidth;
    private Runnable onSizeChanged;

    public DockHost(Context c, boolean right) {
        super(c);
        this.right = right;
        setOrientation(VERTICAL);
        setBackgroundColor(Ui.SURFACE);
        setClickable(true);

        LinearLayout header = Ui.row(c);
        header.setBackgroundColor(Ui.SURFACE_2);
        header.setPadding(Ui.dp(c, 4), Ui.dp(c, 1), Ui.dp(c, 4), Ui.dp(c, 1));
        header.setMinimumHeight(Ui.dp(c, 34));

        scroll = new HorizontalScrollView(c);
        scroll.setHorizontalScrollBarEnabled(false);
        tabRow = Ui.row(c);
        scroll.addView(tabRow);
        header.addView(scroll, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        collapseBtn = Ui.iconButton(c, com.lumina.engine.R.drawable.ic_lumina_chevron_right, Tr.t("ui_collapse", "Collapse panel"), v -> toggleCollapsed());
        collapseBtn.setScaleX(right ? 1f : -1f);
        header.addView(collapseBtn, new LinearLayout.LayoutParams(Ui.dp(c, 30), Ui.dp(c, 28)));
        addView(header, Ui.matchWrap());

        View line = new View(c);
        line.setBackgroundColor(Ui.BORDER);
        addView(line, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, Math.max(1, Ui.dp(c, 0.7f))));

        body = new FrameLayout(c);
        body.setBackgroundColor(Ui.SURFACE);
        body.setClickable(true);
        addView(body, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));

        collapsedRail = Ui.column(c);
        collapsedRail.setGravity(Gravity.CENTER_HORIZONTAL);
        collapsedRail.setPadding(0, Ui.dp(c, 2), 0, Ui.dp(c, 2));
        collapsedRail.setVisibility(GONE);
        addView(collapsedRail, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));

        View edge = new View(c);
        edge.setBackgroundColor(Ui.BORDER);
        addView(edge, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, Math.max(1, Ui.dp(c, 0.7f))));
    }

    public void add(PanelHost.Panel p) {
        if (p == null) return;
        Context c = getContext();
        panels.add(p);

        LinearLayout tab = Ui.row(c);
        tab.setGravity(Gravity.CENTER);
        tab.setPadding(Ui.dp(c, 8), Ui.dp(c, 5), Ui.dp(c, 8), Ui.dp(c, 5));
        tab.setBackground(Ui.toggleBg(c));
        tab.setClickable(true);
        tab.setContentDescription(p.title());
        ImageView icon = Ui.smallIcon(c, p.icon() == 0 ? com.lumina.engine.R.drawable.ic_lumina_info : p.icon(), Ui.TEXT_2, 16);
        tab.addView(icon);
        TextView label = Ui.text(c, p.title(), 11.5f, Ui.TEXT_2);
        label.setMaxLines(1);
        label.setPadding(Ui.dp(c, 5), 0, 0, 0);
        tab.addView(label);
        tab.setOnClickListener(v -> {
            if (!collapsed && current == p) {
                setCollapsed(true);
                return;
            }
            setCollapsed(false);
            show(p);
        });
        Tut.tag(tab, "rail:" + p.getClass().getSimpleName().replace("Panel", "").toLowerCase());
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.setMargins(Ui.dp(c, 1), 0, Ui.dp(c, 1), 0);
        tabRow.addView(tab, lp);
        tabs.add(tab);

        ImageView rail = Ui.iconButton(c, p.icon() == 0 ? com.lumina.engine.R.drawable.ic_lumina_info : p.icon(), p.title(), v -> {
            setCollapsed(false);
            show(p);
        });
        rail.setPadding(Ui.dp(c, 6), Ui.dp(c, 8), Ui.dp(c, 6), Ui.dp(c, 8));
        LinearLayout.LayoutParams railLp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, Ui.dp(c, 40));
        railLp.setMargins(Ui.dp(c, 1), Ui.dp(c, 1), Ui.dp(c, 1), Ui.dp(c, 1));
        collapsedRail.addView(rail, railLp);
        railIcons.add(rail);
    }

    public boolean has(PanelHost.Panel p) {
        return panels.contains(p);
    }

    public PanelHost.Panel current() {
        return getVisibility() == VISIBLE && !collapsed ? current : null;
    }

    public boolean isShowing(PanelHost.Panel p) {
        return getVisibility() == VISIBLE && !collapsed && current == p;
    }

    public boolean isCollapsed() {
        return collapsed;
    }

    public void setExpandedWidth(int width) {
        expandedWidth = width;
    }

    public void setOnSizeChanged(Runnable r) {
        onSizeChanged = r;
    }

    public void toggleCollapsed() {
        setCollapsed(!collapsed);
    }

    public void setCollapsed(boolean on) {
        if (collapsed == on) return;
        collapsed = on;
        scroll.setVisibility(on ? GONE : VISIBLE);
        body.setVisibility(on ? GONE : VISIBLE);
        collapsedRail.setVisibility(on ? VISIBLE : GONE);
        Context c = getContext();
        int width = on ? Ui.dp(c, 40) : expandedWidth;
        ViewGroup.LayoutParams raw = getLayoutParams();
        if (raw instanceof LinearLayout.LayoutParams) {
            LinearLayout.LayoutParams lp = (LinearLayout.LayoutParams) raw;
            lp.width = width > 0 ? width : lp.width;
            setLayoutParams(lp);
        }
        collapseBtn.setScaleX((right ? 1f : -1f) * (on ? -1f : 1f));
        collapseBtn.setContentDescription(Tr.t(on ? "ui_expand" : "ui_collapse", on ? "Expand panel" : "Collapse panel"));
        Ui.prefs(c).edit().putBoolean(right ? "editor_dock_right_open" : "editor_dock_left_open", !on).apply();
        if (onSizeChanged != null) onSizeChanged.run();
    }

    /** Shows a panel; if it is not one of the dock tabs, nothing changes. */
    public boolean show(PanelHost.Panel p) {
        if (!panels.contains(p)) return false;
        if (current == p && body.getChildCount() > 0) return true;
        if (current != null && current != p) current.onHidden();
        current = p;
        body.removeAllViews();
        View v = p.view(getContext());
        ViewParent parent = v.getParent();
        if (parent instanceof ViewGroup) ((ViewGroup) parent).removeView(v);
        body.addView(v, Ui.match());
        select(p);
        p.onShown();
        return true;
    }

    public void hide() {
        if (current != null) current.onHidden();
        current = null;
        body.removeAllViews();
        select(null);
    }

    private void select(PanelHost.Panel p) {
        for (int i = 0; i < tabs.size(); i++) {
            LinearLayout tab = tabs.get(i);
            boolean on = panels.get(i) == p;
            tab.setSelected(on);
            for (int j = 0; j < tab.getChildCount(); j++) {
                View child = tab.getChildAt(j);
                if (child instanceof ImageView) {
                    ((ImageView) child).setImageTintList(android.content.res.ColorStateList.valueOf(on ? Ui.ACCENT : Ui.TEXT_2));
                } else if (child instanceof TextView) {
                    ((TextView) child).setTextColor(on ? Ui.ACCENT : Ui.TEXT_2);
                }
            }
        }
        for (int i = 0; i < railIcons.size(); i++) {
            railIcons.get(i).setImageTintList(android.content.res.ColorStateList.valueOf(panels.get(i) == p ? Ui.ACCENT : Ui.TEXT_2));
        }
    }
}
