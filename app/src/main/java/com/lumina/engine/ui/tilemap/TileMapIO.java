package com.lumina.engine.ui.tilemap;

import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Rect;
import android.util.LruCache;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.Locale;

/**
 * File formats and image helpers for Tilemap Studio.
 *
 * Project layout:
 * <pre>
 *   tiles/palette.json
 *   tiles/images/...            imported tile sheets
 *   maps/&lt;name&gt;.json            map source (undo/redo snapshots are JSON text of the same doc)
 *   images/maps/&lt;name&gt;.tmx      exported Tiled map (embedded tileset)
 *   images/maps/&lt;name&gt;_tiles.png exported atlas
 *   images/maps/&lt;name&gt;_objs/    cropped sprite per map object
 * </pre>
 */
public final class TileMapIO {
    private TileMapIO() {}

    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().disableHtmlEscaping().create();
    private static final int MAX_CACHE_BYTES = 18 * 1024 * 1024;

    private static final LruCache<String, Bitmap> FULL = new LruCache<String, Bitmap>(MAX_CACHE_BYTES) {
        @Override protected int sizeOf(String key, Bitmap value) { return value == null ? 0 : value.getByteCount(); }
    };
    private static final LruCache<String, Bitmap> REGIONS = new LruCache<String, Bitmap>(MAX_CACHE_BYTES) {
        @Override protected int sizeOf(String key, Bitmap value) { return value == null ? 0 : value.getByteCount(); }
    };

    // ---------------------------------------------------------------- paths

    public static File paletteFile(String projectPath) {
        return new File(projectPath, "tiles/palette.json");
    }

    public static File imagesDir(String projectPath) {
        return new File(projectPath, "tiles/images");
    }

    public static File mapsDir(String projectPath) {
        return new File(projectPath, "maps");
    }

    public static File mapFile(String projectPath, String name) {
        return new File(mapsDir(projectPath), name + ".json");
    }

    public static File exportDir(String projectPath) {
        return new File(projectPath, "images/maps");
    }

    // ---------------------------------------------------------------- palette

    public static TilePalette loadPalette(String projectPath) {
        TilePalette p = null;
        if (projectPath != null && !projectPath.isEmpty()) {
            File f = paletteFile(projectPath);
            if (f.isFile()) {
                try {
                    p = GSON.fromJson(readText(f), TilePalette.class);
                } catch (Throwable ignored) {
                    p = null;
                }
            }
        }
        if (p == null) p = new TilePalette();
        p.normalize();
        return p;
    }

    public static boolean savePalette(String projectPath, TilePalette palette) {
        if (projectPath == null || projectPath.isEmpty() || palette == null) return false;
        try {
            palette.normalize();
            File f = paletteFile(projectPath);
            if (f.getParentFile() != null) f.getParentFile().mkdirs();
            writeText(f, GSON.toJson(palette));
            return true;
        } catch (Throwable t) {
            return false;
        }
    }

    // ---------------------------------------------------------------- maps

    public static TileMapDoc loadMap(String projectPath, String name) {
        if (projectPath == null || name == null || name.isEmpty()) return null;
        File f = mapFile(projectPath, name);
        if (!f.isFile()) return null;
        try {
            TileMapDoc d = GSON.fromJson(readText(f), TileMapDoc.class);
            if (d == null) return null;
            if (d.name == null || d.name.trim().isEmpty()) d.name = name;
            d.normalize();
            return d;
        } catch (Throwable t) {
            return null;
        }
    }

    public static boolean saveMap(String projectPath, TileMapDoc doc) {
        if (projectPath == null || projectPath.isEmpty() || doc == null) return false;
        try {
            doc.normalize();
            File f = mapFile(projectPath, doc.name);
            if (f.getParentFile() != null) f.getParentFile().mkdirs();
            writeText(f, GSON.toJson(doc));
            return true;
        } catch (Throwable t) {
            return false;
        }
    }

