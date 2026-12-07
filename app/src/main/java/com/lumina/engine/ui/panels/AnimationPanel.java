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

import com.badlogic.gdx.scenes.scene2d.Actor;
import com.lumina.engine.Helpers.PropertySet;
import com.lumina.engine.R;
import com.lumina.engine.editor.LibgdxEditor;
import com.lumina.engine.editor.items.Editor3DItem;
import com.lumina.engine.editor.utils.EditorAction;
import com.lumina.engine.runtime.d3.Assets3D;
import com.lumina.engine.runtime.d3.Object3D;
import com.lumina.engine.ui.Bridge;
import com.lumina.engine.ui.EditorShell;
import com.lumina.engine.ui.PanelHost;
import com.lumina.engine.ui.Tr;
import com.lumina.engine.ui.Ui;

import java.util.ArrayList;

/**
 * Godot-style Animation dock for 3D nodes: lists the clips of the selected
 * model, previews them in the editor and writes the chosen clip to the node.
 */
public class AnimationPanel implements PanelHost.Panel {
    private final EditorShell shell;
    private LinearLayout root;
    private LinearLayout list;
    private TextView header;
    private boolean loading;

    public AnimationPanel(EditorShell shell) {
        this.shell = shell;
    }

    @Override public String title() { return Tr.t("ui_animation_dock", "Animation"); }
    @Override public int icon() { return R.drawable.ic_lumina_play; }

    @Override
    public View[] headerActions(Context c) {
        ImageView play = Ui.iconButton(c, R.drawable.ic_lumina_play, Tr.t("ui_play", "Play"), v -> playClip(""));
        ImageView stop = Ui.iconButton(c, R.drawable.ic_lumina_stop, Tr.t("ui_stop", "Stop"), v -> stop());
        return new View[]{play, stop};
    }

