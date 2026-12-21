package com.lumina.engine.ui.panels;

import android.content.Context;
import android.content.res.ColorStateList;
import android.graphics.Typeface;
import android.view.Gravity;
import android.view.View;
import android.widget.GridLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import com.lumina.engine.R;
import com.lumina.engine.ui.Bridge;
import com.lumina.engine.ui.EditorShell;
import com.lumina.engine.ui.PanelHost;
import com.lumina.engine.ui.Tr;
import com.lumina.engine.ui.Ui;

/** "Add element" sheet with a described card per element type. */
public class AddItemPanel implements PanelHost.Panel {
    private final EditorShell shell;

    public AddItemPanel(EditorShell shell) {
        this.shell = shell;
    }

    /** When set by the hierarchy’s “Add child” action, the new element is moved inside it. */
    public String pendingParent;

    private void addNew(Context c, Runnable add) {
        final String parent = pendingParent;
        pendingParent = null;
        Bridge.gl(() -> {
            add.run();
            if (parent != null && !parent.isEmpty() && Bridge.app() != null && Bridge.app().getEditor() != null) {
                com.badlogic.gdx.scenes.scene2d.Actor selected = Bridge.app().getEditor().getSelectedActor();
                if (selected != null) com.lumina.engine.editor.ui.ItemActions.moveInto(Bridge.app(), selected.getName(), parent);
            }
        });
    }

    @Override public String title() { return Tr.t("ui_add_element", "Add element"); }
    @Override public int icon() { return R.drawable.ic_lumina_add; }

    // {translation key, english name, type for icon, english description, arabic description}
    static final String[][] BODIES = {
            {"boxBody", "Box", "Box", "A rectangle with physics. Players, walls, platforms.", "مستطيل بفيزياء: لاعب، جدار، منصة."},
            {"circleBody", "Circle", "Circle", "A round body: balls, wheels, coins.", "جسم دائري: كرة، عجلة، عملة."},
            {"textItem", "Text", "Text", "Show text: score, titles, messages.", "عرض نص: النقاط، العناوين، الرسائل."},
            {"joystickItem", "Joystick", "Joystick", "On-screen joystick to control the player.", "عصا تحكم على الشاشة لتحريك اللاعب."},
            {"progressBar", "Progress bar", "Progress", "Health bars, loading bars, timers.", "شريط الصحة أو التحميل أو المؤقت."},
            {"customBody", "Custom shape", "Custom", "Body with a custom collider shape (polygon).", "جسم بشكل تصادم مخصص (مضلع)."},
            {"particleEffect", "Particles", "Particle", "Fire, smoke, sparks, rain effects.", "تأثيرات: نار، دخان، شرر، مطر."},
            {"camera", "Camera", "Camera", "Controls what part of the world is visible.", "تتحكم في الجزء الظاهر من العالم."},
            {"tiledMap", "Tiled map", "Map", "Load a level made with Tiled (.tmx).", "تحميل مرحلة مصممة ببرنامج Tiled."},
            {"groupItem", "Group", "Group", "Empty container: move, rotate, hide or delete several elements together.", "حاوية فارغة: حرّك أو دوّر أو أخفِ أو احذف عدة عناصر معاً."},
            {"uiHolder", "UI Holder", "UIHolder", "Shows a screen made in the UI Maker (menus, HUD, dialogs) as one element.", "يعرض واجهة صنعتها في UI Maker (قوائم، HUD، نوافذ) كعنصر واحد."},
    };
    static final String[][] LIGHTS = {
            {"pointLight", "Point light", "Light", "Light that shines in all directions.", "ضوء ينير في كل الاتجاهات."},
            {"directionalLight", "Directional light", "Light", "Sun-like light from one direction.", "ضوء كالشمس من اتجاه واحد."},
            {"coneLight", "Cone light", "Light", "Flashlight / spotlight cone.", "ضوء مخروطي كالكشاف."},
    };

