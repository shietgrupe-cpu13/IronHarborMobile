package org.vera20k;

import android.app.ActivityManager;
import android.app.Application;
import android.app.ApplicationExitInfo;
import android.content.Context;
import android.content.pm.PackageInfo;
import android.os.Build;
import android.os.Process;
import android.os.SystemClock;
import android.util.Log;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.io.PrintWriter;
import java.io.StringWriter;
import java.nio.channels.FileChannel;
import java.nio.channels.FileLock;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.Base64;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Supplier;

/**
 * Per-session diagnostic recorder that writes a timestamped log for each launcher or game
 * process start under {@code <filesDir>/session-logs/} and mirrors it to
 * {@code Documents/IronHarborLogs/}.
 *
 * <p>Existing sessions are never overwritten; retention is bounded by
 * {@link SessionLogStore#MAX_SESSIONS} and {@link SessionLogStore#MAX_TOTAL_BYTES}. All routine
 * I/O runs on a low-priority single-threaded daemon executor so UI, rendering and simulation
 * threads never block on storage. Every failure is caught locally so diagnostics can never
 * crash the application.
 */
final class SessionDiagnostics {
    private static final String TAG = "IronHarborDiagnostics";
    static final String PRIVATE_DIR_NAME = "session-logs";
    private static final int MAX_TRACE_BYTES = 256 * 1024;
    private static final int MAX_TEXT_TRACE_CHARS = 32 * 1024;
    private static final int MAX_PANIC_CHARS = 32 * 1024;

    private static final ScheduledExecutorService WORKER =
            Executors.newSingleThreadScheduledExecutor(runnable -> {
                Thread thread = new Thread(runnable, "iron-harbor-session-diagnostics");
                thread.setDaemon(true);
                thread.setPriority(Math.max(Thread.MIN_PRIORITY, Thread.NORM_PRIORITY - 2));
                return thread;
            });

    private static final AtomicReference<SessionDiagnostics> ACTIVE = new AtomicReference<>();
    private static volatile boolean crashHookInstalled;

    private final Context appContext;
    private final File sessionDir;
    private final Supplier<File> engineDataDirSupplier;
    private final SharedLogMirror mirror;
    private final int pid;
    private final String role;
    private final long sessionStartedUtcMs;
    private final long sessionStartedElapsedMs;
    private final AtomicReference<String> lastCompletedStage = new AtomicReference<>("none");
    private final AtomicReference<String> inProgressStage = new AtomicReference<>("none");
    private final AtomicBoolean markedCleanEnd = new AtomicBoolean(false);

    private File sessionFile;
    private SessionLogStore.Writer writer;

    SessionDiagnostics(
            Context appContext,
            File sessionDir,
            Supplier<File> engineDataDirSupplier,
            SharedLogMirror mirror,
            int pid,
            String role,
            long sessionStartedUtcMs) {
        this.appContext = appContext;
        this.sessionDir = sessionDir;
        this.engineDataDirSupplier = engineDataDirSupplier;
        this.mirror = mirror;
        this.pid = pid;
        this.role = role;
        this.sessionStartedUtcMs = sessionStartedUtcMs;
        this.sessionStartedElapsedMs = safeElapsedRealtime();
    }

    static synchronized void install(Application application) {
        Context context = application.getApplicationContext();
        String proc = StartupDiagnostics.processName(context);
        String pkg = application.getPackageName();
        // Skip the ephemeral :mappic preview service so thumbnail helpers do not churn session logs.
        if (proc != null && proc.endsWith(":mappic")) {
            return;
        }
        String role = (proc != null && proc.endsWith(":game")) ? "game" : "launcher";
        installCrashHookOnce();
        if (ACTIVE.get() != null) return;

        SessionDiagnostics instance = new SessionDiagnostics(
                context,
                new File(context.getFilesDir(), PRIVATE_DIR_NAME),
                () -> resolveEngineDataDir(context),
                new SharedLogMirror(context),
                Process.myPid(),
                role,
                System.currentTimeMillis());
        ACTIVE.set(instance);
        WORKER.execute(instance::openAndInitializeSync);
        if ("game".equals(role)) {
            // One-shot startup snapshot so pre-menu/early-match stages and GPU adapter reach
            // Documents/IronHarborLogs without any recurring gameplay timer.
            WORKER.schedule(instance::appendLiveEngineStagesSync, 4, TimeUnit.SECONDS);
        } else if (pkg.equals(proc)) {
            WORKER.schedule(instance::recoverPriorSessionsSync, 1500, TimeUnit.MILLISECONDS);
        }
    }

