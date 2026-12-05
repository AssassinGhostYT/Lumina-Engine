package com.lumina.engine.CodeEditor;

import android.content.Context;

import com.lumina.engine.ui.Ui;

import io.github.rosemoe.sora.langs.textmate.TextMateColorScheme;
import io.github.rosemoe.sora.langs.textmate.registry.FileProviderRegistry;
import io.github.rosemoe.sora.langs.textmate.registry.GrammarRegistry;
import io.github.rosemoe.sora.langs.textmate.registry.ThemeRegistry;
import io.github.rosemoe.sora.langs.textmate.registry.model.ThemeModel;
import io.github.rosemoe.sora.langs.textmate.registry.provider.AssetsFileResolver;
import io.github.rosemoe.sora.widget.CodeEditor;
import org.eclipse.tm4e.core.registry.IThemeSource;

/** The selectable TextMate themes of the code editor. */
public final class EditorThemes {
    public static final String PREF = "codeEditorTheme";
    public static final String DEFAULT = "Monokai";

    public static final String[] NAMES = {
            "Monokai", "Dracula", "Nebulon Green", "Darcula",
            "One Dark", "Nord", "Solarized Dark", "Quiet Light"
    };

    private static final String[] ASSETS = {
            "editor/monokai.json",
            "editor/dracula.json",
            "editor/codestudio.json",
            "editor/darcula.json",
            "editor/one-dark.json",
            "editor/nord.json",
            "editor/solarized-dark.json",
            "editor/quietlight.json"
    };

    private static boolean loaded;

    private EditorThemes() {}

    public static String current(Context c) {
        return Ui.prefs(c).getString(PREF, DEFAULT);
    }

    public static void save(Context c, String name) {
        Ui.prefs(c).edit().putString(PREF, name).apply();
    }

    public static int indexOf(String name) {
        for (int i = 0; i < NAMES.length; i++) if (NAMES[i].equals(name)) return i;
        return 0;
    }

    public static String assetOf(String name) {
        return ASSETS[Math.max(0, Math.min(indexOf(name), ASSETS.length - 1))];
    }

    /** Loads every bundled theme and grammar once per process. */
    public static synchronized void load(Context context) {
        if (loaded) return;
        FileProviderRegistry.getInstance()
                .addFileProvider(new AssetsFileResolver(context.getApplicationContext().getAssets()));
        try {
            GrammarRegistry.getInstance().loadGrammars("editor/languages.json");
        } catch (Throwable ignored) {
        }
        ThemeRegistry registry = ThemeRegistry.getInstance();
        for (String asset : ASSETS) {
            try {
                registry.loadTheme(new ThemeModel(
                        IThemeSource.fromInputStream(
                                FileProviderRegistry.getInstance().tryGetInputStream(asset),
                                asset,
                                null),
                        asset));
            } catch (Throwable ignored) {
            }
        }
        loaded = true;
    }

    public static void apply(Context context, String name) {
        load(context);
        ThemeRegistry.getInstance().setTheme(assetOf(name));
    }

    /** Applies a theme to an editor that is already open. */
    public static void applyTo(Context context, CodeEditor editor, String name) {
        apply(context, name);
        editor.setColorScheme(TextMateColorScheme.create(ThemeRegistry.getInstance()));
    }
}
