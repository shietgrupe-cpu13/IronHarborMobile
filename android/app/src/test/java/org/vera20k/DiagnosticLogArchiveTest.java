package org.vera20k;

import static org.junit.Assert.*;

import java.io.File;
import java.io.FileNotFoundException;
import java.io.InputStream;
import java.nio.file.Files;
import java.util.Enumeration;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

public class DiagnosticLogArchiveTest {
    @Rule public TemporaryFolder temporary = new TemporaryFolder();

    @Test public void exportsCurrentEngineLogAndPanicReportWithoutPriorSessionOrPrivateFiles() throws Exception {
        File files = temporary.newFolder("files");
        File logs = new File(files, "Logs");
        assertTrue(logs.mkdir());
        byte[] current = new byte[2 * 1024 * 1024 + 37];
        for (int i = 0; i < current.length; i++) current[i] = (byte) (i * 31);
        Files.write(new File(logs, "ra2.log").toPath(), current);
        Files.write(new File(logs, "ra2.log.1").toPath(), "previous-session".getBytes());
        Files.write(new File(files, "except.txt").toPath(), "panic backtrace".getBytes());
        File config = new File(files, "Config");
        assertTrue(config.mkdir());
        Files.write(new File(config, "config.toml").toPath(), "private config".getBytes());

        DiagnosticLogArchive.ExportBundle bundle = DiagnosticLogArchive.create(
                files, temporary.newFolder("cache"), "device summary", "app-uid logcat");
        assertEquals(2, bundle.logFileCount);
        assertTrue(bundle.crashReportIncluded);

        try (ZipFile zip = new ZipFile(bundle.file)) {
            assertArrayEquals(current, readEntry(zip, "logs/ra2.log"));
            assertEquals("previous-session", new String(readEntry(zip, "logs/ra2.log.1")));
            assertEquals("panic backtrace", new String(readEntry(zip, "crash/except.txt")));
            assertEquals("device summary", new String(readEntry(zip, "diagnostics.txt")));
            assertEquals("app-uid logcat", new String(readEntry(zip, "android-logcat.txt")));
            assertNotNull(zip.getEntry("contents.txt"));
            assertNotNull(zip.getEntry("manifest.json"));
            Enumeration<? extends ZipEntry> entries = zip.entries();
            while (entries.hasMoreElements()) {
                assertFalse("unrelated app-private files must not be exported",
                        entries.nextElement().getName().contains("config.toml"));
            }
        }
    }

    @Test public void exportsSessionFoldersOnceAndSkipsUnlistedFiles() throws Exception {
        File files = temporary.newFolder("session-files");
        File sessions = new File(files, "Diagnostics/Sessions");
        assertTrue(sessions.mkdirs());
        // Four sessions: only the newest three are exported.
        for (int i = 1; i <= 4; i++) {
            File session = new File(sessions, "session-2026120" + i + "-game-p" + i);
            assertTrue(session.mkdirs());
            Files.write(new File(session, "session.json").toPath(),
                    ("{\"session_id\":\"" + session.getName() + "\"}").getBytes());
            Files.write(new File(session, "ra2.log").toPath(), ("engine " + i).getBytes());
            Files.write(new File(session, "performance-001.csv").toPath(), "tick,ms\n".getBytes());
            File crash = new File(session, "crash");
            assertTrue(crash.mkdir());
            Files.write(new File(crash, "except.txt").toPath(), ("panic " + i).getBytes());
            Files.write(new File(session, "private.txt").toPath(), "secret".getBytes());
        }

        DiagnosticLogArchive.ExportBundle bundle = DiagnosticLogArchive.create(
                files, temporary.newFolder("session-cache"), "summary");
        assertTrue(bundle.file.getName().startsWith("ironharbor-diagnostics-"));

        try (ZipFile zip = new ZipFile(bundle.file)) {
            for (int i = 1; i <= 4; i++) {
                String prefix = "sessions/session-2026120" + i + "-game-p" + i + "/";
                assertNotNull(zip.getEntry(prefix + "session.json"));
                assertNotNull(zip.getEntry(prefix + "ra2.log"));
                assertNotNull(zip.getEntry(prefix + "performance-001.csv"));
                assertNotNull(zip.getEntry(prefix + "crash/except.txt"));
                assertNull("only listed session files are exported",
                        zip.getEntry(prefix + "private.txt"));
            }
            String manifest = new String(readEntry(zip, "manifest.json"));
            assertTrue(manifest.contains("sessions/session-20261204-game-p4/ra2.log"));
        }
    }