    public static ArrayList<String> listMaps(String projectPath) {
        ArrayList<String> out = new ArrayList<>();
        if (projectPath == null) return out;
        File[] files = mapsDir(projectPath).listFiles();
        if (files == null) return out;
        for (File f : files) {
            if (!f.isFile()) continue;
            String n = f.getName();
            if (n.toLowerCase(Locale.ROOT).endsWith(".json")) out.add(n.substring(0, n.length() - 5));
        }
        java.util.Collections.sort(out, String.CASE_INSENSITIVE_ORDER);
        return out;
    }

    public static TilePalette copyPalette(TilePalette p) {
        if (p == null) p = new TilePalette();
        TilePalette c = null;
        try {
            c = GSON.fromJson(GSON.toJson(p), TilePalette.class);
        } catch (Throwable ignored) {}
        if (c == null) c = new TilePalette();
        c.normalize();
        return c;
    }

    public static String docToJson(TileMapDoc doc) {
        return doc == null ? "" : GSON.toJson(doc);
    }

    public static TileMapDoc docFromJson(String json) {
        if (json == null || json.trim().isEmpty()) return null;
        try {
            TileMapDoc d = GSON.fromJson(json, TileMapDoc.class);
            if (d == null) return null;
            d.normalize();
            return d;
        } catch (Throwable t) {
            return null;
        }
    }

    // ---------------------------------------------------------------- image files

    private static String readText(File f) throws Exception {
        FileInputStream in = new FileInputStream(f);
        try {
            ByteArrayOutputStream bos = new ByteArrayOutputStream();
            byte[] buf = new byte[8192];
            int n;
            while ((n = in.read(buf)) > 0) bos.write(buf, 0, n);
            return new String(bos.toByteArray(), StandardCharsets.UTF_8);
        } finally {
            try { in.close(); } catch (Exception ignored) {}
        }
    }

    private static void writeText(File f, String text) throws Exception {
        FileOutputStream out = new FileOutputStream(f, false);
        try {
            out.write((text == null ? "" : text).getBytes(StandardCharsets.UTF_8));
            out.flush();
        } finally {
            try { out.close(); } catch (Exception ignored) {}
        }
    }

    public static boolean isImageFile(File f) {
        if (f == null || !f.isFile()) return false;
        String n = f.getName().toLowerCase(Locale.ROOT);
        return n.endsWith(".png") || n.endsWith(".jpg") || n.endsWith(".jpeg") || n.endsWith(".webp") || n.endsWith(".bmp");
    }

    public static String safeFileName(String name) {
        String s = name == null ? "" : name.replaceAll("[^A-Za-z0-9._-]", "_");
        while (s.startsWith(".")) s = s.substring(1);
        if (s.isEmpty()) s = "image";
        return s;
    }

    /** Copies an image picked from the phone into &lt;project&gt;/tiles/images and returns its project-relative path. */
    public static String copyImageIntoLibrary(String projectPath, File source) throws Exception {
        if (projectPath == null || projectPath.isEmpty()) throw new Exception("No project open");
        if (source == null || !source.isFile()) throw new Exception("Image not found");
        File dir = imagesDir(projectPath);
        if (!dir.exists() && !dir.mkdirs()) throw new Exception("Could not create tiles/images");
        String raw = source.getName();
        String base, ext;
        int dot = raw.lastIndexOf('.');
        if (dot > 0) {
            base = raw.substring(0, dot);
            ext = raw.substring(dot);
        } else {
            base = raw;
            ext = ".png";
        }
        base = safeFileName(base);
        String lower = ext.toLowerCase(Locale.ROOT);
        if (!(lower.equals(".png") || lower.equals(".jpg") || lower.equals(".jpeg") || lower.equals(".webp") || lower.equals(".bmp")))
            ext = ".png";
        String fileName = base + ext;
        File dst = new File(dir, fileName);
        int n = 2;
        while (dst.exists()) {
            fileName = base + "_" + n + ext;
            dst = new File(dir, fileName);
            n++;
        }
        InputStream in = new FileInputStream(source);
        OutputStream out = new FileOutputStream(dst);
        try {
            byte[] buf = new byte[16384];
            int len;
            while ((len = in.read(buf)) > 0) out.write(buf, 0, len);
            out.flush();
        } finally {
            try { in.close(); } catch (Exception ignored) {}
            try { out.close(); } catch (Exception ignored) {}
        }
        return "tiles/images/" + fileName;
    }

