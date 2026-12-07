package com.lumina.engine.ui;

import android.content.Context;
import android.graphics.Typeface;
import android.text.Editable;
import android.text.TextWatcher;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.view.WindowManager;
import android.view.inputmethod.EditorInfo;
import android.view.inputmethod.InputMethodManager;
import android.widget.EditText;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import androidx.appcompat.app.AlertDialog;

import com.lumina.engine.R;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/** Godot-style quick open and command palette: one search field for scenes, files and editor commands. */
public final class CommandPalette {
    private CommandPalette() {}

    public static final class Item {
        public final int icon;
        public final int color;
        public final String label;
        public final String hint;
        public final Runnable action;

        public Item(int icon, int color, String label, String hint, Runnable action) {
            this.icon = icon;
            this.color = color;
            this.label = label;
            this.hint = hint;
            this.action = action;
        }
    }

    public static void show(Context c, List<Item> source) {
        Tr.init(c);
        final ArrayList<Item> items = new ArrayList<>(source);
        LinearLayout root = Ui.column(c);
        root.setBackground(Ui.rounded(Ui.SURFACE, Ui.dp(c, 14), Ui.BORDER, 1));
        root.setPadding(Ui.dp(c, 10), Ui.dp(c, 8), Ui.dp(c, 10), Ui.dp(c, 8));

        LinearLayout searchRow = Ui.row(c);
        searchRow.setGravity(Gravity.CENTER_VERTICAL);
        searchRow.setBackground(Ui.rounded(Ui.SURFACE_2, Ui.dp(c, 9), Ui.BORDER, 1));
        searchRow.setPadding(Ui.dp(c, 10), 0, Ui.dp(c, 10), 0);
        ImageView icon = Ui.smallIcon(c, R.drawable.ic_lumina_search, Ui.ACCENT, 18);
        searchRow.addView(icon);
        EditText search = Ui.input(c, "", Tr.t("ui_quick_open_hint", "Search scenes, files and commands..."));
        search.setSingleLine(true);
        search.setImeOptions(EditorInfo.IME_ACTION_GO);
        search.setBackground(null);
        search.setPadding(Ui.dp(c, 8), 0, 0, 0);
        searchRow.addView(search, Ui.weight(1));
        root.addView(searchRow, Ui.matchWrap());

        ScrollView scroll = new ScrollView(c);
        scroll.setVerticalScrollBarEnabled(false);
        LinearLayout list = Ui.column(c);
        list.setPadding(0, Ui.dp(c, 6), 0, 0);
        scroll.addView(list);
        root.addView(scroll, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, Ui.dp(c, 340)));

        AlertDialog dialog = new AlertDialog.Builder(c)
                .setView(root)
                .setNegativeButton(Tr.t("cancel", "Cancel"), null)
                .create();

        final Runnable[] first = {null};
        final Runnable[] render = new Runnable[1];
        render[0] = () -> {
            list.removeAllViews();
            first[0] = null;
            String q = search.getText().toString().trim().toLowerCase(Locale.ROOT);
            int shown = 0;
            for (Item it : items) {
                String hay = (it.label + " " + it.hint).toLowerCase(Locale.ROOT);
                if (!q.isEmpty() && !hay.contains(q)) continue;
                LinearLayout row = Ui.row(c);
                row.setGravity(Gravity.CENTER_VERTICAL);
                row.setPadding(Ui.dp(c, 10), Ui.dp(c, 9), Ui.dp(c, 10), Ui.dp(c, 9));
                row.setBackground(Ui.ripple(0, Ui.dp(c, 8)));
                row.addView(Ui.smallIcon(c, it.icon, it.color, 19));
                LinearLayout text = Ui.column(c);
                text.setPadding(Ui.dp(c, 10), 0, 0, 0);
                TextView title = Ui.text(c, it.label, 14, Ui.TEXT);
                title.setMaxLines(1);
                title.setEllipsize(android.text.TextUtils.TruncateAt.END);
                text.addView(title);
                if (it.hint != null && !it.hint.isEmpty()) {
                    TextView hint = Ui.text(c, it.hint, 10.5f, Ui.TEXT_3);
                    hint.setMaxLines(1);
                    hint.setEllipsize(android.text.TextUtils.TruncateAt.END);
                    text.addView(hint);
                }
                row.addView(text, Ui.weight(1));
                row.setOnClickListener(v -> {
                    dialog.dismiss();
                    if (it.action != null) it.action.run();
                });
                if (first[0] == null) first[0] = row::performClick;
                list.addView(row, Ui.matchWrap());
                shown++;
            }
            if (shown == 0) {
                TextView empty = Ui.text(c, Tr.t("ui_quick_open_empty", "No matches"), 13, Ui.TEXT_3);
                empty.setGravity(Gravity.CENTER);
                empty.setPadding(0, Ui.dp(c, 24), 0, Ui.dp(c, 24));
                list.addView(empty, Ui.matchWrap());
            }
        };
        search.addTextChangedListener(new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s, int a, int b, int d) {}
            @Override public void onTextChanged(CharSequence s, int a, int b, int d) {}
            @Override public void afterTextChanged(Editable s) { render[0].run(); }
        });
        search.setOnEditorActionListener((v, actionId, event) -> {
            if (first[0] != null) { first[0].run(); return true; }
            return false;
        });
        render[0].run();
        dialog.setOnShowListener(d -> {
            search.requestFocus();
            Window w = dialog.getWindow();
            if (w != null) {
                w.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE | WindowManager.LayoutParams.SOFT_INPUT_STATE_ALWAYS_VISIBLE);
                android.util.DisplayMetrics dm = c.getResources().getDisplayMetrics();
                int width = Math.min(dm.widthPixels - Ui.dp(c, 24), Ui.dp(c, 560));
                w.setLayout(width, ViewGroup.LayoutParams.WRAP_CONTENT);
            }
            InputMethodManager imm = (InputMethodManager) c.getSystemService(Context.INPUT_METHOD_SERVICE);
            if (imm != null) imm.showSoftInput(search, InputMethodManager.SHOW_IMPLICIT);
        });
        dialog.show();
    }
}
