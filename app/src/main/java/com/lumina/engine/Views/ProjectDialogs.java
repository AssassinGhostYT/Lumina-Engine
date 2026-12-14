package com.lumina.engine.Views;

import android.app.Activity;
import android.graphics.Color;
import android.graphics.Typeface;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.TextView;

import androidx.appcompat.app.AlertDialog;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.lumina.engine.R;
import com.lumina.engine.ui.Dialogs;
import com.lumina.engine.ui.NeonArtPanel;
import com.lumina.engine.ui.Snack;
import com.lumina.engine.ui.Tr;
import com.lumina.engine.ui.Ui;
import com.lumina.engine.ui.blocks.BlockModel;

import java.io.File;
import java.io.InputStream;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;

/** New project / edit project / duplicate project dialogs (home screen). */
public final class ProjectDialogs {
    private ProjectDialogs() {}

    public interface OnProject { void on(File dir); }

    static String T(String k, String d) { return Tr.t(k, d); }

    /** Orientation chooser: two cards (portrait / landscape). Returns selected state holder. */
    private static boolean[] orientationPicker(Activity a, LinearLayout parent, boolean landscape) {
        final boolean[] land = {landscape};
        parent.addView(Ui.sectionLabel(a, T("home_orientation", "Screen orientation")));
        LinearLayout row = Ui.row(a);
        LinearLayout[] cards = new LinearLayout[2];
        for (int i = 0; i < 2; i++) {
            final boolean isLand = i == 1;
            LinearLayout c = Ui.column(a);
            c.setGravity(Gravity.CENTER);
            c.setPadding(Ui.dp(a, 8), Ui.dp(a, 12), Ui.dp(a, 8), Ui.dp(a, 10));
            View phone = new View(a);
            phone.setBackground(Ui.rounded(0x00000000, Ui.dp(a, 5), Ui.TEXT_2, Ui.dp(a, 2)));
            c.addView(phone, new LinearLayout.LayoutParams(Ui.dp(a, isLand ? 46 : 26), Ui.dp(a, isLand ? 26 : 46)));
            TextView t = Ui.text(a, isLand ? T("home_landscape", "Landscape") : T("home_portrait", "Portrait"), 13.5f, Ui.TEXT);
            t.setPadding(0, Ui.dp(a, 8), 0, 0);
            c.addView(t);
            c.setOnClickListener(v -> {
                land[0] = isLand;
                for (int k = 0; k < 2; k++) cards[k].setSelected((k == 1) == land[0]);
            });
            c.setBackground(Ui.toggleBg(a));
            cards[i] = c;
            LinearLayout.LayoutParams lp = Ui.weight(1);
            lp.setMargins(Ui.dp(a, 4), 0, Ui.dp(a, 4), 0);
            row.addView(c, lp);
        }
        cards[landscape ? 1 : 0].setSelected(true);
        parent.addView(row, Ui.matchWrap());
        return land;
    }