    /** Writes a bitmap to a file, creating parent folders. */
    public static boolean writePng(Bitmap bitmap, File file) {
        if (bitmap == null || file == null) return false;
        try {
            File dir = file.getParentFile();
            if (dir != null && !dir.exists()) dir.mkdirs();
            FileOutputStream out = new FileOutputStream(file);
            try {
                bitmap.compress(Bitmap.CompressFormat.PNG, 100, out);
                out.flush();
            } finally {
                try { out.close(); } catch (Exception ignored) {}
            }
            return true;
        } catch (Throwable t) {
            return false;
        }
    }

    public static int[] imageSize(File file) {
        try {
            BitmapFactory.Options o = new BitmapFactory.Options();
            o.inJustDecodeBounds = true;
            BitmapFactory.decodeFile(file.getAbsolutePath(), o);
            if (o.outWidth <= 0 || o.outHeight <= 0) return null;
            return new int[]{o.outWidth, o.outHeight};
        } catch (Throwable t) {
            return null;
        }
    }

    // ---------------------------------------------------------------- bitmap caches

    public static Bitmap fullBitmap(String projectPath, String imageRel) {
        if (projectPath == null || imageRel == null || imageRel.isEmpty()) return null;
        String clean = imageRel.replace('\\', '/');
        while (clean.startsWith("/")) clean = clean.substring(1);
        File f = new File(projectPath, clean);
        if (!f.isFile()) return null;
        String key = f.getAbsolutePath() + "|" + f.lastModified() + "|" + f.length();
        Bitmap cached = FULL.get(key);
        if (cached != null && !cached.isRecycled()) return cached;
        Bitmap b = null;
        try {
            b = BitmapFactory.decodeFile(f.getAbsolutePath());
        } catch (Throwable ignored) {}
        if (b != null) FULL.put(key, b);
        return b;
    }

    public static Bitmap fullBitmap(String projectPath, TileAsset asset) {
        return asset == null ? null : fullBitmap(projectPath, asset.image);
    }

    /**
     * Region bitmap for an asset. variant &lt; 0 uses the asset rectangle (sx, sy, sw, sh); a variant 0..15
     * picks that cell of the 4x4 autotile block starting at (sx, sy) with cell size tileW x tileH.
     */
    public static Bitmap regionBitmap(String projectPath, TileAsset asset, int variant) {
        if (asset == null) return null;
        Bitmap full = fullBitmap(projectPath, asset.image);
        if (full == null) return null;
        int rx, ry, rw, rh;
        if (variant >= 0) {
            int col = variant & 3, row = (variant >> 2) & 3;
            rx = asset.sx + col * Math.max(1, asset.tileW);
            ry = asset.sy + row * Math.max(1, asset.tileH);
            rw = Math.max(1, asset.tileW);
            rh = Math.max(1, asset.tileH);
        } else {
            rx = asset.sx;
            ry = asset.sy;
            rw = Math.max(1, asset.sw > 0 ? asset.sw : asset.tileW);
            rh = Math.max(1, asset.sh > 0 ? asset.sh : asset.tileH);
        }
        if (rx >= full.getWidth() || ry >= full.getHeight()) return null;
        rw = Math.min(rw, full.getWidth() - rx);
        rh = Math.min(rh, full.getHeight() - ry);
        if (rw <= 0 || rh <= 0) return null;
        String key = (projectPath == null ? "" : projectPath) + "|" + asset.image + "|" + rx + "," + ry + "," + rw + "," + rh;
        Bitmap cached = REGIONS.get(key);
        if (cached != null && !cached.isRecycled()) return cached;
        Bitmap crop;
        try {
            if (rx == 0 && ry == 0 && rw == full.getWidth() && rh == full.getHeight()) crop = full;
            else crop = Bitmap.createBitmap(full, rx, ry, rw, rh);
        } catch (Throwable t) {
            return null;
        }
        if (crop != full) REGIONS.put(key, crop);
        return crop;
    }

