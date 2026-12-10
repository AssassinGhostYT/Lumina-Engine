package com.lumina.engine.ui.panels;

import android.content.Context;
import android.content.res.ColorStateList;
import android.graphics.Typeface;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.CheckBox;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import com.lumina.engine.R;
import com.lumina.engine.plugins.PluginInfo;
import com.lumina.engine.plugins.PluginManager;
import com.lumina.engine.plugins.PluginRuntime;
import com.lumina.engine.ui.Bridge;
import com.lumina.engine.ui.Dialogs;
import com.lumina.engine.ui.EditorShell;
import com.lumina.engine.ui.PanelHost;
import com.lumina.engine.ui.Tr;
import com.lumina.engine.ui.Ui;

import java.io.File;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Godot-style plugin manager: plugins live in <project>/plugins/&lt;id&gt;/ with a
 * plugin.json manifest and a JavaScript entry. Commands are run in a sandboxed
 * WebView with a small Lumina API.
 */
public class PluginsPanel implements PanelHost.Panel {
    private final EditorShell shell;
    private LinearLayout root;
    private LinearLayout list;
    private TextView count;

    public PluginsPanel(EditorShell shell) {
        this.shell = shell;
    }

    @Override public String title() { return Tr.t("ui_plugins", "Plugins"); }
    @Override public int icon() { return R.drawable.ic_lumina_collections; }

    @Override
    public View[] headerActions(Context c) {
        ImageView add = Ui.iconButton(c, R.drawable.ic_lumina_add, Tr.t("ui_new_plugin", "New plugin"), v -> newPlugin(c));
        ImageView upload = Ui.iconButton(c, R.drawable.ic_lumina_upload, Tr.t("ui_import_plugin", "Import plugin"), v -> importPlugin(c));
        ImageView refresh = Ui.iconButton(c, R.drawable.ic_lumina_refresh, Tr.t("ui_refresh", "Refresh"), v -> refresh());
        return new View[]{add, upload, refresh};
    }

