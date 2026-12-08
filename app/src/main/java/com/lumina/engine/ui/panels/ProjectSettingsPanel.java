package com.lumina.engine.ui.panels;

import android.content.Context;
import android.content.SharedPreferences;
import android.graphics.Typeface;
import android.text.InputType;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import com.badlogic.gdx.Input;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.lumina.engine.Helpers.ProjectConfig;
import com.lumina.engine.R;
import com.lumina.engine.Views.ProjectDialogs;
import com.lumina.engine.editor.LibgdxEditor;
import com.lumina.engine.editor.ProjectOrientation;
import com.lumina.engine.ui.Bridge;
import com.lumina.engine.ui.Dialogs;
import com.lumina.engine.ui.EditorShell;
import com.lumina.engine.ui.PanelHost;
import com.lumina.engine.ui.Tr;
import com.lumina.engine.ui.Ui;
import com.lumina.engine.runtime.InputMap;

import java.io.File;

/** Godot-style Project Settings dock: application, display and export values. */
public class ProjectSettingsPanel implements PanelHost.Panel {
    private final EditorShell shell;
    private LinearLayout root;
    private LinearLayout list;
    private TextView header;
    private EditText width, height;
    private String path = "";

    public ProjectSettingsPanel(EditorShell shell) {
        this.shell = shell;
    }

    @Override public String title() { return Tr.t("ui_project_settings", "Project Settings"); }
    @Override public int icon() { return R.drawable.ic_lumina_settings; }

    @Override
    public View[] headerActions(Context c) {
        View refresh = Ui.iconButton(c, R.drawable.ic_lumina_refresh, Tr.t("ui_refresh", "Refresh"), v -> refresh());
        return new View[]{refresh};
    }

    @Override
    public View view(Context c) {
        if (root != null) return root;
        LinearLayout col = Ui.column(c);
        col.setPadding(Ui.dp(c, 6), Ui.dp(c, 4), Ui.dp(c, 6), 0);
        header = Ui.text(c, Tr.t("ui_no_selection", "No selection"), 13, Ui.TEXT_2);
        header.setPadding(Ui.dp(c, 6), Ui.dp(c, 6), Ui.dp(c, 6), Ui.dp(c, 4));
        col.addView(header, Ui.matchWrap());
        ScrollView scroll = new ScrollView(c);
        list = Ui.column(c);
        list.setPadding(Ui.dp(c, 2), Ui.dp(c, 4), Ui.dp(c, 2), Ui.dp(c, 16));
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
        Bridge.query(() -> {
            LibgdxEditor ed = Bridge.editor();
            if (ed == null) return null;
            String p = ed.getProject().getPath();
            ProjectOrientation.Info info = ProjectOrientation.read(ed.getProject(), null);
            File scenes = new File(p, "scenes");
            String[] sceneFiles = scenes.list();
            int count = 0;
            if (sceneFiles != null) for (String s : sceneFiles) if (s.endsWith(".json") && !s.startsWith("__")) count++;
            String language = "";
            String compiler = "";
            try {
                File cfg = new File(p, "configs/project.json");
                if (cfg.isFile()) {
                    String raw = com.lumina.engine.Helpers.FileUtil.readFile(cfg.getAbsolutePath());
                    language = between(raw, "\"language\"", "\"", "\"");
                    compiler = between(raw, "\"compiler\"", "\"", "\"");
                }
            } catch (Throwable ignored) {}
            long size = size(new File(p));
            return new Object[]{p, info, count, language, compiler, size};
        }, r -> render(r));
    }

