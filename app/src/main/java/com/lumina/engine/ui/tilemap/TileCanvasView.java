package com.lumina.engine.ui.tilemap;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.Rect;
import android.graphics.RectF;
import android.graphics.Typeface;
import android.view.MotionEvent;
import android.view.View;

import com.lumina.engine.ui.Tr;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Locale;

/**
 * Interactive tilemap canvas: pan / pinch zoom, grid with coordinate labels, tile painting, erase, flood fill,
 * rectangle, eyedropper, connected-group selection + drag move, object placement/drag, collision layer editing
 * and a lightweight platformer test simulation.
 */
public class TileCanvasView extends View {
    public interface Listener {
        /** Called once before the first mutation of a gesture so the panel can push an undo snapshot. */
        void onEditStart();
        /** Called when a gesture changed the document. */
        void onEdited();
        /** Eyedropper picked an asset. */
        void onAssetPicked(String assetId);
        /** Short status / hint message. */
        void onStatus(String message);
    }

    public static final String TOOL_PAINT = "paint";
    public static final String TOOL_ERASE = "erase";
    public static final String TOOL_FILL = "fill";
    public static final String TOOL_RECT = "rect";
    public static final String TOOL_PICK = "pick";
    public static final String TOOL_SELECT = "select";
    public static final String TOOL_PAN = "pan";

    private static final int MODE_NONE = 0;
    private static final int MODE_STROKE = 1;
    private static final int MODE_PAN = 2;
    private static final int MODE_PINCH = 3;
    private static final int MODE_RECT = 4;
    private static final int MODE_SELECT = 5;

    private TileMapDoc doc;
    private TilePalette palette;
    private String projectPath = "";
    private String selectedAssetId = "";
    private String tool = TOOL_PAINT;
    private String activeLayer = TileMapDoc.L_TERRAIN;
    private Listener listener;

    // viewport: originX/originY = screen position of the map's top-left corner; scale = screen px per map pixel
    private float scale = 1f;
    private float originX = 0, originY = 0;
    private boolean fitPending = true;

    private final Paint tilePaint = new Paint();
    private final Paint shapePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint linePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint textPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint previewPaint = new Paint(Paint.ANTI_ALIAS_FLAG);

    // gesture state
    private int mode = MODE_NONE;
    private boolean dragHover = false;
    private float lastTouchX, lastTouchY, downX, downY;
    private int lastCellX = Integer.MIN_VALUE, lastCellY = Integer.MIN_VALUE;
    private boolean editStarted = false;
    private int dragStartCol, dragStartRow;
    private int rectX0, rectY0, rectX1, rectY1;
    private int pinchPointerA = 0, pinchPointerB = 1;
    private float pinchStartDist = 1f, pinchStartScale = 1f;
    private float pinchWorldX = 0, pinchWorldY = 0;

    // selection / moving
    private final HashSet<Long> selCells = new HashSet<>();
    private final HashMap<Long, String> moveOrig = new HashMap<>();
    private final HashSet<Long> movePlaced = new HashSet<>();
    private int selMinX, selMinY, selMaxX, selMaxY;
    private int curDx = 0, curDy = 0;
    private TileObject selObj;
    private int selObjStartX, selObjStartY;
    private boolean selectingObject = false;

    // preview / test simulation (world coordinates: pixels, x right, y up)
    private boolean preview = false;
    private boolean previewScheduled = false;
    private long previewLastNs = 0;
    private float playerX, playerY, playerW, playerH, playerVx = 0, playerVy = 0;
    private float startX, startY;
    private boolean grounded = false, jumpQueued = false, previewWon = false;
    private int previewDir = 0;
    private TileObject previewPlayerObject;
    private TileAsset previewPlayerAsset;
    private final HashSet<Integer> collected = new HashSet<>();

    private final Runnable frameRunnable = new Runnable() {
        @Override public void run() {
            if (!previewScheduled) return;
            long now = System.nanoTime();
            float dt = (now - previewLastNs) / 1_000_000_000f;
            previewLastNs = now;
            if (dt > 0.05f) dt = 0.05f;
            if (dt > 0f) stepPreview(dt);
            invalidate();
            if (previewScheduled) postOnAnimation(this);
        }
    };

    public TileCanvasView(Context c) {
        super(c);
        setBackgroundColor(0xFF101418);
        setFocusable(true);
        tilePaint.setAntiAlias(false);
        tilePaint.setFilterBitmap(false);
        tilePaint.setDither(false);
        shapePaint.setStyle(Paint.Style.FILL);
        linePaint.setStyle(Paint.Style.STROKE);
        textPaint.setTypeface(Typeface.DEFAULT);
        previewPaint.setTypeface(Typeface.DEFAULT_BOLD);
    }

    // ---------------------------------------------------------------- public API

    public void setListener(Listener l) { this.listener = l; }

    public void setDoc(TileMapDoc d) {
        stopPreview();
        doc = d;
        if (doc != null) doc.normalize();
        clearSelection();
        fitPending = true;
        invalidate();
    }

    public TileMapDoc getDoc() { return doc; }

    public void setPalette(TilePalette p, String projectPath) {
        palette = p;
        this.projectPath = projectPath == null ? "" : projectPath;
        invalidate();
    }

    public void setProjectPath(String path) {
        projectPath = path == null ? "" : path;
        invalidate();
    }

    public String getSelectedAssetId() { return selectedAssetId == null ? "" : selectedAssetId; }

    public void setSelectedAssetId(String id) {
        selectedAssetId = id == null ? "" : id;
        invalidate();
    }

    public String getTool() { return tool; }

    public void setTool(String t) {
        tool = t == null ? TOOL_PAINT : t;
        if (!TOOL_SELECT.equals(tool)) {
            // keep selection visible only in select mode
            clearSelection();
        }
        invalidate();
    }

    public String getActiveLayer() { return activeLayer; }

    public void setActiveLayer(String name) {
        activeLayer = name == null || name.isEmpty() ? TileMapDoc.L_TERRAIN : name;
        clearSelection();
        invalidate();
    }

    public boolean isPreview() { return preview; }

    public void fit() {
        if (doc == null || getWidth() <= 0 || getHeight() <= 0) {
            fitPending = true;
            return;
        }
        float mapPxW = Math.max(1, doc.width * doc.tileW);
        float mapPxH = Math.max(1, doc.height * doc.tileH);
        float pad = dp(26);
        float availW = Math.max(20, getWidth() - pad * 2);
        float availH = Math.max(20, getHeight() - pad * 2);
        float s = Math.min(availW / mapPxW, availH / mapPxH);
        if (s <= 0 || Float.isNaN(s) || Float.isInfinite(s)) s = 1f;
        scale = Math.max(0.05f, Math.min(64f, s));
        originX = (getWidth() - mapPxW * scale) * 0.5f;
        originY = (getHeight() - mapPxH * scale) * 0.5f;
        fitPending = false;
        invalidate();
    }

