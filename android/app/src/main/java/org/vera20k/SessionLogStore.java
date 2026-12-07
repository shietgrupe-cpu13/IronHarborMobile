package org.vera20k;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.RandomAccessFile;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;

/**
 * Storage policy for per-session diagnostic logs: naming, size caps, retention and the
 * clean-exit marker. Pure {@code java.io}, so it is unit-testable without Android.
 *
 * <p>One file is written per process launch and never overwritten. Names start with a UTC
 * timestamp, so lexical order is chronological and no filesystem timestamp is trusted.
 */
final class SessionLogStore {
    static final String PREFIX = "session-";
    static final String SUFFIX = ".log";
    static final int MAX_SESSIONS = 40;
    static final long MAX_TOTAL_BYTES = 24L * 1024 * 1024;
    static final long MAX_SESSION_BYTES = 2L * 1024 * 1024;
    static final String END_MARKER = "=== SESSION END (clean) ===";
    static final String RESUMED_MARKER = "=== SESSION RESUMED (process reused after a clean end) ===";
    static final String POST_MORTEM_MARKER = "=== POST-MORTEM (added by a later launch) ===";
    private static final int END_SCAN_BYTES = 4096;
    private static final DateTimeFormatter STAMP =
            DateTimeFormatter.ofPattern("yyyyMMdd-HHmmss", Locale.ROOT).withZone(ZoneOffset.UTC);

    private SessionLogStore() {}

    /** {@code session-20261207-120000-launcher-p1234.log}; the tag is reduced to [a-z0-9]. */
    static String sessionFileName(long epochMillis, String processTag, int pid) {
        String tag = processTag == null ? "" : processTag.toLowerCase(Locale.ROOT).replaceAll("[^a-z0-9]", "");
        if (tag.isEmpty()) tag = "app";
        if (tag.length() > 16) tag = tag.substring(0, 16);
        return PREFIX + STAMP.format(Instant.ofEpochMilli(epochMillis)) + "-" + tag + "-p" + pid + SUFFIX;
    }

    /**
     * Picks a fresh session file in {@code directory} without ever overwriting an existing log,
     * adding {@code -2}, {@code -3}, ... before {@code .log} when two sessions share the same
     * second and PID.
     */
    static File allocateSessionFile(File directory, long epochMillis, String processTag, int pid)
            throws IOException {
        if (!directory.isDirectory() && !directory.mkdirs() && !directory.isDirectory()) {
            throw new IOException("Cannot create session log directory " + directory);
        }
        String base = sessionFileName(epochMillis, processTag, pid);
        String stem = base.substring(0, base.length() - SUFFIX.length());
        for (int attempt = 1; attempt <= 999; attempt++) {
            String candidateName = attempt == 1 ? base : stem + "-" + attempt + SUFFIX;
            File candidate = new File(directory, candidateName);
            if (!candidate.exists() && candidate.createNewFile()) {
                return candidate;
            }
        }
        throw new IOException("No free session log file name for " + base);
    }

    static boolean isSessionFile(String name) {
        return name != null && name.startsWith(PREFIX) && name.endsWith(SUFFIX)
                && name.indexOf('/') < 0 && name.indexOf('\\') < 0;
    }

    /** The process id encoded in a session file name, or -1 (handles collision suffixes). */
    static int pidOf(String name) {
        if (!isSessionFile(name)) return -1;
        int marker = name.lastIndexOf("-p");
        if (marker < 0) return -1;
        String tail = name.substring(marker + 2, name.length() - SUFFIX.length());
        int dash = tail.indexOf('-');
        String digits = dash < 0 ? tail : tail.substring(0, dash);
        try {
            return Integer.parseInt(digits);
        } catch (NumberFormatException error) {
            return -1;
        }
    }

    /** Session files in {@code directory}, oldest first. */
    static List<File> listSessions(File directory) {
        List<File> sessions = new ArrayList<>();
        File[] children = directory == null ? null : directory.listFiles();
        if (children != null) {
            for (File child : children) {
                if (child.isFile() && isSessionFile(child.getName())) sessions.add(child);
            }
        }
        Collections.sort(sessions, (a, b) -> a.getName().compareTo(b.getName()));
        return sessions;
    }

