package com.lumina.engine.Helpers;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.net.Uri;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;

import androidx.core.content.ContextCompat;
import androidx.core.content.FileProvider;

import java.io.File;

/** Asks Android to install an APK file (through the app's FileProvider). */
public final class ApkInstaller {
    private static final long LAUNCH_TIMEOUT_MS = 3 * 60 * 1000L;

    private ApkInstaller() {}

    /**
     * Installs [target] and launches [packageName] as soon as Android reports the installation, so an exported
     * debug game connects to the editor's log sink without a second tap.
     */
    public static void installAndLaunch(final Context context, Uri target, String packageName) {
        if (packageName == null || packageName.isEmpty()) {
            installApplication(context, target);
            return;
        }
        final Context app = context.getApplicationContext();
        final Handler handler = new Handler(Looper.getMainLooper());
        final BroadcastReceiver receiver = new BroadcastReceiver() {
            @Override
            public void onReceive(Context c, Intent intent) {
                Uri data = intent.getData();
                String installed = data == null ? null : data.getSchemeSpecificPart();
                if (!packageName.equals(installed)) return;
                try {
                    app.unregisterReceiver(this);
                } catch (Throwable ignored) {
                }
                handler.removeCallbacksAndMessages(null);
                try {
                    Intent launch = app.getPackageManager().getLaunchIntentForPackage(packageName);
                    if (launch != null) {
                        launch.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                        app.startActivity(launch);
                    }
                } catch (Throwable ignored) {
                }
            }
        };
        IntentFilter filter = new IntentFilter();
        filter.addAction(Intent.ACTION_PACKAGE_ADDED);
        filter.addAction(Intent.ACTION_PACKAGE_REPLACED);
        filter.addDataScheme("package");
        try {
            ContextCompat.registerReceiver(app, receiver, filter, ContextCompat.RECEIVER_EXPORTED);
            handler.postDelayed(new Runnable() {
                @Override
                public void run() {
                    try {
                        app.unregisterReceiver(receiver);
                    } catch (Throwable ignored) {
                    }
                }
            }, LAUNCH_TIMEOUT_MS);
        } catch (Throwable ignored) {
        }
        installApplication(context, target);
    }

    public static void installApplication(Context context, Uri target) {
        Uri uri = target;
        if ("file".equals(target.getScheme()) && target.getPath() != null) {
            File apk = new File(target.getPath());
            uri = Build.VERSION.SDK_INT >= 24
                    ? FileProvider.getUriForFile(context, context.getPackageName() + ".fileprovider", apk)
                    : Uri.fromFile(apk);
        }
        Intent intent = new Intent(Intent.ACTION_VIEW);
        intent.setDataAndType(uri, "application/vnd.android.package-archive");
        intent.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION | Intent.FLAG_ACTIVITY_NEW_TASK);
        context.startActivity(intent);
    }
}