    /** 2D / 2.5D / 3D chooser of the first scene. Returns the selected type. */
    private static String[] typePicker(Activity a, LinearLayout parent) {
        final String[] type = {"2D"};
        final String[] values = {"2D", "2.5D", "3D"};
        final int[] icons = {com.lumina.engine.R.drawable.ic_lumina_square,
                com.lumina.engine.R.drawable.ic_lumina_layers,
                com.lumina.engine.R.drawable.ic_lumina_cube};
        final String[] labels = {T("s3_scene_2d", "2D scene"), T("s3_scene_25d", "2.5D sprites"), T("s3_scene_3d", "3D scene")};
        parent.addView(Ui.sectionLabel(a, T("s3_scene_type", "Scene type")));
        LinearLayout row = Ui.row(a);
        LinearLayout[] cards = new LinearLayout[3];
        for (int i = 0; i < 3; i++) {
            final int index = i;
            LinearLayout c = Ui.column(a);
            c.setGravity(Gravity.CENTER);
            c.setPadding(Ui.dp(a, 8), Ui.dp(a, 12), Ui.dp(a, 8), Ui.dp(a, 10));
            c.addView(Ui.smallIcon(a, icons[i], Ui.TEXT_2, 30));
            TextView t = Ui.text(a, labels[i], 13.5f, Ui.TEXT);
            t.setGravity(Gravity.CENTER);
            t.setPadding(0, Ui.dp(a, 8), 0, 0);
            c.addView(t);
            c.setOnClickListener(v -> {
                type[0] = values[index];
                for (int k = 0; k < cards.length; k++) cards[k].setSelected(values[k].equals(type[0]));
            });
            c.setBackground(Ui.toggleBg(a));
            cards[i] = c;
            LinearLayout.LayoutParams lp = Ui.weight(1);
            lp.setMargins(Ui.dp(a, 3), 0, Ui.dp(a, 3), 0);
            row.addView(c, lp);
        }
        cards[0].setSelected(true);
        parent.addView(row, Ui.matchWrap());
        return type;
    }

    /** Stores the selected language and creates starter files visible in the Files panel. */
    static void writeProjectLanguage(File project, String language) {
        try {
            File cfg = new File(project, "configs/project.json");
            cfg.getParentFile().mkdirs();
            String compiler = "cpp".equals(language) ? "ndk-clang" : ("csharp".equals(language) ? "roslyn" : "javac");
            com.lumina.engine.Helpers.FileUtil.writeFile(cfg.getAbsolutePath(), "{\n  \"language\": \"" + language + "\",\n  \"compiler\": \"" + compiler + "\"\n}\n");
            if ("cpp".equals(language)) {
                File cpp = new File(project, "cpp");
                cpp.mkdirs();
                com.lumina.engine.Helpers.FileUtil.writeFile(new File(cpp, "main.cpp").getAbsolutePath(), "#include \"lumina_game.h\"\n\nnamespace lumina {\nvoid update(float deltaSeconds) {\n    (void)deltaSeconds;\n    // Escribe aquí la lógica de tu juego\n}\n}\n");
                com.lumina.engine.Helpers.FileUtil.writeFile(new File(cpp, "main.h").getAbsolutePath(), "#pragma once\n\n// Declaraciones del juego\n");
            } else if ("csharp".equals(language)) {
                File scripts = new File(project, "scripts");
                scripts.mkdirs();
                com.lumina.engine.Helpers.FileUtil.writeFile(new File(scripts, "Player.cs").getAbsolutePath(), "using System;\nusing Nebulon;\n\npublic class Player\n{\n    void Start()\n    {\n        Engine.Log(\"Hola desde C# \" + Engine.Version);\n    }\n\n    void Update()\n    {\n    }\n}\n");
            }
        } catch (Throwable ignored) {
        }
    }

