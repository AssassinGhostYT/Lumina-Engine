package com.lumina.engine.ui;

import android.content.Context;
import android.graphics.Typeface;
import android.text.Editable;
import android.text.SpannableStringBuilder;
import android.text.TextWatcher;
import android.text.style.ForegroundColorSpan;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.widget.EditText;
import android.widget.HorizontalScrollView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import com.lumina.engine.applog.AppLogSinkRegistry;
import com.lumina.engine.runtime.CrashLog;

import java.io.BufferedReader;
import java.io.File;
import java.io.FileInputStream;
import java.io.InputStreamReader;
import java.io.RandomAccessFile;
import java.nio.charset.StandardCharsets;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Date;
import java.util.Locale;

/**
 * Bottom "Logcat" console: streams this app's own Android logs, the project's game log written by
 * debug()/logValue() and the latest crash reports. It has source and level filters, a search box, copy of
 * the visible lines and a fullscreen toggle. Exported debug APKs forward their own logs over Binder
 * (see {@code com.lumina.engine.runtime.applog.IdeLogBridge}) because Android does not allow one app to read
 * another package's logcat.
 */
public class LogcatConsole extends LinearLayout implements AppLogSinkRegistry.Sink {

    private static final int MAX_LINES = 4000;
    private static final int TAIL_LINES = 250;
    private static final int GAME_TAIL_BYTES = 24000;
    private static final String[] LEVELS = {null, "E", "W", "I", "D", "V"};
    private static final String[] SOURCES = {"ALL", "GAME", "EDITOR"};
    private static final String SOURCE_ALL = "ALL";
    private static final String SOURCE_GAME = "GAME";
    private static final String SOURCE_EDITOR = "EDITOR";

    private final LinearLayout grip;
    private final TextView title;
    private final TextView state;
    private final TextView body;
    private final TextView fullBtn;
    private final EditText search;
    private final TextView[] levelChips = new TextView[LEVELS.length];
    private final TextView[] sourceChips = new TextView[SOURCES.length];
    private final ScrollView scroll;
    private final File gameLogFile;
    private final ArrayList<Line> lines = new ArrayList<>();
    private final SpannableStringBuilder text = new SpannableStringBuilder();
    private final StringBuilder gamePartial = new StringBuilder();

    private String levelFilter;
    private String sourceFilter = SOURCE_GAME;
    private boolean fullscreen;
    private Thread worker;
    private Thread gameWorker;
    private volatile Process process;
    private volatile long gameOffset = -1;
    private volatile boolean running;
    private volatile int generation;
    private boolean gameSkipPartial;
    private boolean crashesLoaded;
    private boolean embedded;
    private Runnable onCloseRequested;
    private int panelHeight;
    private float dragStartY;
    private int dragStartHeight;

    private static final class Line {
        final String text;
        final char level;
        final String source;

        Line(String text, char level, String source) {
            this.text = text;
            this.level = level;
            this.source = source;
        }
    }

