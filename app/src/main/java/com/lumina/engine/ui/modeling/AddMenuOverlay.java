package com.lumina.engine.ui.modeling;

import android.content.Context;
import android.graphics.Typeface;
import android.text.Editable;
import android.text.TextUtils;
import android.text.TextWatcher;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.inputmethod.EditorInfo;
import android.view.inputmethod.InputMethodManager;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import com.lumina.engine.R;
import com.lumina.engine.ui.Tr;
import com.lumina.engine.ui.Ui;

import java.text.Normalizer;
import java.util.ArrayList;
import java.util.Locale;

/**
 * Modal Add menu overlay: search on top, icon categories on the left and compact object rows on
 * the right. Categories that are planned for later phases are listed with a "soon" tag.
 */
final class AddMenuOverlay extends FrameLayout {
    interface Listener {
        void onAdd(StudioPrimitive primitive, String title);
        void onDismissed();
    }

    private static final class Entry {
        final String title;
        final int icon;
        final int color;
        final StudioPrimitive primitive;
        final boolean available;
        String search;

        Entry(String title, int icon, int color, StudioPrimitive primitive, boolean available, String keywords) {
            this.title = title;
            this.icon = icon;
            this.color = color;
            this.primitive = primitive;
            this.available = available;
            this.search = keywords == null ? "" : keywords;
        }
    }

    private static final class Category {
        final String key;
        final String title;
        final int icon;
        final int color;
        final ArrayList<Entry> entries = new ArrayList<>();
        boolean allSoon = true;

        Category(String key, String title, int icon, int color) {
            this.key = key;
            this.title = title;
            this.icon = icon;
            this.color = color;
        }
    }

    private static final class CategoryRow {
        final LinearLayout root;
        final View selectionBar;
        final ImageView icon;
        final TextView title;
        final ImageView chevron;

        CategoryRow(LinearLayout root, View selectionBar, ImageView icon, TextView title, ImageView chevron) {
            this.root = root;
            this.selectionBar = selectionBar;
            this.icon = icon;
            this.title = title;
            this.chevron = chevron;
        }
    }

    private final Context c;
    private final Listener listener;
    private final ArrayList<Category> categories = new ArrayList<>();
    private final ArrayList<CategoryRow> categoryRows = new ArrayList<>();
    private Category selectedCategory;

    private final LinearLayout card;
    private EditText search;
    private ImageView clearButton;
    private LinearLayout categoryList;
    private LinearLayout itemsList;
    private ScrollView itemsScroll;
    private TextView rightTitle;
    private TextView rightBadge;
    private boolean closing;

    AddMenuOverlay(Context context, Listener listener) {
        super(context);
        this.c = context;
        this.listener = listener;
        setClickable(true);
        setFocusable(true);
        setBackgroundColor(0xB8000000);
        setOnClickListener(v -> close());

        buildCategories();
        selectedCategory = categories.get(0);

        card = new LinearLayout(c);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setBackground(Ui.rounded(Ui.SURFACE, Ui.dp(c, 14), Ui.BORDER, Math.max(1, Ui.dp(c, 1))));
        card.setElevation(Ui.dp(c, 14));
        card.setClickable(true);
        card.setOnClickListener(v -> { /* consume taps inside the menu */ });
        FrameLayout.LayoutParams cardLp = new FrameLayout.LayoutParams(
                Ui.dp(c, 600), Ui.dp(c, 460), Gravity.CENTER);
        card.setLayoutParams(cardLp);
        addView(card);

        buildSearchRow();
        card.addView(Ui.divider(c), Ui.matchWrap());
        buildBody();
        renderCategoryList();
        updateCategorySelection();
        renderRight();

        setAlpha(0f);
        post(() -> {
            if (closing) return;
            animate().alpha(1f).setDuration(140).start();
            card.setScaleX(0.97f);
            card.setScaleY(0.97f);
            card.animate().scaleX(1f).scaleY(1f).setDuration(150).start();
        });
    }

    @Override
    protected void onSizeChanged(int w, int h, int oldw, int oldh) {
        super.onSizeChanged(w, h, oldw, oldh);
        if (w <= 0 || h <= 0) return;
        int margin = Ui.dp(c, 12);
        int cw = Math.min(Ui.dp(c, 620), Math.max(0, w - margin * 2));
        int ch = Math.min(Ui.dp(c, 500), Math.max(0, h - margin * 2));
        ViewGroup.LayoutParams lp = card.getLayoutParams();
        if (lp.width != cw || lp.height != ch) {
            lp.width = cw;
            lp.height = ch;
            card.setLayoutParams(lp);
        }
    }

