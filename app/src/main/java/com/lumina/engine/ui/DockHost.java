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
import android.widget.ScrollView;
import android.widget.TextView;

import com.lumina.engine.ui.tutorial.Tut;

import java.util.ArrayList;

/**
 *  tabbed dock. Holds several editor panels in one column and keeps only the selected
 * panel visible, so the centre viewport stays as wide as possible. Used by the landscape editor.
 */
public class DockHost extends LinearLayout {

    private final LinearLayout tabRow;
    private final ScrollView collapsedScroll;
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
    private boolean stacked;
    private String prefKey;
    private int expandedWidth;
    private Runnable onSizeChanged;
    private Runnable collapseGroup;

    public DockHost(Context c, boolean right) {
        super(c);
        this.right = right;
        setOrientation(VERTICAL);
        setBackgroundColor(Ui.SURFACE);
        setClickable(true);

        LinearLayout header = Ui.row(c);
        header.setBackgroundColor(Ui.SURFACE_2);
        header.setPadding(Ui.dp(c, 1), 0, Ui.dp(c, 1), 0);
        header.setMinimumHeight(Ui.dp(c, 22));

        scroll = new HorizontalScrollView(c);
        scroll.setHorizontalScrollBarEnabled(false);
        tabRow = Ui.row(c);
        scroll.addView(tabRow);
        header.addView(scroll, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        collapseBtn = Ui.iconButton(c, com.lumina.engine.R.drawable.ic_lumina_chevron_right, Tr.t("ui_collapse", "Collapse panel"),
                v -> { if (collapseGroup != null) collapseGroup.run(); else toggleCollapsed(); });
        collapseBtn.setScaleX(right ? 1f : -1f);
        header.addView(collapseBtn, new LinearLayout.LayoutParams(Ui.dp(c, 22), Ui.dp(c, 20)));
        addView(header, Ui.matchWrap());

        View line = new View(c);
        line.setBackgroundColor(Ui.BORDER);
        addView(line, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, Math.max(1, Ui.dp(c, 0.7f))));

        body = new FrameLayout(c);
        body.setBackgroundColor(Ui.SURFACE);
        body.setClickable(true);
        addView(body, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));

        collapsedScroll = new ScrollView(c);
        collapsedScroll.setFillViewport(true);
        collapsedScroll.setVerticalScrollBarEnabled(false);
        collapsedScroll.setVisibility(GONE);
        collapsedRail = Ui.column(c);
        collapsedRail.setGravity(Gravity.CENTER_HORIZONTAL);
        collapsedRail.setPadding(0, Ui.dp(c, 1), 0, Ui.dp(c, 1));
        collapsedScroll.addView(collapsedRail, new ScrollView.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        addView(collapsedScroll, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));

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
        tab.setPadding(Ui.dp(c, 5), Ui.dp(c, 2), Ui.dp(c, 5), Ui.dp(c, 2));
        tab.setBackground(Ui.toggleBg(c));
        tab.setClickable(true);
        tab.setContentDescription(p.title());
        ImageView icon = Ui.smallIcon(c, p.icon() == 0 ? com.lumina.engine.R.drawable.ic_lumina_info : p.icon(), Ui.TEXT_2, 12);
        tab.addView(icon);
        TextView label = Ui.text(c, p.title(), 10, Ui.TEXT_2);
        label.setMaxLines(1);
        label.setPadding(Ui.dp(c, 3), 0, 0, 0);
        tab.addView(label);
        tab.setOnClickListener(v -> {
            if (!collapsed && current == p) {
                setCollapsed(true);
                return;
            }
            setCollapsed(false);
            show(p);
        });
        tab.setOnLongClickListener(v -> { tabMenu(p, v); return true; });
        Tut.tag(tab, "rail:" + p.getClass().getSimpleName().replace("Panel", "").toLowerCase());
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.setMargins(0, 0, Ui.dp(c, 1), 0);
        tabRow.addView(tab, lp);
        tabs.add(tab);