    /** First scene of a new 3D / 2.5D project: settings plus a starter that shows the mode. */
    static void write3D(Activity a, File project, String type) {
        try {
            File cfg = new File(project, "configs/scene1.json");
            JsonObject o = JsonParser.parseString(BlockModel.read(cfg)).getAsJsonObject();
            o.addProperty("sceneType", type);
            for (String[] f : com.lumina.engine.ui.Scene3DSettings.FIELDS) if (!o.has(f[0])) o.addProperty(f[0], f[2]);
            BlockModel.write(cfg, o.toString());
            String def = asset(a, "items/default.json");
            com.google.gson.JsonArray arr = new com.google.gson.JsonArray();
            if ("2.5D".equals(type)) {
                arr.add(item(def, asset(a, "items/obj3d.json"), "ground", new String[]{"Mesh", "CUBE", "x", "0", "y", "-0.25", "z", "0", "Scale X", "20", "Scale Y", "0.5", "Scale Z", "4", "Color", "#70757D", "Body", "STATIC", "Collider", "BOX"}));
                arr.add(item(def, asset(a, "items/obj3d.json"), "platform", new String[]{"Mesh", "CUBE", "x", "3", "y", "1", "z", "0", "Scale X", "3", "Scale Y", "0.5", "Scale Z", "2", "Color", "#5A6068", "Body", "STATIC", "Collider", "BOX"}));
                arr.add(item(def, asset(a, "items/obj3d.json"), "backdrop", new String[]{"Mesh", "QUAD", "x", "0", "y", "5", "z", "-6", "Scale X", "30", "Scale Y", "16", "Color", "#1E3A2F", "Unlit", "true", "Double Sided", "true", "Cast Shadows", "false", "Receive Shadows", "false"}));
                arr.add(item(def, asset(a, "items/obj3d.json"), "player", new String[]{"Mesh", "QUAD", "x", "-2", "y", "1", "z", "0", "Scale X", "1", "Scale Y", "2", "Color", "#42E6A0", "Unlit", "true", "Double Sided", "true", "Billboard", "true", "Cast Shadows", "false", "Receive Shadows", "false", "Body", "DYNAMIC", "Collider", "BOX", "Lock Rotation X", "true", "Lock Rotation Z", "true", "Lock Move Z", "true"}));
                arr.add(item(def, asset(a, "items/camera3d.json"), "camera", new String[]{"x", "0", "y", "0", "z", "10", "Rotation X", "0", "Rotation Y", "0", "Orthographic", "true", "Ortho Size", "10", "Active", "true"}));
            } else {
                arr.add(item(def, asset(a, "items/obj3d.json"), "ground", new String[]{"Mesh", "CUBE", "x", "0", "y", "-0.12", "Scale X", "20", "Scale Y", "0.12", "Scale Z", "20", "Color", "#70757D", "Body", "STATIC", "Collider", "BOX"}));
                arr.add(item(def, asset(a, "items/obj3d.json"), "player", new String[]{"Mesh", "CAPSULE", "y", "1", "Color", "#A6D928", "Body", "DYNAMIC", "Collider", "CAPSULE", "Lock Rotation X", "true", "Lock Rotation Z", "true", "behaviors", "[{\"type\":\"ThirdPersonController3D\",\"params\":{\"joystick\":\"moveStick\",\"cameraMode\":\"ORBIT_TOUCH\"},\"enabled\":true}]"}));
                arr.add(item(def, asset(a, "items/camera3d.json"), "camera", new String[]{"y", "4", "z", "9", "Rotation X", "-20", "Active", "true"}));
                arr.add(item(def, asset(a, "items/joystick.json"), "moveStick", new String[]{"x", "96", "y", "36", "width", "160", "height", "160", "z", "120", "type", "UI"}));
            }
            File scene = new File(project, "scenes/scene1");
            scene.getParentFile().mkdirs();
            BlockModel.write(scene, arr.toString());
        } catch (Exception ignored) {
        }
    }

    private static String asset(Activity a, String name) throws java.io.IOException {
        try (InputStream in = a.getAssets().open(name)) {
            java.io.ByteArrayOutputStream bo = new java.io.ByteArrayOutputStream();
            byte[] b = new byte[4096];
            int r;
            while ((r = in.read(b)) > 0) bo.write(b, 0, r);
            return bo.toString("UTF-8");
        }
    }

    private static JsonObject item(String def, String other, String name, String[] kv) {
        JsonObject o = JsonParser.parseString(def.replace("--other--", "," + other).replace("ItemName", name)).getAsJsonObject();
        for (int i = 0; i + 1 < kv.length; i += 2) o.addProperty(kv[i], kv[i + 1]);
        return o;
    }