    /** Animates the menu away; the activity removes the view once {@link Listener#onDismissed()} fires. */
    void close() {
        if (closing) return;
        closing = true;
        hideKeyboard();
        animate().alpha(0f).setDuration(110).withEndAction(() -> {
            if (listener != null) listener.onDismissed();
        }).start();
    }

    boolean isClosing() {
        return closing;
    }

    private void hideKeyboard() {
        try {
            InputMethodManager imm = (InputMethodManager) getContext().getSystemService(Context.INPUT_METHOD_SERVICE);
            if (imm != null) imm.hideSoftInputFromWindow(getWindowToken(), 0);
            if (search != null) search.clearFocus();
        } catch (Throwable ignored) {}
    }

    // ------------------------------------------------------------ catalog

    private void buildCategories() {
        Category mesh = new Category("mesh", Tr.t("studio_cat_mesh", "Malla"), R.drawable.ic_lumina_cube, Ui.ACCENT);
        addActive(mesh, StudioPrimitive.PLANE, R.drawable.ic_lumina_square, "Plano", "Plane");
        addActive(mesh, StudioPrimitive.CUBE, R.drawable.ic_lumina_cube, "Cubo", "Cube");
        addActive(mesh, StudioPrimitive.CIRCLE, R.drawable.ic_lumina_circle, "Círculo", "Circle");
        addActive(mesh, StudioPrimitive.UV_SPHERE, R.drawable.ic_lumina_sphere, "Esfera UV", "UV Sphere");
        addActive(mesh, StudioPrimitive.ICO_SPHERE, R.drawable.ic_lumina_sphere, "Icoesfera", "Ico Sphere");
        addActive(mesh, StudioPrimitive.CYLINDER, R.drawable.ic_lumina_cylinder, "Cilindro", "Cylinder");
        addActive(mesh, StudioPrimitive.CONE, R.drawable.ic_lumina_cylinder, "Cono", "Cone");
        addActive(mesh, StudioPrimitive.TORUS, R.drawable.ic_lumina_circle, "Toro", "Torus");
        addActive(mesh, StudioPrimitive.GRID, R.drawable.ic_lumina_grid, "Rejilla", "Grid");
        categories.add(mesh);

        Category curve = new Category("curve", Tr.t("studio_cat_curve", "Curva"), R.drawable.ic_lumina_edit, 0xFFE0A35A);
        addSoon(curve, R.drawable.ic_lumina_edit, 0xFFE0A35A, "Bézier", "Bezier", "bezier bezier curve curva");
        addSoon(curve, R.drawable.ic_lumina_edit, 0xFFE0A35A, "NURBS", "NURBS", "nurbs curve curva");
        addSoon(curve, R.drawable.ic_lumina_edit, 0xFFE0A35A, "Camino", "Path", "path camino curve curva");
        categories.add(curve);

        Category surface = new Category("surface", Tr.t("studio_cat_surface", "Superficie"), R.drawable.ic_lumina_layers, 0xFF62C4B2);
        addSoon(surface, R.drawable.ic_lumina_layers, 0xFF62C4B2, "NURBS", "NURBS", "nurbs surface superficie");
        addSoon(surface, R.drawable.ic_lumina_sphere, 0xFF62C4B2, "Esfera", "Sphere", "sphere esfera surface superficie");
        addSoon(surface, R.drawable.ic_lumina_square, 0xFF62C4B2, "Plano", "Plane", "plane plano surface superficie");
        categories.add(surface);

        Category metaball = new Category("metaball", Tr.t("studio_cat_metaball", "Metabola"), R.drawable.ic_lumina_sphere, 0xFFB983E6);
        addSoon(metaball, R.drawable.ic_lumina_sphere, 0xFFB983E6, "Esfera", "Sphere", "sphere esfera metaball metabola");
        addSoon(metaball, R.drawable.ic_lumina_cylinder, 0xFFB983E6, "Cápsula", "Capsule", "capsule capsula metaball metabola");
        addSoon(metaball, R.drawable.ic_lumina_square, 0xFFB983E6, "Plano", "Plane", "plane plano metaball metabola");
        categories.add(metaball);

        Category text = new Category("text", Tr.t("studio_cat_text", "Texto"), R.drawable.ic_lumina_font, 0xFFE0C062);
        addSoon(text, R.drawable.ic_lumina_font, 0xFFE0C062, "Texto 3D", "3D Text", "3d text texto letra");
        categories.add(text);

        Category volume = new Category("volume", Tr.t("studio_cat_volume", "Volumen"), R.drawable.ic_lumina_blocks, 0xFF7BC4E0);
        addSoon(volume, R.drawable.ic_lumina_blocks, 0xFF7BC4E0, "Vacío", "Empty Volume", "volume volumen vacio vacio volumetrico");
        addSoon(volume, R.drawable.ic_lumina_sphere, 0xFF7BC4E0, "Nube de puntos", "Point Cloud", "point cloud nube puntos volume volumen");
        categories.add(volume);

        Category empty = new Category("empty", Tr.t("studio_cat_empty", "Vacío"), R.drawable.ic_lumina_plan, 0xFF9AAABD);
        addSoon(empty, R.drawable.ic_lumina_move, 0xFF9AAABD, "Eje", "Axis", "axis eje empty vacio");
        addSoon(empty, R.drawable.ic_lumina_arrow_up, 0xFF9AAABD, "Flecha", "Arrow", "arrow flecha empty vacio");
        addSoon(empty, R.drawable.ic_lumina_circle, 0xFF9AAABD, "Esfera vacía", "Empty Sphere", "empty sphere esfera vacia");
        categories.add(empty);

        Category armature = new Category("armature", Tr.t("studio_cat_armature", "Esqueleto"), R.drawable.ic_lumina_joint, 0xFFE07070);
        addSoon(armature, R.drawable.ic_lumina_joint, 0xFFE07070, "Hueso", "Bone", "bone hueso armature esqueleto");
        addSoon(armature, R.drawable.ic_lumina_link, 0xFFE07070, "Cadena", "Chain", "chain cadena armature esqueleto");
        categories.add(armature);

        Category lattice = new Category("lattice", Tr.t("studio_cat_lattice", "Trama"), R.drawable.ic_lumina_grid, 0xFF62C4B2);
        addSoon(lattice, R.drawable.ic_lumina_grid, 0xFF62C4B2, "Trama cúbica", "Lattice Cube", "lattice trama cubo deform");
        categories.add(lattice);

        Category camera = new Category("camera", Tr.t("studio_cat_camera", "Cámara"), R.drawable.ic_lumina_camera, 0xFFB0BEC5);
        addSoon(camera, R.drawable.ic_lumina_camera, 0xFFB0BEC5, "Cámara", "Camera", "camera camara vista");
        categories.add(camera);

        Category light = new Category("light", Tr.t("studio_cat_light", "Luz"), R.drawable.ic_lumina_light, 0xFFFFD54F);
        addSoon(light, R.drawable.ic_lumina_light, 0xFFFFD54F, "Luz de punto", "Point Light", "point light luz punto");
        addSoon(light, R.drawable.ic_lumina_light, 0xFFFFD54F, "Sol", "Sun", "sun sol luz light");
        addSoon(light, R.drawable.ic_lumina_light, 0xFFFFD54F, "Luz de área", "Area Light", "area light luz area");
        categories.add(light);
    }

