package org.vera20k;

import static org.junit.Assert.*;

import android.content.Context;
import android.content.ContextWrapper;
import android.content.Intent;
import androidx.test.core.app.ApplicationProvider;
import java.io.File;
import java.io.InputStream;
import android.net.Uri;
import android.database.Cursor;
import android.provider.OpenableColumns;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.zip.ZipFile;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;

@RunWith(RobolectricTestRunner.class)
public class DiagnosticLogArchivePipelineTest {
    @Rule public TemporaryFolder temporary = new TemporaryFolder();

    @Test public void packagesSharedLogsAndPrivateRecoveryEvidenceInTheSameShareableArchive() throws Exception {
        Context app = ApplicationProvider.getApplicationContext();
        File files = temporary.newFolder("private-files");
        File cache = temporary.newFolder("cache");
        Context context = new ContextWrapper(app) {
            @Override public File getFilesDir() { return files; }
            @Override public File getCacheDir() { return cache; }
        };

        File userRoot = temporary.newFolder("Documents-RA2Harbor");
        File logs = new File(userRoot, "Logs");
        assertTrue(logs.mkdir());
        Files.write(new File(logs, "ra2.log").toPath(), "engine session log".getBytes(StandardCharsets.UTF_8));

        File perf = new File(userRoot, "perf");
        assertTrue(perf.mkdir());
        Files.write(new File(perf, "current-session.txt").toPath(), "perf-123-456.csv\n".getBytes(StandardCharsets.UTF_8));
        Files.write(new File(perf, "perf-123-456.csv").toPath(), "tick,working_set_mb\n1,12\n".getBytes(StandardCharsets.UTF_8));

        File sessionLogs = new File(files, SessionDiagnostics.PRIVATE_DIR_NAME);
        assertTrue(sessionLogs.mkdirs());
        Files.write(new File(sessionLogs, "session-20261210-120000-launcher-p44.log").toPath(),
                "launcher session evidence".getBytes(StandardCharsets.UTF_8));

        File crashSession = new File(files,
                "Diagnostics/Sessions/session-20261210-120001-game-p45/crash");
        assertTrue(crashSession.mkdirs());
        Files.write(new File(crashSession.getParentFile(), "session.json").toPath(),
                "{\"session_id\":\"crash-recovery\"}".getBytes(StandardCharsets.UTF_8));
        Files.write(new File(crashSession, "except.txt").toPath(),
                "private native crash recovery report".getBytes(StandardCharsets.UTF_8));

        DiagnosticLogArchive.ExportBundle bundle = DiagnosticLogArchive.createZip(context, userRoot);
        try (ZipFile zip = new ZipFile(bundle.file)) {
            assertEquals("engine session log", read(zip, "logs/ra2.log"));
            assertEquals("launcher session evidence",
                    read(zip, "sessions/session-20261210-120000-launcher-p44.log"));
            assertEquals("private native crash recovery report",
                    read(zip, "sessions/session-20261210-120001-game-p45/crash/except.txt"));
            assertEquals("tick,working_set_mb\n1,12\n", read(zip, "perf/perf-123-456.csv"));
            assertNotNull("startup diagnostics are part of IHLOGS", zip.getEntry("startup-diagnostics.txt"));
            assertNotNull(zip.getEntry("manifest.json"));
        }

        File saved = DiagnosticLogArchive.createZipAndSave(context, userRoot);
        assertEquals(new File(userRoot, "Diagnostics/Exports").getCanonicalFile(), saved.getParentFile().getCanonicalFile());
        try (ZipFile zip = new ZipFile(saved)) {
            assertEquals("engine session log", read(zip, "logs/ra2.log"));
            assertEquals("private native crash recovery report",
                    read(zip, "sessions/session-20261210-120001-game-p45/crash/except.txt"));
        }
        File staged = DiagnosticLogArchive.stageForSharing(context, saved);
        assertEquals(new File(files, "diagnostic-exports").getCanonicalFile(), staged.getParentFile().getCanonicalFile());
        assertNotNull(DiagnosticLogArchive.resolveShareableArchive(files, staged.getName()));
    }

