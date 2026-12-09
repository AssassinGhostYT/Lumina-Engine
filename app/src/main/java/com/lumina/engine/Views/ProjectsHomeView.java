package com.lumina.engine.Views;

import android.app.Activity;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.res.AssetManager;
import android.content.res.ColorStateList;
import android.net.Uri;
import android.os.Handler;
import android.os.Looper;
import android.text.Editable;
import android.text.InputType;
import android.text.TextWatcher;
import android.view.LayoutInflater;
import android.view.View;
import android.widget.AdapterView;
import android.widget.ArrayAdapter;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.PopupMenu;
import android.widget.Spinner;
import android.widget.TextView;
import android.widget.Toast;

import androidx.appcompat.app.AlertDialog;
import androidx.appcompat.widget.SwitchCompat;
import androidx.core.content.ContextCompat;

import com.google.android.gms.ads.AdListener;
import com.google.android.gms.ads.AdRequest;
import com.google.android.gms.ads.AdView;
import com.google.android.gms.ads.LoadAdError;
import com.google.android.gms.ads.MobileAds;
import com.lumina.engine.Helpers.EngineSettings;
import com.lumina.engine.MainActivity;
import com.lumina.engine.editor.ui.sub.EditorField;
import com.lumina.engine.R;
import com.lumina.engine.remote.RemoteSettings;
import com.lumina.engine.team.TeamClient;
import com.lumina.engine.team.TeamCrdt;
import com.lumina.engine.team.TeamSession;
import com.lumina.engine.team.TeamSettings;
import com.lumina.engine.ui.Dialogs;
import com.lumina.engine.ui.FilePickerDialog;
import com.lumina.engine.ui.Ui;
import android.view.ViewGroup;

import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Date;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Native Android home screen (Projects / Templates / Community / Settings).
 * It is placed on top of the LibGDX editor surface and hidden while a project is open.
 */
public class ProjectsHomeView extends FrameLayout {

    /** Actions that need the hosting activity / the LibGDX app. */
    public interface Host {
        /** Open the project located at the given absolute path. */
        void openProject(File projectDir);
        void exportProject(File projectDir);
        void backupProject(File projectDir);
        void changeProjectIcon(File projectDir);
        void importProject();
        void openDonate();
    }

    private static final String[] LANG_NAMES = {"Español", "Inglés", "Francés", "Portugués", "Ruso", "Árabe"};
    private static final String[] LANG_CODES = {"es", "en", "fr", "br", "ru", "ar"};
    private static final String[] COMPILERS = {"javac", "ecj"};
    private static final String PREF_SHOW_ADS = "showAds";

    private final Activity activity;
    private final Host host;
    private final File projectsDir;
    private final Handler ui = new Handler(Looper.getMainLooper());
    private final ExecutorService io = Executors.newSingleThreadExecutor();

    private ImageView[] navIcons;
    private View[] pages;
    private LinearLayout projectsList;
    private TextView projectsCount, projectsEmpty;
    private LinearLayout inicioRecent, assetsList;
    private TextView assetsCount, assetsEmpty;
    private EditText search;
    private AdView adView;
    private View adContainer;
    private SwitchCompat adsSwitch;
    private boolean adLoading, adLoaded;

    public ProjectsHomeView(Activity activity, Host host) {
        super(activity);
        this.activity = activity;
        this.host = host;
        this.projectsDir = new File(activity.getFilesDir(), "projects");
        com.lumina.engine.ui.Tr.init(activity);
        LayoutInflater.from(activity).inflate(R.layout.home_screen, this, true);
        translateTree(this);
        setLayoutDirection(Ui.isRtl(activity) ? LAYOUT_DIRECTION_RTL : LAYOUT_DIRECTION_LTR);
        setupNavigation();
        setupInicio();
        setupProjects();
        setupAssets();
        setupLearn();
        setupTemplates();
        setupCommunity();
        setupSettings();
        setupAds();
        showPage(0);
        refresh();
        askLanguageOnFirstRun();
    }


    // ---------------------------------------------------------------- i18n

    static String T(String key, String def) {
        return com.lumina.engine.ui.Tr.t(key, def);
    }

    /** XML texts -> translated (keys derived from the English text). */
    private static final String[][] XML_KEYS = {
            {"Projects", "home_tab_projects"}, {"Learn", "home_tab_learn"}, {"Templates", "home_tab_templates"},
            {"Community", "home_tab_community"}, {"Settings", "home_tab_settings"}, {"Import", "import"},
            {"New project", "home_new_project"}, {"Search projects...", "home_search"}, {"No projects yet", "home_no_projects"},
            {"Templates & Examples", "home_templates_title"}, {"Jumpstart your game with ready-to-run starter projects and engine features", "home_templates_sub"},
            {"Learn by making games", "home_learn_title"}, {"(Experimental)", "home_experimental"}, {"Interactive tutorials guide every tap, step by step", "home_learn_sub"},
            {"Community & Support", "home_community_title"}, {"Connect with the Nebulon Engine developer community across the globe", "home_community_sub"},
            {"💖 Support Engine Development", "home_support"}, {"Nebulon Engine is developed with passion. Help keep updates and features coming!", "home_support_sub"},
            {"Donate", "home_donate"}, {"Engine Settings", "home_settings_title"}, {"Configure editor behaviors, code generation, and preferences", "home_settings_sub"},
            {"EDITOR & COMPILER", "home_editor_compiler"}, {"Interface Language", "home_language"}, {"Java Compiler Backend", "home_compiler"},
            {"Script Code Completion", "codeCompletion"}, {"Automatic Scene Saving", "autoSave"}, {"Persist Undo/Redo History", "saveUndoRedo"},
            {"Show ads", "home_show_ads"}, {"Ad", "home_ad_label"}, {"Hide ad", "home_ad_hide"},
            {"+ Use Template", "home_use_template"}, {"Join", "home_join"},
            {"Join team", "team_join_short"},
            {"Proyectos", "nav_proyectos"}, {"Assets", "nav_assets"}, {"Inicio", "nav_inicio"}, {"Ajustes", "nav_ajustes"},
            {"Imaginación sin límites. Crea, desarrolla y juega.", "nav_inicio_sub"},
            {"Proyectos recientes", "inicio_recent"}, {"Explora", "inicio_explore"},
            {"Aprender", "inicio_learn"}, {"Plantillas", "inicio_templates"}, {"Comunidad", "inicio_community"},
            {"Administra los recursos de tus proyectos", "assets_sub"}, {"0 recurso(s)", "home_assets_count"},
    };

