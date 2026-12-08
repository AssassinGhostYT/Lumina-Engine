package com.lumina.engine.ui.panels;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.Typeface;
import android.text.InputType;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import androidx.appcompat.app.AlertDialog;
import androidx.appcompat.widget.SwitchCompat;

import com.badlogic.gdx.scenes.scene2d.Actor;
import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.lumina.engine.Helpers.FileUtil;
import com.lumina.engine.Helpers.PropertySet;
import com.lumina.engine.R;
import com.lumina.engine.behaviors.BehaviorData;
import com.lumina.engine.editor.LibgdxEditor;
import com.lumina.engine.editor.items.EditorItem;
import com.lumina.engine.editor.ui.sub.PropertyEditing;
import com.lumina.engine.ui.Bridge;
import com.lumina.engine.ui.EditorShell;
import com.lumina.engine.ui.FilePickerDialog;
import com.lumina.engine.ui.PanelHost;
import com.lumina.engine.ui.Tr;
import com.lumina.engine.ui.Ui;

import java.io.File;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;

/**
 * Godot-style AnimationPlayer timeline: edits anims/player/*.json clips (position, rotation,
 * scale and opacity keyframes), shows each track as a horizontal keyframe strip and attaches
 * the runtime TimelinePlayer behavior to the selected element.
 */
public class TimelinePanel implements PanelHost.Panel {
    private static final String[] TRACKS = {"x", "y", "rotation", "scaleX", "scaleY", "alpha"};
    private static final Gson GSON = new GsonBuilder().disableHtmlEscaping().setPrettyPrinting().create();

    private final EditorShell shell;
    private LinearLayout root, trackList;
    private TextView header, status;
    private EditText lengthInput;
    private SwitchCompat loopSwitch;
    private String projectPath = "";
    private String selectedName = "";
    private File timelineFile;
    private Timeline timeline;
    private boolean binding;

    public TimelinePanel(EditorShell shell) {
        this.shell = shell;
    }

    @Override public String title() { return Tr.t("ui_timeline", "Timeline"); }
    @Override public int icon() { return R.drawable.ic_lumina_animation; }

    @Override
    public View[] headerActions(Context c) {
        return new View[]{
                Ui.iconButton(c, R.drawable.ic_lumina_add, Tr.t("ui_timeline_new", "New timeline"), v -> newTimeline()),
                Ui.iconButton(c, R.drawable.ic_lumina_save, Tr.t("save", "Save"), v -> saveTimeline(true))
        };
    }

    @Override
    public View view(Context c) {
        if (root != null) return root;
        LinearLayout col = Ui.column(c);
        col.setPadding(Ui.dp(c, 6), Ui.dp(c, 4), Ui.dp(c, 6), 0);

        header = Ui.text(c, Tr.t("ui_timeline_no_clip", "No timeline open"), 13, Ui.TEXT_2);
        header.setPadding(Ui.dp(c, 6), Ui.dp(c, 6), Ui.dp(c, 6), Ui.dp(c, 4));
        col.addView(header, Ui.matchWrap());

        LinearLayout tools = Ui.row(c);
        tools.setGravity(Gravity.CENTER_VERTICAL);
        tools.setPadding(Ui.dp(c, 2), 0, Ui.dp(c, 2), Ui.dp(c, 4));
        tools.addView(Ui.button(c, R.drawable.ic_lumina_add, Tr.t("ui_timeline_new", "New timeline"), true, v -> newTimeline()), Ui.weight(1));
        tools.addView(Ui.button(c, R.drawable.ic_lumina_folder_open, Tr.t("open", "Open"), false, v -> openTimeline()), Ui.weight(1));
        tools.addView(Ui.button(c, R.drawable.ic_lumina_save, Tr.t("save", "Save"), false, v -> saveTimeline(true)), Ui.weight(1));
        col.addView(tools, Ui.matchWrap());

        LinearLayout actions = Ui.row(c);
        actions.setPadding(Ui.dp(c, 2), 0, Ui.dp(c, 2), Ui.dp(c, 4));
        actions.addView(Ui.button(c, R.drawable.ic_lumina_animation, Tr.t("ui_timeline_attach", "Attach to selected"), false, v -> attachToSelected()), Ui.weight(1));
        actions.addView(Ui.button(c, R.drawable.ic_lumina_add, Tr.t("ui_timeline_capture", "Key pose"), false, v -> keyPose()), Ui.weight(1));
        col.addView(actions, Ui.matchWrap());

        LinearLayout settings = Ui.row(c);
        settings.setGravity(Gravity.CENTER_VERTICAL);
        settings.setPadding(Ui.dp(c, 4), Ui.dp(c, 2), Ui.dp(c, 4), Ui.dp(c, 4));
        TextView lengthLabel = Ui.text(c, Tr.t("ui_timeline_length", "Length (s)"), 11, Ui.TEXT_3);
        settings.addView(lengthLabel, Ui.matchWrap());
        lengthInput = Ui.input(c, "2", "2");
        lengthInput.setInputType(InputType.TYPE_CLASS_NUMBER | InputType.TYPE_NUMBER_FLAG_DECIMAL);
        settings.addView(lengthInput, Ui.margins(new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f), c, 6, 0, 6, 0));
        loopSwitch = new SwitchCompat(c);
        loopSwitch.setText(Tr.t("ui_timeline_loop", "Loop"));
        loopSwitch.setTextColor(Ui.TEXT_2);
        loopSwitch.setTextSize(12);
        loopSwitch.setOnCheckedChangeListener((b, on) -> { if (!binding && timeline != null) timeline.loop = on; });
        settings.addView(loopSwitch, Ui.matchWrap());
        col.addView(settings, Ui.matchWrap());

