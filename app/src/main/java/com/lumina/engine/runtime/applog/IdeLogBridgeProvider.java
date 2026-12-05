package com.lumina.engine.runtime.applog;

import android.content.ContentProvider;
import android.content.ContentValues;
import android.database.Cursor;
import android.net.Uri;

/**
 * No-op provider whose only job is to run before {@code Application.onCreate()} so {@link IdeLogBridge} can
 * start early. The template manifest declares it, which means every exported APK gets the log bridge without
 * modifying the game's own code.
 */
public final class IdeLogBridgeProvider extends ContentProvider {

    @Override
    public boolean onCreate() {
        try {
            IdeLogBridge.start(getContext());
        } catch (Throwable ignored) {
        }
        return true;
    }

    @Override
    public Cursor query(Uri uri, String[] projection, String selection, String[] selectionArgs, String sortOrder) {
        return null;
    }

    @Override
    public String getType(Uri uri) {
        return null;
    }

    @Override
    public Uri insert(Uri uri, ContentValues values) {
        return null;
    }

    @Override
    public int delete(Uri uri, String selection, String[] selectionArgs) {
        return 0;
    }

    @Override
    public int update(Uri uri, ContentValues values, String selection, String[] selectionArgs) {
        return 0;
    }
}
