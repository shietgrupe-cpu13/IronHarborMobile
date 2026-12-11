package org.vera20k

import android.content.Context
import android.content.SharedPreferences

/**
 * Cross-launch crash guard for native GPU/shader-compiler SIGSEGV crashes
 * (e.g. Mali MT6895 `cmpbe_v2_compile_multiple_shaders` during
 * `renderer_pipelines` or `rendering_and_gpu_initialization`).
 *
 * When a `:game` session terminates with a native crash inside a graphics
 * initialization stage while using `auto` or `vulkan`, this guard switches
 * the next launch to OpenGL ES safe-mode, records the exact fallback reason,
 * and surfaces a clear notice in the launcher while still letting the user
 * manually change the renderer in Settings.
 */
object RendererCrashGuard {
    private const val PREFS_NAME = "ironharbor_renderer_guard"
    private const val KEY_FALLBACK_ACTIVE = "fallback_active"
    private const val KEY_FALLBACK_REASON = "fallback_reason"
    private const val KEY_CRASH_STAGE = "crash_stage"
    private const val KEY_GPU_ADAPTER = "gpu_adapter"
    private const val KEY_CRASH_TIMESTAMP_MS = "crash_timestamp_ms"

    data class GuardState(
        val active: Boolean,
        val reason: String,
        val stage: String,
        val gpuAdapter: String,
        val timestampMs: Long,
    )

    @JvmStatic
    fun isGraphicsInitStage(inProgressStage: String?): Boolean {
        if (inProgressStage.isNullOrBlank()) return false
        val normalized = inProgressStage.trim()
        return normalized.startsWith("rendering_and_gpu_initialization") ||
            normalized.startsWith("renderer_pipelines")
    }

    @JvmStatic
    fun shouldTriggerSafeMode(
        isGameSession: Boolean,
        nativeCrashExit: Boolean,
        inProgressStage: String?,
        requestedOrActiveRenderer: String?,
    ): Boolean {
        if (!isGameSession || !nativeCrashExit) return false
        if (!isGraphicsInitStage(inProgressStage)) return false
        val api = requestedOrActiveRenderer?.trim()?.lowercase().orEmpty()
        // Trigger if Vulkan was active or Auto was selected (which prefers Vulkan on Android),
        // or if the stage trace died before recording a backend at all.
        return api.isEmpty() || api == "auto" || api == "vulkan"
    }

    @JvmStatic
    fun evaluateAndRecordIfNeeded(
        context: Context?,
        isGameSession: Boolean,
        nativeCrashExit: Boolean,
        inProgressStage: String?,
        gpuAdapter: String?,
        requestedOrActiveRenderer: String?,
        applyRendererFn: ((String) -> Boolean)? = null,
    ): Boolean {
        if (context == null) return false
        if (!shouldTriggerSafeMode(isGameSession, nativeCrashExit, inProgressStage, requestedOrActiveRenderer)) {
            return false
        }
        val stageName = inProgressStage?.trim()?.substringBefore(" @")?.trim().orEmpty()
        val reason = if (stageName.isNotEmpty()) {
            "previous_native_crash_in_$stageName"
        } else {
            "previous_native_crash_in_renderer_init"
        }
        val applied = try {
            applyRendererFn?.invoke("opengl") ?: false
        } catch (_: Throwable) {
            false
        }
        prefs(context).edit()
            .putBoolean(KEY_FALLBACK_ACTIVE, true)
            .putString(KEY_FALLBACK_REASON, reason)
            .putString(KEY_CRASH_STAGE, stageName)
            .putString(KEY_GPU_ADAPTER, gpuAdapter.orEmpty())
            .putLong(KEY_CRASH_TIMESTAMP_MS, System.currentTimeMillis())
            .apply()
        return applied || true
    }

    @JvmStatic
    fun readState(context: Context): GuardState {
        val p = prefs(context)
        return GuardState(
            active = p.getBoolean(KEY_FALLBACK_ACTIVE, false),
            reason = p.getString(KEY_FALLBACK_REASON, "").orEmpty(),
            stage = p.getString(KEY_CRASH_STAGE, "").orEmpty(),
            gpuAdapter = p.getString(KEY_GPU_ADAPTER, "").orEmpty(),
            timestampMs = p.getLong(KEY_CRASH_TIMESTAMP_MS, 0L),
        )
    }

    @JvmStatic
    fun clearOnManualRendererChange(context: Context) {
        prefs(context).edit()
            .putBoolean(KEY_FALLBACK_ACTIVE, false)
            .putString(KEY_FALLBACK_REASON, "")
            .apply()
    }

    private fun prefs(context: Context): SharedPreferences =
        context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
}
