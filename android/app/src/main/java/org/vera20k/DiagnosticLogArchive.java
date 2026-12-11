package org.vera20k;

import android.content.Context;
import android.os.Environment;
import android.os.Process;

import java.io.BufferedInputStream;
import java.io.BufferedOutputStream;
import java.io.File;
import java.io.FilterOutputStream;
import java.io.FileInputStream;
import java.io.FileNotFoundException;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.StandardCopyOption;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.regex.Pattern;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;
import java.util.zip.ZipOutputStream;

/** Builds a shareable archive from the user-managed engine logs. */
final class DiagnosticLogArchive {
    private static final String EXPORT_DIRECTORY = "diagnostic-exports";
    private static final int MAX_STAGED_ARCHIVES = 10;
    static final long MAX_ARCHIVE_BYTES = 32L * 1024 * 1024;
    private static final long MAX_ENGINE_LOG_BYTES = 10L * 1024 * 1024;
    private static final long MAX_CRASH_REPORT_BYTES = 1024L * 1024;
    private static final long MAX_STARTUP_REPORT_BYTES = 2L * 1024 * 1024;
    private static final long MAX_ANDROID_LOGCAT_BYTES = 2L * 1024 * 1024;
    private static final long MAX_DIAGNOSTIC_SUMMARY_BYTES = 512L * 1024;
    private static final long MAX_PREFLIGHT_BYTES = 256L * 1024;
    private static final long MAX_STAGE_TRACE_BYTES = 256L * 1024;
    private static final long MAX_SESSION_LOG_BYTES = 2L * 1024 * 1024;
    private static final int MAX_EXPORTED_SESSION_LOGS = 3;
    // A full rotated segment (10 MB target) fits whole.
    private static final long MAX_PERF_CSV_BYTES = 11L * 1024 * 1024;
    static final String EXPORTS_DIRECTORY = "Exports";
    static final String SESSIONS_DIRECTORY = "Sessions";
    private static final int MAX_SESSIONS_EXPORTED = 10;
    /** Session files share this much of the archive; the rest keeps logs and reports room. */
    private static final long SESSION_EXPORT_BUDGET_BYTES = 12L * 1024 * 1024;
    /** Below this there is no room for a useful session file. */
    private static final long MIN_SESSION_FILE_BYTES = 4L * 1024;
    private static final Pattern SESSION_FILE_NAME = Pattern.compile(
            "(?i)(session\\.json|ra2(-[0-9TZ]+)?\\.log(\\.gz)?|android-startup-stages\\.txt|android\\.log"
                    + "|map-picture\\.log|performance-[0-9]{3}\\.csv|except\\.txt)");
    /** New exports, and the older {@code full-diagnostics} names still on disk. */
    private static final Pattern EXPORT_ARCHIVE_NAME = Pattern.compile(
            "(?i)(ironharbor-diagnostics-[0-9]+-[0-9]+(?:-[a-z0-9._-]{1,40})?"
                    + "|full-diagnostics-[0-9]+-[0-9]+)\\.zip");
    private static final String CURRENT_PERF_SESSION_FILE = "current-session.txt";
    private static final Pattern SECRET_HEADER_PATTERN = Pattern.compile(
            "(?i)(Authorization\\s*:\\s*(?:Bearer\\s+)?|Bearer\\s+)([^\\s\\r\\n]+)");
    private static final Pattern SECRET_KV_PATTERN = Pattern.compile(
            "(?i)\\b(token|password|passwd|secret|api_key|apikey)\\s*([=:])\\s*([^\\s,;\\r\\n]+)");

    private DiagnosticLogArchive() {}

