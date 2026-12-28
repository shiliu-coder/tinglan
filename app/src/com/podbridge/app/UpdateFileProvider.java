package com.podbridge.app;

import android.content.ContentProvider;
import android.content.ContentValues;
import android.content.Context;
import android.database.Cursor;
import android.database.MatrixCursor;
import android.net.Uri;
import android.os.Environment;
import android.os.ParcelFileDescriptor;
import android.provider.OpenableColumns;

import java.io.File;
import java.io.FileNotFoundException;

/**
 * Read-only content provider exposing the single verified update APK to the
 * system package installer via a temporary URI permission. Not exported;
 * only the exact file name inside the app's own external files Download dir
 * can be opened, and only in "r" mode.
 */
public final class UpdateFileProvider extends ContentProvider {
    static final String AUTHORITY = "com.podbridge.app.updatefile";
    static final String APK_NAME = "tinglan-update.apk";

    static Uri uri() {
        return new Uri.Builder().scheme("content").authority(AUTHORITY).appendPath(APK_NAME).build();
    }

    private File resolve(Uri uri) {
        try {
            if (uri == null) return null;
            if (!AUTHORITY.equals(uri.getAuthority())) return null;
            java.util.List<String> segs = uri.getPathSegments();
            if (segs == null || segs.size() != 1 || !APK_NAME.equals(segs.get(0))) return null;
            Context ctx = getContext();
            if (ctx == null) return null;
            File dir = ctx.getExternalFilesDir(Environment.DIRECTORY_DOWNLOADS);
            if (dir == null) return null;
            return new File(dir, APK_NAME);
        } catch (Throwable t) {
            return null;
        }
    }

    @Override
    public boolean onCreate() {
        return true;
    }

    @Override
    public String getType(Uri uri) {
        return "application/vnd.android.package-archive";
    }

    @Override
    public ParcelFileDescriptor openFile(Uri uri, String mode) throws FileNotFoundException {
        if (mode != null && !mode.equals("r")) throw new SecurityException("read-only provider");
        File f = resolve(uri);
        if (f == null || !f.isFile()) throw new FileNotFoundException("update file not available");
        return ParcelFileDescriptor.open(f, ParcelFileDescriptor.MODE_READ_ONLY);
    }

    @Override
    public Cursor query(Uri uri, String[] projection, String selection, String[] selectionArgs, String sortOrder) {
        File f = resolve(uri);
        if (f == null || !f.isFile()) return null;
        String[] cols = projection != null && projection.length > 0
                ? projection : new String[]{OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE};
        MatrixCursor c = new MatrixCursor(cols, 1);
        Object[] row = new Object[cols.length];
        for (int i = 0; i < cols.length; i++) {
            if (OpenableColumns.DISPLAY_NAME.equals(cols[i])) row[i] = "TingLan-update.apk";
            else if (OpenableColumns.SIZE.equals(cols[i])) row[i] = f.length();
            else row[i] = null;
        }
        c.addRow(row);
        return c;
    }

    @Override
    public Uri insert(Uri uri, ContentValues values) {
        throw new UnsupportedOperationException("read-only provider");
    }

    @Override
    public int delete(Uri uri, String selection, String[] selectionArgs) {
        throw new UnsupportedOperationException("read-only provider");
    }

    @Override
    public int update(Uri uri, ContentValues values, String selection, String[] selectionArgs) {
        throw new UnsupportedOperationException("read-only provider");
    }
}
