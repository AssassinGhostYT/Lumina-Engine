package com.lumina.engine.ui;

import android.content.Context;
import android.graphics.Typeface;
import android.text.Editable;
import android.text.SpannableStringBuilder;
import android.text.TextWatcher;
import android.text.style.ForegroundColorSpan;
import android.view.Gravity;
import android.view.View;
import android.widget.EditText;
import android.widget.HorizontalScrollView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import com.lumina.engine.runtime.CrashLog;

import java.io.BufferedReader;
import java.io.File;
import java.io.FileInputStream;
import java.io.InputStreamReader;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Locale;

/**
 * Bottom "Logcat" console: streams this app's own logs (game tests included) and the latest crash reports.
 * Like the IDE's build console, it has level filters, a search box, copy of the visible lines and a fullscreen
 * toggle. Android does not allow a normal app to read the logs of another installed package, so an exported APK
 * shows its errors through its own crash dialog, not here.
 */
public class LogcatConsole extends LinearLayout {

    private static final int MAX_LINES = 4000;
    private static final int TAIL_LINES = 250;
    private static final String[] LEVELS = {"ALL", "E", "W", "I", "D", "V"};

    private final TextView title;
    private final TextView state;
    private final TextView body;
    private final TextView fullBtn;
    private final EditText search;
    private final TextView[] levelChips = new TextView[LEVELS.length];
    private final ScrollView scroll;
    private final ArrayList<String> lines = new ArrayList<>();
    private final SpannableStringBuilder text = new SpannableStringBuilder();

    private String levelFilter = "ALL";
    private boolean fullscreen;
    private Thread worker;
    private volatile Process process;
    private volatile boolean running;
    private volatile int generation;
    private boolean crashesLoaded;

    public LogcatConsole(Context c) {
        super(c);
        setOrientation(VERTICAL);
        setBackground(Ui.rounded(Ui.SURFACE, Ui.dp(c, 14), Ui.BORDER, Ui.dp(c, 1)));
        setElevation(Ui.dp(c, 12));
        setVisibility(GONE);
        setClickable(true);

        LinearLayout head = new LinearLayout(c);
        head.setOrientation(HORIZONTAL);
        head.setGravity(Gravity.CENTER_VERTICAL);
        head.setPadding(Ui.dp(c, 14), Ui.dp(c, 6), Ui.dp(c, 6), Ui.dp(c, 6));

        title = Ui.text(c, Tr.t("logcat_title", "Logcat"), 15, Ui.TEXT);
        title.setTypeface(Typeface.DEFAULT_BOLD);
        head.addView(title);
        state = Ui.text(c, "", 11, Ui.SUCCESS);
        state.setPadding(Ui.dp(c, 8), 0, 0, 0);
        head.addView(state, Ui.weight(1));

        fullBtn = Ui.text(c, "⛶", 17, Ui.TEXT_2);
        fullBtn.setGravity(Gravity.CENTER);
        fullBtn.setPadding(Ui.dp(c, 8), Ui.dp(c, 2), Ui.dp(c, 8), Ui.dp(c, 2));
        fullBtn.setOnClickListener(v -> toggleFullscreen());
        head.addView(fullBtn);
        head.addView(new View(c), new LinearLayout.LayoutParams(Ui.dp(c, 6), 1));

        head.addView(Ui.button(c, 0, Tr.t("logcat_copy", "Copy"), false, v -> {
            String t = allText();
            if (!t.isEmpty()) Dialogs.copy(getContext(), t);
        }));
        head.addView(new View(c), new LinearLayout.LayoutParams(Ui.dp(c, 6), 1));
        head.addView(Ui.button(c, 0, Tr.t("console_clear", "Clear"), false, v -> clear()));
        head.addView(new View(c), new LinearLayout.LayoutParams(Ui.dp(c, 6), 1));
        head.addView(Ui.button(c, 0, "✕", false, v -> hide()));
        addView(head, Ui.matchWrap());

        LinearLayout tools = Ui.row(c);
        tools.setPadding(Ui.dp(c, 10), Ui.dp(c, 4), Ui.dp(c, 10), Ui.dp(c, 2));
        search = Ui.input(c, "", Tr.t("logcat_search", "Search logs"));
        search.setTextSize(12);
        tools.addView(search, Ui.weight(1));
        addView(tools, Ui.matchWrap());

        HorizontalScrollView filters = new HorizontalScrollView(c);
        filters.setHorizontalScrollBarEnabled(false);
        LinearLayout chips = Ui.row(c);
        chips.setPadding(Ui.dp(c, 10), Ui.dp(c, 2), Ui.dp(c, 10), Ui.dp(c, 4));
        for (int i = 0; i < LEVELS.length; i++) {
            final String level = LEVELS[i];
            TextView chip = Ui.text(c, "ALL".equals(level) ? Tr.t("logcat_all", "All") : level, 12, Ui.TEXT_3);
            chip.setTypeface(Typeface.DEFAULT_BOLD);
            chip.setGravity(Gravity.CENTER);
            chip.setPadding(Ui.dp(c, 12), Ui.dp(c, 5), Ui.dp(c, 12), Ui.dp(c, 5));
            chip.setOnClickListener(v -> setLevel(level));
            levelChips[i] = chip;
            chips.addView(chip, Ui.margins(new LinearLayout.LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT), c, 0, 0, 6, 0));
        }
        filters.addView(chips, new HorizontalScrollView.LayoutParams(HorizontalScrollView.LayoutParams.WRAP_CONTENT, HorizontalScrollView.LayoutParams.WRAP_CONTENT));
        addView(filters, Ui.matchWrap());
        paintLevels();