    static ExportBundle createZip(Context context, File dataDir) throws IOException {
        File effectiveRoot = dataDir;
        if (effectiveRoot == null || !effectiveRoot.isDirectory()) {
            File remembered = LauncherDataRootPointer.read(context.getFilesDir());
            if (remembered != null && remembered.isDirectory()) effectiveRoot = remembered;
        }
        // Private session/crash evidence is passed separately below; it is never
        // a substitute for the user-managed data root.
        if (effectiveRoot == null || !effectiveRoot.isDirectory()) {
            effectiveRoot = AndroidSharedStoragePath.defaultDataRoot(Environment.getExternalStorageDirectory());
        }
        StringBuilder report = new StringBuilder(2048);
        report.append("Iron Harbor Mobile unified diagnostics\n");
        report.append("Generated UTC: ").append(Instant.now()).append('\n');
        report.append("Data root: ").append(effectiveRoot.getAbsolutePath()).append('\n');
        report.append("Build: ").append(appVersionLabel(context)).append('\n');
        report.append("Source commit: ").append(appSourceSha(context)).append('\n');
        StartupStageDigest.Parsed stage = SessionDiagnostics.latestStageDigest(context);
        if (stage.present) {
            report.append("\n--- LATEST STARTUP STAGE TRACE ---\n").append(stage.formatSummary());
        }
        String pendingCrash = SessionDiagnostics.pendingCrashSummary(context);
        if (pendingCrash != null) {
            report.append("\n--- PENDING CRASH SUMMARY ---\n").append(pendingCrash).append('\n');
        }
        report.append('\n').append(DeviceProfile.describe(context));
        String logcat = AndroidLogcatCapture.capture(Process.myUid(), context.getCacheDir());
        String startupDiag = StartupDiagnostics.latestReportText(context);
        return create(
                effectiveRoot,
                context.getCacheDir(),
                report.toString(),
                logcat,
                startupDiag,
                SessionDiagnostics.sessionDirectory(context.getFilesDir()),
                context.getFilesDir(),
                appVersionLabel(context));
    }

    /** One completed archive for a system document picker or another export route. */
    static File createZipFile(Context context, File dataDir) throws IOException {
        return createZip(context, dataDir).file;
    }

    /** The installed version and session, used in the export file name; never fails an export. */
    private static String appVersionLabel(Context context) {
        try {
            android.content.pm.PackageInfo info =
                    context.getPackageManager().getPackageInfo(context.getPackageName(), 0);
            String version = info.versionName == null ? "dev" : info.versionName;
            String session = SessionDiagnostics.sessionDirectory(context.getFilesDir()).getName();
            return version + "-" + info.versionCode + "-" + session;
        } catch (Throwable ignored) {
            return "dev";
        }
    }

    /** The source commit stamped into the APK resources, for the archive's build identity. */
    private static String appSourceSha(Context context) {
        int id = context.getResources()
                .getIdentifier("app_source_sha", "string", context.getPackageName());
        return id == 0 ? "unknown" : context.getString(id);
    }

    /**
     * Copy a saved export into the cache directory the share provider serves,
     * so Share Again uses the same least-privilege content URI as a fresh share.
     */
    static File stageForSharing(Context context, File archive) throws IOException {
        if (archive == null || !archive.isFile() || !isExportArchiveName(archive.getName())) {
            throw new FileNotFoundException("Diagnostic archive is not available");
        }
        File directory = new File(context.getFilesDir(), EXPORT_DIRECTORY).getCanonicalFile();
        if (!directory.isDirectory() && !directory.mkdirs()) {
            throw new IOException("Could not create diagnostic export directory");
        }
        File staged = new File(directory, archive.getName()).getCanonicalFile();
        if (!staged.equals(archive.getCanonicalFile())) {
            copyAndVerifyArchive(archive, staged);
        } else {
            verifyArchive(staged);
        }
        pruneOldExports(directory, MAX_STAGED_ARCHIVES);
        return staged;
    }

    static File createZipAndSave(Context context, File dataDir) throws IOException {
        if (dataDir == null || !dataDir.isDirectory()) {
            File remembered = LauncherDataRootPointer.read(context.getFilesDir());
            if (remembered != null && remembered.isDirectory()) dataDir = remembered;
        }
        if (dataDir == null || !dataDir.isDirectory()) {
            throw new IOException("Documents/RA2Harbor is unavailable; diagnostics were not saved privately");
        }
        ExportBundle bundle = createZip(context, dataDir);
        File targetDir = new File(new File(dataDir, "Diagnostics"), "Exports");
        if (!targetDir.isDirectory() && !targetDir.mkdirs()) {
            throw new IOException("Could not create Documents/RA2Harbor/Diagnostics/Exports");
        }
        File dest = new File(targetDir, bundle.file.getName());
        copyAndVerifyArchive(bundle.file, dest);
        pruneOldExports(targetDir, 10);
        // Only after the archive is safely written: retained evidence may be trimmed.
        SessionDiagnostics.pruneArchivedSessions(dataDir);
        return dest;
    }

    static ExportBundle create(File filesDir, File cacheDir, String report) throws IOException {
        return create(filesDir, cacheDir, report, "Android logcat was not captured.");
    }

    static ExportBundle create(File filesDir, File cacheDir, String report, String androidLogcat)
            throws IOException {
        return create(filesDir, cacheDir, report, androidLogcat, "");
    }