    // 3D scenes: {translation key, english, icon type, english description, arabic description, kind, preset}
    static final String[][] SHAPES_3D = {
            {"s3_cube", "Cube", "Cube", "Box: walls, crates, floors, buildings.", "مكعب: جدران، صناديق، أرضيات، مبانٍ.", "OBJ3D", "CUBE"},
            {"s3_sphere", "Sphere", "Sphere", "Balls, planets, heads.", "كرات، كواكب، رؤوس.", "OBJ3D", "SPHERE"},
            {"s3_cylinder", "Cylinder", "Cylinder", "Pillars, barrels, wheels.", "أعمدة، براميل، عجلات.", "OBJ3D", "CYLINDER"},
            {"s3_capsule", "Capsule", "Cylinder", "Characters and players (best collider for walking).", "شخصيات ولاعبون (أفضل شكل تصادم للمشي).", "OBJ3D", "CAPSULE"},
            {"s3_cone", "Cone", "Cube", "Cones, roofs, trees.", "مخاريط، أسقف، أشجار.", "OBJ3D", "CONE"},
            {"s3_plane", "Plane", "Cube", "Flat ground or floor (10 x 10 m).", "أرضية مسطحة (10 × 10 م).", "OBJ3D", "PLANE"},
            {"s3_ramp", "Ramp", "Cube", "Slope to walk or drive up.", "منحدر للصعود مشياً أو بالسيارة.", "OBJ3D", "RAMP"},
            {"s3_stairs", "Stairs", "Cube", "Steps (count in Steps).", "درج (عدد الدرجات في Steps).", "OBJ3D", "STAIRS"},
            {"s3_torus", "Torus", "Sphere", "Rings, tires, donuts.", "حلقات، إطارات، كعك.", "OBJ3D", "TORUS"},
            {"s3_pyramid", "Pyramid", "Cube", "Pyramids, spikes.", "أهرامات، أشواك.", "OBJ3D", "PYRAMID"},
            {"s3_hemisphere", "Hemisphere", "Sphere", "Domes, bowls.", "قباب، أوعية.", "OBJ3D", "HEMISPHERE"},
            {"s3_tube", "Tube", "Cylinder", "Pipes, tunnels.", "أنابيب، أنفاق.", "OBJ3D", "TUBE"},
            {"s3_quad", "Quad", "Cube", "Flat picture (signs, decals, billboards).", "صورة مسطحة (لافتات، ملصقات).", "OBJ3D", "QUAD"},
            {"s3_disc", "Disc", "Sphere", "Round flat plate.", "قرص مسطح دائري.", "OBJ3D", "DISC"},
    };
    static final String[][] SPECIAL_3D = {
            {"s3_model", "3D model", "Model", "Import a model or Unity package (with animations and textures).", "استورد نموذجاً أو حزمة Unity (مع الحركات والصور).", "OBJ3D", "MODEL"},
            {"s3_terrain", "Terrain", "Terrain", "Hills and valleys (noise or height image).", "تلال ووديان (ضوضاء أو صورة ارتفاعات).", "OBJ3D", "TERRAIN"},
            {"s3_water", "Water", "Water", "Animated water with waves; things can float.", "ماء متحرك بأمواج، والأشياء تطفو عليه.", "OBJ3D", "WATER"},
            {"s3_empty", "Empty", "Cube", "Invisible point: parent, spawn point, target.", "نقطة غير مرئية: أب، نقطة ظهور، هدف.", "OBJ3D", "EMPTY"},
    };
    static final String[][] LIGHTS_3D = {
            {"s3_point", "Point light", "LIGHT3D", "Bulb: lights all around it.", "مصباح: يضيء ما حوله.", "LIGHT3D", "POINT"},
            {"s3_spot", "Spot light", "LIGHT3D", "Flashlight, street lamp cone.", "كشاف، مخروط ضوء عمود الإنارة.", "LIGHT3D", "SPOT"},
            {"s3_sun", "Directional light", "LIGHT3D", "Extra sun / moon light.", "ضوء شمس / قمر إضافي.", "LIGHT3D", "DIRECTIONAL"},
    };
    static final String[][] CAMERAS_3D = {
            {"s3_camera", "Camera 3D", "CAMERA3D", "What the player sees; follow, orbit, first person.", "ما يراه اللاعب: تتبع، دوران، منظور أول.", "CAMERA3D", ""},
            {"s3_cameraview", "Camera view", "CAMERAVIEW", "Shows a camera live on screen (mirror, minimap).", "يعرض كاميرا مباشرة على الشاشة (مرآة، خريطة مصغرة).", "CAMERAVIEW", ""},
    };
    /** 2.5D: a textured quad that always faces the camera. */
    static final String[][] SPRITES_25D = {
            {"s25_sprite", "Sprite", "Cube", "Textured quad for characters, props and parallax layers. Set its Texture in Properties.", "مستطيل بصورته للشخصيات والأغراض وطبقات الخلفية. اختر Texture في الخصائص.", "OBJ3D", "SPRITE"},
    };
    /** 2D layer of a 3D scene: indexes of BODIES that make sense on top of 3D. */
    private static final int[] OVERLAY_2D = {2, 3, 4, 0, 10};

