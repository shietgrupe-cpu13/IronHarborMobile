package org.vera20k

import android.Manifest
import android.content.Context
import android.os.Environment
import java.io.File
import androidx.test.core.app.ApplicationProvider
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.assertNotNull
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.Shadows

@RunWith(RobolectricTestRunner::class)
class IronHarborBridgeTest {
    @Test
    @Config(sdk = [36])
    fun storagePermissionProbeFailureDoesNotCrashDiagnostics() {
        val context = ApplicationProvider.getApplicationContext<Context>()

        assertTrue(!SharedDataStorage(context).hasDirectSharedStorageAccess())
        assertNotNull(StartupDiagnostics.latestReportText(context))
    }

    @Test
    @Config(sdk = [28])
    fun deniedStoragePermissionKeepsCanonicalSharedRootAndPublishesItForJni() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        Shadows.shadowOf(context.applicationContext as android.app.Application)
            .denyPermissions(Manifest.permission.WRITE_EXTERNAL_STORAGE)
        LauncherDataRootPointer.clear(context.filesDir)

        val root = IronHarborBridge.sharedDataRoot(context)

        assertEquals(
            File(Environment.getExternalStorageDirectory(), "Documents/RA2Harbor").canonicalFile,
            root.canonicalFile,
        )
        assertNotEquals(context.filesDir.canonicalFile, root.canonicalFile)
        assertEquals(root.canonicalFile, LauncherDataRootPointer.read(context.filesDir)?.canonicalFile)
    }
}