    private static byte[] readEntry(ZipFile zip, String name) throws Exception {
        try (InputStream input = zip.getInputStream(zip.getEntry(name))) {
            return input.readAllBytes();
        }
    }

    @Test public void exportsOnlyTheCsvNamedByTheCurrentSessionMarker() throws Exception {
        File files = temporary.newFolder("perf-files");
        File perf = new File(files, "perf");
        assertTrue(perf.mkdir());
        File stale = new File(perf, "perf-100-1.csv");
        Files.write(stale.toPath(), "earlier-session".getBytes());
        File fresh = new File(perf, "perf-200-1.csv");
        Files.write(fresh.toPath(),
                "tick,working_set_mb\n1,2345.9\n".getBytes());
        Files.write(new File(perf, "current-session.txt").toPath(),
                "perf-200-1.csv\n".getBytes());
        Files.write(new File(perf, "private.csv").toPath(), "secret".getBytes());
        DiagnosticLogArchive.ExportBundle bundle = DiagnosticLogArchive.create(
                files, temporary.newFolder("perf-cache"), "summary");
        try (ZipFile zip = new ZipFile(bundle.file)) {
            assertEquals("tick,working_set_mb\n1,2345.9\n",
                    new String(readEntry(zip, "perf/perf-200-1.csv")));
            assertNull(zip.getEntry("perf/perf-100-1.csv"));
            assertNull(zip.getEntry("perf/private.csv"));
            assertTrue(new String(readEntry(zip, "contents.txt")).contains("process RSS"));
        }
    }

    @Test public void omitsPriorSessionCsvWhenNoCurrentSessionMarkerExists() throws Exception {
        File files = temporary.newFolder("stale-perf-files");
        File perf = new File(files, "perf");
        assertTrue(perf.mkdir());
        File stale = new File(perf, "perf-100-1.csv");
        Files.write(stale.toPath(), "old capture".getBytes());

        DiagnosticLogArchive.ExportBundle bundle = DiagnosticLogArchive.create(
                files, temporary.newFolder("stale-perf-cache"), "summary");
        try (ZipFile zip = new ZipFile(bundle.file)) {
            assertNull(zip.getEntry("perf/perf-100-1.csv"));
            assertTrue(new String(readEntry(zip, "contents.txt"))
                    .contains("captures from earlier sessions were omitted"));
        }
    }

    @Test public void rejectsInvalidCurrentSessionMarkerWithoutScanningOtherCsvFiles() throws Exception {
        File files = temporary.newFolder("invalid-perf-files");
        File perf = new File(files, "perf");
        assertTrue(perf.mkdir());
        File current = new File(perf, "perf-200-1.csv");
        Files.write(current.toPath(), "current".getBytes());
        Files.write(new File(perf, "current-session.txt").toPath(),
                "../perf-200-1.csv\n".getBytes());

        DiagnosticLogArchive.ExportBundle bundle = DiagnosticLogArchive.create(
                files, temporary.newFolder("invalid-perf-cache"), "summary");
        try (ZipFile zip = new ZipFile(bundle.file)) {
            assertNull(zip.getEntry("perf/perf-200-1.csv"));
        }
    }

