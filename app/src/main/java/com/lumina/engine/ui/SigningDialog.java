package com.lumina.engine.ui;

import android.content.Context;
import android.content.Intent;
import android.graphics.Typeface;
import android.net.Uri;
import android.view.View;
import android.view.ViewGroup;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import androidx.activity.result.ActivityResultLauncher;
import androidx.appcompat.app.AlertDialog;
import androidx.core.content.FileProvider;

import com.lumina.engine.Helpers.SigningManager;
import com.lumina.engine.R;

import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.text.DateFormat;
import java.util.Date;

/** Shows the upload key used to sign APK / AAB exports, and lets the user export, import or regenerate it. */
public final class SigningDialog {
    private SigningDialog() {}

    private static ActivityResultLauncher<String[]> importLauncher;
    private static AlertDialog current;

    public static void setImportLauncher(ActivityResultLauncher<String[]> launcher) {
        importLauncher = launcher;
    }

    public static void show(Context c) {
        AlertDialog loading = new AlertDialog.Builder(c)
                .setMessage(Tr.t("signing_loading", "Preparing upload key..."))
                .setCancelable(false)
                .show();
        new Thread(() -> {
            try {
                SigningManager.Info info = SigningManager.ensure(c);
                Ui.ui(() -> {
                    loading.dismiss();
                    showInfo(c, info);
                });
            } catch (Throwable t) {
                Ui.ui(() -> {
                    loading.dismiss();
                    Ui.toast(c, Tr.t("signing_error", "Could not prepare the upload key") + ": " + t.getMessage());
                });
            }
        }, "lumina-signing").start();
    }

    private static void showInfo(Context c, SigningManager.Info info) {
        if (current != null) {
            try { current.dismiss(); } catch (Throwable ignored) {}
            current = null;
        }
        LinearLayout col = Ui.column(c);
        col.setPadding(Ui.dp(c, 18), Ui.dp(c, 6), Ui.dp(c, 18), Ui.dp(c, 4));
        col.addView(Ui.text(c, Tr.t("signing_subtitle",
                "This key signs every APK/AAB export. Keep it safe: updates must use the same key."), 12.5f, Ui.TEXT_3), Ui.matchWrap());

        col.addView(Ui.sectionLabel(c, Tr.t("signing_fingerprints", "Fingerprints")));
        addValue(c, col, Tr.t("signing_sha256", "SHA-256"), info.sha256, true);
        addValue(c, col, Tr.t("signing_sha1", "SHA-1"), info.sha1, false);
        addValue(c, col, Tr.t("signing_alias", "Alias"), info.alias, false);
        addValue(c, col, Tr.t("signing_password", "Password"), info.password, true);
        addValue(c, col, Tr.t("signing_created", "Created"), DateFormat.getDateInstance().format(new Date(info.created)), false);

        LinearLayout copies = Ui.row(c);
        copies.addView(Ui.button(c, R.drawable.ic_lumina_copy, Tr.t("signing_copy_sha", "Copy SHA-256"), false,
                v -> Dialogs.copy(c, info.sha256)), Ui.weight(1));
        LinearLayout.LayoutParams cp = Ui.weight(1);
        cp.setMarginStart(Ui.dp(c, 6));
        copies.addView(Ui.button(c, R.drawable.ic_lumina_key, Tr.t("signing_copy_password", "Copy password"), false,
                v -> Dialogs.copy(c, info.password)), cp);
        col.addView(copies, Ui.margins(Ui.matchWrap(), c, 0, 8, 0, 0));

        LinearLayout transfer = Ui.row(c);
        transfer.addView(Ui.button(c, R.drawable.ic_lumina_upload, Tr.t("signing_export", "Export .p12"), true,
                v -> export(c)), Ui.weight(1));
        LinearLayout.LayoutParams ip = Ui.weight(1);
        ip.setMarginStart(Ui.dp(c, 6));
        transfer.addView(Ui.button(c, R.drawable.ic_lumina_download, Tr.t("signing_import", "Import .p12"), false,
                v -> importKey(c)), ip);
        col.addView(transfer, Ui.margins(Ui.matchWrap(), c, 0, 8, 0, 0));

        LinearLayout regen = Ui.button(c, R.drawable.ic_lumina_refresh, Tr.t("signing_regenerate", "Regenerate key"), false,
                v -> Dialogs.confirm(c, Tr.t("signing_regenerate", "Regenerate key"),
                        Tr.t("signing_regenerate_warning",
                                "A new key means future exports can't update installs signed with the old one. Continue?"),
                        Tr.t("signing_regenerate", "Regenerate key"), () -> regenerate(c)));
        col.addView(regen, Ui.margins(Ui.matchWrap(), c, 0, 10, 0, 0));

        ScrollView scroll = new ScrollView(c);
        scroll.addView(col);
        AlertDialog d = new AlertDialog.Builder(c)
                .setTitle(Tr.t("signing_title", "Upload key"))
                .setView(scroll)
                .setPositiveButton(Tr.t("close", "Close"), null)
                .create();
        current = d;
        d.setOnDismissListener(x -> { if (current == d) current = null; });
        d.show();
    }