    private void addActive(Category cat, StudioPrimitive primitive, int icon, String titleDef, String en) {
        String title = Tr.t("studio_prim_" + primitive.id, titleDef);
        cat.allSoon = false;
        addEntry(cat, new Entry(title, icon, primitive.color, primitive, true, primitive.keywords + " " + en));
    }

    private void addSoon(Category cat, int icon, int color, String titleDef, String en, String keywords) {
        String title = Tr.t("studio_soon_" + norm(en).replace(' ', '_'), titleDef);
        addEntry(cat, new Entry(title, icon, color, null, false, keywords + " " + en));
    }

    private void addEntry(Category cat, Entry entry) {
        entry.search = norm(cat.title + " " + entry.title + " " + entry.search + (entry.available ? "" : " pronto soon"));
        cat.entries.add(entry);
    }

    private static String norm(String s) {
        if (s == null) return "";
        String n = Normalizer.normalize(s, Normalizer.Form.NFD).replaceAll("\\p{InCombiningDiacriticalMarks}+", "");
        return n.toLowerCase(Locale.ROOT);
    }

    private static boolean matches(Entry entry, String query) {
        if (query.isEmpty()) return true;
        for (String token : query.split("\\s+")) {
            if (!entry.search.contains(token)) return false;
        }
        return true;
    }

