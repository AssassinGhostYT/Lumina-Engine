package com.lumina.engine.ui.panels;

import android.content.Context;
import android.content.res.ColorStateList;
import android.graphics.Typeface;
import android.view.View;
import android.widget.ArrayAdapter;
import android.widget.EditText;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.PopupMenu;
import android.widget.ScrollView;
import android.widget.Spinner;
import android.widget.TextView;

import androidx.appcompat.app.AlertDialog;
import androidx.appcompat.widget.SwitchCompat;

import com.badlogic.gdx.Gdx;
import com.badlogic.gdx.files.FileHandle;
import com.badlogic.gdx.scenes.scene2d.Actor;
import com.lumina.engine.Adapters.VisualScriptingDialog;
import com.lumina.engine.Helpers.PropertySet;
import com.lumina.engine.Helpers.editor.Project;
import com.lumina.engine.behaviors.BehaviorData;
import com.lumina.engine.editor.LibgdxEditor;
import com.lumina.engine.editor.items.EditorItem;
import com.lumina.engine.editor.utils.EditorAction;
import com.lumina.engine.R;
import com.lumina.engine.ui.Bridge;
import com.lumina.engine.ui.Dialogs;
import com.lumina.engine.ui.EditorShell;
import com.lumina.engine.ui.PanelHost;
import com.lumina.engine.ui.Tr;
import com.lumina.engine.ui.Ui;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Scene events, element events, body/scene scripts and custom scripts.
 * Opening an event uses the same VisualScriptingDialog entry points as before,
 * so files and paths are unchanged.
 */
public class EventsPanel implements PanelHost.Panel {
    private final EditorShell shell;
    private ScrollView root;
    private LinearLayout list;

    // name, translate?, english help, arabic help
    private static final String[][] SCENE_EVENTS = {
            {"OnCreate", "Runs once when the scene starts.", "يعمل مرة واحدة عند بدء المشهد."},
            {"OnStep", "Runs every frame (about 60 times per second).", "يعمل كل إطار (حوالي 60 مرة في الثانية)."},
            {"OnPause", "When the game is paused / app goes to background.", "عند إيقاف اللعبة مؤقتاً أو خروج التطبيق للخلفية."},
            {"OnResume", "When the game comes back.", "عند عودة اللعبة."},
            {"onCollisionStart", "When any two bodies start touching (body1, body2).", "عندما يبدأ أي جسمين بالتلامس (body1, body2)."},
            {"onCollisionEnd", "When two bodies stop touching.", "عندما يتوقف جسمان عن التلامس."},
    };
    private static final String[][] BODY_EVENTS = {
            {"onClick", "When this element is tapped.", "عند النقر على هذا العنصر."},
            {"OnBodyCreated", "When this element is created.", "عند إنشاء هذا العنصر."},
            {"OnBodyUpdate", "Every frame, for this element.", "كل إطار، لهذا العنصر."},
            {"onTouchStart", "When a finger starts touching it.", "عند بدء لمس العنصر."},
            {"onTouchEnd", "When the finger is lifted.", "عند رفع الإصبع."},
            {"onBodyCollided", "When it hits another body (body2).", "عند اصطدامه بجسم آخر (body2)."},
            {"onBodyCollideEnd", "When it stops touching another body.", "عند انتهاء تلامسه مع جسم آخر."},
    };

    public EventsPanel(EditorShell shell) {
        this.shell = shell;
    }

    @Override public String title() { return Tr.t("ui_signals", "Signals"); }
    @Override public int icon() { return R.drawable.ic_lumina_events; }

    @Override
    public View[] headerActions(Context c) {
        return new View[]{Ui.iconButton(c, R.drawable.ic_lumina_help, Tr.t("ui_help", "Help"), v -> com.lumina.engine.ui.Help.show(c))};
    }

    @Override
    public View view(Context c) {
        if (root != null) return root;
        root = new ScrollView(c);
        list = Ui.column(c);
        list.setPadding(Ui.dp(c, 8), 0, Ui.dp(c, 8), Ui.dp(c, 16));
        root.addView(list);
        return root;
    }

    @Override public void onShown() { refresh(); }

    public void onSelectionChanged() {
        if (shell.isPanelShowing(this)) refresh();
    }

