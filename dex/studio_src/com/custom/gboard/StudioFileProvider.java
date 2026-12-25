package com.custom.gboard;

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
import java.io.IOException;

public final class StudioFileProvider extends ContentProvider {

    public static File getExportsDir(Context ctx) {
        Context app = ctx.getApplicationContext() != null ? ctx.getApplicationContext() : ctx;
        File dir = new File(new File(app.getFilesDir(), "gl_studio"), "exports");
        if (!dir.exists()) dir.mkdirs();
        return dir;
    }

    public static Uri getUriForExportFile(Context ctx, File file) {
        String auth = ctx.getPackageName() + ".studiofileprovider";
        return new Uri.Builder()
            .scheme("content")
            .authority(auth)
            .appendPath("exports")
            .appendPath(file.getName())
            .build();
    }

    @Override
    public boolean onCreate() {
        return true;
    }

    private File resolveExportFile(Uri uri) throws FileNotFoundException {
        Context ctx = getContext();
        if (ctx == null || uri == null) throw new FileNotFoundException("Missing context or uri");
        java.util.List<String> segs = uri.getPathSegments();
        if (segs == null || segs.size() != 2 || !"exports".equals(segs.get(0))) {
            throw new FileNotFoundException("Invalid Studio export URI: " + uri);
        }
        String name = segs.get(1);
        if (name == null || name.isEmpty() || name.contains("/") || name.contains("..")) {
            throw new FileNotFoundException("Invalid export filename");
        }
        File dir = getExportsDir(ctx);
        File target = new File(dir, name);
        try {
            String baseCanon = dir.getCanonicalPath();
            String tgtCanon = target.getCanonicalPath();
            if (!tgtCanon.startsWith(baseCanon + File.separator)) {
                throw new FileNotFoundException("Path outside exports");
            }
        } catch (IOException e) {
            throw new FileNotFoundException(e.getMessage());
        }
        if (!target.isFile()) {
            throw new FileNotFoundException("Export file not found: " + name);
        }
        return target;
    }

    @Override
    public String getType(Uri uri) {
        String name = uri != null ? uri.getLastPathSegment() : "";
        if (name != null) {
            if (name.endsWith(".zip")) return "application/zip";
            if (name.endsWith(".json")) return "application/json";
            if (name.endsWith(".xml")) return "text/xml";
        }
        return "application/octet-stream";
    }

    @Override
    public ParcelFileDescriptor openFile(Uri uri, String mode) throws FileNotFoundException {
        if (mode != null && !"r".equals(mode)) {
            throw new SecurityException("Read-only provider");
        }
        File file = resolveExportFile(uri);
        return ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY);
    }

    @Override
    public Cursor query(Uri uri, String[] projection, String selection, String[] selectionArgs, String sortOrder) {
        try {
            File file = resolveExportFile(uri);
            String[] cols = projection != null ? projection : new String[] {OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE};
            MatrixCursor mc = new MatrixCursor(cols, 1);
            Object[] row = new Object[cols.length];
            for (int i = 0; i < cols.length; i++) {
                if (OpenableColumns.DISPLAY_NAME.equals(cols[i])) {
                    row[i] = file.getName();
                } else if (OpenableColumns.SIZE.equals(cols[i])) {
                    row[i] = file.length();
                }
            }
            mc.addRow(row);
            return mc;
        } catch (FileNotFoundException e) {
            return new MatrixCursor(new String[] {OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE}, 0);
        }
    }

    @Override
    public Uri insert(Uri uri, ContentValues values) {
        throw new UnsupportedOperationException("Read-only provider");
    }

    @Override
    public int delete(Uri uri, String selection, String[] selectionArgs) {
        throw new UnsupportedOperationException("Read-only provider");
    }

    @Override
    public int update(Uri uri, ContentValues values, String selection, String[] selectionArgs) {
        throw new UnsupportedOperationException("Read-only provider");
    }
}
