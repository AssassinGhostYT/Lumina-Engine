package com.lumina.engine.ui;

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

/** Live editor / scene profiler shown as a tab of the bottom dock. */
public class ProfilerConsole extends LinearLayout {
    private TextView body;
    private TextView footer;

    public ProfilerConsole(Context c) {
        super(c);
        setOrientation(VERTICAL);
        setBackgroundColor(Ui.SURFACE);

        LinearLayout head = Ui.row(c);
        head.setGravity(Gravity.CENTER_VERTICAL);
        head.setPadding(Ui.dp(c, 10), Ui.dp(c, 2), Ui.dp(c, 4), Ui.dp(c, 2));
        TextView title = Ui.text(c, Tr.t("profiler_title", "Profiler"), 12.5f, Ui.TEXT_2);
        title.setTypeface(Typeface.DEFAULT_BOLD);
        head.addView(title, Ui.weight(1));
        footer = Ui.text(c, "", 11, Ui.TEXT_3);
        head.addView(footer);
        head.addView(Ui.iconButton(c, R.drawable.ic_lumina_refresh, Tr.t("ui_refresh", "Refresh"), v -> refreshNow()));
        addView(head, Ui.matchWrap());
        addView(Ui.divider(c), Ui.matchWrap());

        ScrollView sv = new ScrollView(c);
        body = Ui.text(c, "", 12, Ui.TEXT);
        body.setTypeface(Typeface.MONOSPACE);
        body.setTextIsSelectable(true);
        body.setPadding(Ui.dp(c, 10), Ui.dp(c, 8), Ui.dp(c, 10), Ui.dp(c, 12));
        sv.addView(body);
        addView(sv, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));
    }

    public void show() {
        setVisibility(VISIBLE);
        refreshNow();
    }

    public void hide() {
        setVisibility(GONE);
    }

    public void rebuild() {
        setBackgroundColor(Ui.SURFACE);
        if (body != null) body.setTextColor(Ui.TEXT);
    }

    public void refreshNow() {
        if (body == null) return;
        if (!Bridge.ready()) {
            body.setText(Tr.t("ui_editor_not_ready", "The editor is not ready yet"));
            return;
        }
        Bridge.query(() -> EditorProfiler.snapshot(Bridge.editor()), text -> {
            body.setText(text == null || text.isEmpty() ? Tr.t("ui_no_data", "No data") : text);
            footer.setText(android.text.format.DateFormat.format("HH:mm:ss", System.currentTimeMillis()));
        });
    }
}