    /** [scene, selectedName or null, bodyKey, scripts, eventsWithCode] (GL thread). */
    private Object[] state() {
        Project p = Bridge.editor().getProject();
        String scene = Bridge.editor().getScene();
        Actor sel = Bridge.editor().getSelectedActor();
        String selName = null, bodyScene = scene, body = "";
        if (sel != null) {
            PropertySet ps = PropertySet.getPropertySet(sel);
            selName = ps.getString("name");
            body = ps.getString(ps.containsKey("Script") ? "Script" : "name");
            if (body.contains("/")) {
                String[] v = body.split("/");
                bodyScene = v[0];
                body = v[1];
            }
        }
        HashSet<String> withCode = new HashSet<>();
        for (String[] e : SCENE_EVENTS) if (hasCode(p.getEventPath(scene, "", e[0]))) withCode.add(e[0]);
        if (sel != null) for (String[] e : BODY_EVENTS) if (hasCode(p.getEventPath(bodyScene, body, e[0]))) withCode.add("body:" + e[0]);
        if (sel != null && Gdx.files.absolute(p.getBodyScriptPath(selName, scene)).exists()) withCode.add("Body Script");
        if (Gdx.files.absolute(p.getSceneScript(scene)).exists()) withCode.add("Scene Script");
        ArrayList<String> scripts = new ArrayList<>();
        FileHandle dir = Gdx.files.absolute(p.get("scripts"));
        if (dir.exists())
            for (FileHandle f : dir.list()) if (f.name().endsWith(".java")) scripts.add(f.name().replace(".java", ""));
        String bodyInfo = sel == null ? null : (bodyScene.equals(scene) ? body : bodyScene + "/" + body);
        // events raised by the behaviors added to the element ("Additional behaviors")
        java.util.List<String[]> behaviorEvents = new ArrayList<>();
        ArrayList<String[]> signalRows = new ArrayList<>();
        if (sel != null) {
            PropertySet ps2 = PropertySet.getPropertySet(sel);
            if (ps2.containsKey("behaviors")) {
                behaviorEvents = com.lumina.engine.ui.behaviors.BehaviorEvents.listFor(selName, ps2.getString("behaviors"));
                List<BehaviorData.Entry> entries = BehaviorData.parse(ps2.getString("behaviors"));
                for (int i = 0; i < entries.size(); i++) {
                    BehaviorData.Entry e = entries.get(i);
                    if (e == null) continue;
                    String signal = param(e, "signal", "signal");
                    if (e.type.equals("SignalEmitter")) {
                        String trigger = param(e, "trigger", "ON_CLICK");
                        signalRows.add(new String[]{"SignalEmitter", String.valueOf(i), signal, trigger, "0"});
                    } else if (e.type.equals("SignalReceiver")) {
                        String action = param(e, "action", "NONE");
                        String one = param(e, "oneShot", "false");
                        signalRows.add(new String[]{"SignalReceiver", String.valueOf(i), signal, action, one});
                    }
                }
            }
        }
        ArrayList<String> elementNames = new ArrayList<>();
        for (com.lumina.engine.ui.Bridge.ItemInfo info : Bridge.items())
            if (info.name != null && !info.name.isEmpty() && !elementNames.contains(info.name)) elementNames.add(info.name);
        java.util.Collections.sort(elementNames);
        return new Object[]{scene, selName, bodyInfo, scripts, withCode, uiEntries(p, scene, sel), behaviorEvents, signalRows, elementNames};
    }

    private static String param(BehaviorData.Entry e, String key, String fallback) {
        Object v = e.params == null ? null : e.params.get(key);
        return v == null ? fallback : String.valueOf(v);
    }

    /**
     * UIHolder selected: its inner elements that can have events.
     * Entries: {holder, nodeId, nodeType, comma-separated events, "1" when some event has code, ui name}.
     */
    private static ArrayList<String[]> uiEntries(Project p, String scene, Actor sel) {
        ArrayList<String[]> out = new ArrayList<>();
        try {
            if (sel == null) return out;
            PropertySet ps = PropertySet.getPropertySet(sel);
            if (!"UIHOLDER".equals(ps.getString("TYPE"))) return out;
            String ui = ps.getString("ui");
            if (ui == null || ui.isEmpty()) return out;
            java.io.File f = com.lumina.engine.runtime.ui.UIView.uiFile(p.getPath(), ui); // "folder/name" and a trailing ".ui" are fine
            if (!f.exists()) return out;
            com.lumina.engine.runtime.ui.UIDocument doc = com.lumina.engine.runtime.ui.UIDocument.read(f);
            if (doc == null) return out;
            String holder = ps.getString("name");
            for (com.lumina.engine.runtime.ui.UINode n : doc.allNodes()) {
                String[] evs = com.lumina.engine.runtime.ui.UIWidgetRegistry.eventsOf(n);
                if (evs.length == 0) continue;
                boolean any = false;
                StringBuilder shown = new StringBuilder(); // "onClick ● · onTouchStart" (● = has code)
                for (String ev : evs) {
                    boolean has = hasCode(p.getEventPath(scene, com.lumina.engine.Helpers.UiEventsGen.body(holder, n.id), ev));
                    any |= has;
                    shown.append(shown.length() == 0 ? "" : " · ").append(ev).append(has ? " ●" : "");
                }
                String t = n.type;
                boolean interactive = t.equals("Button") || t.equals("Slider") || t.equals("Checkbox") || t.equals("Radio")
                        || t.equals("Switch") || t.equals("TextField") || t.equals("ScrollView");
                if (!interactive && !any) continue;
                out.add(new String[]{holder, n.id, t, String.join(",", evs), any ? "1" : "0", ui, shown.toString()});
            }
        } catch (Throwable ignored) {
        }
        return out;
    }

