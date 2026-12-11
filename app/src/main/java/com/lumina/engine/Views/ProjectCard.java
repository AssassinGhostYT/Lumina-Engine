package com.lumina.engine.Views;

import android.content.Context;
import android.util.AttributeSet;

import androidx.constraintlayout.widget.ConstraintLayout;

/**
 * Project card that keeps the exact aspect ratio of {@code home_project} (1794:470),
 * so the neon frame is never stretched and the icon socket / menu dots stay aligned
 * on any screen width.
 */
public class ProjectCard extends ConstraintLayout {

    private static final float WIDTH = 1794f;
    private static final float HEIGHT = 470f;

    public ProjectCard(Context context) {
        super(context);
    }

    public ProjectCard(Context context, AttributeSet attrs) {
        super(context, attrs);
    }

    public ProjectCard(Context context, AttributeSet attrs, int defStyleAttr) {
        super(context, attrs, defStyleAttr);
    }

    @Override
    protected void onMeasure(int widthMeasureSpec, int heightMeasureSpec) {
        int width = MeasureSpec.getSize(widthMeasureSpec);
        if (MeasureSpec.getMode(widthMeasureSpec) != MeasureSpec.EXACTLY) {
            width = getResources().getDisplayMetrics().widthPixels;
        }
        int min = Math.round(70 * getResources().getDisplayMetrics().density);
        int height = Math.max(min, Math.round(width * HEIGHT / WIDTH));
        super.onMeasure(MeasureSpec.makeMeasureSpec(width, MeasureSpec.EXACTLY),
                MeasureSpec.makeMeasureSpec(height, MeasureSpec.EXACTLY));
    }
}
