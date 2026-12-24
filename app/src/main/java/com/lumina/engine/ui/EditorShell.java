package com.lumina.engine.ui;

import android.app.Activity;
import android.content.Context;
import android.content.res.ColorStateList;
import android.content.res.Configuration;
import android.graphics.Typeface;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.HorizontalScrollView;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.PopupMenu;
import android.widget.ProgressBar;
import android.widget.ScrollView;
import android.widget.TextView;

import androidx.appcompat.app.AlertDialog;

import com.badlogic.gdx.Gdx;
import com.lumina.engine.editor.LibgdxEditor;
import com.lumina.engine.editor.TestApp;
import com.lumina.engine.editor.ui.ControlLayer;
import com.lumina.engine.R;
import com.lumina.engine.ui.tutorial.Tut;
import com.lumina.engine.ui.panels.AddItemPanel;
import com.lumina.engine.ui.panels.AnimationPanel;
import com.lumina.engine.ui.panels.AiPanel;
import com.lumina.engine.ui.panels.ElementsPanel;
import com.lumina.engine.ui.panels.EventsPanel;
import com.lumina.engine.ui.panels.FilesPanel;
import com.lumina.engine.ui.panels.GroupsPanel;
import com.lumina.engine.ui.panels.HistoryPanel;
import com.lumina.engine.ui.panels.JointsPanel;
import com.lumina.engine.ui.panels.ModelStudioPanel;
import com.lumina.engine.ui.panels.PluginsPanel;
import com.lumina.engine.ui.panels.ProjectSettingsPanel;
import com.lumina.engine.ui.panels.PropertiesPanel;
import com.lumina.engine.ui.panels.SettingsPanel;
import com.lumina.engine.ui.panels.TeamPanel;
import com.lumina.engine.ui.panels.TileMapPanel;
import com.lumina.engine.ui.panels.TimelinePanel;
import com.lumina.engine.ui.panels.VariablesPanel;

import java.io.File;
import java.util.ArrayList;

/**
 * Native Android editor UI placed on top of the LibGDX scene canvas.
 * Only the canvas itself stays LibGDX; every bar, panel and dialog is Android.
 * The shell hides itself while the game runs.
 */
public class EditorShell extends FrameLayout implements ControlLayer.NativeUi, TestApp.NativeHooks {

    /** Things only the activity can do. */
    public interface Host {
        void openJava(String path);
        /** Import files (system picker) into a folder, then call done. */
        void importFiles(String targetDir, Runnable done);
        /** Open a visual script in the block editor; false = use the legacy editor. */
        boolean openBlocks(String file, String hints);
        /** Open a block script and fly to the block at this position. */
        void openBlocksAt(String file, int block);
        /** Open a Java file at a line (highlighting the error there). */
        void openJavaAt(String path, int line, int col, int endCol, String message);
    }

    private final Activity activity;
    private final Host host;
    public final PanelHost panels;
    private final FrameLayout chrome;

    public final ElementsPanel elements;
    public final PropertiesPanel properties;
    public final EventsPanel events;
    public final GroupsPanel groups;
    public final AnimationPanel animation;
    public final JointsPanel joints;
    public final VariablesPanel variables;
    public final FilesPanel files;
    public final FilesPanel fileSystem;
    public final ModelStudioPanel modelStudio;
    public final HistoryPanel history;
    public final AiPanel ai;
    public final com.lumina.engine.ui.panels.GitPanel git;
    public final SettingsPanel settings;
    public final PluginsPanel plugins;
    public final ProjectSettingsPanel projectSettings;
    public final TileMapPanel tileMap;
    public final TimelinePanel timeline;
    public final AddItemPanel addItem;
    public final com.lumina.engine.ui.panels.RemotePanel remote;
    public final com.lumina.engine.ui.panels.AiHubPanel aiHub;
    public final TeamPanel team;
    private RemoteOverlay remoteOverlay;
    /** Dimming layers over the editing bars; shown while an AI works (see applyRemoteLock). */
    private final ArrayList<View> shields = new ArrayList<>();
    private final com.lumina.engine.remote.RemoteSession.Listener sessionListener = this::applyRemoteLock;

    private ImageView undoBtn, redoBtn, lockBtn, uniformBtn;
    /** Workspace bar (menu, 2D/3D, script, game, store) and its run controls. */
    private LinearLayout mode2DBtn, mode25DBtn, mode3DBtn;
    private ImageView runPlayBtn, runPauseBtn, runStopBtn, runRestartBtn;
    /** Floating Pause/Stop bar shown over the game while the editor chrome is hidden. */
    private LinearLayout playOverlay;
    private ImageView overlayPauseBtn, overlayStopBtn, overlayRestartBtn;
    private final ArrayList<ImageView> toolButtons = new ArrayList<>();
    private final ArrayList<ImageView> railButtons = new ArrayList<>();
    private final ArrayList<PanelHost.Panel> railPanels = new ArrayList<>();
    private LinearLayout tabsRow, axisGroup, sceneTabsRow;
    private TextView titleView, indexingChip;
    private String tool = "grid", axis = "none";
    private boolean playing = false, projectOpen = false;
    /** The first build happens while this view is still GONE; rebuild once a project opens. */
    private boolean rebuildOnShow = true;
    /** A rebuild was requested but the shell had no size yet (portrait projects never rotate, so wait for the first layout). */
    private boolean pendingBuild = false;
    private int builtWidth = -1, builtHeight = -1;
    private boolean builtLandscape = false;
    /** Landscape  docks (left: scene/files, right: inspector/events/...). */
    private DockHost leftDock, rightDock, filesDock;
    private LinearLayout leftColumn, leftDocks, leftCollapsedRail;
    private View leftResizer, rightResizer, leftSplit;
    private int leftColumnWidth;
    /** A full-screen LibGDX tool (the font editor) is open: the whole shell is hidden meanwhile, closer = what the Back key calls. */
    private boolean toolOpen = false;
    private Runnable toolCloser;
    private AlertDialog playDialog;
    private boolean indexing = false;
    /** The editor shell of the open editor activity (for tutorials). */
    public static EditorShell current;
    private TextView playStatus;
    private ProgressBar playProgress;
    private BuildConsole console;
    private LogcatConsole logcat;
    private ProfilerConsole profiler;
    private BottomDock bottomDock;
    private View runBar;
    private FrameLayout.LayoutParams runBarLp;
    private ImageView logcatBtn;
    private ImageView leftDockBtn, rightDockBtn;
    private LinearLayout loadingBox;
    private ProgressBar loadingBar;
    private TextView loadingText;
    private java.util.List<com.lumina.engine.CodeEditor.smart.BuildError> pendingErrors;
    private boolean errorsHandled;
    /** Prefab edit mode: the prefab is open in a hidden temp scene (see openPrefab). */
    private volatile String prefabPath, prefabTemp, prefabReturn;
    private volatile boolean prefabBusy;
    private volatile String projectPathCache;