    private static boolean hasCode(String path) {
        FileHandle j = Gdx.files.absolute(path + ".java"), v = Gdx.files.absolute(path + ".visual");
        return (j.exists() && j.length() > 0) || (v.exists() && v.length() > 2);
    }

    public void refresh() {
        if (list == null || !Bridge.ready()) return;
        Bridge.query(this::state, this::render);
    }

    private void render(Object[] st) {
        Context c = list.getContext();
        boolean ar = Ui.isRtl(c);
        list.removeAllViews();
        String scene = (String) st[0];
        String sel = (String) st[1];
        String bodyInfo = (String) st[2];
        ArrayList<String> scripts = (ArrayList<String>) st[3];
        HashSet<String> withCode = (HashSet<String>) st[4];
        ArrayList<String[]> uiNodes = (ArrayList<String[]>) st[5];
        ArrayList<String[]> signalRows = (ArrayList<String[]>) st[7];
        ArrayList<String> elementNames = (ArrayList<String>) st[8];

        renderConnections(c, sel, signalRows, elementNames);

        // scene
        list.addView(Ui.sectionLabel(c, Tr.t("ui_scene_events", "Scene events") + " · " + scene));
        list.addView(row(c, R.drawable.ic_lumina_code, 0xFF26A69A, Tr.t("sceneScript", "Scene Script"),
                ar ? "كود جافا للمشهد كاملاً (للمحترفين)." : "Java code for the whole scene (advanced).", withCode.contains("Scene Script"),
                v -> Bridge.gl(() -> {
                    String sc = Bridge.editor().getScene();
                    String path = Bridge.editor().getProject().getSceneScript(sc);
                    VisualScriptingDialog.openSceneScript(sc, path);
                })));
        for (String[] e : SCENE_EVENTS) {
            View r = row(c, R.drawable.ic_lumina_events, 0xFFFFB300, Tr.t(e[0]), Tr.t("ui_ev_desc_" + e[0], ar ? e[2] : e[1]), withCode.contains(e[0]),
                    v -> VisualScriptingDialog.showFor(e[0], false, false));
            com.lumina.engine.ui.tutorial.Tut.tag(r, "scene_event:" + e[0]);
            list.addView(r);
        }

        // element
        list.addView(Ui.sectionLabel(c, Tr.t("ui_element_events", "Element events") + (sel == null ? "" : " · " + sel)));
        if (sel == null) {
            TextView t = Ui.text(c, Tr.t("ui_select_for_events", "Select an element to add events to it (tap it on the canvas)."), 13, Ui.TEXT_3);
            t.setPadding(Ui.dp(c, 6), Ui.dp(c, 4), Ui.dp(c, 6), Ui.dp(c, 8));
            list.addView(t);
        } else {
            if (bodyInfo != null && !bodyInfo.equals(sel)) {
                TextView t = Ui.text(c, Tr.t("ui_shared_events", "Uses the events of") + ": " + bodyInfo, 12, Ui.ACCENT);
                t.setPadding(Ui.dp(c, 6), 0, 0, Ui.dp(c, 4));
                list.addView(t);
            }
            for (String[] e : BODY_EVENTS) {
                View r = row(c, R.drawable.ic_lumina_touch, 0xFF42A5F5, Tr.t(e[0]), Tr.t("ui_ev_desc_" + e[0], ar ? e[2] : e[1]), withCode.contains("body:" + e[0]),
                        v -> VisualScriptingDialog.showFor(e[0], true, false));
                com.lumina.engine.ui.tutorial.Tut.tag(r, "event:" + e[0]);
                list.addView(r);
            }
            java.util.List<String[]> behaviorEvents = (java.util.List<String[]>) st[6];
            if (!behaviorEvents.isEmpty()) {
                list.addView(Ui.sectionLabel(c, Tr.t("bhv_events_group", "Behavior events") + " · " + sel));
                for (String[] be : behaviorEvents) {
                    list.addView(row(c, R.drawable.ic_lumina_events, 0xFFAB47BC, be[3], be[1], !be[4].isEmpty(),
                            v -> com.lumina.engine.ui.behaviors.BehaviorEvents.open(sel, be[0], be[2])));
                }
            }
            View bs = row(c, R.drawable.ic_lumina_script, 0xFF7E57C2, Tr.t("bodyScript", "Body Script"),
                    ar ? "كود جافا خاص بهذا العنصر (للمحترفين)." : "Java code just for this element (advanced).", withCode.contains("Body Script"),
                    v -> VisualScriptingDialog.openCodeEditor());
            bs.setOnLongClickListener(v -> {
                Dialogs.confirm(c, Tr.t("delete", "Delete"), Tr.t("bodyScript", "Body Script") + " · " + sel + "\n" + Tr.t("areYouSure", "Are you sure?"),
                        Tr.t("delete", "Delete"), () -> Bridge.gl(() -> {
                            FileHandle fh = Gdx.files.absolute(Bridge.editor().getProject().getBodyScriptPath(sel, Bridge.editor().getScene()));
                            if (fh.exists()) fh.delete();
                            com.lumina.engine.ui.Ui.ui(this::refresh);
                        }));
                return true;
            });
            list.addView(bs);
        }

        // inner elements of a UIHolder
        if (!uiNodes.isEmpty()) {
            list.addView(Ui.sectionLabel(c, Tr.t("ui_inner_events", "UI elements") + " · " + uiNodes.get(0)[5]));
            TextView codeHint = Ui.text(c, Tr.t("sv_ui_code_hint", "From code") + ": " + uiNodes.get(0)[0] + ".onClick(\"" + uiNodes.get(0)[1] + "\", runnable)  ·  " + uiNodes.get(0)[0] + "_" + uiNodes.get(0)[1] + ".setText(\"..\")", 11, Ui.TEXT_3);
            codeHint.setPadding(Ui.dp(c, 8), 0, Ui.dp(c, 8), Ui.dp(c, 4));
            list.addView(codeHint);
            for (String[] n : uiNodes) {
                String[] evs = n[3].split(",");
                View r = row(c, R.drawable.ic_lumina_widgets, 0xFFFF9800, n[1] + "  (" + n[2] + ")", n[6], "1".equals(n[4]), v -> {
                    if (evs.length == 1) VisualScriptingDialog.showForUi(n[0], n[1], evs[0]);
                    else Dialogs.choose(c, n[1], evs, i -> VisualScriptingDialog.showForUi(n[0], n[1], evs[i]));
                });
                list.addView(r);
            }
        }

        // custom scripts
        list.addView(Ui.sectionLabel(c, Tr.t("ui_custom_scripts", "Custom scripts")));
        for (String s : scripts) {
            View r = row(c, R.drawable.ic_lumina_blocks, 0xFF66BB6A, s, ar ? "دوال ومتغيرات مشتركة للمشهد." : "Shared functions & variables for the scene.", true,
                    v -> VisualScriptingDialog.showFor(s, false, true));
            r.setOnLongClickListener(v -> { scriptMenu(c, v, s); return true; });
            list.addView(r);
        }
        LinearLayout add = Ui.button(c, R.drawable.ic_lumina_add, Tr.t("addScript", "Add script"), false, v -> addScript(c));
        list.addView(add, Ui.margins(new LinearLayout.LayoutParams(-2, Ui.dp(c, 38)), c, 4, 6, 4, 0));
    }

