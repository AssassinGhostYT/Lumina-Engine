package com.lumina.engine.ui.panels;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Color;
import android.graphics.Typeface;
import android.text.InputType;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.EditText;
import android.widget.GridLayout;
import android.widget.HorizontalScrollView;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import androidx.appcompat.app.AlertDialog;

import com.badlogic.gdx.scenes.scene2d.Actor;
import com.lumina.engine.Helpers.FileUtil;
import com.lumina.engine.R;
import com.lumina.engine.editor.LibgdxEditor;
import com.lumina.engine.editor.ui.sub.PropertyEditing;
import com.lumina.engine.ui.Bridge;
import com.lumina.engine.ui.Dialogs;
import com.lumina.engine.ui.EditorShell;
import com.lumina.engine.ui.FilePickerDialog;
import com.lumina.engine.ui.PanelHost;
import com.lumina.engine.ui.Tr;
import com.lumina.engine.ui.Ui;

import java.io.File;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Godot-style TileMap dock: builds a Tiled (.tmx) map from a tileset image, paints tiles and adds the
 * resulting map to the current scene as a Map element. No extra editor resources: the whole UI is native.
 */
public class TileMapPanel implements PanelHost.Panel {
    private final EditorShell shell;
    private LinearLayout root;
    private LinearLayout paletteRow;
    private GridLayout grid;
    private TextView header, status;
    private String projectPath = "";
    private File mapFile, tilesetFile;
    private Bitmap tileset;
    private Bitmap[] tiles;
    private int tileW = 16, tileH = 16, columns = 0, rows = 0;
    private int mapW = 20, mapH = 20;
    private int[][] cells;
    private ImageView[][] cellViews;
    private int selectedTile = 0;
    private final ArrayList<ImageView> paletteViews = new ArrayList<>();

    public TileMapPanel(EditorShell shell) {
        this.shell = shell;
    }

    @Override public String title() { return Tr.t("ui_tilemap", "TileMap"); }
    @Override public int icon() { return R.drawable.ic_lumina_grid; }

    @Override
    public View[] headerActions(Context c) {
        return new View[]{Ui.iconButton(c, R.drawable.ic_lumina_add, Tr.t("ui_tilemap_new", "New tilemap"), v -> newMap()),
                Ui.iconButton(c, R.drawable.ic_lumina_refresh, Tr.t("ui_refresh", "Refresh"), v -> refresh())};
    }

    @Override
    public View view(Context c) {
        if (root != null) return root;
        LinearLayout col = Ui.column(c);
        col.setPadding(Ui.dp(c, 6), Ui.dp(c, 4), Ui.dp(c, 6), 0);

        header = Ui.text(c, Tr.t("ui_tilemap_none", "No tilemap open"), 13, Ui.TEXT_2);
        header.setPadding(Ui.dp(c, 6), Ui.dp(c, 6), Ui.dp(c, 6), Ui.dp(c, 4));
        col.addView(header, Ui.matchWrap());

        LinearLayout tools = Ui.row(c);
        tools.setGravity(Gravity.CENTER_VERTICAL);
        tools.setPadding(Ui.dp(c, 2), 0, Ui.dp(c, 2), Ui.dp(c, 4));
        tools.addView(Ui.button(c, R.drawable.ic_lumina_add, Tr.t("ui_tilemap_new", "New tilemap"), true, v -> newMap()), Ui.weight(1));
        tools.addView(Ui.button(c, R.drawable.ic_lumina_folder_open, Tr.t("open", "Open"), false, v -> openMap()), Ui.weight(1));
        tools.addView(Ui.button(c, R.drawable.ic_lumina_save, Tr.t("save", "Save"), false, v -> saveMap()), Ui.weight(1));
        col.addView(tools, Ui.matchWrap());
        col.addView(Ui.button(c, R.drawable.ic_lumina_grid, Tr.t("ui_tilemap_add", "Add map to scene"), false, v -> addToScene()),
                Ui.margins(Ui.matchWrap(), c, 2, 0, 2, 4));

        TextView paletteLabel = Ui.text(c, Tr.t("ui_tilemap_palette", "Tiles"), 11, Ui.TEXT_3);
        paletteLabel.setTypeface(Typeface.DEFAULT_BOLD);
        paletteLabel.setPadding(Ui.dp(c, 6), Ui.dp(c, 4), Ui.dp(c, 6), Ui.dp(c, 2));
        col.addView(paletteLabel, Ui.matchWrap());
        HorizontalScrollView paletteScroll = new HorizontalScrollView(c);
        paletteScroll.setHorizontalScrollBarEnabled(false);
        paletteRow = Ui.row(c);
        paletteRow.setPadding(Ui.dp(c, 2), Ui.dp(c, 2), Ui.dp(c, 2), Ui.dp(c, 2));
        paletteScroll.addView(paletteRow);
        col.addView(paletteScroll, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, Ui.dp(c, 54)));

