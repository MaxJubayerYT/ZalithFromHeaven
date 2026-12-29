package com.movtery.zalithlauncher.utils.theme

import android.app.Activity
import com.google.android.material.color.DynamicColors
import com.google.android.material.color.utilities.Hct
import com.movtery.zalithlauncher.R
import com.movtery.zalithlauncher.setting.AllSettings

/**
 * Runtime color-theme manager, adapted from CopperLauncher's ThemeManager
 * (Copper-Android, LGPL-3.0).
 *
 * Color sources:
 *  - `dynamic`: Material You wallpaper colors (Android 12+ only)
 *  - `default`: the static ZalithFromHeaven palette defined in styles.xml
 *  - `custom`: a Material 3 tonal-spot palette generated from a user-picked
 *    color, via pre-generated hue overlays (works on every Android version)
 *  - `preset_<id>`: ready-made looks from [PRESETS]
 *
 * The generated overlays live in res/values/theme_overlays.xml,
 * theme_tone_overlays.xml (+ night variants) and are picked by hue, exactly
 * like Copper: the tonal-spot scheme only depends on the source hue, so the
 * closest 10° overlay matches generating the scheme at runtime.
 *
 * Light/dark mode itself remains the existing `launcherTheme` setting
 * applied in PojavApplication.
 */
object ThemeManager {

    const val SOURCE_DYNAMIC = "dynamic"
    const val SOURCE_DEFAULT = "default"
    const val SOURCE_CUSTOM = "custom"
    const val SOURCE_PRESET_PREFIX = "preset_"

    /** -2 (deeper accents) to 2 (lighter accents), 0 is the plain palette */
    const val MAX_LIGHTNESS = 2
    /** 0 (plain backgrounds) to 4 (darkest) */
    const val MAX_DARKNESS = 4

    const val DEFAULT_CUSTOM_COLOR: Int = 0xFFB87333.toInt()

    private const val HUE_STEP = 10

    data class Preset(
        val id: String,
        val color: Int,
        val lightness: Int = 0,
        val darkness: Int = 0
    )

    /** Ready-made looks (same ids/colors as Copper's presets). */
    val PRESETS: List<Preset> = listOf(
        Preset("crimson", 0xFFC62828.toInt(), lightness = -1),
        Preset("sunset", 0xFFEF6C00.toInt(), lightness = 1),
        Preset("gold", 0xFFC9A227.toInt(), lightness = 1, darkness = 1),
        Preset("forest", 0xFF2E7D32.toInt(), lightness = -1, darkness = 1),
        Preset("mint", 0xFF26A69A.toInt(), lightness = 2),
        Preset("ocean", 0xFF1976D2.toInt()),
        Preset("midnight", 0xFF3949AB.toInt(), darkness = 3),
        Preset("lavender", 0xFF7E57C2.toInt(), lightness = 2),
        Preset("rose", 0xFFD81B60.toInt(), lightness = 1),
        Preset("amoled", 0xFFB87333.toInt(), darkness = 4)
    )

    /** Applies the selected color source onto the activity theme. Call before setContentView. */
    @JvmStatic
    fun applyColors(activity: Activity) {
        when (val source = AllSettings.launcherColorSource.getValue()) {
            SOURCE_DYNAMIC -> {
                if (DynamicColors.isDynamicColorAvailable()) {
                    DynamicColors.applyToActivityIfAvailable(activity)
                }
            }
            SOURCE_CUSTOM -> {
                val color = AllSettings.launcherCustomColor.getValue()
                applyHuePalette(activity, color)
                applyTones(
                    activity, color,
                    AllSettings.launcherCustomLightness.getValue(),
                    AllSettings.launcherCustomDarkness.getValue()
                )
            }
            SOURCE_DEFAULT -> Unit // static AppTheme palette
            else -> {
                if (source.startsWith(SOURCE_PRESET_PREFIX)) {
                    val preset = PRESETS.firstOrNull {
                        source == SOURCE_PRESET_PREFIX + it.id
                    } ?: return
                    applyHuePalette(activity, preset.color)
                    applyTones(activity, preset.color, preset.lightness, preset.darkness)
                }
            }
        }
    }

    /** The HCT hue (0-360) of a color; palettes are picked by hue. */
    @JvmStatic
    fun hueOf(color: Int): Double = Hct.fromInt(color).hue

    private fun applyHuePalette(activity: Activity, color: Int) {
        val overlay = getOverlay(activity, R.array.theme_hue_overlays, color)
        if (overlay != 0) {
            activity.theme.applyStyle(overlay, true)
        }
    }

    /** Puts the lightness/darkness variants on top of the hue palette. */
    private fun applyTones(activity: Activity, color: Int, lightness: Int, darkness: Int) {
        val accent = when {
            lightness <= -2 -> R.array.theme_accent_deeper
            lightness == -1 -> R.array.theme_accent_deep
            lightness == 1 -> R.array.theme_accent_light
            lightness >= 2 -> R.array.theme_accent_lighter
            else -> 0
        }
        val darkArrays = intArrayOf(
            R.array.theme_dark_1, R.array.theme_dark_2,
            R.array.theme_dark_3, R.array.theme_dark_4
        )
        val dark = if (darkness > 0) darkArrays[minOf(darkness, MAX_DARKNESS) - 1] else 0

        for (array in intArrayOf(accent, dark)) {
            if (array == 0) continue
            val overlay = getOverlay(activity, array, color)
            if (overlay != 0) {
                activity.theme.applyStyle(overlay, true)
            }
        }
    }

    private fun getOverlay(activity: Activity, arrayRes: Int, color: Int): Int {
        val count = 360 / HUE_STEP
        val index = (Math.round(hueOf(color) / HUE_STEP) % count).toInt()
        val overlays = activity.resources.obtainTypedArray(arrayRes)
        return try {
            overlays.getResourceId(index, 0)
        } finally {
            overlays.recycle()
        }
    }
}