    @Override
    public View view(Context c) {
        if (root != null) return root;
        LinearLayout col = Ui.column(c);
        col.setPadding(Ui.dp(c, 6), Ui.dp(c, 4), Ui.dp(c, 6), 0);

        LinearLayout head = Ui.row(c);
        head.setGravity(Gravity.CENTER_VERTICAL);
        head.setPadding(Ui.dp(c, 4), Ui.dp(c, 4), Ui.dp(c, 4), Ui.dp(c, 4));
        TextView title = Ui.text(c, Tr.t("ui_plugins", "Plugins").toUpperCase(java.util.Locale.ROOT), 10, Ui.ACCENT);
        title.setTypeface(Typeface.DEFAULT_BOLD);
        title.setLetterSpacing(0.06f);
        head.addView(title, Ui.weight(1));
        count = Ui.text(c, "", 11, Ui.TEXT_3);
        head.addView(count);
        col.addView(head, Ui.matchWrap());
        col.addView(Ui.divider(c), Ui.matchWrap());

        ScrollView scroll = new ScrollView(c);
        list = Ui.column(c);
        list.setPadding(Ui.dp(c, 2), Ui.dp(c, 6), Ui.dp(c, 2), Ui.dp(c, 16));
        scroll.addView(list);
        col.addView(scroll, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1));
        root = col;
        return root;
    }

    @Override public void onShown() { refresh(); }

    public void onEditorChanged() {
        if (shell.isPanelShowing(this)) refresh();
    }

    private void refresh() {
        if (root == null) return;
        Bridge.query(() -> Bridge.editor() == null ? "" : Bridge.editor().getProject().getPath(), path -> {
            if (list == null) return;
            LinkedHashMap<String, PluginInfo> plugins = PluginManager.scan(shell.activity(), path);
            render(plugins);
        });
    }

    private void render(LinkedHashMap<String, PluginInfo> plugins) {
        list.removeAllViews();
        count.setText(String.valueOf(plugins.size()));
        Context c = list.getContext();
        list.addView(note(Tr.t("ui_plugins_help",
                "Create a plugin or import a .zip with plugin.json + main.js. Enable it, edit its entry or run its commands.")));
        LinearLayout actions = Ui.row(c);
        actions.addView(Ui.button(c, R.drawable.ic_lumina_add, Tr.t("ui_new_plugin", "New plugin"), true,
                        v -> newPlugin(c)),
                new LinearLayout.LayoutParams(0, Ui.dp(c, 34), 1f));
        actions.addView(Ui.button(c, R.drawable.ic_lumina_upload, Tr.t("ui_import_plugin", "Import .zip"), false,
                        v -> importPlugin(c)),
                Ui.margins(new LinearLayout.LayoutParams(0, Ui.dp(c, 34), 1f), c, 6, 0, 0, 0));
        list.addView(actions, Ui.margins(Ui.matchWrap(), c, 0, 2, 0, 6));
        if (plugins.isEmpty()) {
            list.addView(note(Tr.t("ui_plugins_empty", "No plugins installed yet.")));
        } else {
            for (Map.Entry<String, PluginInfo> e : plugins.entrySet()) list.addView(row(e.getValue()));
        }
        LinearLayout folder = Ui.button(c, R.drawable.ic_lumina_folder_open,
                Tr.t("ui_plugin_folder", "Open plugins folder"), false, v -> {
                    shell.files.openFolder("plugins");
                    shell.showPanel(shell.files);
                });
        list.addView(folder, Ui.margins(Ui.matchWrap(), c, 0, 12, 0, 0));
    }

    private View row(PluginInfo p) {
        Context c = list.getContext();
        LinearLayout box = Ui.column(c);
        box.setPadding(Ui.dp(c, 7), Ui.dp(c, 6), Ui.dp(c, 7), Ui.dp(c, 6));
        box.setBackground(Ui.rounded(Ui.SURFACE_2, Ui.dp(c, 8), Ui.BORDER, 1));

        LinearLayout top = Ui.row(c);
        top.setGravity(Gravity.CENTER_VERTICAL);
        top.addView(Ui.smallIcon(c, R.drawable.ic_lumina_widgets, Ui.ACCENT, 16),
                new LinearLayout.LayoutParams(Ui.dp(c, 26), Ui.dp(c, 26)));
        LinearLayout texts = Ui.column(c);
        TextView name = Ui.text(c, p.name, 14, Ui.TEXT);
        name.setTypeface(Typeface.DEFAULT_BOLD);
        name.setMaxLines(1);
        texts.addView(name);
        String sub = (p.version == null || p.version.isEmpty() ? "1.0" : p.version)
                + (p.error == null || p.error.isEmpty() ? "" : " · " + p.error);
        TextView detail = Ui.text(c, sub, 11.5f, p.error == null || p.error.isEmpty() ? Ui.TEXT_3 : Ui.DANGER);
        detail.setMaxLines(1);
        texts.addView(detail);
        top.addView(texts, Ui.weight(1));
        ImageView edit = Ui.iconButton(c, R.drawable.ic_lumina_edit, Tr.t("ui_edit_plugin", "Edit entry"),
                v -> shell.host().openJava(new File(p.dir, p.entry).getAbsolutePath()));
        top.addView(edit, new LinearLayout.LayoutParams(Ui.dp(c, 30), Ui.dp(c, 34)));
        CheckBox on = new CheckBox(c);
        on.setChecked(p.enabled);
        on.setButtonTintList(ColorStateList.valueOf(p.enabled ? Ui.SUCCESS : Ui.TEXT_3));
        on.setOnCheckedChangeListener((b, checked) -> {
            PluginManager.setEnabled(c, p.id, checked);
            p.enabled = checked;
            if (!checked) PluginRuntime.forget(p.id, p.dir);
            on.setButtonTintList(ColorStateList.valueOf(checked ? Ui.SUCCESS : Ui.TEXT_3));
        });
        top.addView(on, new LinearLayout.LayoutParams(Ui.dp(c, 40), Ui.dp(c, 38)));
        box.addView(top, Ui.matchWrap());

        if (p.description != null && !p.description.isEmpty()) {
            TextView d = Ui.text(c, p.description, 12, Ui.TEXT_2);
            d.setPadding(0, Ui.dp(c, 4), 0, Ui.dp(c, 2));
            box.addView(d, Ui.matchWrap());
        }

        if (p.commands.isEmpty()) {
            box.addView(note(Tr.t("ui_plugin_no_commands", "This plugin has no commands.")));
        } else {
            for (String[] cmd : p.commands) {
                LinearLayout b = Ui.row(c);
                b.setGravity(Gravity.CENTER_VERTICAL);
                b.setPadding(Ui.dp(c, 4), Ui.dp(c, 5), Ui.dp(c, 4), Ui.dp(c, 5));
                b.setBackground(Ui.ripple(0, Ui.dp(c, 6)));
                b.addView(Ui.smallIcon(c, R.drawable.ic_lumina_play, Ui.SUCCESS, 13),
                        new LinearLayout.LayoutParams(Ui.dp(c, 22), Ui.dp(c, 22)));
                TextView t = Ui.text(c, cmd[1], 13, Ui.TEXT_2);
                t.setPadding(Ui.dp(c, 6), 0, 0, 0);
                b.addView(t, Ui.weight(1));
                b.setOnClickListener(v -> {
                    PluginRuntime.run(shell, p, cmd[0]);
                    Ui.toast(c, Tr.t("ui_plugin_running", "Running") + ": " + cmd[1]);
                });
                box.addView(b, Ui.matchWrap());
            }
        }
        box.setLayoutParams(Ui.margins(Ui.matchWrap(), c, 0, 3, 0, 3));
        return box;
    }

    private void newPlugin(Context c) {
        Dialogs.input(c, Tr.t("ui_new_plugin", "New plugin"), Tr.t("name", "Name"), "My Plugin",
                Dialogs::checkName, name -> Bridge.query(() -> Bridge.editor() == null ? "" : Bridge.editor().getProject().getPath(), path -> {
                    if (path == null || path.isEmpty()) {
                        Ui.toast(c, Tr.t("ui_plugin_no_project", "Open a project first."));
                        return;
                    }
                    PluginInfo p = PluginManager.createSample(c, path, name);
                    if (p == null) Ui.toast(c, Tr.t("ui_failed", "Failed"));
                    else {
                        refresh();
                        Ui.toast(c, Tr.t("ui_plugin_created", "Plugin created") + ": " + p.name);
                    }
                }));
    }

    private void importPlugin(Context c) {
        Bridge.query(() -> Bridge.editor() == null ? "" : Bridge.editor().getProject().getPath(), path -> {
            if (path == null || path.isEmpty()) {
                Ui.toast(c, Tr.t("ui_plugin_no_project", "Open a project first."));
                return;
            }
            File tmp = new File(path, ".plugin_import");
            tmp.mkdirs();
            shell.host().importFiles(tmp.getAbsolutePath(), () -> new Thread(() -> {
                File[] files = tmp.listFiles();
                int imported = 0;
                String error = null;
                if (files != null) for (File f : files) {
                    if (!f.getName().toLowerCase(java.util.Locale.ROOT).endsWith(".zip")) {
                        f.delete();
                        continue;
                    }
                    try {
                        PluginManager.installZip(c, path, f);
                        imported++;
                    } catch (Throwable t) {
                        error = t.getMessage() == null ? t.toString() : t.getMessage();
                    }
                    f.delete();
                }
                tmp.delete();
                final int n = imported;
                final String err = error;
                Ui.ui(() -> {
                    refresh();
                    Ui.toast(c, n > 0 ? Tr.t("ui_plugin_imported", "Plugin imported") + ": " + n
                            : (err == null ? Tr.t("ui_failed", "Failed") : err));
                });
            }, "lumina-plugin-import").start());
        });
    }

    private View note(String text) {
        Context c = list.getContext();
        TextView t = Ui.text(c, text, 12.5f, Ui.TEXT_3);
        t.setPadding(Ui.dp(c, 4), Ui.dp(c, 8), Ui.dp(c, 4), Ui.dp(c, 8));
        return t;
    }
}