    public LogcatConsole(Context c) {
        super(c);
        setOrientation(VERTICAL);
        setBackground(Ui.rounded(Ui.SURFACE, Ui.dp(c, 14), Ui.BORDER, Ui.dp(c, 1)));
        setElevation(Ui.dp(c, 12));
        setVisibility(GONE);
        setClickable(true);

        grip = new LinearLayout(c);
        grip.setOrientation(HORIZONTAL);
        grip.setGravity(Gravity.CENTER);
        grip.setMinimumHeight(Ui.dp(c, 18));
        View gripBar = new View(c);
        gripBar.setBackground(Ui.rounded(0xFF3A4048, Ui.dp(c, 2)));
        grip.addView(gripBar, new LinearLayout.LayoutParams(Ui.dp(c, 44), Ui.dp(c, 4)));
        grip.setOnTouchListener((v, event) -> {
            switch (event.getActionMasked()) {
                case MotionEvent.ACTION_DOWN:
                    dragStartY = event.getRawY();
                    dragStartHeight = getHeight() > 0 ? getHeight() : (panelHeight > 0 ? panelHeight : Ui.dp(c, 260));
                    return true;
                case MotionEvent.ACTION_MOVE:
                    int max = getRootView() == null ? 0 : getRootView().getHeight() - Ui.dp(c, 70);
                    int wanted = dragStartHeight + Math.round(dragStartY - event.getRawY());
                    int min = Math.min(Ui.dp(c, 150), Math.max(Ui.dp(c, 80), max));
                    if (max > 0) wanted = Math.min(wanted, max);
                    panelHeight = Math.max(min, wanted);
                    requestLayout();
                    return true;
                default:
                    return true;
            }
        });
        addView(grip, Ui.matchWrap());

        File base = c.getExternalFilesDir(null);
        if (base == null) base = c.getFilesDir();
        gameLogFile = new File(new File(base, "game-logs"), "log.txt");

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
        head.addView(Ui.button(c, 0, "✕", false, v -> requestClose()));
        addView(head, Ui.matchWrap());

        LinearLayout tools = Ui.row(c);
        tools.setPadding(Ui.dp(c, 10), Ui.dp(c, 4), Ui.dp(c, 10), Ui.dp(c, 2));
        search = Ui.input(c, "", Tr.t("logcat_search", "Search logs"));
        search.setTextSize(12);
        tools.addView(search, Ui.weight(1));
        addView(tools, Ui.matchWrap());

        HorizontalScrollView sources = new HorizontalScrollView(c);
        sources.setHorizontalScrollBarEnabled(false);
        LinearLayout sourceRow = Ui.row(c);
        sourceRow.setPadding(Ui.dp(c, 10), Ui.dp(c, 2), Ui.dp(c, 10), Ui.dp(c, 2));
        for (int i = 0; i < SOURCES.length; i++) {
            final String source = SOURCES[i];
            TextView chip = Ui.text(c, sourceLabel(source), 12, Ui.TEXT_3);
            chip.setTypeface(Typeface.DEFAULT_BOLD);
            chip.setGravity(Gravity.CENTER);
            chip.setPadding(Ui.dp(c, 12), Ui.dp(c, 5), Ui.dp(c, 12), Ui.dp(c, 5));
            chip.setOnClickListener(v -> setSource(source));
            sourceChips[i] = chip;
            sourceRow.addView(chip, Ui.margins(new LinearLayout.LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT), c, 0, 0, 6, 0));
        }
        sources.addView(sourceRow, new HorizontalScrollView.LayoutParams(HorizontalScrollView.LayoutParams.WRAP_CONTENT, HorizontalScrollView.LayoutParams.WRAP_CONTENT));
        addView(sources, Ui.matchWrap());

        HorizontalScrollView filters = new HorizontalScrollView(c);
        filters.setHorizontalScrollBarEnabled(false);
        LinearLayout chips = Ui.row(c);
        chips.setPadding(Ui.dp(c, 10), Ui.dp(c, 2), Ui.dp(c, 10), Ui.dp(c, 4));
        for (int i = 0; i < LEVELS.length; i++) {
            final String level = LEVELS[i];
            TextView chip = Ui.text(c, levelLabel(level), 12, Ui.TEXT_3);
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
        paintSources();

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
        AppLogSinkRegistry.setActive(this);
        if (!crashesLoaded) {
            crashesLoaded = true;
            loadCrashes();
        }
        start();
        scroll.post(() -> scroll.fullScroll(View.FOCUS_DOWN));
    }

    public void hide() {
        setVisibility(GONE);
        AppLogSinkRegistry.clear(this);
        stop();
    }

    /** Opens the console focused on the current project, optionally clearing the previous session. */
    public void openProject(boolean fresh) {
        sourceFilter = SOURCE_GAME;
        paintSources();
        if (fresh) clear();
        show();
    }

    /** Keeps the panel above the editor's bottom tool bar instead of covering its buttons. */
    public void setBottomInset(int px) {
        ViewGroup.LayoutParams lp = getLayoutParams();
        if (lp instanceof ViewGroup.MarginLayoutParams) {
            ((ViewGroup.MarginLayoutParams) lp).bottomMargin = Math.max(0, px);
            setLayoutParams(lp);
        }
    }

    public void setOnCloseRequested(Runnable r) {
        onCloseRequested = r;
    }

    /** Embedded in the bottom dock: the host owns the size and the close action. */
    public void setEmbedded(boolean on) {
        embedded = on;
        grip.setVisibility(on ? GONE : VISIBLE);
        fullBtn.setVisibility(on ? GONE : VISIBLE);
        setBackground(on ? null : Ui.rounded(Ui.SURFACE, Ui.dp(getContext(), 14), Ui.BORDER, Ui.dp(getContext(), 1)));
        setElevation(on ? 0 : Ui.dp(getContext(), 12));
        requestLayout();
    }

