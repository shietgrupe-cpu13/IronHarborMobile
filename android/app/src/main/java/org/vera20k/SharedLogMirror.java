package org.vera20k;

import android.content.ContentResolver;
import android.content.ContentValues;
import android.content.Context;
import android.database.Cursor;
import android.net.Uri;
import android.os.Build;
import android.os.Environment;
import android.provider.MediaStore;
import android.util.Log;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.util.ArrayList;
import java.util.List;

/**
 * Keeps a copy of the private session logs in {@code Documents/IronHarborLogs}, where the
 * player can open them from a file manager without a debugger.
 *
 * <p>On Android 10 and later the copy goes through MediaStore, which needs no permission for
 * files this app creates. On Android 8 and 9 it needs the legacy storage permission and quietly
 * does nothing without it. The private copy stays authoritative: a failed mirror never loses
 * a log and never throws into the game.
 */
final class SharedLogMirror {
    private static final String TAG = "IronHarborDiagnostics";
    static final String FOLDER = "IronHarborLogs";
    static final String RELATIVE_PATH = Environment.DIRECTORY_DOCUMENTS + "/" + FOLDER + "/";

    private final Context context;

    SharedLogMirror(Context context) {
        this.context = context.getApplicationContext();
    }

    String locationDescription() {
        return RELATIVE_PATH;
    }

    /** Replaces the shared copy of {@code source} with its current contents. */
    boolean sync(File source) {
        try {
            if (!source.isFile()) return false;
            if (Build.VERSION.SDK_INT >= 29) return syncMediaStore(source);
            return syncLegacy(source);
        } catch (Throwable error) {
            Log.w(TAG, "Could not mirror " + source.getName() + " to " + RELATIVE_PATH, error);
            return false;
        }
    }

    /**
     * Removes the oldest shared session logs this app created until the folder holds at most
     * {@code maxFiles} files and {@code maxBytes} bytes. {@code keepName} is never removed.
     */
    void prune(int maxFiles, long maxBytes, String keepName) {
        try {
            if (Build.VERSION.SDK_INT >= 29) pruneMediaStore(maxFiles, maxBytes, keepName);
            else SessionLogStore.prune(legacyDirectory(), new File(legacyDirectory(), keepName), maxFiles, maxBytes);
        } catch (Throwable error) {
            Log.w(TAG, "Could not prune " + RELATIVE_PATH, error);
        }
    }

    private boolean syncMediaStore(File source) throws Exception {
        ContentResolver resolver = context.getContentResolver();
        Uri collection = MediaStore.Files.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY);
        Uri uri = find(resolver, collection, source.getName());
        if (uri == null) {
            ContentValues values = new ContentValues();
            values.put(MediaStore.Files.FileColumns.DISPLAY_NAME, source.getName());
            values.put(MediaStore.Files.FileColumns.MIME_TYPE, "text/plain");
            values.put(MediaStore.Files.FileColumns.RELATIVE_PATH, RELATIVE_PATH);
            uri = resolver.insert(collection, values);
            if (uri == null) throw new IllegalStateException("MediaStore did not create " + source.getName());
        }
        try (InputStream input = new FileInputStream(source);
                OutputStream output = resolver.openOutputStream(uri, "wt")) {
            if (output == null) throw new IllegalStateException("Could not open " + source.getName());
            byte[] buffer = new byte[32 * 1024];
            int count;
            while ((count = input.read(buffer)) != -1) output.write(buffer, 0, count);
            output.flush();
        }
        return true;
    }

    private static Uri find(ContentResolver resolver, Uri collection, String name) {
        String[] columns = {MediaStore.Files.FileColumns._ID};
        String selection = MediaStore.Files.FileColumns.DISPLAY_NAME + "=? AND "
                + MediaStore.Files.FileColumns.RELATIVE_PATH + "=?";
        try (Cursor cursor = resolver.query(collection, columns, selection,
                new String[] {name, RELATIVE_PATH}, null)) {
            if (cursor == null || !cursor.moveToFirst()) return null;
            return Uri.withAppendedPath(collection, Long.toString(cursor.getLong(0)));
        }
    }

    private void pruneMediaStore(int maxFiles, long maxBytes, String keepName) {
        ContentResolver resolver = context.getContentResolver();
        Uri collection = MediaStore.Files.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY);
        String[] columns = {MediaStore.Files.FileColumns._ID, MediaStore.Files.FileColumns.DISPLAY_NAME,
                MediaStore.Files.FileColumns.SIZE};
        String selection = MediaStore.Files.FileColumns.RELATIVE_PATH + "=? AND "
                + MediaStore.Files.FileColumns.DISPLAY_NAME + " LIKE ?";
        List<long[]> ids = new ArrayList<>();
        List<String> names = new ArrayList<>();
        long total = 0;
        try (Cursor cursor = resolver.query(collection, columns, selection,
                new String[] {RELATIVE_PATH, SessionLogStore.PREFIX + "%"},
                MediaStore.Files.FileColumns.DISPLAY_NAME + " ASC")) {
            if (cursor == null) return;
            while (cursor.moveToNext()) {
                String name = cursor.getString(1);
                if (!SessionLogStore.isSessionFile(name)) continue;
                ids.add(new long[] {cursor.getLong(0), cursor.getLong(2)});
                names.add(name);
                total += cursor.getLong(2);
            }
        }
        int count = ids.size();
        for (int index = 0; index < ids.size() && (count > maxFiles || total > maxBytes); index++) {
            if (names.get(index).equals(keepName)) continue;
            Uri uri = Uri.withAppendedPath(collection, Long.toString(ids.get(index)[0]));
            if (resolver.delete(uri, null, null) > 0) {
                total -= ids.get(index)[1];
                count--;
            }
        }
    }

    @SuppressWarnings("deprecation")
    private static File legacyDirectory() {
        return new File(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOCUMENTS), FOLDER);
    }

    private boolean syncLegacy(File source) throws Exception {
        File directory = legacyDirectory();
        if (!directory.isDirectory() && !directory.mkdirs()) return false;
        try (InputStream input = new FileInputStream(source);
                OutputStream output = new FileOutputStream(new File(directory, source.getName()), false)) {
            byte[] buffer = new byte[32 * 1024];
            int count;
            while ((count = input.read(buffer)) != -1) output.write(buffer, 0, count);
        }
        return true;
    }
}
