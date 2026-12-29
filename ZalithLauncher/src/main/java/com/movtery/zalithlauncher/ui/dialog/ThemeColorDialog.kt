package com.movtery.zalithlauncher.ui.dialog

import android.app.Activity
import android.content.Context
import android.graphics.Color
import android.view.LayoutInflater
import androidx.appcompat.app.AlertDialog
import com.movtery.zalithlauncher.R
import com.movtery.zalithlauncher.databinding.DialogThemeColorZfhBinding
import com.movtery.zalithlauncher.setting.AllSettings
import com.movtery.zalithlauncher.utils.theme.ThemeManager
import kotlin.math.roundToInt

/**
 * Custom theme color picker (hue + accent lightness + background darkness),
 * modeled on Copper's ThemeColorPreference dialog. Applying saves a custom
 * color source and recreates the activity so every screen re-themes live.
 */
class ThemeColorDialog(private val context: Context) {

    private val binding = DialogThemeColorZfhBinding.inflate(LayoutInflater.from(context))

    fun showDialog() {
        initFromSettings()
        AlertDialog.Builder(context, R.style.CustomAlertDialogTheme)
            .setTitle(R.string.setting_custom_theme_color)
            .setView(binding.root)
            .setPositiveButton(android.R.string.ok) { _, _ -> applySelection() }
            .setNegativeButton(android.R.string.cancel, null)
            .show()
    }

    private fun initFromSettings() {
        val currentColor = AllSettings.launcherCustomColor.getValue()
        binding.hueSlider.value = ThemeManager.hueOf(currentColor).toFloat()
        binding.lightnessSlider.value =
            AllSettings.launcherCustomLightness.getValue().toFloat()
        binding.darknessSlider.value =
            AllSettings.launcherCustomDarkness.getValue().toFloat()

        val refreshPreview = {
            val hue = binding.hueSlider.value
            binding.colorPreview.setBackgroundColor(hueToColor(hue))
            binding.hueValue.text = context.getString(R.string.theme_color_hue_value, hue.roundToInt())
            binding.lightnessValue.text = binding.lightnessSlider.value.roundToInt().toString()
            binding.darknessValue.text = binding.darknessSlider.value.roundToInt().toString()
        }
        binding.hueSlider.addOnChangeListener { _, _, _ -> refreshPreview() }
        binding.lightnessSlider.addOnChangeListener { _, _, _ -> refreshPreview() }
        binding.darknessSlider.addOnChangeListener { _, _, _ -> refreshPreview() }
        refreshPreview()
    }

    private fun hueToColor(hue: Float): Int {
        return Color.HSVToColor(floatArrayOf(hue % 360f, 0.72f, 0.88f))
    }

    private fun applySelection() {
        val color = hueToColor(binding.hueSlider.value)
        AllSettings.launcherCustomColor.put(color).save()
        AllSettings.launcherCustomLightness
            .put(binding.lightnessSlider.value.roundToInt()).save()
        AllSettings.launcherCustomDarkness
            .put(binding.darknessSlider.value.roundToInt()).save()
        AllSettings.launcherColorSource.put(ThemeManager.SOURCE_CUSTOM).save()
        (context as? Activity)?.recreate()
    }
}