    private void requestClose() {
        if (onCloseRequested != null) onCloseRequested.run();
        else hide();
    }

    public void clear() {
        lines.clear();
        text.clear();
        body.setText("");
        state.setText(running ? Tr.t("logcat_live", "live") : "");
    }

    public String allText() {
        StringBuilder sb = new StringBuilder();
        for (Line l : lines) if (matches(l)) sb.append(l.text).append('\n');
        return sb.toString().trim();
    }

    public void rebuild() {
        title.setText(Tr.t("logcat_title", "Logcat"));
        search.setHint(Tr.t("logcat_search", "Search logs"));
        paintLevels();
        paintSources();
    }

    private void setLevel(String level) {
        levelFilter = level;
        paintLevels();
        render();
    }

    private void setSource(String source) {
        sourceFilter = source == null ? SOURCE_ALL : source;
        paintSources();
        if (lines.isEmpty()) body.setText(waitingText());
        else render();
    }

    private void paintLevels() {
        Context c = getContext();
        for (int i = 0; i < LEVELS.length; i++) {
            boolean selected = LEVELS[i] == levelFilter;
            levelChips[i].setBackground(Ui.rounded(selected ? 0xFF2B4A66 : Ui.SURFACE_2, Ui.dp(c, 9), selected ? Ui.ACCENT : Ui.BORDER, Ui.dp(c, 1)));
            levelChips[i].setTextColor(selected ? Ui.ACCENT : Ui.TEXT_3);
        }
    }

