package com.lumina.engine.plugins;

import android.content.Context;
import android.util.Log;
import android.webkit.JavascriptInterface;
import android.webkit.WebView;
import android.webkit.WebViewClient;

import com.lumina.engine.ui.Bridge;
import com.lumina.engine.ui.EditorShell;
import com.lumina.engine.ui.Tr;
import com.lumina.engine.ui.Ui;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.File;
import java.io.FileOutputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashMap;

public final class PluginRuntime {
    private static final String TAG = "LuminaPlugin";
    private static final HashMap<String, Runtime> RUNTIMES = new HashMap<>();

    private PluginRuntime() {}

    public static void run(EditorShell shell, PluginInfo p, String command) {
        if (p == null) return;
        if (!p.enabled) {
            Ui.toast(shell.activity(), Tr.t("ui_plugin_disabled", "This plugin is disabled."));
            return;
        }
        if (p.error != null && !p.error.isEmpty()) {
            Ui.toast(shell.activity(), p.name + ": " + p.error);
            return;
        }
        String key = p.id + "|" + p.dir;
        Runtime rt = RUNTIMES.get(key);
        if (rt == null) {
            rt = new Runtime(shell, p);
            RUNTIMES.put(key, rt);
        }
        rt.run(command);
    }

    public static void forget(String id, String dir) {
        Runtime rt = RUNTIMES.remove(id + "|" + dir);
        if (rt != null) rt.destroy();
    }

    private static final class Runtime {
        final EditorShell shell;
        final PluginInfo plugin;
        final WebView web;
        final ArrayList<String> pending = new ArrayList<>();
        boolean loaded;

        Runtime(EditorShell shell, PluginInfo p) {
            this.shell = shell;
            this.plugin = p;
            Context c = shell.activity();
            web = new WebView(c);
            web.getSettings().setJavaScriptEnabled(true);
            web.getSettings().setDomStorageEnabled(true);
            web.setWebViewClient(new WebViewClient() {
                @Override public void onPageFinished(WebView view, String url) {
                    loaded = true;
                    for (String command : new ArrayList<>(pending)) evaluate(command);
                    pending.clear();
                }
            });
            web.addJavascriptInterface(new Api(), "Lumina");
            web.loadDataWithBaseURL("file://" + p.dir + "/", html(p), "text/html", "UTF-8", null);
        }

        void run(String command) {
            if (loaded) evaluate(command);
            else pending.add(command);
        }

        void evaluate(String command) {
            String q = JSONObject.quote(command == null ? "" : command);
            web.evaluateJavascript("window.__runLumina && window.__runLumina(" + q + ")", null);
        }

        void destroy() {
            try { web.destroy(); } catch (Throwable ignored) {}
        }

        String html(PluginInfo p) {
            String src = PluginManager.readEntry(p);
            src = src.replace("</script", "<\\/script");
            return "<!doctype html><html><head><meta charset=\"utf-8\">"
                    + "<meta name=\"viewport\" content=\"width=device-width,initial-scale=1\">"
                    + "</head><body><script>"
                    + "window.lumina={"
                    + "plugin:function(){return Lumina.plugin();},"
                    + "version:function(){return Lumina.version();},"
                    + "projectPath:function(){return Lumina.projectPath();},"
                    + "scenes:function(){return JSON.parse(Lumina.scenes());},"
                    + "files:function(f){return JSON.parse(Lumina.files(String(f||'')));},"
                    + "toast:function(m){Lumina.toast(String(m));},"
                    + "log:function(m){Lumina.log(String(m));},"
                    + "openScene:function(n){Lumina.openScene(String(n));},"
                    + "save:function(){Lumina.save();},"
                    + "openPanel:function(id){Lumina.openPanel(String(id));}"
                    + "};"
                    + "window.luminaCommands=window.luminaCommands||{};"
                    + "</script><script>" + src + "</script>"
                    + "<script>window.__runLumina=function(id){try{var f=window.luminaCommands&&window.luminaCommands[id];"
                    + "if(typeof f==='function'){f();}else{lumina.toast('Command not found: '+id);}}"
                    + "catch(e){lumina.log('Plugin error: '+e);}};</script>"
                    + "</body></html>";
        }

        final class Api {
            @JavascriptInterface public String plugin() { return plugin.name; }
            @JavascriptInterface public String version() { return "Lumina"; }
            @JavascriptInterface public String projectPath() { return plugin.projectPath; }

            @JavascriptInterface public String scenes() {
                return new JSONArray(PluginManager.scenes(plugin.projectPath)).toString();
            }

            @JavascriptInterface public String files(String folder) {
                return new JSONArray(PluginManager.files(plugin.projectPath, folder)).toString();
            }

            @JavascriptInterface public void toast(String message) {
                Ui.ui(() -> Ui.toast(shell.activity(), message));
            }

            @JavascriptInterface public void log(String message) {
                Log.i(TAG, plugin.id + ": " + message);
                try {
                    File dir = shell.activity().getExternalFilesDir("logs");
                    if (dir == null) dir = new File(shell.activity().getFilesDir(), "logs");
                    dir.mkdirs();
                    try (FileOutputStream out = new FileOutputStream(new File(dir, "plugins.log"), true)) {
                        out.write((plugin.id + ": " + message + "\n").getBytes(StandardCharsets.UTF_8));
                    }
                } catch (Throwable ignored) {}
            }

            @JavascriptInterface public void openScene(String scene) {
                Ui.ui(() -> Bridge.gl(() -> Bridge.controls().actionOpenScene(scene)));
            }

            @JavascriptInterface public void save() {
                Ui.ui(() -> shell.save());
            }

            @JavascriptInterface public void openPanel(String id) {
                Ui.ui(() -> {
                    String s = id == null ? "" : id.toLowerCase(java.util.Locale.ROOT);
                    switch (s) {
                        case "scene": case "scenes": shell.showPanel(shell.elements); break;
                        case "inspector": case "properties": shell.showPanel(shell.properties); break;
                        case "signals": case "events": shell.showPanel(shell.events); break;
                        case "groups": shell.showPanel(shell.groups); break;
                        case "animation": shell.showPanel(shell.animation); break;
                        case "files": case "filesystem": shell.showPanel(shell.files); break;
                        case "import": shell.showPanel(shell.fileSystem); break;
                        case "history": shell.showPanel(shell.history); break;
                        case "settings": shell.showPanel(shell.settings); break;
                        case "plugins": shell.showPanel(shell.plugins); break;
                        case "git": shell.showPanel(shell.git); break;
                        case "team": shell.showPanel(shell.team); break;
                        case "ai": shell.showPanel(shell.aiHub); break;
                        default: Ui.toast(shell.activity(), "Unknown panel: " + id);
                    }
                });
            }
        }
    }
}