    static void translateTree(View v) {
        if (v instanceof TextView) {
            String t = ((TextView) v).getText().toString();
            for (String[] k : XML_KEYS) if (k[0].equals(t)) { ((TextView) v).setText(T(k[1], t)); break; }
            if (v instanceof EditText) {
                CharSequence h = ((EditText) v).getHint();
                if (h != null) for (String[] k : XML_KEYS) if (k[0].contentEquals(h)) ((EditText) v).setHint(T(k[1], k[0]));
            }
        }
        if (v instanceof android.view.ViewGroup) {
            android.view.ViewGroup g = (android.view.ViewGroup) v;
            for (int i = 0; i < g.getChildCount(); i++) translateTree(g.getChildAt(i));
        }
    }

    // ---------------------------------------------------------------- learn (interactive tutorials)

    private void setupLearn() {
        LinearLayout list = findViewById(R.id.learn_list);
        for (com.lumina.engine.ui.tutorial.TutorialCatalog.Info t : com.lumina.engine.ui.tutorial.TutorialCatalog.all(activity)) {
            View card = LayoutInflater.from(activity).inflate(R.layout.home_item_template, list, false);
            ((TextView) card.findViewById(R.id.template_title)).setText(t.title);
            ((TextView) card.findViewById(R.id.template_tag)).setText(t.tag);
            ((TextView) card.findViewById(R.id.template_desc)).setText(t.description);
            TextView start = card.findViewById(R.id.template_use);
            start.setText(T("home_start_lesson", "▶ Start lesson"));
            start.setOnClickListener(v -> com.lumina.engine.ui.tutorial.TutorialCatalog.start(activity, t.id, projectsDir, dir -> {
                refresh();
                host.openProject(dir);
            }));
            list.addView(card);
        }
    }

    // ------------------------------------------------------ bottom navigation

    private void setupNavigation() {
        pages = new View[]{
                findViewById(R.id.page_inicio),
                findViewById(R.id.page_projects),
                findViewById(R.id.page_assets),
                findViewById(R.id.page_learn),
                findViewById(R.id.page_templates),
                findViewById(R.id.page_community),
                findViewById(R.id.page_settings)};
        navIcons = new ImageView[]{
                findViewById(R.id.nav_inicio),
                findViewById(R.id.nav_proyectos),
                findViewById(R.id.nav_assets),
                findViewById(R.id.nav_ajustes)};
        String[] labels = {T("nav_inicio", "Inicio"), T("nav_proyectos", "Proyectos"),
                T("nav_assets", "Assets"), T("nav_ajustes", "Ajustes")};
        for (int i = 0; i < navIcons.length; i++) {
            final String label = labels[i];
            navIcons[i].setContentDescription(label);
            if (android.os.Build.VERSION.SDK_INT >= 26) navIcons[i].setTooltipText(label);
            navIcons[i].setOnLongClickListener(v -> { toast(label); return true; });
        }
        findViewById(R.id.nav_inicio).setOnClickListener(v -> showPage(0));
        findViewById(R.id.nav_proyectos).setOnClickListener(v -> showPage(1));
        findViewById(R.id.nav_assets).setOnClickListener(v -> showPage(2));
        findViewById(R.id.nav_ajustes).setOnClickListener(v -> showPage(6));
        View blocks = findViewById(R.id.nav_bloques);
        String blockLabel = T("home_block_creator", "Crear Bloques");
        blocks.setContentDescription(blockLabel);
        if (android.os.Build.VERSION.SDK_INT >= 26) blocks.setTooltipText(blockLabel);
        blocks.setOnClickListener(v -> com.lumina.engine.ui.blocks.BlockCreatorActivity.open(activity));
        blocks.setOnLongClickListener(v -> { toast(blockLabel); return true; });
    }

    /** Shows one page; index matches the {@link #pages} array. */
    private void showPage(int index) {
        if (pages == null) return;
        for (int i = 0; i < pages.length; i++) {
            pages[i].setVisibility(i == index ? VISIBLE : GONE);
        }
        int nav = index == 0 ? 0 : index == 1 ? 1 : index == 2 ? 2 : index == 6 ? 3 : -1;
        if (navIcons != null) {
            for (int i = 0; i < navIcons.length; i++) {
                navIcons[i].setAlpha(i == nav ? 1f : 0.55f);
            }
        }
        if (index == 0) refreshInicio();
        if (index == 2) refreshAssets();
        if (index == 1) refresh();
    }

    // ------------------------------------------------------------ inicio

    private void setupInicio() {
        inicioRecent = findViewById(R.id.inicio_recent);
        findViewById(R.id.inicio_learn).setOnClickListener(v -> showPage(3));
        findViewById(R.id.inicio_templates).setOnClickListener(v -> showPage(4));
        findViewById(R.id.inicio_community).setOnClickListener(v -> showPage(5));
        refreshInicio();
    }

    private void refreshInicio() {
        if (inicioRecent == null) return;
        inicioRecent.removeAllViews();
        File[] files = projectsDir.listFiles(File::isDirectory);
        List<File> all = files == null ? new ArrayList<>() : new ArrayList<>(Arrays.asList(files));
        java.util.Collections.sort(all, (a, b) -> Long.compare(b.lastModified(), a.lastModified()));
        LayoutInflater inflater = LayoutInflater.from(activity);
        SimpleDateFormat format = new SimpleDateFormat("MMM d, yyyy", Locale.ENGLISH);
        int shown = 0;
        for (File project : all) {
            if (shown >= 3) break;
            View row = inflater.inflate(R.layout.home_item_project, inicioRecent, false);
            ((TextView) row.findViewById(R.id.project_name)).setText(project.getName());
            ((TextView) row.findViewById(R.id.project_date)).setText(format.format(new Date(project.lastModified())));
            row.setOnClickListener(v -> openProject(project));
            View menu = row.findViewById(R.id.project_menu);
            if (menu != null) menu.setOnClickListener(v -> showProjectMenu(project, menu));
            inicioRecent.addView(row);
            shown++;
        }
        if (shown == 0) {
            TextView empty = Ui.text(activity, T("home_no_projects", "No projects yet"), 14, Ui.TEXT_2);
            empty.setPadding(Ui.dp(activity, 12), Ui.dp(activity, 16), Ui.dp(activity, 12), Ui.dp(activity, 16));
            inicioRecent.addView(empty);
        }
    }