    @Override
    public View view(Context c) {
        boolean ar = Ui.isRtl(c);
        LinearLayout col = Ui.column(c);
        col.setPadding(Ui.dp(c, 10), Ui.dp(c, 4), Ui.dp(c, 10), Ui.dp(c, 12));
        com.lumina.engine.editor.LibgdxEditor ed = Bridge.app() == null ? null : Bridge.app().getEditor();
        if (ed != null && ed.is3DScene()) {
            if (ed.is25DScene()) {
                col.addView(Ui.sectionLabel(c, Tr.t("s25_sprites", "2.5D sprites")));
                col.addView(grid3d(c, SPRITES_25D, ar));
                col.addView(Ui.text(c, Tr.t("s25_hint", "Sprite = textured Quad. It faces the camera; turn Billboard off in Properties to keep it fixed."), 12, Ui.TEXT_3));
            }
            col.addView(Ui.sectionLabel(c, Tr.t("s3_shapes", "3D shapes")));
            col.addView(grid3d(c, SHAPES_3D, ar));
            LinearLayout imp = Ui.button(c, R.drawable.ic_lumina_download, Tr.t("s3_import_glb", "Import 3D models or Unity package"), true, v -> importModels(c));
            col.addView(imp, Ui.margins(new LinearLayout.LayoutParams(-1, Ui.dp(c, 44)), c, 4, 4, 4, 6));
            col.addView(Ui.sectionLabel(c, Tr.t("s3_special", "Models, terrain and water")));
            col.addView(grid3d(c, SPECIAL_3D, ar));
            col.addView(Ui.sectionLabel(c, Tr.t("s3_lights", "3D lights")));
            col.addView(grid3d(c, LIGHTS_3D, ar));
            col.addView(Ui.sectionLabel(c, Tr.t("s3_cameras", "Cameras")));
            col.addView(grid3d(c, CAMERAS_3D, ar));
            col.addView(Ui.sectionLabel(c, Tr.t("s3_overlay", "Screen (2D layer: HUD, buttons, menus)")));
            String[][] overlay = new String[OVERLAY_2D.length][];
            for (int i = 0; i < OVERLAY_2D.length; i++) overlay[i] = BODIES[OVERLAY_2D[i]];
            col.addView(grid(c, overlay, ar, false, OVERLAY_2D));
            ScrollView s3 = new ScrollView(c);
            s3.addView(col);
            return s3;
        }
        col.addView(Ui.sectionLabel(c, Tr.t("newBody", "Elements")));
        col.addView(grid(c, BODIES, ar, false, null));
        LinearLayout tilemapCard = Ui.button(c, R.drawable.ic_lumina_map,
                Tr.t("ui_tilemap_studio", "Tilemap Studio"), false, v -> shell.openTilemapStudio());
        col.addView(tilemapCard, Ui.margins(new LinearLayout.LayoutParams(-1, Ui.dp(c, 42)), c, 4, 4, 4, 4));
        col.addView(Ui.text(c, Tr.t("ui_tilemap_card_hint",
                        "Pinta mapas de teselas con paleta, capas, colisiones y exportación TMX."),
                11.5f, Ui.TEXT_3));
        col.addView(grid3d(c, new String[][]{CAMERAS_3D[1]}, ar));
        col.addView(Ui.sectionLabel(c, Tr.t("newLight", "Lights")));
        col.addView(grid(c, LIGHTS, ar, true, null));
        if (shell.projectPath() != null) {
            col.addView(Ui.sectionLabel(c, Tr.t("prefabs", "Prefabs")));
            com.lumina.engine.ui.PrefabUi.Browser pb = new com.lumina.engine.ui.PrefabUi.Browser(c, shell.projectPath(), false, p -> {
                shell.panels.hide();
                com.lumina.engine.ui.PrefabUi.addToScene(shell, p);
            });
            LinearLayout pcard = Ui.column(c);
            pcard.setBackground(Ui.rounded(Ui.SURFACE_2, Ui.dp(c, 10), Ui.BORDER, 1));
            pcard.setPadding(Ui.dp(c, 6), Ui.dp(c, 2), Ui.dp(c, 6), Ui.dp(c, 4));
            pcard.addView(pb.view(), Ui.matchWrap());
            col.addView(pcard, Ui.margins(Ui.matchWrap(), c, 4, 0, 4, 4));
        }
        LinearLayout settings = Ui.button(c, R.drawable.ic_lumina_settings, Tr.t("lightSettings", "Light settings"), false,
                v -> { shell.panels.hide(); com.lumina.engine.ui.LightSettings.show(shell.activity()); });
        LinearLayout.LayoutParams lp = Ui.margins(new LinearLayout.LayoutParams(-2, Ui.dp(c, 38)), c, 4, 8, 4, 0);
        col.addView(settings, lp);
        ScrollView s = new ScrollView(c);
        s.addView(col);
        return s;
    }