    private static synchronized void installCrashHookOnce() {
        if (crashHookInstalled) return;
        Thread.UncaughtExceptionHandler previous = Thread.getDefaultUncaughtExceptionHandler();
        Thread.setDefaultUncaughtExceptionHandler((thread, error) -> {
            try {
                SessionDiagnostics current = ACTIVE.get();
                if (current != null) {
                    current.recordJavaCrashSync(thread, error);
                }
            } catch (Throwable ignored) {
                // Never mask the original exception.
            }
            if (previous != null) {
                previous.uncaughtException(thread, error);
            } else {
                Process.killProcess(Process.myPid());
                System.exit(10);
            }
        });
        crashHookInstalled = true;
    }

    static String sharedLocationDescription() {
        return SharedLogMirror.RELATIVE_PATH;
    }

    static StartupStageDigest.Parsed latestStageDigest(Context context) {
        try {
            File stageFile = StartupStageDigest.findStageFile(
                    resolveEngineDataDir(context), context.getFilesDir());
            return StartupStageDigest.read(stageFile);
        } catch (Throwable error) {
            return StartupStageDigest.Parsed.EMPTY;
        }
    }

    static String latestEngineGpuAdapter(Context context) {
        return latestStageDigest(context).gpuAdapter;
    }

    static void beginStage(String stage, String detail) {
        SessionDiagnostics current = ACTIVE.get();
        if (current != null) current.recordBeginStage(stage, detail);
    }

    static void endStage(String stage, boolean ok, long durationMs, String detail) {
        SessionDiagnostics current = ACTIVE.get();
        if (current != null) current.recordEndStage(stage, ok, durationMs, detail);
    }

    static void onLauncherResumed(Context context) {
        SessionDiagnostics current = ACTIVE.get();
        if (current != null) {
            WORKER.execute(current::markResumedIfNeededSync);
        }
    }

    static void onLauncherFinishing() {
        SessionDiagnostics current = ACTIVE.get();
        if (current != null) {
            WORKER.execute(current::markCleanExitSync);
        }
    }

    static void onReturnedFromGame(Context context) {
        SessionDiagnostics current = ACTIVE.get();
        if (current != null) {
            WORKER.execute(() -> {
                current.appendNoteSync("Launcher resumed after game activity finished.");
                current.recoverPriorSessionsSync();
            });
        }
    }

    static File sessionDirectory(File filesDir) {
        return new File(filesDir, PRIVATE_DIR_NAME);
    }

    void recordBeginStage(String stage, String detail) {
        String label = detail == null || detail.isEmpty() ? stage : stage + " (" + detail + ")";
        inProgressStage.set(label);
        long elapsed = safeElapsedRealtime() - sessionStartedElapsedMs;
        WORKER.execute(() -> appendLineSync(
                "STAGE_BEGIN | " + stage + " | +" + elapsed + " ms"
                        + (detail == null || detail.isEmpty() ? "" : " | " + sanitize(detail)),
                false));
    }