    public void zoomBy(float factor) {
        if (doc == null) return;
        float cx = getWidth() * 0.5f, cy = getHeight() * 0.5f;
        float wx = (cx - originX) / scale, wy = (cy - originY) / scale;
        scale = clamp(scale * factor, 0.05f, 64f);
        originX = cx - wx * scale;
        originY = cy - wy * scale;
        invalidate();
    }

    public void previewInput(int dir) {
        previewDir = Math.max(-1, Math.min(1, dir));
    }

    public void previewJump(boolean down) {
        if (down) jumpQueued = true;
        else jumpQueued = false;
    }

    public void setPreview(boolean on) {
        if (on == preview) return;
        if (on) startPreview();
        else stopPreview();
    }

    public boolean isPreviewWon() { return previewWon; }

    public void setDragHover(boolean on) {
        if (dragHover == on) return;
        dragHover = on;
        invalidate();
    }

    /** Places an asset dropped from the palette at a screen point. Used by drag and drop. */
    public boolean dropAsset(String assetId, float screenX, float screenY) {
        if (doc == null || preview) return false;
        TileAsset a = palette == null ? null : palette.find(assetId);
        if (a == null) return false;
        int col = cellX(screenX), row = cellY(screenY);
        if (col < 0 || row < 0 || col >= doc.width || row >= doc.height) return false;
        boolean erase = TOOL_ERASE.equals(tool);
        if (a.isObject()) {
            TileLayer ol = doc.objectLayer();
            if (ol == null) return false;
            editStarted = false;
            TileObject existing = doc.objectAt(col, row);
            if (erase) {
                if (existing != null) {
                    ensureEditStart();
                    ol.objects.remove(existing);
                }
            } else {
                if (existing != null && a.id.equals(existing.assetId)) {
                    selectedAssetId = a.id;
                    return true;
                }
                ensureEditStart();
                if (existing != null) ol.objects.remove(existing);
                String role = a.role == null ? "" : a.role;
                String base = doc.name + "_" + (role.isEmpty() ? "obj" : role) + "_" + (ol.objects.size() + 1);
                String name = base;
                int n = 2;
                HashSet<String> used = new HashSet<>();
                for (TileObject o : ol.objects) if (o != null && o.name != null) used.add(o.name);
                while (used.contains(name)) name = base + "_" + n++;
                ol.objects.add(new TileObject(name, a.id, role, col, row));
            }
            boolean changed = editStarted;
            editStarted = false;
            if (changed && listener != null) listener.onEdited();
            invalidate();
            return true;
        }
        // tiles: paint on the active tile layer (falling back to Terreno)
        TileLayer l = doc.layer(activeLayer);
        if (l == null || !l.isTiles()) l = doc.layer(TileMapDoc.L_TERRAIN);
        if (l == null) return false;
        if (l.isCollision()) {
            editStarted = false;
            ensureEditStart();
            l.set(col, row, doc.width, doc.height, erase ? "0" : "1");
            editStarted = false;
            if (listener != null) listener.onEdited();
            invalidate();
            return true;
        }
        editStarted = false;
        String value = erase ? "" : a.id;
        if (value.equals(l.get(col, row, doc.width, doc.height))) {
            selectedAssetId = a.id;
            invalidate();
            return true;
        }
        ensureEditStart();
        l.set(col, row, doc.width, doc.height, value);
        editStarted = false;
        if (listener != null) listener.onEdited();
        invalidate();
        return true;
    }

    // ---------------------------------------------------------------- preview simulation

    private void startPreview() {
        if (doc == null) return;
        doc.normalize();
        preview = true;
        previewWon = false;
        previewDir = 0;
        jumpQueued = false;
        collected.clear();
        previewPlayerObject = null;
        previewPlayerAsset = null;
        TileObject startObj = null;
        ArrayList<TileObject> objs = doc.objects();
        for (TileObject o : objs) {
            if (o != null && "player".equals(o.role)) { startObj = o; break; }
        }
        if (startObj == null) {
            for (TileObject o : objs) {
                if (o != null && "spawn".equals(o.role)) { startObj = o; break; }
            }
        }
        previewPlayerObject = startObj;
        if (startObj != null && palette != null) previewPlayerAsset = palette.find(startObj.assetId);
        if (previewPlayerAsset == null && palette != null) {
            for (TileAsset a : palette.assets) {
                if (a != null && "player".equals(a.role)) { previewPlayerAsset = a; break; }
            }
        }
        playerW = Math.max(4f, doc.tileW * 0.8f);
        playerH = Math.max(4f, doc.tileH * 0.9f);
        int startCol = startObj != null ? startObj.x : 1;
        int startRow = startObj != null ? startObj.y : Math.max(0, doc.height - 2);
        startX = startCol * doc.tileW + (doc.tileW - playerW) * 0.5f;
        startY = (doc.height - startRow - 1) * doc.tileH + (doc.tileH - playerH) * 0.5f;
        playerX = startX;
        playerY = startY;
        playerVx = 0;
        playerVy = 0;
        grounded = false;
        clearSelection();
        previewLastNs = System.nanoTime();
        previewScheduled = true;
        removeCallbacks(frameRunnable);
        postOnAnimation(frameRunnable);
        invalidate();
    }

    private void stopPreview() {
        if (!preview && !previewScheduled) return;
        preview = false;
        previewScheduled = false;
        previewDir = 0;
        jumpQueued = false;
        previewWon = false;
        collected.clear();
        removeCallbacks(frameRunnable);
        invalidate();
    }

    private void stepPreview(float dt) {
        if (doc == null) return;
        if (previewWon) return;
        if (previewDir != 0) {
            float speed = Math.max(45f, doc.tileW * 5.2f);
            float nx = playerX + previewDir * speed * dt;
            if (!collidesPlayer(nx, playerY)) playerX = nx;
        }
        if (grounded && jumpQueued) {
            playerVy = Math.max(190f, doc.tileH * 21f);
            grounded = false;
            jumpQueued = false;
        }
        float gravity = Math.max(550f, doc.tileH * 68f);
        playerVy = Math.max(-2400f, playerVy - gravity * dt);
        float ny = playerY + playerVy * dt;
        if (!collidesPlayer(playerX, ny)) {
            playerY = ny;
            grounded = false;
        } else {
            if (playerVy <= 0f) grounded = true;
            playerVy = 0f;
        }
        // collectibles, flag goal and enemy reset
        for (int i = 0; i < doc.objects().size(); i++) {
            TileObject o = doc.objects().get(i);
            if (o == null) continue;
            if (o == previewPlayerObject) continue;
            String role = o.role == null ? "" : o.role;
            if (role.equals("item")) {
                if (collected.contains(i)) continue;
                if (overlapsPlayer(o.x * doc.tileW, (doc.height - o.y - 1) * doc.tileH, doc.tileW, doc.tileH))
                    collected.add(i);
            } else if (role.equals("flag")) {
                if (overlapsPlayer(o.x * doc.tileW, (doc.height - o.y - 1) * doc.tileH, doc.tileW, doc.tileH))
                    previewWon = true;
            } else if (role.equals("enemy")) {
                if (overlapsPlayer(o.x * doc.tileW, (doc.height - o.y - 1) * doc.tileH, doc.tileW, doc.tileH)) {
                    playerX = startX;
                    playerY = startY;
                    playerVy = 0;
                    grounded = false;
                }
            }
        }
    }