    /**
     * Imports model files from the phone into the project's models folder (a .gltf with its .bin and pictures,
     * an .obj with its .mtl) and adds a MODEL element for each model file chosen. Formats gdx-gltf cannot read
     * are converted to a sibling .glb first (Assimp), keeping their animations.
     */
    private void importModels(Context c) {
        final String project = shell.projectPath();
        if (project == null) return;
        final java.io.File tmp = new java.io.File(project, ".glb_import");
        com.lumina.engine.Helpers.FileUtil.deleteFile(tmp.getAbsolutePath());
        tmp.mkdirs();
        shell.host().importFiles(tmp.getAbsolutePath(), () -> new Thread(() -> {
            final java.util.ArrayList<java.io.File> models = new java.util.ArrayList<>();
            final java.util.ArrayList<com.lumina.engine.Helpers.UnityMaterial> materials = new java.util.ArrayList<>();
            final java.io.File modelsDir = new java.io.File(project, "models");
            modelsDir.mkdirs();
            int unrealAssets = 0;
            String unityError = "";
            try {
                java.util.ArrayList<java.io.File> picked = new java.util.ArrayList<>();
                collect(tmp, picked);
                for (java.io.File f : picked) {
                    if (!com.lumina.engine.Helpers.UnityPackage.isPackage(f)) continue;
                    java.io.File out = new java.io.File(tmp, "unity_" + safeName(f.getName()));
                    try {
                        com.lumina.engine.Helpers.UnityPackage.Result result = com.lumina.engine.Helpers.UnityPackage.extractWithGuids(f, out);
                        materials.addAll(com.lumina.engine.Helpers.UnityMaterial.readPackage(out, result.guidPaths, out.getName()));
                        if (result.extracted == 0 && unityError.isEmpty()) unityError = f.getName() + ": empty package";
                    } catch (Throwable t) {
                        if (unityError.isEmpty()) unityError = f.getName() + ": " + t.getMessage();
                    }
                }
                picked.clear();
                collect(tmp, picked);
                for (java.io.File f : picked) {
                    String low = f.getName().toLowerCase();
                    if (low.endsWith(".uasset") || low.endsWith(".umap") || low.endsWith(".ubulk") || low.endsWith(".uexp")) {
                        unrealAssets++;
                        continue;
                    }
                    boolean model = com.lumina.engine.runtime.d3.ModelFormats.isModel(low);
                    boolean part = low.endsWith(".bin") || low.endsWith(".mtl") || low.endsWith(".png") || low.endsWith(".jpg")
                            || low.endsWith(".jpeg") || low.endsWith(".webp") || low.endsWith(".tga") || low.endsWith(".dds") || low.endsWith(".psd") || low.endsWith(".bmp");
                    if (!model && !part) continue;
                    String rel = relative(tmp, f);
                    java.io.File to = new java.io.File(modelsDir, rel);
                    java.io.File parent = to.getParentFile();
                    if (parent != null) parent.mkdirs();
                    if (to.exists()) to.delete();
                    if (!f.renameTo(to)) {
                        com.lumina.engine.Helpers.FileUtil.copyFile(f.getAbsolutePath(), to.getAbsolutePath());
                    }
                    if (model) models.add(to);
                }
            } catch (Throwable t) {
                Ui.ui(() -> Ui.toast(c, String.valueOf(t)));
            }
            com.lumina.engine.Helpers.FileUtil.deleteFile(tmp.getAbsolutePath());
            final int unreal = unrealAssets;
            final String error = unityError;
            Ui.ui(() -> {
                if (models.isEmpty()) {
                    String msg = Tr.t("s3_import_none", "No 3D model was chosen");
                    if (unreal > 0) msg = Tr.t("s3_import_unreal", "Unreal .uasset files cannot be read directly. Export the asset from Unreal as FBX or glTF and import it here.");
                    if (!error.isEmpty()) msg += " (" + error + ")";
                    Ui.toast(c, msg);
                    return;
                }
                convertModels(c, models, modelsDir, materials);
            });
        }, "lumina-import").start());
    }