    private void render(Object[] r) {
        if (list == null) return;
        list.removeAllViews();
        if (r == null) {
            header.setText(Tr.t("ui_no_project", "No project open"));
            return;
        }
        path = (String) r[0];
        ProjectOrientation.Info info = (ProjectOrientation.Info) r[1];
        int scenes = (Integer) r[2];
        String language = (String) r[3], compiler = (String) r[4];
        long size = (Long) r[5];
        String name = new File(path).getName();
        header.setText(Tr.t("ui_project_name", "Project") + ": " + name);

        // ---- application
        list.addView(section(Tr.t("ui_application", "Application"), R.drawable.ic_lumina_gamepad));
        list.addView(row(Tr.t("name", "Name"), name));
        list.addView(row(Tr.t("ui_path", "Path"), path));
        list.addView(row(Tr.t("ui_scenes", "Scenes"), String.valueOf(scenes)));
        list.addView(row(Tr.t("ui_project_size", "Size"), human(size)));
        if (!language.isEmpty()) list.addView(row(Tr.t("ui_language", "Language"), language));
        list.addView(Ui.button(list.getContext(), R.drawable.ic_lumina_code,
                Tr.t("ui_compiler", "Compiler") + ": " + (compiler.isEmpty() ? "—" : compiler), false,
                v -> chooseCompiler(language, compiler)), Ui.margins(Ui.matchWrap(), list.getContext(), 0, 6, 0, 4));
        list.addView(Ui.button(list.getContext(), R.drawable.ic_lumina_edit, Tr.t("home_edit_project", "Edit project"), true,
                v -> editProject(list.getContext())), Ui.margins(Ui.matchWrap(), list.getContext(), 0, 2, 0, 4));

        // ---- display
        list.addView(section(Tr.t("ui_display", "Display"), R.drawable.ic_lumina_screen_rotation));
        list.addView(row(Tr.t("ui_orientation", "Orientation"),
                info.landscape ? Tr.t("ui_landscape", "Landscape") : Tr.t("ui_portrait", "Portrait")));
        LinearLayout wh = Ui.row(list.getContext());
        wh.setGravity(Gravity.CENTER_VERTICAL);
        wh.setPadding(Ui.dp(list.getContext(), 6), Ui.dp(list.getContext(), 4), Ui.dp(list.getContext(), 6), Ui.dp(list.getContext(), 4));
        width = Ui.input(list.getContext(), "", "W");
        height = Ui.input(list.getContext(), "", "H");
        int num = InputType.TYPE_CLASS_NUMBER | InputType.TYPE_NUMBER_FLAG_DECIMAL;
        width.setInputType(num);
        height.setInputType(num);
        width.setText(trim(info.longSide));
        height.setText(trim(info.shortSide));
        wh.addView(width, Ui.weight(1));
        LinearLayout.LayoutParams hl = Ui.weight(1);
        hl.setMarginStart(Ui.dp(list.getContext(), 6));
        wh.addView(height, hl);
        wh.addView(Ui.button(list.getContext(), R.drawable.ic_lumina_check, Tr.t("ui_apply", "Apply"), true, v -> applySize()),
                new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, Ui.dp(list.getContext(), 38)));
        list.addView(wh, Ui.matchWrap());
        TextView hint = Ui.text(list.getContext(), Tr.t("ui_logic_hint", "Game screen size in world units (the red frame on the canvas)."), 11.5f, Ui.TEXT_3);
        hint.setPadding(Ui.dp(list.getContext(), 6), 0, Ui.dp(list.getContext(), 6), Ui.dp(list.getContext(), 4));
        list.addView(hint, Ui.matchWrap());
        list.addView(Ui.button(list.getContext(), R.drawable.ic_lumina_screen_rotation,
                Tr.t("changeOrienation", "Switch portrait / landscape"), false, v -> changeOrientation()),
                Ui.margins(Ui.matchWrap(), list.getContext(), 0, 2, 0, 4));

        // ---- input map
        renderInputMap();

        // ---- autoload
        renderAutoload();