    /**
     * New-project panel built from the separate art pieces (header, name, orientation, scene type,
     * language, GitHub, cancel and create) over the panel background. Every painted control is a real
     * hotspot placed over its own picture, so the artwork and the hit areas stay aligned on any screen.
     */
    public static void create(Activity a, File projectsDir, OnProject done) {
        LinearLayout col = Ui.column(a);
        int pad = Ui.dp(a, 14);
        int innerW = Math.min(Ui.dp(a, 520),
                a.getResources().getDisplayMetrics().widthPixels - Ui.dp(a, 16) - 2 * pad);
        innerW = Math.max(Ui.dp(a, 180), innerW);
        col.setPadding(pad, pad, pad, pad);
        col.setBackgroundResource(R.drawable.home_new_project_bg);
        int secW = innerW;

        android.widget.ImageView header = new android.widget.ImageView(a);
        header.setImageResource(R.drawable.home_new_project_header);
        header.setAdjustViewBounds(true);
        header.setScaleType(android.widget.ImageView.ScaleType.FIT_CENTER);
        col.addView(header, new LinearLayout.LayoutParams(innerW, ViewGroup.LayoutParams.WRAP_CONTENT));

        // ---- project name: the field is painted in nombre.png, the EditText sits inside it ----
        NeonArtPanel nameSec = new NeonArtPanel(a, R.drawable.home_new_project_name);
        String def = "MyGame";
        int n = 2;
        while (new File(projectsDir, def).exists()) def = "MyGame" + (n++);

        final EditText name = new EditText(a);
        name.setText(def);
        name.setSelection(name.getText().length());
        name.setHighlightColor(0x6642E6A0);
        name.setSingleLine(true);
        name.setInputType(android.text.InputType.TYPE_CLASS_TEXT | android.text.InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS);
        name.setTextColor(Color.WHITE);
        name.setHintTextColor(0x99FFFFFF);
        name.setHint("MyGame");
        name.setTextSize(android.util.TypedValue.COMPLEX_UNIT_SP, 15);
        name.setGravity(Gravity.CENTER_VERTICAL);
        name.setIncludeFontPadding(false);
        name.setBackground(null);
        name.setPadding(Ui.dp(a, 14), 0, Ui.dp(a, 14), 0);
        name.setShadowLayer(2, 0, 1, 0xCC000000);
        nameSec.addAt(name, 0.03f, 0.44f, 0.97f, 0.92f);
        col.addView(nameSec, Ui.margins(new LinearLayout.LayoutParams(
                secW, ViewGroup.LayoutParams.WRAP_CONTENT), a, 0, 3, 0, 0));

        // ---- orientation: two painted cards ----
        NeonArtPanel orientSec = new NeonArtPanel(a, R.drawable.home_new_project_orientation);
        final boolean[] land = {false};
        View vertical = orientSec.addHotspot(0.02f, 0.24f, 0.49f, 0.98f);
        View horizontal = orientSec.addHotspot(0.52f, 0.24f, 0.99f, 0.98f);
        vertical.setSelected(true);
        vertical.setOnClickListener(v -> {
            land[0] = false;
            vertical.setSelected(true);
            horizontal.setSelected(false);
        });
        horizontal.setOnClickListener(v -> {
            land[0] = true;
            horizontal.setSelected(true);
            vertical.setSelected(false);
        });
        col.addView(orientSec, Ui.margins(new LinearLayout.LayoutParams(
                secW, ViewGroup.LayoutParams.WRAP_CONTENT), a, 0, 3, 0, 0));

        // ---- scene type: three painted cards ----
        NeonArtPanel sceneSec = new NeonArtPanel(a, R.drawable.home_new_project_scenes);
        final String[] projectType = {"2D"};
        final String[] typeValues = {"2D", "2.5D", "3D"};
        View twoD = sceneSec.addHotspot(0.01f, 0.24f, 0.335f, 0.985f);
        View twoHalf = sceneSec.addHotspot(0.345f, 0.24f, 0.665f, 0.985f);
        View threeD = sceneSec.addHotspot(0.675f, 0.24f, 0.99f, 0.985f);
        final View[] typeViews = {twoD, twoHalf, threeD};
        twoD.setSelected(true);
        for (int i = 0; i < typeViews.length; i++) {
            final int index = i;
            typeViews[i].setOnClickListener(v -> {
                projectType[0] = typeValues[index];
                for (int k = 0; k < typeViews.length; k++) typeViews[k].setSelected(k == index);
            });
        }
        col.addView(sceneSec, Ui.margins(new LinearLayout.LayoutParams(
                secW, ViewGroup.LayoutParams.WRAP_CONTENT), a, 0, 3, 0, 0));

        // ---- project language: the three painted buttons replace the old overlaid box ----
        NeonArtPanel langSec = new NeonArtPanel(a, R.drawable.home_new_project_language);
        final String[] projectLanguage = {defaultLanguage(a)};
        final String[] langCodes = {"java", "cpp", "csharp"};
        final View[] langViews = {
                langSec.addHotspot(0.015f, 0.30f, 0.355f, 0.98f),
                langSec.addHotspot(0.36f, 0.30f, 0.665f, 0.98f),
                langSec.addHotspot(0.67f, 0.30f, 0.98f, 0.98f)};
        for (int i = 0; i < langViews.length; i++) {
            final int index = i;
            langViews[i].setSelected(langCodes[i].equals(projectLanguage[0]));
            langViews[i].setOnClickListener(v -> {
                projectLanguage[0] = langCodes[index];
                for (int k = 0; k < langViews.length; k++) langViews[k].setSelected(k == index);
                rememberLanguage(a, langCodes[index]);
            });
        }
        col.addView(langSec, Ui.margins(new LinearLayout.LayoutParams(
                secW, ViewGroup.LayoutParams.WRAP_CONTENT), a, 0, 3, 0, 0));

        // ---- upload to GitHub: the whole painted button toggles it ----
        NeonArtPanel gitSec = new NeonArtPanel(a, R.drawable.home_new_project_github);
        final boolean[] upload = {false};
        final TextView check = Ui.text(a, "✓", 22, 0xFF42E6A0);
        check.setGravity(Gravity.CENTER);
        check.setTypeface(Typeface.DEFAULT_BOLD);
        check.setShadowLayer(3, 0, 0, 0xFF42E6A0);
        check.setVisibility(View.GONE);
        gitSec.addAt(check, 0.86f, 0.10f, 0.98f, 0.90f);
        View github = gitSec.addHotspot(0.015f, 0.03f, 0.985f, 0.97f);
        github.setOnClickListener(v -> {
            if (upload[0]) {
                upload[0] = false;
                check.setVisibility(View.GONE);
                github.setSelected(false);
                return;
            }
            if (!com.lumina.engine.git.GitHubSession.connected(a)) {
                Snack.show(T("gh_need_connect", "Connect your GitHub account first."));
                com.lumina.engine.git.ui.GitHubConnect.show(a, () -> { });
                return;
            }
            upload[0] = true;
            check.setVisibility(View.VISIBLE);
            github.setSelected(true);
        });
        LinearLayout.LayoutParams gitLp = new LinearLayout.LayoutParams(
                secW, ViewGroup.LayoutParams.WRAP_CONTENT);
        gitLp.setMargins(0, Ui.dp(a, 5), 0, Ui.dp(a, 2));
        col.addView(gitSec, gitLp);

        // ---- cancel / create: two painted buttons side by side ----
        LinearLayout buttons = Ui.row(a);
        int gap = Ui.dp(a, 8);
        int btnW = Math.max(Ui.dp(a, 80), (secW - gap) / 2);
        NeonArtPanel cancelSec = new NeonArtPanel(a, R.drawable.home_new_project_cancel);
        View cancel = cancelSec.addHotspot(0.02f, 0.04f, 0.98f, 0.96f);
        NeonArtPanel createSec = new NeonArtPanel(a, R.drawable.home_new_project_create);
        View create = createSec.addHotspot(0.02f, 0.04f, 0.98f, 0.96f);
        LinearLayout.LayoutParams cancelLp = new LinearLayout.LayoutParams(btnW,
                ViewGroup.LayoutParams.WRAP_CONTENT);
        cancelLp.setMargins(0, 0, gap, 0);
        LinearLayout.LayoutParams createLp = new LinearLayout.LayoutParams(secW - btnW - gap,
                ViewGroup.LayoutParams.WRAP_CONTENT);
        buttons.addView(cancelSec, cancelLp);
        buttons.addView(createSec, createLp);
        col.addView(buttons, Ui.margins(new LinearLayout.LayoutParams(
                secW, ViewGroup.LayoutParams.WRAP_CONTENT), a, 0, 2, 0, 0));

        final android.app.Dialog dialog = NeonArtPanel.show(a, col);
        cancel.setOnClickListener(v -> dialog.dismiss());
        create.setOnClickListener(v -> createProject(a, projectsDir, dialog, name, land[0],
                projectType[0], projectLanguage[0], upload[0], done));
    }