    private void convertModels(Context c, java.util.ArrayList<java.io.File> models, java.io.File modelsDir,
                               java.util.ArrayList<com.lumina.engine.Helpers.UnityMaterial> materials) {
        // Assimp may take a few seconds: convert on a worker, then add the elements on the GL thread
        new Thread(() -> {
            final java.util.LinkedHashMap<String, String> ready = new java.util.LinkedHashMap<>();
            String firstError = "";
            for (java.io.File m : models) {
                com.badlogic.gdx.files.FileHandle fh = com.badlogic.gdx.Gdx.files.absolute(m.getAbsolutePath());
                com.badlogic.gdx.files.FileHandle glb;
                if (com.lumina.engine.runtime.d3.ModelImporter.isRaw(m)) {
                    glb = com.lumina.engine.runtime.d3.ModelImporter.convert(fh);
                } else {
                    // Heavy GLB / GLTF (Meshy-style dense mesh or 4K textures): pre-optimize on this worker
                    // before the GL thread loads it. Keep the original path as the element reference.
                    if (com.lumina.engine.runtime.d3.ModelFormats.isGltf(m.getName()))
                        com.lumina.engine.runtime.d3.ModelImporter.optimizedGltf(m);
                    glb = fh;
                }
                if (glb == null) {
                    if (firstError.isEmpty()) firstError = com.lumina.engine.runtime.d3.ModelImporter.lastError();
                    continue;
                }
                String rel = relative(modelsDir, glb.file());
                int slash = rel.indexOf('/');
                if (slash > 0) {
                    String root = rel.substring(0, slash);
                    java.util.List<com.lumina.engine.Helpers.UnityMaterial> rootMaterials =
                            com.lumina.engine.Helpers.UnityMaterial.forRoot(materials, root);
                    if (!rootMaterials.isEmpty())
                        com.lumina.engine.Helpers.UnityMaterialApplier.apply(glb.file(), rootMaterials, new java.io.File(modelsDir, root));
                }
                // Several picked files can be the same model in different formats (.pskx -> .obj -> .glb):
                // keep a single element per model, preferring the loadable .glb.
                String path = "/" + rel;
                String key = modelKey(rel);
                String prev = ready.get(key);
                if (prev == null || (!prev.toLowerCase().endsWith(".glb") && path.toLowerCase().endsWith(".glb")))
                    ready.put(key, path);
            }
            final String error = firstError;
            Ui.ui(() -> {
                if (ready.isEmpty()) {
                    Ui.toast(c, Tr.t("s3_import_none", "The model could not be imported") + (error.isEmpty() ? "" : ": " + error));
                    return;
                }
                shell.panels.hide();
                Bridge.gl(() -> {
                    int added = 0;
                    String firstLoadError = "";
                    for (String m : ready.values()) {
                        // load each imported model once; actionAdd3D reuses this cache entry
                        com.lumina.engine.runtime.d3.Assets3D.refreshIfChanged(m);
                        if (com.lumina.engine.runtime.d3.Assets3D.model(m) == null) {
                            if (firstLoadError.isEmpty()) firstLoadError = com.lumina.engine.runtime.d3.Assets3D.error(m);
                            continue;
                        }
                        Bridge.controls().actionAdd3D("OBJ3D", "MODEL", m);
                        added++;
                    }
                    if (added > 0) {
                        com.lumina.engine.editor.LibgdxEditor addedEditor = Bridge.editor();
                        if (addedEditor != null && addedEditor.get3D() != null) addedEditor.get3D().focusSelected();
                    }
                    final int count = added;
                    final String loadError = firstLoadError;
                    Ui.ui(() -> {
                        if (count == 0) {
                            Ui.toast(c, Tr.t("s3_model_error", "The model could not be loaded")
                                    + (loadError == null || loadError.isEmpty() ? "" : ": " + loadError));
                            return;
                        }
                        Ui.toast(c, Tr.t("s3_import_done", "Imported") + ": " + count
                                + (error.isEmpty() ? "" : " (" + error + ")")
                                + (loadError == null || loadError.isEmpty() ? "" : " (" + loadError + ")"));
                    });
                });
            });
        }, "lumina-model-import").start();
    }