        ScrollView vertical = new ScrollView(c);
        HorizontalScrollView horizontal = new HorizontalScrollView(c);
        grid = new GridLayout(c);
        grid.setPadding(Ui.dp(c, 1), Ui.dp(c, 1), Ui.dp(c, 1), Ui.dp(c, 1));
        horizontal.addView(grid);
        vertical.addView(horizontal);
        col.addView(vertical, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1));

        status = Ui.text(c, "", 11, Ui.TEXT_3);
        status.setPadding(Ui.dp(c, 6), Ui.dp(c, 4), Ui.dp(c, 6), Ui.dp(c, 6));
        col.addView(status, Ui.matchWrap());
        root = col;
        return root;
    }

    @Override public void onShown() { refresh(); }

    public void onEditorChanged() {
        if (shell.isPanelShowing(this)) refresh();
    }

    private void refresh() {
        if (root == null) return;
        Bridge.query(() -> {
            LibgdxEditor ed = Bridge.editor();
            if (ed == null || ed.getProject() == null) return null;
            return new Object[]{ed.getProject().getPath(), ed.getScene()};
        }, s -> {
            if (s == null) return;
            projectPath = (String) s[0];
            if (mapFile != null) header.setText(shortName(mapFile) + " · " + mapW + "×" + mapH + " · " + tileW + "px");
        });
    }

    private void newMap() {
        if (!ready()) return;
        FilePickerDialog.show(root.getContext(), Tr.t("ui_tilemap_pick_tileset", "Choose a tileset image"),
                new File(projectPath, "images").getAbsolutePath(), new String[]{"png", "jpg", "jpeg", "webp", "bmp"}, true,
                (file, rel) -> askNewMap(file));
    }

    private void askNewMap(File image) {
        Context c = root.getContext();
        LinearLayout box = Ui.column(c);
        box.setPadding(Ui.dp(c, 18), Ui.dp(c, 8), Ui.dp(c, 18), Ui.dp(c, 4));
        TextView nameLabel = Ui.text(c, Tr.t("ui_tilemap_name", "Map name"), 12, Ui.TEXT_2);
        box.addView(nameLabel);
        String base = image.getName();
        int dot = base.lastIndexOf('.');
        if (dot > 0) base = base.substring(0, dot);
        EditText name = Ui.input(c, base, "tilemap");
        box.addView(name, Ui.matchWrap());
        LinearLayout nums = Ui.row(c);
        EditText size = number(c, "16");
        EditText w = number(c, "20");
        EditText h = number(c, "20");
        nums.addView(labeled(c, Tr.t("ui_tilemap_tile", "Tile px"), size), Ui.weight(1));
        nums.addView(labeled(c, Tr.t("ui_tilemap_cols", "Cols"), w), Ui.weight(1));
        nums.addView(labeled(c, Tr.t("ui_tilemap_rows", "Rows"), h), Ui.weight(1));
        box.addView(nums, Ui.matchWrap());
        AlertDialog dialog = new AlertDialog.Builder(c)
                .setTitle(Tr.t("ui_tilemap_new", "New tilemap"))
                .setView(box)
                .setPositiveButton(Tr.t("create", "Create"), null)
                .setNegativeButton(Tr.t("cancel", "Cancel"), null)
                .create();
        dialog.setOnShowListener(x -> dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(v -> {
            String n = Dialogs.checkName(name.getText().toString().trim()) == null ? name.getText().toString().trim() : "";
            if (n.isEmpty()) {
                name.setError(Tr.t("emptyError", "Enter a name"));
                return;
            }
            try {
                int ts = Math.max(1, Integer.parseInt(size.getText().toString().trim()));
                int cw = Math.max(1, Math.min(128, Integer.parseInt(w.getText().toString().trim())));
                int ch = Math.max(1, Math.min(128, Integer.parseInt(h.getText().toString().trim())));
                File dir = new File(projectPath, "images/maps");
                dir.mkdirs();
                File target = new File(dir, n + ".tmx");
                if (target.exists()) {
                    Ui.toast(c, Tr.t("ui_tilemap_exists", "That map already exists"));
                    return;
                }
                dialog.dismiss();
                createMap(target, image, ts, cw, ch);
            } catch (Exception e) {
                Ui.toast(c, Tr.t("ui_number", "Enter a number"));
            }
        }));
        dialog.show();
    }

    private void createMap(File target, File image, int size, int cw, int ch) {
        Bitmap bitmap = BitmapFactory.decodeFile(image.getAbsolutePath());
        if (bitmap == null) {
            Ui.toast(root.getContext(), Tr.t("ui_tilemap_bad_image", "Could not read the tileset image"));
            return;
        }
        mapFile = target;
        tilesetFile = image;
        tileset = bitmap;
        tileW = tileH = size;
        mapW = cw;
        mapH = ch;
        columns = Math.max(1, bitmap.getWidth() / tileW);
        rows = Math.max(1, bitmap.getHeight() / tileH);
        cells = new int[mapH][mapW];
        cropTiles();
        buildPalette();
        buildGrid();
        saveMap();
        header.setText(shortName(mapFile) + " · " + mapW + "×" + mapH + " · " + tileW + "px");
    }

    private void openMap() {
        if (!ready()) return;
        FilePickerDialog.show(root.getContext(), Tr.t("ui_tilemap_open", "Open tilemap"),
                new File(projectPath, "images").getAbsolutePath(), new String[]{"tmx"}, false,
                (file, rel) -> loadMap(file));
    }

    private void loadMap(File file) {
        try {
            String raw = FileUtil.readFile(file.getAbsolutePath());
            int[] map = ints(raw, "<map", "width", "height", "tilewidth", "tileheight");
            if (map == null) {
                Ui.toast(root.getContext(), Tr.t("ui_tilemap_bad", "This is not a readable orthogonal tilemap"));
                return;
            }
            Matcher imageMatcher = Pattern.compile("<image[^>]*source=\"([^\"]+)\"").matcher(raw);
            if (!imageMatcher.find()) {
                Ui.toast(root.getContext(), Tr.t("ui_tilemap_bad", "This is not a readable orthogonal tilemap"));
                return;
            }
            File image = new File(file.getParentFile(), imageMatcher.group(1).replace('\\', '/'));
            Bitmap bitmap = BitmapFactory.decodeFile(image.getAbsolutePath());
            if (bitmap == null) {
                Ui.toast(root.getContext(), Tr.t("ui_tilemap_bad_image", "Could not read the tileset image"));
                return;
            }
            mapW = Math.max(1, map[0]);
            mapH = Math.max(1, map[1]);
            tileW = Math.max(1, map[2]);
            tileH = Math.max(1, map[3]);
            tileset = bitmap;
            tilesetFile = image;
            mapFile = file;
            columns = Math.max(1, bitmap.getWidth() / tileW);
            rows = Math.max(1, bitmap.getHeight() / tileH);
            cells = new int[mapH][mapW];
            Matcher data = Pattern.compile("<data[^>]*>(.*?)</data>", Pattern.DOTALL).matcher(raw);
            if (data.find()) {
                String[] nums = data.group(1).replaceAll("\\s+", "").split(",");
                for (int y = 0; y < mapH; y++) {
                    for (int x = 0; x < mapW; x++) {
                        int i = y * mapW + x;
                        if (i >= nums.length) break;
                        try { cells[y][x] = Integer.parseInt(nums[i].trim()); } catch (Exception ignored) {}
                    }
                }
            }
            cropTiles();
            buildPalette();
            buildGrid();
            header.setText(shortName(mapFile) + " · " + mapW + "×" + mapH + " · " + tileW + "px");
            status.setText(file.getAbsolutePath());
        } catch (Throwable t) {
            Ui.toast(root.getContext(), Tr.t("ui_tilemap_bad", "This is not a readable orthogonal tilemap"));
        }
    }

    private void cropTiles() {
        if (tileset == null) {
            tiles = new Bitmap[0];
            return;
        }
        int count = Math.min(columns * rows, 1024);
        tiles = new Bitmap[count + 1];
        for (int i = 0; i < count; i++) {
            int x = (i % columns) * tileW, y = (i / columns) * tileH;
            if (x + tileW <= tileset.getWidth() && y + tileH <= tileset.getHeight()) {
                try { tiles[i + 1] = Bitmap.createBitmap(tileset, x, y, tileW, tileH); } catch (Throwable ignored) {}
            }
        }
    }

    private void buildPalette() {
        if (paletteRow == null) return;
        Context c = paletteRow.getContext();
        paletteRow.removeAllViews();
        paletteViews.clear();
        selectedTile = 0;
        paletteRow.addView(tileButton(c, null, 0), tileParams(c));
        if (tiles != null) {
            for (int i = 1; i < tiles.length; i++) paletteRow.addView(tileButton(c, tiles[i], i), tileParams(c));
        }
        status.setText(Tr.t("ui_tilemap_ready", "Pick a tile and tap the grid. Long-press a cell to erase."));
    }

    private LinearLayout tileButton(Context c, Bitmap bitmap, int index) {
        LinearLayout box = Ui.column(c);
        box.setGravity(Gravity.CENTER);
        box.setBackground(Ui.rounded(index == selectedTile ? Ui.ACCENT_SOFT : Ui.SURFACE_2, Ui.dp(c, 6),
                index == selectedTile ? Ui.ACCENT : Ui.BORDER, Ui.dp(c, 1)));
        ImageView iv = new ImageView(c);
        if (bitmap == null) {
            iv.setImageResource(R.drawable.ic_lumina_close);
            iv.setColorFilter(Ui.TEXT_3);
        } else {
            iv.setImageBitmap(bitmap);
        }
        iv.setScaleType(ImageView.ScaleType.FIT_CENTER);
        box.addView(iv, new LinearLayout.LayoutParams(Ui.dp(c, 38), Ui.dp(c, 38)));
        box.setOnClickListener(v -> {
            selectedTile = index;
            for (int i = 0; i < paletteRow.getChildCount(); i++) {
                View child = paletteRow.getChildAt(i);
                boolean on = i == selectedTile;
                child.setBackground(Ui.rounded(on ? Ui.ACCENT_SOFT : Ui.SURFACE_2, Ui.dp(c, 6),
                        on ? Ui.ACCENT : Ui.BORDER, Ui.dp(c, 1)));
            }
        });
        paletteViews.add(iv);
        return box;
    }

    private LinearLayout.LayoutParams tileParams(Context c) {
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(Ui.dp(c, 44), Ui.dp(c, 44));
        lp.setMargins(Ui.dp(c, 2), 0, Ui.dp(c, 2), 0);
        return lp;
    }

    private void buildGrid() {
        if (grid == null) return;
        Context c = grid.getContext();
        grid.removeAllViews();
        grid.setColumnCount(Math.max(1, mapW));
        grid.setRowCount(Math.max(1, mapH));
        cellViews = new ImageView[mapH][mapW];
        int px = Math.max(12, Math.min(28, (int) (260f / Math.max(1, mapW))));
        int size = Ui.dp(c, px);
        for (int y = 0; y < mapH; y++) {
            for (int x = 0; x < mapW; x++) {
                final int col = x, row = y;
                ImageView iv = new ImageView(c);
                iv.setScaleType(ImageView.ScaleType.FIT_XY);
                iv.setBackgroundColor(((x + y) % 2 == 0) ? 0xFF1B1D20 : 0xFF202328);
                GridLayout.LayoutParams lp = new GridLayout.LayoutParams();
                lp.width = size;
                lp.height = size;
                lp.setMargins(1, 1, 0, 0);
                grid.addView(iv, lp);
                cellViews[y][x] = iv;
                iv.setOnClickListener(v -> paint(col, row));
                iv.setOnLongClickListener(v -> {
                    cells[row][col] = 0;
                    paintView(col, row);
                    return true;
                });
                paintView(col, row);
            }
        }
    }

    private void paint(int x, int y) {
        if (cells == null || y < 0 || y >= cells.length || x < 0 || x >= cells[y].length) return;
        cells[y][x] = selectedTile;
        paintView(x, y);
    }

    private void paintView(int x, int y) {
        if (cellViews == null || tiles == null) return;
        ImageView iv = cellViews[y][x];
        int value = cells[y][x];
        if (value > 0 && value < tiles.length) iv.setImageBitmap(tiles[value]);
        else iv.setImageDrawable(null);
    }

    private void saveMap() {
        if (mapFile == null || cells == null) return;
        try {
            File parent = mapFile.getParentFile();
            if (parent != null) parent.mkdirs();
            String image = relative(parent, tilesetFile);
            StringBuilder sb = new StringBuilder();
            sb.append("<?xml version=\"1.0\" encoding=\"UTF-8\"?>\n");
            sb.append("<map version=\"1.0\" orientation=\"orthogonal\" renderorder=\"right-down\" width=\"").append(mapW)
                    .append("\" height=\"").append(mapH).append("\" tilewidth=\"").append(tileW)
                    .append("\" tileheight=\"").append(tileH).append("\" infinite=\"0\" nextlayerid=\"2\" nextobjectid=\"1\">\n");
            sb.append(" <tileset firstgid=\"1\" name=\"").append(xml(mapFile.getName())).append("\" tilewidth=\"").append(tileW)
                    .append("\" tileheight=\"").append(tileH).append("\" tilecount=\"").append(Math.max(0, tiles.length - 1))
                    .append("\" columns=\"").append(columns).append("\">\n");
            sb.append("  <image source=\"").append(xml(image)).append("\" width=\"").append(tileset == null ? 0 : tileset.getWidth())
                    .append("\" height=\"").append(tileset == null ? 0 : tileset.getHeight()).append("\"/>\n");
            sb.append(" </tileset>\n");
            sb.append(" <layer id=\"1\" name=\"Tile Layer 1\" width=\"").append(mapW).append("\" height=\"").append(mapH).append("\">\n");
            sb.append("  <data encoding=\"csv\">\n");
            for (int y = 0; y < mapH; y++) {
                sb.append("   ");
                for (int x = 0; x < mapW; x++) {
                    if (x > 0) sb.append(',');
                    sb.append(cells[y][x]);
                }
                sb.append(y + 1 < mapH ? ",\n" : "\n");
            }
            sb.append("  </data>\n </layer>\n</map>\n");
            FileUtil.writeFile(mapFile.getAbsolutePath(), sb.toString());
            status.setText(Tr.t("saved", "Saved") + " · " + mapFile.getName());
        } catch (Throwable t) {
            Ui.toast(root.getContext(), Tr.t("ui_failed", "Failed") + ": " + t.getMessage());
        }
    }

    private void addToScene() {
        if (mapFile == null) {
            Ui.toast(root.getContext(), Tr.t("ui_tilemap_none", "No tilemap open"));
            return;
        }
        saveMap();
        final String base = shortName(mapFile);
        final String name = base.endsWith(".tmx") ? base.substring(0, base.length() - 4) : base;
        final String rel = relative(new File(projectPath, "images"), mapFile).replace('\\', '/');
        final int width = mapW * tileW, height = mapH * tileH;
        Bridge.gl(() -> {
            LibgdxEditor ed = Bridge.editor();
            if (ed == null) return;
            Bridge.controls().actionAddBody(8);
            Actor actor = ed.getSelectedActor();
            if (actor == null) return;
            String element = name;
            java.util.ArrayList<String> names = ed.getBodiesList();
            if (names != null && names.contains(element)) {
                int n = 2;
                while (names.contains(element + n)) n++;
                element = element + n;
            }
            PropertyEditing.applyString(Bridge.app(), "name", element);
            LinkedHashMap<String, String> props = new LinkedHashMap<>();
            props.put("Map", rel);
            props.put("width", String.valueOf(width));
            props.put("height", String.valueOf(height));
            props.put("x", "0");
            props.put("y", "0");
            PropertyEditing.applyProperties(Bridge.app(), props);
            ed.getProject().save(ed);
            Ui.toast(root.getContext(), Tr.t("ui_tilemap_added", "Tilemap added") + ": " + element);
        });
    }

    private boolean ready() {
        if (projectPath == null || projectPath.isEmpty()) {
            Ui.toast(root.getContext(), Tr.t("ui_no_project", "No project open"));
            return false;
        }
        return true;
    }

    private EditText number(Context c, String value) {
        EditText e = Ui.input(c, value, "");
        e.setInputType(InputType.TYPE_CLASS_NUMBER);
        return e;
    }

    private LinearLayout labeled(Context c, String label, EditText field) {
        LinearLayout box = Ui.column(c);
        box.setPadding(0, Ui.dp(c, 6), Ui.dp(c, 6), 0);
        box.addView(Ui.text(c, label, 11, Ui.TEXT_3));
        box.addView(field, Ui.matchWrap());
        return box;
    }

    private static String shortName(File f) {
        return f == null ? "" : f.getName();
    }

    private static String relative(File base, File target) {
        try {
            String a = base.getAbsolutePath().replace('\\', '/');
            String b = target.getAbsolutePath().replace('\\', '/');
            String[] from = a.split("/"), to = b.split("/");
            int same = 0;
            while (same < from.length && same < to.length && from[same].equals(to[same])) same++;
            StringBuilder out = new StringBuilder();
            for (int i = same; i < from.length; i++) {
                if (from[i].isEmpty()) continue;
                if (out.length() > 0) out.append('/');
                out.append("..");
            }
            for (int i = same; i < to.length; i++) {
                if (to[i].isEmpty()) continue;
                if (out.length() > 0) out.append('/');
                out.append(to[i]);
            }
            return out.length() == 0 ? target.getName() : out.toString();
        } catch (Throwable ignored) {
            return target.getName();
        }
    }

    private static String xml(String s) {
        return s == null ? "" : s.replace("&", "&amp;").replace("\"", "&quot;").replace("<", "&lt;").replace(">", "&gt;");
    }

    private static int[] ints(String raw, String tag, String... names) {
        try {
            int start = raw.indexOf(tag);
            if (start < 0) return null;
            int end = raw.indexOf('>', start);
            if (end < 0) return null;
            String head = raw.substring(start, end + 1);
            int[] out = new int[names.length];
            for (int i = 0; i < names.length; i++) {
                Matcher m = Pattern.compile(names[i] + "\\s*=\\s*\"(\\d+)\"").matcher(head);
                if (!m.find()) return null;
                out[i] = Integer.parseInt(m.group(1));
            }
            return out;
        } catch (Throwable ignored) {
            return null;
        }
    }
}