    // =============================================================== connections (scene signals)

    private static final String[] SIGNAL_TRIGGERS = {"ON_CLICK", "ON_START", "ON_TOUCH_START", "MANUAL"};
    private static final String[] SIGNAL_ACTIONS = {"NONE", "CLICK", "SHOW", "HIDE", "TOGGLE_VISIBLE", "DESTROY"};

    private void renderConnections(Context c, String sel, ArrayList<String[]> rows, ArrayList<String> names) {
        list.addView(Ui.sectionLabel(c, Tr.t("ui_connections", "Connections") + (sel == null ? "" : " · " + sel)));
        if (sel == null) {
            TextView t = Ui.text(c, Tr.t("ui_select_for_events", "Select an element to add events to it (tap it on the canvas)."), 12.5f, Ui.TEXT_3);
            t.setPadding(Ui.dp(c, 6), 0, Ui.dp(c, 6), Ui.dp(c, 6));
            list.addView(t);
            return;
        }
        if (rows.isEmpty()) {
            TextView t = Ui.text(c, Tr.t("ui_signal_empty", "No signals yet. Connect this element to another one."), 12.5f, Ui.TEXT_3);
            t.setPadding(Ui.dp(c, 8), Ui.dp(c, 2), Ui.dp(c, 8), Ui.dp(c, 6));
            list.addView(t);
        } else {
            for (String[] r : rows) list.addView(signalRow(c, sel, r));
        }
        LinearLayout add = Ui.button(c, R.drawable.ic_lumina_link, Tr.t("ui_signal_connect", "Connect signal"), false, v -> connectSignalDialog(sel, names));
        list.addView(add, Ui.margins(new LinearLayout.LayoutParams(-2, Ui.dp(c, 38)), c, 4, 2, 4, 6));
        TextView hint = Ui.text(c, Tr.t("ui_signal_hint", "The receiver gets an onSignal event in Behavior events. A receiver can also click, show, hide or destroy its element."), 11, Ui.TEXT_3);
        hint.setPadding(Ui.dp(c, 8), 0, Ui.dp(c, 8), Ui.dp(c, 8));
        list.addView(hint);
    }