    private boolean overlapsPlayer(float x, float y, float w, float h) {
        float e = 1.5f;
        return playerX + playerW > x + e && playerX < x + w - e && playerY + playerH > y + e && playerY < y + h - e;
    }

    private boolean collidesPlayer(float x, float y) {
        if (doc == null) return false;
        int mapW = doc.width * doc.tileW, mapH = doc.height * doc.tileH;
        if (x < 0f || x + playerW > mapW) return true;
        if (y < 0f) return true;
        int x0 = (int) Math.floor(x / doc.tileW);
        int x1 = (int) Math.floor((x + playerW - 0.001f) / doc.tileW);
        int y0 = (int) Math.floor(y / doc.tileH);
        int y1 = (int) Math.floor((y + playerH - 0.001f) / doc.tileH);
        for (int ty = y0; ty <= y1; ty++) {
            int row = doc.height - 1 - ty;
            if (row < 0) continue; // above the map is open sky
            if (row >= doc.height) return true;
            for (int tx = x0; tx <= x1; tx++) {
                if (doc.isSolid(tx, row, palette)) return true;
            }
        }
        if (y + playerH > mapH + doc.tileH * 2f) return true;
        return false;
    }

    // ---------------------------------------------------------------- touch

    @Override
    public boolean onTouchEvent(MotionEvent e) {
        if (doc == null) return super.onTouchEvent(e);
        if (preview) return true; // controls are overlay buttons; ignore canvas editing while testing
        int action = e.getActionMasked();
        switch (action) {
            case MotionEvent.ACTION_DOWN:
                lastTouchX = downX = e.getX();
                lastTouchY = downY = e.getY();
                if (TOOL_PAN.equals(tool)) {
                    mode = MODE_PAN;
                    return true;
                }
                if (TOOL_PICK.equals(tool)) {
                    pickAt(cellX(e.getX()), cellY(e.getY()));
                    return true;
                }
                if (TOOL_FILL.equals(tool)) {
                    fillAt(cellX(e.getX()), cellY(e.getY()));
                    return true;
                }
                if (TOOL_RECT.equals(tool)) {
                    rectX0 = rectX1 = clampCellX(cellX(e.getX()));
                    rectY0 = rectY1 = clampCellY(cellY(e.getY()));
                    mode = MODE_RECT;
                    invalidate();
                    return true;
                }
                if (TOOL_SELECT.equals(tool)) {
                    startSelect(cellX(e.getX()), cellY(e.getY()));
                    return true;
                }
                mode = MODE_STROKE;
                editStarted = false;
                lastCellX = Integer.MIN_VALUE;
                lastCellY = Integer.MIN_VALUE;
                strokeCell(cellX(e.getX()), cellY(e.getY()));
                return true;

            case MotionEvent.ACTION_POINTER_DOWN:
                if (e.getPointerCount() >= 2) {
                    if (mode == MODE_STROKE) finishStroke();
                    else if (mode == MODE_SELECT) finishSelect();
                    startPinch(e);
                }
                return true;

            case MotionEvent.ACTION_MOVE:
                if (mode == MODE_PINCH) {
                    updatePinch(e);
                    return true;
                }
                if (mode == MODE_PAN) {
                    originX += e.getX() - lastTouchX;
                    originY += e.getY() - lastTouchY;
                    lastTouchX = e.getX();
                    lastTouchY = e.getY();
                    invalidate();
                    return true;
                }
                if (mode == MODE_STROKE) {
                    int cx = cellX(e.getX()), cy = cellY(e.getY());
                    if (cx != lastCellX || cy != lastCellY) strokeCell(cx, cy);
                    return true;
                }
                if (mode == MODE_RECT) {
                    rectX1 = clampCellX(cellX(e.getX()));
                    rectY1 = clampCellY(cellY(e.getY()));
                    invalidate();
                    return true;
                }
                if (mode == MODE_SELECT) {
                    moveSelect(cellX(e.getX()), cellY(e.getY()));
                    return true;
                }
                return true;

            case MotionEvent.ACTION_POINTER_UP:
                if (mode == MODE_PINCH && e.getPointerCount() <= 2) mode = MODE_NONE;
                return true;

            case MotionEvent.ACTION_UP:
                if (mode == MODE_STROKE) finishStroke();
                else if (mode == MODE_RECT) applyRect();
                else if (mode == MODE_SELECT) finishSelect();
                mode = MODE_NONE;
                return true;

            case MotionEvent.ACTION_CANCEL:
                if (mode == MODE_STROKE) finishStroke();
                else if (mode == MODE_RECT) { rectX0 = rectX1 = rectY0 = rectY1 = -1; invalidate(); }
                else if (mode == MODE_SELECT) finishSelect();
                mode = MODE_NONE;
                return true;
        }
        return true;
    }

    private float pinchDistance(MotionEvent e) {
        if (e.getPointerCount() < 2) return 1f;
        int a = e.findPointerIndex(pinchPointerA);
        int b = e.findPointerIndex(pinchPointerB);
        if (a < 0) a = 0;
        if (b < 0) b = e.getPointerCount() > 1 ? 1 : 0;
        return (float) Math.hypot(e.getX(a) - e.getX(b), e.getY(a) - e.getY(b));
    }

    private void startPinch(MotionEvent e) {
        if (e.getPointerCount() < 2) return;
        pinchPointerA = e.getPointerId(0);
        pinchPointerB = e.getPointerId(1);
        pinchStartDist = Math.max(1f, pinchDistance(e));
        pinchStartScale = scale;
        float fx = (e.getX(0) + e.getX(1)) * 0.5f;
        float fy = (e.getY(0) + e.getY(1)) * 0.5f;
        pinchWorldX = (fx - originX) / scale;
        pinchWorldY = (fy - originY) / scale;
        mode = MODE_PINCH;
    }

    private void updatePinch(MotionEvent e) {
        if (e.getPointerCount() < 2) return;
        int a = e.findPointerIndex(pinchPointerA);
        int b = e.findPointerIndex(pinchPointerB);
        if (a < 0) a = 0;
        if (b < 0) b = 1;
        if (b >= e.getPointerCount()) return;
        float dist = Math.max(1f, (float) Math.hypot(e.getX(a) - e.getX(b), e.getY(a) - e.getY(b)));
        float fx = (e.getX(a) + e.getX(b)) * 0.5f;
        float fy = (e.getY(a) + e.getY(b)) * 0.5f;
        float newScale = clamp(pinchStartScale * (dist / pinchStartDist), 0.05f, 64f);
        scale = newScale;
        originX = fx - pinchWorldX * scale;
        originY = fy - pinchWorldY * scale;
        fitPending = false;
        invalidate();
    }