    static ExportBundle create(
            File filesDir,
            File cacheDir,
            String report,
            String androidLogcat,
            String startupDiagnostics) throws IOException {
        return create(
                filesDir,
                cacheDir,
                report,
                androidLogcat,
                startupDiagnostics,
                new File(filesDir, SessionDiagnostics.PRIVATE_DIR_NAME));
    }

    static ExportBundle create(
            File filesDir,
            File cacheDir,
            String report,
            String androidLogcat,
            String startupDiagnostics,
            File sessionLogsDir) throws IOException {
        return create(filesDir, cacheDir, report, androidLogcat, startupDiagnostics, sessionLogsDir, null);
    }

    static ExportBundle create(
            File filesDir,
            File cacheDir,
            String report,
            String androidLogcat,
            String startupDiagnostics,
            File sessionLogsDir,
            File fallbackFilesDir) throws IOException {
        return create(filesDir, cacheDir, report, androidLogcat, startupDiagnostics, sessionLogsDir,
                fallbackFilesDir, "dev");
    }

    /** One export at a time: two concurrent exports could otherwise race on names and pruning. */
    private static final Object EXPORT_LOCK = new Object();

    static ExportBundle create(
            File filesDir,
            File cacheDir,
            String report,
            String androidLogcat,
            String startupDiagnostics,
            File sessionLogsDir,
            File fallbackFilesDir,
            String buildLabel) throws IOException {
        synchronized (EXPORT_LOCK) {
            return createLocked(filesDir, cacheDir, report, androidLogcat, startupDiagnostics,
                    sessionLogsDir, fallbackFilesDir, buildLabel);
        }
    }

    private static ExportBundle createLocked(
            File filesDir,
            File cacheDir,
            String report,
            String androidLogcat,
            String startupDiagnostics,
            File sessionLogsDir,
            File fallbackFilesDir,
            String buildLabel) throws IOException {
        File exportDirectory = new File(cacheDir, EXPORT_DIRECTORY).getCanonicalFile();
        if (!exportDirectory.isDirectory() && !exportDirectory.mkdirs()) {
            throw new IOException("Could not create diagnostic export directory");
        }

        List<File> children = regularLogChildren(filesDir);
        File perfCsv = currentSessionPerfCsv(new File(filesDir, "perf"));
        if (perfCsv == null && fallbackFilesDir != null && !fallbackFilesDir.equals(filesDir)) {
            perfCsv = currentSessionPerfCsv(new File(fallbackFilesDir, "perf"));
        }
        List<File> logs = new ArrayList<>();
        children.stream()
                .filter(file -> isEngineLogFile(file.getName()) || file.getName().equals("launcher-preflight-latest.txt"))
                .forEach(logs::add);
        File stageTrace = children.stream()
                .filter(file -> file.getName().equals(StartupStageDigest.FILE_NAME))
                .findFirst().orElse(null);
        List<File> sessionLogs = recentSessionLogs(sessionLogsDir);
        List<File> crashReports = new ArrayList<>();
        children.stream().filter(DiagnosticLogArchive::isCrashReport)
                .limit(2).forEach(crashReports::add);
        File panicReport = regularFile(new File(filesDir, "except.txt"));
        List<SessionFile> sessionFiles = diagnosticSessionFiles(filesDir, fallbackFilesDir);
        String fileName = exportFileName(buildLabel);
        File archive = new File(exportDirectory, fileName);
        File partial = new File(exportDirectory, fileName + ".partial");

        try (ZipOutputStream zip = new ZipOutputStream(new BufferedOutputStream(
                new SizeLimitedOutputStream(new FileOutputStream(partial), MAX_ARCHIVE_BYTES)))) {
            // No entry name is ever written twice, whatever the file system's case rules
            // or overlapping source folders: a duplicate entry would abort the whole export.
            Set<String> written = new HashSet<>();
            putText(zip, written, "diagnostics.txt", report, MAX_DIAGNOSTIC_SUMMARY_BYTES);
            putText(zip, written, "android-logcat.txt", androidLogcat, MAX_ANDROID_LOGCAT_BYTES);
            if (hasText(startupDiagnostics)) {
                putText(zip, written, "startup-diagnostics.txt", startupDiagnostics, MAX_STARTUP_REPORT_BYTES);
            }
            putText(zip, written, "contents.txt",
                    contentsReport(logs, stageTrace, sessionLogs, crashReports, panicReport, startupDiagnostics, perfCsv)
                            + sessionContentsReport(sessionFiles),
                    MAX_DIAGNOSTIC_SUMMARY_BYTES);
            putText(zip, written, "manifest.json",
                    buildManifestJson(logs, stageTrace, sessionLogs, crashReports, panicReport, startupDiagnostics, perfCsv,
                            sessionFiles),
                    MAX_DIAGNOSTIC_SUMMARY_BYTES);
            if (perfCsv != null) {
                putBoundedFile(zip, written, "perf/" + perfCsv.getName(), perfCsv, MAX_PERF_CSV_BYTES);
            }
            for (File log : logs) {
                long limit = log.getName().equals("launcher-preflight-latest.txt")
                        ? MAX_PREFLIGHT_BYTES : MAX_ENGINE_LOG_BYTES;
                putBoundedFile(zip, written, "logs/" + log.getName(), log, limit);
            }
            if (stageTrace != null) {
                putBoundedFile(zip, written, "logs/" + stageTrace.getName(), stageTrace, MAX_STAGE_TRACE_BYTES);
            }
            for (File sessionLog : sessionLogs) {
                putBoundedFile(zip, written, "sessions/" + sessionLog.getName(), sessionLog, MAX_SESSION_LOG_BYTES);
            }
            for (SessionFile sessionFile : sessionFiles) {
                putBoundedFile(zip, written, sessionFile.entryName, sessionFile.file, sessionFile.limit);
            }
            if (panicReport != null) {
                putBoundedFile(zip, written, "crash/except.txt", panicReport, MAX_CRASH_REPORT_BYTES);
            }
            for (File crashReport : crashReports) {
                putBoundedFile(zip, written, "crash/" + crashReport.getName(), crashReport, MAX_CRASH_REPORT_BYTES);
            }
        } catch (IOException error) {
            // Do not leave a partial archive that could be shared as complete.
            partial.delete();
            throw error;
        }

        // A readable, CRC-checked archive only: a truncated or corrupt one must
        // never be made available to the share sheet or document picker.
        try {
            verifyArchive(partial);
        } catch (IOException error) {
            partial.delete();
            throw error;
        }
        if (!partial.renameTo(archive)) {
            partial.delete();
            throw new IOException("Could not finalize diagnostic ZIP");
        }
        pruneOldExports(exportDirectory, 5);
        return new ExportBundle(archive, logs.size(), panicReport != null);
    }