    @Test public void savingWithoutTheSharedRootNeverFallsBackIntoPrivateFiles() throws Exception {
        Context app = ApplicationProvider.getApplicationContext();
        File files = temporary.newFolder("private-only-files");
        File cache = temporary.newFolder("private-only-cache");
        Context context = new ContextWrapper(app) {
            @Override public File getFilesDir() { return files; }
            @Override public File getCacheDir() { return cache; }
        };

        assertThrows(java.io.IOException.class, () -> DiagnosticLogArchive.createZipAndSave(
                context, new File(files, "Documents/RA2Harbor")));
        assertFalse(new File(files, "Diagnostics").exists());
    }

    @Test public void sharedArchiveUriResolvesThroughTheManifestProvider() throws Exception {
        Context app = ApplicationProvider.getApplicationContext();
        File exports = new File(app.getFilesDir(), "diagnostic-exports");
        assertTrue(exports.isDirectory() || exports.mkdirs());
        File archive = new File(exports, "full-diagnostics-123-456.zip");
        byte[] payload = "IHLOGS provider regression".getBytes(StandardCharsets.UTF_8);
        Files.write(archive.toPath(), payload);

        Uri uri = DiagnosticArchiveProvider.uriFor(app, archive);
        assertEquals(app.getPackageName() + ".diagnostics", uri.getAuthority());
        assertEquals("application/zip", app.getContentResolver().getType(uri));
        try (Cursor cursor = app.getContentResolver().query(uri,
                new String[] {OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE}, null, null, null)) {
            assertNotNull(cursor);
            assertTrue(cursor.moveToFirst());
            assertEquals(archive.getName(), cursor.getString(0));
            assertEquals(payload.length, cursor.getLong(1));
        }
        try (InputStream input = app.getContentResolver().openInputStream(uri)) {
            assertNotNull(input);
            assertArrayEquals(payload, input.readAllBytes());
        } finally {
            assertTrue(archive.delete());
        }
    }

    @Test public void shareChooserCarriesZipStreamClipAndReadGrants() throws Exception {
        Context app = ApplicationProvider.getApplicationContext();
        String name = "full-diagnostics-123-456.zip";
        File exports = new File(app.getFilesDir(), "diagnostic-exports");
        assertTrue(exports.isDirectory() || exports.mkdirs());
        File archive = new File(exports, name);
        Files.write(archive.toPath(), new byte[] {0});
        try {
            Intent chooser = DiagnosticArchiveProvider.shareChooserIntent(app, archive);
            Intent send = chooser.getParcelableExtra(Intent.EXTRA_INTENT);

            assertNotNull(send);
            assertEquals(Intent.ACTION_CHOOSER, chooser.getAction());
            assertEquals(Intent.ACTION_SEND, send.getAction());
            assertEquals("application/zip", send.getType());
            assertEquals(name, send.getStringExtra(Intent.EXTRA_TITLE));
            Uri uri = (Uri) send.getParcelableExtra(Intent.EXTRA_STREAM);
            assertNotNull(uri);
            assertEquals(DiagnosticArchiveProvider.uriFor(app, archive), uri);
            assertNotNull(send.getClipData());
            assertEquals(uri, send.getClipData().getItemAt(0).getUri());
            assertNotNull(chooser.getClipData());
            assertEquals(uri, chooser.getClipData().getItemAt(0).getUri());
            assertTrue((send.getFlags() & Intent.FLAG_GRANT_READ_URI_PERMISSION) != 0);
            assertTrue((chooser.getFlags() & Intent.FLAG_GRANT_READ_URI_PERMISSION) != 0);
        } finally {
            assertTrue(archive.delete());
        }
    }

    private static String read(ZipFile zip, String name) throws Exception {
        try (InputStream input = zip.getInputStream(zip.getEntry(name))) {
            return new String(input.readAllBytes(), StandardCharsets.UTF_8);
        }
    }
}