        search.addTextChangedListener(new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s, int start, int count, int after) {}
            @Override public void onTextChanged(CharSequence s, int start, int before, int count) {}
            @Override public void afterTextChanged(Editable s) { render(); }
        });

        View line = new View(c);
        line.setBackgroundColor(Ui.BORDER);
        addView(line, new LayoutParams(LayoutParams.MATCH_PARENT, 1));

        scroll = new ScrollView(c);
        scroll.setFillViewport(false);
        body = Ui.text(c, "", 11, Ui.TEXT);
        body.setTypeface(Typeface.MONOSPACE);
        body.setTextIsSelectable(true);
        body.setPadding(Ui.dp(c, 10), Ui.dp(c, 8), Ui.dp(c, 10), Ui.dp(c, 10));
        body.setText(Tr.t("logcat_waiting", "Opening logcat…"));
        scroll.addView(body, new ScrollView.LayoutParams(ScrollView.LayoutParams.MATCH_PARENT, ScrollView.LayoutParams.WRAP_CONTENT));
        addView(scroll, new LayoutParams(LayoutParams.MATCH_PARENT, 0, 1f));
    }

    public void show() {
        setVisibility(VISIBLE);
        if (!crashesLoaded) {
            crashesLoaded = true;
            loadCrashes();
        }
        start();
        scroll.post(() -> scroll.fullScroll(View.FOCUS_DOWN));
    }

    public void hide() {
        setVisibility(GONE);
        stop();
    }

    public void clear() {
        lines.clear();
        text.clear();
        body.setText("");
        state.setText(running ? Tr.t("logcat_live", "live") : "");
    }

    public String allText() {
        StringBuilder sb = new StringBuilder();
        for (String l : lines) if (matches(l)) sb.append(l).append('\n');
        return sb.toString().trim();
    }

    public void rebuild() {
        title.setText(Tr.t("logcat_title", "Logcat"));
        search.setHint(Tr.t("logcat_search", "Search logs"));
        paintLevels();
    }

    private void setLevel(String level) {
        levelFilter = level == null ? "ALL" : level;
        paintLevels();
        render();
    }

    private void paintLevels() {
        Context c = getContext();
        for (int i = 0; i < LEVELS.length; i++) {
            boolean selected = LEVELS[i].equals(levelFilter);
            levelChips[i].setBackground(Ui.rounded(selected ? 0xFF2B4A66 : Ui.SURFACE_2, Ui.dp(c, 9), selected ? Ui.ACCENT : Ui.BORDER, Ui.dp(c, 1)));
            levelChips[i].setTextColor(selected ? Ui.ACCENT : Ui.TEXT_3);
        }
    }

    private void toggleFullscreen() {
        fullscreen = !fullscreen;
        fullBtn.setText(fullscreen ? "⤡" : "⛶");
        fullBtn.setContentDescription(Tr.t(fullscreen ? "logcat_exit_fullscreen" : "logcat_fullscreen", fullscreen ? "Exit fullscreen" : "Fullscreen"));
        requestLayout();
        scroll.post(() -> scroll.fullScroll(View.FOCUS_DOWN));
    }

    private void start() {
        if (running) return;
        running = true;
        final int gen = ++generation;
        state.setText(Tr.t("logcat_live", "live"));
        if (lines.isEmpty()) body.setText(Tr.t("logcat_waiting", "Waiting for logs…"));
        worker = new Thread(() -> stream(gen), "nebulon-logcat");
        worker.start();
    }

    private void stop() {
        generation++;
        running = false;
        Process p = process;
        process = null;
        if (p != null) p.destroy();
        Thread t = worker;
        worker = null;
        if (t != null) t.interrupt();
    }

    private void stream(int gen) {
        Process proc = null;
        try {
            if (!running || gen != generation) return;
            String pid = String.valueOf(android.os.Process.myPid());
            proc = new ProcessBuilder("logcat", "-v", "threadtime", "--pid=" + pid, "-T", String.valueOf(TAIL_LINES))
                    .redirectErrorStream(true).start();
            process = proc;
            if (!running || gen != generation) {
                proc.destroy();
                return;
            }
            BufferedReader r = new BufferedReader(new InputStreamReader(proc.getInputStream(), "UTF-8"));
            String line;
            while (running && gen == generation && (line = r.readLine()) != null) {
                final String l = line;
                Ui.ui(() -> {
                    if (gen == generation) append(l);
                });
            }
            proc.destroy();
            int code = proc.waitFor();
            if (running && gen == generation && code != 0) {
                Ui.ui(() -> state.setText(Tr.t("logcat_blocked", "logcat blocked")));
            }
        } catch (Throwable t) {
            if (gen == generation) {
                final String msg = String.valueOf(t.getMessage());
                Ui.ui(() -> {
                    if (gen == generation) {
                        state.setText(Tr.t("logcat_blocked", "logcat blocked"));
                        append("logcat: " + msg);
                    }
                });
            }
        } finally {
            if (process == proc) process = null;
            if (proc != null) proc.destroy();
        }
    }

    private void append(String line) {
        lines.add(line);
        boolean trim = lines.size() > MAX_LINES;
        if (trim) {
            while (lines.size() > MAX_LINES - 500) lines.remove(0);
            render();
        } else if (matches(line)) {
            appendToBody(line);
        }
    }

    private void render() {
        text.clear();
        for (String l : lines) if (matches(l)) appendSpan(text, l);
        body.setText(text.length() == 0 ? Tr.t("logcat_no_match", "No matching logs") : text);
        scroll.post(() -> scroll.fullScroll(View.FOCUS_DOWN));
    }

    private boolean matches(String line) {
        if (!"ALL".equals(levelFilter)) {
            char level = levelOf(line);
            if ("E".equals(levelFilter)) {
                if (level != 'E' && level != 'F' && level != 'A') return false;
            } else if (level != levelFilter.charAt(0)) {
                return false;
            }
        }
        String q = search == null ? "" : search.getText().toString().trim().toLowerCase(Locale.ROOT);
        return q.isEmpty() || line.toLowerCase(Locale.ROOT).contains(q);
    }

    private void appendToBody(String line) {
        boolean atBottom = isAtBottom();
        appendSpan(text, line);
        body.setText(text);
        if (atBottom) scroll.post(() -> scroll.fullScroll(View.FOCUS_DOWN));
    }

    private void appendSpan(SpannableStringBuilder sb, String line) {
        int start = sb.length();
        sb.append(line).append('\n');
        int color = levelColor(line);
        if (color != 0) sb.setSpan(new ForegroundColorSpan(color), start, sb.length(), 0);
    }

    private int levelColor(String line) {
        char l = levelOf(line);
        if (l == 'E' || l == 'F' || l == 'A') return 0xFFFF8A80;
        if (l == 'W') return 0xFFFFB74D;
        if (l == 'I') return 0xFF7FE0B4;
        if (l == 'D' || l == 'V') return Ui.TEXT_3;
        return 0;
    }

    private char levelOf(String line) {
        try {
            String[] p = line.trim().split("\\s+", 6);
            if (p.length < 5 || p[4].isEmpty()) return 0;
            return p[4].charAt(0);
        } catch (Throwable ignored) {
            return 0;
        }
    }

    private boolean isAtBottom() {
        if (scroll.getChildCount() == 0) return true;
        View child = scroll.getChildAt(0);
        return child.getBottom() - (scroll.getHeight() + scroll.getScrollY()) < Ui.dp(getContext(), 48);
    }

    private void loadCrashes() {
        try {
            File[] fs = CrashLog.dir(getContext()).listFiles();
            if (fs == null || fs.length == 0) return;
            Arrays.sort(fs);
            int shown = 0;
            for (int i = fs.length - 1; i >= 0 && shown < 3; i--) {
                String text = read(fs[i]);
                if (text.isEmpty()) continue;
                append("=== " + fs[i].getName() + " ===");
                for (String l : text.split("\\r?\\n")) append(l);
                shown++;
            }
            if (shown > 0) append("");
        } catch (Throwable ignored) {
        }
    }

    private String read(File f) {
        try {
            FileInputStream in = new FileInputStream(f);
            byte[] b = new byte[(int) Math.min(f.length(), 200000)];
            int n = in.read(b);
            in.close();
            return n <= 0 ? "" : new String(b, 0, n, "UTF-8");
        } catch (Throwable t) {
            return "";
        }
    }

    @Override
    protected void onVisibilityChanged(View changedView, int visibility) {
        super.onVisibilityChanged(changedView, visibility);
        if (visibility != VISIBLE) stop();
    }

    @Override
    protected void onDetachedFromWindow() {
        stop();
        super.onDetachedFromWindow();
    }

    @Override
    protected void onMeasure(int w, int h) {
        int max = MeasureSpec.getSize(h);
        if (fullscreen && max > 0) {
            super.onMeasure(w, MeasureSpec.makeMeasureSpec(max, MeasureSpec.EXACTLY));
            return;
        }
        float frac = Ui.isLandscape(getContext()) ? 0.62f : 0.5f;
        int cap = max > 0 ? (int) (max * frac) : Integer.MAX_VALUE;
        super.onMeasure(w, MeasureSpec.makeMeasureSpec(Math.min(cap, Integer.MAX_VALUE >> 3), MeasureSpec.AT_MOST));
    }
}