    /** Copy into a stable directory, verify every ZIP entry, then expose the completed file. */
    private static void copyAndVerifyArchive(File source, File destination) throws IOException {
        if (!source.isFile() || source.length() <= 0L) {
            throw new FileNotFoundException("Diagnostic archive is missing or empty");
        }
        File partial = new File(destination.getParentFile(), destination.getName() + ".partial");
        partial.delete();
        try {
            Files.copy(source.toPath(), partial.toPath(), StandardCopyOption.REPLACE_EXISTING);
            if (partial.length() != source.length()) {
                throw new IOException("Diagnostic archive copy is incomplete");
            }
            verifyArchive(partial);
            try {
                Files.move(partial.toPath(), destination.toPath(),
                        StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
            } catch (java.nio.file.AtomicMoveNotSupportedException ignored) {
                Files.move(partial.toPath(), destination.toPath(), StandardCopyOption.REPLACE_EXISTING);
            }
        } catch (IOException error) {
            partial.delete();
            throw error;
        }
    }

    /** Read every entry to EOF so ZIP CRC failures are detected before export. */
    private static void verifyArchive(File archive) throws IOException {
        try (ZipFile zip = new ZipFile(archive)) {
            if (zip.size() == 0) throw new IOException("Diagnostic ZIP is empty");
            byte[] buffer = new byte[16 * 1024];
            java.util.Enumeration<? extends ZipEntry> entries = zip.entries();
            while (entries.hasMoreElements()) {
                ZipEntry entry = entries.nextElement();
                if (entry.isDirectory()) continue;
                try (InputStream input = zip.getInputStream(entry)) {
                    while (input.read(buffer) != -1) { /* verify full entry and CRC */ }
                }
            }
        }
    }

    private static void pruneOldExports(File exportDirectory, int keepCount) {
        File[] files = exportDirectory.listFiles((dir, name) ->
                isExportArchiveName(name));
        if (files == null || files.length <= keepCount) return;
        java.util.Arrays.sort(files, Comparator.comparingLong(File::lastModified).reversed());
        for (int i = keepCount; i < files.length; i++) {
            files[i].delete();
        }
    }

    static File resolveShareableArchive(File filesDir, String name) throws FileNotFoundException {
        if (name == null || !isExportArchiveName(name)) {
            throw new FileNotFoundException("Invalid diagnostic archive name");
        }
        try {
            File exportDirectory = new File(filesDir, EXPORT_DIRECTORY).getCanonicalFile();
            File archive = new File(exportDirectory, name).getCanonicalFile();
            if (!exportDirectory.equals(archive.getParentFile())
                    || !archive.isFile()
                    || Files.isSymbolicLink(archive.toPath())) {
                throw new FileNotFoundException("Diagnostic archive is not available");
            }
            return archive;
        } catch (IOException error) {
            FileNotFoundException missing = new FileNotFoundException("Diagnostic archive is not available");
            missing.initCause(error);
            throw missing;
        }
    }

    private static List<File> regularLogChildren(File filesDir) throws IOException {
        File upper = new File(filesDir, "Logs");
        List<File> result = new ArrayList<>(regularDirectChildren(upper));
        File lower = new File(filesDir, "logs");
        if (lower.isDirectory() && (!upper.isDirectory()
                || !upper.getCanonicalFile().equals(lower.getCanonicalFile()))) {
            result.addAll(regularDirectChildren(lower));
            result.sort(Comparator.comparing(File::getName));
        }
        return result;
    }

    private static List<File> recentSessionLogs(File sessionLogsDir) throws IOException {
        if (sessionLogsDir == null || !sessionLogsDir.isDirectory()
                || Files.isSymbolicLink(sessionLogsDir.toPath())) {
            return java.util.Collections.emptyList();
        }
        List<File> all = SessionLogStore.listSessions(sessionLogsDir);
        int from = Math.max(0, all.size() - MAX_EXPORTED_SESSION_LOGS);
        List<File> selected = new ArrayList<>();
        for (int i = from; i < all.size(); i++) {
            File checked = regularFile(all.get(i));
            if (checked != null) selected.add(checked);
        }
        return selected;
    }

    /** One file from a diagnostics session folder, with its ZIP entry and byte cap. */
    private record SessionFile(File file, String entryName, long limit) {}

    /**
     * Files of the newest few diagnostics sessions under
     * {@code <data root>/Diagnostics/Sessions/<session>/}. A missing or unreadable tree yields
     * an empty list: an export must never fail because optional session files are absent.
     */
    private static List<SessionFile> diagnosticSessionFiles(File filesDir, File fallbackFilesDir)
            throws IOException {
        List<SessionFile> result = new ArrayList<>();
        long sessionBudget = SESSION_EXPORT_BUDGET_BYTES;
        List<File> diagnosticsRoots = new ArrayList<>();
        diagnosticsRoots.add(new File(filesDir, "Diagnostics"));
        if (fallbackFilesDir != null && !fallbackFilesDir.equals(filesDir)) {
            diagnosticsRoots.add(new File(fallbackFilesDir, "Diagnostics"));
        }
        for (File diagnostics : diagnosticsRoots) {
            File sessionsRoot = new File(diagnostics, SESSIONS_DIRECTORY);
            if (!sessionsRoot.isDirectory() || Files.isSymbolicLink(sessionsRoot.toPath())) continue;
            File canonicalRoot = sessionsRoot.getCanonicalFile();
            List<File> sessions = new ArrayList<>();
            File[] children = canonicalRoot.listFiles();
            if (children != null) {
                for (File child : children) {
                    if (child.isDirectory() && !Files.isSymbolicLink(child.toPath())) sessions.add(child);
                }
            }
            // Session folder names start with a UTC timestamp: the greatest name is newest.
            sessions.sort(Comparator.comparing(File::getName).reversed());
            int exported = 0;
            for (File session : sessions) {
                if (exported >= MAX_SESSIONS_EXPORTED || sessionBudget < MIN_SESSION_FILE_BYTES) break;
                File canonicalSession = session.getCanonicalFile();
                if (!canonicalRoot.equals(canonicalSession.getParentFile())) continue;
                List<File> files = new ArrayList<>();
                collectSessionFiles(canonicalSession, files, 0);
                List<SessionFile> entries = new ArrayList<>();
                for (File file : files) {
                    if (sessionBudget < MIN_SESSION_FILE_BYTES) break;
                    File canonical = file.getCanonicalFile();
                    if (!canonical.toPath().startsWith(canonicalSession.toPath())) continue;
                    if (!SESSION_FILE_NAME.matcher(file.getName()).matches()) continue;
                    String relative = canonicalSession.toPath().relativize(canonical.toPath())
                            .toString().replace(File.separatorChar, '/');
                    long limit = Math.min(sessionFileLimit(file.getName()), sessionBudget);
                    entries.add(new SessionFile(
                            canonical,
                            "sessions/" + canonicalSession.getName() + "/" + relative,
                            limit));
                    // Charge what the file actually holds, not its cap, or one
                    // small session would exhaust the budget of later ones.
                    sessionBudget -= Math.min(limit, file.length());
                }
                if (entries.isEmpty()) continue;
                exported++;
                result.addAll(entries);
            }
        }
        return result;
    }

    private static void collectSessionFiles(File directory, List<File> out, int depth) {
        if (depth > 3) return;
        File[] children = directory.listFiles();
        if (children == null) return;
        for (File child : children) {
            if (Files.isSymbolicLink(child.toPath())) continue;
            if (child.isDirectory()) {
                collectSessionFiles(child, out, depth + 1);
            } else if (child.isFile()) {
                out.add(child);
            }
        }
    }

    private static long sessionFileLimit(String name) {
        String lower = name.toLowerCase(Locale.ROOT);
        if (lower.matches("performance-[0-9]{3}\\.csv")) return MAX_PERF_CSV_BYTES;
        if (lower.equals("session.json")) return MAX_DIAGNOSTIC_SUMMARY_BYTES;
        if (lower.equals("android-startup-stages.txt")) return MAX_STAGE_TRACE_BYTES;
        if (lower.equals("except.txt")) return MAX_CRASH_REPORT_BYTES;
        return MAX_SESSION_LOG_BYTES;
    }

    private static String sessionContentsReport(List<SessionFile> sessionFiles) {
        if (sessionFiles.isEmpty()) return "";
        StringBuilder out = new StringBuilder("\nDiagnostics sessions (newest first):\n");
        for (SessionFile entry : sessionFiles) {
            appendBoundedFile(out, entry.entryName, entry.file, entry.limit);
        }
        return out.toString();
    }

    /** A unique export name; the label keeps it recognizable without trusting its characters. */
    private static String exportFileName(String buildLabel) {
        String label = buildLabel == null
                ? "" : buildLabel.toLowerCase(Locale.ROOT).replaceAll("[^a-z0-9._]+", "-");
        label = label.replaceAll("^[.-]+|[.-]+$", "");
        if (label.isEmpty()) label = "dev";
        if (label.length() > 40) label = label.substring(0, 40);
        return "ironharbor-diagnostics-" + System.currentTimeMillis() + "-"
                + Long.toUnsignedString(System.nanoTime()) + "-" + label + ".zip";
    }

    private static boolean isExportArchiveName(String name) {
        return name != null && EXPORT_ARCHIVE_NAME.matcher(name).matches();
    }

    private static List<File> regularDirectChildren(File directory) throws IOException {
        List<File> result = new ArrayList<>();
        File canonicalDirectory = directory.getCanonicalFile();
        File[] children = directory.listFiles();
        if (children != null) {
            for (File child : children) {
                File canonicalChild = child.getCanonicalFile();
                if (child.isFile()
                        && !Files.isSymbolicLink(child.toPath())
                        && canonicalDirectory.equals(canonicalChild.getParentFile())
                        && !isArchiveOrPartial(child.getName())) {
                    result.add(child);
                }
            }
        }
        result.sort(Comparator.comparing(File::getName));
        return result;
    }

    private static boolean isArchiveOrPartial(String name) {
        String lower = name.toLowerCase(Locale.ROOT);
        return lower.endsWith(".zip") || lower.endsWith(".partial")
                || lower.contains("full-diagnostics-")
                || lower.endsWith(".mix") || lower.endsWith(".big")
                || lower.endsWith(".bag") || lower.endsWith(".idx")
                || lower.endsWith(".wav") || lower.endsWith(".bik")
                || lower.endsWith(".vqa") || lower.endsWith(".shp")
                || lower.endsWith(".pal") || lower.endsWith(".csf");
    }

    private static boolean isEngineLogFile(String name) {
        String lower = name.toLowerCase(Locale.ROOT);
        if (isArchiveOrPartial(lower)) return false;
        return lower.equals("ra2.log") || lower.startsWith("ra2.log.");
    }

    private static boolean isCrashReport(File file) {
        String name = file.getName().toLowerCase(Locale.ROOT);
        if (isArchiveOrPartial(name)) return false;
        return name.equals("crash-report.txt") || name.equals("anr.txt")
                || name.equals("tombstone.txt") || name.matches("hs_err_pid[0-9]+\\.log");
    }

    private static File regularFile(File file) throws IOException {
        if (!file.isFile() || Files.isSymbolicLink(file.toPath())) {
            return null;
        }
        File canonical = file.getCanonicalFile();
        return file.getParentFile().getCanonicalFile().equals(canonical.getParentFile())
                ? file : null;
    }

    static File currentSessionPerfCsv(File directory) throws IOException {
        File session = regularFile(new File(directory, CURRENT_PERF_SESSION_FILE));
        if (session == null || session.length() > 128) return null;
        String name = new String(Files.readAllBytes(session.toPath()), StandardCharsets.UTF_8).trim();
        if (!name.matches("perf-[0-9]+-[0-9]+\\.csv")) return null;
        File csv = regularFile(new File(directory, name));
        return csv != null ? csv : null;
    }

    private static String contentsReport(
            List<File> logs, File stageTrace, List<File> sessionLogs, List<File> crashReports, File panicReport,
            String startupDiagnostics, File perfCsv) {
        StringBuilder contents = new StringBuilder(
                "Included current-session diagnostics and bounded best-effort Android logs:\n"
                        + "android-logcat.txt (filtered to this app UID; capture may be unavailable)\n");
        if (hasText(startupDiagnostics)) {
            contents.append("startup-diagnostics.txt (recent app exits and available crash/ANR traces)\n");
        }
        if (perfCsv != null) {
            appendBoundedFile(contents, "perf/" + perfCsv.getName(), perfCsv, MAX_PERF_CSV_BYTES);
            contents.append("perf working_set_mb and peak_working_set_mb are process RSS on Android, not PSS or GPU memory.\n");
        } else {
            contents.append("No current-session performance CSV was available; captures from earlier sessions were omitted.\n");
        }
        if (logs.isEmpty() && crashReports.isEmpty() && panicReport == null) {
            contents.append("No current engine log or panic report was present.\n");
        }
        for (File log : logs) {
            appendBoundedFile(contents, "logs/" + log.getName(), log,
                    log.getName().equals("launcher-preflight-latest.txt")
                            ? MAX_PREFLIGHT_BYTES : MAX_ENGINE_LOG_BYTES);
        }
        if (stageTrace != null) {
            appendBoundedFile(contents, "logs/" + stageTrace.getName(), stageTrace, MAX_STAGE_TRACE_BYTES);
        }
        for (File sessionLog : sessionLogs) {
            appendBoundedFile(contents, "sessions/" + sessionLog.getName(), sessionLog, MAX_SESSION_LOG_BYTES);
        }
        if (panicReport != null) {
            appendBoundedFile(contents, "crash/except.txt", panicReport, MAX_CRASH_REPORT_BYTES);
        }
        for (File crashReport : crashReports) {
            appendBoundedFile(contents, "crash/" + crashReport.getName(), crashReport,
                    MAX_CRASH_REPORT_BYTES);
        }
        return contents.toString();
    }

    private static void appendBoundedFile(StringBuilder report, String name, File file, long maxBytes) {
        report.append(name).append(" ( ").append(Math.min(file.length(), maxBytes)).append(" of ")
                .append(file.length()).append(" bytes");
        if (file.length() > maxBytes) report.append("; older bytes omitted, tail preserved");
        report.append(" )\n");
    }

    private static boolean hasText(String text) {
        return text != null && !text.trim().isEmpty();
    }

    private static String buildManifestJson(
            List<File> logs, File stageTrace, List<File> sessionLogs, List<File> crashReports, File panicReport,
            String startupDiagnostics, File perfCsv, List<SessionFile> sessionFiles) {
        StringBuilder json = new StringBuilder(1024);
        json.append("{\n");
        json.append("  \"schema\": 1,\n");
        json.append("  \"generated_utc\": \"")
                .append(Instant.now().truncatedTo(java.time.temporal.ChronoUnit.SECONDS))
                .append("\",\n");
        json.append("  \"crash_report_included\": ").append(panicReport != null || !crashReports.isEmpty()).append(",\n");
        json.append("  \"startup_diagnostics_included\": ").append(hasText(startupDiagnostics)).append(",\n");
        json.append("  \"perf_csv_included\": ")
                .append(perfCsv != null || sessionFiles.stream().anyMatch(
                        entry -> entry.entryName.toLowerCase(Locale.ROOT).endsWith(".csv")))
                .append(",\n");
        json.append("  \"files\": [\n");
        // One entry per file: overlapping sources must not list a log twice.
        Set<String> entries = new LinkedHashSet<>();
        if (perfCsv != null) entries.add("perf/" + perfCsv.getName());
        for (File log : logs) entries.add("logs/" + log.getName());
        if (stageTrace != null) entries.add("logs/" + stageTrace.getName());
        for (File s : sessionLogs) entries.add("sessions/" + s.getName());
        for (SessionFile s : sessionFiles) entries.add(s.entryName);
        if (panicReport != null) entries.add("crash/except.txt");
        for (File c : crashReports) entries.add("crash/" + c.getName());
        List<String> ordered = new ArrayList<>(entries);
        for (int i = 0; i < ordered.size(); i++) {
            json.append("    \"").append(ordered.get(i).replace("\"", "\\\"")).append("\"");
            if (i + 1 < ordered.size()) json.append(',');
            json.append('\n');
        }
        json.append("  ]\n");
        json.append("}\n");
        return json.toString();
    }

    static String redactSecrets(String text) {
        if (text == null || text.isEmpty()) return "";
        String redacted = SECRET_HEADER_PATTERN.matcher(text).replaceAll("$1[REDACTED]");
        return SECRET_KV_PATTERN.matcher(redacted).replaceAll("$1$2[REDACTED]");
    }

    /** Claims an entry name once, compared without case; false when it was already written. */
    private static boolean claim(Set<String> written, String name) {
        return written.add(name.toLowerCase(Locale.ROOT));
    }

    private static void putText(ZipOutputStream zip, Set<String> written, String name, String text,
                                long maxBytes) throws IOException {
        if (!claim(written, name)) return;
        zip.putNextEntry(new ZipEntry(name));
        byte[] bytes = redactSecrets(text).getBytes(StandardCharsets.UTF_8);
        if (bytes.length > maxBytes) {
            zip.write(bytes, 0, (int) maxBytes);
            zip.write(("\n[Remaining text omitted at the " + maxBytes + " byte safety limit.]\n")
                    .getBytes(StandardCharsets.UTF_8));
        } else {
            zip.write(bytes);
        }
        zip.closeEntry();
    }

    private static void putBoundedFile(ZipOutputStream zip, Set<String> written, String name, File file,
                                       long maxBytes) throws IOException {
        if (!claim(written, name)) return;
        zip.putNextEntry(new ZipEntry(name));
        try (BufferedInputStream input = new BufferedInputStream(new FileInputStream(file))) {
            byte[] buffer = new byte[32 * 1024];
            long omitted = Math.max(0, file.length() - maxBytes);
            if (omitted > 0) {
                zip.write(("[Earlier bytes omitted; final " + maxBytes + " of " + file.length()
                        + " bytes follow.]\n").getBytes(StandardCharsets.UTF_8));
                skipFully(input, omitted);
            }
            long remaining = Math.min(file.length(), maxBytes);
            int count;
            while (remaining > 0 && (count = input.read(buffer, 0, (int) Math.min(buffer.length, remaining))) != -1) {
                zip.write(buffer, 0, count);
                remaining -= count;
            }
        }
        zip.closeEntry();
    }

    private static void skipFully(InputStream input, long bytes) throws IOException {
        long remaining = bytes;
        while (remaining > 0) {
            long skipped = input.skip(remaining);
            if (skipped > 0) {
                remaining -= skipped;
            } else if (input.read() == -1) {
                throw new IOException("Unexpected end of diagnostic file while seeking its tail");
            } else {
                remaining--;
            }
        }
    }

    private static final class SizeLimitedOutputStream extends FilterOutputStream {
        private final long limit;
        private long written;

        SizeLimitedOutputStream(OutputStream output, long limit) {
            super(output);
            this.limit = limit;
        }

        @Override
        public void write(int value) throws IOException {
            requireCapacity(1);
            out.write(value);
            written++;
        }

        @Override
        public void write(byte[] bytes, int offset, int length) throws IOException {
            requireCapacity(length);
            out.write(bytes, offset, length);
            written += length;
        }

        private void requireCapacity(int length) throws IOException {
            if (length < 0 || written + length > limit) {
                throw new IOException("Diagnostic archive exceeds the " + limit + " byte safety limit");
            }
        }
    }

    static final class ExportBundle {
        final File file;
        final int logFileCount;
        final boolean crashReportIncluded;

        ExportBundle(File file, int logFileCount, boolean crashReportIncluded) {
            this.file = file;
            this.logFileCount = logFileCount;
            this.crashReportIncluded = crashReportIncluded;
        }
    }
}