        // ---- export identity
        list.addView(section(Tr.t("ui_export_info", "Export info"), R.drawable.ic_lumina_export));
        SharedPreferences ex = shell.activity().getSharedPreferences("export", Context.MODE_PRIVATE);
        String pkg = ex.getString(path + R.id.package_name, "");
        String version = ex.getString(path + R.id.version_name, "");
        String appName = ex.getString(path + R.id.name, "");
        list.addView(row(Tr.t("export_name", "App name"), appName.isEmpty() ? name : appName));
        list.addView(row(Tr.t("export_package", "Package name"), pkg.isEmpty() ? "—" : pkg));
        list.addView(row(Tr.t("export_version_name", "Version"), version.isEmpty() ? "1.0" : version));
    }

    private View section(String title, int icon) {
        Context c = list.getContext();
        LinearLayout head = Ui.row(c);
        head.setGravity(Gravity.CENTER_VERTICAL);
        head.setPadding(Ui.dp(c, 6), Ui.dp(c, 12), Ui.dp(c, 6), Ui.dp(c, 4));
        head.addView(Ui.smallIcon(c, icon, Ui.ACCENT, 15), new LinearLayout.LayoutParams(Ui.dp(c, 22), Ui.dp(c, 22)));
        TextView t = Ui.text(c, title.toUpperCase(java.util.Locale.ROOT), 10.5f, Ui.TEXT_3);
        t.setTypeface(Typeface.DEFAULT_BOLD);
        t.setLetterSpacing(0.06f);
        t.setPadding(Ui.dp(c, 6), 0, 0, 0);
        head.addView(t);
        return head;
    }

    private View row(String label, String value) {
        Context c = list.getContext();
        LinearLayout r = Ui.column(c);
        r.setPadding(Ui.dp(c, 6), Ui.dp(c, 4), Ui.dp(c, 6), Ui.dp(c, 4));
        TextView l = Ui.text(c, label, 11.5f, Ui.TEXT_3);
        r.addView(l);
        TextView v = Ui.text(c, value == null ? "" : value, 13, Ui.TEXT);
        v.setMaxLines(2);
        r.addView(v);
        return r;
    }

    private void renderInputMap() {
        Context c = list.getContext();
        list.addView(section(Tr.t("ui_input_map", "Input Map"), R.drawable.ic_lumina_gamepad));
        JsonObject actions = inputActions();
        for (String name : actions.keySet()) {
            JsonArray keys = actions.get(name).isJsonArray() ? actions.getAsJsonArray(name) : new JsonArray();
            LinearLayout row = Ui.column(c);
            row.setPadding(Ui.dp(c, 6), Ui.dp(c, 5), Ui.dp(c, 6), Ui.dp(c, 5));
            row.setBackground(Ui.ripple(0, Ui.dp(c, 8)));
            TextView n = Ui.text(c, name, 13, Ui.TEXT);
            TextView k = Ui.text(c, keyList(keys), 11.5f, Ui.TEXT_3);
            row.addView(n);
            row.addView(k);
            row.setOnClickListener(v -> editInputAction(name, keys.deepCopy()));
            row.setOnLongClickListener(v -> {
                Dialogs.confirm(c, Tr.t("ui_input_delete", "Delete action"),
                        Tr.t("ui_input_delete_msg", "Remove this action from the Input Map?") + "\n" + name, null,
                        () -> {
                            JsonObject all = inputActions();
                            all.remove(name);
                            writeInputActions(all);
                            refresh();
                        });
                return true;
            });
            list.addView(row, Ui.matchWrap());
        }
        if (actions.size() == 0) {
            TextView hint = Ui.text(c, Tr.t("ui_input_empty", "No actions. Add one and choose its keys."), 11.5f, Ui.TEXT_3);
            hint.setPadding(Ui.dp(c, 6), Ui.dp(c, 2), Ui.dp(c, 6), Ui.dp(c, 4));
            list.addView(hint, Ui.matchWrap());
        }
        list.addView(Ui.button(c, R.drawable.ic_lumina_add, Tr.t("ui_input_add", "Add action"), false,
                v -> Dialogs.input(c, Tr.t("ui_input_add", "Add action"), Tr.t("ui_input_name", "Action name"), "",
                        Dialogs::checkName, name -> {
                            JsonObject all = inputActions();
                            if (all.has(name)) {
                                Ui.toast(c, Tr.t("ui_input_exists", "That action already exists"));
                                return;
                            }
                            all.add(name, new JsonArray());
                            writeInputActions(all);
                            editInputAction(name, new JsonArray());
                        })),
                Ui.margins(Ui.matchWrap(), c, 0, 4, 0, 4));
        TextView usage = Ui.text(c, Tr.t("ui_input_usage", "In scripts: actionPressed(\"jump\") / actionJustPressed(\"jump\")."), 11, Ui.TEXT_3);
        usage.setPadding(Ui.dp(c, 6), 0, Ui.dp(c, 6), Ui.dp(c, 4));
        list.addView(usage, Ui.matchWrap());
    }

    private void renderAutoload() {
        Context c = list.getContext();
        list.addView(section(Tr.t("ui_autoload", "Autoload"), R.drawable.ic_lumina_code));
        JsonArray entries = autoloadEntries();
        for (JsonElement e : entries) {
            if (!e.isJsonObject()) continue;
            JsonObject entry = e.getAsJsonObject();
            String name = ProjectConfig.string(entry, "name", "");
            String cls = ProjectConfig.string(entry, "class", "");
            LinearLayout row = Ui.column(c);
            row.setPadding(Ui.dp(c, 6), Ui.dp(c, 5), Ui.dp(c, 6), Ui.dp(c, 5));
            row.setBackground(Ui.ripple(0, Ui.dp(c, 8)));
            row.addView(Ui.text(c, name, 13, Ui.TEXT));
            row.addView(Ui.text(c, cls, 11.5f, Ui.TEXT_3));
            row.setOnClickListener(v -> editAutoload(name, cls));
            row.setOnLongClickListener(v -> {
                Dialogs.confirm(c, Tr.t("ui_autoload_delete", "Delete autoload"),
                        Tr.t("ui_autoload_delete_msg", "Remove this autoload?") + "\n" + name, null, () -> {
                            JsonArray out = new JsonArray();
                            for (JsonElement x : autoloadEntries()) {
                                if (!x.isJsonObject()) continue;
                                JsonObject o = x.getAsJsonObject();
                                if (name.equals(ProjectConfig.string(o, "name", ""))) continue;
                                out.add(o);
                            }
                            writeAutoload(out);
                            refresh();
                        });
                return true;
            });
            list.addView(row, Ui.matchWrap());
        }
        if (entries.size() == 0) {
            TextView hint = Ui.text(c, Tr.t("ui_autoload_empty", "No autoloads. Add a Java class that extends AutoloadScript."), 11.5f, Ui.TEXT_3);
            hint.setPadding(Ui.dp(c, 6), Ui.dp(c, 2), Ui.dp(c, 6), Ui.dp(c, 4));
            list.addView(hint, Ui.matchWrap());
        }
        list.addView(Ui.button(c, R.drawable.ic_lumina_add, Tr.t("ui_autoload_add", "Add autoload"), false,
                v -> editAutoload(null, "")), Ui.margins(Ui.matchWrap(), c, 0, 4, 0, 4));
        TextView usage = Ui.text(c, Tr.t("ui_autoload_usage", "In scripts: Autoload.get(\"GameState\") or autoload(\"GameState\")."),
                11, Ui.TEXT_3);
        usage.setPadding(Ui.dp(c, 6), 0, Ui.dp(c, 6), Ui.dp(c, 4));
        list.addView(usage, Ui.matchWrap());
    }

    private void editAutoload(String oldName, String oldClass) {
        Context c = list.getContext();
        LinearLayout content = Ui.column(c);
        content.setPadding(Ui.dp(c, 16), Ui.dp(c, 8), Ui.dp(c, 16), Ui.dp(c, 4));
        TextView nameLabel = Ui.text(c, Tr.t("ui_autoload_name", "Name"), 11.5f, Ui.TEXT_3);
        nameLabel.setPadding(0, Ui.dp(c, 4), 0, Ui.dp(c, 4));
        content.addView(nameLabel);
        EditText name = Ui.input(c, oldName == null ? "" : oldName, "GameState");
        content.addView(name, Ui.matchWrap());
        TextView classLabel = Ui.text(c, Tr.t("ui_autoload_class", "Java class"), 11.5f, Ui.TEXT_3);
        classLabel.setPadding(0, Ui.dp(c, 10), 0, Ui.dp(c, 4));
        content.addView(classLabel);
        EditText cls = Ui.input(c, oldClass == null ? "" : oldClass, "com.example.GameState");
        content.addView(cls, Ui.matchWrap());
        TextView hint = Ui.text(c, Tr.t("ui_autoload_hint", "Must extend com.lumina.engine.runtime.AutoloadScript."), 11, Ui.TEXT_3);
        hint.setPadding(0, Ui.dp(c, 6), 0, 0);
        content.addView(hint, Ui.matchWrap());
        Dialogs.custom(c, Tr.t("ui_autoload", "Autoload"), content, Tr.t("save", "Save"), () -> {
            String n = name.getText().toString().trim();
            String k = cls.getText().toString().trim();
            String err = Dialogs.checkName(n);
            if (err != null) {
                Ui.toast(c, err);
                return;
            }
            if (k.isEmpty()) {
                Ui.toast(c, Tr.t("ui_autoload_class_empty", "Write the Java class"));
                return;
            }
            JsonArray out = new JsonArray();
            for (JsonElement x : autoloadEntries()) {
                if (!x.isJsonObject()) continue;
                JsonObject o = x.getAsJsonObject();
                String existing = ProjectConfig.string(o, "name", "");
                if (oldName != null && oldName.equals(existing)) continue;
                if (n.equals(existing)) continue;
                out.add(o);
            }
            JsonObject entry = new JsonObject();
            entry.addProperty("name", n);
            entry.addProperty("class", k);
            out.add(entry);
            writeAutoload(out);
            refresh();
        });
    }

    private JsonArray autoloadEntries() {
        JsonObject root = ProjectConfig.read(path);
        return ProjectConfig.array(root, "autoload");
    }

    private void writeAutoload(JsonArray entries) {
        JsonObject root = ProjectConfig.read(path);
        root.add("autoload", entries);
        ProjectConfig.write(path, root);
    }

    private void editInputAction(String name, JsonArray keys) {
        Context c = list.getContext();
        LinearLayout content = Ui.column(c);
        content.setPadding(Ui.dp(c, 16), Ui.dp(c, 8), Ui.dp(c, 16), Ui.dp(c, 4));
        final Runnable[] paint = new Runnable[1];
        paint[0] = () -> {
            content.removeAllViews();
            if (keys.size() == 0) {
                TextView empty = Ui.text(c, Tr.t("ui_input_no_keys", "No keys yet"), 12.5f, Ui.TEXT_3);
                empty.setPadding(0, Ui.dp(c, 6), 0, Ui.dp(c, 6));
                content.addView(empty);
            }
            for (int i = 0; i < keys.size(); i++) {
                final int pos = i;
                int code;
                try { code = keys.get(i).getAsInt(); } catch (Throwable t) { continue; }
                LinearLayout row = Ui.row(c);
                row.setGravity(Gravity.CENTER_VERTICAL);
                row.setPadding(Ui.dp(c, 8), Ui.dp(c, 8), Ui.dp(c, 6), Ui.dp(c, 8));
                row.setBackground(Ui.ripple(0, Ui.dp(c, 8)));
                row.addView(Ui.smallIcon(c, R.drawable.ic_lumina_close, Ui.TEXT_3, 15), new LinearLayout.LayoutParams(Ui.dp(c, 22), Ui.dp(c, 22)));
                TextView key = Ui.text(c, InputMap.keyName(code), 14, Ui.TEXT);
                key.setPadding(Ui.dp(c, 8), 0, 0, 0);
                row.addView(key, Ui.weight(1));
                row.setOnClickListener(v -> {
                    keys.remove(pos);
                    paint[0].run();
                });
                content.addView(row, Ui.matchWrap());
            }
            content.addView(Ui.button(c, R.drawable.ic_lumina_add, Tr.t("ui_input_add_key", "Add key"), true,
                    v -> pickKey(keys, paint[0])), Ui.margins(Ui.matchWrap(), c, 0, 8, 0, 2));
        };
        paint[0].run();
        Dialogs.custom(c, Tr.t("ui_input_keys", "Keys") + " · " + name, content, Tr.t("save", "Save"), () -> {
            JsonObject all = inputActions();
            all.add(name, keys);
            writeInputActions(all);
            refresh();
        });
    }

    private void pickKey(JsonArray keys, Runnable after) {
        Context c = list.getContext();
        int[] codes = keyCodes();
        String[] labels = new String[codes.length];
        for (int i = 0; i < codes.length; i++) labels[i] = InputMap.keyName(codes[i]);
        Dialogs.choose(c, Tr.t("ui_input_pick_key", "Choose a key"), labels, i -> {
            for (JsonElement e : keys) {
                try { if (e.getAsInt() == codes[i]) return; } catch (Throwable ignored) {}
            }
            keys.add(codes[i]);
            after.run();
        });
    }

    private static int[] keyCodes() {
        int[] letters = {Input.Keys.A, Input.Keys.B, Input.Keys.C, Input.Keys.D, Input.Keys.E, Input.Keys.F, Input.Keys.G,
                Input.Keys.H, Input.Keys.I, Input.Keys.J, Input.Keys.K, Input.Keys.L, Input.Keys.M, Input.Keys.N,
                Input.Keys.O, Input.Keys.P, Input.Keys.Q, Input.Keys.R, Input.Keys.S, Input.Keys.T, Input.Keys.U,
                Input.Keys.V, Input.Keys.W, Input.Keys.X, Input.Keys.Y, Input.Keys.Z};
        int[] digits = {Input.Keys.NUM_0, Input.Keys.NUM_1, Input.Keys.NUM_2, Input.Keys.NUM_3, Input.Keys.NUM_4,
                Input.Keys.NUM_5, Input.Keys.NUM_6, Input.Keys.NUM_7, Input.Keys.NUM_8, Input.Keys.NUM_9};
        int[] extra = {Input.Keys.UP, Input.Keys.DOWN, Input.Keys.LEFT, Input.Keys.RIGHT, Input.Keys.SPACE,
                Input.Keys.ENTER, Input.Keys.ESCAPE, Input.Keys.TAB, Input.Keys.BACKSPACE, Input.Keys.DEL,
                Input.Keys.SHIFT_LEFT, Input.Keys.SHIFT_RIGHT, Input.Keys.CONTROL_LEFT, Input.Keys.CONTROL_RIGHT,
                Input.Keys.ALT_LEFT, Input.Keys.ALT_RIGHT, Input.Keys.HOME, Input.Keys.END, Input.Keys.PAGE_UP,
                Input.Keys.PAGE_DOWN, Input.Keys.INSERT, Input.Keys.MINUS, Input.Keys.EQUALS, Input.Keys.COMMA,
                Input.Keys.PERIOD, Input.Keys.SLASH, Input.Keys.SEMICOLON, Input.Keys.APOSTROPHE,
                Input.Keys.LEFT_BRACKET, Input.Keys.RIGHT_BRACKET, Input.Keys.BACKSLASH, Input.Keys.GRAVE,
                Input.Keys.F1, Input.Keys.F2, Input.Keys.F3, Input.Keys.F4, Input.Keys.F5, Input.Keys.F6,
                Input.Keys.F7, Input.Keys.F8, Input.Keys.F9, Input.Keys.F10, Input.Keys.F11, Input.Keys.F12};
        int[] all = new int[letters.length + digits.length + extra.length];
        System.arraycopy(letters, 0, all, 0, letters.length);
        System.arraycopy(digits, 0, all, letters.length, digits.length);
        System.arraycopy(extra, 0, all, letters.length + digits.length, extra.length);
        return all;
    }

    private String keyList(JsonArray keys) {
        if (keys == null || keys.size() == 0) return Tr.t("ui_input_no_keys", "No keys yet");
        StringBuilder sb = new StringBuilder();
        for (JsonElement e : keys) {
            try {
                if (sb.length() > 0) sb.append("  ·  ");
                sb.append(InputMap.keyName(e.getAsInt()));
            } catch (Throwable ignored) {}
        }
        return sb.toString();
    }

    private JsonObject inputActions() {
        JsonObject root = ProjectConfig.read(path);
        return ProjectConfig.object(root, "input");
    }

    private void writeInputActions(JsonObject actions) {
        JsonObject root = ProjectConfig.read(path);
        root.add("input", actions);
        ProjectConfig.write(path, root);
    }

    private void chooseCompiler(String language, String compiler) {
        Context c = list.getContext();
        String[] labels = {"javac (Java)", "ecj (Java)", "ndk-clang (C++)", "roslyn (C#)"};
        String[] values = {"javac", "ecj", "ndk-clang", "roslyn"};
        int selected = 0;
        for (int i = 0; i < values.length; i++) if (values[i].equals(compiler)) selected = i;
        final int current = selected;
        Dialogs.choose(c, Tr.t("ui_compiler", "Compiler"), labels, i -> {
            if (i == current) return;
            String value = values[i];
            try {
                File cfg = new File(path, "configs/project.json");
                cfg.getParentFile().mkdirs();
                String raw = cfg.isFile() ? com.lumina.engine.Helpers.FileUtil.readFile(cfg.getAbsolutePath()) : "";
                com.google.gson.JsonObject json;
                try {
                    json = raw.trim().isEmpty() ? new com.google.gson.JsonObject()
                            : com.google.gson.JsonParser.parseString(raw).getAsJsonObject();
                } catch (Throwable t) {
                    json = new com.google.gson.JsonObject();
                }
                if (!json.has("language")) {
                    String lang = language == null || language.isEmpty()
                            ? (value.equals("ndk-clang") ? "cpp" : value.equals("roslyn") ? "csharp" : "java")
                            : language;
                    json.addProperty("language", lang);
                }
                json.addProperty("compiler", value);
                com.lumina.engine.Helpers.FileUtil.writeFile(cfg.getAbsolutePath(), json.toString());
                refresh();
            } catch (Throwable t) {
                Ui.toast(c, Tr.t("ui_failed", "Failed") + ": " + t.getMessage());
            }
        });
    }

    private void applySize() {
        Context c = list.getContext();
        try {
            float a = Float.parseFloat(width.getText().toString()), b = Float.parseFloat(height.getText().toString());
            final float fw = Math.max(a, b), fh = Math.min(a, b);
            width.setText(trim(fw));
            height.setText(trim(fh));
            Bridge.gl(() -> {
                Bridge.editor().setLogicalWH(fw, fh);
                Bridge.editor().saveConfig();
            });
            Ui.toast(c, Tr.t("saved", "Saved"));
        } catch (Exception e) {
            Ui.toast(c, Tr.t("ui_number", "Enter a number"));
        }
    }

    private void changeOrientation() {
        Dialogs.confirm(shell.activity(), Tr.t("changeOrienation", "Change orientation"),
                Tr.t("editorRestartNote", "The scenes will be saved and reopened."), null,
                () -> Bridge.gl(() -> Bridge.controls().actionToggleOrientation()));
    }

    private void editProject(Context c) {
        if (path == null || path.isEmpty()) {
            Bridge.query(() -> Bridge.editor() == null ? "" : Bridge.editor().getProject().getPath(), p -> {
                if (p == null || p.isEmpty()) return;
                openEdit(c, p);
            });
            return;
        }
        openEdit(c, path);
    }

    private void openEdit(Context c, String p) {
        ProjectDialogs.edit(shell.activity(), new File(p), () -> {
            shell.refreshAll();
            refresh();
        });
    }

    private static String trim(float v) {
        if (v == Math.rint(v)) return String.valueOf((long) v);
        return String.valueOf(v);
    }

    private static String between(String s, String key, String a, String b) {
        int i = s.indexOf(key);
        if (i < 0) return "";
        i = s.indexOf(a, i + key.length());
        if (i < 0) return "";
        int j = s.indexOf(b, i + a.length());
        return j < 0 ? "" : s.substring(i + a.length(), j);
    }

    private static long size(File f) {
        if (f == null || !f.exists()) return 0;
        if (f.isFile()) return f.length();
        File[] fs = f.listFiles();
        if (fs == null) return 0;
        long n = 0;
        for (File x : fs) n += size(x);
        return n;
    }

    private static String human(long n) {
        if (n < 1024) return n + " B";
        if (n < 1024 * 1024) return String.format(java.util.Locale.US, "%.1f KB", n / 1024.0);
        return String.format(java.util.Locale.US, "%.1f MB", n / (1024.0 * 1024.0));
    }
}