    private static void createProject(Activity a, File projectsDir, android.app.Dialog dialog,
                                      EditText name, boolean landscape, String projectType,
                                      String language, boolean upload, OnProject done) {
        String nm = name.getText().toString().trim().replace(" ", "_");
        String err = Dialogs.checkName(nm);
        if (err == null && new File(projectsDir, nm).exists())
            err = T("projectConflict", "A project with this name already exists");
        if (err != null) {
            name.setError(err);
            Snack.show(err);
            return;
        }
        if (upload && !com.lumina.engine.git.GitHubSession.connected(a)) {
            Snack.show(T("gh_need_connect", "Connect your GitHub account first."));
            return;
        }
        File dir = new File(projectsDir, nm);
        if (!dir.mkdirs()) {
            Snack.show(T("ui_failed", "Failed"));
            return;
        }
        for (String p : new String[]{"sounds", "anims", "images", "files", "icon"}) new File(dir, p).mkdirs();
        writeOrientation(a, dir, landscape);
        writeProjectLanguage(dir, language);
        if (!"2D".equals(projectType)) write3D(a, dir, projectType);
        // The name field may still own the IME: close it before the editor takes over, otherwise
        // the keyboard can stay over the freshly opened project.
        try {
            android.view.inputmethod.InputMethodManager imm =
                    (android.view.inputmethod.InputMethodManager) a.getSystemService(android.content.Context.INPUT_METHOD_SERVICE);
            if (imm != null) imm.hideSoftInputFromWindow(name.getWindowToken(), 0);
        } catch (Throwable ignored) { }
        name.clearFocus();
        dialog.dismiss();
        if (!upload) {
            done.on(dir);
            return;
        }
        final String rn = com.lumina.engine.git.ui.UploadForm.sanitize(nm);
        final com.lumina.engine.git.ui.BusyDialog busy =
                new com.lumina.engine.git.ui.BusyDialog(a, T("gh_uploading", "Uploading to GitHub"), false).show();
        com.lumina.engine.git.GitHubSession.background(() -> {
            String fail = null;
            try {
                com.lumina.engine.git.ProjectGit.publish(a, dir, rn, "", true, busy);
            } catch (Exception e) {
                fail = e.getMessage() == null ? e.toString() : e.getMessage();
            }
            final String f = fail;
            Ui.ui(() -> {
                busy.dismiss();
                Snack.show(f == null ? T("gh_uploaded", "Uploaded to GitHub")
                        : T("gh_upload_failed", "Upload failed") + ": " + f);
                done.on(dir);
            });
        });
    }