    void recordEndStage(String stage, boolean ok, long durationMs, String detail) {
        inProgressStage.set("none");
        if (ok) lastCompletedStage.set(stage);
        long elapsed = safeElapsedRealtime() - sessionStartedElapsedMs;
        String status = ok ? "ok" : "failed";
        WORKER.execute(() -> {
            appendLineSync(
                    "STAGE_END   | " + stage + " | " + status + " | " + Math.max(0, durationMs)
                            + " ms | +" + elapsed + " ms"
                            + (detail == null || detail.isEmpty() ? "" : " | " + sanitize(detail)),
                    false);
            if ("game_launch_handoff".equals(stage) || !ok) {
                syncMirrorQuietly();
            }
        });
    }

    /** Synchronously opens the session file, writes the header and mirrors it (run on WORKER or in tests). */
    synchronized void openAndInitializeSync() {
        if (writer != null) return;
        try {
            sessionFile = SessionLogStore.allocateSessionFile(sessionDir, sessionStartedUtcMs, role, pid);
            writer = new SessionLogStore.Writer(sessionFile, SessionLogStore.MAX_SESSION_BYTES);
            writer.append(buildHeader(), false);
            SessionLogStore.prune(
                    sessionDir, sessionFile, SessionLogStore.MAX_SESSIONS, SessionLogStore.MAX_TOTAL_BYTES);
            mirror.sync(sessionFile);
            mirror.prune(SessionLogStore.MAX_SESSIONS, SessionLogStore.MAX_TOTAL_BYTES, sessionFile.getName());
        } catch (Throwable error) {
            Log.w(TAG, "Could not initialize session diagnostic log", error);
        }
    }

    synchronized void appendNoteSync(String note) {
        openAndInitializeSync();
        if (writer == null) return;
        long elapsed = safeElapsedRealtime() - sessionStartedElapsedMs;
        writer.append("NOTE        | +" + elapsed + " ms | " + sanitize(note) + "\n", false);
        syncMirrorQuietly();
    }

    private synchronized void appendLineSync(String line, boolean essential) {
        openAndInitializeSync();
        if (writer == null) return;
        writer.append(line + "\n", essential);
    }

    synchronized void appendLiveEngineStagesSync() {
        openAndInitializeSync();
        if (writer == null) return;
        try {
            File dataDir = safeEngineDataDir();
            File stageFile = StartupStageDigest.findStageFile(
                    dataDir, appContext == null ? null : appContext.getFilesDir());
            StartupStageDigest.Parsed parsed = StartupStageDigest.read(stageFile);
            if (parsed.present && (parsed.pid == pid || parsed.pid < 0)) {
                if (!parsed.lastCompletedStage.isEmpty()) {
                    lastCompletedStage.set(parsed.lastCompletedStage);
                }
                if (!parsed.inProgressStage.isEmpty()) {
                    inProgressStage.set(parsed.inProgressStage);
                }
                writer.append("\n--- ENGINE STARTUP STAGES SNAPSHOT ---\n"
                        + parsed.formatSummary(), false);
                syncMirrorQuietly();
            }
        } catch (Throwable error) {
            Log.w(TAG, "Could not snapshot engine startup stages", error);
        }
    }

    synchronized void markResumedIfNeededSync() {
        openAndInitializeSync();
        if (writer == null) return;
        if (markedCleanEnd.compareAndSet(true, false)) {
            writer.append(SessionLogStore.RESUMED_MARKER + "\n", true);
            syncMirrorQuietly();
        }
    }

    synchronized void markCleanExitSync() {
        openAndInitializeSync();
        if (writer == null) return;
        if (markedCleanEnd.compareAndSet(false, true)) {
            long elapsed = safeElapsedRealtime() - sessionStartedElapsedMs;
            writer.append("Session duration: " + Math.max(0, elapsed) + " ms\n"
                    + SessionLogStore.END_MARKER + "\n", true);
            syncMirrorQuietly();
        }
    }