    public static Bitmap regionBitmap(String projectPath, TileAsset asset) {
        return regionBitmap(projectPath, asset, -1);
    }

    /**
     * Thumbnail/picture of a saved stamp: composes the pattern cells with their palette assets and per-cell
     * transforms. Returns null when the pattern is empty or its assets cannot be read.
     */
    public static Bitmap patternBitmap(String projectPath, TilePalette palette, TileAsset asset) {
        if (asset == null || asset.pattern == null || palette == null) return null;
        TilePattern p = asset.pattern;
        p.normalize();
        if (p.isEmpty()) return null;
        int cw = Math.max(1, asset.tileW), ch = Math.max(1, asset.tileH);
        int pw = p.w * cw, ph = p.h * ch;
        if (pw <= 0 || ph <= 0 || pw > 4096 || ph > 4096) return null;
        String key = "pattern|" + (projectPath == null ? "" : projectPath) + "|" + asset.id + "|"
                + pw + "x" + ph + "|" + p.cells.hashCode() + "|" + p.flags.hashCode();
        Bitmap cached = REGIONS.get(key);
        if (cached != null && !cached.isRecycled()) return cached;
        Bitmap out;
        try {
            out = Bitmap.createBitmap(pw, ph, Bitmap.Config.ARGB_8888);
        } catch (Throwable t) {
            return null;
        }
        Canvas canvas = new Canvas(out);
        Paint paint = new Paint();
        paint.setAntiAlias(false);
        paint.setFilterBitmap(false);
        paint.setDither(false);
        boolean any = false;
        for (int y = 0; y < p.h; y++) {
            for (int x = 0; x < p.w; x++) {
                String id = p.get(x, y);
                if (id.isEmpty()) continue;
                TileAsset src = palette.find(id);
                if (src == null || src.pattern != null) continue;
                Bitmap bmp = regionBitmap(projectPath, src, src.autotile ? 0 : -1);
                if (bmp == null) continue;
                drawTileIntoAtlas(canvas, paint, bmp, x * cw, y * ch, cw, ch, p.flags(x, y));
                any = true;
            }
        }
        if (!any) return null;
        REGIONS.put(key, out);
        return out;
    }

    // ---------------------------------------------------------------- export

    public static class ExportObject {
        public String name = "";
        public String role = "";
        public String assetId = "";
        /** Editor pixels: origin bottom-left, y up. */
        public float x = 0, y = 0, w = 0, h = 0;
        /** Path relative to the project images folder, starts with '/'. */
        public String spriteRel = "";
        public int tx = 0, ty = 0, tw = 1, th = 1;
    }

    public static class ExportResult {
        public boolean ok = false;
        public String error = "";
        public String mapName = "";
        public String tmxPath = "";
        public String tmxRel = "";
        public String atlasPath = "";
        public String atlasRel = "";
        public boolean hasAtlas = false;
        public ArrayList<int[]> solidRects = new ArrayList<>();
        public ArrayList<ExportObject> objects = new ArrayList<>();
        public int atlasTiles = 0;
    }

    private static final class PackItem {
        final TileAsset asset;
        final int variant;
        final int flags;
        PackItem(TileAsset asset, int variant, int flags) {
            this.asset = asset;
            this.variant = variant;
            this.flags = TileXform.normalize(flags);
        }
    }