    public interface LanguagePick { void on(String code); }

    private static String languageLabel(String code) {
        if ("cpp".equals(code)) return "C++";
        if ("csharp".equals(code)) return "C#";
        return "Java";
    }

    /** The language chosen the last time (Java by default). */
    public static String defaultLanguage(Activity a) {
        if (com.lumina.engine.Helpers.EngineSettings.get() == null)
            com.lumina.engine.Helpers.EngineSettings.init(a);
        return com.lumina.engine.Helpers.EngineSettings.get().getString("defaultProjectLanguage", "java");
    }

    private static void rememberLanguage(Activity a, String code) {
        if (com.lumina.engine.Helpers.EngineSettings.get() == null)
            com.lumina.engine.Helpers.EngineSettings.init(a);
        com.lumina.engine.Helpers.EngineSettings.get().edit()
                .putString("defaultProjectLanguage", code)
                .putBoolean("projectLangSelected", true).apply();
    }

    /**
     * First-run language chooser made from lenguaje.png. Stores the preference and reports
     * back; cancel keeps the current language and also marks the step as seen.
     */
    public static void askDefaultLanguage(Activity a, Runnable done) {
        if (com.lumina.engine.Helpers.EngineSettings.get() == null)
            com.lumina.engine.Helpers.EngineSettings.init(a);
        showLanguagePicker(a, defaultLanguage(a), code -> {
            rememberLanguage(a, code);
            if (done != null) done.run();
        }, () -> {
            com.lumina.engine.Helpers.EngineSettings.get().edit()
                    .putBoolean("projectLangSelected", true).apply();
            if (done != null) done.run();
        });
    }

