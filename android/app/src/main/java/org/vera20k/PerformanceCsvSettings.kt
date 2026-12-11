package org.vera20k

import android.content.Context
import java.io.File
import java.io.IOException
import java.nio.file.AtomicMoveNotSupportedException
import java.nio.file.Files
import java.nio.file.StandardCopyOption

/** User choice shared with the engine process through its selected data root. */
internal object PerformanceCsvSettings {
    private const val PREFERENCES = "ironharbor_diagnostics"
    private const val ENABLED_KEY = "performance_csv_enabled"
    private const val SETTINGS_FILE = "perf-csv.enabled"
    private const val SESSION_FILE = "perf/current-session.txt"

    fun isEnabled(context: Context): Boolean = context.getSharedPreferences(
        PREFERENCES,
        Context.MODE_PRIVATE,
    ).getBoolean(ENABLED_KEY, false)

    /** Synchronize the private fallback and chosen game-data root before a game starts. */
    @Throws(IOException::class)
    fun sync(context: Context, dataRoot: File) {
        val enabled = isEnabled(context)
        writeSetting(context.filesDir, enabled)
        if (dataRoot.canonicalFile != context.filesDir.canonicalFile) {
            runCatching { writeSetting(dataRoot, enabled) }
        }
        if (!enabled) {
            File(context.filesDir, SESSION_FILE).delete()
            File(dataRoot, SESSION_FILE).delete()
        }
    }

    /** Apply to the next engine session and drop the export pointer when recording is disabled. */
    @Throws(IOException::class)
    fun setEnabled(context: Context, dataRoot: File, enabled: Boolean) {
        writeSetting(dataRoot, enabled)
        if (dataRoot.canonicalFile != context.filesDir.canonicalFile) {
            writeSetting(context.filesDir, enabled)
        }
        if (!enabled) {
            File(dataRoot, SESSION_FILE).delete()
            File(context.filesDir, SESSION_FILE).delete()
        }
        val saved = context.getSharedPreferences(PREFERENCES, Context.MODE_PRIVATE)
            .edit()
            .putBoolean(ENABLED_KEY, enabled)
            .commit()
        if (!saved) throw IOException("Could not save the performance CSV preference")
    }

    private fun writeSetting(root: File, enabled: Boolean) {
        if (!root.isDirectory && !root.mkdirs()) {
            throw IOException("Engine data directory is unavailable: ${root.absolutePath}")
        }
        val destination = File(root, SETTINGS_FILE)
        val temporary = File(root, ".${SETTINGS_FILE}.tmp")
        try {
            temporary.writeText(if (enabled) "enabled\n" else "disabled\n")
            try {
                Files.move(
                    temporary.toPath(), destination.toPath(),
                    StandardCopyOption.ATOMIC_MOVE,
                    StandardCopyOption.REPLACE_EXISTING,
                )
            } catch (_: AtomicMoveNotSupportedException) {
                Files.move(temporary.toPath(), destination.toPath(), StandardCopyOption.REPLACE_EXISTING)
            }
        } finally {
            temporary.delete()
        }
    }
}