    /**
     * Deletes the oldest sessions until at most {@code maxFiles} files and {@code maxBytes}
     * bytes remain. {@code keep} (the live session) is never deleted, even when it alone
     * exceeds the limits. Returns the names removed, oldest first.
     */
    static List<String> prune(File directory, File keep, int maxFiles, long maxBytes) {
        List<File> sessions = listSessions(directory);
        long total = 0;
        for (File session : sessions) total += session.length();
        List<String> removed = new ArrayList<>();
        int count = sessions.size();
        for (File session : sessions) {
            if (count <= maxFiles && total <= maxBytes) break;
            if (keep != null && session.getName().equals(keep.getName())) continue;
            long length = session.length();
            if (session.delete()) {
                removed.add(session.getName());
                total -= length;
                count--;
            }
        }
        return removed;
    }

    /**
     * True when the last session marker near the end of the file is the clean-exit marker. A
     * process that is reused after a clean end writes the resumed marker, so a later crash is
     * not mistaken for a clean exit.
     */
    static boolean endedCleanly(File session) {
        String tail = tail(session, END_SCAN_BYTES);
        int end = tail.lastIndexOf(END_MARKER);
        return end >= 0 && end > tail.lastIndexOf(RESUMED_MARKER);
    }

    static boolean hasPostMortem(File session) {
        return readAll(session).contains(POST_MORTEM_MARKER);
    }

    /** Last {@code maxBytes} of a file as text; empty when unreadable. */
    static String tail(File file, int maxBytes) {
        if (file == null) return "";
        try (RandomAccessFile input = new RandomAccessFile(file, "r")) {
            long length = input.length();
            int count = (int) Math.min(length, Math.max(0, maxBytes));
            byte[] bytes = new byte[count];
            input.seek(length - count);
            input.readFully(bytes);
            return new String(bytes, StandardCharsets.UTF_8);
        } catch (IOException | RuntimeException error) {
            return "";
        }
    }

    static String readAll(File file) {
        return tail(file, (int) Math.min(MAX_SESSION_BYTES * 2, Integer.MAX_VALUE));
    }

    /** Appending writer that flushes every record and stops at the per-session byte cap. */
    static final class Writer implements AutoCloseable {
        private final FileOutputStream output;
        private final long cap;
        private long written;
        private boolean capped;

        Writer(File file, long cap) throws IOException {
            File parent = file.getParentFile();
            if (parent != null && !parent.isDirectory() && !parent.mkdirs() && !parent.isDirectory()) {
                throw new IOException("Cannot create " + parent);
            }
            this.output = new FileOutputStream(file, true);
            this.cap = cap;
            this.written = file.length();
        }

        /**
         * Appends one record. The cap leaves room for the end marker: ordinary records stop
         * at {@code cap}, and a single truncation notice is written the first time that
         * happens. {@code essential} records (the end marker, post-mortems) may still use a
         * small reserve above the cap.
         */
        synchronized boolean append(String text, boolean essential) {
            byte[] bytes = text.getBytes(StandardCharsets.UTF_8);
            long limit = essential ? cap + 16 * 1024 : cap;
            try {
                if (written + bytes.length > limit) {
                    if (!capped) {
                        capped = true;
                        byte[] notice = ("[session log reached its " + cap + " byte cap; later records dropped]\n")
                                .getBytes(StandardCharsets.UTF_8);
                        output.write(notice);
                        output.flush();
                        written += notice.length;
                    }
                    return false;
                }
                output.write(bytes);
                output.flush();
                written += bytes.length;
                return true;
            } catch (IOException error) {
                return false;
            }
        }

        synchronized long size() {
            return written;
        }

        @Override
        public synchronized void close() {
            try {
                output.close();
            } catch (IOException ignored) {
                // Nothing useful to do while closing a diagnostic file.
            }
        }
    }
}