        ImageView rail = Ui.iconButton(c, p.icon() == 0 ? com.lumina.engine.R.drawable.ic_lumina_info : p.icon(), p.title(), v -> {
            setCollapsed(false);
            show(p);
        });
        rail.setOnLongClickListener(v -> { tabMenu(p, v); return true; });
        rail.setPadding(Ui.dp(c, 3), Ui.dp(c, 3), Ui.dp(c, 3), Ui.dp(c, 3));
        LinearLayout.LayoutParams railLp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, Ui.dp(c, 26));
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

    /** The last selected panel, even while the dock is collapsed. */
    public PanelHost.Panel selected() {
        return current;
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

    /** Vertical stack mode: collapsing hides the whole dock instead of leaving a 40 dp rail. */
    public void setStacked(boolean stacked) {
        this.stacked = stacked;
    }

    /** Overrides the preference used to remember the open / collapsed state. */
    public void setPrefKey(String key) {
        prefKey = key;
    }

    public void setOnSizeChanged(Runnable r) {
        onSizeChanged = r;
    }

    /** The header arrow runs this instead of collapsing only this dock (used by the left column). */
    public void setCollapseGroup(Runnable r) {
        collapseGroup = r;
    }

    public void toggleCollapsed() {
        setCollapsed(!collapsed);
    }

    public void setCollapsed(boolean on) {
        if (collapsed == on) return;
        collapsed = on;
        Context c = getContext();
        if (stacked) {
            scroll.setVisibility(on ? GONE : VISIBLE);
            body.setVisibility(on ? GONE : VISIBLE);
            collapsedScroll.setVisibility(GONE);
            setVisibility(on ? GONE : VISIBLE);
            collapseBtn.setScaleX((right ? 1f : -1f) * (on ? -1f : 1f));
            collapseBtn.setContentDescription(Tr.t(on ? "ui_expand" : "ui_collapse", on ? "Expand panel" : "Collapse panel"));
            Ui.prefs(c).edit().putBoolean(prefKey != null ? prefKey : (right ? "editor_dock_right_open_v2" : "editor_dock_left_open_v2"), !on).apply();
            if (onSizeChanged != null) onSizeChanged.run();
            return;
        }
        scroll.setVisibility(on ? GONE : VISIBLE);
        body.setVisibility(on ? GONE : VISIBLE);
        collapsedScroll.setVisibility(on ? VISIBLE : GONE);
        setVisibility(VISIBLE);
        int width = on ? Ui.dp(c, 28) : expandedWidth;
        ViewGroup.LayoutParams raw = getLayoutParams();
        if (raw instanceof LinearLayout.LayoutParams) {
            LinearLayout.LayoutParams lp = (LinearLayout.LayoutParams) raw;
            lp.width = width > 0 ? width : lp.width;
            setLayoutParams(lp);
        }
        collapseBtn.setScaleX((right ? 1f : -1f) * (on ? -1f : 1f));
        collapseBtn.setContentDescription(Tr.t(on ? "ui_expand" : "ui_collapse", on ? "Expand panel" : "Collapse panel"));
        Ui.prefs(c).edit().putBoolean(prefKey != null ? prefKey : (right ? "editor_dock_right_open_v2" : "editor_dock_left_open_v2"), !on).apply();
        if (onSizeChanged != null) onSizeChanged.run();
    }

    private String orderKey() {
        return right ? "editor_dock_order_right" : "editor_dock_order_left";
    }

    private void saveOrder() {
        StringBuilder b = new StringBuilder();
        for (PanelHost.Panel p : panels) {
            if (b.length() > 0) b.append(',');
            b.append(p.getClass().getSimpleName());
        }
        Ui.prefs(getContext()).edit().putString(orderKey(), b.toString()).apply();
    }

    /** Restores the tab order saved for this device (per dock side). */
    public void restoreOrder() {
        String saved = Ui.prefs(getContext()).getString(orderKey(), "");
        if (saved.isEmpty() || panels.size() < 2) return;
        ArrayList<PanelHost.Panel> sorted = new ArrayList<>();
        for (String name : saved.split(",")) {
            for (PanelHost.Panel p : panels)
                if (p.getClass().getSimpleName().equals(name) && !sorted.contains(p)) { sorted.add(p); break; }
        }
        for (PanelHost.Panel p : panels) if (!sorted.contains(p)) sorted.add(p);
        if (sorted.size() != panels.size()) return;
        ArrayList<LinearLayout> oldTabs = new ArrayList<>(tabs);
        ArrayList<ImageView> oldRails = new ArrayList<>(railIcons);
        ArrayList<PanelHost.Panel> oldPanels = new ArrayList<>(panels);
        panels.clear();
        panels.addAll(sorted);
        tabs.clear();
        railIcons.clear();
        for (PanelHost.Panel p : sorted) {
            int old = oldPanels.indexOf(p);
            tabs.add(oldTabs.get(old));
            railIcons.add(oldRails.get(old));
        }
        rebuildTabViews();
        select(current);
    }

    private void rebuildTabViews() {
        Context c = getContext();
        tabRow.removeAllViews();
        for (LinearLayout tab : tabs) {
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            lp.setMargins(0, 0, Ui.dp(c, 1), 0);
            tabRow.addView(tab, lp);
        }
        collapsedRail.removeAllViews();
        for (ImageView rail : railIcons) {
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, Ui.dp(c, 26));
            lp.setMargins(Ui.dp(c, 1), Ui.dp(c, 1), Ui.dp(c, 1), Ui.dp(c, 1));
            collapsedRail.addView(rail, lp);
        }
    }

    private void movePanel(PanelHost.Panel p, int delta) {
        int from = panels.indexOf(p);
        int to = Math.max(0, Math.min(panels.size() - 1, from + delta));
        if (from < 0 || to == from) return;
        panels.add(to, panels.remove(from));
        tabs.add(to, tabs.remove(from));
        railIcons.add(to, railIcons.remove(from));
        rebuildTabViews();
        saveOrder();
        select(current);
    }

    private void tabMenu(PanelHost.Panel p, View anchor) {
        new IconMenu(getContext())
                .add(com.lumina.engine.R.drawable.ic_lumina_arrow_back, Tr.t("ui_move_left", "Move left"), () -> movePanel(p, -1))
                .add(com.lumina.engine.R.drawable.ic_lumina_arrow_forward, Tr.t("ui_move_right", "Move right"), () -> movePanel(p, 1))
                .divider()
                .add(com.lumina.engine.R.drawable.ic_lumina_open_in_new, 0xFF64B5F6, Tr.t("ui_detach_panel", "Open in a floating window"), () -> detach(p))
                .show(anchor);
    }

    /** Moves the current panel to its own window; closing it puts it back in the dock. */
    private void detach(PanelHost.Panel p) {
        if (!panels.contains(p) || !show(p)) return;
        final View v = body.getChildCount() > 0 ? body.getChildAt(0) : null;
        if (v == null) return;
        body.removeAllViews();
        Context c = getContext();
        final android.app.Dialog d = new android.app.Dialog(c, android.R.style.Theme_Material_NoActionBar);
        FrameLayout frame = new FrameLayout(c);
        frame.setBackgroundColor(Ui.SURFACE);
        ViewGroup parent = (ViewGroup) v.getParent();
        if (parent != null) parent.removeView(v);
        frame.addView(v, Ui.match());
        d.setContentView(frame);
        d.setOnDismissListener(x -> {
            ViewGroup fp = (ViewGroup) v.getParent();
            if (fp != null) fp.removeView(v);
            body.addView(v, Ui.match());
            if (current == p) p.onShown();
            select(current);
        });
        d.show();
        android.view.Window w = d.getWindow();
        if (w != null) {
            w.setLayout(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT);
            w.setBackgroundDrawableResource(android.R.color.transparent);
        }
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