    private static void collect(java.io.File dir, java.util.ArrayList<java.io.File> out) {
        java.io.File[] files = dir.listFiles();
        if (files == null) return;
        for (java.io.File f : files) {
            if (f.isDirectory()) {
                if (!f.getName().toLowerCase().endsWith(".raw")) collect(f, out);
            } else out.add(f);
        }
    }

    private static String relative(java.io.File root, java.io.File f) {
        String r = f.getAbsolutePath();
        String base = root.getAbsolutePath();
        if (r.startsWith(base)) {
            r = r.substring(base.length());
            while (r.startsWith("/") || r.startsWith("\\")) r = r.substring(1);
        }
        return r.replace('\\', '/');
    }

    /** Project path without the extension: foo/bar.obj and foo/bar.glb share the same key. */
    private static String modelKey(String rel) {
        int slash = rel.lastIndexOf('/');
        int dot = rel.lastIndexOf('.');
        return dot > slash ? rel.substring(0, dot) : rel;
    }

    private static String safeName(String name) {
        String s = name.replaceAll("[^A-Za-z0-9._-]", "_");
        return s.length() == 0 ? "package" : s;
    }

    private GridLayout grid3d(Context c, String[][] items, boolean ar) {
        GridLayout g = new GridLayout(c);
        g.setColumnCount(2);
        for (String[] it : items) {
            LinearLayout card = card(c, it, ar);
            card.setOnClickListener(v -> {
                shell.panels.hide();
                addNew(c, () -> {
                    if ("CAMERAVIEW".equals(it[5])) Bridge.controls().actionAddCameraView();
                    else Bridge.controls().actionAdd3D(it[5], it[6].isEmpty() ? null : it[6]);
                });
                Ui.toast(c, Tr.t("ui_added", "Added") + ": " + Tr.t(it[0], it[1]));
            });
            GridLayout.LayoutParams lp = new GridLayout.LayoutParams(GridLayout.spec(GridLayout.UNDEFINED), GridLayout.spec(GridLayout.UNDEFINED, 1f));
            lp.width = 0;
            lp.setMargins(Ui.dp(c, 4), Ui.dp(c, 4), Ui.dp(c, 4), Ui.dp(c, 4));
            g.addView(card, lp);
        }
        g.setLayoutParams(Ui.matchWrap());
        return g;
    }