    private static void addValue(Context c, LinearLayout col, String label, String value, boolean copyable) {
        TextView title = Ui.text(c, label, 11, Ui.TEXT_3);
        title.setPadding(0, Ui.dp(c, 7), 0, Ui.dp(c, 1));
        col.addView(title, Ui.matchWrap());
        TextView text = Ui.text(c, value, 12, Ui.TEXT);
        text.setTypeface(Typeface.MONOSPACE);
        text.setTextIsSelectable(true);
        text.setPadding(0, 0, 0, Ui.dp(c, 2));
        if (copyable) text.setOnLongClickListener(v -> {
            Dialogs.copy(c, value);
            return true;
        });
        col.addView(text, Ui.matchWrap());
    }

    private static void export(Context c) {
        try {
            File dir = new File(c.getExternalFilesDir(null), "signing");
            dir.mkdirs();
            File out = new File(dir, "upload-key.p12");
            try (OutputStream os = new FileOutputStream(out)) {
                SigningManager.export(c, os);
            }
            Uri uri = FileProvider.getUriForFile(c, c.getPackageName() + ".fileprovider", out);
            Intent send = new Intent(Intent.ACTION_SEND)
                    .setType("application/octet-stream")
                    .putExtra(Intent.EXTRA_STREAM, uri)
                    .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
            c.startActivity(Intent.createChooser(send, Tr.t("signing_export_title", "Export upload key")));
        } catch (Throwable t) {
            Ui.toast(c, Tr.t("signing_error", "Could not prepare the upload key") + ": " + t.getMessage());
        }
    }

    private static void importKey(Context c) {
        if (importLauncher == null) {
            Ui.toast(c, Tr.t("signing_import_unavailable", "Import is not available here"));
            return;
        }
        importLauncher.launch(new String[]{"application/x-pkcs12", "application/octet-stream", "*/*"});
    }

    /** Called by the activity after the system picker returns a .p12/.jks file. */
    public static void onImportResult(Context c, Uri uri) {
        if (uri == null) return;
        Dialogs.input(c, Tr.t("signing_import", "Import .p12"),
                Tr.t("signing_import_password", "Password of the key file"), "", null, password -> {
                    try (InputStream in = c.getContentResolver().openInputStream(uri)) {
                        if (in == null) throw new IllegalStateException("empty file");
                        SigningManager.importKey(c, in, password.toCharArray());
                        Ui.toast(c, Tr.t("signing_imported", "Key imported"));
                        show(c);
                    } catch (Throwable t) {
                        Ui.toast(c, Tr.t("signing_import_error", "Could not import the key") + ": " + t.getMessage());
                    }
                });
    }

    private static void regenerate(Context c) {
        new Thread(() -> {
            try {
                SigningManager.Info info = SigningManager.regenerate(c);
                Ui.ui(() -> {
                    Ui.toast(c, Tr.t("signing_regenerated", "New upload key generated"));
                    showInfo(c, info);
                });
            } catch (Throwable t) {
                Ui.ui(() -> Ui.toast(c, Tr.t("signing_error", "Could not prepare the upload key") + ": " + t.getMessage()));
            }
        }, "lumina-signing").start();
    }
}
