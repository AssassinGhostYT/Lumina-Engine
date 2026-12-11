package com.lumina.engine.ui;

import android.app.Activity;
import android.graphics.Bitmap;
import android.widget.LinearLayout;
import android.widget.TextView;

import androidx.appcompat.app.AlertDialog;

import java.io.File;
import java.io.FileOutputStream;

/**
 * Shows the project-icon cropper. The picture can be dragged and pinched; the visible
 * 7:4 area is saved as {@code project/icon/icon.png}, which is exactly the shape of the
 * socket in the project card.
 */
public final class ProjectIconCropDialog {

    private ProjectIconCropDialog() {}

    public static void show(Activity activity, Bitmap bitmap, File projectDir, Runnable onSaved) {
        final int outWidth = 700;
        final int outHeight = 400;
        final ProjectIconCropView view = new ProjectIconCropView(activity, bitmap, outWidth, outHeight);

        LinearLayout root = Ui.column(activity);
        int pad = Ui.dp(activity, 18);
        root.setPadding(pad, Ui.dp(activity, 6), pad, 0);

        TextView hint = Ui.text(activity,
                Tr.t("project_icon_size", "Tamaño recomendado: 700 × 400 px (7:4), la proporción del hueco. Arrastra para mover y pellizca para acercar."),
                12, Ui.TEXT_2);
        root.addView(hint, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT));

        LinearLayout.LayoutParams viewLp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        viewLp.topMargin = Ui.dp(activity, 10);
        root.addView(view, viewLp);

        new AlertDialog.Builder(activity)
                .setTitle(Tr.t("project_icon_title", "Ajustar icono del proyecto"))
                .setView(root)
                .setNegativeButton(Tr.t("cancel", "Cancelar"), null)
                .setPositiveButton(Tr.t("project_icon_apply", "Usar icono"), (dialog, which) -> save(activity, view, projectDir, onSaved))
                .show();
    }

    private static void save(Activity activity, ProjectIconCropView view, File projectDir, Runnable onSaved) {
        final Bitmap cropped = view.crop();
        final File dir = new File(projectDir, "icon");
        final File temp = new File(dir, "icon_new.png");
        new Thread(() -> {
            boolean ok = false;
            try {
                if (!dir.exists()) dir.mkdirs();
                try (FileOutputStream out = new FileOutputStream(temp)) {
                    ok = cropped.compress(Bitmap.CompressFormat.PNG, 100, out);
                }
                if (ok) {
                    File target = new File(dir, "icon.png");
                    File[] old = dir.listFiles();
                    if (old != null) {
                        for (File file : old) {
                            if (!file.equals(temp) && !file.equals(target)) file.delete();
                        }
                    }
                    if (target.exists()) target.delete();
                    if (!temp.renameTo(target)) {
                        try (FileOutputStream out = new FileOutputStream(target)) {
                            ok = cropped.compress(Bitmap.CompressFormat.PNG, 100, out);
                        }
                        temp.delete();
                    }
                }
            } catch (Throwable ignored) {
                ok = false;
            }
            final boolean saved = ok;
            activity.runOnUiThread(() -> {
                cropped.recycle();
                if (saved) {
                    if (onSaved != null) onSaved.run();
                } else {
                    Ui.toast(activity, Tr.t("project_icon_failed", "No se pudo guardar el icono"));
                }
            });
        }, "project-icon-save").start();
    }
}
