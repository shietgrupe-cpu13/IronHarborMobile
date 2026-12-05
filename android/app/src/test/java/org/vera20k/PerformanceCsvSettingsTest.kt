package org.vera20k

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import java.io.File
import java.nio.file.Files
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class PerformanceCsvSettingsTest {
    private val context: Context = ApplicationProvider.getApplicationContext()

    @Test
    fun recordingIsOptInAndSettingsAreSharedWithBothEngineDataRoots() {
        val preferences = context.getSharedPreferences("ironharbor_diagnostics", Context.MODE_PRIVATE)
        preferences.edit().clear().commit()
        val root = Files.createTempDirectory("perf-csv-settings").toFile()

        assertFalse(PerformanceCsvSettings.isEnabled(context))
        PerformanceCsvSettings.setEnabled(context, root, true)

        assertTrue(PerformanceCsvSettings.isEnabled(context))
        assertEquals("enabled\n", File(root, "perf-csv.enabled").readText())
        assertEquals("enabled\n", File(context.filesDir, "perf-csv.enabled").readText())
    }

    @Test
    fun disablingRemovesTheSessionExportPointerAndPersistsOffState() {
        val preferences = context.getSharedPreferences("ironharbor_diagnostics", Context.MODE_PRIVATE)
        preferences.edit().clear().commit()
        val root = Files.createTempDirectory("perf-csv-disable").toFile()
        val perf = File(root, "perf").apply { mkdirs() }
        File(perf, "current-session.txt").writeText("perf-1-2.csv\n")

        PerformanceCsvSettings.setEnabled(context, root, false)

        assertFalse(PerformanceCsvSettings.isEnabled(context))
        assertEquals("disabled\n", File(root, "perf-csv.enabled").readText())
        assertFalse(File(perf, "current-session.txt").exists())
    }

    @Test
    fun syncWithDefaultOffStateClearsStaleExportPointers() {
        context.getSharedPreferences("ironharbor_diagnostics", Context.MODE_PRIVATE)
            .edit().clear().commit()
        val root = Files.createTempDirectory("perf-csv-sync").toFile()
        val sharedPerf = File(root, "perf").apply { mkdirs() }
        val privatePerf = File(context.filesDir, "perf").apply { mkdirs() }
        File(sharedPerf, "current-session.txt").writeText("perf-old-session.csv\n")
        File(privatePerf, "current-session.txt").writeText("perf-old-session.csv\n")

        PerformanceCsvSettings.sync(context, root)

        assertFalse(File(sharedPerf, "current-session.txt").exists())
        assertFalse(File(privatePerf, "current-session.txt").exists())
        assertEquals("disabled\n", File(root, "perf-csv.enabled").readText())
    }
}