    public EditorShell(Activity activity, Host host) {
        super(activity);
        this.activity = activity;
        this.host = host;
        Tr.init(activity);
        com.lumina.engine.ui.behaviors.BehaviorText.prewarm(activity); // behavior catalog + icons, off the UI thread
        setLayoutDirection(Ui.isRtl(activity) ? LAYOUT_DIRECTION_RTL : LAYOUT_DIRECTION_LTR);

        chrome = new FrameLayout(activity);
        addView(chrome, Ui.match());
        remoteOverlay = new RemoteOverlay(activity);
        addView(remoteOverlay, Ui.match());
        panels = new PanelHost(activity);
        addView(panels, Ui.match());
        panels.setOnVisibilityChanged(() -> { updateRailSelection(); updateWorkspaceButtons(); });

        elements = new ElementsPanel(this);
        properties = new PropertiesPanel(this);
        events = new EventsPanel(this);
        groups = new GroupsPanel(this);
        animation = new AnimationPanel(this);
        joints = new JointsPanel(this);
        variables = new VariablesPanel(this);
        files = new FilesPanel(this);
        fileSystem = new FilesPanel(this, true);
        modelStudio = new ModelStudioPanel(this);
        history = new HistoryPanel(this);
        ai = new AiPanel(this);
        git = new com.lumina.engine.ui.panels.GitPanel(this);
        settings = new SettingsPanel(this);
        plugins = new PluginsPanel(this);
        projectSettings = new ProjectSettingsPanel(this);
        tileMap = new TileMapPanel(this);
        timeline = new TimelinePanel(this);
        addItem = new AddItemPanel(this);
        remote = new com.lumina.engine.ui.panels.RemotePanel(this);
        aiHub = new com.lumina.engine.ui.panels.AiHubPanel(this, remote, ai);
        team = new TeamPanel(this);
        com.lumina.engine.team.TeamSceneSync.install();
        panels.setNavigator(java.util.Arrays.asList(elements, properties, history, events, groups, animation, timeline, joints, variables, files, fileSystem, modelStudio, tileMap, aiHub, git, team, plugins, projectSettings, settings),
                p -> { if (com.lumina.engine.remote.RemoteSession.isLocked() && p != files && p != aiHub) togglePanel(p); else showPanel(p); });
        com.lumina.engine.remote.RemoteSession.addListener(sessionListener);
        com.lumina.engine.remote.RemoteClient.get().addListener((st, d) -> applyRemoteLock());

        console = new BuildConsole(activity);
        console.setOpener(this::openError);
        console.setOnVisibilityChange(this::updateConsoleChip);

        logcat = new LogcatConsole(activity);
        profiler = new ProfilerConsole(activity);
        bottomDock = new BottomDock(activity, console, logcat, profiler);
        bottomDock.setOnVisibilityChanged(this::updateConsoleChip);
        FrameLayout.LayoutParams bl = new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.BOTTOM);
        addView(bottomDock, bl);
        buildLoadingBar();
        current = this;
        ControlLayer.nativeUi = this;
        TestApp.nativeHooks = this;
        setVisibility(GONE);
        build();
    }

    /** Thin bar + label shown while a big scene is being created (see LibgdxEditor.loadChunked). */
    private void buildLoadingBar() {
        Context c = activity;
        loadingBox = Ui.column(c);
        loadingBox.setBackgroundColor(0xE617191D);
        loadingBox.setPadding(Ui.dp(c, 16), Ui.dp(c, 8), Ui.dp(c, 16), Ui.dp(c, 8));
        loadingText = Ui.text(c, Tr.t("ui_loading_scene", "Loading scene…"), 12, Ui.TEXT_2);
        loadingBox.addView(loadingText, Ui.matchWrap());
        loadingBar = new ProgressBar(c, null, android.R.attr.progressBarStyleHorizontal);
        loadingBar.setMax(1000);
        loadingBar.getProgressDrawable().setColorFilter(Ui.ACCENT, android.graphics.PorterDuff.Mode.SRC_IN);
        loadingBox.addView(loadingBar, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, Ui.dp(c, 4)));
        loadingBox.setVisibility(GONE);
        FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.TOP);
        addView(loadingBox, lp);
    }

    @Override
    public void onSceneLoading(float progress) {
        Ui.ui(() -> {
            if (loadingBox == null) return;
            if (progress < 0f) {
                loadingBox.setVisibility(GONE);
                refresh3DButtons();
                return;
            }
            int pct = Math.round(progress * 100f);
            loadingBar.setProgress(Math.round(progress * 1000f));
            loadingText.setText(Tr.t("ui_loading_scene", "Loading scene…") + " " + pct + "%");
            loadingBox.setVisibility(VISIBLE);
            loadingBox.bringToFront();
        });
    }

    public Activity activity() { return activity; }
    public Host host() { return host; }

    // =============================================================== layout

    /** Rebuild all bars (rotation, icon-size or language change). */
    public void build() {
        Context c = activity;
        PanelHost.Panel keepPanel = currentPanel();
        if (console != null) console.rebuild();
        if (logcat != null) logcat.rebuild();
        if (profiler != null) profiler.rebuild();
        if (bottomDock != null) {
            bottomDock.setDefaultHeight(Ui.dp(c, Ui.isLandscape(c) ? 240 : 260));
            bottomDock.refreshTabs();
        }
        chrome.removeAllViews();
        shields.clear();
        toolButtons.clear();
        railButtons.clear();
        railPanels.clear();
        leftDock = null;
        rightDock = null;
        filesDock = null;
        leftColumn = null;
        leftDockBtn = null;
        rightDockBtn = null;
        sceneTabsRow = null;
        boolean land = Ui.isLandscape(c);
        if (land) panels.hide();

        LinearLayout root = Ui.column(c);
        chrome.addView(root, Ui.match());

        root.addView(shield(buildTopBar(c, land), true), Ui.matchWrap());

        // middle: the LibGDX canvas remains visible through the transparent centre
        FrameLayout middle = new FrameLayout(c);
        root.addView(middle, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1));
        if (!land) attachAssetDrop(middle);
        if (land) {
            buildDockedWorkspace(c, middle, keepPanel);
        } else {
            // Portrait: the panel icons stay in a narrow rail on the right, while the editor
            // tools that used to live in the bottom bar get their own narrow rail on the left.
            // Each rail is scrollable and WRAP_CONTENT, so neither stretches across the viewport.
            LinearLayout panelsRail = buildRail(c);
            panelsRail.setGravity(Gravity.CENTER_HORIZONTAL);
            View panelScroll = wrapScroll(c, panelsRail, true);
            panelsRail.setLayoutParams(new FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT));
            FrameLayout.LayoutParams rlp = new FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.MATCH_PARENT);
            rlp.gravity = Gravity.END | Gravity.TOP;
            rlp.setMarginEnd(Ui.dp(c, 6));
            // Start below the floating top tools bar so it never covers the first icons.
            rlp.topMargin = Ui.dp(c, 42);
            rlp.bottomMargin = Ui.dp(c, 6);
            middle.addView(panelScroll, rlp);

            LinearLayout tools = buildTools(c, true);
            tools.setGravity(Gravity.CENTER_HORIZONTAL);
            View toolsScroll = wrapScroll(c, tools, true);
            tools.setLayoutParams(new FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT));
            FrameLayout.LayoutParams tlp = new FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.MATCH_PARENT);
            tlp.gravity = Gravity.START | Gravity.TOP;
            tlp.setMarginStart(Ui.dp(c, 6));
            // Same offset as the right rail: clear the floating top tools bar.
            tlp.topMargin = Ui.dp(c, 42);
            tlp.bottomMargin = Ui.dp(c, 6);
            middle.addView(toolsScroll, tlp);
        }

        runBar = shield(buildRunBar(c), false);
        runBarLp = new FrameLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        runBarLp.gravity = Gravity.TOP | Gravity.CENTER_HORIZONTAL;
        runBarLp.topMargin = 0;
        middle.addView(runBar, runBarLp);

        indexingChip = Ui.text(c, "  " + Tr.t("indexing", "Indexing files...") + "  ", 12, Ui.TEXT_2);
        indexingChip.setBackground(Ui.rounded(0xCC202328, Ui.dp(c, 12), Ui.BORDER, 1));
        indexingChip.setPadding(Ui.dp(c, 8), Ui.dp(c, 4), Ui.dp(c, 8), Ui.dp(c, 4));
        indexingChip.setVisibility(GONE);
        FrameLayout.LayoutParams ilp = new FrameLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        ilp.gravity = Gravity.TOP | Gravity.CENTER_HORIZONTAL;
        ilp.topMargin = Ui.dp(c, 48);
        middle.addView(indexingChip, ilp);

        if (bottomDock != null) bottomDock.setBottomInset(0);
        layoutConsoles(land);
        middle.post(() -> {
            if (bottomDock == null) return;
            int gap = root.getHeight() - middle.getBottom();
            bottomDock.setBottomInset(Math.max(0, gap));
        });
        panels.refreshLayout();
        refreshTabs();
        updateToolSelection();
        updateRailSelection();
        refreshUndoRedo();
        applyRemoteLock();
    }

    /** Landscape: persistent  docks around a transparent central viewport. */
    private void buildDockedWorkspace(Context c, FrameLayout middle, PanelHost.Panel keep) {
        int screen = getResources().getDisplayMetrics().widthPixels;
        int density = Math.max(1, (int) getResources().getDisplayMetrics().density);
        int widthDp = screen / density;
        boolean twoDocks = widthDp >= 600;
        int leftWidth = Math.min(Ui.dp(c, 220), Math.max(Ui.dp(c, 168), Math.round(screen * 0.24f)));
        int rightWidth = Math.min(Ui.dp(c, 300), Math.max(Ui.dp(c, 210), Math.round(screen * 0.30f)));
        int savedLeft = Ui.prefs(c).getInt("editor_dock_left_dp", 0);
        int savedRight = Ui.prefs(c).getInt("editor_dock_right_dp", 0);
        if (savedLeft > 0) leftWidth = Ui.dp(c, savedLeft);
        if (savedRight > 0) rightWidth = Ui.dp(c, savedRight);
        int minLeft = Ui.dp(c, 140), minRight = Ui.dp(c, 160), minViewport = Ui.dp(c, 120);
        if (!twoDocks) {
            leftWidth = savedLeft > 0 ? leftWidth : Math.min(Ui.dp(c, 230), Math.max(Ui.dp(c, 190), Math.round(screen * 0.34f)));
            rightWidth = 0;
        }
        leftWidth = Math.max(minLeft, Math.min(leftWidth, screen - rightWidth - minViewport));
        if (twoDocks) rightWidth = Math.max(minRight, Math.min(rightWidth, screen - leftWidth - minViewport));
        LinearLayout row = Ui.row(c);
        middle.addView(row, Ui.match());

        Runnable leftSize = () -> { syncLeftColumnVisibility(); layoutConsoles(Ui.isLandscape(activity)); updateWorkspaceButtons(); syncGizmoInset(); };
        if (twoDocks) {
            leftDock = new DockHost(c, false);
            leftDock.setStacked(true);
            leftDock.add(elements);
            leftDock.setExpandedWidth(leftWidth);
            leftDock.setOnSizeChanged(leftSize);

            filesDock = new DockHost(c, false);
            filesDock.setStacked(true);
            filesDock.setPrefKey("editor_dock_files_open_v2");
            filesDock.add(files);
            filesDock.add(fileSystem);
            filesDock.add(modelStudio);
            filesDock.setExpandedWidth(leftWidth);
            filesDock.setOnSizeChanged(leftSize);
            final Runnable collapseLeftColumn = () -> {
                if (leftDock != null) leftDock.setCollapsed(true);
                if (filesDock != null) filesDock.setCollapsed(true);
            };
            leftDock.setCollapseGroup(collapseLeftColumn);
            filesDock.setCollapseGroup(collapseLeftColumn);

            leftColumn = Ui.row(c);
            leftColumn.setBackgroundColor(Ui.SURFACE);
            leftColumnWidth = leftWidth;
            leftCollapsedRail = Ui.column(c);
            leftCollapsedRail.setGravity(Gravity.CENTER_HORIZONTAL);
            leftCollapsedRail.setPadding(0, Ui.dp(c, 1), 0, Ui.dp(c, 1));
            leftCollapsedRail.setBackgroundColor(Ui.SURFACE_2);
            ImageView expandRail = Ui.iconButton(c, R.drawable.ic_lumina_chevron_right,
                    Tr.t("ui_expand", "Expand panel"), v -> {
                        if (leftDock != null) leftDock.setCollapsed(false);
                        if (filesDock != null) filesDock.setCollapsed(false);
                    });
            expandRail.setImageTintList(ColorStateList.valueOf(Ui.ACCENT));
            expandRail.setPadding(Ui.dp(c, 4), Ui.dp(c, 4), Ui.dp(c, 4), Ui.dp(c, 4));
            leftCollapsedRail.addView(expandRail, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, Ui.dp(c, 32)));
            View railDivider = new View(c);
            railDivider.setBackgroundColor(Ui.BORDER);
            leftCollapsedRail.addView(railDivider, Ui.margins(new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, Math.max(1, Ui.dp(c, 0.7f))), c, 3, 1, 3, 1));
            ImageView sceneRail = Ui.iconButton(c, R.drawable.ic_lumina_layers, Tr.t("ui_scene_tab", "Scene"), v -> {
                leftDock.setCollapsed(false);
                PanelHost.Panel last = leftDock.selected();
                leftDock.show(last != null ? last : elements);
            });
            sceneRail.setPadding(Ui.dp(c, 4), Ui.dp(c, 4), Ui.dp(c, 4), Ui.dp(c, 4));
            leftCollapsedRail.addView(sceneRail, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, Ui.dp(c, 28)));
            ImageView filesRail = Ui.iconButton(c, R.drawable.ic_lumina_folder, Tr.t("ui_import_tab", "Import"), v -> {
                filesDock.setCollapsed(false);
                PanelHost.Panel last = filesDock.selected();
                filesDock.show(last != null ? last : files);
            });
            filesRail.setPadding(Ui.dp(c, 4), Ui.dp(c, 4), Ui.dp(c, 4), Ui.dp(c, 4));
            leftCollapsedRail.addView(filesRail, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, Ui.dp(c, 28)));
            ImageView modelsRail = Ui.iconButton(c, R.drawable.ic_lumina_view3d, Tr.t("ui_model_studio", "Model Studio"), v -> {
                filesDock.setCollapsed(false);
                filesDock.show(modelStudio);
            });
            modelsRail.setPadding(Ui.dp(c, 4), Ui.dp(c, 4), Ui.dp(c, 4), Ui.dp(c, 4));
            leftCollapsedRail.addView(modelsRail, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, Ui.dp(c, 28)));
            leftCollapsedRail.setVisibility(GONE);
            leftColumn.addView(leftCollapsedRail, new LinearLayout.LayoutParams(Ui.dp(c, 28), ViewGroup.LayoutParams.MATCH_PARENT));
            leftDocks = Ui.column(c);
            leftDocks.setBackgroundColor(Ui.SURFACE);
            leftDocks.addView(leftDock, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));
            leftSplit = new View(c);
            leftSplit.setBackgroundColor(Ui.BORDER);
            leftDocks.addView(leftSplit, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, Math.max(1, Ui.dp(c, 0.7f))));
            leftDocks.addView(filesDock, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1.25f));
            leftColumn.addView(leftDocks, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1f));
            row.addView(leftColumn, new LinearLayout.LayoutParams(leftWidth, ViewGroup.LayoutParams.MATCH_PARENT));

            leftResizer = leftColumnResizer(c, minLeft, screen - rightWidth - minViewport);
            row.addView(leftResizer, new LinearLayout.LayoutParams(Ui.dp(c, 16), ViewGroup.LayoutParams.MATCH_PARENT));
        } else {
            leftDock = new DockHost(c, false);
            leftDock.add(elements);
            leftDock.add(files);
            leftDock.add(fileSystem);
            leftDock.add(modelStudio);
            leftDock.add(tileMap);
            leftDock.add(properties);
            leftDock.add(events);
            leftDock.add(groups);
            leftDock.add(animation);
            leftDock.add(timeline);
            leftDock.add(variables);
            leftDock.add(joints);
            leftDock.add(history);
            leftDock.add(plugins);
            leftDock.add(projectSettings);
            leftDock.setExpandedWidth(leftWidth);
            leftDock.setOnSizeChanged(leftSize);
            row.addView(leftDock, new LinearLayout.LayoutParams(leftWidth, ViewGroup.LayoutParams.MATCH_PARENT));

            row.addView(dockResizer(c, leftDock, minLeft, screen - rightWidth - minViewport, true),
                    new LinearLayout.LayoutParams(Ui.dp(c, 16), ViewGroup.LayoutParams.MATCH_PARENT));
        }

        FrameLayout viewport = new FrameLayout(c);
        row.addView(viewport, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1f));
        attachAssetDrop(viewport);

        if (twoDocks) {
            rightDock = new DockHost(c, true);
            rightDock.add(properties);
            rightDock.add(events);
            rightDock.add(groups);
            rightDock.add(animation);
            rightDock.add(timeline);
            rightDock.add(variables);
            rightDock.add(joints);
            rightDock.add(history);
            rightDock.add(plugins);
            rightDock.add(tileMap);
            rightDock.add(projectSettings);
            rightDock.setExpandedWidth(rightWidth);
            rightDock.setOnSizeChanged(() -> { syncRightDockVisibility(); layoutConsoles(Ui.isLandscape(activity)); updateWorkspaceButtons(); syncGizmoInset(); });

            rightResizer = dockResizer(c, rightDock, minRight, screen - leftWidth - minViewport, false);
            row.addView(rightResizer, new LinearLayout.LayoutParams(Ui.dp(c, 16), ViewGroup.LayoutParams.MATCH_PARENT));
            row.addView(rightDock, new LinearLayout.LayoutParams(rightWidth, ViewGroup.LayoutParams.MATCH_PARENT));
        }

        leftDock.restoreOrder();
        if (filesDock != null) filesDock.restoreOrder();
        if (rightDock != null) rightDock.restoreOrder();
        leftDock.show(elements);
        if (filesDock != null) filesDock.show(files);
        if (rightDock != null) rightDock.show(keep != null && rightDock.has(keep) ? keep : properties);
        boolean leftOpen = Ui.prefs(c).getBoolean("editor_dock_left_open_v2", true);
        leftDock.setCollapsed(!leftOpen);
        if (filesDock != null) filesDock.setCollapsed(!Ui.prefs(c).getBoolean("editor_dock_files_open_v2", leftOpen));
        if (rightDock != null) rightDock.setCollapsed(!Ui.prefs(c).getBoolean("editor_dock_right_open_v2", true));
        syncSideDockVisibility();
        updateWorkspaceButtons();
        post(this::syncGizmoInset);
    }

    /** Shows a compact icon rail whenever a left dock is collapsed, so it can always be reopened. */
    private void syncLeftColumnVisibility() {
        if (leftColumn == null) return;
        boolean leftCollapsed = leftDock == null || leftDock.isCollapsed();
        boolean filesCollapsed = filesDock == null || filesDock.isCollapsed();
        boolean allCollapsed = leftCollapsed && filesCollapsed;
        boolean showRail = leftCollapsed || filesCollapsed;
        leftColumn.setVisibility(VISIBLE);
        if (leftDocks != null) leftDocks.setVisibility(allCollapsed ? GONE : VISIBLE);
        boolean showSplit = !leftCollapsed && !filesCollapsed;
        if (leftSplit != null) leftSplit.setVisibility(showSplit ? VISIBLE : GONE);
        if (leftCollapsedRail != null) leftCollapsedRail.setVisibility(showRail ? VISIBLE : GONE);
        if (leftResizer != null) leftResizer.setVisibility(allCollapsed ? GONE : VISIBLE);
        LinearLayout.LayoutParams lp = leftColumn.getLayoutParams() instanceof LinearLayout.LayoutParams
                ? (LinearLayout.LayoutParams) leftColumn.getLayoutParams() : null;
        if (lp != null) {
            int rail = Ui.dp(getContext(), 28);
            int dockWidth = leftColumnWidth > 0 ? leftColumnWidth : Ui.dp(getContext(), 200);
            int width = allCollapsed ? rail : dockWidth + (showRail ? rail : 0);
            if (lp.width != width) {
                lp.width = width;
                leftColumn.setLayoutParams(lp);
            }
        }
    }

    private void syncRightDockVisibility() {
        if (rightDock == null) return;
        boolean collapsed = rightDock.isCollapsed();
        if (rightResizer != null) rightResizer.setVisibility(collapsed ? GONE : VISIBLE);
    }

    private void syncSideDockVisibility() {
        syncLeftColumnVisibility();
        syncRightDockVisibility();
    }

    /** Keeps the orientation gizmo clear of the right dock (and the top tools row). */
    private void syncGizmoInset() {
        if (!Bridge.ready()) return;
        int inset = 0;
        if (rightDock != null && rightDock.getVisibility() == View.VISIBLE && rightDock.getWidth() > 0)
            inset = rightDock.getWidth() + Ui.dp(activity, 10);
        final int px = inset;
        Bridge.gl(() -> {
            if (Bridge.editor() != null && Bridge.editor().get3D() != null) Bridge.editor().get3D().gizmoRightInset = px;
        });
    }

    /** Assets dragged from the Files panel can be dropped on the viewport. */
    private void attachAssetDrop(View target) {
        target.setOnDragListener((v, e) -> {
            int action = e.getAction();
            if (action == android.view.DragEvent.ACTION_DRAG_STARTED)
                return e.getClipDescription() != null && "lumina-asset".contentEquals(e.getClipDescription().getLabel());
            if (action == android.view.DragEvent.ACTION_DRAG_ENTERED) { v.setAlpha(0.94f); return true; }
            if (action == android.view.DragEvent.ACTION_DRAG_EXITED) { v.setAlpha(1f); return true; }
            if (action == android.view.DragEvent.ACTION_DRAG_ENDED) { v.setAlpha(1f); return true; }
            if (action == android.view.DragEvent.ACTION_DROP) {
                v.setAlpha(1f);
                Object local = e.getLocalState();
                java.io.File f = local instanceof java.io.File ? (java.io.File) local : null;
                if (f == null) f = assetFromClip(e.getClipData());
                if (f != null) dropAsset(f);
                return true;
            }
            return false;
        });
    }

    /** Clip text/URI can be null or malformed on drops from other apps; never crash the editor because of it. */
    private static java.io.File assetFromClip(android.content.ClipData clip) {
        if (clip == null) return null;
        try {
            int count = clip.getItemCount();
            for (int idx = 0; idx < count; idx++) {
                android.content.ClipData.Item item = clip.getItemAt(idx);
                if (item == null) continue;
                CharSequence text = item.getText();
                if (text != null) {
                    String path = text.toString().trim();
                    if (!path.isEmpty()) return new java.io.File(path);
                }
                android.net.Uri uri = item.getUri();
                if (uri != null && "file".equals(uri.getScheme())) {
                    String path = uri.getPath();
                    if (path != null && !path.trim().isEmpty()) return new java.io.File(path);
                }
            }
        } catch (RuntimeException ignored) {
        }
        return null;
    }

    private void dropAsset(java.io.File f) {
        final java.io.File file = f;
        final String name = f.getName().toLowerCase(java.util.Locale.ROOT);
        Bridge.query(() -> Bridge.editor() == null ? null : Bridge.editor().getProject().getPath(), project -> {
            if (project == null) return;
            java.io.File prefabs = new java.io.File(project, "prefabs");
            String pp = prefabs.getAbsolutePath();
            String fp = file.getAbsolutePath();
            if (fp.startsWith(pp + java.io.File.separator) && name.endsWith(".prefab")) {
                String rel = fp.substring(pp.length() + 1);
                rel = rel.substring(0, rel.length() - ".prefab".length()).replace(java.io.File.separatorChar, '/');
                com.lumina.engine.ui.PrefabUi.addToScene(this, rel);
                return;
            }
            if (com.lumina.engine.ui.FilePickerDialog.isModel(name)) {
                files.addModelToScene(activity, file);
                return;
            }
            if (com.lumina.engine.ui.FilePickerDialog.isImage(name)) {
                java.io.File images = new java.io.File(project, "images");
                String base = images.getAbsolutePath();
                final String rel = fp.startsWith(base) ? fp.substring(base.length()).replace(java.io.File.separatorChar, '/') : "/" + file.getName();
                Bridge.gl(() -> {
                    if (Bridge.editor() != null && Bridge.editor().getSelectedActor() instanceof com.lumina.engine.editor.items.Editor3DItem) {
                        com.lumina.engine.editor.ui.sub.PropertyEditing.applyImage(Bridge.app(), "Texture", rel);
                        Ui.ui(() -> Ui.toast(activity, Tr.t("ui_texture_applied", "Texture applied")));
                    } else {
                        Ui.ui(() -> Ui.toast(activity, Tr.t("ui_drop_select_3d", "Select a 3D element first")));
                    }
                });
            }
        });
    }

    private View dockResizer(Context c, DockHost dock, int min, int max, boolean left) {
        FrameLayout handle = new FrameLayout(c);
        View line = new View(c);
        line.setBackgroundColor(Ui.BORDER);
        FrameLayout.LayoutParams lineLp = new FrameLayout.LayoutParams(Math.max(2, Ui.dp(c, 2f)), ViewGroup.LayoutParams.MATCH_PARENT);
        lineLp.gravity = Gravity.CENTER_HORIZONTAL;
        handle.addView(line, lineLp);
        handle.setClickable(true);
        final int[] start = new int[2];
        handle.setOnTouchListener((v, e) -> {
            switch (e.getActionMasked()) {
                case android.view.MotionEvent.ACTION_DOWN:
                    if (dock.isCollapsed()) return false;
                    start[0] = Math.round(e.getRawX());
                    start[1] = ((LinearLayout.LayoutParams) dock.getLayoutParams()).width;
                    return true;
                case android.view.MotionEvent.ACTION_MOVE: {
                    int dx = Math.round(e.getRawX()) - start[0];
                    int width = left ? start[1] + dx : start[1] - dx;
                    width = Math.max(min, Math.min(max, width));
                    LinearLayout.LayoutParams lp = (LinearLayout.LayoutParams) dock.getLayoutParams();
                    lp.width = width;
                    dock.setLayoutParams(lp);
                    dock.setExpandedWidth(width);
                    layoutConsoles(Ui.isLandscape(activity));
                    return true;
                }
                case android.view.MotionEvent.ACTION_UP:
                case android.view.MotionEvent.ACTION_CANCEL: {
                    int width = ((LinearLayout.LayoutParams) dock.getLayoutParams()).width;
                    Ui.prefs(c).edit().putInt(left ? "editor_dock_left_dp" : "editor_dock_right_dp",
                            Math.round(width / c.getResources().getDisplayMetrics().density)).apply();
                    layoutConsoles(Ui.isLandscape(activity));
                    return true;
                }
                default:
                    return false;
            }
        });
        return handle;
    }

    private View leftColumnResizer(Context c, int min, int max) {
        FrameLayout handle = new FrameLayout(c);
        View line = new View(c);
        line.setBackgroundColor(Ui.BORDER);
        FrameLayout.LayoutParams lineLp = new FrameLayout.LayoutParams(Math.max(2, Ui.dp(c, 2f)), ViewGroup.LayoutParams.MATCH_PARENT);
        lineLp.gravity = Gravity.CENTER_HORIZONTAL;
        handle.addView(line, lineLp);
        handle.setClickable(true);
        final int[] start = new int[2];
        handle.setOnTouchListener((v, e) -> {
            if (leftColumn == null || leftDock == null) return false;
            switch (e.getActionMasked()) {
                case android.view.MotionEvent.ACTION_DOWN:
                    if (leftDock.isCollapsed() && (filesDock == null || filesDock.isCollapsed())) return false;
                    start[0] = Math.round(e.getRawX());
                    start[1] = ((LinearLayout.LayoutParams) leftColumn.getLayoutParams()).width;
                    return true;
                case android.view.MotionEvent.ACTION_MOVE: {
                    int dx = Math.round(e.getRawX()) - start[0];
                    int total = Math.max(min, Math.min(max, start[1] + dx));
                    int rail = leftCollapsedRail != null && leftCollapsedRail.getVisibility() == VISIBLE
                            ? Ui.dp(c, 28) : 0;
                    int width = Math.max(min, total - rail);
                    LinearLayout.LayoutParams lp = (LinearLayout.LayoutParams) leftColumn.getLayoutParams();
                    lp.width = width + rail;
                    leftColumn.setLayoutParams(lp);
                    leftColumnWidth = width;
                    leftDock.setExpandedWidth(width);
                    if (filesDock != null) filesDock.setExpandedWidth(width);
                    layoutConsoles(Ui.isLandscape(activity));
                    return true;
                }
                case android.view.MotionEvent.ACTION_UP:
                case android.view.MotionEvent.ACTION_CANCEL: {
                    int rail = leftCollapsedRail != null && leftCollapsedRail.getVisibility() == VISIBLE
                            ? Ui.dp(c, 28) : 0;
                    int width = Math.max(min, ((LinearLayout.LayoutParams) leftColumn.getLayoutParams()).width - rail);
                    leftColumnWidth = width;
                    Ui.prefs(c).edit().putInt("editor_dock_left_dp",
                            Math.round(width / c.getResources().getDisplayMetrics().density)).apply();
                    layoutConsoles(Ui.isLandscape(activity));
                    return true;
                }
                default:
                    return false;
            }
        });
        return handle;
    }

    private void layoutConsoles(boolean land) {
        int left = 0;
        if (land) {
            if (leftColumn != null && leftColumn.getVisibility() == VISIBLE && leftColumn.getLayoutParams() instanceof LinearLayout.LayoutParams)
                left = ((LinearLayout.LayoutParams) leftColumn.getLayoutParams()).width;
            else if (leftDock != null && leftDock.getLayoutParams() instanceof LinearLayout.LayoutParams)
                left = ((LinearLayout.LayoutParams) leftDock.getLayoutParams()).width;
        }
        int right = land && rightDock != null && rightDock.getLayoutParams() instanceof LinearLayout.LayoutParams
                ? ((LinearLayout.LayoutParams) rightDock.getLayoutParams()).width : 0;
        if (bottomDock != null) bottomDock.setDockInsets(left, right);
        if (runBar != null && runBarLp != null) {
            runBarLp.leftMargin = 0;
            runBarLp.rightMargin = 0;
            runBar.setLayoutParams(runBarLp);
            runBar.bringToFront();
        }
    }

    /** Opens the AI panel on its "API" tab (used when an error is sent to the in-editor assistant). */
    public void showAiApi() {
        aiHub.select(ai);
        showPanel(aiHub);
    }

    /** Wraps a bar so it can be dimmed and made untouchable while an AI is working. */
    private View shield(View v, boolean matchWidth) {
        FrameLayout f = new FrameLayout(activity);
        f.addView(v, new FrameLayout.LayoutParams(matchWidth ? ViewGroup.LayoutParams.MATCH_PARENT : ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        View s = new View(activity);
        s.setBackgroundColor(0x99101216);
        s.setClickable(true);
        s.setVisibility(GONE);
        s.setOnClickListener(x -> Ui.toast(activity, Tr.t("rc_locked_toast", "The AI is working. Press “Take control” to edit.")));
        f.addView(s, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        shields.add(s);
        return f;
    }

    /** UI thread: reflect "an AI is working" (dim the editing bars, only files stay open) and the connection state on the rail icon. */
    private void applyRemoteLock() {
        Ui.ui(() -> {
            boolean locked = com.lumina.engine.remote.RemoteSession.isLocked();
            for (View s : shields) s.setVisibility(locked ? VISIBLE : GONE);
            for (int i = 0; i < railButtons.size(); i++) {
                PanelHost.Panel p = railPanels.get(i);
                boolean allowed = !locked || p == files || p == aiHub;
                railButtons.get(i).setAlpha(allowed ? 1f : 0.35f);
                if (p == aiHub) {
                    boolean on = com.lumina.engine.remote.RemoteClient.get().state() == com.lumina.engine.remote.RemoteClient.State.CONNECTED;
                    railButtons.get(i).setImageTintList(ColorStateList.valueOf(on ? Ui.SUCCESS : Ui.TEXT));
                }
            }
            if (locked) {
                PanelHost.Panel cur = currentPanel();
                if (cur != null && cur != files && cur != aiHub) hidePanels();
            }
            if (remote != null) remote.refresh();
        });
    }

    private View wrapScroll(Context c, LinearLayout content, boolean vertical) {
        ViewGroup scroll = vertical ? new ScrollView(c) : new HorizontalScrollView(c);
        if (scroll instanceof ScrollView) ((ScrollView) scroll).setVerticalScrollBarEnabled(false);
        else ((HorizontalScrollView) scroll).setHorizontalScrollBarEnabled(false);
        scroll.setClipToPadding(false);
        scroll.addView(content);
        return scroll;
    }

    private LinearLayout bar(Context c) {
        LinearLayout b = Ui.row(c);
        b.setBackgroundColor(0xF0181A1E);
        b.setPadding(Ui.dp(c, 3), Ui.dp(c, 1), Ui.dp(c, 3), Ui.dp(c, 1));
        b.setMinimumHeight(Ui.dp(c, 32));
        b.setClickable(true);
        return b;
    }

    private LinearLayout buildTopBar(Context c, boolean land) {
        LinearLayout top = bar(c);
        final boolean pm = inPrefabMode();
        ImageView back = Ui.iconButton(c, R.drawable.ic_lumina_arrow_back, pm ? Tr.t("prefab_leave", "Leave prefab") : Tr.t("exit", "Exit"), v -> exitProject());
        back.setScaleX(Ui.isRtl(c) ? -1 : 1);
        Tut.tag(back, "top:exit");
        top.addView(back);

        ImageView brandIcon = new ImageView(c);
        brandIcon.setImageResource(R.mipmap.ic_launcher);
        brandIcon.setLayoutParams(new LinearLayout.LayoutParams(Ui.dp(c, 16), Ui.dp(c, 16)));
        top.addView(brandIcon);

        LinearLayout titleBox = Ui.column(c);
        titleBox.setPadding(Ui.dp(c, 5), 0, Ui.dp(c, 5), 0);
        TextView brand = Ui.text(c, "Nebulon", 12, Ui.TEXT);
        brand.setTypeface(Typeface.DEFAULT_BOLD);
        brand.setMaxLines(1);
        titleBox.addView(brand);
        titleView = Ui.text(c, "", 9.5f, Ui.TEXT_2);
        titleView.setMaxLines(1);
        titleBox.addView(titleView);
        if (pm) {
            titleView.setTextColor(PrefabUi.COLOR);
            titleView.setEllipsize(android.text.TextUtils.TruncateAt.END);
            top.addView(titleBox, Ui.weight(1));
            tabsRow = null;
        } else {
            tabsRow = null;
            scenesHolder = null;
        }
        if (land && !pm) {
            LinearLayout branch = Ui.row(c);
            branch.setGravity(Gravity.CENTER_VERTICAL);
            branch.setBackground(Ui.rounded(Ui.SURFACE_2, Ui.dp(c, 14), Ui.BORDER, Ui.dp(c, 1)));
            branch.setPadding(Ui.dp(c, 7), Ui.dp(c, 2), Ui.dp(c, 8), Ui.dp(c, 2));
            branch.addView(Ui.smallIcon(c, R.drawable.ic_lumina_git, Ui.ACCENT, 14));
            TextView branchName = Ui.text(c, "main", 11, Ui.TEXT_2);
            branchName.setPadding(Ui.dp(c, 5), 0, 0, 0);
            branch.addView(branchName);
            top.addView(branch, Ui.margins(new LinearLayout.LayoutParams(-2, Ui.dp(c, 20)), c, 0, 0, 4, 0));
        }
        if (!pm) {
            // scene / editor tools live with the logo and branch instead of a second row that shrank the viewport
            LinearLayout quick = Ui.row(c);
            quick.setGravity(Gravity.CENTER_VERTICAL);
            quick.setPadding(Ui.dp(c, 2), 0, Ui.dp(c, 2), 0);
            addSceneTools(c, quick);
            if (land) {
                quick.addView(gap(c, false));
                addEditorTools(c, quick, false);
            }
            View quickScroll = wrapScroll(c, quick, false);
            quickScroll.setMinimumWidth(0);
            top.addView(quickScroll, new LinearLayout.LayoutParams(0, Ui.dp(c, 30), 1f));
        }
        undoBtn = Ui.iconButton(c, R.drawable.ic_lumina_undo, Tr.t("undo", "Undo"), v -> Bridge.gl(() -> Bridge.controls().actionUndo()));
        redoBtn = Ui.iconButton(c, R.drawable.ic_lumina_redo, Tr.t("redo", "Redo"), v -> Bridge.gl(() -> Bridge.controls().actionRedo()));
        Tut.tag(undoBtn, "top:undo");
        Tut.tag(redoBtn, "top:redo");
        top.addView(undoBtn);
        top.addView(redoBtn);
        if (land && !pm) {
            ImageView more = Ui.iconButton(c, R.drawable.ic_lumina_more, Tr.t("ui_more", "More"), v -> showMoreMenu(v));
            top.addView(more);
        }
        if (pm) {
            top.addView(Ui.button(c, R.drawable.ic_lumina_close, Tr.t("cancel", "Cancel"), false, v -> cancelPrefab()),
                    Ui.margins(new LinearLayout.LayoutParams(-2, Ui.dp(c, 32)), c, 4, 0, 2, 0));
            top.addView(Ui.button(c, R.drawable.ic_lumina_check, Tr.t("save", "Save"), true, v -> savePrefab()),
                    Ui.margins(new LinearLayout.LayoutParams(-2, Ui.dp(c, 32)), c, 2, 0, 4, 0));
            return top;
        }
        ImageView save = Ui.iconButton(c, R.drawable.ic_lumina_save, Tr.t("save", "Save"), v -> save());
        Tut.tag(save, "top:save");
        top.addView(save);
        return top;
    }

    // =============================================================== workspace bar

    /** Compact floating editor bar, centered over the viewport (never full width). */
    private LinearLayout buildRunBar(Context c) {
        LinearLayout bar = Ui.row(c);
        bar.setGravity(Gravity.CENTER_VERTICAL);
        bar.setBackground(Ui.rounded(0xE61A1D22, Ui.dp(c, 14), Ui.BORDER, 1));
        bar.setPadding(Ui.dp(c, 4), Ui.dp(c, 2), Ui.dp(c, 4), Ui.dp(c, 2));
        bar.setClickable(true);

        bar.addView(compactIconButton(c, R.drawable.ic_lumina_search, Tr.t("ui_quick_open", "Buscar"), v -> showCommandPalette()));
        mode2DBtn = barButton(c, R.drawable.ic_lumina_layer2d, Tr.t("ui_mode_2d", "2D"), v -> setEditorLayer(true));
        mode25DBtn = barButton(c, R.drawable.ic_lumina_layers, Tr.t("ui_mode_25d", "2.5D"), v -> setEditorView(25));
        mode3DBtn = barButton(c, R.drawable.ic_lumina_cube, Tr.t("ui_mode_3d", "3D"), v -> setEditorView(3));
        bar.addView(mode2DBtn);
        bar.addView(mode25DBtn);
        bar.addView(mode3DBtn);
        bar.addView(barButton(c, R.drawable.ic_lumina_script, Tr.t("ui_mode_script", "Script"), v -> openScript()));
        bar.addView(barButton(c, R.drawable.ic_lumina_gamepad, Tr.t("ui_mode_game", "Juego"), this::showGameMenu));

        View sep = new View(c);
        sep.setBackgroundColor(Ui.BORDER);
        LinearLayout.LayoutParams sepLp = new LinearLayout.LayoutParams(Math.max(1, Ui.dp(c, 0.7f)), Ui.dp(c, 17));
        sepLp.setMargins(Ui.dp(c, 3), 0, Ui.dp(c, 3), 0);
        bar.addView(sep, sepLp);

        runPlayBtn = runButton(c, R.drawable.ic_lumina_play, Tr.t("ui_play", "Ejecutar"), v -> runPlay());
        runPauseBtn = runButton(c, R.drawable.ic_lumina_pause, Tr.t("ui_pause", "Pausar"), v -> togglePause());
        runStopBtn = runButton(c, R.drawable.ic_lumina_stop, Tr.t("ui_stop", "Detener"), v -> stopGame());
        runRestartBtn = runButton(c, R.drawable.ic_lumina_refresh, Tr.t("ui_restart", "Reiniciar"), v -> restartGame());
        Tut.tag(runPlayBtn, "top:play");
        bar.addView(runPlayBtn);
        bar.addView(runPauseBtn);
        bar.addView(runStopBtn);
        bar.addView(runRestartBtn);

        refreshModeButtons();
        refreshRunButtons();
        return bar;
    }

    /** Small square icon button used by the floating bar (the search stays deliberately slim). */
    private ImageView compactIconButton(Context c, int icon, String label, View.OnClickListener click) {
        ImageView b = Ui.iconButton(c, icon, label, click);
        int size = Ui.dp(c, 22);
        b.setPadding(Ui.dp(c, 2), Ui.dp(c, 2), Ui.dp(c, 2), Ui.dp(c, 2));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(size, size);
        lp.setMargins(Ui.dp(c, 0), 0, Ui.dp(c, 1), 0);
        b.setLayoutParams(lp);
        return b;
    }

    private LinearLayout barButton(Context c, int icon, String label, View.OnClickListener click) {
        LinearLayout b = Ui.row(c);
        b.setGravity(Gravity.CENTER_VERTICAL);
        b.setPadding(Ui.dp(c, 4), 0, Ui.dp(c, 4), 0);
        b.setMinimumHeight(Ui.dp(c, 23));
        b.setBackground(Ui.toggleBg(c));
        b.setClickable(true);
        b.setOnClickListener(click);
        b.addView(Ui.smallIcon(c, icon, Ui.TEXT_2, 12));
        TextView text = Ui.text(c, label, 9.5f, Ui.TEXT_2);
        text.setMaxLines(1);
        text.setPadding(Ui.dp(c, 3), 0, 0, 0);
        b.addView(text);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, Ui.dp(c, 23));
        lp.setMargins(0, 0, Ui.dp(c, 1), 0);
        b.setLayoutParams(lp);
        return b;
    }

    private ImageView runButton(Context c, int icon, String label, View.OnClickListener click) {
        ImageView b = Ui.iconButton(c, icon, label, click);
        int size = Ui.dp(c, 26);
        int glyph = Ui.dp(c, 14);
        int pad = Math.max(0, (size - glyph) / 2);
        b.setPadding(pad, pad, pad, pad);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(size, size);
        lp.setMargins(Ui.dp(c, 1), 0, Ui.dp(c, 1), 0);
        b.setLayoutParams(lp);
        return b;
    }

    private void setBarSelected(LinearLayout b, boolean on) {
        if (b == null) return;
        b.setSelected(on);
        for (int i = 0; i < b.getChildCount(); i++) {
            View child = b.getChildAt(i);
            int color = on ? Ui.ACCENT : Ui.TEXT_2;
            if (child instanceof TextView) ((TextView) child).setTextColor(color);
            else if (child instanceof ImageView) ((ImageView) child).setImageTintList(ColorStateList.valueOf(color));
        }
    }

    private void refreshModeButtons() {
        if (mode2DBtn == null || mode25DBtn == null || mode3DBtn == null || !Bridge.ready()) return;
        Bridge.query(() -> {
            LibgdxEditor e = Bridge.editor();
            if (e == null) return null;
            boolean is3d = e.is3DScene() || e.is25DScene();
            boolean edit2d = e.get3D() != null && e.get3D().edit2D;
            boolean flat = e.get3D() != null && e.get3D().pitch == 0 && e.get3D().yaw == 0;
            return new int[]{is3d ? 1 : 0, edit2d ? 1 : 0, flat ? 1 : 0};
        }, st -> {
            if (st == null) return;
            boolean is3d = st[0] == 1, edit2d = st[1] == 1, flat = st[2] == 1;
            boolean twoD = !is3d || edit2d;
            boolean twoFive = is3d && !edit2d && flat;
            boolean threeD = is3d && !edit2d && !flat;
            setBarSelected(mode2DBtn, twoD);
            setBarSelected(mode25DBtn, twoFive);
            setBarSelected(mode3DBtn, threeD);
            // 2.5D / 3D stay tappable in 2D scenes: the editor offers to convert or create a 3D scene.
            mode25DBtn.setAlpha(1f);
            mode3DBtn.setAlpha(1f);
        });
    }

    private void setEditorLayer(boolean twoD) {
        applyEditorLayer(twoD, true);
    }

    private void applyEditorLayer(boolean twoD, boolean allowOffer) {
        if (!Bridge.ready()) return;
        Bridge.query(() -> {
            LibgdxEditor e = Bridge.editor();
            if (e == null) return null;
            if (twoD) {
                if (e.get3D() != null) e.get3D().setEdit2D(true);
                return 1;
            }
            if (!e.is3DScene() && !e.is25DScene()) return 0;
            if (e.get3D() != null) e.get3D().setEdit2D(false);
            return 1;
        }, result -> {
            if (result == null) return;
            if (result == 0) {
                if (allowOffer) offer3DConversion(activity, () -> applyEditorLayer(twoD, false));
                else Ui.toast(activity, Tr.t("ui_scene_2d_only", "Esta escena es 2D"));
                return;
            }
            refreshModeButtons();
            refresh3DButtons();
        });
    }

    /** 2.5D = straight-on orthographic 3D view; 3D = perspective 3D world. */
    private void setEditorView(int view) {
        applyEditorView(view, true);
    }

    private void applyEditorView(int view, boolean allowOffer) {
        if (!Bridge.ready()) return;
        Bridge.query(() -> {
            LibgdxEditor e = Bridge.editor();
            if (e == null) return null;
            if (!e.is3DScene() && !e.is25DScene()) return 2;
            if (e.get3D() == null) return 0;
            com.lumina.engine.editor.three.Editor3D v = e.get3D();
            v.setEdit2D(false);
            if (view == 25) {
                v.setOrthographic(true);
                v.viewFrontFlat();
            } else {
                v.setOrthographic(false);
                v.viewPerspective();
            }
            return 1;
        }, ok -> {
            if (ok == null) return;
            if (ok == 2) {
                if (allowOffer) offer3DConversion(activity, () -> applyEditorView(view, false));
                else Ui.toast(activity, Tr.t("ui_scene_2d_only", "Esta escena es 2D"));
                return;
            }
            if (ok == 0) {
                Ui.toast(activity, Tr.t("ui_scene_3d_unavailable", "No se pudo abrir la vista 3D"));
                return;
            }
            refreshModeButtons();
            refresh3DButtons();
        });
    }

    /**
     * Runs {@code onReady} immediately in a 3D / 2.5D scene. In a 2D scene it offers to convert the
     * current scene (keeping its 2D elements as a layer) or to create a new 3D scene instead.
     */
    public void offer3DForModel(Context c, Runnable onReady) {
        if (!Bridge.ready()) {
            Ui.toast(c, Tr.t("ui_editor_not_ready", "The editor is not ready yet"));
            return;
        }
        Bridge.query(() -> {
            LibgdxEditor e = Bridge.editor();
            return e != null && (e.is3DScene() || e.is25DScene());
        }, ok -> {
            if (ok) {
                if (onReady != null) onReady.run();
            } else {
                offer3DConversion(c, onReady);
            }
        });
    }

    /** Dialog offered when a 3D-only action is requested in a 2D scene. */
    public void offer3DConversion(Context c, Runnable onConverted) {
        final Context ctx = c == null ? activity : c;
        if (activity == null || activity.isFinishing()) return;
        new AlertDialog.Builder(ctx)
                .setTitle(Tr.t("ui_convert_to_3d_title", "Convertir a 3D"))
                .setMessage(Tr.t("ui_convert_to_3d_message",
                        "Esta escena es 2D. Puedes convertirla a 3D (los elementos 2D se conservan en una capa) o crear una escena 3D nueva."))
                .setPositiveButton(Tr.t("ui_convert_to_3d_confirm", "Convertir a 3D"),
                        (d, w) -> convertCurrentSceneTo3D(ctx, onConverted))
                .setNeutralButton(Tr.t("ui_new_3d_scene", "Nueva escena 3D"),
                        (d, w) -> newSceneOfType("3D"))
                .setNegativeButton(Tr.t("cancel", "Cancelar"), null)
                .show();
    }

    /** Turns the current 2D scene into a 3D scene and seeds a starter ground/player/camera if needed. */
    public void convertCurrentSceneTo3D(Context c, Runnable onConverted) {
        final Context ctx = c == null ? activity : c;
        if (!Bridge.ready()) {
            Ui.toast(ctx, Tr.t("ui_editor_not_ready", "The editor is not ready yet"));
            return;
        }
        showBusy(Tr.t("ui_converting_to_3d", "Convirtiendo la escena a 3D…"));
        Bridge.query(() -> {
            LibgdxEditor ed = Bridge.editor();
            if (ed == null) return "El editor no está listo";
            com.lumina.engine.Helpers.PropertySet<String, Object> cfg = ed.getConfig();
            if (cfg == null) return Tr.t("ui_convert_to_3d_failed", "No se pudo convertir la escena a 3D");
            Scene3DSettings.defaults(cfg, "3D");
            ed.saveConfig();
            ed.updateConfig();
            if (!ed.is3DScene() || ed.get3D() == null)
                return Tr.t("ui_convert_to_3d_failed", "No se pudo convertir la escena a 3D");
            boolean has3D = false;
            for (com.badlogic.gdx.scenes.scene2d.Actor a : ed.getActors()) {
                if (a instanceof com.lumina.engine.editor.items.Editor3DItem) {
                    has3D = true;
                    break;
                }
            }
            if (!has3D) {
                ControlLayer controls = Bridge.controls();
                if (controls != null) {
                    controls.actionAdd3D("OBJ3D", "PLANE");
                    controls.actionAdd3D("OBJ3D", "CAPSULE");
                    controls.actionAdd3D("CAMERA3D", null);
                }
            }
            ed.selectActor(null);
            try {
                ed.getSaveState();
                ed.getProject().save(ed);
            } catch (Throwable ignored) {
            }
            return "";
        }, err -> {
            hideBusy();
            if (err != null && !err.isEmpty()) {
                Ui.toast(ctx, err);
                return;
            }
            refreshModeButtons();
            refresh3DButtons();
            Ui.toast(ctx, Tr.t("ui_convert_to_3d_done", "Escena convertida a 3D"));
            if (onConverted != null) onConverted.run();
        });
    }

    /** Busy strip shared with model import / scene conversion. */
    public void showBusy(String message) {
        Ui.ui(() -> {
            if (loadingBox == null) return;
            loadingBar.setProgress(0);
            loadingText.setText(message == null || message.isEmpty()
                    ? Tr.t("ui_loading_scene", "Cargando escena…") : message);
            loadingBox.setVisibility(VISIBLE);
            loadingBox.bringToFront();
        });
    }

    public void hideBusy() {
        Ui.ui(() -> {
            if (loadingBox == null) return;
            loadingBox.setVisibility(GONE);
            loadingText.setText(Tr.t("ui_loading_scene", "Cargando escena…"));
        });
    }

    private void openScript() {
        Bridge.query(() -> {
            LibgdxEditor e = Bridge.editor();
            if (e == null) return null;
            String path = e.getProject().getSceneScript(e.getScene());
            return path != null && new java.io.File(path).exists() ? path : null;
        }, path -> {
            if (path != null) host.openJava(path);
            else showPanel(files);
        });
    }

    /** Godot-style quick open and command palette (search field + scene/file/command results). */
    public void showCommandPalette() {
        final java.util.ArrayList<CommandPalette.Item> items = new java.util.ArrayList<>();
        items.add(new CommandPalette.Item(R.drawable.ic_lumina_save, Ui.TEXT_2, Tr.t("save", "Guardar"), Tr.t("ui_command", "Comando"), this::save));
        items.add(new CommandPalette.Item(R.drawable.ic_lumina_play, Ui.SUCCESS, Tr.t("ui_run_game", "Ejecutar juego"), Tr.t("ui_command", "Comando"), this::play));
        items.add(new CommandPalette.Item(R.drawable.ic_lumina_stop, 0xFFFF8A80, Tr.t("ui_stop", "Detener"), Tr.t("ui_command", "Comando"), this::stopGame));
        items.add(new CommandPalette.Item(R.drawable.ic_lumina_refresh, Ui.TEXT_2, Tr.t("ui_restart", "Reiniciar"), Tr.t("ui_command", "Comando"), this::restartGame));
        items.add(new CommandPalette.Item(R.drawable.ic_lumina_undo, Ui.TEXT_2, Tr.t("undo", "Deshacer"), Tr.t("ui_command", "Comando"), () -> Bridge.gl(() -> Bridge.controls().actionUndo())));
        items.add(new CommandPalette.Item(R.drawable.ic_lumina_redo, Ui.TEXT_2, Tr.t("redo", "Rehacer"), Tr.t("ui_command", "Comando"), () -> Bridge.gl(() -> Bridge.controls().actionRedo())));
        items.add(new CommandPalette.Item(R.drawable.ic_lumina_settings, Ui.TEXT_2, Tr.t("settings", "Ajustes"), Tr.t("ui_panel", "Panel"), () -> showPanel(settings)));
        items.add(new CommandPalette.Item(R.drawable.ic_lumina_settings, 0xFF90CAF9, Tr.t("ui_project_settings", "Ajustes del proyecto"), Tr.t("ui_panel", "Panel"), () -> showPanel(projectSettings)));
        items.add(new CommandPalette.Item(R.drawable.ic_lumina_widgets, 0xFF4DD0E1, Tr.t("ui_plugins", "Plugins"), Tr.t("ui_panel", "Panel"), () -> showPanel(plugins)));
        items.add(new CommandPalette.Item(R.drawable.ic_lumina_folder, 0xFF64B5F6, Tr.t("ui_code", "Código y archivos"), Tr.t("ui_panel", "Panel"), () -> showPanel(files)));
        items.add(new CommandPalette.Item(R.drawable.ic_lumina_logs, Ui.SUCCESS, Tr.t("ui_logs", "Logs"), Tr.t("ui_panel", "Panel"), () -> { files.openLogs(); showPanel(files); }));
        items.add(new CommandPalette.Item(R.drawable.ic_lumina_scenes, 0xFF64B5F6, Tr.t("scenes", "Escenas"), Tr.t("ui_panel", "Panel"), () -> showScenesMenu(this)));
        items.add(new CommandPalette.Item(R.drawable.ic_lumina_history, Ui.TEXT_2, Tr.t("ui_history", "Historial"), Tr.t("ui_panel", "Panel"), () -> showPanel(history)));
        items.add(new CommandPalette.Item(R.drawable.ic_lumina_map, Ui.ACCENT, Tr.t("ui_tilemap_studio", "Mapa de teselas"), Tr.t("ui_command", "Comando"), this::openTilemapStudio));
        items.add(new CommandPalette.Item(R.drawable.ic_lumina_layer2d, Ui.TEXT_2, Tr.t("ui_mode_2d", "Modo 2D"), Tr.t("ui_command", "Comando"), () -> setEditorLayer(true)));
        items.add(new CommandPalette.Item(R.drawable.ic_lumina_cube, Ui.TEXT_2, Tr.t("ui_mode_3d", "Modo 3D"), Tr.t("ui_command", "Comando"), () -> setEditorLayer(false)));
        items.add(new CommandPalette.Item(R.drawable.ic_lumina_help, Ui.TEXT_2, Tr.t("ui_help", "Ayuda"), Tr.t("ui_command", "Comando"), () -> Help.show(activity)));
        items.add(new CommandPalette.Item(R.drawable.ic_lumina_home, Ui.TEXT_2, Tr.t("ui_home_projects", "Inicio / Proyectos"), Tr.t("ui_command", "Comando"), this::exitProject));
        if (!Bridge.ready()) {
            CommandPalette.show(activity, items);
            return;
        }
        Bridge.query(() -> new Object[]{Bridge.controls().listScenes(), Bridge.editor().getProject().getPath()}, data -> {
            if (data == null) { CommandPalette.show(activity, items); return; }
            @SuppressWarnings("unchecked")
            java.util.ArrayList<String> scenes = (java.util.ArrayList<String>) data[0];
            if (scenes != null) for (String scene : scenes) {
                final String name = scene;
                items.add(new CommandPalette.Item(R.drawable.ic_lumina_scenes, 0xFF64B5F6,
                        Tr.t("openScene", "Abrir") + ": " + name, Tr.t("ui_quick_open_scene", "Escena"),
                        () -> Bridge.gl(() -> Bridge.controls().actionOpenScene(name))));
            }
            addQuickFiles(items, new File((String) data[1]), new File((String) data[1]), 0);
            CommandPalette.show(activity, items);
        });
    }

    private void addQuickFiles(java.util.ArrayList<CommandPalette.Item> items, File dir, File root, int depth) {
        if (dir == null || depth > 7 || items.size() > 260) return;
        File[] files = dir.listFiles();
        if (files == null) return;
        java.util.Arrays.sort(files, (a, b) -> a.getName().compareToIgnoreCase(b.getName()));
        for (File f : files) {
            if (items.size() > 260) return;
            if (f.isDirectory()) {
                String n = f.getName();
                if (n.startsWith(".") || n.equals("build") || n.equals("icon") || n.equals("images")
                        || n.equals("sounds") || n.equals("anims") || n.equals("node_modules")) continue;
                addQuickFiles(items, f, root, depth + 1);
                continue;
            }
            String n = f.getName().toLowerCase(java.util.Locale.ROOT);
            if (!(n.endsWith(".java") || n.endsWith(".cpp") || n.endsWith(".cc") || n.endsWith(".cxx")
                    || n.endsWith(".h") || n.endsWith(".hpp") || n.endsWith(".cs") || n.endsWith(".json")
                    || n.endsWith(".txt") || n.endsWith(".md") || n.endsWith(".xml") || n.endsWith(".glsl")
                    || n.endsWith(".frag") || n.endsWith(".vert") || n.endsWith(".properties") || n.endsWith(".sh")
                    || n.endsWith(".py") || n.endsWith(".js") || n.endsWith(".ts"))) continue;
            String rel;
            try { rel = root.toURI().relativize(f.toURI()).getPath(); }
            catch (Throwable t) { rel = f.getName(); }
            final String path = f.getAbsolutePath();
            items.add(new CommandPalette.Item(R.drawable.ic_lumina_code, Ui.TEXT_2, rel, Tr.t("ui_quick_open_file", "Archivo"), () -> host.openJava(path)));
        }
    }

    private void showGameMenu(View anchor) {
        new IconMenu(activity)
                .add(R.drawable.ic_lumina_settings, Ui.TEXT_2, Tr.t("ui_game_settings", "Ajustes del juego"), () -> {
                    Bridge.query(() -> {
                        LibgdxEditor e = Bridge.editor();
                        return e != null && (e.is3DScene() || e.is25DScene());
                    }, is3d -> {
                        if (is3d != null && is3d) Scene3DSettings.show(activity);
                        else showPanel(settings);
                    });
                })
                .show(anchor);
    }

    private void runPlay() {
        Bridge.query(() -> {
            TestApp app = Bridge.app();
            if (app == null || !app.isPlaying()) return 0;
            if (app.isPlayPaused()) { app.resumePlay(); return 2; }
            return 1;
        }, state -> {
            if (state == null) return;
            if (state != null && state == 0) play();
            else refreshRunButtons();
        });
    }

    private void togglePause() {
        Bridge.query(() -> {
            TestApp app = Bridge.app();
            if (app == null || !app.isPlaying()) return null;
            if (app.isPlayPaused()) app.resumePlay();
            else app.pausePlay();
            return 1;
        }, ok -> {
            if (ok != null) postDelayed(this::refreshRunButtons, 80);
        });
    }

    private void stopGame() {
        Bridge.query(() -> {
            TestApp app = Bridge.app();
            if (app != null && app.isPlaying()) app.stopPlay();
            return 1;
        }, ok -> postDelayed(this::refreshRunButtons, 80));
    }

    private void restartGame() {
        Bridge.query(() -> {
            if (Bridge.controls() != null) Bridge.controls().actionRestart();
            return 1;
        }, ok -> postDelayed(this::refreshRunButtons, 120));
    }

    private void refreshRunButtons() {
        if (runPlayBtn == null || !Bridge.ready()) return;
        Bridge.query(() -> {
            TestApp app = Bridge.app();
            if (app == null) return null;
            return new int[]{app.isPlaying() ? 1 : 0, app.isPlayPaused() ? 1 : 0};
        }, st -> {
            if (st == null) return;
            boolean isPlaying = st[0] == 1, paused = st[1] == 1;
            paintRunButton(runPlayBtn, !isPlaying || paused, 1f, R.drawable.ic_lumina_play);
            paintRunButton(runPauseBtn, isPlaying, isPlaying ? 1f : 0.45f, paused ? R.drawable.ic_lumina_play : R.drawable.ic_lumina_pause);
            paintRunButton(runStopBtn, isPlaying, isPlaying ? 1f : 0.45f, R.drawable.ic_lumina_stop);
            paintRunButton(runRestartBtn, true, 1f, R.drawable.ic_lumina_refresh);
            if (overlayPauseBtn != null)
                paintRunButton(overlayPauseBtn, true, 1f, paused ? R.drawable.ic_lumina_play : R.drawable.ic_lumina_pause);
        });
    }

    private void paintRunButton(ImageView b, boolean enabled, float alpha, int icon) {
        if (b == null) return;
        b.setEnabled(enabled);
        b.setAlpha(alpha);
        b.setImageResource(icon);
    }

    private void showPlayOverlay() {
        hidePlayOverlay();
        ViewGroup parent = getParent() instanceof ViewGroup ? (ViewGroup) getParent() : null;
        if (parent == null) return;
        Context c = activity;
        playOverlay = Ui.row(c);
        playOverlay.setBackground(Ui.rounded(0xE61A1D22, Ui.dp(c, 14), Ui.BORDER, 1));
        playOverlay.setPadding(Ui.dp(c, 4), Ui.dp(c, 3), Ui.dp(c, 4), Ui.dp(c, 3));
        playOverlay.setElevation(Ui.dp(c, 8));
        overlayPauseBtn = runButton(c, R.drawable.ic_lumina_pause, Tr.t("ui_pause", "Pausar"), v -> togglePause());
        overlayStopBtn = runButton(c, R.drawable.ic_lumina_stop, Tr.t("ui_stop", "Detener"), v -> stopGame());
        overlayRestartBtn = runButton(c, R.drawable.ic_lumina_refresh, Tr.t("ui_restart", "Reiniciar"), v -> restartGame());
        playOverlay.addView(overlayPauseBtn);
        playOverlay.addView(overlayStopBtn);
        playOverlay.addView(overlayRestartBtn);
        FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.gravity = Gravity.TOP | Gravity.CENTER_HORIZONTAL;
        lp.topMargin = Ui.dp(c, 10);
        parent.addView(playOverlay, lp);
        playOverlay.bringToFront();
        refreshRunButtons();
    }

    private void hidePlayOverlay() {
        if (playOverlay != null && playOverlay.getParent() instanceof ViewGroup)
            ((ViewGroup) playOverlay.getParent()).removeView(playOverlay);
        playOverlay = null;
        overlayPauseBtn = overlayStopBtn = overlayRestartBtn = null;
    }

    private void showMoreMenu(View anchor) {
        new IconMenu(activity)
                .add(aiHub.icon(), Ui.ACCENT, aiHub.title(), () -> showPanel(aiHub))
                .add(git.icon(), Ui.TEXT_2, git.title(), () -> showPanel(git))
                .add(team.icon(), Ui.TEXT_2, team.title(), () -> showPanel(team))
                .show(anchor);
    }

    /** Scene tools as icon buttons: color, lights, logs, settings and asset helpers. */
    private void addSceneTools(Context c, LinearLayout into) {
        if (!inPrefabMode()) {
            ImageView scenes = Ui.iconButton(c, R.drawable.ic_lumina_scenes, Tr.t("scenes", "Scenes"), v -> showScenesMenu(v));
            scenes.setImageTintList(ColorStateList.valueOf(0xFF64B5F6));
            Tut.tag(scenes, "tool:scenes");
            into.addView(scenes);
        }
        ImageView color = Ui.iconButton(c, R.drawable.ic_lumina_palette, Tr.t("ui_scene_color", "Scene background color"), v -> sceneColor());
        color.setImageTintList(ColorStateList.valueOf(0xFFFFB74D));
        Tut.tag(color, "tool:color");
        into.addView(color);
        ImageView light = Ui.iconButton(c, R.drawable.ic_lumina_light, Tr.t("lightSettings", "Light settings"), v -> Bridge.query(() -> Bridge.editor().is3DScene(), is3d -> {
            if (is3d) Scene3DSettings.show(activity);
            else LightSettings.show(activity);
        }));
        light.setImageTintList(ColorStateList.valueOf(0xFFFFEE58));
        into.addView(light);
        into.addView(Ui.iconButton(c, R.drawable.ic_lumina_logs, Tr.t("ui_logs", "Logs"), v -> { files.openLogs(); showPanel(files); }));
        ImageView set = Ui.iconButton(c, R.drawable.ic_lumina_settings, Tr.t("settings", "Settings"), v -> showPanel(settings));
        Tut.tag(set, "tool:settings");
        into.addView(set);
        ImageView coll = Ui.iconButton(c, R.drawable.ic_lumina_collections, Tr.t("ui_collections", "Collections (free assets)"), v ->
                Bridge.query(() -> Bridge.editor().getProject().getPath(), p -> CollectionsDialog.show(activity, new java.io.File(p), files::refreshList)));
        coll.setImageTintList(ColorStateList.valueOf(0xFF81C784));
        Tut.tag(coll, "tool:collections");
        into.addView(coll);
        ImageView trs = Ui.iconButton(c, R.drawable.ic_lumina_text, Tr.t("strings_title", "Game translations"), v ->
                Bridge.query(() -> Bridge.editor().getProject().getPath(), p -> StringsDialog.show(activity, new java.io.File(p))));
        trs.setImageTintList(ColorStateList.valueOf(0xFF4DD0E1));
        into.addView(trs);
    }

    private LinearLayout buildTabsBar(Context c) {
        LinearLayout tabs = Ui.row(c);
        tabs.setBackgroundColor(0xE617191D);
        tabs.setPadding(Ui.dp(c, 6), Ui.dp(c, 3), Ui.dp(c, 6), Ui.dp(c, 3));
        tabs.setClickable(true);
        HorizontalScrollView hs = new HorizontalScrollView(c);
        hs.setHorizontalScrollBarEnabled(false);
        tabsRow = Ui.row(c);
        hs.addView(tabsRow);
        tabs.addView(hs, Ui.weight(1));
        return tabs;
    }

    private LinearLayout buildRail(Context c) {
        LinearLayout rail = Ui.column(c);
        rail.setBackground(Ui.rounded(0xE6181A1E, Ui.dp(c, 12), Ui.BORDER, 1));
        rail.setPadding(Ui.dp(c, 3), Ui.dp(c, 4), Ui.dp(c, 3), Ui.dp(c, 4));
        rail.setClickable(true);
        addRail(c, rail, elements);
        addRail(c, rail, properties);
        addRail(c, rail, history);
        addRail(c, rail, events);
        addRail(c, rail, groups);
        addRail(c, rail, animation);
        if (inPrefabMode()) {
            // a prefab has no joints / variables of its own, and no AI or git while it is being edited
            addRail(c, rail, files);
            addRail(c, rail, plugins);
            return rail;
        }
        addRail(c, rail, joints);
        addRail(c, rail, variables);
        addRail(c, rail, files);
        addRail(c, rail, fileSystem);
        addRail(c, rail, aiHub);
        addRail(c, rail, git);
        addRail(c, rail, team);
        addRail(c, rail, plugins);
        addRail(c, rail, projectSettings);
        return rail;
    }

    private void addRail(Context c, LinearLayout rail, PanelHost.Panel p) {
        ImageView b = Ui.iconButton(c, p.icon(), p.title(), v -> togglePanel(p));
        Tut.tag(b, "rail:" + p.getClass().getSimpleName().replace("Panel", "").toLowerCase());
        LinearLayout.LayoutParams lp = (LinearLayout.LayoutParams) b.getLayoutParams();
        lp.setMargins(0, Ui.dp(c, 2), 0, Ui.dp(c, 2));
        rail.addView(b);
        railButtons.add(b);
        railPanels.add(p);
    }

    /** Always-visible bottom strip: side-dock toggles and the Logcat shortcut. */
    private LinearLayout buildWorkspaceBar(Context c, boolean land) {
        LinearLayout b = Ui.row(c);
        b.setBackgroundColor(Ui.SURFACE_2);
        b.setPadding(Ui.dp(c, 3), Ui.dp(c, 1), Ui.dp(c, 3), Ui.dp(c, 1));
        b.setMinimumHeight(Ui.dp(c, 28));
        b.setClickable(true);

        leftDockBtn = Ui.iconButton(c, R.drawable.ic_lumina_layers, Tr.t("ui_left_panel", "Left panel"), v -> {
            if (leftDock != null) {
                boolean open = !leftDock.isCollapsed() || (filesDock != null && !filesDock.isCollapsed());
                leftDock.setCollapsed(open);
                if (filesDock != null) filesDock.setCollapsed(open);
            } else togglePanel(elements);
            updateWorkspaceButtons();
        });
        Tut.tag(leftDockBtn, "bar:left");
        b.addView(leftDockBtn);

        rightDockBtn = Ui.iconButton(c, R.drawable.ic_lumina_properties, Tr.t("ui_right_panel", "Right panel"), v -> {
            if (rightDock != null) rightDock.setCollapsed(!rightDock.isCollapsed());
            else togglePanel(properties);
            updateWorkspaceButtons();
        });
        Tut.tag(rightDockBtn, "bar:right");
        b.addView(rightDockBtn);

        b.addView(new View(c), new LinearLayout.LayoutParams(0, 1, 1f));

        logcatBtn = Ui.iconButton(c, R.drawable.ic_lumina_terminal, Tr.t("logcat_title", "Logcat"), v -> toggleLogcat());
        logcatBtn.setImageTintList(ColorStateList.valueOf(Ui.SUCCESS));
        Tut.tag(logcatBtn, "bar:logcat");
        b.addView(logcatBtn);

        updateWorkspaceButtons();
        updateConsoleChip();
        return b;
    }

    private void updateWorkspaceButtons() {
        if (leftDockBtn != null) {
            boolean open = leftDock != null
                    ? (!leftDock.isCollapsed() || (filesDock != null && !filesDock.isCollapsed()))
                    : currentPanel() == elements;
            leftDockBtn.setSelected(open);
            leftDockBtn.setImageTintList(ColorStateList.valueOf(open ? Ui.ACCENT : Ui.TEXT));
        }
        if (rightDockBtn != null) {
            boolean open = rightDock != null ? !rightDock.isCollapsed() : currentPanel() == properties;
            rightDockBtn.setSelected(open);
            rightDockBtn.setImageTintList(ColorStateList.valueOf(open ? Ui.ACCENT : Ui.TEXT));
        }
        if (logcatBtn != null) logcatBtn.setSelected(bottomDock != null && bottomDock.isShowingLogcat());
        post(this::syncGizmoInset);
    }

    private LinearLayout buildTools(Context c, boolean vertical) {
        LinearLayout t = vertical ? Ui.column(c) : Ui.row(c);
        if (vertical) {
            t.setBackground(Ui.rounded(0xE624262A, Ui.dp(c, 10), Ui.BORDER, 1));
            t.setPadding(Ui.dp(c, 3), Ui.dp(c, 4), Ui.dp(c, 3), Ui.dp(c, 4));
        } else {
            t.setBackgroundColor(0xF024262A);
            t.setPadding(Ui.dp(c, 6), Ui.dp(c, 4), Ui.dp(c, 6), Ui.dp(c, 6));
            t.setGravity(Gravity.CENTER_VERTICAL);
        }
        t.setClickable(true);
        addEditorTools(c, t, vertical);
        return t;
    }

    private void addEditorTools(Context c, LinearLayout t, boolean vertical) {
        // add (accent)
        ImageView add = Ui.iconButton(c, R.drawable.ic_lumina_add, Tr.t("ui_add_element", "Add element"), v -> togglePanel(addItem));
        add.setBackground(Ui.ripple(Ui.ACCENT, Ui.dp(c, 10)));
        Tut.tag(add, "tool:add");
        t.addView(add);
        t.addView(gap(c, vertical));

        addTool(c, t, "grid", R.drawable.ic_lumina_touch, Tr.t("ui_tool_pan", "Select / pan camera"));
        addTool(c, t, "move", R.drawable.ic_lumina_move, Tr.t("ui_tool_move", "Move"));
        addTool(c, t, "scale", R.drawable.ic_lumina_scale, Tr.t("ui_tool_scale", "Resize"));
        uniformBtn = Ui.iconButton(c, R.drawable.ic_lumina_pinch, Tr.t("ui_tool_scale_uniform", "Scale with two fingers"), v -> toggleUniformScale());
        uniformBtn.setImageTintList(ColorStateList.valueOf(0xFFFFD54F));
        Tut.tag(uniformBtn, "tool:scale_uniform");
        uniformBtn.setOnLongClickListener(v -> { Ui.toast(activity, Tr.t("ui_tool_scale_uniform_hint", "Pinch with two fingers to scale the whole element uniformly")); return true; });
        t.addView(uniformBtn);
        addTool(c, t, "rotate", R.drawable.ic_lumina_rotate, Tr.t("ui_tool_rotate", "Rotate"));

        // axis lock (only meaningful for move/scale)
        axisGroup = vertical ? Ui.column(c) : Ui.row(c);
        TextView axisBtn = Ui.text(c, axisLabel(), 13, Ui.TEXT);
        axisBtn.setTypeface(Typeface.DEFAULT_BOLD);
        axisBtn.setGravity(Gravity.CENTER);
        int size = Ui.dp(c, Ui.buttonDp(c));
        axisBtn.setLayoutParams(new LinearLayout.LayoutParams(size, size));
        axisBtn.setBackground(Ui.toggleBg(c));
        axisBtn.setOnClickListener(v -> {
            axis = axis.equals("none") ? "x" : (axis.equals("x") ? "y" : "none");
            axisBtn.setText(axisLabel());
            axisBtn.setSelected(!axis.equals("none"));
            Bridge.gl(() -> Bridge.controls().actionSetAxisLock(axis));
            Ui.toast(c, axis.equals("none") ? Tr.t("noLock", "Free movement") : (axis.equals("x") ? Tr.t("xLock", "Lock X") : Tr.t("yLock", "Lock Y")));
        });
        axisBtn.setOnLongClickListener(v -> { Ui.toast(c, Tr.t("ui_axis_hint", "Axis lock: free / X / Y")); return true; });
        axisGroup.addView(axisBtn);
        t.addView(axisGroup);

        t.addView(gap(c, vertical));
        t.addView(Ui.iconButton(c, R.drawable.ic_lumina_copy, Tr.t("ui_duplicate", "Duplicate"), v -> duplicateSelected()));
        lockBtn = Ui.iconButton(c, R.drawable.ic_lumina_lock_open, Tr.t("ui_lock", "Lock / unlock"), v -> toggleLock());
        t.addView(lockBtn);
        ImageView del = Ui.iconButton(c, R.drawable.ic_lumina_delete, Tr.t("delete", "Delete"), v -> deleteSelected());
        del.setImageTintList(ColorStateList.valueOf(0xFFFF8A80));
        t.addView(del);
        t.addView(Ui.iconButton(c, R.drawable.ic_lumina_camera, Tr.t("ui_center_camera", "Center camera"), v -> Bridge.gl(() -> Bridge.editor().centerCamera())));
        // 3D scenes only: 3D world / 2D layer switch (the icon shows what is being edited) and the 3D view menu
        layerBtn = Ui.iconButton(c, R.drawable.ic_lumina_cube, Tr.t("s3v_layer", "Switch 3D world / 2D layer editing"), v -> Bridge.query(() -> {
            com.lumina.engine.editor.three.Editor3D e = Bridge.editor().get3D();
            if (e == null) return null;
            e.setEdit2D(!e.edit2D);
            return e.edit2D ? 2 : (e.editor.is25DScene() ? 3 : 1);
        }, mode -> {
            if (mode == null) return;
            Ui.toast(activity, mode == 2 ? Tr.t("s3v_layer2d", "Editing the 2D layer")
                    : mode == 3 ? Tr.t("s3v_layer25d", "Editing the 2.5D world")
                    : Tr.t("s3v_layer3d", "Editing the 3D world"));
            refresh3DButtons();
            refreshModeButtons();
        }));
        t.addView(layerBtn);
        view3dBtn = Ui.iconButton(c, R.drawable.ic_lumina_view3d, Tr.t("s3v_title", "3D view"), v -> Scene3DSettings.viewMenu(activity, v));
        view3dBtn.setImageTintList(ColorStateList.valueOf(0xFF42A5F5));
        t.addView(view3dBtn);
        snapBtn = Ui.iconButton(c, R.drawable.ic_lumina_grid, Tr.t("s3v_snap_short", "Snap"), v -> Bridge.query(() -> {
            com.lumina.engine.editor.three.Editor3D e = Bridge.editor() == null ? null : Bridge.editor().get3D();
            if (e == null) return null;
            e.snap = !e.snap;
            return e.snap;
        }, on -> {
            if (on == null) return;
            Ui.toast(activity, Tr.t(on ? "s3v_snap_on" : "s3v_snap_off", on ? "Snap on" : "Snap off"));
            refresh3DButtons();
        }));
        snapBtn.setImageTintList(ColorStateList.valueOf(0xFFFFB74D));
        snapBtn.setOnLongClickListener(v -> { snapMenu(v); return true; });
        snapBtn.setContentDescription(Tr.t("s3v_snap_short", "Snap") + " · " + Tr.t("s3v_snap_hint", "long press to change the steps"));
        t.addView(snapBtn);
        localBtn = Ui.iconButton(c, R.drawable.ic_lumina_rotate, Tr.t("s3v_local", "Local axes"), v -> Bridge.query(() -> {
            com.lumina.engine.editor.three.Editor3D e = Bridge.editor() == null ? null : Bridge.editor().get3D();
            if (e == null) return null;
            e.localAxes = !e.localAxes;
            return e.localAxes;
        }, on -> { if (on != null) refresh3DButtons(); }));
        localBtn.setImageTintList(ColorStateList.valueOf(0xFF81C784));
        t.addView(localBtn);
        boxBtn = Ui.iconButton(c, R.drawable.ic_lumina_select_all, Tr.t("s3v_box_select", "Box select"), v -> Bridge.query(() -> {
            com.lumina.engine.editor.three.Editor3D e = Bridge.editor() == null ? null : Bridge.editor().get3D();
            if (e == null) return null;
            e.boxSelect = !e.boxSelect;
            return e.boxSelect;
        }, on -> {
            if (on == null) return;
            Ui.toast(activity, Tr.t(on ? "s3v_box_on" : "s3v_box_off", on ? "Box select on" : "Box select off"));
            refresh3DButtons();
        }));
        boxBtn.setImageTintList(ColorStateList.valueOf(0xFF64B5F6));
        t.addView(boxBtn);
        orthoBtn = Ui.iconButton(c, R.drawable.ic_lumina_view3d, Tr.t("s3v_ortho", "Orthographic / perspective"), v -> Bridge.query(() -> {
            com.lumina.engine.editor.three.Editor3D e = Bridge.editor() == null ? null : Bridge.editor().get3D();
            if (e == null) return null;
            e.setOrthographic(!e.orthographic);
            return e.orthographic;
        }, on -> {
            if (on == null) return;
            Ui.toast(activity, Tr.t(on ? "s3v_ortho_on" : "s3v_ortho_off", on ? "Orthographic view" : "Perspective view"));
            refresh3DButtons();
        }));
        orthoBtn.setImageTintList(ColorStateList.valueOf(0xFFBA68C8));
        t.addView(orthoBtn);
        focusBtn = Ui.iconButton(c, R.drawable.ic_lumina_fit, Tr.t("s3v_focus", "Focus the selected element"), v -> Bridge.gl(() -> {
            if (Bridge.editor() != null && Bridge.editor().get3D() != null) Bridge.editor().get3D().focusSelected();
        }));
        t.addView(focusBtn);
        Scene3DSettings.onLayerChanged = () -> { refresh3DButtons(); refreshModeButtons(); };
        refresh3DButtons();
        refreshModeButtons();
        // build errors: only there when the last build failed; opens / closes the console
    }

    private ImageView layerBtn, view3dBtn, snapBtn, localBtn, boxBtn, focusBtn, orthoBtn;

    private void snapMenu(View anchor) {
        Bridge.query(() -> {
            com.lumina.engine.editor.three.Editor3D e = Bridge.editor() == null ? null : Bridge.editor().get3D();
            return e == null ? null : new float[]{e.snapMove, e.snapRotate, e.snapScale};
        }, vals -> {
            if (vals == null) return;
            IconMenu m = new IconMenu(activity);
            m.add(R.drawable.ic_lumina_grid, Ui.ACCENT, Tr.t("s3v_snap_toggle", "Snap") + " · " + Tr.t("s3v_snap_hint", "long press to change the steps"), this::toggleSnap);
            m.divider();
            m.add(0, Ui.TEXT_3, Tr.t("s3v_snap_move_step", "Move step") + ": " + step(vals[0]) + " m", null);
            for (float v : new float[]{0.05f, 0.1f, 0.25f, 0.5f, 1f})
                m.add(R.drawable.ic_lumina_move, Ui.TEXT, step(v) + " m", () -> setSnap(v, vals[1], vals[2]));
            m.divider();
            m.add(0, Ui.TEXT_3, Tr.t("s3v_snap_rotate_step", "Rotation step") + ": " + step(vals[1]) + "°", null);
            for (float v : new float[]{5f, 15f, 30f, 45f})
                m.add(R.drawable.ic_lumina_rotate, Ui.TEXT, step(v) + "°", () -> setSnap(vals[0], v, vals[2]));
            m.divider();
            m.add(0, Ui.TEXT_3, Tr.t("s3v_snap_scale_step", "Scale step") + ": " + step(vals[2]), null);
            for (float v : new float[]{0.05f, 0.1f, 0.25f, 0.5f})
                m.add(R.drawable.ic_lumina_scale, Ui.TEXT, step(v), () -> setSnap(vals[0], vals[1], v));
            m.show(anchor);
        });
    }

    private static String step(float v) {
        return v >= 1f ? String.valueOf((int) v) : String.valueOf(v);
    }

    private void toggleSnap() {
        Bridge.query(() -> {
            com.lumina.engine.editor.three.Editor3D e = Bridge.editor() == null ? null : Bridge.editor().get3D();
            if (e == null) return null;
            e.snap = !e.snap;
            return e.snap;
        }, on -> {
            if (on == null) return;
            Ui.toast(activity, Tr.t(on ? "s3v_snap_on" : "s3v_snap_off", on ? "Snap on" : "Snap off"));
            refresh3DButtons();
        });
    }

    private void setSnap(float move, float rotate, float scale) {
        Bridge.gl(() -> {
            com.lumina.engine.editor.three.Editor3D e = Bridge.editor() == null ? null : Bridge.editor().get3D();
            if (e != null) {
                e.setSnapSteps(move, rotate, scale);
                e.snap = true;
            }
        });
        Ui.toast(activity, Tr.t("s3v_snap_set", "Snap steps updated") + ": " + step(move) + " m · " + step(rotate) + "° · " + step(scale));
        refresh3DButtons();
    }

    /** Shows the 3D buttons only in 3D scenes; the layer button's icon says what is being edited. */
    public void refresh3DButtons() {
        if (!Bridge.ready()) return;
        Bridge.query(() -> {
            com.lumina.engine.editor.three.Editor3D e = Bridge.editor() == null ? null : Bridge.editor().get3D();
            return e == null ? null : new int[]{e.edit2D ? 2 : 1, e.editor.is25DScene() ? 1 : 0, e.snap ? 1 : 0, e.localAxes ? 1 : 0, e.boxSelect ? 1 : 0, e.orthographic ? 1 : 0, e.pinchScale ? 1 : 0};
        }, st -> {
            if (layerBtn == null || view3dBtn == null) return;
            int vis = st == null ? GONE : VISIBLE;
            layerBtn.setVisibility(vis);
            view3dBtn.setVisibility(vis);
            if (snapBtn != null) snapBtn.setVisibility(vis);
            if (localBtn != null) localBtn.setVisibility(vis);
            if (boxBtn != null) boxBtn.setVisibility(vis);
            if (focusBtn != null) focusBtn.setVisibility(vis);
            if (orthoBtn != null) orthoBtn.setVisibility(vis);
            if (uniformBtn != null) uniformBtn.setVisibility(st == null || st[0] == 2 ? GONE : VISIBLE);
            if (st == null) return;
            if (snapBtn != null) snapBtn.setSelected(st[2] == 1);
            if (localBtn != null) localBtn.setSelected(st[3] == 1);
            if (boxBtn != null) boxBtn.setSelected(st[4] == 1);
            if (orthoBtn != null) orthoBtn.setSelected(st[5] == 1);
            if (uniformBtn != null) uniformBtn.setSelected(st[6] == 1);
            boolean two = st[0] == 2;
            boolean is25 = st[1] == 1;
            if (two) {
                layerBtn.setImageResource(R.drawable.ic_lumina_layer2d);
                layerBtn.setImageTintList(ColorStateList.valueOf(0xFFFFB74D));
                layerBtn.setSelected(true);
            } else {
                layerBtn.setImageResource(is25 ? R.drawable.ic_lumina_layers : R.drawable.ic_lumina_cube);
                layerBtn.setImageTintList(ColorStateList.valueOf(is25 ? 0xFF81C784 : 0xFF4DD0E1));
                layerBtn.setSelected(false);
            }
            layerBtn.setContentDescription(is25
                    ? Tr.t("s3v_layer25", "Switch 2.5D world / 2D layer editing")
                    : Tr.t("s3v_layer", "Switch 3D world / 2D layer editing"));
        });
    }

    private View gap(Context c, boolean vertical) {
        View v = new View(c);
        v.setBackgroundColor(Ui.BORDER);
        int s = Ui.dp(c, 1);
        LinearLayout.LayoutParams lp = vertical ? new LinearLayout.LayoutParams(Ui.dp(c, 24), s) : new LinearLayout.LayoutParams(s, Ui.dp(c, 24));
        if (vertical) lp.setMargins(Ui.dp(c, 8), Ui.dp(c, 4), Ui.dp(c, 8), Ui.dp(c, 4));
        else lp.setMargins(Ui.dp(c, 5), 0, Ui.dp(c, 5), 0);
        lp.gravity = Gravity.CENTER;
        v.setLayoutParams(lp);
        return v;
    }

    private String axisLabel() {
        return axis.equals("none") ? "XY" : axis.toUpperCase();
    }

    private void addTool(Context c, LinearLayout t, String mode, int icon, String label) {
        ImageView b = Ui.iconButton(c, icon, label, v -> setTool(mode));
        b.setTag(mode);
        Tut.tag(b, "tool:" + mode);
        t.addView(b);
        toolButtons.add(b);
    }

    private void setTool(String mode) {
        Bridge.query(() -> {
            boolean ok = Bridge.controls().actionSetTouchMode(mode);
            if (ok && !"scale".equals(mode) && Bridge.editor() != null && Bridge.editor().get3D() != null)
                Bridge.editor().get3D().pinchScale = false;
            return ok;
        }, ok -> {
            tool = ok ? mode : "grid";
            if (!ok) Ui.toast(activity, Tr.t("ui_select_first", "Select an element first"));
            updateToolSelection();
            refresh3DButtons();
        });
    }

    /** Toggles the scale tool's two-finger pinch: the whole element grows / shrinks uniformly. */
    private void toggleUniformScale() {
        if (!Bridge.ready()) return;
        Bridge.query(() -> {
            com.lumina.engine.editor.three.Editor3D e = Bridge.editor() == null ? null : Bridge.editor().get3D();
            if (e == null) return null;
            boolean on = !e.pinchScale;
            if (on && !Bridge.controls().actionSetTouchMode("scale")) return null;
            e.pinchScale = on;
            return on;
        }, on -> {
            if (on == null) {
                Ui.toast(activity, Tr.t("ui_select_3d_first", "Select a 3D element first"));
                refresh3DButtons();
                return;
            }
            tool = on ? "scale" : tool;
            updateToolSelection();
            refresh3DButtons();
            Ui.toast(activity, Tr.t(on ? "ui_tool_scale_uniform_on" : "ui_tool_scale_uniform_off",
                    on ? "Pinch with two fingers to scale the whole element" : "Two-finger camera zoom is back"));
        });
    }

    private void updateToolSelection() {
        for (ImageView b : toolButtons) b.setSelected(tool.equals(b.getTag()));
        if (axisGroup != null) axisGroup.setAlpha(tool.equals("move") || tool.equals("scale") ? 1f : 0.35f);
    }

    private void updateRailSelection() {
        PanelHost.Panel cur = currentPanel();
        for (int i = 0; i < railButtons.size(); i++) railButtons.get(i).setSelected(railPanels.get(i) == cur);
    }

    /** Panel visible in a dock, a sheet, or null. */
    public PanelHost.Panel currentPanel() {
        PanelHost.Panel sheet = panels.current();
        if (sheet != null) return sheet;
        if (leftDock != null && leftDock.current() != null) return leftDock.current();
        if (filesDock != null && filesDock.current() != null) return filesDock.current();
        if (rightDock != null && rightDock.current() != null) return rightDock.current();
        return null;
    }

    /** True when the panel is visible in a landscape dock or in the portrait sheet. */
    public boolean isPanelShowing(PanelHost.Panel p) {
        return p != null && ((leftDock != null && leftDock.isShowing(p))
                || (filesDock != null && filesDock.isShowing(p))
                || (rightDock != null && rightDock.isShowing(p))
                || panels.isShowing(p));
    }

    /** Opens Tilemap Studio maximized so the canvas and the bottom palette have room to work. */
    public void openTilemapStudio() {
        hidePanels();
        panels.show(tileMap);
        panels.setExpanded(true);
    }

    /** Shows a panel in its dock when it belongs to one; otherwise opens the adaptive sheet. */
    public void showPanel(PanelHost.Panel p) {
        if (p == null) return;
        if (leftDock != null && leftDock.has(p)) { leftDock.setCollapsed(false); leftDock.show(p); panels.hide(); return; }
        if (filesDock != null && filesDock.has(p)) { filesDock.setCollapsed(false); filesDock.show(p); panels.hide(); return; }
        if (rightDock != null && rightDock.has(p)) { rightDock.setCollapsed(false); rightDock.show(p); panels.hide(); return; }
        panels.show(p);
    }

    /** Closes the visible dock panel and any open sheet. */
    public void hidePanels() {
        if (leftDock != null) leftDock.hide();
        if (filesDock != null) filesDock.hide();
        if (rightDock != null) rightDock.hide();
        panels.hide();
    }

    public void togglePanel(PanelHost.Panel p) {
        if (com.lumina.engine.remote.RemoteSession.isLocked() && p != files && p != aiHub) {
            Ui.toast(activity, Tr.t("rc_locked_toast", "The AI is working. Press “Take control” to edit."));
            return;
        }
        if ((leftDock != null && leftDock.has(p)) || (filesDock != null && filesDock.has(p))
                || (rightDock != null && rightDock.has(p))) {
            showPanel(p);
            return;
        }
        panels.toggle(p);
    }

    // =============================================================== scene tabs

    private LinearLayout scenesHolder;

    public void refreshTabs() {
        if (inPrefabMode()) {
            if (titleView != null) titleView.setText(Tr.t("prefab_editing", "Editing prefab") + ": " + PrefabUi.shortName(prefabPath));
            if (sceneTabsRow != null) sceneTabsRow.removeAllViews();
            return;
        }
        if (!Bridge.ready()) return;
        Bridge.query(() -> {
            String cur = Bridge.app().getEditor().getScene();
            if (com.lumina.engine.prefab.PrefabStore.isTempScene(cur)) {
                for (LibgdxEditor e : Bridge.app().editors)
                    if (!com.lumina.engine.prefab.PrefabStore.isTempScene(e.getScene())) { cur = e.getScene(); break; }
            }
            return new Object[]{cur, Bridge.controls().listScenes()};
        }, result -> {
            String current = (String) result[0];
            @SuppressWarnings("unchecked")
            java.util.ArrayList<String> scenes = (java.util.ArrayList<String>) result[1];
            if (titleView != null) titleView.setText(current);
            paintSceneTabs(current, scenes);
            refreshModeButtons();
        });
    }

    private void paintSceneTabs(String current, java.util.ArrayList<String> scenes) {
        if (sceneTabsRow == null) return;
        Context c = activity;
        sceneTabsRow.removeAllViews();
        java.util.ArrayList<String> names = scenes == null ? new java.util.ArrayList<>() : new java.util.ArrayList<>(scenes);
        if (current != null && !names.contains(current)) names.add(0, current);
        for (String name : names) {
            boolean on = name.equals(current);
            LinearLayout tab = Ui.row(c);
            tab.setGravity(Gravity.CENTER);
            tab.setPadding(Ui.dp(c, 10), Ui.dp(c, 5), Ui.dp(c, 10), Ui.dp(c, 5));
            tab.setBackground(on ? Ui.rounded(Ui.ACCENT_SOFT, Ui.dp(c, 5), Ui.ACCENT, Ui.dp(c, 1)) : Ui.ripple(0, Ui.dp(c, 5)));
            TextView label = Ui.text(c, name, 10, on ? Ui.ACCENT : Ui.TEXT_2);
            label.setTypeface(on ? Typeface.DEFAULT_BOLD : Typeface.DEFAULT);
            label.setMaxLines(1);
            tab.addView(label);
            tab.setOnClickListener(v -> { if (!on) Bridge.gl(() -> Bridge.controls().actionOpenScene(name)); });
            sceneTabsRow.addView(tab, Ui.margins(new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT), c, 0, 0, 3, 0));
        }
    }

    private void showScenesMenu(View anchor) {
        Bridge.query(() -> Bridge.controls().listScenes(), scenes -> {
            String cur = titleView.getText().toString();
            IconMenu m = new IconMenu(activity);
            m.add(R.drawable.ic_lumina_add, Ui.SUCCESS, Tr.t("newScene", "New scene"), () -> sceneDialog(ControlLayer.SceneAction.CREATE, "Scene"));
            m.add(R.drawable.ic_lumina_copy, Ui.ACCENT, Tr.t("copyScene", "Copy scene"), () -> sceneDialog(ControlLayer.SceneAction.COPY, cur + "_copy"));
            m.add(R.drawable.ic_lumina_edit, 0xFFFFB74D, Tr.t("renameScene", "Rename scene"), () -> {
                if (cur.equalsIgnoreCase("scene1")) Ui.toast(activity, Tr.t("renameMainScene", "The main scene can't be renamed"));
                else sceneDialog(ControlLayer.SceneAction.RENAME, cur);
            });
            m.add(R.drawable.ic_lumina_delete, 0xFFFF8A80, Tr.t("deleteScene", "Delete scene"), () -> {
                if (cur.equalsIgnoreCase("scene1")) Ui.toast(activity, Tr.t("deleteMainScene", "The main scene can't be deleted"));
                else Dialogs.confirm(activity, Tr.t("deleteScene", "Delete scene"), Tr.t("areYouSure", "Are you sure?") + "\n" + cur, Tr.t("delete", "Delete"),
                        () -> Bridge.query(() -> Bridge.controls().actionDeleteCurrentScene(), err -> { if (err != null) Ui.toast(activity, err); }));
            });
            m.divider();
            for (String name : scenes)
                m.add(name.equals(cur) ? R.drawable.ic_lumina_check : R.drawable.ic_lumina_scenes, name.equals(cur) ? Ui.ACCENT : Ui.TEXT_2,
                        Tr.t("openScene", "Open") + ": " + name, () -> Bridge.gl(() -> Bridge.controls().actionOpenScene(name)));
            m.show(anchor);
        });
    }

    /** Opens the new-scene dialog with a preselected scene type ("2D", "2.5D" or "3D"). */
    public void newSceneOfType(String type) {
        newSceneDialog("Scene", type);
    }

    /** New scene: name + 2D / 2.5D / 3D choice in one dialog. */
    private void newSceneDialog(String initial, boolean threeD) {
        newSceneDialog(initial, threeD ? "3D" : "2D");
    }

    private void newSceneDialog(String initial, String initialType) {
        LinearLayout col = Ui.column(activity);
        col.setPadding(Ui.dp(activity, 20), Ui.dp(activity, 8), Ui.dp(activity, 20), 0);
        col.addView(Ui.text(activity, Tr.t("name", "Name") + " (A-Z, 0-9, _)", 13, Ui.TEXT_3));
        android.widget.EditText name = Ui.input(activity, initial, "Scene");
        col.addView(name, Ui.matchWrap());
        col.addView(Ui.sectionLabel(activity, Tr.t("s3_scene_type", "Scene type")));
        LinearLayout row = Ui.row(activity);
        final String[] type = {initialType == null || initialType.isEmpty() ? "2D" : initialType};
        TextView b2 = Ui.text(activity, Tr.t("s3_scene_2d", "2D scene"), 15, Ui.TEXT);
        TextView b25 = Ui.text(activity, Tr.t("s3_scene_25d", "2.5D sprites"), 15, Ui.TEXT);
        TextView b3 = Ui.text(activity, Tr.t("s3_scene_3d", "3D scene"), 15, Ui.TEXT);
        TextView[] buttons = {b2, b25, b3};
        String[] values = {"2D", "2.5D", "3D"};
        for (TextView b : buttons) {
            b.setGravity(Gravity.CENTER);
            b.setTypeface(Typeface.DEFAULT_BOLD);
            b.setPadding(0, Ui.dp(activity, 14), 0, Ui.dp(activity, 14));
        }
        Runnable paint = () -> {
            for (int i = 0; i < buttons.length; i++) {
                boolean selected = values[i].equals(type[0]);
                buttons[i].setBackground(Ui.rounded(selected ? 0xFF2B4A66 : Ui.SURFACE_2, Ui.dp(activity, 10), selected ? Ui.ACCENT : Ui.BORDER, Ui.dp(activity, 2)));
                buttons[i].setTextColor(selected ? Ui.ACCENT : Ui.TEXT);
            }
        };
        paint.run();
        b2.setOnClickListener(v -> { type[0] = "2D"; paint.run(); });
        b25.setOnClickListener(v -> { type[0] = "2.5D"; paint.run(); });
        b3.setOnClickListener(v -> { type[0] = "3D"; paint.run(); });
        row.addView(b2, Ui.margins(Ui.weight(1), activity, 0, 0, 4, 0));
        row.addView(b25, Ui.margins(Ui.weight(1), activity, 4, 0, 4, 0));
        row.addView(b3, Ui.margins(Ui.weight(1), activity, 4, 0, 0, 0));
        col.addView(row, Ui.matchWrap());
        new android.app.AlertDialog.Builder(activity).setTitle(Tr.t("newScene", "New scene")).setView(col)
                .setPositiveButton(Tr.t("ok", "OK"), (d, w) -> {
                    String n = name.getText().toString().trim();
                    String err = Dialogs.checkName(n);
                    if (err != null) {
                        Ui.toast(activity, err);
                        newSceneDialog(n, type[0]);
                        return;
                    }
                    Bridge.query(() -> Bridge.controls().applySceneAction(n, ControlLayer.SceneAction.CREATE, null, type[0]), e -> {
                        if (e != null) {
                            Ui.toast(activity, e);
                            newSceneDialog(n, type[0]);
                        }
                    });
                })
                .setNegativeButton(Tr.t("cancel", "Cancel"), null)
                .show();
    }

    private void sceneDialog(ControlLayer.SceneAction action, String initial) {
        if (action == ControlLayer.SceneAction.CREATE) {
            newSceneDialog(initial, false);
            return;
        }
        String title = action == ControlLayer.SceneAction.CREATE ? Tr.t("newScene", "New scene")
                : action == ControlLayer.SceneAction.COPY ? Tr.t("copyScene", "Copy scene") : Tr.t("renameScene", "Rename scene");
        Dialogs.input(activity, title, Tr.t("name", "Name") + " (A-Z, 0-9, _)", initial, Dialogs::checkName, name -> {
            if (action != ControlLayer.SceneAction.CREATE) {
                Bridge.query(() -> Bridge.controls().applySceneAction(name, action), err -> {
                    if (err != null) {
                        Ui.toast(activity, err);
                        sceneDialog(action, name);
                    }
                });
                return;
            }
            // (CREATE is handled by newSceneDialog)
        });
    }

    // =============================================================== actions

    private void exitProject() {
        if (inPrefabMode()) {
            leavePrefab();
            return;
        }
        Dialogs.confirm(activity, Tr.t("exit", "Exit"), Tr.t("exitConfirm", "Close this project and go back?"), Tr.t("exit", "Exit"), () -> {
            hidePanels();
            Bridge.gl(() -> Bridge.app().closeProject());
        });
    }

    // =============================================================== prefab edit mode

    public boolean inPrefabMode() { return prefabTemp != null; }

    /** Path of the prefab being edited (relative to prefabs/, no extension), or null. */
    public String prefabPath() { return prefabPath; }

    /** Folder of the open project (cached; valid after the first editor change). */
    public String projectPath() { return projectPathCache; }

    private void clearPrefabMode() {
        prefabPath = null;
        prefabTemp = null;
        prefabReturn = null;
        prefabBusy = false;
        build();
        refreshAll();
    }

    /**
     * Open a prefab in the editor: it is copied to a hidden scene, shown with only the buttons that make sense for it,
     * and written back to the prefab file with Save (or thrown away with Cancel).
     */
    public void openPrefab(String path) {
        if (!Bridge.ready()) return;
        if (inPrefabMode() || prefabBusy) {
            Ui.toast(activity, Tr.t("prefab_finish_first", "Finish editing the open prefab first"));
            return;
        }
        if (com.lumina.engine.remote.RemoteSession.isLocked()) {
            Ui.toast(activity, Tr.t("rc_locked_toast", "The AI is working. Press “Take control” to edit."));
            return;
        }
        prefabBusy = true;
        hidePanels();
        Ui.toast(activity, Tr.t("prefab_opening", "Opening prefab…"));
        Bridge.gl(() -> {
            try {
                LibgdxEditor ed = Bridge.editor();
                String back = ed.getScene();
                Bridge.controls().actionSave();
                String temp = com.lumina.engine.prefab.PrefabOps.beginEdit(ed.getProject(), path, back); // same background / size / orientation as the scene it is opened from
                prefabPath = path;
                prefabReturn = back;
                prefabTemp = temp;
                Bridge.app().openSceneInNewEditor(temp);
                Ui.ui(() -> {
                    prefabBusy = false;
                    hidePanels();
                    build();
                    refreshAll();
                    focusPrefabRoot(80);
                });
            } catch (Throwable t) {
                prefabPath = null;
                prefabTemp = null;
                prefabReturn = null;
                Ui.ui(() -> {
                    prefabBusy = false;
                    Ui.toast(activity, PrefabUi.message(t));
                });
            }
        });
    }

    /** Select the prefab root and bring it into view once the temp scene has finished loading. */
    private void focusPrefabRoot(int tries) {
        if (tries <= 0) return;
        Bridge.query(() -> {
            LibgdxEditor ed = Bridge.editor();
            if (ed == null || !com.lumina.engine.prefab.PrefabSession.isTemp(ed)) return 1;
            if (ed.isLoading()) return 0;
            com.badlogic.gdx.scenes.scene2d.Actor r = com.lumina.engine.prefab.PrefabSession.findRoot(ed);
            if (r != null) {
                ed.selectActor(r);
                ed.centerCamera();
            }
            return 1;
        }, st -> {
            if (st == 0) postDelayed(() -> focusPrefabRoot(tries - 1), 150);
        });
    }

    /** Save the prefab: the temp scene is written, closed, and merged into the prefab file and all its instances. */
    public void savePrefab() {
        if (!inPrefabMode() || prefabBusy) return;
        final String temp = prefabTemp, path = prefabPath, back = prefabReturn;
        prefabBusy = true;
        Ui.toast(activity, Tr.t("prefab_saving", "Saving prefab…"));
        Bridge.gl(() -> {
            try {
                LibgdxEditor ed = Bridge.editor();
                if (!temp.equals(ed.getScene())) throw new IllegalStateException(Tr.t("prefab_not_open", "The prefab is not open in the editor"));
                if (ed.isLoading()) {
                    Ui.ui(() -> {
                        prefabBusy = false;
                        Ui.toast(activity, Tr.t("ui_loading_scene", "Loading scene…"));
                    });
                    return;
                }
                com.lumina.engine.Helpers.editor.Project proj = ed.getProject();
                proj.save(ed);
                Bridge.app().closeSceneEditorQuiet(temp, back);
                final String projPath = proj.getPath();
                Ui.ui(() -> commitPrefab(projPath, temp, path));
            } catch (Throwable t) {
                Ui.ui(() -> {
                    prefabBusy = false;
                    Ui.toast(activity, PrefabUi.message(t));
                });
            }
        });
    }

    private void commitPrefab(String projPath, String temp, String path) {
        com.lumina.engine.prefab.PrefabEditorSync.runAsync(() -> {
            com.lumina.engine.prefab.PrefabOps.commitEdit(new com.lumina.engine.Helpers.editor.Project(projPath), temp, path);
            return Boolean.TRUE;
        }, o -> {
            if (o.error != null) {
                // nothing is lost: the temp scene is still on disk, so go back into it
                Ui.toast(activity, PrefabUi.message(o.error));
                Bridge.gl(() -> Bridge.app().openSceneInNewEditor(temp));
                prefabBusy = false;
                return;
            }
            Ui.toast(activity, Tr.t("prefab_saved", "Prefab saved") + ": " + PrefabUi.shortName(path));
            clearPrefabMode();
        });
    }

    /** Cancel: asks first when something was changed. */
    public void cancelPrefab() {
        if (!inPrefabMode() || prefabBusy) return;
        Bridge.query(() -> Bridge.editor() != null && Bridge.editor().canUndo(), dirty -> {
            if (dirty) Dialogs.confirm(activity, Tr.t("prefab_discard", "Discard changes"), Tr.t("prefab_discard_msg", "Close the prefab without saving your changes?"), Tr.t("prefab_discard", "Discard changes"), this::discardPrefab);
            else discardPrefab();
        });
    }

    private void discardPrefab() {
        if (!inPrefabMode() || prefabBusy) return;
        final String temp = prefabTemp, back = prefabReturn;
        prefabBusy = true;
        Bridge.gl(() -> {
            com.lumina.engine.Helpers.editor.Project proj = Bridge.editor().getProject();
            Bridge.app().closeSceneEditorQuiet(temp, back);
            new Thread(() -> {
                try { com.lumina.engine.prefab.PrefabOps.discardEdit(proj, temp); } catch (Throwable ignored) {}
                try { proj.deleteScene(temp); } catch (Throwable ignored) {}
                Ui.ui(this::clearPrefabMode);
            }).start();
        });
    }

    /** Back key / exit while a prefab is open: save, discard or keep editing. */
    private void leavePrefab() {
        if (!inPrefabMode() || prefabBusy) return;
        new AlertDialog.Builder(activity)
                .setTitle(Tr.t("prefab_leave", "Leave prefab"))
                .setMessage(Tr.t("prefab_leave_msg", "Save the changes to the prefab?"))
                .setPositiveButton(Tr.t("save", "Save"), (d, w) -> savePrefab())
                .setNegativeButton(Tr.t("prefab_discard_short", "Discard"), (d, w) -> cancelPrefabNow())
                .setNeutralButton(Tr.t("prefab_continue", "Keep editing"), null)
                .show();
    }

    private void cancelPrefabNow() { discardPrefab(); }

    public void save() {
        Bridge.gl(() -> {
            Bridge.controls().actionSave();
            Ui.toast(activity, Tr.t("saved", "Saved"));
        });
    }

    private void duplicateSelected() {
        Bridge.query(() -> {
            com.badlogic.gdx.scenes.scene2d.Actor sel = Bridge.editor().getSelectedActor();
            if (sel == null) return false;
            com.lumina.engine.editor.ui.ItemActions.duplicate(Bridge.app(), sel);
            return true;
        }, ok -> { if (!ok) Ui.toast(activity, Tr.t("ui_select_first", "Select an element first")); else elements.refresh(); });
    }

    private void toggleLock() {
        Bridge.query(() -> Bridge.controls().actionToggleLock(), locked -> {
            if (locked == null) Ui.toast(activity, Tr.t("ui_select_first", "Select an element first"));
            else {
                updateLockIcon(locked);
                Ui.toast(activity, locked ? Tr.t("ui_locked", "Locked") : Tr.t("ui_unlocked", "Unlocked"));
            }
        });
    }

    private void updateLockIcon(boolean locked) {
        if (lockBtn == null) return;
        lockBtn.setImageResource(locked ? R.drawable.ic_lumina_lock : R.drawable.ic_lumina_lock_open);
        lockBtn.setSelected(locked);
    }

    private void deleteSelected() {
        Bridge.query(() -> {
            com.badlogic.gdx.scenes.scene2d.Actor sel = Bridge.editor().getSelectedActor();
            if (sel != null && com.lumina.engine.prefab.PrefabSession.isFixedRoot(Bridge.editor(), sel)) return "\u0000";
            return sel == null ? null : sel.getName();
        }, name -> {
            if (name == null) {
                Ui.toast(activity, Tr.t("ui_select_first", "Select an element first"));
                return;
            }
            if (name.equals("\u0000")) {
                Ui.toast(activity, Tr.t("prefab_root_locked", "The root of a prefab can't be deleted"));
                return;
            }
            Dialogs.confirm(activity, Tr.t("delete", "Delete"), Tr.t("areYouSure", "Are you sure?") + "\n" + name,
                    Tr.t("delete", "Delete"), () -> Bridge.gl(() -> Bridge.controls().actionDeleteSelected()));
        });
    }

    private void sceneColor() {
        Bridge.query(() -> {
            Bridge.controls().beginSceneColor();
            return Bridge.controls().getSceneColorHex();
        }, hex -> ColorPickerDialog.show(activity, Tr.t("ui_scene_color", "Scene background color"), hex,
                preview -> Bridge.gl(() -> Bridge.controls().previewSceneColor(preview)),
                done -> Bridge.gl(() -> {
                    if (done == null) Bridge.controls().cancelSceneColor();
                    else {
                        Bridge.controls().previewSceneColor(done);
                        Bridge.controls().finishSceneColor();
                    }
                })));
    }

    // =============================================================== play

    public void play() {
        if (inPrefabMode()) {
            Ui.toast(activity, Tr.t("prefab_finish_first", "Finish editing the open prefab first"));
            return;
        }
        hidePanels();
        Bridge.query(() -> RunValidator.validate(Bridge.editor()), findings -> {
            if (findings == null || findings.isEmpty()) { startPlayDialog(); return; }
            StringBuilder report = new StringBuilder();
            for (String finding : findings) report.append("• ").append(finding).append("\n\n");
            new AlertDialog.Builder(activity)
                    .setTitle("Diagnóstico antes de ejecutar")
                    .setMessage(report.toString().trim())
                    .setNegativeButton("Cancelar", null)
                    .setPositiveButton("Ejecutar de todos modos", (d, w) -> startPlayDialog())
                    .show();
        });
    }

    private void startPlayDialog() {
        Context c = activity;
        LinearLayout box = Ui.column(c);
        box.setPadding(Ui.dp(c, 20), Ui.dp(c, 16), Ui.dp(c, 20), Ui.dp(c, 8));
        playProgress = new ProgressBar(c, null, android.R.attr.progressBarStyleHorizontal);
        playProgress.setIndeterminate(true);
        box.addView(playProgress, Ui.matchWrap());
        playStatus = Ui.text(c, Tr.t("generatingCode", "Generating code..."), 13, Ui.TEXT_2);
        playStatus.setPadding(0, Ui.dp(c, 10), 0, 0);
        playStatus.setTypeface(Typeface.MONOSPACE);
        playStatus.setTextIsSelectable(true);
        ScrollView sv = new ScrollView(c);
        sv.addView(playStatus);
        box.addView(sv, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        playDialog = new AlertDialog.Builder(c)
                .setTitle(Tr.t("compiler", "Building your game"))
                .setView(box)
                .setCancelable(false)
                .create();
        playDialog.show();
        Bridge.gl(() -> Bridge.controls().actionPlay());
    }

    private void toggleLogcat() {
        if (bottomDock == null) return;
        bottomDock.toggleLogcat();
        updateConsoleChip();
    }

    public void toggleProfiler() {
        if (bottomDock == null) return;
        bottomDock.toggleProfiler();
        updateConsoleChip();
    }

    /** Opens the bottom console focused on the running project (Run/Compile and exported-app installs). */
    public void openProjectLogcat() {
        if (logcat == null) return;
        if (bottomDock != null) bottomDock.showLogcat();
        logcat.openProject(true);
        updateConsoleChip();
    }

    private void updateConsoleChip() {
        if (logcatBtn != null) logcatBtn.setSelected(bottomDock != null && (bottomDock.isShowingLogcat() || bottomDock.isShowingProfiler()));
    }

    private void openError(com.lumina.engine.CodeEditor.smart.BuildError e) {
        if (bottomDock != null) bottomDock.hide();
        if (e.target == com.lumina.engine.CodeEditor.smart.BuildError.TARGET_BLOCK) {
            host.openBlocksAt(e.targetFile, e.blockIndex);
        } else if (e.target == com.lumina.engine.CodeEditor.smart.BuildError.TARGET_JAVA) {
            host.openJavaAt(e.targetFile, e.targetLine, e.targetColumn, e.targetEndColumn, e.message);
        }
    }

    @Override
    public void onBuildErrors(java.util.List<com.lumina.engine.CodeEditor.smart.BuildError> errors) {
        pendingErrors = errors == null || errors.isEmpty() ? null : new ArrayList<>(errors);
        recordBuild(errors);
    }

    /** Leaves the result of the build in the project for STATE.md (AI assistants read it through GitHub). */
    private void recordBuild(java.util.List<com.lumina.engine.CodeEditor.smart.BuildError> errors) {
        try {
            String path = Bridge.editor().getProject().getPath();
            java.io.File f = new java.io.File(path, com.lumina.engine.git.AiDocs.BUILD_LOG);
            f.getParentFile().mkdirs();
            StringBuilder sb = new StringBuilder();
            sb.append(new java.text.SimpleDateFormat("yyyy-MM-dd HH:mm", java.util.Locale.ENGLISH).format(new java.util.Date())).append("\n");
            if (errors == null || errors.isEmpty()) sb.append("No errors reported.");
            else for (com.lumina.engine.CodeEditor.smart.BuildError e : errors) {
                String where = e.origin != null && !e.origin.isEmpty() ? e.origin : new java.io.File(e.file == null ? "" : e.file).getName() + ":" + e.line;
                sb.append(e.warning ? "warning " : "error ").append(where).append(": ").append(e.message).append("\n");
            }
            try (java.io.FileOutputStream o = new java.io.FileOutputStream(f)) {
                o.write(sb.toString().getBytes("UTF-8"));
            }
        } catch (Throwable ignored) {
        }
    }

    @Override
    public void onPlayStatus(int state, String text) {
        Ui.ui(() -> {
            if (playDialog == null) return;
            if (pendingErrors != null && (state == 1 || state == 2)) {
                // structured errors: they go to the console, not into a dialog
                if (!errorsHandled) {
                    errorsHandled = true;
                    java.util.List<com.lumina.engine.CodeEditor.smart.BuildError> es = pendingErrors;
                    pendingErrors = null;
                    playDialog.dismiss();
                    playDialog = null;
                    if (bottomDock != null) bottomDock.showErrors(es, null);
                    updateConsoleChip();
                    errorsHandled = false;
                }
                return;
            }
            switch (state) {
                case 0:
                    if (text != null && !text.isEmpty()) playStatus.setText(text);
                    break;
                case 1:
                    playStatus.setText(text);
                    playStatus.setTextColor(0xFFFF8A80);
                    playProgress.setVisibility(GONE);
                    playDialog.setTitle(Tr.t("ui_build_failed", "Build failed"));
                    break;
                case 2:
                    if (playProgress.getVisibility() == GONE || playStatus.getCurrentTextColor() == 0xFFFF8A80) {
                        // error: let the user read / copy it
                        final String err = playStatus.getText().toString();
                        playDialog.setButton(AlertDialog.BUTTON_POSITIVE, Tr.t("close", "Close"), (d, w) -> d.dismiss());
                        playDialog.setButton(AlertDialog.BUTTON_NEUTRAL, Tr.t("copy", "Copy"), (d, w) -> Dialogs.copy(activity, err));
                        playDialog.setButton(AlertDialog.BUTTON_NEGATIVE, Tr.t("ui_ask_ai", "Ask AI to fix"), (d, w) -> {
                            showAiApi();
                            ai.askToFix(err);
                        });
                        playDialog.dismiss();
                        AlertDialog d = new AlertDialog.Builder(activity)
                                .setTitle(Tr.t("ui_build_failed", "Build failed"))
                                .setMessage(err)
                                .setPositiveButton(Tr.t("close", "Close"), null)
                                .setNeutralButton(Tr.t("copy", "Copy"), (x, w) -> Dialogs.copy(activity, err))
                                .setNegativeButton(Tr.t("ui_ask_ai", "Ask AI to fix"), (x, w) -> {
                                    showAiApi();
                                    ai.askToFix(err);
                                })
                                .create();
                        d.show();
                        playDialog = null;
                    }
                    break;
                case 3:
                    console.clear();
                    playDialog.dismiss();
                    playDialog = null;
                    openProjectLogcat();
                    break;
            }
        });
    }

    @Override
    public void onPlayStateChanged(boolean isPlaying) {
        Ui.ui(() -> {
            playing = isPlaying;
            if (playDialog != null && isPlaying) {
                playDialog.dismiss();
                playDialog = null;
            }
            if (isPlaying) showPlayOverlay();
            else hidePlayOverlay();
            refreshRunButtons();
            updateVisibility();
            if (!isPlaying) refreshAll();
        });
    }

    @Override
    public void onPlayPauseChanged(boolean paused) {
        Ui.ui(this::refreshRunButtons);
    }

    // =============================================================== hooks from the editor

    @Override
    public void onSelectionChanged() {
        Ui.ui(() -> {
            elements.onEditorChanged();
            properties.onSelectionChanged();
            events.onSelectionChanged();
            groups.onSelectionChanged();
            animation.onSelectionChanged();
            timeline.onSelectionChanged();
            Bridge.query(() -> {
                com.badlogic.gdx.scenes.scene2d.Actor a = Bridge.editor().getSelectedActor();
                return a != null && "true".equals(com.lumina.engine.Helpers.PropertySet.getPropertySet(a).getString("lock"));
            }, this::updateLockIcon);
        });
    }

    @Override
    public void onUndoRedoChanged() {
        Ui.ui(() -> {
            refreshUndoRedo();
            properties.onSelectionChanged();
            elements.onEditorChanged();
        });
    }

    private void refreshUndoRedo() {
        if (!Bridge.ready() || undoBtn == null) return;
        Bridge.query(() -> new boolean[]{Bridge.editor().canUndo(), Bridge.editor().canRedo()}, r -> {
            undoBtn.setAlpha(r[0] ? 1f : 0.35f);
            redoBtn.setAlpha(r[1] ? 1f : 0.35f);
        });
    }

    @Override
    public void onScenesChanged() {
        Ui.ui(this::refreshAll);
    }

    @Override
    public void onIndexing(boolean indexing) {
        Ui.ui(() -> {
            this.indexing = indexing;
            if (indexingChip != null) indexingChip.setVisibility(indexing ? VISIBLE : GONE);
        });
    }

    @Override
    public void onShowText(String title, String text) {
        Ui.ui(() -> Dialogs.longText(activity, title, text));
    }

    @Override
    public void onEditorChanged() {
        Ui.ui(() -> {
            projectOpen = true;
            updateVisibility();
            postDelayed(this::ensureChromeVisible, 3000);
            if (Bridge.ready()) Bridge.query(() -> new Object[]{Bridge.editor().getProject().getPath(), Bridge.app().hasTempSceneOpen()}, r -> {
                projectPathCache = (String) r[0];
                // the hidden scene vanished behind our back (project reloaded): leave prefab mode
                if (inPrefabMode() && !prefabBusy && !(Boolean) r[1]) clearPrefabMode();
            });
            Bridge.query(() -> Bridge.editor() == null ? null : Bridge.editor().getScene(), scene -> {
                if (scene != null && !com.lumina.engine.prefab.PrefabStore.isTempScene(scene)) {
                    com.lumina.engine.team.TeamSession.get().here("scene", scene, "");
                    com.lumina.engine.team.TeamSession.get().requestScene(scene);
                    com.lumina.engine.team.TeamSceneSync.applyScene(scene);
                }
            });
            refreshAll();
            // keep the chosen tool for the new editor
            Bridge.gl(() -> Bridge.controls().actionSetTouchMode(tool));
        });
    }

    @Override
    public boolean openVisual(String file, String hints) {
        if (!host.openBlocks(file, hints)) return false;
        return true;
    }

    @Override
    public void onBackKey() {
        Ui.ui(() -> {
            if (!onBack()) exitProject();
        });
    }

    @Override
    public void showText(String text) {
        Ui.ui(() -> {
            AlertDialog d = Dialogs.longText(activity, Tr.t("ui_runtime_error", "Game error"), text);
            d.setButton(AlertDialog.BUTTON_NEGATIVE, Tr.t("ui_ask_ai", "Ask AI to fix"), (x, w) -> {
                showAiApi();
                ai.askToFix(text);
            });
        });
    }

    /** Called by the activity when the project is closed. */
    public void onProjectClosed() {
        com.lumina.engine.ui.tutorial.Tutorial.onProjectClosed();
        projectOpen = false;
        rebuildOnShow = true;
        pendingBuild = false;
        builtWidth = builtHeight = -1;
        prefabPath = null;
        prefabTemp = null;
        prefabReturn = null;
        prefabBusy = false;
        toolOpen = false;
        toolCloser = null;
        com.lumina.engine.team.TeamSession.get().here("", "", "");
        tileMap.onProjectClosed();
        hidePanels();
        updateVisibility();
    }

    public void refreshAll() {
        refreshTabs();
        refreshUndoRedo();
        elements.onEditorChanged();
        properties.onSelectionChanged();
        events.onSelectionChanged();
        groups.onSelectionChanged();
        animation.onEditorChanged();
        timeline.onEditorChanged();
        joints.refresh();
        variables.refresh();
        files.onEditorChanged();
        fileSystem.onEditorChanged();
        modelStudio.onEditorChanged();
        tileMap.onEditorChanged();
        plugins.onEditorChanged();
        projectSettings.onEditorChanged();
    }

    private void updateVisibility() {
        boolean show = projectOpen && !playing && !toolOpen;
        boolean wasVisible = getVisibility() == VISIBLE;
        setVisibility(show ? VISIBLE : GONE);
        if (show && (rebuildOnShow || !wasVisible)) {
            // The constructor built the chrome while this view was GONE. Landscape projects rebuild
            // through the orientation change; portrait projects never rotate, so ask for a rebuild
            // as soon as the shell is really shown and measured.
            requestBuildWhenReady();
        }
    }

    /**
     * Rebuild the chrome only when the shell is visible and has a real size. Retries a couple of times
     * (and from onLayout/onSizeChanged) because on the very first portrait project the window can still
     * be settling when the project load finishes.
     */
    private void requestBuildWhenReady() {
        pendingBuild = true;
        post(this::buildWhenReady);
        postDelayed(this::buildWhenReady, 250);
        postDelayed(this::buildWhenReady, 900);
    }

    private void buildWhenReady() {
        if (!pendingBuild) return;
        if (playing || toolOpen) { pendingBuild = false; return; }
        if (!projectOpen) return; // updateVisibility will ask again once the project is shown
        if (getVisibility() != VISIBLE) setVisibility(VISIBLE);
        if (getWidth() <= 0 || getHeight() <= 0) return; // onLayout / onSizeChanged will retry
        pendingBuild = false;
        rebuildOnShow = false;
        rebuildNow();
        chrome.requestLayout();
        invalidate();
    }

    private void rebuildNow() {
        build();
        builtWidth = getWidth();
        builtHeight = getHeight();
        builtLandscape = Ui.isLandscape(activity);
    }

    /** Safety net: if a freshly opened project somehow leaves the shell hidden or empty, restore it. */
    private void ensureChromeVisible() {
        if (!projectOpen || playing || toolOpen) return;
        if (getVisibility() != VISIBLE || chrome.getChildCount() == 0) {
            rebuildOnShow = true;
            updateVisibility();
            if (chrome.getChildCount() == 0 && getWidth() > 0 && getHeight() > 0) rebuildNow();
        }
    }

    /** A project is about to open: build the chrome ahead of time so it is ready when the shell appears. */
    public void prepareForProjectOpen() {
        Ui.ui(() -> {
            rebuildOnShow = true;
            build();
            requestBuildWhenReady();
        });
    }

    @Override
    protected void onSizeChanged(int w, int h, int oldw, int oldh) {
        super.onSizeChanged(w, h, oldw, oldh);
        if (pendingBuild && w > 0 && h > 0) post(this::buildWhenReady);
    }

    @Override
    protected void onLayout(boolean changed, int l, int t, int r, int b) {
        super.onLayout(changed, l, t, r, b);
        int w = r - l, h = b - t;
        if (w <= 0 || h <= 0) return;
        if (pendingBuild) {
            post(this::buildWhenReady);
            return;
        }
        // The chrome was built for the other orientation (or before the window had a size):
        // rebuild now that the view is measured.
        if (projectOpen && getVisibility() == VISIBLE && !playing && !toolOpen
                && builtWidth != w && builtLandscape != Ui.isLandscape(activity)) {
            requestBuildWhenReady();
        }
    }

    /** A full-screen LibGDX tool opened / closed (see TestApp.NativeHooks): hide the editor chrome while it is open, restore it on close. */
    @Override
    public void onFullscreenTool(boolean open, Runnable closer) {
        Ui.ui(() -> {
            toolOpen = open;
            toolCloser = open ? closer : null;
            updateVisibility();
            if (!open) {
                try {
                    files.refreshList(); // the tool may have created / changed files
                    fileSystem.refreshList();
                } catch (Throwable ignored) {
                }
            }
        });
    }

    public boolean isPlaying() { return playing; }
    public boolean isProjectOpen() { return projectOpen; }
    public boolean isIndexing() { return indexing; }
    public boolean isBuilding() { return playDialog != null; }

    /** Back key: close the panel first. Returns true when consumed. */
    public boolean onBack() {
        // a game is being played: Back returns to the editor (the shell is hidden while playing, so without this the activity closed the app)
        if (playing || (Bridge.app() != null && Bridge.app().isPlaying())) {
            Bridge.gl(() -> Bridge.app().play(null));
            return true;
        }
        if (toolOpen && toolCloser != null) {
            Runnable closer = toolCloser;
            Bridge.gl(closer);
            return true;
        }
        if (getVisibility() != VISIBLE) return false;
        if (com.lumina.engine.ui.tutorial.Tutorial.onBack(activity)) return true;
        if (panels.current() != null) {
            if (panels.current() instanceof FilesPanel && files.goUp()) return true;
            panels.hide();
            return true;
        }
        if (currentPanel() != null) {
            if (currentPanel() instanceof FilesPanel && files.goUp()) return true;
            hidePanels();
            return true;
        }
        if (inPrefabMode()) {
            leavePrefab();
            return true;
        }
        return false;
    }

    @Override
    protected void onConfigurationChanged(Configuration newConfig) {
        super.onConfigurationChanged(newConfig);
        post(this::rebuildNow);
    }

    @Override
    protected void onAttachedToWindow() {
        super.onAttachedToWindow();
        if (playing) post(this::showPlayOverlay);
    }

    @Override
    protected void onDetachedFromWindow() {
        super.onDetachedFromWindow();
        hidePlayOverlay();
        if (current == this && activity.isFinishing()) {
            current = null;
            if (team != null) team.dispose();
        }
    }

    /** True when the Gdx context is alive. */
    public static boolean gdxReady() {
        return Gdx.app != null;
    }
}