    private View signalRow(Context c, String sel, String[] r) {
        boolean emitter = "SignalEmitter".equals(r[0]);
        int index;
        try { index = Integer.parseInt(r[1]); } catch (RuntimeException ex) { index = -1; }
        String signal = r[2];
        String option = r[3];
        boolean oneShot = "true".equals(r[4]);
        String title = (emitter ? Tr.t("ui_signal_emit", "Emit") : Tr.t("ui_signal_listen", "Listen")) + " \"" + signal + "\"";
        String sub = emitter ? (Tr.t("ui_signal_when", "When") + ": " + triggerLabel(option))
                : (Tr.t("ui_signal_then", "Then") + ": " + actionLabel(option) + (oneShot ? " · " + Tr.t("ui_signal_once", "once") : ""));
        final int at = index;
        ImageView del = Ui.iconButton(c, R.drawable.ic_lumina_delete, Tr.t("delete", "Delete"),
                v -> deleteSignal(sel, r[0], at));
        LinearLayout row = PanelHost.listRow(c, R.drawable.ic_lumina_link, 0xFF26A69A, title, sub, del);
        row.setOnClickListener(v -> editSignalDialog(sel, r[0], at, signal, option, oneShot));
        return row;
    }

    private void connectSignalDialog(String source, ArrayList<String> names) {
        if (source == null || names == null || names.isEmpty() || list == null) return;
        Context c = list.getContext();
        LinearLayout box = Ui.column(c);
        box.setPadding(Ui.dp(c, 18), Ui.dp(c, 8), Ui.dp(c, 18), Ui.dp(c, 4));
        box.addView(Ui.text(c, Tr.t("ui_signal_name", "Signal name"), 11, Ui.TEXT_3), Ui.matchWrap());
        EditText signal = Ui.input(c, "signal", "signal");
        box.addView(signal, Ui.matchWrap());
        final Spinner trigger = spinner(c, triggerLabels(), 0);
        box.addView(labeled(c, Tr.t("ui_signal_trigger", "When the source"), trigger), Ui.matchWrap());
        int targetIndex = Math.max(0, names.indexOf(source));
        final Spinner target = spinner(c, names.toArray(new String[0]), targetIndex);
        box.addView(labeled(c, Tr.t("ui_signal_target", "Target element"), target), Ui.matchWrap());
        final Spinner action = spinner(c, actionLabels(), 0);
        box.addView(labeled(c, Tr.t("ui_signal_action", "Then the target"), action), Ui.matchWrap());
        SwitchCompat one = new SwitchCompat(c);
        one.setText(Tr.t("ui_signal_once", "Once"));
        one.setTextColor(Ui.TEXT_2);
        one.setTextSize(12);
        box.addView(one, Ui.matchWrap());
        AlertDialog dialog = new AlertDialog.Builder(c)
                .setTitle(Tr.t("ui_signal_connect", "Connect signal"))
                .setView(box)
                .setPositiveButton(Tr.t("ui_signal_connect", "Connect signal"), null)
                .setNegativeButton(Tr.t("cancel", "Cancel"), null)
                .create();
        dialog.setOnShowListener(x -> dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(v -> {
            String name = signal.getText().toString().trim();
            if (name.isEmpty()) {
                signal.setError(Tr.t("ui_signal_name", "Signal name"));
                return;
            }
            String targetName = names.get(target.getSelectedItemPosition());
            final String sig = name, trig = SIGNAL_TRIGGERS[trigger.getSelectedItemPosition()], act = SIGNAL_ACTIONS[action.getSelectedItemPosition()];
            final boolean once = one.isChecked();
            Map<String, String> emitter = new LinkedHashMap<>();
            emitter.put("signal", sig);
            emitter.put("trigger", trig);
            Map<String, String> receiver = new LinkedHashMap<>();
            receiver.put("signal", sig);
            receiver.put("action", act);
            receiver.put("oneShot", String.valueOf(once));
            dialog.dismiss();
            Bridge.query(() -> {
                LibgdxEditor ed = Bridge.editor();
                String err = putBehavior(ed, source, "SignalEmitter", emitter);
                if (err != null) return err;
                return putBehavior(ed, targetName, "SignalReceiver", receiver);
            }, err -> {
                if (err != null) {
                    Ui.toast(c, String.valueOf(err));
                    return;
                }
                Ui.toast(c, Tr.t("ui_signal_connected", "Signal connected"));
                shell.onSelectionChanged();
            });
        }));
        dialog.show();
    }