    synchronized void recordJavaCrashSync(Thread thread, Throwable error) {
        openAndInitializeSync();
        if (writer == null) return;
        StringWriter stack = new StringWriter();
        error.printStackTrace(new PrintWriter(stack));
        StringBuilder block = new StringBuilder(2048);
        block.append("\n--- UNCAUGHT JAVA EXCEPTION ---\n")
                .append("UTC time: ").append(Instant.now()).append('\n')
                .append("Thread: ").append(thread == null ? "unknown" : thread.getName())
                .append(" (id ").append(thread == null ? -1 : thread.getId()).append(")\n")
                .append("Last completed stage: ").append(lastCompletedStage.get()).append('\n')
                .append("In-progress stage: ").append(inProgressStage.get()).append('\n')
                .append(stack);
        writer.append(block.toString(), true);
        syncMirrorQuietly();
    }

    /**
     * Finalizes any prior {@code session-*.log} files that ended without the clean-exit marker:
     * marks cleanly-exited native {@code :game} sessions clean when their {@code SESSION_CLEAN_EXIT}
     * trace matches, and writes a full crash/exit post-mortem to genuinely incomplete sessions.
     */
    synchronized void recoverPriorSessionsSync() {
        openAndInitializeSync();
        File lockPath = new File(sessionDir, "session-logs.lock");
        try {
            if (!sessionDir.isDirectory() && !sessionDir.mkdirs()) return;
            try (FileOutputStream lockOut = new FileOutputStream(lockPath, true);
                    FileChannel channel = lockOut.getChannel();
                    FileLock ignored = channel.lock()) {
                recoverPriorSessionsLocked(livePids());
            }
        } catch (Throwable error) {
            Log.w(TAG, "Post-mortem session scan failed", error);
        }
    }

    void recoverPriorSessionsForTest(Set<Integer> livePids) {
        recoverPriorSessionsLocked(livePids);
    }

    private void recoverPriorSessionsLocked(Set<Integer> livePids) {
        List<File> sessions = SessionLogStore.listSessions(sessionDir);
        File dataDir = safeEngineDataDir();
        File filesDir = appContext == null ? sessionDir.getParentFile() : appContext.getFilesDir();
        File stageFile = StartupStageDigest.findStageFile(dataDir, filesDir);
        StartupStageDigest.Parsed stageParsed = StartupStageDigest.read(stageFile);
        File engineLog = EngineLogDigest.findEngineLog(dataDir, filesDir);
        File panicFile = findNewestFile("except.txt", dataDir, filesDir);

        for (File candidate : sessions) {
            if (sessionFile != null && candidate.getName().equals(sessionFile.getName())) continue;
            int sessionPid = SessionLogStore.pidOf(candidate.getName());
            if (sessionPid == pid || (sessionPid > 0 && livePids.contains(sessionPid))) continue;
            if (SessionLogStore.endedCleanly(candidate) || SessionLogStore.hasPostMortem(candidate)) {
                continue;
            }
            boolean isGameSession = candidate.getName().contains("-game-p");
            boolean matchedStageTrace = isGameSession && stageParsed.present
                    && (stageParsed.pid == sessionPid || stageParsed.pid < 0);

            try (SessionLogStore.Writer target =
                    new SessionLogStore.Writer(candidate, SessionLogStore.MAX_SESSION_BYTES)) {
                if (matchedStageTrace && stageParsed.cleanExit
                        && (panicFile == null || panicFile.lastModified() < stageParsed.startedUtcMs)) {
                    target.append("\n--- ENGINE SESSION SUMMARY ---\n"
                            + stageParsed.formatSummary()
                            + "\n--- ENGINE LOG DIGEST ---\n"
                            + EngineLogDigest.summarize(engineLog)
                            + SessionLogStore.END_MARKER + "\n", true);
                } else {
                    String postMortem = buildPostMortem(
                            candidate,
                            sessionPid,
                            isGameSession,
                            matchedStageTrace ? stageParsed : StartupStageDigest.Parsed.EMPTY,
                            engineLog,
                            panicFile);
                    target.append(postMortem, true);
                }
            } catch (Throwable error) {
                Log.w(TAG, "Could not finalize prior session " + candidate.getName(), error);
            }
            mirror.sync(candidate);
        }
        SessionLogStore.prune(
                sessionDir, sessionFile, SessionLogStore.MAX_SESSIONS, SessionLogStore.MAX_TOTAL_BYTES);
        mirror.prune(
                SessionLogStore.MAX_SESSIONS,
                SessionLogStore.MAX_TOTAL_BYTES,
                sessionFile == null ? "" : sessionFile.getName());
    }

