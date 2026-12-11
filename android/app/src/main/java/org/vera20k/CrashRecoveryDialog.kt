package org.vera20k

import android.app.AlertDialog
import android.content.Intent
import android.widget.Toast
import java.io.File
import java.util.concurrent.atomic.AtomicBoolean

internal object CrashRecoveryDialog {
    private val shownForSession = AtomicBoolean(false)

    @JvmStatic
    fun showIfPending(activity: VeraActivity) {
        if (activity.isFinishing || activity.isDestroyed) return
        val summary = SessionDiagnostics.pendingCrashSummary(activity) ?: return
        if (!shownForSession.compareAndSet(false, true)) return

        val safeModeNote = if (RendererCrashGuard.readState(activity).active) {
            "\n\nOpenGL ES safe-mode has been enabled automatically for this launch."
        } else {
            ""
        }

        activity.runOnUiThread {
            if (activity.isFinishing || activity.isDestroyed) return@runOnUiThread
            AlertDialog.Builder(activity)
                .setTitle("Previous Session Crash Detected")
                .setMessage(
                    "IronHarbor detected that the previous session ended unexpectedly:\n\n" +
                        summary +
                        safeModeNote +
                        "\n\nYou can export the full diagnostics ZIP before continuing.",
                )
                .setCancelable(true)
                .setPositiveButton("Share Crash Logs") { _, _ ->
                    val sharedRoot = safeSharedRoot(activity)
                    SessionDiagnostics.clearPendingCrash(activity)
                    IronHarborSettingsDialog.shareDiagnosticsZip(activity, sharedRoot)
                }
                .setNeutralButton("Save Diagnostics ZIP") { _, _ ->
                    val sharedRoot = safeSharedRoot(activity)
                    SessionDiagnostics.clearPendingCrash(activity)
                    IronHarborSettingsDialog.saveDiagnosticsZip(activity, sharedRoot)
                }
                .setNegativeButton("Dismiss") { _, _ ->
                    SessionDiagnostics.clearPendingCrash(activity)
                }
                .setOnCancelListener {
                    SessionDiagnostics.clearPendingCrash(activity)
                }
                .show()
        }
    }

    private fun safeSharedRoot(activity: VeraActivity): File =
        runCatching { SharedDataStorage(activity).directRootPath() }.getOrNull() ?: activity.filesDir
}