    // ---------------------------------------------------------------- editing operations

    private void ensureEditStart() {
        if (editStarted) return;
        editStarted = true;
        if (listener != null) listener.onEditStart();
    }

    private void finishStroke() {
        boolean changed = editStarted;
        editStarted = false;
        lastCellX = Integer.MIN_VALUE;
        lastCellY = Integer.MIN_VALUE;
        if (changed) {
            if (listener != null) listener.onEdited();
        }
    }

    private void strokeCell(int col, int row) {
        if (doc == null || col < 0 || row < 0 || col >= doc.width || row >= doc.height) return;
        if (col == lastCellX && row == lastCellY) return;
        lastCellX = col;
        lastCellY = row;
        boolean erase = TOOL_ERASE.equals(tool);
        TileAsset sel = palette == null ? null : palette.find(selectedAssetId);
        TileLayer l = doc.layer(activeLayer);
        if (l == null) l = doc.layer(TileMapDoc.L_TERRAIN);
        if (l == null) return;

        boolean roleAsset = sel != null && sel.isObject();
        if (l.isObjects() || (roleAsset && !erase && l.isTiles())) {
            TileLayer ol = doc.objectLayer();
            if (ol == null) return;
            if (erase) {
                boolean removed = false;
                for (int i = ol.objects.size() - 1; i >= 0; i--) {
                    TileObject o = ol.objects.get(i);
                    if (o != null && o.x == col && o.y == row) { ol.objects.remove(i); removed = true; }
                }
                if (removed) { ensureEditStart(); invalidate(); }
            } else if (sel != null && sel.isObject()) {
                TileObject existing = doc.objectAt(col, row);
                if (existing != null && sel.id.equals(existing.assetId)) return;
                ensureEditStart();
                if (existing != null) ol.objects.remove(existing);
                String role = sel.role == null ? "" : sel.role;
                String base = doc.name + "_" + (role.isEmpty() ? "obj" : role) + "_" + (ol.objects.size() + 1);
                String name = base;
                int n = 2;
                HashSet<String> used = new HashSet<>();
                for (TileObject o : ol.objects) if (o != null && o.name != null) used.add(o.name);
                while (used.contains(name)) name = base + "_" + n++;
                ol.objects.add(new TileObject(name, sel.id, role, col, row));
                invalidate();
            }
            return;
        }

        if (l.isCollision()) {
            String value = erase ? "0" : "1";
            String old = l.get(col, row, doc.width, doc.height);
            if (value.equals(old)) return;
            ensureEditStart();
            l.set(col, row, doc.width, doc.height, value);
            if (erase) {
                // erasing also lifts solid asset cells? no: manual collision only
            }
            invalidate();
            return;
        }

        // tile layer
        if (erase) {
            String old = l.get(col, row, doc.width, doc.height);
            if (old.isEmpty()) return;
            ensureEditStart();
            l.set(col, row, doc.width, doc.height, "");
            invalidate();
        } else {
            if (sel == null || sel.id.isEmpty()) {
                if (listener != null) listener.onStatus(Tr.t("tm_hint_pick_tile", "Elige una tesela de la paleta"));
                return;
            }
            String old = l.get(col, row, doc.width, doc.height);
            if (sel.id.equals(old)) return;
            ensureEditStart();
            l.set(col, row, doc.width, doc.height, sel.id);
            invalidate();
        }
    }

    private void fillAt(int col, int row) {
        if (doc == null || col < 0 || row < 0 || col >= doc.width || row >= doc.height) return;
        TileLayer l = doc.layer(activeLayer);
        if (l == null) l = doc.layer(TileMapDoc.L_TERRAIN);
        if (l == null || l.isObjects()) {
            if (listener != null) listener.onStatus(Tr.t("tm_hint_no_fill", "Rellenar funciona en capas de teselas y colisión"));
            return;
        }
        String target;
        if (l.isCollision()) {
            target = "1";
        } else {
            TileAsset sel = palette == null ? null : palette.find(selectedAssetId);
            if (sel == null || sel.id.isEmpty() || sel.isObject()) {
                if (listener != null) listener.onStatus(Tr.t("tm_hint_pick_tile", "Elige una tesela de la paleta"));
                return;
            }
            target = sel.id;
        }
        String before = l.get(col, row, doc.width, doc.height);
        if (target.equals(before)) return;
        int w = doc.width, h = doc.height;
        boolean[] seen = new boolean[w * h];
        ArrayDeque<Integer> q = new ArrayDeque<>();
        q.add(row * w + col);
        seen[row * w + col] = true;
        ArrayList<Integer> cells = new ArrayList<>();
        while (!q.isEmpty()) {
            int idx = q.poll();
            int x = idx % w, y = idx / w;
            String v = l.get(x, y, w, h);
            if (!before.equals(v)) continue;
            cells.add(idx);
            if (x > 0 && !seen[idx - 1]) { seen[idx - 1] = true; q.add(idx - 1); }
            if (x < w - 1 && !seen[idx + 1]) { seen[idx + 1] = true; q.add(idx + 1); }
            if (y > 0 && !seen[idx - w]) { seen[idx - w] = true; q.add(idx - w); }
            if (y < h - 1 && !seen[idx + w]) { seen[idx + w] = true; q.add(idx + w); }
        }
        if (cells.isEmpty()) return;
        ensureEditStart();
        for (int idx : cells) l.data.set(idx, target);
        editStarted = false;
        if (listener != null) listener.onEdited();
        invalidate();
    }

    private void pickAt(int col, int row) {
        if (doc == null || col < 0 || row < 0 || col >= doc.width || row >= doc.height) return;
        String found = "";
        TileObject o = doc.objectAt(col, row);
        if (o != null && o.assetId != null && !o.assetId.isEmpty()) found = o.assetId;
        if (found.isEmpty() && doc.layers != null) {
            for (int i = doc.layers.size() - 1; i >= 0; i--) {
                TileLayer l = doc.layers.get(i);
                if (l == null || !l.isTiles() || !l.visible) continue;
                String id = l.get(col, row, doc.width, doc.height);
                if (!id.isEmpty()) { found = id; break; }
            }
        }
        if (!found.isEmpty() && palette != null && palette.find(found) != null) {
            selectedAssetId = found;
            if (listener != null) listener.onAssetPicked(found);
            invalidate();
        } else if (listener != null) {
            listener.onStatus(Tr.t("tm_hint_nothing_here", "No hay ninguna tesela en esa celda"));
        }
    }