    // ------------------------------------------------------------ assets

    private void setupAssets() {
        assetsList = findViewById(R.id.assets_list);
        assetsCount = findViewById(R.id.assets_count);
        assetsEmpty = findViewById(R.id.assets_empty);
    }

    /** Scans the user's projects for image/audio/font resources and lists them. */
    private void refreshAssets() {
        if (assetsList == null) return;
        io.execute(() -> {
            final List<String[]> found = new ArrayList<>();
            File[] dirs = projectsDir.listFiles(File::isDirectory);
            if (dirs != null) {
                for (File d : dirs) {
                    scanAssets(d, d.getName(), found, 300);
                    if (found.size() >= 300) break;
                }
            }
            ui.post(() -> {
                if (assetsList == null) return;
                assetsList.removeAllViews();
                assetsCount.setText(String.format(T("home_assets_count", "%d recurso(s)"), found.size()));
                assetsEmpty.setVisibility(found.isEmpty() ? VISIBLE : GONE);
                LayoutInflater inflater = LayoutInflater.from(activity);
                for (String[] f : found) {
                    View row = inflater.inflate(R.layout.home_item_project, assetsList, false);
                    ((TextView) row.findViewById(R.id.project_name)).setText(f[0]);
                    ((TextView) row.findViewById(R.id.project_date)).setText(f[1]);
                    View menu = row.findViewById(R.id.project_menu);
                    if (menu != null) menu.setVisibility(View.GONE);
                    assetsList.addView(row);
                }
            });
        });
    }

    private static void scanAssets(File dir, String project, List<String[]> out, int cap) {
        if (out.size() >= cap) return;
        File[] files = dir.listFiles();
        if (files == null) return;
        for (File f : files) {
            if (out.size() >= cap) return;
            if (f.getName().startsWith(".")) continue;
            if (f.isDirectory()) { scanAssets(f, project, out, cap); continue; }
            String n = f.getName().toLowerCase(Locale.ROOT);
            if (n.endsWith(".png") || n.endsWith(".jpg") || n.endsWith(".jpeg") || n.endsWith(".webp")
                    || n.endsWith(".gif") || n.endsWith(".bmp") || n.endsWith(".svg")
                    || n.endsWith(".wav") || n.endsWith(".mp3") || n.endsWith(".ogg")
                    || n.endsWith(".ttf") || n.endsWith(".otf")) {
                out.add(new String[]{f.getName(), project});
            }
        }
    }

    // ------------------------------------------------------------ projects