    @Override
    public View view(Context c) {
        if (root != null) return root;
        LinearLayout col = Ui.column(c);
        col.setPadding(Ui.dp(c, 6), Ui.dp(c, 4), Ui.dp(c, 6), 0);

        header = Ui.text(c, Tr.t("ui_no_selection", "No selection"), 13, Ui.TEXT_2);
        header.setPadding(Ui.dp(c, 6), Ui.dp(c, 6), Ui.dp(c, 6), Ui.dp(c, 4));
        col.addView(header, Ui.matchWrap());

        LinearLayout tools = Ui.row(c);
        tools.setGravity(Gravity.CENTER_VERTICAL);
        tools.setPadding(Ui.dp(c, 2), 0, Ui.dp(c, 2), Ui.dp(c, 2));
        tools.addView(Ui.button(c, R.drawable.ic_lumina_play, Tr.t("ui_play", "Play"), true, v -> playClip("")), Ui.weight(1));
        tools.addView(Ui.button(c, R.drawable.ic_lumina_stop, Tr.t("ui_stop", "Stop"), false, v -> stop()), Ui.weight(1));
        col.addView(tools, Ui.matchWrap());

        ScrollView scroll = new ScrollView(c);
        list = Ui.column(c);
        list.setPadding(Ui.dp(c, 2), Ui.dp(c, 6), Ui.dp(c, 2), Ui.dp(c, 16));
        scroll.addView(list);
        col.addView(scroll, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1));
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
        if (root == null || loading) return;
        loading = true;
        Bridge.query(this::state, s -> {
            loading = false;
            render(s);
        });
    }

    /** [node name, model path, current clip, ArrayList<String> clips] on the GL thread. */
    private Object[] state() {
        LibgdxEditor ed = Bridge.editor();
        if (ed == null) return null;
        Actor sel = ed.getSelectedActor();
        if (!(sel instanceof Editor3DItem)) return null;
        Editor3DItem item = (Editor3DItem) sel;
        PropertySet<String, Object> ps = item.getPropertySet();
        if (ps == null) return null;
        String model = ps.getString("Model");
        if (model.isEmpty()) model = ps.getString("model");
        String current = ps.getString("Animation");
        if (current.isEmpty()) current = ps.getString("animation");
        ArrayList<String> clips = new ArrayList<>();
        if (!model.isEmpty()) {
            for (String a : Assets3D.animations(model)) clips.add(a);
        }
        if (clips.isEmpty()) {
            String names = item.obj == null ? "" : item.obj.getAnimationNames();
            if (!names.isEmpty()) for (String a : names.split("\\|")) if (!a.trim().isEmpty()) clips.add(a.trim());
        }
        return new Object[]{ps.getString("name"), model, current, clips};
    }

    @SuppressWarnings("unchecked")
    private void render(Object[] s) {
        if (list == null) return;
        list.removeAllViews();
        if (s == null) {
            header.setText(Tr.t("ui_animation_no_3d", "Select a 3D node to edit its animations."));
            list.addView(note(Tr.t("ui_animation_select_3d", "The Animation panel works with 3D model nodes."), Ui.TEXT_3));
            return;
        }
        String name = (String) s[0], model = (String) s[1], current = (String) s[2];
        ArrayList<String> clips = (ArrayList<String>) s[3];
        header.setText(name + (model.isEmpty() ? "" : " · " + shortName(model)));
        if (model.isEmpty()) {
            list.addView(note(Tr.t("ui_animation_no_model", "This node has no model. Pick one in the Inspector."), Ui.TEXT_3));
            return;
        }
        if (clips.isEmpty()) {
            list.addView(note(Tr.t("ui_animation_none", "This model has no animations."), Ui.TEXT_3));
            return;
        }
        for (String clip : clips) list.addView(row(clip, clip.equals(current)));
    }

    private View row(String clip, boolean current) {
        Context c = list.getContext();
        LinearLayout row = Ui.row(c);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(Ui.dp(c, 8), Ui.dp(c, 7), Ui.dp(c, 6), Ui.dp(c, 7));
        row.setBackground(Ui.ripple(0, Ui.dp(c, 8)));
        row.addView(Ui.smallIcon(c, current ? R.drawable.ic_lumina_play : R.drawable.ic_lumina_animation,
                current ? Ui.SUCCESS : Ui.TEXT_3, 16), new LinearLayout.LayoutParams(Ui.dp(c, 24), Ui.dp(c, 24)));
        TextView t = Ui.text(c, clip, 14, current ? Ui.SUCCESS : Ui.TEXT);
        if (current) t.setTypeface(Typeface.DEFAULT_BOLD);
        t.setPadding(Ui.dp(c, 8), 0, 0, 0);
        t.setMaxLines(1);
        row.addView(t, Ui.weight(1));
        row.setOnClickListener(v -> playClip(clip));
        return row;
    }

    private void playClip(String clip) {
        if (clip == null || clip.isEmpty()) {
            // no clip given: play the first one
            Bridge.query(this::state, s -> {
                if (s == null) return;
                @SuppressWarnings("unchecked") ArrayList<String> clips = (ArrayList<String>) s[3];
                if (!clips.isEmpty()) apply(clips.get(0));
            });
            return;
        }
        apply(clip);
    }

    private void apply(String clip) {
        Bridge.gl(() -> {
            LibgdxEditor ed = Bridge.editor();
            if (ed == null) return;
            Actor sel = ed.getSelectedActor();
            if (!(sel instanceof Editor3DItem)) return;
            Editor3DItem item = (Editor3DItem) sel;
            PropertySet<String, Object> ps = item.getPropertySet();
            if (ps == null) return;
            String old = ps.getString("Animation");
            ps.put("Animation", clip);
            EditorAction.propertiesChanged(ed, ps.getString("name"), "Animation", new String[]{"Animation", clip}, new String[]{"Animation", old});
            Object3D obj = item.obj;
            if (obj != null) obj.playAnimation(clip, true, 1f);
            if (ed.get3D() != null) ed.get3D().world.editorAnimate = true;
        });
        refresh();
    }

    private void stop() {
        Bridge.gl(() -> {
            LibgdxEditor ed = Bridge.editor();
            if (ed == null) return;
            Actor sel = ed.getSelectedActor();
            if (!(sel instanceof Editor3DItem)) return;
            Object3D obj = ((Editor3DItem) sel).obj;
            if (obj != null) obj.stopAnimation();
        });
    }

    private static String shortName(String path) {
        int i = path == null ? -1 : path.lastIndexOf('/');
        return i < 0 ? String.valueOf(path) : path.substring(i + 1);
    }

    private View note(String text, int color) {
        TextView t = Ui.text(list.getContext(), text, 12.5f, color);
        t.setPadding(Ui.dp(list.getContext(), 6), Ui.dp(list.getContext(), 10), Ui.dp(list.getContext(), 6), Ui.dp(list.getContext(), 10));
        return t;
    }
}