    private void applyRect() {
        if (doc == null) { rectX0 = -1; return; }
        int x0 = Math.min(rectX0, rectX1), x1 = Math.max(rectX0, rectX1);
        int y0 = Math.min(rectY0, rectY1), y1 = Math.max(rectY0, rectY1);
        rectX0 = rectX1 = rectY0 = rectY1 = -1;
        x0 = Math.max(0, x0); y0 = Math.max(0, y0);
        x1 = Math.min(doc.width - 1, x1); y1 = Math.min(doc.height - 1, y1);
        if (x1 < x0 || y1 < y0) { invalidate(); return; }
        TileAsset sel = palette == null ? null : palette.find(selectedAssetId);
        TileLayer l = doc.layer(activeLayer);
        if (l == null) l = doc.layer(TileMapDoc.L_TERRAIN);
        if (l == null) { invalidate(); return; }

        if (l.isObjects() || (sel != null && sel.isObject())) {
            if (sel == null || !sel.isObject()) {
                if (listener != null) listener.onStatus(Tr.t("tm_hint_pick_object", "Elige un asset con rol para colocar objetos"));
                invalidate();
                return;
            }
            TileLayer ol = doc.objectLayer();
            if (ol == null) { invalidate(); return; }
            boolean any = false;
            for (int y = y0; y <= y1; y++) {
                for (int x = x0; x <= x1; x++) {
                    TileObject ex = doc.objectAt(x, y);
                    if (ex != null && sel.id.equals(ex.assetId)) continue;
                    ensureEditStart();
                    if (ex != null) ol.objects.remove(ex);
                    String role = sel.role == null ? "" : sel.role;
                    String base = doc.name + "_" + (role.isEmpty() ? "obj" : role) + "_" + (ol.objects.size() + 1);
                    String name = base;
                    int n = 2;
                    HashSet<String> used = new HashSet<>();
                    for (TileObject oo : ol.objects) if (oo != null && oo.name != null) used.add(oo.name);
                    while (used.contains(name)) name = base + "_" + n++;
                    ol.objects.add(new TileObject(name, sel.id, role, x, y));
                    any = true;
                }
            }
            if (any) {
                editStarted = false;
                if (listener != null) listener.onEdited();
            }
            invalidate();
            return;
        }

        if (l.isCollision()) {
            boolean any = false;
            for (int y = y0; y <= y1; y++)
                for (int x = x0; x <= x1; x++)
                    if (!"1".equals(l.get(x, y, doc.width, doc.height))) any = true;
            if (!any) { invalidate(); return; }
            ensureEditStart();
            for (int y = y0; y <= y1; y++)
                for (int x = x0; x <= x1; x++)
                    l.set(x, y, doc.width, doc.height, "1");
            editStarted = false;
            if (listener != null) listener.onEdited();
            invalidate();
            return;
        }

        if (sel == null || sel.id.isEmpty()) {
            if (listener != null) listener.onStatus(Tr.t("tm_hint_pick_tile", "Elige una tesela de la paleta"));
            invalidate();
            return;
        }
        boolean any = false;
        for (int y = y0; y <= y1; y++)
            for (int x = x0; x <= x1; x++)
                if (!sel.id.equals(l.get(x, y, doc.width, doc.height))) any = true;
        if (!any) { invalidate(); return; }
        ensureEditStart();
        for (int y = y0; y <= y1; y++)
            for (int x = x0; x <= x1; x++)
                l.set(x, y, doc.width, doc.height, sel.id);
        editStarted = false;
        if (listener != null) listener.onEdited();
        invalidate();
    }

    // ---------------------------------------------------------------- selection / move

    private void clearSelection() {
        selCells.clear();
        moveOrig.clear();
        movePlaced.clear();
        selObj = null;
        selectingObject = false;
        curDx = curDy = 0;
        invalidate();
    }

    private static long key(int x, int y) {
        return (((long) y) << 32) | (x & 0xffffffffL);
    }

    private static int keyX(long k) { return (int) k; }

    private static int keyY(long k) { return (int) (k >> 32); }

    private void startSelect(int col, int row) {
        if (doc == null) return;
        clearSelection();
        editStarted = false;
        dragStartCol = clampCellX(col);
        dragStartRow = clampCellY(row);
        if (col < 0 || row < 0 || col >= doc.width || row >= doc.height) { invalidate(); return; }
        TileObject o = doc.objectAt(col, row);
        if (o != null) {
            selObj = o;
            selObjStartX = o.x;
            selObjStartY = o.y;
            selectingObject = true;
            mode = MODE_SELECT;
            invalidate();
            return;
        }
        TileLayer l = doc.layer(activeLayer);
        if (l == null || !l.isTiles()) { mode = MODE_SELECT; invalidate(); return; }
        String id = l.get(col, row, doc.width, doc.height);
        if (id.isEmpty()) { mode = MODE_SELECT; invalidate(); return; }
        ArrayDeque<Integer> q = new ArrayDeque<>();
        HashSet<Integer> seen = new HashSet<>();
        q.add(row * doc.width + col);
        seen.add(row * doc.width + col);
        selMinX = selMaxX = col;
        selMinY = selMaxY = row;
        while (!q.isEmpty()) {
            int idx = q.poll();
            int x = idx % doc.width, y = idx / doc.width;
            if (!id.equals(l.get(x, y, doc.width, doc.height))) continue;
            long k = key(x, y);
            if (moveOrig.containsKey(k)) continue;
            moveOrig.put(k, id);
            selCells.add(k);
            if (x < selMinX) selMinX = x;
            if (x > selMaxX) selMaxX = x;
            if (y < selMinY) selMinY = y;
            if (y > selMaxY) selMaxY = y;
            int[][] nb = {{x + 1, y}, {x - 1, y}, {x, y + 1}, {x, y - 1}};
            for (int[] p : nb) {
                if (p[0] < 0 || p[1] < 0 || p[0] >= doc.width || p[1] >= doc.height) continue;
                int ni = p[1] * doc.width + p[0];
                if (seen.contains(ni)) continue;
                if (id.equals(l.get(p[0], p[1], doc.width, doc.height))) {
                    seen.add(ni);
                    q.add(ni);
                }
            }
        }
        selectingObject = false;
        mode = MODE_SELECT;
        invalidate();
    }

