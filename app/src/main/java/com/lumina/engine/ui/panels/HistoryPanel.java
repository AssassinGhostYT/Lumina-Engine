package com.lumina.engine.ui.panels;

import android.content.Context;
import android.graphics.Typeface;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import com.lumina.engine.R;
import com.lumina.engine.ui.Bridge;
import com.lumina.engine.ui.EditorShell;
import com.lumina.engine.ui.PanelHost;
import com.lumina.engine.ui.Tr;
import com.lumina.engine.ui.Ui;

import java.util.ArrayList;

/** Undo / redo history: tap an action to go back (or forward) to that point. */
public class HistoryPanel implements PanelHost.Panel {
    private final EditorShell shell;
    private ScrollView root;
    private LinearLayout list;

    public HistoryPanel(EditorShell shell) {
        this.shell = shell;
    }

    @Override public String title() { return Tr.t("ui_history", "History"); }
    @Override public int icon() { return R.drawable.ic_lumina_history; }

    @Override
    public View view(Context c) {
        if (root != null) return root;
        root = new ScrollView(c);
        list = Ui.column(c);
        list.setPadding(Ui.dp(c, 10), Ui.dp(c, 8), Ui.dp(c, 10), Ui.dp(c, 12));
        root.addView(list);
        return root;
    }

    @Override
    public View[] headerActions(Context c) {
        ImageView undo = Ui.iconButton(c, R.drawable.ic_lumina_undo, Tr.t("undo", "Undo"), v -> step(1, true));
        ImageView redo = Ui.iconButton(c, R.drawable.ic_lumina_redo, Tr.t("redo", "Redo"), v -> step(1, false));
        return new View[]{undo, redo};
    }

    private void step(int count, boolean undo) {
        Bridge.query(() -> {
            if (Bridge.editor() == null) return null;
            if (undo) Bridge.editor().undoSteps(count);
            else Bridge.editor().redoSteps(count);
            return null;
        }, x -> refresh());
    }

    @Override
    public void onShown() {
        refresh();
    }

    public void refresh() {
        if (list == null) return;
        Bridge.query(() -> {
            if (Bridge.editor() == null) return null;
            return new Object[]{Bridge.editor().undoHistory(), Bridge.editor().redoHistory()};
        }, value -> {
            if (value == null || list == null) return;
            list.removeAllViews();
            @SuppressWarnings("unchecked") ArrayList<String> undo = (ArrayList<String>) ((Object[]) value)[0];
            @SuppressWarnings("unchecked") ArrayList<String> redo = (ArrayList<String>) ((Object[]) value)[1];
            list.addView(section("ui_history_undo", "Undo", undo, true));
            list.addView(section("ui_history_redo", "Redo", redo, false));
            if (undo.isEmpty() && redo.isEmpty())
                list.addView(Ui.text(list.getContext(), Tr.t("ui_history_empty", "No changes yet"), 13, Ui.TEXT_3));
        });
    }

    private View section(String key, String fallback, ArrayList<String> entries, boolean undo) {
        Context c = list.getContext();
        LinearLayout col = Ui.column(c);
        TextView title = Ui.text(c, Tr.t(key, fallback) + " · " + entries.size(), 12.5f, Ui.TEXT_3);
        title.setTypeface(Typeface.DEFAULT_BOLD);
        title.setPadding(Ui.dp(c, 4), Ui.dp(c, 10), Ui.dp(c, 4), Ui.dp(c, 4));
        col.addView(title);
        if (entries.isEmpty()) {
            TextView none = Ui.text(c, Tr.t("ui_history_none", "Nothing here"), 13, Ui.TEXT_3);
            none.setPadding(Ui.dp(c, 10), Ui.dp(c, 8), Ui.dp(c, 10), Ui.dp(c, 8));
            col.addView(none);
            return col;
        }
        for (int i = 0; i < entries.size(); i++) {
            final int steps = i + 1;
            LinearLayout row = Ui.row(c);
            row.setGravity(Gravity.CENTER_VERTICAL);
            row.setPadding(Ui.dp(c, 10), Ui.dp(c, 9), Ui.dp(c, 10), Ui.dp(c, 9));
            row.setBackground(Ui.ripple(0, Ui.dp(c, 8)));
            TextView n = Ui.text(c, String.valueOf(i + 1), 12, undo ? Ui.ACCENT : Ui.WARNING);
            n.setTypeface(Typeface.DEFAULT_BOLD);
            n.setGravity(Gravity.CENTER);
            n.setLayoutParams(new LinearLayout.LayoutParams(Ui.dp(c, 26), Ui.dp(c, 26)));
            row.addView(n);
            TextView label = Ui.text(c, entries.get(i), 13.5f, Ui.TEXT);
            label.setMaxLines(2);
            label.setPadding(Ui.dp(c, 8), 0, 0, 0);
            row.addView(label, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
            row.setOnClickListener(v -> step(steps, undo));
            col.addView(row, Ui.matchWrap());
        }
        return col;
    }
}
