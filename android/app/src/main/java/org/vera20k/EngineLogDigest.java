package org.vera20k;

import java.io.BufferedReader;
import java.io.File;
import java.io.FileInputStream;
import java.io.IOException;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Summarizes the engine's {@code ra2.log} into per-subsystem time windows and startup stage
 * lines without modifying the original log.
 *
 * <p>The engine writes one line per record as {@code [2026-10-18T20:44:36Z INFO  module::path]
 * message}. This digest reports, for each top-level module such as {@code assets}, {@code render}
 * or {@code audio}, when it first and last logged relative to the first line of the run, with
 * warning and error counts. It also extracts exact millisecond {@code Android startup stage ...}
 * records, renderer/GPU adapter lines, audio lines, the first warnings and errors, and the last
 * lines before the log ended. Memory use is bounded regardless of log size.
 */
final class EngineLogDigest {
    static final int MAX_LINE_CHARS = 300;
    static final int OPENING_LINES = 12;
    static final int TAIL_LINES = 40;
    static final int PROBLEM_LINES = 30;
    static final int TOPIC_LINES = 8;
    static final int STAGE_LINES = 20;
    static final long MAX_READ_BYTES = 12L * 1024 * 1024;
    static final int MAX_DIGEST_CHARS = 24 * 1024;
    private static final Pattern RECORD = Pattern.compile(
            "^\\[(\\d{4}-\\d{2}-\\d{2}T\\d{2}:\\d{2}:\\d{2})Z\\s+(\\w+)\\s+([^\\]\\s]+)\\]\\s?(.*)$");
    private static final String[] CRATE_PREFIXES =
            {"vera20k_core::", "vera20k_android::", "vera20k_mappic::", "vera20k::"};

    private EngineLogDigest() {}

    /**
     * Finds the newest {@code ra2.log} across candidate roots, checking both lowercase
     * {@code logs/} (used by the Rust logger on case-sensitive private storage) and uppercase
     * {@code Logs/} (used on migrated/shared folders).
     */
    static File findEngineLog(File... roots) {
        File newest = null;
        if (roots == null) return null;
        for (File root : roots) {
            if (root == null) continue;
            for (String folder : new String[] {"logs", "Logs"}) {
                File candidate = new File(new File(root, folder), "ra2.log");
                if (candidate.isFile()
                        && (newest == null || candidate.lastModified() > newest.lastModified())) {
                    newest = candidate;
                }
            }
        }
        return newest;
    }

    static String summarize(File log) {
        if (log == null || !log.isFile()) return "No engine log (ra2.log) was found.\n";
        try (BufferedReader reader = new BufferedReader(new InputStreamReader(
                new BoundedInput(new FileInputStream(log), MAX_READ_BYTES), StandardCharsets.UTF_8))) {
            return summarize(reader, log.length());
        } catch (IOException error) {
            return "Engine log could not be read: " + error.getClass().getSimpleName() + "\n";
        }
    }

