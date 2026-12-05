package org.vera20k

import android.app.Application
import androidx.test.core.app.ApplicationProvider
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class DeploymentProfilesTest {
    private val app = ApplicationProvider.getApplicationContext<Application>()

    @Test
    fun savedDeploymentsRetainModIniAresPinAndArtworkIndependently() {
        val vanillaRa2 = DeploymentProfile("one", "Vanilla RA2", null, "ra2", "Off", true, "content://art/one")
        val mentalOmega = DeploymentProfile("two", "Mental Omega", "MO", "auto", "Auto", false, null)

        DeploymentProfiles.save(app, listOf(vanillaRa2, mentalOmega))

        assertEquals(listOf(vanillaRa2, mentalOmega), DeploymentProfiles.load(app))
    }

    @Test
    fun aCorruptStoredProfileListDoesNotPreventLauncherStartup() {
        app.getSharedPreferences("ironharbor_deployments", Application.MODE_PRIVATE)
            .edit().putString("profiles", "not-json").commit()

        assertTrue(DeploymentProfiles.load(app).isEmpty())
        assertFalse(DeploymentProfiles.load(app).any { it.pinned })
    }
}