    private void paintSources() {
        Context c = getContext();
        for (int i = 0; i < SOURCES.length; i++) {
            boolean selected = SOURCES[i].equals(sourceFilter);
            sourceChips[i].setBackground(Ui.rounded(selected ? 0xFF2B4A66 : Ui.SURFACE_2, Ui.dp(c, 9), selected ? Ui.ACCENT : Ui.BORDER, Ui.dp(c, 1)));
            sourceChips[i].setTextColor(selected ? Ui.ACCENT : Ui.TEXT_3);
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
        if (lines.isEmpty()) body.setText(waitingText());
        worker = new Thread(() -> stream(gen), "nebulon-logcat");
        worker.start();
        gameWorker = new Thread(() -> streamGame(gen), "nebulon-logcat-project");
        gameWorker.start();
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
        Thread g = gameWorker;
        gameWorker = null;
        if (g != null) g.interrupt();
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
                final Line l = editorLine(line);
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
                        append(new Line("logcat: " + msg, 'E', SOURCE_EDITOR));
                    }
                });
            }
        } finally {
            if (process == proc) process = null;
            if (proc != null) proc.destroy();
        }
    }

    private void streamGame(int gen) {
        while (running && gen == generation) {
            try {
                long len = gameLogFile.exists() ? gameLogFile.length() : 0;
                long off = gameOffset;
                boolean initial = off < 0;
                if (initial || len < off) {
                    off = Math.max(0, len - GAME_TAIL_BYTES);
                    gameOffset = off;
                }
                if (len > off) {
                    int want = (int) Math.min(len - off, 262144);
                    byte[] buf = new byte[want];
                    int n;
                    try (RandomAccessFile raf = new RandomAccessFile(gameLogFile, "r")) {
                        raf.seek(off);
                        n = raf.read(buf);
                    }
                    if (n > 0) {
                        final String chunk = new String(buf, 0, n, StandardCharsets.UTF_8);
                        final boolean dropFirst = initial && off > 0;
                        gameOffset = off + n;
                        Ui.ui(() -> {
                            if (gen == generation) appendGameChunk(chunk, dropFirst);
                        });
                    }
                }
                Thread.sleep(500);
            } catch (InterruptedException e) {
                return;
            } catch (Throwable ignored) {
                try {
                    Thread.sleep(800);
                } catch (InterruptedException e) {
                    return;
                }
            }
        }
    }

    private void append(Line line) {
        if (line == null) return;
        lines.add(line);
        boolean trim = lines.size() > MAX_LINES;
        if (trim) {
            while (lines.size() > MAX_LINES - 500) lines.remove(0);
            render();
        } else if (matches(line)) {
            appendToBody(line);
        }
    }

    private void appendGameChunk(String chunk, boolean dropFirstPartial) {
        if (dropFirstPartial) gameSkipPartial = true;
        String all = gamePartial.append(chunk).toString();
        gamePartial.setLength(0);
        int start = 0;
        if (gameSkipPartial) {
            int nl = all.indexOf('\n');
            if (nl < 0) {
                gamePartial.append(all);
                return;
            }
            start = nl + 1;
            gameSkipPartial = false;
        }
        int idx;
        while ((idx = all.indexOf('\n', start)) >= 0) {
            String line = all.substring(start, idx);
            if (line.endsWith("\r")) line = line.substring(0, line.length() - 1);
            if (!line.isEmpty()) append(gameLine(line));
            start = idx + 1;
        }
        if (start < all.length()) gamePartial.append(all, start, all.length());
        if (gamePartial.length() > 40000) gamePartial.delete(0, gamePartial.length() - 40000);
    }

    @Override
    public void onAppLogFrames(String[] frames) {
        if (frames == null || frames.length == 0) return;
        final ArrayList<Line> parsed = new ArrayList<>();
        SimpleDateFormat time = new SimpleDateFormat("HH:mm:ss.SSS", Locale.ROOT);
        for (String frame : frames) {
            if (frame == null || frame.length() < 2) continue;
            if (frame.charAt(0) != 'L') continue;
            String[] p = frame.split("\t", 7);
            if (p.length < 6) continue;
            char level = p[4].isEmpty() ? 'I' : p[4].charAt(0);
            String tag = p[5];
            String message = p.length > 6 ? p[6] : "";
            String when;
            try {
                long ts = Long.parseLong(p[1]);
                when = ts > 0 ? time.format(new Date(ts)) : "";
            } catch (Throwable ignored) {
                when = "";
            }
            String prefix = (when.isEmpty() ? "" : when + " ") + pad(levelLabel(level)) + " "
                    + sourceLabel(SOURCE_GAME) + " " + tag + ": ";
            String[] rows = message.split("\\r?\\n", -1);
            for (int i = 0; i < rows.length; i++) {
                if (rows.length > 1 && rows[i].isEmpty()) continue;
                parsed.add(new Line((i == 0 ? prefix : "    ") + rows[i], level, SOURCE_GAME));
            }
        }
        if (parsed.isEmpty()) return;
        Ui.ui(() -> {
            for (Line line : parsed) append(line);
        });
    }

    private void render() {
        text.clear();
        for (Line l : lines) if (matches(l)) appendSpan(text, l);
        body.setText(text.length() == 0 ? emptyText() : text);
        scroll.post(() -> scroll.fullScroll(View.FOCUS_DOWN));
    }

    private boolean matches(Line line) {
        if (line == null) return false;
        if (!SOURCE_ALL.equals(sourceFilter) && !sourceFilter.equals(line.source)) return false;
        if (levelFilter != null) {
            if ("E".equals(levelFilter)) {
                if (line.level != 'E' && line.level != 'F' && line.level != 'A') return false;
            } else if (line.level != levelFilter.charAt(0)) {
                return false;
            }
        }
        String q = search == null ? "" : search.getText().toString().trim().toLowerCase(Locale.ROOT);
        return q.isEmpty() || line.text.toLowerCase(Locale.ROOT).contains(q);
    }

    private void appendToBody(Line line) {
        boolean atBottom = isAtBottom();
        appendSpan(text, line);
        body.setText(text);
        if (atBottom) scroll.post(() -> scroll.fullScroll(View.FOCUS_DOWN));
    }

    private void appendSpan(SpannableStringBuilder sb, Line line) {
        int start = sb.length();
        sb.append(line.text).append('\n');
        int color = levelColor(line.level);
        if (color != 0) sb.setSpan(new ForegroundColorSpan(color), start, sb.length(), 0);
    }

    private int levelColor(char l) {
        if (l == 'E' || l == 'F' || l == 'A') return 0xFFFF8A80;
        if (l == 'W') return 0xFFFFB74D;
        if (l == 'I') return 0xFF7FE0B4;
        if (l == 'D' || l == 'V') return Ui.TEXT_3;
        return 0;
    }

    private Line editorLine(String raw) {
        String s = raw == null ? "" : raw;
        try {
            String[] p = s.trim().split("\\s+", 6);
            if (p.length >= 5 && p[4].length() == 1) {
                char lv = p[4].charAt(0);
                if ("VDIWEFA".indexOf(lv) >= 0) {
                    String rest = p.length >= 6 ? p[5] : "";
                    String out = p[0] + " " + p[1] + " " + p[2] + " " + p[3] + " " + pad(levelLabel(lv)) + " " + rest;
                    return new Line(out, lv, isProjectTag(rest) ? SOURCE_GAME : SOURCE_EDITOR);
                }
            }
        } catch (Throwable ignored) {
        }
        return new Line(s, guessLevel(s), SOURCE_EDITOR);
    }

    private boolean isProjectTag(String rest) {
        int colon = rest.indexOf(':');
        String tag = (colon >= 0 ? rest.substring(0, colon) : rest).trim();
        return tag.equals("LuminaGame") || tag.equals("NebulonCSharp")
                || tag.startsWith("LuminaUser") || tag.startsWith("LuminaScript");
    }

    private Line gameLine(String raw) {
        char lv = guessLevel(raw);
        String out = pad(levelLabel(lv)) + " " + sourceLabel(SOURCE_GAME) + ": " + raw;
        return new Line(out, lv, SOURCE_GAME);
    }

    private char guessLevel(String raw) {
        String s = raw == null ? "" : raw.toLowerCase(Locale.ROOT);
        if (s.contains("error") || s.contains("exception") || s.contains("fatal") || s.contains("failed")) return 'E';
        if (s.contains("warn")) return 'W';
        if (s.contains("debug")) return 'D';
        return 'I';
    }

    private String levelLabel(String level) {
        if (level == null) return Tr.t("logcat_level_all", "All");
        return levelLabel(level.charAt(0));
    }

    private String levelLabel(char level) {
        switch (level) {
            case 'V': return Tr.t("logcat_level_verbose", "Verbose");
            case 'D': return Tr.t("logcat_level_debug", "Debug");
            case 'I': return Tr.t("logcat_level_info", "Info");
            case 'W': return Tr.t("logcat_level_warning", "Warning");
            case 'E': return Tr.t("logcat_level_error", "Error");
            case 'F': return Tr.t("logcat_level_fatal", "Fatal");
            case 'A': return Tr.t("logcat_level_assert", "Assert");
            default: return Tr.t("logcat_level_unknown", "Log");
        }
    }

    private String sourceLabel(String source) {
        if (SOURCE_GAME.equals(source)) return Tr.t("logcat_source_project", "Project");
        if (SOURCE_EDITOR.equals(source)) return Tr.t("logcat_source_editor", "Editor");
        return Tr.t("logcat_source_all", "All");
    }

    private String pad(String s) {
        return String.format(Locale.ROOT, "%-8s", s);
    }

    private String waitingText() {
        if (SOURCE_GAME.equals(sourceFilter)) return Tr.t("logcat_waiting_project", "Run the game to see project logs…");
        return Tr.t("logcat_waiting", "Waiting for logs…");
    }

    private String emptyText() {
        String q = search == null ? "" : search.getText().toString().trim();
        if (!q.isEmpty()) return Tr.t("logcat_no_match", "No matching logs");
        if (SOURCE_GAME.equals(sourceFilter)) return Tr.t("logcat_waiting_project", "Run the game to see project logs…");
        return Tr.t("logcat_no_match", "No matching logs");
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
                append(new Line("=== " + fs[i].getName() + " ===", 'I', SOURCE_GAME));
                for (String l : text.split("\\r?\\n")) {
                    if (!l.isEmpty()) append(new Line(l, guessLevel(l), SOURCE_GAME));
                }
                shown++;
            }
            if (shown > 0) append(new Line("", 'I', SOURCE_GAME));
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
        AppLogSinkRegistry.clear(this);
        stop();
        super.onDetachedFromWindow();
    }

    @Override
    protected void onMeasure(int w, int h) {
        if (embedded) {
            super.onMeasure(w, h);
            return;
        }
        int max = MeasureSpec.getSize(h);
        if (max <= 0) {
            super.onMeasure(w, h);
            return;
        }
        if (fullscreen) {
            super.onMeasure(w, MeasureSpec.makeMeasureSpec(max, MeasureSpec.EXACTLY));
            return;
        }
        float frac = Ui.isLandscape(getContext()) ? 0.56f : 0.42f;
        int wanted = panelHeight > 0 ? panelHeight : (int) (max * frac);
        int min = Math.min(Ui.dp(getContext(), 150), max);
        int cap = Math.max(min, max - Ui.dp(getContext(), 12));
        wanted = Math.max(min, Math.min(wanted, cap));
        super.onMeasure(w, MeasureSpec.makeMeasureSpec(wanted, MeasureSpec.EXACTLY));
    }
}