    private String buildPostMortem(
            File candidate,
            int sessionPid,
            boolean isGameSession,
            StartupStageDigest.Parsed stageParsed,
            File engineLog,
            File panicFile) {
        StringBuilder out = new StringBuilder(4096);
        out.append('\n').append(SessionLogStore.POST_MORTEM_MARKER).append('\n');
        out.append("Observed at UTC: ").append(Instant.now()).append('\n');
        out.append("Session file: ").append(candidate.getName())
                .append(" (pid ").append(sessionPid).append(")\n");

        String existingTail = SessionLogStore.tail(candidate, 8192);
        String lastLauncherStage = extractLastStageFromSessionText(existingTail, true);
        String openLauncherStage = extractLastStageFromSessionText(existingTail, false);
        if (!lastLauncherStage.isEmpty()) {
            out.append("Last completed session stage: ").append(lastLauncherStage).append('\n');
        }
        if (!openLauncherStage.isEmpty()) {
            out.append("Interrupted session stage: ").append(openLauncherStage).append('\n');
        }

        boolean nativeCrash = appendExitReasonForPid(sessionPid, out);
        if (isGameSession && nativeCrash) {
            String activeOrRequested = !stageParsed.initializedRenderer.isEmpty()
                    ? stageParsed.initializedRenderer
                    : stageParsed.requestedRenderer;
            boolean guarded = RendererCrashGuard.evaluateAndRecordIfNeeded(
                    appContext,
                    true,
                    true,
                    stageParsed.inProgressStage,
                    stageParsed.gpuAdapter,
                    activeOrRequested,
                    null);
            if (guarded) {
                out.append("Renderer crash guard: switched next launch to OpenGL ES safe-mode after native crash in ")
                        .append(stageParsed.inProgressStage)
                        .append('\n');
            }
        }

        if (isGameSession) {
            out.append("\n--- NATIVE ENGINE STARTUP STAGE TRACE ---\n");
            out.append(stageParsed.formatSummary());
            if (panicFile != null && panicFile.isFile()) {
                String panicText = SessionLogStore.tail(panicFile, MAX_PANIC_CHARS);
                if (!panicText.trim().isEmpty()) {
                    out.append("\n--- ENGINE PANIC REPORT (except.txt) ---\n").append(panicText);
                    if (!panicText.endsWith("\n")) out.append('\n');
                }
            }
            out.append("\n--- ENGINE LOG DIGEST (ra2.log) ---\n");
            out.append(EngineLogDigest.summarize(engineLog));
        }

        if (appContext != null) {
            out.append("\n--- RECENT APP LOGCAT (UID FILTERED, BEST EFFORT) ---\n");
            out.append(AndroidLogcatCapture.capture(Process.myUid(), appContext.getCacheDir()));
        }
        return out.toString();
    }

    static String extractLastStageFromSessionText(String text, boolean completed) {
        if (text == null || text.isEmpty()) return "";
        String lastCompleted = "";
        String inProgress = "";
        for (String line : text.split("\n")) {
            String trimmed = line.trim();
            if (trimmed.startsWith("STAGE_BEGIN |")) {
                String[] parts = trimmed.split("\\|");
                if (parts.length >= 2) inProgress = parts[1].trim();
            } else if (trimmed.startsWith("STAGE_END   |")) {
                String[] parts = trimmed.split("\\|");
                if (parts.length >= 3) {
                    inProgress = "";
                    if ("ok".equals(parts[2].trim())) {
                        lastCompleted = parts[1].trim();
                    }
                }
            }
        }
        return completed ? lastCompleted : inProgress;
    }