    /**
     * Saves the map JSON, builds the atlas PNG, the embedded-tileset TMX (visible tile layers), collision rectangles
     * and one cropped sprite per object under images/maps/&lt;name&gt;_objs/.
     */
    public static ExportResult export(String projectPath, TileMapDoc doc, TilePalette palette) {
        ExportResult result = new ExportResult();
        try {
            if (projectPath == null || projectPath.isEmpty()) throw new Exception("No project open");
            if (doc == null) throw new Exception("No map open");
            if (palette == null) palette = new TilePalette();
            doc.normalize();
            palette.normalize();
            result.mapName = doc.name;
            if (!saveMap(projectPath, doc)) throw new Exception("Could not save maps/" + doc.name + ".json");

            File outDir = exportDir(projectPath);
            if (!outDir.exists() && !outDir.mkdirs()) throw new Exception("Could not create images/maps");
            String tmxName = doc.name + ".tmx";
            String atlasName = doc.name + "_tiles.png";
            File tmxFile = new File(outDir, tmxName);
            File atlasFile = new File(outDir, atlasName);

            // 1. collect used tile assets (with autotile variant and transform) in visible tile layers
            LinkedHashMap<String, PackItem> used = new LinkedHashMap<>();
            for (TileLayer l : doc.layers) {
                if (l == null || !l.isTiles() || !l.visible) continue;
                if (l.data == null) continue;
                for (int y = 0; y < doc.height; y++) {
                    for (int x = 0; x < doc.width; x++) {
                        String id = l.get(x, y, doc.width, doc.height);
                        if (id == null || id.isEmpty()) continue;
                        TileAsset a = palette.find(id);
                        if (a == null) continue;
                        int variant = a.autotile ? doc.autotileMask(l, x, y, id) : 0;
                        int flags = l.getFlags(x, y, doc.width, doc.height);
                        String key = id + "|" + variant + "|" + flags;
                        if (!used.containsKey(key)) used.put(key, new PackItem(a, a.autotile ? variant : -1, flags));
                    }
                }
            }

            ArrayList<PackItem> items = new ArrayList<>(used.values());
            boolean dummy = items.isEmpty();
            if (dummy) items.add(new PackItem(null, -1, 0));

            int tw = Math.max(1, doc.tileW), th = Math.max(1, doc.tileH);
            int n = items.size();
            int cols = Math.max(1, (int) Math.ceil(Math.sqrt(n)));
            int maxCols = Math.max(1, 1024 / tw);
            if (cols > maxCols) cols = maxCols;
            int rows = (n + cols - 1) / cols;
            int atlasW = Math.max(1, cols * tw);
            int atlasH = Math.max(1, rows * th);
            Bitmap atlas = Bitmap.createBitmap(atlasW, atlasH, Bitmap.Config.ARGB_8888);
            Canvas canvas = new Canvas(atlas);
            canvas.drawColor(0x00000000);
            Paint paint = new Paint();
            paint.setAntiAlias(false);
            paint.setFilterBitmap(false);
            paint.setDither(false);

            LinkedHashMap<String, Integer> gidByKey = new LinkedHashMap<>();
            for (int i = 0; i < items.size(); i++) {
                PackItem it = items.get(i);
                int gid = i + 1;
                if (it.asset == null) continue;
                int variant = it.variant;
                String key = it.asset.id + "|" + (it.asset.autotile ? Math.max(0, variant) : 0) + "|" + it.flags;
                gidByKey.put(key, gid);
                Bitmap src = regionBitmap(projectPath, it.asset, variant);
                if (src == null) continue;
                int dx = (i % cols) * tw;
                int dy = (i / cols) * th;
                drawTileIntoAtlas(canvas, paint, src, dx, dy, tw, th, it.flags);
            }
            if (!writePng(atlas, atlasFile)) throw new Exception("Could not write " + atlasName);
            result.hasAtlas = !dummy;
            result.atlasPath = atlasFile.getAbsolutePath();
            result.atlasRel = "/maps/" + atlasName;
            result.atlasTiles = dummy ? 0 : n;

            // 2. TMX
            ArrayList<int[]> rects = doc.solidRects(palette);
            result.solidRects = rects;
            int nextLayerId = 1;
            int nextObjectId = 1;
            StringBuilder xml = new StringBuilder();
            xml.append("<?xml version=\"1.0\" encoding=\"UTF-8\"?>\n");
            xml.append("<map version=\"1.10\" tiledversion=\"1.10.2\" orientation=\"orthogonal\" renderorder=\"right-down\" width=\"")
                    .append(doc.width).append("\" height=\"").append(doc.height)
                    .append("\" tilewidth=\"").append(tw).append("\" tileheight=\"").append(th)
                    .append("\" infinite=\"0\" nextlayerid=\"1\" nextobjectid=\"1\">\n");
            xml.append(" <tileset firstgid=\"1\" name=\"").append(esc(doc.name + "_tiles"))
                    .append("\" tilewidth=\"").append(tw).append("\" tileheight=\"").append(th)
                    .append("\" tilecount=\"").append(dummy ? 1 : n).append("\" columns=\"").append(cols).append("\">\n");
            xml.append("  <image source=\"").append(esc(atlasName)).append("\" width=\"").append(atlasW)
                    .append("\" height=\"").append(atlasH).append("\"/>\n");
            xml.append(" </tileset>\n");

            // visible tile layers
            int firstGid = 1;
            for (TileLayer l : doc.layers) {
                if (l == null || !l.isTiles() || !l.visible) continue;
                xml.append(" <layer id=\"").append(nextLayerId++).append("\" name=\"").append(esc(l.name))
                        .append("\" width=\"").append(doc.width).append("\" height=\"").append(doc.height).append("\">\n");
                xml.append("  <data encoding=\"csv\">\n");
                for (int y = 0; y < doc.height; y++) {
                    for (int x = 0; x < doc.width; x++) {
                        String id = l.get(x, y, doc.width, doc.height);
                        int gid = 0;
                        if (!id.isEmpty()) {
                            TileAsset a = palette.find(id);
                            if (a != null) {
                                int mask = a.autotile ? doc.autotileMask(l, x, y, id) : 0;
                                int flags = l.getFlags(x, y, doc.width, doc.height);
                                Integer v = gidByKey.get(id + "|" + mask + "|" + flags);
                                if (v != null) gid = v;
                            }
                        }
                        xml.append(gid);
                        if (x < doc.width - 1) xml.append(',');
                    }
                    if (y < doc.height - 1) xml.append(',');
                    xml.append('\n');
                }
                xml.append("  </data>\n");
                xml.append(" </layer>\n");
            }

            // collision objectgroup
            if (!rects.isEmpty()) {
                xml.append(" <objectgroup id=\"").append(nextLayerId++).append("\" name=\"Colision\">\n");
                for (int[] r : rects) {
                    int px = r[0] * tw;
                    int py = (doc.height - r[1] - r[3]) * th;
                    xml.append("  <object id=\"").append(nextObjectId++).append("\" x=\"").append(px)
                            .append("\" y=\"").append(py).append("\" width=\"").append(r[2] * tw)
                            .append("\" height=\"").append(r[3] * th).append("\"/>\n");
                }
                xml.append(" </objectgroup>\n");
            }

            // objects objectgroup + cropped sprites
            ArrayList<TileObject> objs = doc.objects();
            ArrayList<ExportObject> exportedObjs = new ArrayList<>();
            if (!objs.isEmpty()) {
                File objDir = new File(outDir, doc.name + "_objs");
                if (!objDir.exists()) objDir.mkdirs();
                // clear stale sprite files from a previous export of the same map
                File[] old = objDir.listFiles();
                if (old != null) for (File f : old) if (f != null && f.isFile()) { try { f.delete(); } catch (Throwable ignored) {} }
                xml.append(" <objectgroup id=\"").append(nextLayerId++).append("\" name=\"Objetos\">\n");
                int idx = 0;
                for (TileObject o : objs) {
                    if (o == null) continue;
                    idx++;
                    TileAsset a = palette.find(o.assetId);
                    String role = o.role != null && !o.role.isEmpty() ? o.role : (a != null ? a.role : "");
                    String baseName = o.name != null && !o.name.trim().isEmpty() ? o.name.trim()
                            : (doc.name + "_" + (role.isEmpty() ? "obj" : role) + "_" + idx);
                    String objName = escapeName(baseName);
                    String fileName = "obj_" + idx + "_" + safeFileName(role.isEmpty() ? "object" : role) + ".png";
                    Bitmap sprite = null;
                    int sw = tw, sh = th;
                    if (a != null) {
                        Bitmap crop = regionBitmap(projectPath, a, -1);
                        if (crop != null) {
                            sw = Math.max(1, crop.getWidth());
                            sh = Math.max(1, crop.getHeight());
                            sprite = Bitmap.createBitmap(sw, sh, Bitmap.Config.ARGB_8888);
                            Canvas sc = new Canvas(sprite);
                            sc.drawColor(0x00000000);
                            sc.drawBitmap(crop, 0, 0, paint);
                        }
                    }
                    if (sprite == null) {
                        sw = tw;
                        sh = th;
                        sprite = Bitmap.createBitmap(sw, sh, Bitmap.Config.ARGB_8888);
                    }
                    writePng(sprite, new File(objDir, fileName));

                    int px = o.x * tw;
                    int py = (doc.height - o.y - 1) * th;
                    xml.append("  <object id=\"").append(nextObjectId++).append("\" name=\"").append(esc(objName))
                            .append("\" type=\"").append(esc(role)).append("\" x=\"").append(px)
                            .append("\" y=\"").append(py).append("\" width=\"").append(tw)
                            .append("\" height=\"").append(th).append("\">\n");
                    xml.append("   <properties>\n");
                    xml.append("    <property name=\"asset\" value=\"").append(esc(o.assetId == null ? "" : o.assetId)).append("\"/>\n");
                    if (a != null) xml.append("    <property name=\"solid\" type=\"bool\" value=\"").append(a.solid ? "true" : "false").append("\"/>\n");
                    xml.append("   </properties>\n");
                    xml.append("  </object>\n");

                    ExportObject eo = new ExportObject();
                    eo.name = objName;
                    eo.role = role == null ? "" : role;
                    eo.assetId = o.assetId == null ? "" : o.assetId;
                    eo.x = px;
                    eo.y = py;
                    eo.w = Math.max(tw, sw);
                    eo.h = Math.max(th, sh);
                    eo.spriteRel = "/maps/" + doc.name + "_objs/" + fileName;
                    eo.tx = o.x;
                    eo.ty = o.y;
                    eo.tw = 1;
                    eo.th = 1;
                    exportedObjs.add(eo);
                }
                xml.append(" </objectgroup>\n");
            }
            result.objects = exportedObjs;
            xml.append("</map>\n");
            writeText(tmxFile, xml.toString());
            result.tmxPath = tmxFile.getAbsolutePath();
            result.tmxRel = "/maps/" + tmxName;
            result.ok = true;
            return result;
        } catch (Throwable t) {
            result.ok = false;
            result.error = t.getMessage() == null ? String.valueOf(t) : t.getMessage();
            return result;
        }
    }