    private void moveSelect(int col, int row) {
        if (doc == null) return;
        int cCol = clampCellX(col), cRow = clampCellY(row);
        int dx = cCol - dragStartCol, dy = cRow - dragStartRow;
        if (selectingObject && selObj != null) {
            if (dx == curDx && dy == curDy) return;
            int nx = clamp(selObjStartX + dx, 0, doc.width - 1);
            int ny = clamp(selObjStartY + dy, 0, doc.height - 1);
            if (nx == selObj.x && ny == selObj.y) return;
            ensureEditStart();
            selObj.x = nx;
            selObj.y = ny;
            curDx = dx;
            curDy = dy;
            invalidate();
            return;
        }
        if (moveOrig.isEmpty()) return;
        TileLayer l = doc.layer(activeLayer);
        if (l == null || !l.isTiles()) return;
        int minDx = -selMinX, maxDx = doc.width - 1 - selMaxX;
        int minDy = -selMinY, maxDy = doc.height - 1 - selMaxY;
        dx = Math.max(minDx, Math.min(maxDx, dx));
        dy = Math.max(minDy, Math.min(maxDy, dy));
        if (dx == curDx && dy == curDy) return;
        ensureEditStart();
        for (long k : movePlaced) l.set(keyX(k), keyY(k), doc.width, doc.height, "");
        movePlaced.clear();
        selCells.clear();
        for (HashMap.Entry<Long, String> en : moveOrig.entrySet()) {
            int nx = keyX(en.getKey()) + dx;
            int ny = keyY(en.getKey()) + dy;
            l.set(nx, ny, doc.width, doc.height, en.getValue());
            long nk = key(nx, ny);
            movePlaced.add(nk);
            selCells.add(nk);
        }
        curDx = dx;
        curDy = dy;
        invalidate();
    }

    private void finishSelect() {
        if (editStarted) {
            editStarted = false;
            if (listener != null) listener.onEdited();
        }
        moveOrig.clear();
        movePlaced.clear();
        selectingObject = false;
        selObj = null;
        invalidate();
    }

    // ---------------------------------------------------------------- coordinate helpers

    private float dp(float v) {
        return v * getResources().getDisplayMetrics().density;
    }

    private float sp(float v) {
        return v * getResources().getDisplayMetrics().scaledDensity;
    }

    private static float clamp(float v, float lo, float hi) {
        return Math.max(lo, Math.min(hi, v));
    }

    private static int clamp(int v, int lo, int hi) {
        return Math.max(lo, Math.min(hi, v));
    }

    private int cellX(float sx) {
        if (doc == null || scale <= 0) return -1;
        return (int) Math.floor((sx - originX) / (scale * doc.tileW));
    }

    private int cellY(float sy) {
        if (doc == null || scale <= 0) return -1;
        return (int) Math.floor((sy - originY) / (scale * doc.tileH));
    }

    private int clampCellX(int x) {
        return doc == null ? 0 : Math.max(0, Math.min(doc.width - 1, x));
    }

    private int clampCellY(int y) {
        return doc == null ? 0 : Math.max(0, Math.min(doc.height - 1, y));
    }

    private float mapScreenW() { return doc == null ? 0 : doc.width * doc.tileW * scale; }

    private float mapScreenH() { return doc == null ? 0 : doc.height * doc.tileH * scale; }

    private float cellScreenX(int x) { return originX + x * doc.tileW * scale; }

    private float cellScreenY(int y) { return originY + y * doc.tileH * scale; }

    private float cellScreenW() { return doc.tileW * scale; }

    private float cellScreenH() { return doc.tileH * scale; }

    @Override
    protected void onSizeChanged(int w, int h, int oldw, int oldh) {
        super.onSizeChanged(w, h, oldw, oldh);
        if (fitPending && w > 0 && h > 0) fit();
    }

    @Override
    protected void onDetachedFromWindow() {
        super.onDetachedFromWindow();
        previewScheduled = false;
        removeCallbacks(frameRunnable);
    }

    @Override
    protected void onAttachedToWindow() {
        super.onAttachedToWindow();
        if (preview && !previewScheduled) {
            previewScheduled = true;
            previewLastNs = System.nanoTime();
            postOnAnimation(frameRunnable);
        }
    }

    // ---------------------------------------------------------------- drawing

    private static int parseColor(String s, int fallback) {
        try {
            String c = s == null ? "" : s.trim();
            if (!c.startsWith("#")) c = "#" + c;
            return Color.parseColor(c);
        } catch (Throwable t) {
            return fallback;
        }
    }

    private int roleColor(String role) {
        switch (role == null ? "" : role) {
            case "player": return 0xFF42E6A0;
            case "enemy": return 0xFFFF6B6B;
            case "chest": return 0xFFFFC857;
            case "flag": return 0xFF57A0FF;
            case "item": return 0xFFE879F9;
            case "spawn": return 0xFF3DD6F5;
            default: return 0xFFAEB3BA;
        }
    }

    @Override
    protected void onDraw(Canvas canvas) {
        super.onDraw(canvas);
        canvas.drawColor(0xFF101418);
        if (doc == null) {
            textPaint.setTextAlign(Paint.Align.CENTER);
            textPaint.setTextSize(sp(13));
            textPaint.setColor(0xFF7D838C);
            canvas.drawText(Tr.t("tm_no_map", "Crea o abre un mapa para empezar"), getWidth() * 0.5f, getHeight() * 0.5f, textPaint);
            return;
        }
        if (fitPending) fit();
        float mapW = mapScreenW(), mapH = mapScreenH();
        RectF mapRect = new RectF(originX, originY, originX + mapW, originY + mapH);

        // map background
        shapePaint.setStyle(Paint.Style.FILL);
        shapePaint.setColor(parseColor(doc.background, 0xFF1B3A42));
        canvas.drawRect(mapRect, shapePaint);

        // tile layers
        if (doc.layers != null) {
            for (TileLayer l : doc.layers) {
                if (l == null || !l.isTiles() || !l.visible) continue;
                drawTileLayer(canvas, l);
            }
        }

        // collision overlay
        if (!preview && TileMapDoc.L_COLLISION.equals(activeLayer)) drawCollision(canvas);

        // objects
        ArrayList<TileObject> objs = doc.objects();
        for (int i = 0; i < objs.size(); i++) {
            TileObject o = objs.get(i);
            if (o == null) continue;
            if (preview) {
                if (o == previewPlayerObject) continue;
                if (collected.contains(i) && "item".equals(o.role)) continue;
            }
            boolean selected = !preview && selObj == o;
            drawObject(canvas, o, selected);
        }

        if (!preview) {
            drawGrid(canvas, mapRect);
            drawSelection(canvas);
            drawRectPreview(canvas);
            drawLabels(canvas);
        } else {
            drawPreview(canvas);
        }

        // map border
        linePaint.setStyle(Paint.Style.STROKE);
        linePaint.setStrokeWidth(Math.max(1f, dp(1.5f)));
        linePaint.setColor(0xCC49C7D4);
        canvas.drawRect(mapRect, linePaint);
        if (dragHover && !preview) {
            linePaint.setStrokeWidth(Math.max(2f, dp(2f)));
            linePaint.setColor(0xFF42E6A0);
            canvas.drawRect(mapRect, linePaint);
            shapePaint.setStyle(Paint.Style.FILL);
            shapePaint.setColor(0x1542E6A0);
            canvas.drawRect(mapRect, shapePaint);
        }
    }

