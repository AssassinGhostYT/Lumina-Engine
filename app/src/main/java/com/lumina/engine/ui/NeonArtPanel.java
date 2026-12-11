package com.lumina.engine.ui;

import android.app.Activity;
import android.app.Dialog;
import android.content.Context;
import android.content.res.ColorStateList;
import android.graphics.BitmapFactory;
import android.graphics.Color;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.RippleDrawable;
import android.graphics.drawable.StateListDrawable;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.view.WindowManager;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.ScrollView;

import java.util.ArrayList;
import java.util.List;

/**
 * Full-art panel: draws a bitmap with its exact aspect ratio and places real views
 * (buttons, inputs, labels) on top using relative coordinates measured from the art.
 * Every hotspot is therefore clickable even though the picture itself is static.
 */
public class NeonArtPanel extends FrameLayout {

    private static final class Spot {
        final View view;
        final float l, t, r, b;

        Spot(View view, float l, float t, float r, float b) {
            this.view = view;
            this.l = l;
            this.t = t;
            this.r = r;
            this.b = b;
        }
    }

    private final List<Spot> spots = new ArrayList<>();
    private final int artWidth;
    private final int artHeight;
    private final int maxWidth;

    public NeonArtPanel(Context context, int artRes) {
        super(context);
        BitmapFactory.Options bounds = new BitmapFactory.Options();
        bounds.inJustDecodeBounds = true;
        BitmapFactory.decodeResource(context.getResources(), artRes, bounds);
        artWidth = Math.max(1, bounds.outWidth);
        artHeight = Math.max(1, bounds.outHeight);
        maxWidth = Ui.dp(context, 520);
        ImageView image = new ImageView(context);
        image.setScaleType(ImageView.ScaleType.FIT_XY);
        image.setImageResource(artRes);
        image.setContentDescription(null);
        addView(image, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
    }

    /** Adds a view whose bounds are a fraction of the art (0..1). */
    public <T extends View> T addAt(T view, float l, float t, float r, float b) {
        spots.add(new Spot(view, l, t, r, b));
        addView(view);
        return view;
    }

    /** Transparent clickable area with ripple + selected border feedback. */
    public View addHotspot(float l, float t, float r, float b) {
        View view = new View(getContext());
        view.setBackground(selectable());
        view.setClickable(true);
        view.setFocusable(true);
        return addAt(view, l, t, r, b);
    }

    private Drawable selectable() {
        Context c = getContext();
        float radius = Ui.dp(c, 12);
        StateListDrawable states = new StateListDrawable();
        states.addState(new int[]{android.R.attr.state_selected},
                Ui.rounded(0x3342E6A0, radius, Ui.ACCENT, Math.max(1, Ui.dp(c, 2))));
        states.addState(new int[]{android.R.attr.state_pressed},
                Ui.rounded(0x2242E6A0, radius));
        states.addState(new int[]{}, Ui.rounded(0x00000000, radius));
        return new RippleDrawable(ColorStateList.valueOf(0x33FFFFFF), states,
                Ui.rounded(Color.WHITE, radius));
    }

    /** Drawable for an option row/card: accent border when selected, ripple on press. */
    public static Drawable optionBackground(Context c) {
        float radius = Ui.dp(c, 14);
        StateListDrawable states = new StateListDrawable();
        states.addState(new int[]{android.R.attr.state_selected},
                Ui.rounded(0x3342E6A0, radius, Ui.ACCENT, Math.max(1, Ui.dp(c, 2))));
        states.addState(new int[]{android.R.attr.state_pressed},
                Ui.rounded(0x2242E6A0, radius));
        states.addState(new int[]{}, Ui.rounded(0x00000000, radius));
        return new RippleDrawable(ColorStateList.valueOf(0x33FFFFFF), states,
                Ui.rounded(Color.WHITE, radius));
    }

    @Override
    protected void onMeasure(int widthMeasureSpec, int heightMeasureSpec) {
        int width = MeasureSpec.getSize(widthMeasureSpec);
        if (MeasureSpec.getMode(widthMeasureSpec) != MeasureSpec.EXACTLY) {
            width = Math.min(width, maxWidth);
        }
        // Parent gave us an exact width (fill width): keep the art centred but never stretch it.
        if (width > maxWidth) width = maxWidth;
        int height = Math.max(1, Math.round(width * (float) artHeight / artWidth));
        super.onMeasure(MeasureSpec.makeMeasureSpec(width, MeasureSpec.EXACTLY),
                MeasureSpec.makeMeasureSpec(height, MeasureSpec.EXACTLY));
        for (Spot spot : spots) {
            int w = Math.max(1, Math.round((spot.r - spot.l) * width));
            int h = Math.max(1, Math.round((spot.b - spot.t) * height));
            spot.view.measure(MeasureSpec.makeMeasureSpec(w, MeasureSpec.EXACTLY),
                    MeasureSpec.makeMeasureSpec(h, MeasureSpec.EXACTLY));
        }
    }

    @Override
    protected void onLayout(boolean changed, int left, int top, int right, int bottom) {
        super.onLayout(changed, left, top, right, bottom);
        int width = getWidth();
        int height = getHeight();
        for (Spot spot : spots) {
            int l = Math.round(spot.l * width);
            int t = Math.round(spot.t * height);
            int r = Math.round(spot.r * width);
            int b = Math.round(spot.b * height);
            spot.view.layout(l, t, Math.max(l + 1, r), Math.max(t + 1, b));
        }
    }

    /** Shows this art panel in a dim, full-screen, scrollable dialog. */
    public static Dialog show(Activity activity, NeonArtPanel panel) {
        Dialog dialog = new Dialog(activity);
        dialog.requestWindowFeature(Window.FEATURE_NO_TITLE);
        FrameLayout root = new FrameLayout(activity);
        ScrollView scroll = new ScrollView(activity);
        scroll.setFillViewport(false);
        scroll.setClipToPadding(false);
        scroll.setVerticalScrollBarEnabled(false);
        int pad = Ui.dp(activity, 8);
        scroll.setPadding(pad, Ui.dp(activity, 18), pad, Ui.dp(activity, 12));

        FrameLayout centre = new FrameLayout(activity);
        centre.addView(panel, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT,
                Gravity.CENTER_HORIZONTAL | Gravity.TOP));
        scroll.addView(centre, new ScrollView.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        root.addView(scroll, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        root.setFocusableInTouchMode(true);
        root.requestFocus();
        dialog.setContentView(root);

        Window window = dialog.getWindow();
        if (window != null) {
            window.setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));
            window.addFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND);
            WindowManager.LayoutParams params = window.getAttributes();
            params.dimAmount = 0.72f;
            window.setAttributes(params);
            window.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE
                    | WindowManager.LayoutParams.SOFT_INPUT_STATE_HIDDEN);
        }
        dialog.show();
        if (window != null) window.setLayout(
                WindowManager.LayoutParams.MATCH_PARENT, WindowManager.LayoutParams.MATCH_PARENT);
        return dialog;
    }
}