    private LinearLayout card(Context c, String[] it, boolean ar) {
        LinearLayout card = Ui.row(c);
        card.setPadding(Ui.dp(c, 10), Ui.dp(c, 10), Ui.dp(c, 8), Ui.dp(c, 10));
        card.setBackground(Ui.ripple(Ui.SURFACE_2, Ui.dp(c, 10)));
        card.setGravity(Gravity.CENTER_VERTICAL);
        card.addView(Ui.smallIcon(c, ElementsPanel.typeIcon(it[2]), ElementsPanel.typeColor(it[2]), 26));
        LinearLayout texts = Ui.column(c);
        texts.setPadding(Ui.dp(c, 10), 0, 0, 0);
        TextView name = Ui.text(c, Tr.t(it[0], it[1]), 14, Ui.TEXT);
        name.setTypeface(Typeface.DEFAULT_BOLD);
        name.setMaxLines(1);
        TextView d = Ui.text(c, Tr.t(it[0] + "_desc", ar ? it[4] : it[3]), 11.5f, Ui.TEXT_3);
        d.setMaxLines(3);
        texts.addView(name);
        texts.addView(d);
        card.addView(texts, Ui.weight(1));
        return card;
    }

    private GridLayout grid(Context c, String[][] items, boolean ar, boolean lights, int[] positions) {
        GridLayout g = new GridLayout(c);
        int cols = Ui.isLandscape(c) ? 2 : 2;
        g.setColumnCount(cols);
        for (int i = 0; i < items.length; i++) {
            final int pos = positions != null ? positions[i] : i;
            String[] it = items[i];
            LinearLayout card = Ui.row(c);
            card.setPadding(Ui.dp(c, 10), Ui.dp(c, 10), Ui.dp(c, 8), Ui.dp(c, 10));
            card.setBackground(Ui.ripple(Ui.SURFACE_2, Ui.dp(c, 10)));
            card.setGravity(Gravity.CENTER_VERTICAL);
            ImageView ic = Ui.smallIcon(c, ElementsPanel.typeIcon(it[2]), ElementsPanel.typeColor(it[2]), 26);
            card.addView(ic);
            LinearLayout texts = Ui.column(c);
            texts.setPadding(Ui.dp(c, 10), 0, 0, 0);
            TextView name = Ui.text(c, Tr.t(it[0], it[1]), 14, Ui.TEXT);
            name.setTypeface(Typeface.DEFAULT_BOLD);
            name.setMaxLines(1);
            TextView d = Ui.text(c, Tr.t("ui_add_desc_" + it[0], ar ? it[4] : it[3]), 11.5f, Ui.TEXT_3);
            d.setMaxLines(3);
            texts.addView(name);
            texts.addView(d);
            card.addView(texts, Ui.weight(1));
            com.lumina.engine.ui.tutorial.Tut.tag(card, lights ? "add:light" + pos : "add:" + it[2].toLowerCase());
            card.setOnClickListener(v -> {
                shell.panels.hide();
                addNew(c, () -> {
                    if (lights) Bridge.controls().actionAddLight(pos);
                    else Bridge.controls().actionAddBody(pos);
                });
                Ui.toast(c, Tr.t("ui_added", "Added") + ": " + Tr.t(it[0], it[1]));
            });
            GridLayout.LayoutParams lp = new GridLayout.LayoutParams(GridLayout.spec(GridLayout.UNDEFINED), GridLayout.spec(GridLayout.UNDEFINED, 1f));
            lp.width = 0;
            lp.setMargins(Ui.dp(c, 4), Ui.dp(c, 4), Ui.dp(c, 4), Ui.dp(c, 4));
            g.addView(card, lp);
        }
        g.setLayoutParams(Ui.matchWrap());
        return g;
    }

    static ColorStateList tint(int c) { return ColorStateList.valueOf(c); }
}