    /** Draws a tile region into the atlas cell at (dx,dy), applying the cell transform (baked into pixels). */
    private static void drawTileIntoAtlas(Canvas canvas, Paint paint, Bitmap src, int dx, int dy, int tw, int th, int flags) {
        int f = TileXform.normalize(flags);
        Rect s = new Rect(0, 0, src.getWidth(), src.getHeight());
        if (f == 0) {
            canvas.drawBitmap(src, s, new Rect(dx, dy, dx + tw, dy + th), paint);
            return;
        }
        canvas.save();
        canvas.clipRect(dx, dy, dx + tw, dy + th);
        canvas.translate(dx + tw * 0.5f, dy + th * 0.5f);
        int rot = TileXform.rotation(f);
        if (rot != 0) canvas.rotate(rot * 90f);
        if (TileXform.flipV(f)) canvas.scale(1f, -1f);
        if (TileXform.flipH(f)) canvas.scale(-1f, 1f);
        canvas.translate(-tw * 0.5f, -th * 0.5f);
        canvas.drawBitmap(src, s, new Rect(0, 0, tw, th), paint);
        canvas.restore();
    }

    private static String escapeName(String raw) {
        String s = raw == null ? "" : raw.replaceAll("[^A-Za-z0-9_]", "_");
        while (s.startsWith("_")) s = s.substring(1);
        if (s.isEmpty() || !Character.isLetter(s.charAt(0))) s = "obj_" + s;
        return s;
    }

    private static String esc(String s) {
        if (s == null) return "";
        return s.replace("&", "&amp;").replace("\"", "&quot;").replace("<", "&lt;").replace(">", "&gt;").replace("'", "&apos;");
    }
}