    private void editSignalDialog(String sel, String type, int index, String signalValue, String option, boolean oneShot) {
        if (sel == null || list == null) return;
        Context c = list.getContext();
        boolean emitter = "SignalEmitter".equals(type);
        LinearLayout box = Ui.column(c);
        box.setPadding(Ui.dp(c, 18), Ui.dp(c, 8), Ui.dp(c, 18), Ui.dp(c, 4));
        box.addView(Ui.text(c, Tr.t("ui_signal_name", "Signal name"), 11, Ui.TEXT_3), Ui.matchWrap());
        EditText signal = Ui.input(c, signalValue, "signal");
        box.addView(signal, Ui.matchWrap());
        final Spinner optionSpinner = emitter
                ? spinner(c, triggerLabels(), indexOf(SIGNAL_TRIGGERS, option))
                : spinner(c, actionLabels(), indexOf(SIGNAL_ACTIONS, option));
        box.addView(labeled(c, emitter ? Tr.t("ui_signal_trigger", "When the source") : Tr.t("ui_signal_action", "Then the target"), optionSpinner), Ui.matchWrap());
        SwitchCompat one = null;
        if (!emitter) {
            one = new SwitchCompat(c);
            one.setText(Tr.t("ui_signal_once", "Once"));
            one.setTextColor(Ui.TEXT_2);
            one.setTextSize(12);
            one.setChecked(oneShot);
            box.addView(one, Ui.matchWrap());
        }
        final SwitchCompat once = one;
        AlertDialog.Builder b = new AlertDialog.Builder(c)
                .setTitle(emitter ? Tr.t("ui_signal_emit", "Emit") : Tr.t("ui_signal_listen", "Listen"))
                .setView(box)
                .setPositiveButton(Tr.t("save", "Save"), null)
                .setNegativeButton(Tr.t("cancel", "Cancel"), null)
                .setNeutralButton(Tr.t("delete", "Delete"), (d, w) -> deleteSignal(sel, type, index));
        AlertDialog dialog = b.create();
        dialog.setOnShowListener(x -> dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(v -> {
            String name = signal.getText().toString().trim();
            if (name.isEmpty()) {
                signal.setError(Tr.t("ui_signal_name", "Signal name"));
                return;
            }
            Map<String, String> params = new LinkedHashMap<>();
            params.put("signal", name);
            if (emitter) params.put("trigger", SIGNAL_TRIGGERS[optionSpinner.getSelectedItemPosition()]);
            else {
                params.put("action", SIGNAL_ACTIONS[optionSpinner.getSelectedItemPosition()]);
                params.put("oneShot", String.valueOf(once != null && once.isChecked()));
            }
            dialog.dismiss();
            Bridge.query(() -> updateBehavior(Bridge.editor(), sel, type, index, params), err -> {
                if (err != null) {
                    Ui.toast(c, String.valueOf(err));
                    return;
                }
                shell.onSelectionChanged();
            });
        }));
        dialog.show();
    }

