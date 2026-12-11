package com.ott.pocketscript;

import android.content.ContentProvider;
import android.content.ContentValues;
import android.content.Context;
import android.database.Cursor;
import android.database.MatrixCursor;
import android.net.Uri;
import android.os.ParcelFileDescriptor;
import android.provider.OpenableColumns;

import java.io.File;
import java.io.FileNotFoundException;

/**
 * Serves photo files from the app's cache to the camera app (to write) and to the WebView
 * (to upload). Not exported: only apps we hand a one-time URI grant to can reach it.
 * A tiny stand-in for AndroidX FileProvider.
 */
public class CaptureProvider extends ContentProvider {

    static final String AUTHORITY = "com.ott.pocketscript.capture";

    static File dir(Context c) {
        File d = new File(c.getCacheDir(), "capture");
        if (!d.isDirectory()) d.mkdirs();
        return d;
    }

    /** A new empty photo file (older captures are cleared first) and its content:// URI. */
    static File newPhotoFile(Context c) {
        File d = dir(c);
        File[] old = d.listFiles();
        if (old != null) for (File f : old) f.delete();
        return new File(d, "photo-" + System.currentTimeMillis() + ".jpg");
    }

    static Uri uriFor(File f) {
        return new Uri.Builder().scheme("content").authority(AUTHORITY).appendPath(f.getName()).build();
    }

    /** Only plain file names directly inside the capture folder are served. */
    private File fileFor(Uri uri) throws FileNotFoundException {
        String name = uri.getLastPathSegment();
        if (name == null || uri.getPathSegments().size() != 1 || !name.matches("photo-\\d+\\.jpg"))
            throw new FileNotFoundException("Not found");
        return new File(dir(getContext()), name);
    }

    @Override
    public boolean onCreate() { return true; }

    @Override
    public ParcelFileDescriptor openFile(Uri uri, String mode) throws FileNotFoundException {
        return ParcelFileDescriptor.open(fileFor(uri), ParcelFileDescriptor.parseMode(mode));
    }

    @Override
    public String getType(Uri uri) { return "image/jpeg"; }

    @Override
    public Cursor query(Uri uri, String[] projection, String selection, String[] args, String sort) {
        File f;
        try { f = fileFor(uri); } catch (FileNotFoundException e) { return null; }
        String[] cols = projection != null ? projection : new String[]{OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE};
        MatrixCursor c = new MatrixCursor(cols, 1);
        Object[] row = new Object[cols.length];
        for (int i = 0; i < cols.length; i++) {
            if (OpenableColumns.DISPLAY_NAME.equals(cols[i])) row[i] = f.getName();
            else if (OpenableColumns.SIZE.equals(cols[i])) row[i] = f.length();
        }
        c.addRow(row);
        return c;
    }

    @Override
    public Uri insert(Uri uri, ContentValues values) { throw new UnsupportedOperationException(); }

    @Override
    public int update(Uri uri, ContentValues values, String sel, String[] args) { throw new UnsupportedOperationException(); }

    @Override
    public int delete(Uri uri, String sel, String[] args) { throw new UnsupportedOperationException(); }
}
