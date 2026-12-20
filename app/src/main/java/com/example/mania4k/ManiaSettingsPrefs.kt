package com.example.mania4k

import android.content.Context
import android.content.SharedPreferences
import com.example.mania4k.data.settings.GameOrientationMode
import com.example.mania4k.data.settings.ManiaGameSettings
import com.example.mania4k.data.settings.NoteSkinType

data class Mania4KSettings(
    val scrollSpeedPxPerMs: Float,
    val audioOffsetMs: Long,
    val backgroundDimPercent: Int, // 0..95
    val skinType: ManiaSkinType = ManiaSkinType.BAR,
    val playOrientation: ManiaPlayOrientation = ManiaPlayOrientation.LANDSCAPE,
    val targetRefreshRate: Int = 120 // 60 or 120 Hz
) {
    val backgroundDimAlpha: Float
        get() = (backgroundDimPercent.coerceIn(0, 95) / 100f)
}

object ManiaSettingsPrefs {

    private const val PREFS_NAME = "mania_4k_settings"
    private const val KEY_SCROLL_SPEED = "scroll_speed_px_per_ms"
    private const val KEY_AUDIO_OFFSET = "audio_offset_ms"
    private const val KEY_BG_DIM = "background_dim_percent"
    private const val KEY_SKIN_TYPE = "skin_type"
    private const val KEY_PLAY_ORIENTATION = "play_orientation"

    const val DEFAULT_SCROLL_SPEED = 1.25f
    const val DEFAULT_AUDIO_OFFSET_MS = 0L
    const val DEFAULT_BG_DIM_PERCENT = 65

    private fun prefs(context: Context): SharedPreferences =
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    fun load(context: Context): Mania4KSettings {
        val gameSettings = ManiaGameSettings(context).load()

        val mappedSkin = when (gameSettings.noteSkin) {
            NoteSkinType.BAR -> ManiaSkinType.BAR
            NoteSkinType.CIRCLE -> ManiaSkinType.CIRCLE
            NoteSkinType.ARROW -> ManiaSkinType.ARROW
        }

        val mappedOrientation = when (gameSettings.gameMode) {
            GameOrientationMode.LANDSCAPE -> ManiaPlayOrientation.LANDSCAPE
            GameOrientationMode.PORTRAIT -> ManiaPlayOrientation.PORTRAIT
        }

        val mappedSpeed = (gameSettings.scrollSpeed / 20.0f).coerceIn(0.40f, 6.00f)

        return Mania4KSettings(
            scrollSpeedPxPerMs = mappedSpeed,
            audioOffsetMs = gameSettings.offsetMs.toLong(),
            backgroundDimPercent = gameSettings.backgroundDimPercent,
            skinType = mappedSkin,
            playOrientation = mappedOrientation,
            targetRefreshRate = gameSettings.targetRefreshRate
        )
    }

    fun save(context: Context, settings: Mania4KSettings) {
        prefs(context).edit()
            .putFloat(KEY_SCROLL_SPEED, settings.scrollSpeedPxPerMs.coerceIn(0.40f, 6.00f))
            .putLong(KEY_AUDIO_OFFSET, settings.audioOffsetMs.coerceIn(-250L, 250L))
            .putInt(KEY_BG_DIM, settings.backgroundDimPercent.coerceIn(0, 95))
            .putString(KEY_SKIN_TYPE, settings.skinType.id)
            .putString(KEY_PLAY_ORIENTATION, settings.playOrientation.id)
            .apply()
    }

    fun resetDefaults(context: Context): Mania4KSettings {
        val defaults = Mania4KSettings(
            scrollSpeedPxPerMs = DEFAULT_SCROLL_SPEED,
            audioOffsetMs = DEFAULT_AUDIO_OFFSET_MS,
            backgroundDimPercent = DEFAULT_BG_DIM_PERCENT,
            skinType = ManiaSkinType.BAR,
            playOrientation = ManiaPlayOrientation.LANDSCAPE,
            targetRefreshRate = 120
        )
        save(context, defaults)
        return defaults
    }
}