    private void deleteSignal(String sel, String type, int index) {
        if (sel == null || list == null) return;
        Context c = list.getContext();
        Dialogs.confirm(c, Tr.t("delete", "Delete"), type + " · " + sel, Tr.t("delete", "Delete"),
                () -> Bridge.query(() -> removeBehavior(Bridge.editor(), sel, type, index), err -> {
                    if (err != null) {
                        Ui.toast(c, String.valueOf(err));
                        return;
                    }
                    shell.onSelectionChanged();
                }));
    }

    private Spinner spinner(Context c, String[] labels, int selected) {
        Spinner s = new Spinner(c);
        ArrayAdapter<String> a = new ArrayAdapter<String>(c, android.R.layout.simple_spinner_item, labels);
        a.setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item);
        s.setAdapter(a);
        s.setSelection(Math.max(0, Math.min(selected, labels.length - 1)));
        return s;
    }

    private View labeled(Context c, String label, View field) {
        LinearLayout col = Ui.column(c);
        col.setPadding(0, Ui.dp(c, 6), 0, 0);
        col.addView(Ui.text(c, label, 11, Ui.TEXT_3), Ui.matchWrap());
        col.addView(field, Ui.matchWrap());
        return col;
    }

    private static String[] triggerLabels() {
        return new String[]{Tr.t("ui_signal_on_click", "On click"), Tr.t("ui_signal_on_start", "On start"),
                Tr.t("ui_signal_on_touch", "On touch"), Tr.t("ui_signal_manual", "Manual")};
    }

    private static String[] actionLabels() {
        return new String[]{Tr.t("ui_signal_none", "Only the onSignal event"), Tr.t("ui_signal_click", "Click the element"),
                Tr.t("ui_signal_show", "Show it"), Tr.t("ui_signal_hide", "Hide it"),
                Tr.t("ui_signal_toggle", "Toggle visible"), Tr.t("ui_signal_destroy", "Destroy it")};
    }

    private static String triggerLabel(String v) {
        if ("ON_START".equals(v)) return Tr.t("ui_signal_on_start", "On start");
        if ("ON_TOUCH_START".equals(v)) return Tr.t("ui_signal_on_touch", "On touch");
        if ("MANUAL".equals(v)) return Tr.t("ui_signal_manual", "Manual");
        return Tr.t("ui_signal_on_click", "On click");
    }

    private static String actionLabel(String v) {
        if ("CLICK".equals(v)) return Tr.t("ui_signal_click", "Click the element");
        if ("SHOW".equals(v)) return Tr.t("ui_signal_show", "Show it");
        if ("HIDE".equals(v)) return Tr.t("ui_signal_hide", "Hide it");
        if ("TOGGLE_VISIBLE".equals(v)) return Tr.t("ui_signal_toggle", "Toggle visible");
        if ("DESTROY".equals(v)) return Tr.t("ui_signal_destroy", "Destroy it");
        return Tr.t("ui_signal_none", "Only the onSignal event");
    }

    private static int indexOf(String[] a, String v) {
        for (int i = 0; i < a.length; i++) if (a[i].equals(v)) return i;
        return 0;
    }

    /** Adds or updates one behavior on any element by name. Returns an error message or null. */
    private static String putBehavior(LibgdxEditor ed, String element, String type, Map<String, String> params) {
        if (ed == null) return "Editor not ready";
        Actor a = ed.findActor(element);
        if (!(a instanceof EditorItem)) return Tr.t("ui_signal_behavior_missing", "Element not found");
        PropertySet<String, Object> ps = PropertySet.getPropertySet(a);
        if (ps == null) return Tr.t("ui_signal_behavior_missing", "Element not found");
        String old = ps.getString("behaviors");
        List<BehaviorData.Entry> entries = BehaviorData.parse(old);
        BehaviorData.Entry e = BehaviorData.find(entries, type);
        if (e == null) {
            e = new BehaviorData.Entry(type);
            entries.add(e);
        }
        e.enabled = true;
        for (Map.Entry<String, String> p : params.entrySet()) e.params.put(p.getKey(), p.getValue());
        return writeBehaviors(ed, a, ps, old, entries);
    }

    private static String updateBehavior(LibgdxEditor ed, String element, String type, int index, Map<String, String> params) {
        if (ed == null) return "Editor not ready";
        Actor a = ed.findActor(element);
        if (!(a instanceof EditorItem)) return Tr.t("ui_signal_behavior_missing", "Element not found");
        PropertySet<String, Object> ps = PropertySet.getPropertySet(a);
        if (ps == null) return Tr.t("ui_signal_behavior_missing", "Element not found");
        String old = ps.getString("behaviors");
        List<BehaviorData.Entry> entries = BehaviorData.parse(old);
        BehaviorData.Entry e = index >= 0 && index < entries.size() && type.equals(entries.get(index).type)
                ? entries.get(index) : BehaviorData.find(entries, type);
        if (e == null) return Tr.t("ui_signal_behavior_missing", "Element not found");
        for (Map.Entry<String, String> p : params.entrySet()) e.params.put(p.getKey(), p.getValue());
        return writeBehaviors(ed, a, ps, old, entries);
    }

    private static String removeBehavior(LibgdxEditor ed, String element, String type, int index) {
        if (ed == null) return "Editor not ready";
        Actor a = ed.findActor(element);
        if (!(a instanceof EditorItem)) return Tr.t("ui_signal_behavior_missing", "Element not found");
        PropertySet<String, Object> ps = PropertySet.getPropertySet(a);
        if (ps == null) return Tr.t("ui_signal_behavior_missing", "Element not found");
        String old = ps.getString("behaviors");
        List<BehaviorData.Entry> entries = BehaviorData.parse(old);
        if (index >= 0 && index < entries.size() && type.equals(entries.get(index).type)) entries.remove(index);
        else {
            BehaviorData.Entry e = BehaviorData.find(entries, type);
            if (e == null) return null;
            entries.remove(e);
        }
        return writeBehaviors(ed, a, ps, old, entries);
    }

    private static String writeBehaviors(LibgdxEditor ed, Actor a, PropertySet<String, Object> ps, String old, List<BehaviorData.Entry> entries) {
        String json = BehaviorData.toJson(entries);
        if (json.equals(old == null ? "" : old)) return null;
        ps.put("behaviors", json);
        try {
            ((EditorItem) a).update();
        } catch (RuntimeException ignored) {
        }
        ed.getSaveState();
        EditorAction action = EditorAction.propertiesChanged(ed, a.getName(), "behaviors",
                new String[]{"behaviors", json}, new String[]{"behaviors", old == null ? "" : old});
        if (action != null) action.updateItemProperties();
        return null;
    }

    private View row(Context c, int icon, int color, String title, String sub, boolean hasCode, View.OnClickListener l) {
        TextView dot = Ui.text(c, hasCode ? "●" : "", 12, Ui.SUCCESS);
        dot.setPadding(Ui.dp(c, 6), 0, Ui.dp(c, 6), 0);
        ImageView open = Ui.smallIcon(c, R.drawable.ic_lumina_chevron_right, Ui.TEXT_3, 20);
        open.setScaleX(Ui.isRtl(c) ? -1 : 1);
        LinearLayout r = PanelHost.listRow(c, icon, color, title, sub, dot, open);
        ((TextView) ((LinearLayout) r.getChildAt(1)).getChildAt(0)).setTypeface(Typeface.DEFAULT_BOLD);
        r.setOnClickListener(l);
        return r;
    }

    private void scriptMenu(Context c, View anchor, String name) {
        PopupMenu m = new PopupMenu(c, anchor);
        m.getMenu().add(0, 1, 0, Tr.t("open", "Open"));
        m.getMenu().add(0, 2, 1, Tr.t("delete", "Delete"));
        m.setOnMenuItemClickListener(it -> {
            if (it.getItemId() == 1) VisualScriptingDialog.showFor(name, false, true);
            else Dialogs.confirm(c, Tr.t("delete", "Delete"), name + "\n" + Tr.t("areYouSure", "Are you sure?"), Tr.t("delete", "Delete"),
                    () -> Bridge.gl(() -> {
                        String path = Bridge.editor().getProject().get("scripts") + name;
                        Gdx.files.absolute(path + ".java").delete();
                        Gdx.files.absolute(path + ".visual").delete();
                        Ui.ui(this::refresh);
                    }));
            return true;
        });
        m.show();
    }

    private void addScript(Context c) {
        Dialogs.input(c, Tr.t("addScript", "Add script"), Tr.t("name", "Name"), "Example", v -> {
            String e = Dialogs.checkName(v);
            if (e != null) return e;
            if (v.equals("Body Script")) return Tr.t("notAllowedName", "Not allowed name");
            return null;
        }, name -> Bridge.query(() -> {
            FileHandle path = Gdx.files.absolute(Bridge.editor().getProject().get("scripts") + name + ".java");
            if (path.exists()) return Tr.t("scriptNameConflict", "A script with this name already exists");
            path.writeString("", false);
            return null;
        }, err -> {
            if (err != null) Ui.toast(c, err);
            refresh();
        }));
    }

    static ColorStateList tint(int c) { return ColorStateList.valueOf(c); }
}
