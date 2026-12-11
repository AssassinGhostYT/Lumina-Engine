package com.lumina.engine.ui;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Matrix;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.view.MotionEvent;
import android.view.ScaleGestureDetector;
import android.view.View;

/**
 * Crop surface for a project icon. The view keeps the aspect ratio of the icon socket
 * (7:4) and lets the user drag / pinch the picture until the visible part is the one
 * that will be saved.
 */
public class ProjectIconCropView extends View {

    private final Bitmap bitmap;
    private final int outWidth;
    private final int outHeight;
    private final Matrix matrix = new Matrix();
    private final Matrix helper = new Matrix();
    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG);
    private final Paint border = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Path clip = new Path();
    private final RectF rect = new RectF();
    private final ScaleGestureDetector scaleDetector;

    private float lastX;
    private float lastY;
    private boolean dragging;
    private float maxScale = 1f;

    public ProjectIconCropView(Context context, Bitmap bitmap, int outWidth, int outHeight) {
        super(context);
        this.bitmap = bitmap;
        this.outWidth = outWidth;
        this.outHeight = outHeight;
        setBackgroundColor(0xFF0B0D0C);
        border.setStyle(Paint.Style.STROKE);
        border.setColor(0xFF42E6A0);
        border.setStrokeWidth(dp(2));
        scaleDetector = new ScaleGestureDetector(context, new ScaleGestureDetector.SimpleOnScaleGestureListener() {
            @Override public boolean onScale(ScaleGestureDetector detector) {
                helper.set(matrix);
                helper.postScale(detector.getScaleFactor(), detector.getScaleFactor(),
                        detector.getFocusX(), detector.getFocusY());
                if (covers(helper, maxScale)) {
                    matrix.set(helper);
                    clamp();
                    invalidate();
                }
                return true;
            }
        });
    }

    private float dp(float value) {
        return value * getResources().getDisplayMetrics().density;
    }

    @Override
    protected void onMeasure(int widthMeasureSpec, int heightMeasureSpec) {
        int width = MeasureSpec.getSize(widthMeasureSpec);
        if (MeasureSpec.getMode(widthMeasureSpec) != MeasureSpec.EXACTLY) {
            width = getResources().getDisplayMetrics().widthPixels - Math.round(dp(48));
        }
        int height = Math.max(1, Math.round(width * (float) outHeight / outWidth));
        super.onMeasure(MeasureSpec.makeMeasureSpec(width, MeasureSpec.EXACTLY),
                MeasureSpec.makeMeasureSpec(height, MeasureSpec.EXACTLY));
    }

    @Override
    protected void onSizeChanged(int w, int h, int oldw, int oldh) {
        super.onSizeChanged(w, h, oldw, oldh);
        float scale = Math.max(w / (float) bitmap.getWidth(), h / (float) bitmap.getHeight());
        matrix.reset();
        matrix.setScale(scale, scale);
        matrix.postTranslate((w - bitmap.getWidth() * scale) / 2f,
                (h - bitmap.getHeight() * scale) / 2f);
        maxScale = scale * 8f;
        clamp();
    }

    private boolean covers(Matrix candidate, float limit) {
        rect.set(0, 0, bitmap.getWidth(), bitmap.getHeight());
        candidate.mapRect(rect);
        float scale = rect.width() / bitmap.getWidth();
        return rect.width() >= getWidth() - 0.5f && rect.height() >= getHeight() - 0.5f
                && scale <= limit;
    }

    private void clamp() {
        rect.set(0, 0, bitmap.getWidth(), bitmap.getHeight());
        matrix.mapRect(rect);
        float dx = 0;
        float dy = 0;
        if (rect.width() <= getWidth()) dx = (getWidth() - rect.width()) / 2f - rect.left;
        else if (rect.left > 0) dx = -rect.left;
        else if (rect.right < getWidth()) dx = getWidth() - rect.right;

        if (rect.height() <= getHeight()) dy = (getHeight() - rect.height()) / 2f - rect.top;
        else if (rect.top > 0) dy = -rect.top;
        else if (rect.bottom < getHeight()) dy = getHeight() - rect.bottom;

        if (dx != 0 || dy != 0) matrix.postTranslate(dx, dy);
    }

    @Override
    public boolean onTouchEvent(MotionEvent event) {
        scaleDetector.onTouchEvent(event);
        switch (event.getActionMasked()) {
            case MotionEvent.ACTION_DOWN:
                lastX = event.getX();
                lastY = event.getY();
                dragging = true;
                return true;
            case MotionEvent.ACTION_MOVE:
                if (dragging && !scaleDetector.isInProgress() && event.getPointerCount() == 1) {
                    float x = event.getX();
                    float y = event.getY();
                    matrix.postTranslate(x - lastX, y - lastY);
                    lastX = x;
                    lastY = y;
                    clamp();
                    invalidate();
                }
                return true;
            case MotionEvent.ACTION_POINTER_DOWN:
                dragging = false;
                return true;
            case MotionEvent.ACTION_POINTER_UP: {
                int index = event.getActionIndex();
                int other = index == 0 ? 1 : 0;
                lastX = event.getX(other);
                lastY = event.getY(other);
                dragging = true;
                return true;
            }
            case MotionEvent.ACTION_UP:
            case MotionEvent.ACTION_CANCEL:
                dragging = false;
                return true;
            default:
                return true;
        }
    }

    @Override
    protected void onDraw(Canvas canvas) {
        int w = getWidth();
        int h = getHeight();
        float radius = dp(10);
        clip.reset();
        clip.addRoundRect(0, 0, w, h, radius, radius, Path.Direction.CW);
        canvas.save();
        canvas.clipPath(clip);
        canvas.drawBitmap(bitmap, matrix, paint);
        canvas.restore();
        canvas.drawRoundRect(new RectF(1, 1, w - 1, h - 1), radius, radius, border);
    }

    /** Renders the visible area at the real icon resolution (7:4). */
    public Bitmap crop() {
        Bitmap out = Bitmap.createBitmap(outWidth, outHeight, Bitmap.Config.ARGB_8888);
        Canvas canvas = new Canvas(out);
        Matrix render = new Matrix(matrix);
        render.postScale(outWidth / (float) getWidth(), outHeight / (float) getHeight());
        canvas.drawBitmap(bitmap, render, paint);
        return out;
    }
}