    static String summarize(BufferedReader reader, long sourceBytes) throws IOException {
        Map<String, Group> groups = new LinkedHashMap<>();
        List<String> opening = new ArrayList<>();
        List<String> stages = new ArrayList<>();
        List<String> problems = new ArrayList<>();
        List<String> render = new ArrayList<>();
        List<String> audio = new ArrayList<>();
        ArrayDeque<String> tail = new ArrayDeque<>();
        long firstSecond = Long.MIN_VALUE;
        long lastSecond = Long.MIN_VALUE;
        long records = 0;
        long problemCount = 0;
        String line;
        while ((line = reader.readLine()) != null) {
            Matcher match = RECORD.matcher(line);
            if (!match.matches()) {
                // Continuation lines (panic text, wrapped values) still belong in the tail.
                remember(tail, line);
                continue;
            }
            long second;
            try {
                second = LocalDateTime.parse(match.group(1)).toEpochSecond(ZoneOffset.UTC);
            } catch (RuntimeException error) {
                remember(tail, line);
                continue;
            }
            records++;
            if (firstSecond == Long.MIN_VALUE) firstSecond = second;
            lastSecond = second;
            String level = match.group(2).toUpperCase(Locale.ROOT);
            String module = match.group(3);
            String message = match.group(4);
            String name = groupName(module);
            Group group = groups.get(name);
            if (group == null) {
                group = new Group(name, second - firstSecond);
                groups.put(name, group);
            }
            group.last = second - firstSecond;
            group.count++;
            boolean problem = level.equals("WARN") || level.equals("ERROR");
            if (level.equals("ERROR")) group.errors++;
            else if (level.equals("WARN")) group.warnings++;
            if (opening.size() < OPENING_LINES) opening.add(clip(line));
            if (stages.size() < STAGE_LINES && message.startsWith("Android startup stage ")) {
                stages.add(clip(message));
            }
            if (problem) {
                problemCount++;
                if (problems.size() < PROBLEM_LINES) problems.add(clip(line));
            }
            String lower = message.toLowerCase(Locale.ROOT);
            if (render.size() < TOPIC_LINES && (name.equals("render") || lower.contains("adapter")
                    || lower.contains("vulkan") || lower.contains("gpu") || lower.contains("surface"))) {
                render.add(clip(line));
            }
            if (audio.size() < TOPIC_LINES && name.equals("audio")) audio.add(clip(line));
            remember(tail, line);
        }

        StringBuilder out = new StringBuilder(4096);
        out.append("Source: ra2.log, ").append(sourceBytes).append(" bytes, ").append(records)
                .append(" records");
        if (sourceBytes > MAX_READ_BYTES) out.append(" (first ").append(MAX_READ_BYTES).append(" bytes read)");
        out.append('\n');
        if (records == 0) {
            out.append("No timestamped engine records were found.\n");
        } else {
            out.append("Run length in log: ").append(lastSecond - firstSecond)
                    .append(" s (log timestamps are UTC, 1 s resolution)\n");
            out.append("Subsystem windows (seconds from first record):\n");
            List<Group> ordered = new ArrayList<>(groups.values());
            ordered.sort(Comparator.comparingLong((Group g) -> g.first).thenComparing(g -> g.name));
            for (Group group : ordered) {
                out.append(String.format(Locale.ROOT, "  %-18s +%ds .. +%ds  records=%d warn=%d error=%d%n",
                        group.name, group.first, group.last, group.count, group.warnings, group.errors));
            }
        }
        section(out, "Engine startup stage records", stages);
        section(out, "Opening records", opening);
        section(out, "Renderer / GPU records", render);
        section(out, "Audio records", audio);
        out.append("Warnings and errors: ").append(problemCount).append(" total");
        out.append(problemCount > problems.size() ? " (first " + problems.size() + " shown)\n" : "\n");
        for (String problem : problems) out.append("  ").append(problem).append('\n');
        section(out, "Last records before the log ended", new ArrayList<>(tail));
        if (out.length() > MAX_DIGEST_CHARS) {
            out.setLength(MAX_DIGEST_CHARS);
            out.append("\n[digest truncated]\n");
        }
        return out.toString();
    }

    /** Top-level module of a record, with the engine crate prefix removed. */
    static String groupName(String module) {
        String path = module;
        for (String prefix : CRATE_PREFIXES) {
            if (path.startsWith(prefix)) {
                path = path.substring(prefix.length());
                break;
            }
        }
        int separator = path.indexOf("::");
        String name = separator < 0 ? path : path.substring(0, separator);
        return name.isEmpty() ? "engine" : name;
    }

    private static void remember(ArrayDeque<String> tail, String line) {
        if (tail.size() == TAIL_LINES) tail.removeFirst();
        tail.addLast(clip(line));
    }

    private static String clip(String line) {
        return line.length() <= MAX_LINE_CHARS ? line : line.substring(0, MAX_LINE_CHARS) + "...";
    }

    private static void section(StringBuilder out, String title, List<String> lines) {
        if (lines.isEmpty()) return;
        out.append(title).append(":\n");
        for (String line : lines) out.append("  ").append(line).append('\n');
    }

    private static final class Group {
        final String name;
        final long first;
        long last;
        long count;
        long warnings;
        long errors;

        Group(String name, long first) {
            this.name = name;
            this.first = first;
            this.last = first;
        }
    }

    /** Stops reading after a fixed number of bytes. */
    private static final class BoundedInput extends java.io.FilterInputStream {
        private long remaining;

        BoundedInput(java.io.InputStream input, long limit) {
            super(input);
            this.remaining = limit;
        }

        @Override
        public int read() throws IOException {
            if (remaining <= 0) return -1;
            int value = super.read();
            if (value >= 0) remaining--;
            return value;
        }

        @Override
        public int read(byte[] buffer, int offset, int length) throws IOException {
            if (remaining <= 0) return -1;
            int count = super.read(buffer, offset, (int) Math.min(length, remaining));
            if (count > 0) remaining -= count;
            return count;
        }
    }
}