    // ------------------------------------------------------------ layout

    private void buildSearchRow() {
        LinearLayout row = Ui.row(c);
        row.setPadding(Ui.dp(c, 12), 0, Ui.dp(c, 6), 0);
        row.setMinimumHeight(Ui.dp(c, 50));
        row.addView(Ui.smallIcon(c, R.drawable.ic_lumina_search, Ui.TEXT_3, 19));

        search = new EditText(c);
        search.setHint(Tr.t("studio_search", "Buscar..."));
        search.setTextColor(Ui.TEXT);
        search.setHintTextColor(Ui.TEXT_3);
        search.setTextSize(14.5f);
        search.setSingleLine(true);
        search.setBackground(null);
        search.setPadding(Ui.dp(c, 9), Ui.dp(c, 10), Ui.dp(c, 6), Ui.dp(c, 10));
        search.setInputType(android.text.InputType.TYPE_CLASS_TEXT | android.text.InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS);
        search.setImeOptions(EditorInfo.IME_ACTION_SEARCH | EditorInfo.IME_FLAG_NO_EXTRACT_UI);
        row.addView(search, Ui.weight(1));

        clearButton = Ui.iconButton(c, R.drawable.ic_lumina_close, Tr.t("studio_clear_search", "Clear search"), v -> {
            search.setText("");
        });
        int size = Ui.dp(c, 32);
        clearButton.setLayoutParams(new LinearLayout.LayoutParams(size, size));
        int pad = Ui.dp(c, 7);
        clearButton.setPadding(pad, pad, pad, pad);
        clearButton.setImageTintList(android.content.res.ColorStateList.valueOf(Ui.TEXT_3));
        clearButton.setBackground(Ui.ripple(0, Ui.dp(c, 16)));
        clearButton.setVisibility(GONE);
        row.addView(clearButton);

        search.addTextChangedListener(new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s, int start, int count, int after) {}
            @Override public void onTextChanged(CharSequence s, int start, int before, int count) {}
            @Override public void afterTextChanged(Editable s) {
                clearButton.setVisibility(s.length() == 0 ? GONE : VISIBLE);
                renderRight();
                if (itemsScroll != null) itemsScroll.scrollTo(0, 0);
            }
        });
        card.addView(row, Ui.matchWrap());
    }

    private void buildBody() {
        LinearLayout body = Ui.row(c);
        body.setGravity(Gravity.TOP);
        body.setLayoutParams(new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));

        int screenW = c.getResources().getDisplayMetrics().widthPixels;
        int catWidth = screenW < Ui.dp(c, 640) ? Ui.dp(c, 136) : Ui.dp(c, 166);

        ScrollView catScroll = new ScrollView(c);
        catScroll.setVerticalScrollBarEnabled(false);
        catScroll.setBackgroundColor(0xFF202327);
        categoryList = Ui.column(c);
        categoryList.setPadding(Ui.dp(c, 5), Ui.dp(c, 6), Ui.dp(c, 5), Ui.dp(c, 6));
        catScroll.addView(categoryList, new ScrollView.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        body.addView(catScroll, new LinearLayout.LayoutParams(catWidth, ViewGroup.LayoutParams.MATCH_PARENT));

        View divider = new View(c);
        divider.setBackgroundColor(Ui.BORDER);
        body.addView(divider, new LinearLayout.LayoutParams(Math.max(1, Ui.dp(c, 0.7f)), ViewGroup.LayoutParams.MATCH_PARENT));

        LinearLayout right = Ui.column(c);
        LinearLayout header = Ui.row(c);
        header.setPadding(Ui.dp(c, 12), Ui.dp(c, 9), Ui.dp(c, 10), Ui.dp(c, 5));
        rightTitle = Ui.text(c, "", 13f, Ui.TEXT);
        rightTitle.setTypeface(Typeface.DEFAULT_BOLD);
        rightTitle.setSingleLine(true);
        rightTitle.setEllipsize(TextUtils.TruncateAt.END);
        header.addView(rightTitle, Ui.weight(1));
        rightBadge = Ui.text(c, "", 11f, Ui.TEXT_3);
        rightBadge.setPadding(Ui.dp(c, 8), 0, 0, 0);
        rightBadge.setSingleLine(true);
        header.addView(rightBadge);
        right.addView(header, Ui.matchWrap());

        itemsScroll = new ScrollView(c);
        itemsScroll.setVerticalScrollBarEnabled(false);
        itemsList = Ui.column(c);
        itemsList.setPadding(Ui.dp(c, 4), 0, Ui.dp(c, 4), Ui.dp(c, 6));
        itemsScroll.addView(itemsList, new ScrollView.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        right.addView(itemsScroll, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));

        body.addView(right, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1f));
        card.addView(body);
    }

    private void renderCategoryList() {
        categoryList.removeAllViews();
        categoryRows.clear();
        for (Category cat : categories) {
            LinearLayout row = Ui.row(c);
            row.setMinimumHeight(Ui.dp(c, 37));
            row.setPadding(Ui.dp(c, 5), Ui.dp(c, 7), Ui.dp(c, 4), Ui.dp(c, 7));

            View bar = new View(c);
            bar.setBackground(Ui.rounded(Ui.ACCENT, Ui.dp(c, 2)));
            LinearLayout.LayoutParams barLp = new LinearLayout.LayoutParams(Ui.dp(c, 3), Ui.dp(c, 18));
            barLp.setMarginEnd(Ui.dp(c, 6));
            row.addView(bar, barLp);

            ImageView icon = Ui.smallIcon(c, cat.icon, cat.color, 18);
            LinearLayout.LayoutParams iconLp = new LinearLayout.LayoutParams(Ui.dp(c, 20), Ui.dp(c, 20));
            row.addView(icon, iconLp);

            TextView title = Ui.text(c, cat.title, 13f, Ui.TEXT_2);
            title.setSingleLine(true);
            title.setEllipsize(TextUtils.TruncateAt.END);
            title.setPadding(Ui.dp(c, 8), 0, Ui.dp(c, 4), 0);
            row.addView(title, Ui.weight(1));

            ImageView chevron = Ui.smallIcon(c, R.drawable.ic_lumina_chevron_right, Ui.TEXT_3, 15);
            row.addView(chevron);

            row.setOnClickListener(v -> {
                selectedCategory = cat;
                updateCategorySelection();
                if (search.length() > 0) {
                    search.setText("");
                } else {
                    renderRight();
                    itemsScroll.scrollTo(0, 0);
                }
            });
            categoryList.addView(row, Ui.margins(Ui.matchWrap(), c, 0, 0, 0, 2));
            categoryRows.add(new CategoryRow(row, bar, icon, title, chevron));
        }
    }

    private void updateCategorySelection() {
        boolean searching = search != null && search.length() > 0;
        for (int i = 0; i < categoryRows.size(); i++) {
            Category cat = categories.get(i);
            CategoryRow row = categoryRows.get(i);
            boolean selected = cat == selectedCategory && !searching;
            row.root.setBackground(selected
                    ? Ui.rounded(Ui.ACCENT_SOFT, Ui.dp(c, 8), Ui.ACCENT_DARK, Math.max(1, Ui.dp(c, 0.7f)))
                    : Ui.ripple(0, Ui.dp(c, 8)));
            row.selectionBar.setVisibility(selected ? VISIBLE : INVISIBLE);
            row.title.setTextColor(selected ? Ui.TEXT : Ui.TEXT_2);
            row.title.setTypeface(selected ? Typeface.DEFAULT_BOLD : Typeface.DEFAULT);
            row.chevron.setImageTintList(android.content.res.ColorStateList.valueOf(selected ? Ui.TEXT_2 : Ui.TEXT_3));
        }
    }

    private void renderRight() {
        if (itemsList == null) return;
        itemsList.removeAllViews();
        String raw = search == null ? "" : search.getText().toString().trim();
        String query = norm(raw);
        updateCategorySelection();
        if (!query.isEmpty()) {
            ArrayList<Entry> results = new ArrayList<>();
            ArrayList<String> resultCatTitles = new ArrayList<>();
            for (Category cat : categories) {
                for (Entry e : cat.entries) {
                    if (matches(e, query)) {
                        results.add(e);
                        resultCatTitles.add(cat.title);
                    }
                }
            }
            rightTitle.setText(Tr.t("studio_search_results", "Resultados"));
            rightBadge.setText("· " + results.size());
            if (results.isEmpty()) {
                itemsList.addView(emptyState(), Ui.matchWrap());
            } else {
                for (int i = 0; i < results.size(); i++) {
                    itemsList.addView(itemRow(results.get(i), resultCatTitles.get(i)), Ui.matchWrap());
                }
            }
            return;
        }
        Category cat = selectedCategory;
        rightTitle.setText(cat.title);
        rightBadge.setText(cat.allSoon
                ? "· " + cat.entries.size() + " · " + Tr.t("studio_soon", "Pronto")
                : "· " + cat.entries.size());
        for (Entry e : cat.entries) itemsList.addView(itemRow(e, null), Ui.matchWrap());
        if (cat.allSoon) itemsList.addView(soonNote(), Ui.matchWrap());
    }

    private View itemRow(Entry e, String categoryTitle) {
        LinearLayout row = Ui.row(c);
        row.setMinimumHeight(Ui.dp(c, 42));
        row.setPadding(Ui.dp(c, 10), 0, Ui.dp(c, 10), 0);
        if (e.available) {
            row.setBackground(Ui.ripple(0, Ui.dp(c, 8)));
            row.setClickable(true);
        } else {
            row.setAlpha(0.66f);
        }

        ImageView icon = Ui.smallIcon(c, e.icon, e.available ? e.color : Ui.TEXT_3, 20);
        row.addView(icon);

        TextView title = Ui.text(c, e.title, 14f, e.available ? Ui.TEXT : Ui.TEXT_2);
        title.setSingleLine(true);
        title.setEllipsize(TextUtils.TruncateAt.END);
        title.setPadding(Ui.dp(c, 11), 0, Ui.dp(c, 6), 0);
        row.addView(title, Ui.weight(1));

        if (!e.available) {
            TextView soon = Ui.text(c, Tr.t("studio_soon", "Pronto"), 10.5f, Ui.TEXT_3);
            soon.setBackground(Ui.rounded(Ui.SURFACE_2, Ui.dp(c, 6), Ui.BORDER, 1));
            soon.setPadding(Ui.dp(c, 7), Ui.dp(c, 3), Ui.dp(c, 7), Ui.dp(c, 3));
            row.addView(soon);
            return row;
        }

        if (categoryTitle != null) {
            TextView catLabel = Ui.text(c, categoryTitle, 10.5f, Ui.TEXT_3);
            catLabel.setSingleLine(true);
            catLabel.setPadding(0, 0, Ui.dp(c, 8), 0);
            row.addView(catLabel);
        }
        ImageView plus = Ui.smallIcon(c, R.drawable.ic_lumina_add, Ui.ACCENT, 16);
        row.addView(plus);
        row.setOnClickListener(v -> {
            if (listener != null) listener.onAdd(e.primitive, e.title);
            close();
        });
        return row;
    }

    private View emptyState() {
        LinearLayout col = Ui.column(c);
        col.setGravity(Gravity.CENTER_HORIZONTAL);
        col.setPadding(Ui.dp(c, 16), Ui.dp(c, 30), Ui.dp(c, 16), Ui.dp(c, 16));
        ImageView icon = Ui.smallIcon(c, R.drawable.ic_lumina_search, Ui.TEXT_3, 28);
        col.addView(icon);
        TextView title = Ui.text(c, Tr.t("studio_no_results", "Sin resultados"), 14f, Ui.TEXT_2);
        title.setTypeface(Typeface.DEFAULT_BOLD);
        title.setPadding(0, Ui.dp(c, 10), 0, Ui.dp(c, 4));
        col.addView(title);
        TextView hint = Ui.text(c, Tr.t("studio_no_results_hint", "Prueba con cubo, esfera, plano..."), 12f, Ui.TEXT_3);
        hint.setGravity(Gravity.CENTER);
        col.addView(hint);
        return col;
    }

    private View soonNote() {
        TextView note = Ui.text(c, Tr.t("studio_soon_note", "Estas categorías llegarán en las próximas fases."), 11.5f, Ui.TEXT_3);
        note.setPadding(Ui.dp(c, 10), Ui.dp(c, 12), Ui.dp(c, 10), Ui.dp(c, 10));
        note.setLineSpacing(0f, 1.15f);
        return note;
    }
}