    public static void showLanguagePicker(Activity a, String current, LanguagePick pick) {
        showLanguagePicker(a, current, pick, null);
    }

    /** Language chooser drawn with lenguaje.png: Java / C++ / C# rows plus Cancel. */
    public static void showLanguagePicker(Activity a, String current, LanguagePick pick, Runnable cancelled) {
        final NeonArtPanel panel = new NeonArtPanel(a, R.drawable.home_language_art);
        final android.app.Dialog dialog = NeonArtPanel.show(a, panel);
        final View[] rows = {
                panel.addHotspot(0.055f, 0.221f, 0.973f, 0.383f),
                panel.addHotspot(0.055f, 0.402f, 0.975f, 0.569f),
                panel.addHotspot(0.055f, 0.585f, 0.975f, 0.751f)};
        final String[] codes = {"java", "cpp", "csharp"};
        for (int i = 0; i < rows.length; i++) {
            final int index = i;
            rows[i].setSelected(codes[i].equals(current));
            rows[i].setOnClickListener(v -> {
                for (int k = 0; k < rows.length; k++) rows[k].setSelected(k == index);
                dialog.dismiss();
                pick.on(codes[index]);
            });
        }
        View cancel = panel.addHotspot(0.040f, 0.781f, 0.980f, 0.930f);
        cancel.setOnClickListener(v -> {
            dialog.dismiss();
            if (cancelled != null) cancelled.run();
        });
        dialog.setOnCancelListener(d -> {
            if (cancelled != null) cancelled.run();
        });
    }