    private boolean appendExitReasonForPid(int targetPid, StringBuilder out) {
        boolean nativeCrash = false;
        if (appContext == null || Build.VERSION.SDK_INT < 30) {
            out.append("Android ApplicationExitInfo: unavailable (API < 30 or headless test)\n");
            return false;
        }
        try {
            ActivityManager manager = appContext.getSystemService(ActivityManager.class);
            if (manager == null) {
                out.append("Android ApplicationExitInfo: ActivityManager unavailable\n");
                return false;
            }
            List<ApplicationExitInfo> exits = manager.getHistoricalProcessExitReasons(
                    appContext.getPackageName(), targetPid > 0 ? targetPid : 0, 5);
            if (exits == null || exits.isEmpty()) {
                out.append("Android ApplicationExitInfo: no OS exit record found for pid ")
                        .append(targetPid).append('\n');
                return false;
            }
            for (ApplicationExitInfo exit : exits) {
                if (exit.getReason() == ApplicationExitInfo.REASON_CRASH_NATIVE) {
                    nativeCrash = true;
                }
                out.append("OS exit record: time=").append(Instant.ofEpochMilli(exit.getTimestamp()))
                        .append(" process=").append(exit.getProcessName())
                        .append(" pid=").append(exit.getPid())
                        .append(" reason=").append(StartupDiagnostics.exitReason(exit.getReason()))
                        .append(" status=").append(exit.getStatus())
                        .append(" pss_kb=").append(exit.getPss())
                        .append(" rss_kb=").append(exit.getRss())
                        .append(" description=").append(exit.getDescription()).append('\n');
                try (InputStream trace = exit.getTraceInputStream()) {
                    if (trace != null) {
                        byte[] bytes = readBounded(trace, MAX_TRACE_BYTES);
                        if (bytes.length > 0) {
                            out.append(formatNativeOrAnrTrace(bytes));
                        }
                    }
                } catch (Exception traceError) {
                    out.append("OS exit trace unavailable: ")
                            .append(traceError.getClass().getSimpleName()).append('\n');
                }
            }
        } catch (Throwable error) {
            out.append("Android ApplicationExitInfo error: ")
                    .append(error.getClass().getSimpleName()).append('\n');
        }
        return nativeCrash;
    }

    static String formatNativeOrAnrTrace(byte[] bytes) {
        if (bytes == null || bytes.length == 0) return "";
        int printable = 0;
        int sample = Math.min(bytes.length, 512);
        for (int i = 0; i < sample; i++) {
            int b = bytes[i] & 0xff;
            if (b == '\n' || b == '\r' || b == '\t' || (b >= 32 && b < 127)) printable++;
        }
        if (printable >= sample * 8 / 10) {
            String text = new String(bytes, StandardCharsets.UTF_8);
            if (text.length() > MAX_TEXT_TRACE_CHARS) {
                text = text.substring(0, MAX_TEXT_TRACE_CHARS) + "\n[OS exit trace truncated]\n";
            }
            return "--- OS EXIT / TOMBSTONE TRACE ---\n" + text + (text.endsWith("\n") ? "" : "\n");
        }
        return "os_exit_trace_base64 (" + bytes.length + " bytes)="
                + Base64.getEncoder().encodeToString(bytes) + "\n";
    }

