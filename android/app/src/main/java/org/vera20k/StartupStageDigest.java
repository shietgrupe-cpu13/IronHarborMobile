package org.vera20k;

import java.io.BufferedReader;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.IOException;
import java.io.StringReader;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Parses {@code logs/android-startup-stages.txt} written by the native engine during startup
 * and exit.
 *
 * <p>Each stage writes {@code STAGE_BEGIN} before running and {@code STAGE_END} when it
 * finishes or fails, flushing immediately. If native code crashes before reaching the main
 * menu, {@link Parsed#inProgressStage} names the stage that was running when the process died
 * and {@link Parsed#lastCompletedStage} names the last stage that finished cleanly. Timings
 * are never invented when absent.
 */
final class StartupStageDigest {
    static final String FILE_NAME = "android-startup-stages.txt";
    private static final int MAX_BYTES = 256 * 1024;

    private StartupStageDigest() {}

    static File findStageFile(File... roots) {
        File newest = null;
        if (roots == null) return null;
        for (File root : roots) {
            if (root == null) continue;
            for (String folder : new String[] {"logs", "Logs"}) {
                File candidate = new File(new File(root, folder), FILE_NAME);
                if (candidate.isFile()
                        && (newest == null || candidate.lastModified() > newest.lastModified())) {
                    newest = candidate;
                }
            }
        }
        return newest;
    }

    static Parsed read(File file) {
        if (file == null || !file.isFile()) return Parsed.EMPTY;
        try (FileInputStream stream = new FileInputStream(file);
                ByteArrayOutputStream output = new ByteArrayOutputStream()) {
            byte[] buffer = new byte[4096];
            int count;
            while (output.size() < MAX_BYTES
                    && (count = stream.read(buffer, 0, Math.min(buffer.length, MAX_BYTES - output.size()))) != -1) {
                output.write(buffer, 0, count);
            }
            return parse(new String(output.toByteArray(), StandardCharsets.UTF_8));
        } catch (IOException | RuntimeException error) {
            return Parsed.EMPTY;
        }
    }

    static Parsed parse(String text) {
        if (text == null || text.trim().isEmpty()) return Parsed.EMPTY;
        int pid = -1;
        long startedUtcMs = -1;
        String gpuAdapter = "";
        String gpuBackend = "";
        String requestedRenderer = "";
        String initializedRenderer = "";
        String fallbackReason = "";
        boolean cleanExit = false;
        int exitStatus = 0;
        String exitElapsed = "";
        String lastCompleted = "";
        Map<String, String> openStages = new LinkedHashMap<>();
        List<StageRecord> completed = new ArrayList<>();

        try (BufferedReader reader = new BufferedReader(new StringReader(text))) {
            String line;
            while ((line = reader.readLine()) != null) {
                String trimmed = line.trim();
                if (trimmed.isEmpty()) continue;
                String[] parts = trimmed.split("\\|", -1);
                String kind = parts[0];
                if ("SESSION".equals(kind)) {
                    for (int i = 1; i < parts.length; i++) {
                        if (parts[i].startsWith("pid=")) {
                            pid = parseInt(parts[i].substring(4), -1);
                        } else if (parts[i].startsWith("started_utc_ms=")) {
                            startedUtcMs = parseLong(parts[i].substring(15), -1);
                        }
                    }
                } else if ("STAGE_BEGIN".equals(kind) && parts.length >= 3) {
                    String stage = parts[1];
                    String detail = parts.length >= 4 ? parts[3] : "";
                    openStages.put(stage, detail.isEmpty() ? parts[2] : parts[2] + " (" + detail + ")");
                } else if ("STAGE_END".equals(kind) && parts.length >= 5) {
                    String stage = parts[1];
                    String status = parts[2];
                    String duration = parts[3];
                    String total = parts[4];
                    String detail = parts.length >= 6 ? parts[5] : "";
                    openStages.remove(stage);
                    completed.add(new StageRecord(stage, status, duration, total, detail));
                    if ("ok".equals(status)) lastCompleted = stage;
                } else if ("GPU_ADAPTER".equals(kind) && parts.length >= 3) {
                    String name = parts[1];
                    String backend = parts[2];
                    String deviceType = parts.length >= 4 ? parts[3] : "";
                    String driver = parts.length >= 5 ? parts[4] : "";
                    String driverInfo = parts.length >= 6 ? parts[5] : "";
                    StringBuilder gpu = new StringBuilder();
                    gpu.append(name).append(" (").append(backend);
                    if (!deviceType.isEmpty()) gpu.append(", ").append(deviceType);
                    if (!driver.isEmpty() || !driverInfo.isEmpty()) {
                        gpu.append(", driver ").append((driver + " " + driverInfo).trim());
                    }
                    gpu.append(')');
                    gpuAdapter = gpu.toString();
                    gpuBackend = backend;
                    if (initializedRenderer.isEmpty()) {
                        initializedRenderer = backend;
                    }
                } else if ("RENDERER_SELECTION".equals(kind)) {
                    for (int i = 1; i < parts.length; i++) {
                        if (parts[i].startsWith("requested=")) {
                            requestedRenderer = parts[i].substring(10);
                        } else if (parts[i].startsWith("initialized=")) {
                            initializedRenderer = parts[i].substring(12);
                        } else if (parts[i].startsWith("fallback=")) {
                            fallbackReason = parts[i].substring(9);
                        }
                    }
                } else if ("SESSION_CLEAN_EXIT".equals(kind)) {
                    cleanExit = true;
                    for (int i = 1; i < parts.length; i++) {
                        if (parts[i].startsWith("status=")) {
                            exitStatus = parseInt(parts[i].substring(7), 0);
                        } else if (parts[i].startsWith("+")) {
                            exitElapsed = parts[i];
                        }
                    }
                }
            }
        } catch (IOException ignored) {
            // StringReader does not fail.
        }

        String inProgress = "";
        for (Map.Entry<String, String> entry : openStages.entrySet()) {
            inProgress = entry.getValue().isEmpty()
                    ? entry.getKey()
                    : entry.getKey() + " @ " + entry.getValue();
        }
        return new Parsed(
                true,
                pid,
                startedUtcMs,
                Collections.unmodifiableList(completed),
                lastCompleted,
                inProgress,
                gpuAdapter,
                gpuBackend,
                requestedRenderer,
                initializedRenderer,
                fallbackReason,
                cleanExit,
                exitStatus,
                exitElapsed);
    }

    private static int parseInt(String value, int fallback) {
        try {
            return Integer.parseInt(value.trim());
        } catch (NumberFormatException error) {
            return fallback;
        }
    }

    private static long parseLong(String value, long fallback) {
        try {
            return Long.parseLong(value.trim());
        } catch (NumberFormatException error) {
            return fallback;
        }
    }

    static final class StageRecord {
        final String stage;
        final String status;
        final String duration;
        final String total;
        final String detail;

        StageRecord(String stage, String status, String duration, String total, String detail) {
            this.stage = stage;
            this.status = status;
            this.duration = duration;
            this.total = total;
            this.detail = detail;
        }

        String formatLine() {
            StringBuilder out = new StringBuilder();
            out.append(stage).append(": ").append(duration)
                    .append(" (total ").append(total).append(", ").append(status);
            if (detail != null && !detail.isEmpty()) out.append(" - ").append(detail);
            out.append(')');
            return out.toString();
        }
    }

    static final class Parsed {
        static final Parsed EMPTY = new Parsed(
                false, -1, -1, Collections.emptyList(), "", "", "", "", "", "", "", false, 0, "");

        final boolean present;
        final int pid;
        final long startedUtcMs;
        final List<StageRecord> stages;
        final String lastCompletedStage;
        final String inProgressStage;
        final String gpuAdapter;
        final String gpuBackend;
        final String requestedRenderer;
        final String initializedRenderer;
        final String fallbackReason;
        final boolean cleanExit;
        final int exitStatus;
        final String exitElapsed;

        Parsed(
                boolean present,
                int pid,
                long startedUtcMs,
                List<StageRecord> stages,
                String lastCompletedStage,
                String inProgressStage,
                String gpuAdapter,
                boolean cleanExit,
                int exitStatus,
                String exitElapsed) {
            this(
                    present,
                    pid,
                    startedUtcMs,
                    stages,
                    lastCompletedStage,
                    inProgressStage,
                    gpuAdapter,
                    "",
                    "",
                    "",
                    "",
                    cleanExit,
                    exitStatus,
                    exitElapsed);
        }

        Parsed(
                boolean present,
                int pid,
                long startedUtcMs,
                List<StageRecord> stages,
                String lastCompletedStage,
                String inProgressStage,
                String gpuAdapter,
                String gpuBackend,
                String requestedRenderer,
                String initializedRenderer,
                String fallbackReason,
                boolean cleanExit,
                int exitStatus,
                String exitElapsed) {
            this.present = present;
            this.pid = pid;
            this.startedUtcMs = startedUtcMs;
            this.stages = stages;
            this.lastCompletedStage = lastCompletedStage;
            this.inProgressStage = inProgressStage;
            this.gpuAdapter = gpuAdapter;
            this.gpuBackend = gpuBackend;
            this.requestedRenderer = requestedRenderer;
            this.initializedRenderer = initializedRenderer;
            this.fallbackReason = fallbackReason;
            this.cleanExit = cleanExit;
            this.exitStatus = exitStatus;
            this.exitElapsed = exitElapsed;
        }

        String formatSummary() {
            if (!present) {
                return "No native engine startup stage trace was recorded yet.\n";
            }
            StringBuilder out = new StringBuilder(1024);
            out.append("Engine process pid: ").append(pid < 0 ? "unknown" : pid).append('\n');
            if (!gpuAdapter.isEmpty()) {
                out.append("Active GPU adapter: ").append(gpuAdapter).append('\n');
            }
            if (!requestedRenderer.isEmpty() || !initializedRenderer.isEmpty()) {
                out.append("Renderer selection: requested=")
                        .append(requestedRenderer.isEmpty() ? "unknown" : requestedRenderer)
                        .append(", actual=")
                        .append(initializedRenderer.isEmpty() ? "unknown" : initializedRenderer);
                if (!fallbackReason.isEmpty()) {
                    out.append(", fallback=").append(fallbackReason);
                }
                out.append('\n');
            }
            out.append("Last completed engine stage: ")
                    .append(lastCompletedStage.isEmpty() ? "none" : lastCompletedStage).append('\n');
            if (!inProgressStage.isEmpty() && !cleanExit) {
                out.append("Interrupted / in-progress stage when trace ended: ")
                        .append(inProgressStage).append('\n');
            }
            List<String> failed = new ArrayList<>();
            for (StageRecord record : stages) {
                if (!"ok".equals(record.status)) {
                    failed.add(record.stage + " (" + record.status + ")");
                }
            }
            if (!failed.isEmpty()) {
                out.append("Failed engine stages: ")
                        .append(String.join(", ", failed)).append('\n');
            }
            out.append("Clean native exit marker: ")
                    .append(cleanExit ? "yes (status=" + exitStatus + " " + exitElapsed + ")" : "no")
                    .append('\n');
            if (!stages.isEmpty()) {
                out.append("Recorded engine startup stages:\n");
                for (StageRecord record : stages) {
                    out.append("  ").append(record.formatLine()).append('\n');
                }
            }
            return out.toString();
        }
    }
}
