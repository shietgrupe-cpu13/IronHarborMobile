package org.vera20k;

import java.io.File;
import java.io.FileInputStream;
import java.io.IOException;
import java.util.Arrays;
import java.util.HashSet;
import java.util.Set;

/** Filesystem-only game selection. Never creates, moves or copies game files. */
public final class DirectGameStorage {
    private DirectGameStorage() {}

    public enum Permission { NONE, LEGACY_READ, ALL_FILES_SETTINGS }

    public static Permission permission(int sdk, boolean readable, boolean granted) {
        if (readable || granted) return Permission.NONE;
        return sdk >= 30 ? Permission.ALL_FILES_SETTINGS : Permission.LEGACY_READ;
    }

    /** Listing a directory is not proof that native archive opens will succeed. */
    public static boolean readableArchive(File file) {
        if (!file.isFile() || !file.canRead()) return false;
        try (FileInputStream input = new FileInputStream(file)) {
            return input.read() >= 0;
        } catch (IOException | SecurityException error) {
            return false;
        }
    }

    public static boolean valid(File directory) {
        File[] children = directory.listFiles();
        if (children == null) return false;
        File ra2 = null;
        File yr = null;
        for (File child : children) {
            if (child.getName().equalsIgnoreCase("ra2.mix")) ra2 = child;
            if (child.getName().equalsIgnoreCase("ra2md.mix")) yr = child;
        }
        // Base RA2 is valid; YR, when present, must also be readable.
        return ra2 != null && readableArchive(ra2) && (yr == null || readableArchive(yr));
    }

    /** Deterministic bounded search, including wrappers, without following cycles. */
    public static File find(File selected) {
        try {
            return find(selected, 4, new int[] {128}, new HashSet<>());
        } catch (IOException | SecurityException error) {
            return null;
        }
    }

    private static File find(File directory, int depth, int[] budget, Set<String> visited)
            throws IOException {
        if (budget[0]-- <= 0 || !visited.add(directory.getCanonicalPath())) return null;
        if (valid(directory)) return directory.getCanonicalFile();
        if (depth == 0) return null;
        File[] children = directory.listFiles();
        if (children == null) return null;
        Arrays.sort(children, (a, b) -> a.getName().compareTo(b.getName()));
        for (File child : children) {
            if (!child.isDirectory()) continue;
            File result = find(child, depth - 1, budget, visited);
            if (result != null) return result;
        }
        return null;
    }

    /** ExternalStorageProvider document IDs only, confined to their volume. */
    public static File documentPath(String id, File primary, File volumes) {
        try {
            String[] parts = id.split(":", 2);
            if (parts.length != 2 || !parts[0].matches("[A-Za-z0-9_-]+")) return null;
            File base = parts[0].equalsIgnoreCase("primary") ? primary : new File(volumes, parts[0]);
            File path = new File(base, parts[1]).getCanonicalFile();
            File canonicalBase = base.getCanonicalFile();
            return path.toPath().startsWith(canonicalBase.toPath()) ? path : null;
        } catch (IOException | SecurityException error) {
            return null;
        }
    }
}