    private void drawTileLayer(Canvas canvas, TileLayer l) {
        if (palette == null || l.data == null) return;
        int w = doc.width, h = doc.height;
        float cw = cellScreenW(), ch = cellScreenH();
        if (cw < 1.5f || ch < 1.5f) return;
        int startCol = Math.max(0, (int) Math.floor(-originX / cw));
        int endCol = Math.min(w - 1, (int) Math.floor((getWidth() - originX) / cw));
        int startRow = Math.max(0, (int) Math.floor(-originY / ch));
        int endRow = Math.min(h - 1, (int) Math.floor((getHeight() - originY) / ch));
        for (int y = startRow; y <= endRow; y++) {
            for (int x = startCol; x <= endCol; x++) {
                String id = l.get(x, y, w, h);
                if (id.isEmpty()) continue;
                TileAsset a = palette.find(id);
                if (a == null) continue;
                int variant = a.autotile ? doc.autotileMask(l, x, y, id) : -1;
                Bitmap bmp = TileMapIO.regionBitmap(projectPath, a, variant);
                float dx = cellScreenX(x), dy = cellScreenY(y);
                RectF dst = new RectF(dx, dy, dx + cw + 0.6f, dy + ch + 0.6f);
                if (bmp != null) {
                    Rect src = new Rect(0, 0, bmp.getWidth(), bmp.getHeight());
                    canvas.drawBitmap(bmp, src, dst, tilePaint);
                } else {
                    shapePaint.setColor(0xFF2A3138);
                    canvas.drawRect(dst, shapePaint);
                    linePaint.setStyle(Paint.Style.STROKE);
                    linePaint.setStrokeWidth(1f);
                    linePaint.setColor(0x66FF8A80);
                    canvas.drawRect(dst, linePaint);
                }
            }
        }
    }

    private void drawCollision(Canvas canvas) {
        TileLayer col = doc.layer(TileMapDoc.L_COLLISION);
        float cw = cellScreenW(), ch = cellScreenH();
        int startCol = Math.max(0, (int) Math.floor(-originX / cw));
        int endCol = Math.min(doc.width - 1, (int) Math.floor((getWidth() - originX) / cw));
        int startRow = Math.max(0, (int) Math.floor(-originY / ch));
        int endRow = Math.min(doc.height - 1, (int) Math.floor((getHeight() - originY) / ch));
        boolean[] solid = doc.solidGrid(palette);
        for (int y = startRow; y <= endRow; y++) {
            for (int x = startCol; x <= endCol; x++) {
                boolean man = col != null && "1".equals(col.get(x, y, doc.width, doc.height));
                boolean eff = solid[y * doc.width + x];
                if (!man && !eff) continue;
                float dx = cellScreenX(x), dy = cellScreenY(y);
                RectF r = new RectF(dx, dy, dx + cw, dy + ch);
                if (man) {
                    shapePaint.setColor(0x88FFB74D);
                    canvas.drawRect(r, shapePaint);
                    linePaint.setStyle(Paint.Style.STROKE);
                    linePaint.setStrokeWidth(Math.max(1f, dp(1f)));
                    linePaint.setColor(0xFFFFB74D);
                    canvas.drawRect(r, linePaint);
                } else {
                    shapePaint.setColor(0x55FF5252);
                    canvas.drawRect(r, shapePaint);
                    canvas.save();
                    canvas.clipRect(r);
                    linePaint.setStyle(Paint.Style.STROKE);
                    linePaint.setStrokeWidth(Math.max(1f, dp(0.8f)));
                    linePaint.setColor(0x88FF5252);
                    for (float d = -r.height(); d < r.width(); d += dp(5f))
                        canvas.drawLine(r.left + d, r.bottom, r.left + d + r.height(), r.top, linePaint);
                    canvas.restore();
                }
            }
        }
    }

    private void drawObject(Canvas canvas, TileObject o, boolean selected) {
        float dx = cellScreenX(o.x), dy = cellScreenY(o.y);
        float cw = cellScreenW(), ch = cellScreenH();
        RectF dst = new RectF(dx, dy, dx + cw + 0.5f, dy + ch + 0.5f);
        TileAsset a = palette == null ? null : palette.find(o.assetId);
        Bitmap bmp = a == null ? null : TileMapIO.regionBitmap(projectPath, a, -1);
        String role = o.role == null || o.role.isEmpty() ? (a != null ? a.role : "") : o.role;
        if (bmp != null) {
            Rect src = new Rect(0, 0, bmp.getWidth(), bmp.getHeight());
            canvas.drawBitmap(bmp, src, dst, tilePaint);
        } else {
            shapePaint.setStyle(Paint.Style.FILL);
            int rc = roleColor(role);
            shapePaint.setColor((rc & 0x00FFFFFF) | 0x55000000);
            canvas.drawRoundRect(new RectF(dx + 2, dy + 2, dx + cw - 2, dy + ch - 2), dp(3), dp(3), shapePaint);
            textPaint.setTextAlign(Paint.Align.CENTER);
            textPaint.setTextSize(sp(9));
            textPaint.setColor(0xFFFFFFFF);
            textPaint.setTypeface(Typeface.DEFAULT_BOLD);
            String letter = role.isEmpty() ? "?" : role.substring(0, 1).toUpperCase(Locale.ROOT);
            canvas.drawText(letter, dx + cw * 0.5f, dy + ch * 0.5f + sp(3.2f), textPaint);
            textPaint.setTypeface(Typeface.DEFAULT);
        }
        // role marker dot
        shapePaint.setColor(roleColor(role));
        if (!role.isEmpty()) canvas.drawCircle(dx + cw - dp(3.5f), dy + dp(3.5f), Math.max(1.5f, dp(2f)), shapePaint);
        linePaint.setStyle(Paint.Style.STROKE);
        if (selected) {
            linePaint.setStrokeWidth(Math.max(2f, dp(2f)));
            linePaint.setColor(0xFF42E6A0);
            canvas.drawRect(dst, linePaint);
            shapePaint.setColor(0x3342E6A0);
            shapePaint.setStyle(Paint.Style.FILL);
            canvas.drawRect(dst, shapePaint);
        } else {
            linePaint.setStrokeWidth(Math.max(1f, dp(0.8f)));
            linePaint.setColor((roleColor(role) & 0x00FFFFFF) | 0x99000000);
            canvas.drawRect(dst, linePaint);
        }
    }

    private void drawGrid(Canvas canvas, RectF mapRect) {
        if (doc == null) return;
        float cw = cellScreenW(), ch = cellScreenH();
        if (cw >= dp(3f) && ch >= dp(3f)) {
            canvas.save();
            canvas.clipRect(mapRect);
            float w = doc.width * cw, h = doc.height * ch;
            for (int x = 0; x <= doc.width; x++) {
                boolean major = x % 4 == 0;
                linePaint.setStyle(Paint.Style.STROKE);
                linePaint.setStrokeWidth(major ? Math.max(1f, dp(0.9f)) : Math.max(0.5f, dp(0.55f)));
                linePaint.setColor(major ? 0x4D7FE3EA : 0x267FE3EA);
                float sx = originX + x * cw;
                canvas.drawLine(sx, originY, sx, originY + h, linePaint);
            }
            for (int y = 0; y <= doc.height; y++) {
                boolean major = y % 4 == 0;
                linePaint.setStyle(Paint.Style.STROKE);
                linePaint.setStrokeWidth(major ? Math.max(1f, dp(0.9f)) : Math.max(0.5f, dp(0.55f)));
                linePaint.setColor(major ? 0x4D7FE3EA : 0x267FE3EA);
                float sy = originY + y * ch;
                canvas.drawLine(originX, sy, originX + w, sy, linePaint);
            }
            canvas.restore();
        }
    }