    public static void edit(Activity a, File project, Runnable done) {
        LinearLayout col = Ui.column(a);
        col.setPadding(Ui.dp(a, 20), Ui.dp(a, 6), Ui.dp(a, 20), 0);
        // info
        File scenes = new File(project, "scenes");
        String[] sc = scenes.list();
        long size = size(project);
        TextView info = Ui.text(a, T("scenes", "Scenes") + ": " + (sc == null ? 0 : sc.length) + "   ·   " + human(size) + "\n"
                + new SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.ENGLISH).format(new Date(project.lastModified())), 12.5f, Ui.TEXT_3);
        col.addView(info);
        col.addView(Ui.sectionLabel(a, T("name", "Name")));
        EditText name = Ui.input(a, project.getName(), "");
        col.addView(name, Ui.matchWrap());
        boolean[] land = orientationPicker(a, col, readLandscape(project));
        AlertDialog d = new AlertDialog.Builder(a)
                .setTitle(T("home_edit_project", "Edit project"))
                .setView(col)
                .setPositiveButton(T("save", "Save"), null)
                .setNegativeButton(T("cancel", "Cancel"), null)
                .create();
        d.setOnShowListener(x -> d.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(v -> {
            String nm = name.getText().toString().trim().replace(" ", "_");
            String err = Dialogs.checkName(nm);
            File target = new File(project.getParentFile(), nm);
            if (err == null && !nm.equals(project.getName()) && target.exists()) err = T("projectConflict", "A project with this name already exists");
            if (err != null) {
                name.setError(err);
                return;
            }
            File dir = project;
            if (!nm.equals(project.getName())) {
                if (!project.renameTo(target)) {
                    name.setError(T("ui_failed", "Failed"));
                    return;
                }
                dir = target;
            }
            if (land[0] != readLandscape(dir)) writeOrientation(a, dir, land[0]);
            d.dismiss();
            Snack.show(T("saved", "Saved"));
            done.run();
        }));
        d.show();
    }

    public static void duplicate(Activity a, File project, Runnable done) {
        String base = project.getName() + "_copy";
        String nm = base;
        int i = 2;
        while (new File(project.getParentFile(), nm).exists()) nm = base + (i++);
        final String fnm = nm;
        Snack.show(T("home_creating", "Creating project..."));
        new Thread(() -> {
            try {
                File copy = new File(project.getParentFile(), fnm);
                com.lumina.engine.ui.panels.FilesPanel.copy(project, copy);
                // a duplicate is a new project: it must not share the original's GitHub repository
                com.lumina.engine.git.ui.CloneDialog.deleteTree(new File(copy, ".git"));
                Ui.ui(() -> {
                    Snack.show(T("home_created", "Project created") + ": " + fnm);
                    done.run();
                });
            } catch (Exception e) {
                Snack.show(T("ui_failed", "Failed") + ": " + e);
            }
        }).start();
    }

    // ---------------------------------------------------------------- orientation (configs/scene1.json "or")

    static boolean readLandscape(File project) {
        try {
            File cfg = new File(project, "configs/scene1.json");
            if (!cfg.exists()) return true;
            JsonObject o = JsonParser.parseString(BlockModel.read(cfg)).getAsJsonObject();
            String or = o.has("or") ? o.get("or").getAsString() : "";
            return or.isEmpty() || or.equals("landscape");
        } catch (Exception e) {
            return true;
        }
    }

    static void writeOrientation(Activity a, File project, boolean landscape) {
        try {
            File cfg = new File(project, "configs/scene1.json");
            JsonObject o;
            if (cfg.exists()) o = JsonParser.parseString(BlockModel.read(cfg)).getAsJsonObject();
            else {
                try (InputStream in = a.getAssets().open("scene.json")) {
                    byte[] b = new byte[in.available()];
                    int r = in.read(b);
                    o = JsonParser.parseString(new String(b, 0, r, "UTF-8")).getAsJsonObject();
                }
            }
            o.addProperty("or", landscape ? "" : "portrait");
            // logic size follows the orientation (keep the long side)
            if (o.has("logicWidth") && o.has("logicHeight")) {
                float w = o.get("logicWidth").getAsFloat(), h = o.get("logicHeight").getAsFloat();
                o.addProperty("logicWidth", String.valueOf(Math.max(w, h)));
                o.addProperty("logicHeight", String.valueOf(Math.min(w, h)));
            }
            BlockModel.write(cfg, o.toString());
        } catch (Exception ignored) {}
    }

    static long size(File f) {
        if (f.isFile()) return f.length();
        long s = 0;
        File[] l = f.listFiles();
        if (l != null) for (File c : l) s += size(c);
        return s;
    }

    static String human(long b) {
        if (b < 1024 * 1024) return String.format(Locale.ENGLISH, "%.1f KB", b / 1024f);
        return String.format(Locale.ENGLISH, "%.1f MB", b / 1048576f);
    }
}