        LinearLayout trackHead = Ui.row(c);
        trackHead.setGravity(Gravity.CENTER_VERTICAL);
        trackHead.setPadding(Ui.dp(c, 6), Ui.dp(c, 4), Ui.dp(c, 2), Ui.dp(c, 2));
        TextView tracksLabel = Ui.text(c, Tr.t("ui_timeline_tracks", "Tracks"), 11, Ui.TEXT_3);
        tracksLabel.setTypeface(Typeface.DEFAULT_BOLD);
        trackHead.addView(tracksLabel, Ui.weight(1));
        trackHead.addView(Ui.button(c, R.drawable.ic_lumina_add, Tr.t("ui_timeline_add_track", "Add track"), false, v -> addTrack()), Ui.matchWrap());
        col.addView(trackHead, Ui.matchWrap());

        ScrollView scroll = new ScrollView(c);
        trackList = Ui.column(c);
        trackList.setPadding(Ui.dp(c, 2), Ui.dp(c, 2), Ui.dp(c, 2), Ui.dp(c, 16));
        scroll.addView(trackList);
        col.addView(scroll, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1));

        status = Ui.text(c, "", 11, Ui.TEXT_3);
        status.setPadding(Ui.dp(c, 6), Ui.dp(c, 4), Ui.dp(c, 6), Ui.dp(c, 6));
        col.addView(status, Ui.matchWrap());
        root = col;
        return root;
    }

    @Override public void onShown() { refresh(); }

    public void onSelectionChanged() {
        if (shell.isPanelShowing(this)) refresh();
    }

    public void onEditorChanged() {
        if (shell.isPanelShowing(this)) refresh();
    }

    private void refresh() {
        if (root == null) return;
        Bridge.query(() -> {
            LibgdxEditor ed = Bridge.editor();
            if (ed == null || ed.getProject() == null) return new Object[]{"", ""};
            Actor sel = ed.getSelectedActor();
            String name = "";
            if (sel != null) {
                PropertySet<String, Object> ps = PropertySet.getPropertySet(sel);
                if (ps != null) name = ps.getString("name");
            }
            return new Object[]{ed.getProject().getPath(), name == null ? "" : name};
        }, s -> {
            if (s == null) return;
            projectPath = (String) s[0];
            selectedName = (String) s[1];
            updateHeader();
            if (timelineFile != null && !timelineFile.exists()) {
                timelineFile = null;
                timeline = null;
                render();
            }
        });
    }

    private void updateHeader() {
        if (header == null) return;
        String clip = timelineFile == null ? Tr.t("ui_timeline_no_clip", "No timeline open") : relativeName(timelineFile);
        header.setText(clip + "\n" + (selectedName.isEmpty()
                ? Tr.t("ui_timeline_select", "Select an element to attach it")
                : Tr.t("ui_timeline_selected", "Element") + ": " + selectedName));
    }

    private boolean ready() {
        if (root == null || projectPath == null || projectPath.isEmpty()) {
            if (root != null) Ui.toast(root.getContext(), Tr.t("ui_timeline_no_project", "Open a project first"));
            return false;
        }
        return true;
    }

    private void newTimeline() {
        if (!ready()) return;
        Context c = root.getContext();
        LinearLayout box = Ui.column(c);
        box.setPadding(Ui.dp(c, 18), Ui.dp(c, 8), Ui.dp(c, 18), Ui.dp(c, 4));
        box.addView(Ui.text(c, Tr.t("ui_timeline_name", "Name"), 12, Ui.TEXT_2), Ui.matchWrap());
        EditText name = Ui.input(c, "player/timeline", "player/timeline");
        box.addView(name, Ui.matchWrap());
        box.addView(Ui.text(c, Tr.t("ui_timeline_name_hint", "Saved inside anims/ (for example player/hero_intro)."), 11, Ui.TEXT_3), Ui.matchWrap());
        AlertDialog dialog = new AlertDialog.Builder(c)
                .setTitle(Tr.t("ui_timeline_new", "New timeline"))
                .setView(box)
                .setPositiveButton(Tr.t("create", "Create"), null)
                .setNegativeButton(Tr.t("cancel", "Cancel"), null)
                .create();
        dialog.setOnShowListener(x -> dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(v -> {
            String rel = cleanName(name.getText().toString());
            if (rel.isEmpty()) {
                name.setError(Tr.t("ui_timeline_bad_name", "Use a name inside anims/"));
                return;
            }
            File target = new File(new File(projectPath, "anims"), rel + ".json");
            if (target.exists()) {
                Ui.toast(c, Tr.t("ui_timeline_exists", "That timeline already exists"));
                return;
            }
            dialog.dismiss();
            Timeline t = new Timeline();
            t.length = 2f;
            t.tracks.put("x", new ArrayList<Key>());
            t.tracks.put("y", new ArrayList<Key>());
            t.tracks.put("rotation", new ArrayList<Key>());
            t.tracks.put("alpha", new ArrayList<Key>());
            timelineFile = target;
            timeline = t;
            render();
            saveTimeline(false);
        }));
        dialog.show();
    }

    private void openTimeline() {
        if (!ready()) return;
        FilePickerDialog.show(root.getContext(), Tr.t("ui_timeline_open", "Open timeline"),
                new File(projectPath, "anims").getAbsolutePath(), new String[]{"json"}, false,
                (file, rel) -> loadTimeline(file));
    }

    private void loadTimeline(File file) {
        try {
            String raw = FileUtil.readFile(file.getAbsolutePath());
            JsonObject rootObj = JsonParser.parseString(raw).getAsJsonObject();
            if (!rootObj.has("tracks") || !rootObj.get("tracks").isJsonObject())
                throw new IllegalArgumentException("not a timeline");
            Timeline t = Timeline.from(rootObj);
            timelineFile = file;
            timeline = t;
            render();
            status.setText(Tr.t("ui_timeline_opened", "Opened") + " " + relativeName(file));
        } catch (RuntimeException ex) {
            Ui.toast(root.getContext(), Tr.t("ui_timeline_bad", "This JSON is not a Timeline clip"));
        }
    }

    private void saveTimeline(boolean notify) {
        if (timeline == null || timelineFile == null) {
            if (notify && root != null) Ui.toast(root.getContext(), Tr.t("ui_timeline_no_clip", "No timeline open"));
            return;
        }
        syncSettings();
        try {
            timelineFile.getParentFile().mkdirs();
            FileUtil.writeFile(timelineFile.getAbsolutePath(), GSON.toJson(timeline.toJson()));
            if (notify && root != null) {
                status.setText(Tr.t("ui_timeline_saved", "Saved") + " " + relativeName(timelineFile));
                Ui.toast(root.getContext(), Tr.t("ui_timeline_saved", "Saved"));
            }
        } catch (RuntimeException ex) {
            if (root != null) Ui.toast(root.getContext(), Tr.t("ui_timeline_save_error", "Could not save the timeline"));
        }
    }

    private void syncSettings() {
        if (timeline == null) return;
        float len = 1f;
        if (lengthInput != null) {
            try {
                len = Float.parseFloat(lengthInput.getText().toString().trim().replace(',', '.'));
            } catch (NumberFormatException ignored) {
            }
        }
        timeline.length = Math.max(0.01f, len);
        if (loopSwitch != null) timeline.loop = loopSwitch.isChecked();
    }

    private void render() {
        if (root == null) return;
        updateHeader();
        binding = true;
        if (lengthInput != null) lengthInput.setText(timeline == null ? "2" : fmt(timeline.length));
        if (loopSwitch != null) loopSwitch.setChecked(timeline != null && timeline.loop);
        binding = false;
        if (trackList == null) return;
        trackList.removeAllViews();
        if (timeline == null) {
            trackList.addView(note(Tr.t("ui_timeline_hint", "Create or open a timeline to add keyframes."), Ui.TEXT_3));
            return;
        }
        if (timeline.tracks.isEmpty()) {
            trackList.addView(note(Tr.t("ui_timeline_no_tracks", "No tracks yet. Tap Add track."), Ui.TEXT_3));
            return;
        }
        for (java.util.Map.Entry<String, ArrayList<Key>> e : timeline.tracks.entrySet())
            trackList.addView(trackRow(e.getKey(), e.getValue()));
        status.setText(relativeName(timelineFile));
    }

    private View trackRow(String name, ArrayList<Key> keys) {
        Context c = trackList.getContext();
        LinearLayout card = Ui.column(c);
        card.setBackground(Ui.rounded(Ui.SURFACE_2, Ui.dp(c, 9), Ui.BORDER, 1));
        card.setPadding(Ui.dp(c, 8), Ui.dp(c, 5), Ui.dp(c, 4), Ui.dp(c, 5));
        card.setLayoutParams(Ui.margins(Ui.matchWrap(), c, 0, 3, 0, 3));

        LinearLayout head = Ui.row(c);
        head.setGravity(Gravity.CENTER_VERTICAL);
        TextView label = Ui.text(c, name, 13, Ui.TEXT);
        label.setTypeface(Typeface.DEFAULT_BOLD);
        head.addView(label, Ui.weight(1));
        head.addView(Ui.text(c, keys.size() + " " + Tr.t("ui_timeline_keys", "keys"), 11, Ui.TEXT_3), Ui.matchWrap());
        head.addView(Ui.iconButton(c, R.drawable.ic_lumina_delete, Tr.t("ui_timeline_delete_track", "Delete track"), v -> deleteTrack(name)), Ui.matchWrap());
        card.addView(head, Ui.matchWrap());

        TrackView strip = new TrackView(c, keys);
        strip.setListener(new TrackView.Listener() {
            @Override public void onKey(int index) { editKey(name, index, 0); }
            @Override public void onEmpty(float time) { addKey(name, time); }
        });
        card.addView(strip, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, Ui.dp(c, 34)));
        return card;
    }

    private void addTrack() {
        if (timeline == null) {
            if (root != null) Ui.toast(root.getContext(), Tr.t("ui_timeline_no_clip", "No timeline open"));
            return;
        }
        ArrayList<String> available = new ArrayList<>();
        for (String t : TRACKS) if (!timeline.tracks.containsKey(t)) available.add(t);
        if (available.isEmpty()) {
            Ui.toast(root.getContext(), Tr.t("ui_timeline_all_tracks", "All tracks are already present"));
            return;
        }
        new AlertDialog.Builder(root.getContext())
                .setTitle(Tr.t("ui_timeline_add_track", "Add track"))
                .setItems(available.toArray(new String[0]), (d, w) -> {
                    timeline.tracks.put(available.get(w), new ArrayList<Key>());
                    saveTimeline(false);
                    render();
                })
                .setNegativeButton(Tr.t("cancel", "Cancel"), null)
                .show();
    }

    private void deleteTrack(String name) {
        if (timeline == null) return;
        new AlertDialog.Builder(root.getContext())
                .setTitle(Tr.t("ui_timeline_delete_track", "Delete track"))
                .setMessage(Tr.t("ui_timeline_delete_track_msg", "Remove this track and all its keys?"))
                .setPositiveButton(Tr.t("delete", "Delete"), (d, w) -> {
                    timeline.tracks.remove(name);
                    saveTimeline(false);
                    render();
                })
                .setNegativeButton(Tr.t("cancel", "Cancel"), null)
                .show();
    }

    private void addKey(String track, float time) {
        if (timeline == null) return;
        Bridge.query(() -> currentValues(), v -> {
            if (timeline == null) return;
            int index = indexOf(TRACKS, track);
            float value = index >= 0 && v != null && index < v.length ? v[index] : 0f;
            editKey(track, -1, time, value);
        });
    }

    private void editKey(String track, int index, float time) {
        Bridge.query(() -> currentValues(), v -> {
            int i = indexOf(TRACKS, track);
            float value = i >= 0 && v != null && i < v.length ? v[i] : 0f;
            if (timeline != null) {
                ArrayList<Key> keys = timeline.tracks.get(track);
                if (keys != null && index >= 0 && index < keys.size()) value = keys.get(index).v;
            }
            editKey(track, index, time, value);
        });
    }

    private void editKey(String track, int index, float time, float value) {
        if (timeline == null || root == null) return;
        Context c = root.getContext();
        ArrayList<Key> keys = timeline.tracks.get(track);
        if (keys == null) return;
        Key key = index >= 0 && index < keys.size() ? keys.get(index) : null;
        LinearLayout box = Ui.column(c);
        box.setPadding(Ui.dp(c, 18), Ui.dp(c, 8), Ui.dp(c, 18), Ui.dp(c, 4));
        box.addView(Ui.text(c, track, 13, Ui.TEXT), Ui.matchWrap());
        LinearLayout nums = Ui.row(c);
        EditText t = number(c, fmt(key == null ? time : key.t));
        EditText v = number(c, fmt(key == null ? value : key.v));
        nums.addView(labeled(c, Tr.t("ui_timeline_key_time", "Time (s)"), t), Ui.weight(1));
        nums.addView(labeled(c, Tr.t("ui_timeline_key_value", "Value"), v), Ui.weight(1));
        box.addView(nums, Ui.matchWrap());
        AlertDialog.Builder b = new AlertDialog.Builder(c)
                .setTitle(Tr.t("ui_timeline_edit_key", "Keyframe"))
                .setView(box)
                .setPositiveButton(Tr.t("save", "Save"), null)
                .setNegativeButton(Tr.t("cancel", "Cancel"), null);
        if (key != null) b.setNeutralButton(Tr.t("delete", "Delete"), (d, w) -> {
            keys.remove(key);
            saveTimeline(false);
            render();
        });
        AlertDialog dialog = b.create();
        dialog.setOnShowListener(x -> dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(btn -> {
            try {
                float kt = Math.max(0f, Float.parseFloat(t.getText().toString().trim().replace(',', '.')));
                float kv = Float.parseFloat(v.getText().toString().trim().replace(',', '.'));
                Key k = key == null ? new Key() : key;
                k.t = kt;
                k.v = kv;
                if (key == null) keys.add(k);
                java.util.Collections.sort(keys, (a, z) -> Float.compare(a.t, z.t));
                timeline.length = Math.max(timeline.length, kt);
                dialog.dismiss();
                saveTimeline(false);
                render();
            } catch (NumberFormatException ex) {
                Ui.toast(c, Tr.t("ui_timeline_bad_number", "Enter valid numbers"));
            }
        }));
        dialog.show();
    }

    private void keyPose() {
        if (timeline == null) {
            if (root != null) Ui.toast(root.getContext(), Tr.t("ui_timeline_no_clip", "No timeline open"));
            return;
        }
        Bridge.query(() -> currentValues(), values -> {
            if (timeline == null || values == null) return;
            Context c = root.getContext();
            LinearLayout box = Ui.column(c);
            box.setPadding(Ui.dp(c, 18), Ui.dp(c, 8), Ui.dp(c, 18), Ui.dp(c, 4));
            EditText time = number(c, "0");
            box.addView(labeled(c, Tr.t("ui_timeline_capture_time", "Time (s)"), time), Ui.matchWrap());
            box.addView(Ui.text(c, Tr.t("ui_timeline_capture_hint", "Adds a keyframe to every existing track using the selected element."), 11, Ui.TEXT_3), Ui.matchWrap());
            AlertDialog dialog = new AlertDialog.Builder(c)
                    .setTitle(Tr.t("ui_timeline_capture", "Key pose"))
                    .setView(box)
                    .setPositiveButton(Tr.t("ui_timeline_capture", "Key pose"), null)
                    .setNegativeButton(Tr.t("cancel", "Cancel"), null)
                    .create();
            dialog.setOnShowListener(x -> dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(v -> {
                float at;
                try {
                    at = Math.max(0f, Float.parseFloat(time.getText().toString().trim().replace(',', '.')));
                } catch (NumberFormatException ex) {
                    Ui.toast(c, Tr.t("ui_timeline_bad_number", "Enter valid numbers"));
                    return;
                }
                for (java.util.Map.Entry<String, ArrayList<Key>> e : timeline.tracks.entrySet()) {
                    int index = indexOf(TRACKS, e.getKey());
                    if (index < 0 || index >= values.length) continue;
                    ArrayList<Key> keys = e.getValue();
                    Key found = null;
                    for (Key k : keys) if (Math.abs(k.t - at) < 0.0001f) found = k;
                    if (found == null) { found = new Key(); found.t = at; keys.add(found); }
                    found.v = values[index];
                    java.util.Collections.sort(keys, (a, z) -> Float.compare(a.t, z.t));
                }
                timeline.length = Math.max(timeline.length, at);
                dialog.dismiss();
                saveTimeline(false);
                render();
            }));
            dialog.show();
        });
    }

    /** Current transform of the selected element as timeline values: x, y, rotation, scaleX, scaleY, alpha. */
    private float[] currentValues() {
        try {
            LibgdxEditor ed = Bridge.editor();
            Actor sel = ed == null ? null : ed.getSelectedActor();
            if (sel == null) return new float[]{0, 0, 0, 1, 1, 1};
            PropertySet<String, Object> ps = PropertySet.getPropertySet(sel);
            float x = ps == null ? sel.getX() : ps.getFloat("x");
            float y = ps == null ? sel.getY() : ps.getFloat("y");
            float r = ps == null ? sel.getRotation() : ps.getFloat("rotation");
            return new float[]{x + sel.getWidth() * 0.5f, y + sel.getHeight() * 0.5f, r,
                    sel.getScaleX(), sel.getScaleY(), sel.getColor().a};
        } catch (RuntimeException ex) {
            return new float[]{0, 0, 0, 1, 1, 1};
        }
    }

    private void attachToSelected() {
        if (timeline == null || timelineFile == null) {
            if (root != null) Ui.toast(root.getContext(), Tr.t("ui_timeline_no_clip", "No timeline open"));
            return;
        }
        syncSettings();
        final String clip = relativeName(timelineFile);
        final String loop = String.valueOf(timeline.loop);
        Bridge.query(() -> {
            LibgdxEditor ed = Bridge.editor();
            Actor sel = ed == null ? null : ed.getSelectedActor();
            if (sel == null) return Tr.t("ui_timeline_select_first", "Select an element first");
            PropertySet<String, Object> ps = PropertySet.getPropertySet(sel);
            if (ps == null) return Tr.t("ui_timeline_select_first", "Select an element first");
            List<BehaviorData.Entry> entries = BehaviorData.parse(ps.getString("behaviors"));
            BehaviorData.Entry e = BehaviorData.find(entries, "TimelinePlayer");
            if (e == null) {
                e = new BehaviorData.Entry("TimelinePlayer");
                entries.add(e);
            }
            e.enabled = true;
            e.params.put("clip", clip);
            e.params.put("loop", loop);
            e.params.put("playOnStart", "true");
            return PropertyEditing.applyString(Bridge.app(), "behaviors", BehaviorData.toJson(entries));
        }, err -> {
            if (err != null) {
                if (root != null) Ui.toast(root.getContext(), String.valueOf(err));
                return;
            }
            if (root != null) Ui.toast(root.getContext(), Tr.t("ui_timeline_attached", "TimelinePlayer attached"));
            shell.onSelectionChanged();
        });
    }

    private String relativeName(File f) {
        if (f == null) return "";
        String base = new File(projectPath, "anims").getAbsolutePath();
        String p = f.getAbsolutePath().replace('\\', '/');
        String b = base.replace('\\', '/');
        if (p.startsWith(b + "/")) p = p.substring(b.length() + 1);
        if (p.toLowerCase(Locale.ROOT).endsWith(".json")) p = p.substring(0, p.length() - 5);
        return p;
    }

    private static String cleanName(String raw) {
        if (raw == null) return "";
        String s = raw.trim().replace('\\', '/');
        while (s.startsWith("/")) s = s.substring(1);
        if (s.toLowerCase(Locale.ROOT).endsWith(".json")) s = s.substring(0, s.length() - 5);
        if (s.isEmpty() || s.contains("..") || s.matches(".*[^A-Za-z0-9_/\\- ].*")) return "";
        return s;
    }

    private static int indexOf(String[] a, String v) {
        for (int i = 0; i < a.length; i++) if (a[i].equals(v)) return i;
        return -1;
    }

    private static String fmt(float v) {
        return v == (long) v ? String.valueOf((long) v) : String.valueOf(v);
    }

    private View note(String text, int color) {
        TextView t = Ui.text(trackList.getContext(), text, 12.5f, color);
        t.setPadding(Ui.dp(trackList.getContext(), 8), Ui.dp(trackList.getContext(), 8), Ui.dp(trackList.getContext(), 8), Ui.dp(trackList.getContext(), 8));
        return t;
    }

    private EditText number(Context c, String value) {
        EditText e = Ui.input(c, value, "0");
        e.setInputType(InputType.TYPE_CLASS_NUMBER | InputType.TYPE_NUMBER_FLAG_DECIMAL | InputType.TYPE_NUMBER_FLAG_SIGNED);
        return e;
    }

    private View labeled(Context c, String label, EditText field) {
        LinearLayout col = Ui.column(c);
        col.addView(Ui.text(c, label, 11, Ui.TEXT_3), Ui.matchWrap());
        col.addView(field, Ui.matchWrap());
        return col;
    }

    private static final class Key {
        float t, v;
    }

    private static final class Timeline {
        float length = 2f;
        boolean loop;
        final LinkedHashMap<String, ArrayList<Key>> tracks = new LinkedHashMap<>();

        JsonObject toJson() {
            JsonObject o = new JsonObject();
            o.addProperty("length", length);
            o.addProperty("loop", loop);
            JsonObject ts = new JsonObject();
            for (java.util.Map.Entry<String, ArrayList<Key>> e : tracks.entrySet()) {
                JsonArray a = new JsonArray();
                for (Key k : e.getValue()) {
                    JsonObject ko = new JsonObject();
                    ko.addProperty("t", k.t);
                    ko.addProperty("v", k.v);
                    a.add(ko);
                }
                ts.add(e.getKey(), a);
            }
            o.add("tracks", ts);
            return o;
        }

        static Timeline from(JsonObject o) {
            Timeline t = new Timeline();
            try { t.length = Math.max(0.01f, o.get("length").getAsFloat()); } catch (RuntimeException ignored) { }
            try { t.loop = o.get("loop").getAsBoolean(); } catch (RuntimeException ignored) { }
            JsonObject ts = o.getAsJsonObject("tracks");
            for (java.util.Map.Entry<String, JsonElement> e : ts.entrySet()) {
                if (!e.getValue().isJsonArray()) continue;
                ArrayList<Key> keys = new ArrayList<>();
                for (JsonElement je : e.getValue().getAsJsonArray()) {
                    if (!je.isJsonObject()) continue;
                    JsonObject ko = je.getAsJsonObject();
                    Key k = new Key();
                    try { k.t = ko.get("t").getAsFloat(); } catch (RuntimeException ex) { continue; }
                    try { k.v = ko.get("v").getAsFloat(); } catch (RuntimeException ex) { k.v = 0; }
                    keys.add(k);
                }
                java.util.Collections.sort(keys, (a, z) -> Float.compare(a.t, z.t));
                for (Key k : keys) t.length = Math.max(t.length, k.t);
                t.tracks.put(e.getKey(), keys);
            }
            return t;
        }
    }

    /** Horizontal strip: a line per track with a diamond at every keyframe. Tap a diamond to edit it, tap the line to add one. */
    private final class TrackView extends View {
        interface Listener {
            void onKey(int index);
            void onEmpty(float time);
        }

        private final ArrayList<Key> keys;
        private final Paint line = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint tick = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint keyPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Path diamond = new Path();
        private Listener listener;
        private float downX, downY;
        private boolean moved;

        TrackView(Context c, ArrayList<Key> keys) {
            super(c);
            this.keys = keys;
            line.setColor(Ui.BORDER);
            line.setStrokeWidth(Math.max(1, Ui.dp(c, 1)));
            tick.setColor(0x33FFFFFF);
            tick.setStrokeWidth(1);
            keyPaint.setColor(Ui.ACCENT);
            setClickable(true);
        }

        void setListener(Listener l) { listener = l; }

        @Override protected void onDraw(Canvas canvas) {
            super.onDraw(canvas);
            float pad = Ui.dp(getContext(), 11);
            float w = getWidth() - pad * 2;
            float cy = getHeight() * 0.5f;
            if (w <= 0) return;
            float len = timeline == null ? 1f : Math.max(0.01f, timeline.length);
            canvas.drawLine(pad, cy, pad + w, cy, line);
            for (int i = 0; i <= 4; i++) {
                float x = pad + w * i / 4f;
                canvas.drawLine(x, cy - Ui.dp(getContext(), 5), x, cy + Ui.dp(getContext(), 5), tick);
            }
            float s = Ui.dp(getContext(), 5);
            for (Key k : keys) {
                float x = pad + w * Math.max(0f, Math.min(1f, k.t / len));
                diamond.reset();
                diamond.moveTo(x, cy - s);
                diamond.lineTo(x + s, cy);
                diamond.lineTo(x, cy + s);
                diamond.lineTo(x - s, cy);
                diamond.close();
                canvas.drawPath(diamond, keyPaint);
            }
        }

        @Override public boolean onTouchEvent(MotionEvent e) {
            switch (e.getActionMasked()) {
                case MotionEvent.ACTION_DOWN:
                    downX = e.getX();
                    downY = e.getY();
                    moved = false;
                    return true;
                case MotionEvent.ACTION_MOVE:
                    if (Math.abs(e.getX() - downX) > Ui.dp(getContext(), 8) || Math.abs(e.getY() - downY) > Ui.dp(getContext(), 8))
                        moved = true;
                    return true;
                case MotionEvent.ACTION_UP:
                    if (moved) return false;
                    performClick();
                    float pad = Ui.dp(getContext(), 11);
                    float w = getWidth() - pad * 2;
                    if (w <= 0) return true;
                    float len = timeline == null ? 1f : Math.max(0.01f, timeline.length);
                    int best = -1;
                    float bestD = Ui.dp(getContext(), 17);
                    for (int i = 0; i < keys.size(); i++) {
                        float x = pad + w * Math.max(0f, Math.min(1f, keys.get(i).t / len));
                        float d = Math.abs(e.getX() - x);
                        if (d < bestD) { bestD = d; best = i; }
                    }
                    if (listener != null) {
                        if (best >= 0) listener.onKey(best);
                        else listener.onEmpty(Math.max(0f, Math.min(len, (e.getX() - pad) / w * len)));
                    }
                    return true;
            }
            return super.onTouchEvent(e);
        }
    }
}