    private void setupProjects() {
        projectsList = findViewById(R.id.projects_list);
        projectsCount = findViewById(R.id.projects_count);
        projectsEmpty = findViewById(R.id.projects_empty);
        search = findViewById(R.id.projects_search);
        findViewById(R.id.btn_new_project).setOnClickListener(v -> createNewProject());
        findViewById(R.id.btn_open).setOnClickListener(v -> host.importProject());
        findViewById(R.id.btn_join_team).setOnClickListener(v -> joinTeamFromHome());
        search.addTextChangedListener(new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s, int a, int b, int c) {}
            @Override public void onTextChanged(CharSequence s, int a, int b, int c) {}
            @Override public void afterTextChanged(Editable s) { refresh(); }
        });
    }

    /** Reload the projects list (safe to call from any thread). */
    public void refresh() {
        if (Looper.myLooper() != Looper.getMainLooper()) {
            ui.post(this::refresh);
            return;
        }
        File[] files = projectsDir.listFiles(File::isDirectory);
        List<File> all = files == null ? new ArrayList<>() : new ArrayList<>(Arrays.asList(files));
        java.util.Collections.sort(all, (a, b) -> Long.compare(b.lastModified(), a.lastModified()));
        projectsCount.setText(String.format(T("home_count", "%d project(s) in workspace"), all.size()));

        String query = search.getText().toString().trim().toLowerCase(Locale.ROOT);
        projectsList.removeAllViews();
        SimpleDateFormat format = new SimpleDateFormat("MMM d, yyyy HH:mm", Locale.ENGLISH);
        int shown = 0;
        boolean sharedHeader = false;
        LinearLayout cardRow = null;
        for (TeamSettings.Membership team : TeamSettings.shared(activity)) {
            if (team == null || team.projectPath == null) continue;
            if (team.ownerId != null && team.ownerId.equals(team.memberId)) continue;
            File dir = new File(team.projectPath);
            if (!dir.isDirectory()) continue;
            String label = (team.roomName == null || team.roomName.isEmpty() ? dir.getName() : team.roomName) + " · " + dir.getName();
            if (!label.toLowerCase(Locale.ROOT).contains(query)) continue;
            if (!sharedHeader) {
                TextView header = Ui.text(activity, T("home_shared_with_me", "Compartidos conmigo"), 13, Ui.TEXT_2);
                header.setTypeface(null, android.graphics.Typeface.BOLD);
                header.setPadding(Ui.dp(activity, 6), Ui.dp(activity, 10), Ui.dp(activity, 6), Ui.dp(activity, 4));
                projectsList.addView(header);
                sharedHeader = true;
            }
            if (cardRow == null) {
                cardRow = Ui.row(activity);
                cardRow.setPadding(0, 0, 0, Ui.dp(activity, 8));
                projectsList.addView(cardRow, Ui.matchWrap());
            }
            View card = createProjectCard(dir, label, T("team_shared", "Equipo compartido"));
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
            lp.setMargins(Ui.dp(activity, 4), 0, Ui.dp(activity, 4), 0);
            cardRow.addView(card, lp);
            if (cardRow.getChildCount() >= 2) cardRow = null;
            shown++;
        }
        if (cardRow != null) {
            if (cardRow.getChildCount() == 1) addCardFiller(cardRow);
            cardRow = null;
        }
        for (File project : all) {
            if (!project.getName().toLowerCase(Locale.ROOT).contains(query)) continue;
            if (cardRow == null) {
                cardRow = Ui.row(activity);
                cardRow.setPadding(0, 0, 0, Ui.dp(activity, 8));
                projectsList.addView(cardRow, Ui.matchWrap());
            }
            View card = createProjectCard(project, project.getName(), format.format(new Date(project.lastModified())));
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
            lp.setMargins(Ui.dp(activity, 4), 0, Ui.dp(activity, 4), 0);
            cardRow.addView(card, lp);
            if (cardRow.getChildCount() >= 2) cardRow = null;
            shown++;
        }
        if (cardRow != null && cardRow.getChildCount() == 1) addCardFiller(cardRow);
        projectsEmpty.setText(all.isEmpty() ? T("home_no_projects", "No projects yet") : T("home_no_match", "No matching projects"));
        projectsEmpty.setVisibility(shown == 0 ? VISIBLE : GONE);
    }

    /** Join a team from the home screen: the workspace is created and opened automatically. */
    private void joinTeamFromHome() {
        Dialogs.input(activity, T("team_join", "Join with an invite"), T("team_invite_paste", "Paste room#code"), "", value -> {
            String raw = value == null ? "" : value.trim();
            int hash = raw.indexOf('#');
            return hash <= 0 || hash == raw.length() - 1 ? T("team_bad_invite", "Format: room#code") : null;
        }, value -> {
            String[] parts = value.trim().split("#", 2);
            Dialogs.input(activity, T("team_your_name", "Your name"), "", android.os.Build.MODEL,
                    v -> v.trim().isEmpty() ? T("team_need_name", "Write a name") : null, name -> {
                        joinTeamWorkspace(parts[0].trim(), parts[1].trim(), name.trim());
                    });
        });
    }

    private void joinTeamWorkspace(String roomId, String code, String name) {
        toast(T("team_joining", "Joining team…"));
        io.execute(() -> {
            String fail = null;
            File dir = null;
            try {
                TeamClient client = new TeamClient();
                TeamClient.Auth auth = client.join(activity, roomId, code, name);
                if (auth == null || auth.room == null || auth.me == null || auth.token == null || auth.token.isEmpty())
                    throw new Exception("bad_response");
                dir = createWorkspace(auth.room.name);
                if (dir == null) throw new Exception("workspace_failed");
                TeamSettings.Membership m = new TeamSettings.Membership();
                m.server = RemoteSettings.server(activity);
                m.roomId = auth.room.id;
                m.roomName = auth.room.name;
                m.ownerId = auth.room.ownerId;
                m.inviteCode = auth.room.inviteCode;
                m.token = auth.token;
                m.memberId = auth.me.id;
                m.name = auth.me.name;
                m.role = auth.me.role;
                m.projectPath = dir.getAbsolutePath();
                materializeTeamProject(client, m, dir);
                TeamSettings.save(activity, m.projectPath, m);
                TeamSession.get().init(activity);
            } catch (Exception e) {
                fail = e.getMessage() == null || e.getMessage().isEmpty() ? e.toString() : e.getMessage();
            }
            final String error = fail;
            final File workspace = dir;
            ui.post(() -> {
                if (error != null) {
                    toast(T("team_join_failed", "Could not join") + ": " + error);
                    return;
                }
                TeamSession.get().load(activity, workspace.getAbsolutePath(), () -> host.openProject(workspace));
            });
        });
    }

    /** Writes the text files the owner published into the new workspace before opening it. */
    private void materializeTeamProject(TeamClient client, TeamSettings.Membership m, File dir) throws Exception {
        Map<String, TeamClient.FileState> snapshots = client.files(m);
        if (snapshots == null || snapshots.isEmpty()) return;
        String root = dir.getCanonicalPath() + File.separator;
        for (Map.Entry<String, TeamClient.FileState> entry : snapshots.entrySet()) {
            String path = entry.getKey();
            if (path == null || path.isEmpty() || path.startsWith("/") || path.contains("..") || path.contains("\\")) continue;
            TeamClient.FileState state = entry.getValue();
            if (state == null || state.ops == null || state.ops.isEmpty()) continue;
            TeamCrdt crdt = new TeamCrdt(TeamSettings.site(activity));
            crdt.applyAll(state.ops);
            String text = crdt.text();
            if (text == null || text.isEmpty()) continue;
            File target = new File(dir, path);
            String full = target.getCanonicalPath();
            if (!full.startsWith(root)) continue;
            File parent = target.getParentFile();
            if (parent != null) parent.mkdirs();
            Files.write(target.toPath(), text.getBytes(StandardCharsets.UTF_8));
        }
    }

    private File createWorkspace(String roomName) {
        String base = roomName == null ? "" : roomName.trim().replaceAll("[^A-Za-z0-9_]+", "_");
        while (base.startsWith("_")) base = base.substring(1);
        while (base.endsWith("_")) base = base.substring(0, base.length() - 1);
        if (base.isEmpty()) base = "Equipo";
        if (base.length() > 40) base = base.substring(0, 40);
        if (base.matches("[0-9].*")) base = "Equipo_" + base;
        File dir = new File(projectsDir, base);
        int n = 2;
        while (dir.exists()) dir = new File(projectsDir, base + "_" + (n++));
        if (!dir.mkdirs()) return null;
        createDefaultPaths(dir);
        ProjectDialogs.writeProjectLanguage(dir, "java");
        ProjectDialogs.writeOrientation(activity, dir, true);
        new File(dir, "scenes").mkdirs();
        new File(dir, "configs").mkdirs();
        return dir;
    }

    private void openProject(File project) {
        createDefaultPaths(project);
        host.openProject(project);
    }

    private void showProjectMenu(File project, View anchor) {
        PopupMenu menu = new PopupMenu(activity, anchor);
        menu.getMenu().add(0, 5, 1, T("home_edit_project", "Edit project"));
        menu.getMenu().add(0, 7, 2, T("home_change_icon", "Change icon"));
        menu.getMenu().add(0, 6, 3, T("ui_duplicate", "Duplicate"));
        menu.getMenu().add(0, 2, 4, T("home_export", "Export APK"));
        menu.getMenu().add(0, 3, 5, T("home_download_zip", "Download complete project (.zip)"));
        menu.getMenu().add(0, 4, 6, T("delete", "Delete"));
        menu.setOnMenuItemClickListener(item -> {
            switch (item.getItemId()) {
                case 5: ProjectDialogs.edit(activity, project, this::refresh); break;
                case 7: host.changeProjectIcon(project); break;
                case 6: ProjectDialogs.duplicate(activity, project, this::refresh); break;
                case 2: host.exportProject(project); break;
                case 3: host.backupProject(project); break;
                case 4: confirmDelete(project); break;
            }
            return true;
        });
        menu.show();
    }

    private void addCardFiller(LinearLayout row) {
        View filler = new View(activity);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, 1, 1f);
        lp.setMargins(Ui.dp(activity, 4), 0, Ui.dp(activity, 4), 0);
        row.addView(filler, lp);
    }

    private View createProjectCard(File project, String label, String date) {
        LinearLayout card = Ui.column(activity);
        card.setPadding(Ui.dp(activity, 8), Ui.dp(activity, 8), Ui.dp(activity, 8), Ui.dp(activity, 8));
        card.setMinimumHeight(Ui.dp(activity, 138));
        card.setClickable(true);
        card.setFocusable(true);
        android.graphics.drawable.GradientDrawable cardBg = Ui.rounded(Ui.SURFACE_2, Ui.dp(activity, 12), Ui.BORDER, Ui.dp(activity, 1));
        card.setBackground(new android.graphics.drawable.RippleDrawable(
                ColorStateList.valueOf(0x33FFFFFF), cardBg, Ui.rounded(0xFFFFFFFF, Ui.dp(activity, 12))));

        FrameLayout top = new FrameLayout(activity);
        ImageView icon = new ImageView(activity);
        icon.setPadding(Ui.dp(activity, 12), Ui.dp(activity, 12), Ui.dp(activity, 12), Ui.dp(activity, 12));
        icon.setScaleType(ImageView.ScaleType.CENTER_INSIDE);
        icon.setBackgroundResource(R.drawable.home_icon_box);
        FrameLayout.LayoutParams iconLp = new FrameLayout.LayoutParams(Ui.dp(activity, 54), Ui.dp(activity, 54));
        iconLp.gravity = android.view.Gravity.CENTER;
        top.addView(icon, iconLp);
        File custom = projectIcon(project);
        if (custom != null) {
            icon.setPadding(0, 0, 0, 0);
            icon.setImageTintList(null);
            icon.setScaleType(ImageView.ScaleType.CENTER_CROP);
            icon.setClipToOutline(true);
            FilePickerDialog.thumb(icon, custom, Ui.dp(activity, 54));
        } else {
            icon.setImageResource(R.drawable.ic_lumina_folder);
            icon.setImageTintList(ColorStateList.valueOf(Ui.TEXT_2));
        }

        TextView menu = Ui.text(activity, "⋮", 20, Ui.TEXT_2);
        menu.setGravity(android.view.Gravity.CENTER);
        menu.setTypeface(null, android.graphics.Typeface.BOLD);
        menu.setBackground(Ui.ripple(0, Ui.dp(activity, 19)));
        FrameLayout.LayoutParams menuLp = new FrameLayout.LayoutParams(Ui.dp(activity, 38), Ui.dp(activity, 38));
        menuLp.gravity = android.view.Gravity.TOP | android.view.Gravity.END;
        top.addView(menu, menuLp);
        card.addView(top, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, Ui.dp(activity, 68)));

        TextView name = Ui.text(activity, label, 14, Ui.TEXT);
        name.setTypeface(null, android.graphics.Typeface.BOLD);
        name.setGravity(android.view.Gravity.CENTER);
        name.setMaxLines(2);
        name.setEllipsize(android.text.TextUtils.TruncateAt.END);
        LinearLayout.LayoutParams nameLp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        nameLp.topMargin = Ui.dp(activity, 6);
        card.addView(name, nameLp);

        TextView when = Ui.text(activity, date, 11, Ui.TEXT_3);
        when.setGravity(android.view.Gravity.CENTER);
        when.setMaxLines(1);
        when.setEllipsize(android.text.TextUtils.TruncateAt.END);
        LinearLayout.LayoutParams dateLp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        dateLp.topMargin = Ui.dp(activity, 2);
        card.addView(when, dateLp);

        card.setOnClickListener(v -> openProject(project));
        menu.setOnClickListener(v -> showProjectMenu(project, menu));
        card.setContentDescription(label);
        return card;
    }

    private static File projectIcon(File project) {
        File[] files = new File(project, "icon").listFiles();
        if (files == null) return null;
        for (File f : files) {
            String n = f.getName().toLowerCase(Locale.ROOT);
            if (n.endsWith(".png") || n.endsWith(".jpg") || n.endsWith(".jpeg") || n.endsWith(".webp")) return f;
        }
        return null;
    }

    private void confirmDelete(File project) {
        new AlertDialog.Builder(activity)
                .setTitle(T("home_delete_project", "Delete project"))
                .setMessage(String.format(T("home_delete_msg", "Delete \"%s\"? This can't be undone."), project.getName()))
                .setPositiveButton(T("delete", "Delete"), (d, w) -> io.execute(() -> {
                    boolean ok = deleteRecursive(project);
                    ui.post(() -> {
                        toast(ok ? T("home_deleted", "Project deleted.") : T("ui_failed", "Failed"));
                        refresh();
                    });
                }))
                .setNegativeButton(T("cancel", "Cancel"), null)
                .show();
    }

    private void createNewProject() {
        ProjectDialogs.create(activity, projectsDir, dir -> {
            refresh();
            host.openProject(dir);
        });
    }

    // ----------------------------------------------------------- templates

    private void setupTemplates() {
        LinearLayout list = findViewById(R.id.templates_list);
        LayoutInflater inflater = LayoutInflater.from(activity);
        AssetManager assets = activity.getAssets();
        List<String> examples = new ArrayList<>();
        try {
            String[] names = assets.list("files/examples");
            if (names != null)
                for (String n : names)
                    if (!n.endsWith(".txt")) examples.add(n);
        } catch (Exception ignored) {}

        // Known templates first, in the designed order; any other example after them.
        String[] order = {"City3D", "HorrorHouse3D", "EndlessRoad3D", "SeaDock3D", "StarValley", "platformer", "CarsExample", "Paul", "example1"};
        List<String> sorted = new ArrayList<>();
        for (String o : order) if (examples.remove(o)) sorted.add(o);
        sorted.addAll(examples);

        for (String folder : sorted) {
            String[] info = templateInfo(folder);
            View card = inflater.inflate(R.layout.home_item_template, list, false);
            ((TextView) card.findViewById(R.id.template_title)).setText(T("tpl_" + folder + "_title", info[0]));
            ((TextView) card.findViewById(R.id.template_tag)).setText(T("tpl_" + folder + "_tag", info[1]));
            ((TextView) card.findViewById(R.id.template_desc)).setText(T("tpl_" + folder + "_desc", info[2]));
            ((TextView) card.findViewById(R.id.template_use)).setText(T("home_use_template", "+ Use Template"));
            card.findViewById(R.id.template_use).setOnClickListener(v -> useTemplate(folder));
            list.addView(card);
        }
    }

    /** {title, tag, description} for an example folder. */
    private String[] templateInfo(String folder) {
        switch (folder) {
            case "StarValley":
                return new String[]{"Star Valley RPG", "RPG / Adventure",
                        "Drive your vehicle with on-screen joystick, collect collectibles, Day/Night lighting system and compass navigation."};
            case "platformer":
                return new String[]{"2D Platformer", "Action / Platformer",
                        "Classic 2D platformer starter kit with jump physics, obstacle colliders, and level mechanics."};
            case "CarsExample":
                return new String[]{"Vehicle Physics", "Simulation / Physics",
                        "2D car steering simulation utilizing Box2D joint physics, friction, and suspension tuning."};
            case "Paul":
                return new String[]{"Character Demo", "Platformer",
                        "Animated player character controller demonstrating state machine actions and sprite animations."};
            case "City3D":
                return new String[]{"3D City Drive", "3D / Driving",
                        "Drive a car with real wheels through a small 3D city: joystick or pedals, follow camera, minimap camera view and traffic."};
            case "HorrorHouse3D":
                return new String[]{"3D Horror House", "3D / Horror",
                        "Walk around a house at night, find the key, open creaking doors, climb the stairs and explore with a flashlight. Inventory, sounds and screen effects."};
            case "EndlessRoad3D":
                return new String[]{"3D Endless Racer", "3D / Arcade",
                        "Endless highway: dodge traffic, collect coins, speed grows with the distance. Score, distance and speed on the HUD."};
            case "SeaDock3D":
                return new String[]{"3D Sea Dock", "3D / Relax",
                        "A pier on a calm sea with customizable water simulation. Walk to the bench and tap Sit: the camera sits down and stands up again."};
            case "example1":
                return new String[]{"2D Starter Core", "Starter",
                        "Clean empty scene with 2D camera viewport, physics world, gravity and joints ready to build on."};
            default:
                return new String[]{folder, "Example", readAssetText("files/examples/" + folder + ".txt")};
        }
    }

    private void useTemplate(String folder) {
        askProjectName(T("home_use_template", "Use template"), folder, name -> {
            File target = new File(projectsDir, name);
            toast(T("home_creating", "Creating project..."));
            io.execute(() -> {
                try {
                    copyAssetDir(activity.getAssets(), "files/examples/" + folder, target);
                    createDefaultPaths(target);
                    ui.post(() -> {
                        toast(T("home_created", "Project created") + ": " + name);
                        search.setText("");
                        showPage(1);
                        refreshInicio();
                        refresh();
                    });
                } catch (Exception | Error e) {
                    deleteRecursive(target);
                    ui.post(() -> {
                        toast(T("ui_failed", "Failed") + ": " + e);
                        refresh();
                    });
                }
            });
        });
    }

    // ----------------------------------------------------------- community

    private void setupCommunity() {
        LinearLayout list = findViewById(R.id.community_list);
        findViewById(R.id.btn_donate).setOnClickListener(v -> host.openDonate());
        String[][] links = com.lumina.engine.ui.CommunityLinks.all();
        LayoutInflater inflater = LayoutInflater.from(activity);
        for (String[] link : links) {
            View row = inflater.inflate(R.layout.home_item_community, list, false);
            ((TextView) row.findViewById(R.id.community_title)).setText(T("home_c_" + link[0], link[1]));
            ((TextView) row.findViewById(R.id.community_desc)).setText(T("home_c_" + link[0] + "_desc", link[2]));
            ((TextView) row.findViewById(R.id.community_join)).setText(T("home_join", "Join"));
            row.findViewById(R.id.community_join).setOnClickListener(v -> openUrl(link[3]));
            list.addView(row);
        }
    }

    private void openUrl(String url) {
        try {
            activity.startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse(url)));
        } catch (Exception e) {
            toast(T("home_no_app", "No app found to open the link."));
        }
    }

    // ------------------------------------------------------------ settings

    private void setupSettings() {
        SharedPreferences prefs = prefs();

        Spinner language = findViewById(R.id.setting_language);
        language.setAdapter(spinnerAdapter(LANG_NAMES));
        String currentLang = prefs.getString("lang", "es");
        language.setSelection(Math.max(0, Arrays.asList(LANG_CODES).indexOf(currentLang)));
        language.setOnItemSelectedListener(new SimpleSelection(position -> {
            String code = LANG_CODES[position];
            if (code.equals(prefs().getString("lang", "es"))) return;
            prefs().edit().putString("lang", code).putBoolean("langSelected", true).commit();
            askRestart();
        }));

        Spinner compiler = findViewById(R.id.setting_compiler);
        compiler.setAdapter(spinnerAdapter(COMPILERS));
        compiler.setSelection(Math.max(0, Arrays.asList(COMPILERS).indexOf(prefs.getString("compiler", "javac"))));
        compiler.setOnItemSelectedListener(new SimpleSelection(position ->
                prefs().edit().putString("compiler", COMPILERS[position]).apply()));

        bindSwitch(R.id.setting_completion, "Auto Completion");
        bindSwitch(R.id.setting_autosave, "AutoSave");
        bindSwitch(R.id.setting_undo, "SaveUndoRedo");

        adsSwitch = findViewById(R.id.setting_ads);
        styleSwitch(adsSwitch);
        adsSwitch.setChecked(prefs().getBoolean(PREF_SHOW_ADS, true));
        adsSwitch.setOnCheckedChangeListener((b, checked) -> {
            prefs().edit().putBoolean(PREF_SHOW_ADS, checked).apply();
            applyAdsPreference();
        });

        // icon size (small / medium / large) used by the editor toolbars
        LinearLayout card = (LinearLayout) findViewById(R.id.setting_undo).getParent();
        addGitHubCard((LinearLayout) card.getParent(), card);
        TextView label = new TextView(activity);
        label.setText(T("ui_icon_size", "Icon size"));
        label.setTextColor(color(R.color.home_text_secondary));
        label.setTextSize(14);
        label.setPadding(0, dp(14), 0, dp(6));
        card.addView(label);
        String[] sizeKeys = {"small", "medium", "large"};
        String[] sizeNames = {T("ui_small", "Small"), T("ui_medium", "Medium"), T("ui_large", "Large")};
        FrameLayout box = new FrameLayout(activity);
        Spinner sizes = new Spinner(activity);
        sizes.setBackgroundResource(R.drawable.home_input_bg);
        sizes.setAdapter(spinnerAdapter(sizeNames));
        sizes.setSelection(Math.max(0, Arrays.asList(sizeKeys).indexOf(Ui.iconSize(activity))));
        sizes.setOnItemSelectedListener(new SimpleSelection(position ->
                prefs().edit().putString(Ui.PREF_ICON_SIZE, sizeKeys[position]).apply()));
        box.addView(sizes, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(44)));
        card.addView(box, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
    }

    /** "GitHub" row of the settings page: shows the account and opens the connection page. */
    private void addGitHubCard(LinearLayout parent, View before) {
        LinearLayout row = new LinearLayout(activity);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(android.view.Gravity.CENTER_VERTICAL);
        row.setBackgroundResource(R.drawable.home_card_bg);
        row.setPadding(dp(16), dp(14), dp(16), dp(14));
        android.widget.ImageView icon = new android.widget.ImageView(activity);
        icon.setImageResource(R.drawable.ic_lumina_git);
        icon.setColorFilter(color(R.color.home_text));
        row.addView(icon, new LinearLayout.LayoutParams(dp(28), dp(28)));
        LinearLayout texts = new LinearLayout(activity);
        texts.setOrientation(LinearLayout.VERTICAL);
        texts.setPadding(dp(14), 0, dp(14), 0);
        TextView title = new TextView(activity);
        title.setText(T("gh_title", "GitHub"));
        title.setTextColor(color(R.color.home_text));
        title.setTextSize(16);
        title.setTypeface(android.graphics.Typeface.DEFAULT_BOLD);
        final TextView sub = new TextView(activity);
        sub.setTextColor(color(R.color.home_text_secondary));
        sub.setTextSize(13);
        texts.addView(title);
        texts.addView(sub);
        row.addView(texts, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1));
        TextView arrow = new TextView(activity);
        arrow.setText(Ui.isRtl(activity) ? "‹" : "›");
        arrow.setTextColor(color(R.color.home_text_secondary));
        arrow.setTextSize(24);
        row.addView(arrow);
        final Runnable refreshSub = () -> {
            com.lumina.engine.git.GitHubApi.User u = com.lumina.engine.git.GitHubSession.user(activity);
            boolean on = com.lumina.engine.git.GitHubSession.connected(activity);
            sub.setText(on ? T("gh_connected_as", "Connected as") + " @" + (u == null ? "" : u.login)
                    : T("gh_not_connected", "Not connected"));
            sub.setTextColor(on ? color(R.color.home_accent) : color(R.color.home_text_secondary));
        };
        refreshSub.run();
        row.setOnClickListener(v -> com.lumina.engine.git.ui.GitHubConnect.show(activity, refreshSub));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.topMargin = dp(18);
        parent.addView(row, parent.indexOfChild(before), lp);
        // the original card had its own top margin; keep spacing even
        ((LinearLayout.LayoutParams) before.getLayoutParams()).topMargin = dp(14);
    }

    private void bindSwitch(int id, String key) {
        SwitchCompat s = findViewById(id);
        styleSwitch(s);
        s.setChecked(prefs().getBoolean(key, true));
        s.setOnCheckedChangeListener((b, checked) -> prefs().edit().putBoolean(key, checked).apply());
    }

    private void styleSwitch(SwitchCompat s) {
        int[][] states = {{android.R.attr.state_checked}, {}};
        s.setThumbTintList(new ColorStateList(states, new int[]{0xFFFFFFFF, 0xFFBDBDBD}));
        s.setTrackTintList(new ColorStateList(states, new int[]{color(R.color.home_accent), 0xFF555555}));
    }

    // --------------------------------------------------------------- ads

    /** Sets up the small bottom banner. Ads are only ever shown on the projects home screen. */
    private void setupAds() {
        adContainer = findViewById(R.id.home_ad_container);
        adView = findViewById(R.id.home_ad_banner);
        findViewById(R.id.home_ad_hide).setOnClickListener(v -> {
            prefs().edit().putBoolean(PREF_SHOW_ADS, false).apply();
            applyAdsPreference();
            toast(T("home_ads_hidden", "Ad hidden. You can enable it again in Settings."));
        });
        applyAdsPreference();
    }

    private void applyAdsPreference() {
        if (adContainer == null || adView == null) return;
        boolean show = prefs().getBoolean(PREF_SHOW_ADS, true);
        if (adsSwitch != null && adsSwitch.isChecked() != show) adsSwitch.setChecked(show);
        if (!show) {
            adContainer.setVisibility(GONE);
            adView.pause();
            return;
        }
        loadBanner();
        updateAdVisibility();
    }

    private void loadBanner() {
        if (adView == null || adLoaded || adLoading) return;
        adLoading = true;
        MobileAds.initialize(activity, status -> activity.runOnUiThread(() -> {
            if (adView == null) return;
            adView.setAdListener(new AdListener() {
                @Override public void onAdLoaded() {
                    adLoading = false;
                    adLoaded = true;
                    updateAdVisibility();
                }
                @Override public void onAdFailedToLoad(LoadAdError error) {
                    adLoading = false;
                    adLoaded = false;
                    updateAdVisibility();
                }
            });
            adView.loadAd(new AdRequest.Builder().build());
        }));
    }

    /** Shows the banner only when it has fill, the user allows ads and the home is on screen. */
    private void updateAdVisibility() {
        if (adContainer == null || adView == null) return;
        boolean show = adLoaded && prefs().getBoolean(PREF_SHOW_ADS, true) && isShown();
        adContainer.setVisibility(show ? VISIBLE : GONE);
        if (show) adView.resume(); else adView.pause();
    }

    @Override
    protected void onAttachedToWindow() {
        super.onAttachedToWindow();
        if (prefs().getBoolean(PREF_SHOW_ADS, true)) loadBanner();
        updateAdVisibility();
    }

    @Override
    protected void onVisibilityChanged(View changedView, int visibility) {
        super.onVisibilityChanged(changedView, visibility);
        if (adView == null) return;
        if (visibility == VISIBLE && prefs().getBoolean(PREF_SHOW_ADS, true)) loadBanner();
        updateAdVisibility();
    }

    @Override
    protected void onDetachedFromWindow() {
        if (adView != null) adView.destroy();
        super.onDetachedFromWindow();
    }

    private ArrayAdapter<String> spinnerAdapter(String[] items) {
        ArrayAdapter<String> adapter = new ArrayAdapter<>(activity, R.layout.home_spinner_item, items);
        adapter.setDropDownViewResource(R.layout.home_spinner_item);
        return adapter;
    }

    private void askRestart() {
        new AlertDialog.Builder(activity)
                .setTitle(T("ui_restart", "Restart required"))
                .setMessage(T("langNextTime", "The new language will be applied after restarting Nebulon Engine."))
                .setPositiveButton(T("ui_restart_now", "Restart now"), (d, w) -> restartApp())
                .setNegativeButton(T("cancel", "Later"), null)
                .show();
    }

    private void askLanguageOnFirstRun() {
        if (prefs().getBoolean("langSelected", false) || "es".equals(prefs().getString("lang", "es"))) return;
        new AlertDialog.Builder(activity)
                .setTitle("Idioma")
                .setCancelable(false)
                .setItems(LANG_NAMES, (d, which) -> {
                    String code = LANG_CODES[which];
                    boolean changed = !code.equals(prefs().getString("lang", "es"));
                    // commit() (not apply): the process restarts right after
                    prefs().edit().putString("lang", code).putBoolean("langSelected", true).commit();
                    if (changed) restartApp();
                })
                .show();
    }

    private void restartApp() {
        Intent intent = new Intent(activity, MainActivity.class);
        intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TASK);
        activity.startActivity(intent);
        activity.finishAffinity();
        Runtime.getRuntime().exit(0);
    }

    // ------------------------------------------------------------- helpers

    private interface NameCallback { void onName(String name); }

    private void askProjectName(String title, String defaultName, NameCallback callback) {
        EditText input = new EditText(activity);
        input.setText(defaultName);
        input.setSingleLine(true);
        input.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS);
        input.selectAll();
        FrameLayout container = new FrameLayout(activity);
        int pad = dp(20);
        container.setPadding(pad, dp(8), pad, 0);
        container.addView(input);

        AlertDialog dialog = new AlertDialog.Builder(activity)
                .setTitle(title)
                .setMessage(T("home_name_rule", "Project name (A-Z, a-z, 0-9, _):"))
                .setView(container)
                .setPositiveButton(T("home_create", "Create"), null)
                .setNegativeButton("Cancel", null)
                .create();
        dialog.setOnShowListener(d -> dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(v -> {
            String name = input.getText().toString().trim().replace(" ", "_");
            if (name.isEmpty()) {
                input.setError(T("emptyError", "Enter a name"));
                return;
            }
            for (char c : name.toCharArray()) {
                if (!EditorField.allowedChars.contains(String.valueOf(c))) {
                    input.setError(T("ui_bad_char", "Not allowed") + ": " + c);
                    return;
                }
            }
            if (new File(projectsDir, name).exists()) {
                input.setError(T("projectConflict", "A project with this name already exists"));
                return;
            }
            dialog.dismiss();
            callback.onName(name);
        }));
        dialog.show();
    }

    private static void createDefaultPaths(File project) {
        for (String path : new String[]{"sounds", "anims", "images", "files", "icon"}) {
            File child = new File(project, path);
            if (!child.exists()) child.mkdirs();
        }
    }

    private static void copyAssetDir(AssetManager assets, String assetPath, File target) throws Exception {
        String[] children = assets.list(assetPath);
        if (children == null || children.length == 0) {
            // A file (asset folders are never empty in the APK).
            File parent = target.getParentFile();
            if (parent != null) parent.mkdirs();
            try (InputStream in = assets.open(assetPath); OutputStream out = new FileOutputStream(target)) {
                byte[] buffer = new byte[16 * 1024];
                int read;
                while ((read = in.read(buffer)) != -1) out.write(buffer, 0, read);
            }
            return;
        }
        target.mkdirs();
        for (String child : children)
            copyAssetDir(assets, assetPath + "/" + child, new File(target, child));
    }

    private static boolean deleteRecursive(File file) {
        File[] children = file.listFiles();
        if (children != null)
            for (File child : children) deleteRecursive(child);
        return file.delete() || !file.exists();
    }

    private String readAssetText(String path) {
        try (InputStream in = activity.getAssets().open(path)) {
            byte[] data = new byte[in.available()];
            int read = in.read(data);
            return new String(data, 0, Math.max(read, 0), "UTF-8").trim();
        } catch (Exception e) {
            return "";
        }
    }

    private SharedPreferences prefs() {
        if (EngineSettings.get() == null) EngineSettings.init(activity);
        return EngineSettings.get();
    }

    private int color(int id) {
        return ContextCompat.getColor(activity, id);
    }

    private int dp(int value) {
        return Math.round(value * getResources().getDisplayMetrics().density);
    }

    public void toast(String message) {
        com.lumina.engine.ui.Snack.show(message);
    }

    /** Spinner listener that ignores the initial callback fired by setSelection. */
    private static class SimpleSelection implements AdapterView.OnItemSelectedListener {
        interface OnPick { void pick(int position); }
        private final OnPick onPick;
        private boolean first = true;
        SimpleSelection(OnPick onPick) { this.onPick = onPick; }
        @Override public void onItemSelected(AdapterView<?> parent, View view, int position, long id) {
            if (first) { first = false; return; }
            onPick.pick(position);
        }
        @Override public void onNothingSelected(AdapterView<?> parent) {}
    }
}
