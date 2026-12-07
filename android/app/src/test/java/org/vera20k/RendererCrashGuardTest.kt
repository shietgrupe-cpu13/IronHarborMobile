package org.vera20k

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class RendererCrashGuardTest {
    @Test
    fun triggersSafeModeOnNativeCrashInRendererPipelinesUnderVulkanOrAuto() {
        val context: Context = ApplicationProvider.getApplicationContext()
        RendererCrashGuard.clearOnManualRendererChange(context)

        var appliedApi = ""
        val triggered = RendererCrashGuard.evaluateAndRecordIfNeeded(
            context = context,
            isGameSession = true,
            nativeCrashExit = true,
            inProgressStage = "renderer_pipelines @ +120ms (shaders and render passes)",
            gpuAdapter = "Mali-G610 MC6 (Vulkan, IntegratedGpu)",
            requestedOrActiveRenderer = "Vulkan",
            applyRendererFn = { api ->
                appliedApi = api
                true
            },
        )

        assertTrue(triggered)
        assertEquals("opengl", appliedApi)
        val state = RendererCrashGuard.readState(context)
        assertTrue(state.active)
        assertEquals("previous_native_crash_in_renderer_pipelines", state.reason)
        assertEquals("renderer_pipelines", state.stage)
        assertEquals("Mali-G610 MC6 (Vulkan, IntegratedGpu)", state.gpuAdapter)

        RendererCrashGuard.clearOnManualRendererChange(context)
        assertFalse(RendererCrashGuard.readState(context).active)
    }

    @Test
    fun doesNotTriggerForNonGraphicsStagesOrAlreadyOpenGl() {
        assertFalse(
            RendererCrashGuard.shouldTriggerSafeMode(
                isGameSession = true,
                nativeCrashExit = true,
                inProgressStage = "rules_and_map_catalog_loading @ +5000ms",
                requestedOrActiveRenderer = "Vulkan",
            ),
        )
        assertFalse(
            RendererCrashGuard.shouldTriggerSafeMode(
                isGameSession = true,
                nativeCrashExit = true,
                inProgressStage = "renderer_pipelines @ +120ms",
                requestedOrActiveRenderer = "Gl",
            ),
        )
    }

    @Test
    fun startupStageDigestParsesRequestedInitializedAndFallbackRenderer() {
        val trace = """
            SESSION|pid=13609|started_utc_ms=1796632672000|root=/data/user/0/org.ironharbor.mobile/files
            STAGE_BEGIN|rendering_and_gpu_initialization|+50ms|graphics adapter and device
            GPU_ADAPTER|Mali-G720 MC7|Gl|IntegratedGpu|ARM|r49p1
            RENDERER_SELECTION|requested=vulkan|initialized=Gl|fallback=pipeline_init_failed_on_Vulkan
            STAGE_END|rendering_and_gpu_initialization|ok|40ms|+90ms|backend=Gl
        """.trimIndent()

        val parsed = StartupStageDigest.parse(trace)
        assertTrue(parsed.present)
        assertEquals("vulkan", parsed.requestedRenderer)
        assertEquals("Gl", parsed.initializedRenderer)
        assertEquals("pipeline_init_failed_on_Vulkan", parsed.fallbackReason)
        assertTrue(parsed.formatSummary().contains("requested=vulkan, actual=Gl, fallback=pipeline_init_failed_on_Vulkan"))
    }
}
