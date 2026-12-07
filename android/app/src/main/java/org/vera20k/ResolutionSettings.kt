package org.vera20k

import android.content.Context
import android.content.Intent
import android.content.SharedPreferences
import kotlin.math.roundToInt

/**
 * Persistent Android display-surface resolution presets and custom resolution
 * scaling for `VeraActivity`.
 *
 * Defaults to [Preset.NATIVE] (100%, unchanged physical surface size).
 * Non-native presets scale the `SurfaceView` backing buffer via
 * `SurfaceHolder.setFixedSize(width, height)` while scaling touch coordinates
 * back to match the backing buffer dimensions.
 */
object ResolutionSettings {
    const val EXTRA_SCALE_PERCENT = "org.vera20k.extra.RENDER_SCALE_PERCENT"
    const val EXTRA_CUSTOM_WIDTH = "org.vera20k.extra.RENDER_CUSTOM_WIDTH"
    const val EXTRA_CUSTOM_HEIGHT = "org.vera20k.extra.RENDER_CUSTOM_HEIGHT"

    const val MIN_WIDTH = 640
    const val MIN_HEIGHT = 360
    const val MAX_DIMENSION = 4096

    private const val PREFS_NAME = "ironharbor_resolution_settings"
    private const val KEY_PRESET = "preset"
    private const val KEY_CUSTOM_WIDTH = "custom_width"
    private const val KEY_CUSTOM_HEIGHT = "custom_height"

    enum class Preset(val id: String, val label: String, val scalePercent: Int) {
        NATIVE("native", "Native (100%)", 100),
        PERFORMANCE("performance", "Performance (85%)", 85),
        BALANCED("balanced", "Balanced (75%)", 75),
        BATTERY("battery", "Battery (60%)", 60),
        CUSTOM("custom", "Custom resolution", 0),
        ;

        companion object {
            @JvmStatic
            fun fromId(id: String?): Preset =
                entries.firstOrNull { it.id.equals(id?.trim(), ignoreCase = true) } ?: NATIVE
        }
    }

    data class Config(
        val preset: Preset = Preset.NATIVE,
        val customWidth: Int = 1280,
        val customHeight: Int = 720,
    ) {
        fun resolveTargetSize(nativeWidth: Int, nativeHeight: Int): Pair<Int, Int>? {
            if (nativeWidth <= 0 || nativeHeight <= 0) return null
            return when (preset) {
                Preset.NATIVE -> null
                Preset.PERFORMANCE, Preset.BALANCED, Preset.BATTERY -> {
                    val w = clampEven((nativeWidth * preset.scalePercent / 100.0).roundToInt(), MIN_WIDTH, nativeWidth)
                    val h = clampEven((nativeHeight * preset.scalePercent / 100.0).roundToInt(), MIN_HEIGHT, nativeHeight)
                    if (w >= nativeWidth && h >= nativeHeight) null else (w to h)
                }
                Preset.CUSTOM -> {
                    val maxW = nativeWidth.coerceAtLeast(MIN_WIDTH).coerceAtMost(MAX_DIMENSION)
                    val maxH = nativeHeight.coerceAtLeast(MIN_HEIGHT).coerceAtMost(MAX_DIMENSION)
                    val w = clampEven(customWidth, MIN_WIDTH, maxW)
                    val h = clampEven(customHeight, MIN_HEIGHT, maxH)
                    w to h
                }
            }
        }
    }

    @JvmStatic
    fun clampEven(value: Int, min: Int, max: Int): Int {
        val bounded = value.coerceIn(min, max.coerceAtLeast(min))
        val even = bounded and 1.inv()
        return if (even < min) min else even
    }

    @JvmStatic
    fun read(context: Context): Config {
        val p = prefs(context)
        val preset = Preset.fromId(p.getString(KEY_PRESET, Preset.NATIVE.id))
        val customW = p.getInt(KEY_CUSTOM_WIDTH, 1280).coerceIn(MIN_WIDTH, MAX_DIMENSION)
        val customH = p.getInt(KEY_CUSTOM_HEIGHT, 720).coerceIn(MIN_HEIGHT, MAX_DIMENSION)
        return Config(preset = preset, customWidth = customW, customHeight = customH)
    }

    @JvmStatic
    fun write(context: Context, config: Config) {
        prefs(context).edit()
            .putString(KEY_PRESET, config.preset.id)
            .putInt(KEY_CUSTOM_WIDTH, config.customWidth.coerceIn(MIN_WIDTH, MAX_DIMENSION))
            .putInt(KEY_CUSTOM_HEIGHT, config.customHeight.coerceIn(MIN_HEIGHT, MAX_DIMENSION))
            .apply()
    }

    @JvmStatic
    fun applyLaunchExtras(context: Context, intent: Intent) {
        val cfg = read(context)
        intent.putExtra(EXTRA_SCALE_PERCENT, cfg.preset.scalePercent)
        if (cfg.preset == Preset.CUSTOM) {
            intent.putExtra(EXTRA_CUSTOM_WIDTH, cfg.customWidth)
            intent.putExtra(EXTRA_CUSTOM_HEIGHT, cfg.customHeight)
        } else {
            intent.removeExtra(EXTRA_CUSTOM_WIDTH)
            intent.removeExtra(EXTRA_CUSTOM_HEIGHT)
        }
    }

    private fun prefs(context: Context): SharedPreferences =
        context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
}