    private String buildHeader() {
        StringBuilder out = new StringBuilder(2560);
        out.append("Iron Harbor Mobile session diagnostics\n")
                .append("Session file: ").append(sessionFile == null ? "pending" : sessionFile.getName()).append('\n')
                .append("Started UTC: ").append(Instant.ofEpochMilli(sessionStartedUtcMs))
                .append(" (").append(sessionStartedUtcMs).append(" ms)\n")
                .append("Process role: ").append(role).append(" / pid ").append(pid).append('\n');
        if (appContext != null) {
            try {
                PackageInfo info = appContext.getPackageManager()
                        .getPackageInfo(appContext.getPackageName(), 0);
                long versionCode = Build.VERSION.SDK_INT >= 28 ? info.getLongVersionCode() : info.versionCode;
                out.append("Package: ").append(appContext.getPackageName()).append('\n')
                        .append("Version: ").append(info.versionName).append(" (code ").append(versionCode).append(")\n");
            } catch (Exception ignored) {
                out.append("Package: ").append(appContext.getPackageName()).append('\n');
            }
            out.append("Shared mirror: ").append(mirror.locationDescription()).append('\n');
            File dataDir = safeEngineDataDir();
            if (dataDir != null) {
                out.append("Engine data root: ").append(dataDir.getAbsolutePath()).append('\n');
            }
            String knownGpu = latestEngineGpuAdapter(appContext);
            if (!knownGpu.isEmpty()) {
                out.append("Last recorded engine GPU adapter: ").append(knownGpu).append('\n');
            }
            out.append('\n').append(DeviceProfile.describe(appContext));
        } else {
            out.append("Shared mirror: ").append(mirror.locationDescription()).append('\n');
        }
        out.append("\n--- SESSION TIMELINE ---\n");
        return out.toString();
    }

    private Set<Integer> livePids() {
        Set<Integer> result = new HashSet<>();
        result.add(pid);
        if (appContext == null) return result;
        try {
            ActivityManager manager = appContext.getSystemService(ActivityManager.class);
            if (manager == null) return result;
            List<ActivityManager.RunningAppProcessInfo> running = manager.getRunningAppProcesses();
            if (running != null) {
                for (ActivityManager.RunningAppProcessInfo info : running) {
                    result.add(info.pid);
                }
            }
        } catch (Throwable ignored) {
            // Best-effort live process filter.
        }
        return result;
    }

    private File safeEngineDataDir() {
        try {
            return engineDataDirSupplier == null ? null : engineDataDirSupplier.get();
        } catch (Throwable error) {
            return appContext == null ? null : appContext.getFilesDir();
        }
    }

    private static File resolveEngineDataDir(Context context) {
        try {
            File direct = new SharedDataStorage(context).directRootPath();
            if (direct != null) return direct;
        } catch (Throwable ignored) {
            // Fall through to remembered pointer or private filesDir.
        }
        File remembered = LauncherDataRootPointer.read(context.getFilesDir());
        if (remembered != null && remembered.isDirectory()) return remembered;
        return context.getFilesDir();
    }

    private static File findNewestFile(String name, File... roots) {
        File newest = null;
        if (roots == null) return null;
        for (File root : roots) {
            if (root == null) continue;
            File candidate = new File(root, name);
            if (candidate.isFile()
                    && (newest == null || candidate.lastModified() > newest.lastModified())) {
                newest = candidate;
            }
        }
        return newest;
    }

    private void syncMirrorQuietly() {
        if (sessionFile != null) mirror.sync(sessionFile);
    }

    private static byte[] readBounded(InputStream input, int maxBytes) throws Exception {
        ByteArrayOutputStream output = new ByteArrayOutputStream();
        byte[] buffer = new byte[8192];
        int count;
        while (output.size() < maxBytes
                && (count = input.read(buffer, 0, Math.min(buffer.length, maxBytes - output.size()))) != -1) {
            output.write(buffer, 0, count);
        }
        return output.toByteArray();
    }

    private static long safeElapsedRealtime() {
        try {
            return SystemClock.elapsedRealtime();
        } catch (Throwable error) {
            return System.nanoTime() / 1_000_000L;
        }
    }

    private static String sanitize(String value) {
        return value == null ? "" : value.replace('\r', ' ').replace('\n', ' ').trim();
    }

    File sessionFileForTest() {
        return sessionFile;
    }

    static void awaitWorkerForTest() throws Exception {
        Future<?> barrier = WORKER.submit(() -> {});
        barrier.get(5, TimeUnit.SECONDS);
    }
}