    @Test public void shareResolverAllowsOnlyAnExistingGeneratedZipInTheCacheExportFolder() throws Exception {
        File cache = temporary.newFolder("cache");
        File exports = new File(cache, "diagnostic-exports");
        assertTrue(exports.mkdir());
        File archive = new File(exports, "full-diagnostics-123-456.zip");
        Files.write(archive.toPath(), new byte[] {1, 2, 3});

        assertEquals(archive.getCanonicalFile(), DiagnosticLogArchive.resolveShareableArchive(
                cache, archive.getName()));
        assertThrows(FileNotFoundException.class,
                () -> DiagnosticLogArchive.resolveShareableArchive(cache, "../secret.zip"));
        assertThrows(FileNotFoundException.class,
                () -> DiagnosticLogArchive.resolveShareableArchive(cache, "full-diagnostics-1-2.zip"));
        assertThrows(FileNotFoundException.class,
                () -> DiagnosticLogArchive.resolveShareableArchive(cache, "full-diagnostics-1-2.txt"));
    }

    @Test public void repeatedExportsIgnorePreviousArchivesAndUnrecognizedFiles() throws Exception {
        File files = temporary.newFolder("repeat-files");
        File logs = new File(files, "Logs");
        assertTrue(logs.mkdir());
        StringBuilder engineText = new StringBuilder(2_816_076);
        while (engineText.length() < 2_816_076) engineText.append("[INFO] game initialization completed\n");
        Files.write(new File(logs, "ra2.log").toPath(), engineText.toString().getBytes(java.nio.charset.StandardCharsets.UTF_8));
        Files.write(new File(logs, "ra2.log.1").toPath(), "older engine session\n".getBytes(java.nio.charset.StandardCharsets.UTF_8));
        Files.write(new File(logs, "launcher-preflight-latest.txt").toPath(), "mod load 41 ms\n".getBytes(java.nio.charset.StandardCharsets.UTF_8));
        Files.write(new File(logs, "config.toml").toPath(), "private config".getBytes());
        Files.write(new File(logs, "unknown.txt").toPath(), "not a recognized diagnostic".getBytes());
        Files.write(new File(logs, "export.zip").toPath(), new byte[1024]);
        Files.write(new File(logs, "export.zip.partial").toPath(), new byte[1024]);
        Files.write(new File(logs, "full-diagnostics-1-2.txt").toPath(), new byte[1024]);
        File nested = new File(logs, "old");
        assertTrue(nested.mkdir());
        Files.write(new File(nested, "old-diagnostic.zip").toPath(), new byte[1024]);

        File cache = temporary.newFolder("repeat-cache");
        String summary = "device summary";
        String logcat = "Vulkan initialization completed";
        String startup = "reason=ANR\nFATAL EXCEPTION\nnative abort stack";
        DiagnosticLogArchive.ExportBundle first = DiagnosticLogArchive.create(
                files, cache, summary, logcat, startup);
        File priorExportInLogs = new File(logs, first.file.getName());
        Files.copy(first.file.toPath(), priorExportInLogs.toPath());

        DiagnosticLogArchive.ExportBundle second = DiagnosticLogArchive.create(
                files, cache, summary, logcat, startup);
        assertEquals(first.file.length(), second.file.length());
        assertTrue("existing user-accessible export must not be deleted", priorExportInLogs.isFile());
        assertTrue(second.file.length() <= DiagnosticLogArchive.MAX_ARCHIVE_BYTES);
        try (ZipFile zip = new ZipFile(second.file)) {
            assertNotNull(zip.getEntry("logs/ra2.log"));
            assertNotNull(zip.getEntry("logs/ra2.log.1"));
            assertNotNull(zip.getEntry("logs/launcher-preflight-latest.txt"));
            assertNotNull(zip.getEntry("startup-diagnostics.txt"));
            assertNull(zip.getEntry("logs/export.zip"));
            assertNull(zip.getEntry("logs/export.zip.partial"));
            assertNull(zip.getEntry("logs/full-diagnostics-1-2.txt"));
            assertNull(zip.getEntry("logs/unknown.txt"));
            assertNull(zip.getEntry("logs/config.toml"));
            assertNull(zip.getEntry("logs/" + first.file.getName()));
            assertNull(zip.getEntry("logs/old/old-diagnostic.zip"));
            assertTrue(new String(readEntry(zip, "startup-diagnostics.txt"))
                    .contains("native abort stack"));
        }
    }