    private void drawLabels(Canvas canvas) {
        if (doc == null) return;
        float cw = cellScreenW(), ch = cellScreenH();
        int stepX = cw >= dp(16f) ? 1 : cw >= dp(8f) ? 2 : cw >= dp(4f) ? 4 : 8;
        int stepY = ch >= dp(13f) ? 1 : ch >= dp(7f) ? 2 : 4;
        if (cw < dp(2f) && ch < dp(2f)) return;
        textPaint.setTextAlign(Paint.Align.CENTER);
        textPaint.setTextSize(sp(8.5f));
        textPaint.setColor(0xCCB8F4F7);
        textPaint.setTypeface(Typeface.DEFAULT);
        float labelTopY = originY - dp(5f);
        boolean topInside = labelTopY < sp(8f);
        float ty = topInside ? originY + sp(9f) : labelTopY;
        int startCol = Math.max(0, (int) Math.floor((-originX + dp(12f)) / cw));
        int endCol = Math.min(doc.width - 1, (int) Math.floor((getWidth() - originX - dp(12f)) / cw));
        for (int x = startCol; x <= endCol; x += stepX) {
            float sx = originX + (x + 0.5f) * cw;
            canvas.drawText(String.valueOf(x), sx, ty, textPaint);
        }
        boolean leftInside = originX < dp(22f);
        if (leftInside) textPaint.setTextAlign(Paint.Align.LEFT);
        else textPaint.setTextAlign(Paint.Align.RIGHT);
        float lx = leftInside ? originX + dp(2f) : originX - dp(4f);
        int startRow = Math.max(0, (int) Math.floor((-originY + dp(10f)) / ch));
        int endRow = Math.min(doc.height - 1, (int) Math.floor((getHeight() - originY) / ch));
        for (int y = startRow; y <= endRow; y += stepY) {
            if (ch < dp(10f) && stepY == 1) continue;
            float sy = originY + (y + 0.5f) * ch + sp(3f);
            canvas.drawText(String.valueOf(y), lx, sy, textPaint);
        }
    }

    private void drawSelection(Canvas canvas) {
        if (selCells == null || selCells.isEmpty()) return;
        float cw = cellScreenW(), ch = cellScreenH();
        for (long k : selCells) {
            int x = keyX(k), y = keyY(k);
            float dx = cellScreenX(x), dy = cellScreenY(y);
            RectF r = new RectF(dx, dy, dx + cw, dy + ch);
            shapePaint.setStyle(Paint.Style.FILL);
            shapePaint.setColor(0x3342E6A0);
            canvas.drawRect(r, shapePaint);
            linePaint.setStyle(Paint.Style.STROKE);
            linePaint.setStrokeWidth(Math.max(1.2f, dp(1.2f)));
            linePaint.setColor(0xFF42E6A0);
            canvas.drawRect(r, linePaint);
        }
    }

    private void drawRectPreview(Canvas canvas) {
        if (mode != MODE_RECT || rectX0 < 0) return;
        int x0 = Math.min(rectX0, rectX1), x1 = Math.max(rectX0, rectX1);
        int y0 = Math.min(rectY0, rectY1), y1 = Math.max(rectY0, rectY1);
        float cw = cellScreenW(), ch = cellScreenH();
        RectF r = new RectF(cellScreenX(x0), cellScreenY(y0), cellScreenX(x1) + cw, cellScreenY(y1) + ch);
        shapePaint.setStyle(Paint.Style.FILL);
        shapePaint.setColor(0x3357A0FF);
        canvas.drawRect(r, shapePaint);
        linePaint.setStyle(Paint.Style.STROKE);
        linePaint.setStrokeWidth(Math.max(1.5f, dp(1.5f)));
        linePaint.setColor(0xFF57A0FF);
        canvas.drawRect(r, linePaint);
    }

    private void drawPreview(Canvas canvas) {
        if (doc == null) return;
        float mapPxH = doc.height * doc.tileH;
        // player
        float left = originX + playerX * scale;
        float top = originY + (mapPxH - (playerY + playerH)) * scale;
        float w = playerW * scale, h = playerH * scale;
        RectF dst = new RectF(left, top, left + w, top + h);
        Bitmap bmp = previewPlayerAsset == null ? null : TileMapIO.regionBitmap(projectPath, previewPlayerAsset, -1);
        if (bmp != null) {
            Rect src = new Rect(0, 0, bmp.getWidth(), bmp.getHeight());
            canvas.drawBitmap(bmp, src, dst, tilePaint);
        } else {
            shapePaint.setStyle(Paint.Style.FILL);
            shapePaint.setColor(0xFF42E6A0);
            canvas.drawRoundRect(dst, dp(3), dp(3), shapePaint);
            textPaint.setTextAlign(Paint.Align.CENTER);
            textPaint.setTextSize(sp(10));
            textPaint.setColor(0xFF08301F);
            textPaint.setTypeface(Typeface.DEFAULT_BOLD);
            canvas.drawText("P", dst.centerX(), dst.centerY() + sp(3.5f), textPaint);
            textPaint.setTypeface(Typeface.DEFAULT);
        }
        if (previewWon) {
            float mx = originX, my = originY, mw = mapScreenW(), mh = mapScreenH();
            shapePaint.setStyle(Paint.Style.FILL);
            shapePaint.setColor(0xB8000000);
            canvas.drawRect(mx, my, mx + mw, my + mh, shapePaint);
            textPaint.setTextAlign(Paint.Align.CENTER);
            textPaint.setColor(0xFF42E6A0);
            textPaint.setTypeface(Typeface.DEFAULT_BOLD);
            textPaint.setTextSize(Math.max(sp(14), Math.min(sp(24), mw / 14f)));
            canvas.drawText(Tr.t("tm_preview_win", "¡Nivel completado!"), mx + mw * 0.5f, my + mh * 0.5f, textPaint);
            textPaint.setTextSize(sp(10.5f));
            textPaint.setColor(0xFFE6E8EB);
            canvas.drawText(Tr.t("tm_preview_win_hint", "Pulsa Salir para seguir editando"), mx + mw * 0.5f, my + mh * 0.5f + sp(20), textPaint);
            textPaint.setTypeface(Typeface.DEFAULT);
        }
    }
}
