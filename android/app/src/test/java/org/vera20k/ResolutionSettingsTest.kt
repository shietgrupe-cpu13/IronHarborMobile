package org.vera20k

import android.content.Context
import android.content.Intent
import androidx.test.core.app.ApplicationProvider
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class ResolutionSettingsTest {
    @Test
    fun nativePresetReturnsNullTargetSizeAndScalesPresetsEvenly() {
        assertNull(ResolutionSettings.Config(ResolutionSettings.Preset.NATIVE).resolveTargetSize(2712, 1220))

        val balanced = ResolutionSettings.Config(ResolutionSettings.Preset.BALANCED)
            .resolveTargetSize(2712, 1220)
        assertEquals(2034 to 914, balanced)

        val battery = ResolutionSettings.Config(ResolutionSettings.Preset.BATTERY)
            .resolveTargetSize(2712, 1220)
        assertEquals(1626 to 732, battery)
    }

    @Test
    fun customResolutionClampsSafelyAndPersistsWithLaunchExtras() {
        val context: Context = ApplicationProvider.getApplicationContext()
        val cfg = ResolutionSettings.Config(
            preset = ResolutionSettings.Preset.CUSTOM,
            customWidth = 1921,
            customHeight = 200,
        )
        ResolutionSettings.write(context, cfg)

        val loaded = ResolutionSettings.read(context)
        assertEquals(ResolutionSettings.Preset.CUSTOM, loaded.preset)
        assertEquals(1921, loaded.customWidth)
        assertEquals(360, loaded.customHeight)

        val resolved = loaded.resolveTargetSize(2712, 1220)
        assertEquals(1920 to 360, resolved)

        val intent = Intent()
        ResolutionSettings.applyLaunchExtras(context, intent)
        assertEquals(0, intent.getIntExtra(ResolutionSettings.EXTRA_SCALE_PERCENT, -1))
        assertEquals(1921, intent.getIntExtra(ResolutionSettings.EXTRA_CUSTOM_WIDTH, -1))
        assertEquals(360, intent.getIntExtra(ResolutionSettings.EXTRA_CUSTOM_HEIGHT, -1))
    }
}