    @Test public void oversizedEngineLogKeepsTheLatestFatalDetails() throws Exception {
        File files = temporary.newFolder("bounded-files");
        File logs = new File(files, "Logs");
        assertTrue(logs.mkdir());
        File engineLog = new File(logs, "ra2.log");
        byte[] oldPrefix = new byte[10 * 1024 * 1024 + 256];
        java.util.Arrays.fill(oldPrefix, (byte) 'x');
        Files.write(engineLog.toPath(), oldPrefix);
        Files.write(engineLog.toPath(), "\nFATAL EXCEPTION: Vulkan device lost\n".getBytes(java.nio.charset.StandardCharsets.UTF_8), java.nio.file.StandardOpenOption.APPEND);

        DiagnosticLogArchive.ExportBundle bundle = DiagnosticLogArchive.create(
                files, temporary.newFolder("bounded-cache"), "summary", "logcat");
        try (ZipFile zip = new ZipFile(bundle.file)) {
            String contents = new String(readEntry(zip, "logs/ra2.log"));
            assertTrue(contents.contains("FATAL EXCEPTION: Vulkan device lost"));
            assertTrue(contents.startsWith("[Earlier bytes omitted;"));
            assertTrue(readEntry(zip, "logs/ra2.log").length <= 10 * 1024 * 1024 + 256);
        }
        assertTrue(bundle.file.length() <= DiagnosticLogArchive.MAX_ARCHIVE_BYTES);
    }

    @Test public void exportsLowercaseLogsStartupStagesAndLatestThreeSessionLogs() throws Exception {
        File files = temporary.newFolder("session-export-files");
        File lowerLogs = new File(files, "logs");
        assertTrue(lowerLogs.mkdir());
        Files.write(new File(lowerLogs, "ra2.log").toPath(), "lowercase engine log".getBytes());
        Files.write(new File(lowerLogs, "android-startup-stages.txt").toPath(),
                "SESSION|pid=99|started_utc_ms=1\nSTAGE_END|engine_initialization|ok|10ms|+10ms|ready\n".getBytes());

        File sessionLogs = temporary.newFolder("external-session-logs");
        for (int i = 1; i <= 4; i++) {
            Files.write(
                    new File(sessionLogs, "session-20261207-04000" + i + "-launcher-p10" + i + ".log").toPath(),
                    ("session-" + i).getBytes());
        }

        DiagnosticLogArchive.ExportBundle bundle = DiagnosticLogArchive.create(
                files,
                temporary.newFolder("session-export-cache"),
                "summary",
                "logcat",
                "startup",
                sessionLogs);
        assertEquals(1, bundle.logFileCount);
        try (ZipFile zip = new ZipFile(bundle.file)) {
            assertEquals("lowercase engine log", new String(readEntry(zip, "logs/ra2.log")));
            assertTrue(new String(readEntry(zip, "logs/android-startup-stages.txt"))
                    .contains("engine_initialization"));
            assertNull("oldest session beyond latest 3 is omitted from ZIP",
                    zip.getEntry("sessions/session-20261207-040001-launcher-p101.log"));
            assertNotNull(zip.getEntry("sessions/session-20261207-040002-launcher-p102.log"));
            assertNotNull(zip.getEntry("sessions/session-20261207-040003-launcher-p103.log"));
            assertNotNull(zip.getEntry("sessions/session-20261207-040004-launcher-p104.log"));
        }
    }
}
