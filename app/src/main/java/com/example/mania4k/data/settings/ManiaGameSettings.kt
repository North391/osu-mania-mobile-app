package com.example.mania4k.data.settings

import android.content.Context
import android.graphics.Color

enum class GameOrientationMode {
    LANDSCAPE,
    PORTRAIT
}

enum class NoteSkinType(val displayName: String) {
    BAR("Bar Skin"),
    CIRCLE("Circle Skin"),
    ARROW("Arrow Skin")
}

enum class ReceptorStyleOverride(val displayName: String) {
    AUTO_OSK("Skin Default"),
    CIRCLE("Circle"),
    BAR("Bar"),
    ARROW("Arrow")
}

data class ManiaSettingsState(
    val backgroundDimPercent: Int = 70,     // 0..100
    val scrollSpeed: Int = 24,              // 10..100
    val offsetMs: Int = 0,                  // -200..+200 ms
    val gameMode: GameOrientationMode = GameOrientationMode.LANDSCAPE,
    val noteSkin: NoteSkinType = NoteSkinType.BAR,
    val receptorStyle: ReceptorStyleOverride = ReceptorStyleOverride.AUTO_OSK,
    val keyColors: IntArray = intArrayOf(
        Color.parseColor("#F8FAFC"), // K1
        Color.parseColor("#2CE6FF"), // K2
        Color.parseColor("#2CE6FF"), // K3
        Color.parseColor("#F8FAFC")  // K4
    ),
    val noteSizePercent: Int = 100,         // 50..150 %
    val hitPosition: Int = 402,             // 240..480 (osu! 480p scale, default 402)
    val laneWidthOffsetPx: Int = 0,         // 0..+40 px
    val playfieldZoomPercent: Int = 100,    // 50..100 %
    val targetRefreshRate: Int = 120,       // 60 or 120 Hz
    val judgmentDifficulty: Int = 0,        // 0 = Easy, 1 = Normal, 2 = Strict
    val musicVolumePercent: Int = 100,      // 0..100 %
    val hitsoundVolumePercent: Int = 100,   // 0..100 %
    val customStageLeftPath: String? = null,
    val customStageRightPath: String? = null
) {
    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (javaClass != other?.javaClass) return false

        other as ManiaSettingsState

        if (backgroundDimPercent != other.backgroundDimPercent) return false
        if (scrollSpeed != other.scrollSpeed) return false
        if (offsetMs != other.offsetMs) return false
        if (gameMode != other.gameMode) return false
        if (noteSkin != other.noteSkin) return false
        if (!keyColors.contentEquals(other.keyColors)) return false
        if (noteSizePercent != other.noteSizePercent) return false
        if (hitPosition != other.hitPosition) return false
        if (laneWidthOffsetPx != other.laneWidthOffsetPx) return false
        if (playfieldZoomPercent != other.playfieldZoomPercent) return false
        if (targetRefreshRate != other.targetRefreshRate) return false
        if (judgmentDifficulty != other.judgmentDifficulty) return false
        if (musicVolumePercent != other.musicVolumePercent) return false
        if (hitsoundVolumePercent != other.hitsoundVolumePercent) return false
        if (customStageLeftPath != other.customStageLeftPath) return false
        if (customStageRightPath != other.customStageRightPath) return false

        return true
    }

    override fun hashCode(): Int {
        var result = backgroundDimPercent
        result = 31 * result + scrollSpeed
        result = 31 * result + offsetMs
        result = 31 * result + gameMode.hashCode()
        result = 31 * result + noteSkin.hashCode()
        result = 31 * result + keyColors.contentHashCode()
        result = 31 * result + noteSizePercent
        result = 31 * result + hitPosition
        result = 31 * result + laneWidthOffsetPx
        result = 31 * result + playfieldZoomPercent
        result = 31 * result + targetRefreshRate
        result = 31 * result + judgmentDifficulty
        result = 31 * result + musicVolumePercent
        result = 31 * result + hitsoundVolumePercent
        result = 31 * result + (customStageLeftPath?.hashCode() ?: 0)
        result = 31 * result + (customStageRightPath?.hashCode() ?: 0)
        return result
    }
}

class ManiaGameSettings(context: Context) {

    private val prefs = context.applicationContext
        .getSharedPreferences("mania_4k_options", Context.MODE_PRIVATE)

    private val defaultKeyColors = intArrayOf(
        Color.parseColor("#F8FAFC"),
        Color.parseColor("#2CE6FF"),
        Color.parseColor("#2CE6FF"),
        Color.parseColor("#F8FAFC")
    )

    fun load(): ManiaSettingsState {
        val modeName = prefs.getString("game_mode", GameOrientationMode.LANDSCAPE.name)
            ?: GameOrientationMode.LANDSCAPE.name
        val skinName = prefs.getString("note_skin", NoteSkinType.BAR.name)
            ?: NoteSkinType.BAR.name

        val loadedKeys = IntArray(4) { index ->
            prefs.getInt("key_color_$index", defaultKeyColors[index])
        }

        val receptorStyleName = prefs.getString("receptor_style", ReceptorStyleOverride.AUTO_OSK.name)
            ?: ReceptorStyleOverride.AUTO_OSK.name

        return ManiaSettingsState(
            backgroundDimPercent = prefs.getInt("bg_dim", 70).coerceIn(0, 100),
            scrollSpeed = prefs.getInt("scroll_speed", 24).coerceIn(10, 100),
            offsetMs = prefs.getInt("offset_ms", 0).coerceIn(-200, 200),
            gameMode = runCatching { GameOrientationMode.valueOf(modeName) }
                .getOrDefault(GameOrientationMode.LANDSCAPE),
            noteSkin = runCatching { NoteSkinType.valueOf(skinName) }
                .getOrDefault(NoteSkinType.BAR),
            receptorStyle = runCatching { ReceptorStyleOverride.valueOf(receptorStyleName) }
                .getOrDefault(ReceptorStyleOverride.AUTO_OSK),
            keyColors = loadedKeys,
            noteSizePercent = prefs.getInt("note_size_percent", 100).coerceIn(50, 150),
            hitPosition = prefs.getInt("hit_position", 402).coerceIn(240, 480),
            laneWidthOffsetPx = prefs.getInt("lane_width_offset_px", 0).coerceIn(0, 40),
            playfieldZoomPercent = prefs.getInt("playfield_zoom_percent", 100).coerceIn(50, 100),
            targetRefreshRate = prefs.getInt("target_refresh_rate", 120).coerceIn(60, 120),
            judgmentDifficulty = prefs.getInt("judgment_difficulty", 0).coerceIn(0, 2),
            musicVolumePercent = prefs.getInt("music_volume_percent", 100).coerceIn(0, 100),
            hitsoundVolumePercent = prefs.getInt("hitsound_volume_percent", 100).coerceIn(0, 100),
            customStageLeftPath = prefs.getString("custom_stage_left_path", null),
            customStageRightPath = prefs.getString("custom_stage_right_path", null)
        )
    }

    fun saveBackgroundDim(percent: Int) {
        prefs.edit().putInt("bg_dim", percent.coerceIn(0, 100)).apply()
    }

    fun saveScrollSpeed(speed: Int) {
        prefs.edit().putInt("scroll_speed", speed.coerceIn(10, 100)).apply()
    }

    fun saveOffsetMs(offset: Int) {
        prefs.edit().putInt("offset_ms", offset.coerceIn(-200, 200)).apply()
    }

    fun saveGameMode(mode: GameOrientationMode) {
        prefs.edit().putString("game_mode", mode.name).apply()
    }

    fun saveNoteSkin(skin: NoteSkinType) {
        prefs.edit().putString("note_skin", skin.name).apply()
    }

    fun saveReceptorStyle(style: ReceptorStyleOverride) {
        prefs.edit().putString("receptor_style", style.name).apply()
    }

    fun saveKeyColor(keyIndex: Int, color: Int) {
        val index = keyIndex.coerceIn(0, 3)
        prefs.edit().putInt("key_color_$index", color).apply()
    }

    fun saveNoteSizePercent(percent: Int) {
        prefs.edit().putInt("note_size_percent", percent.coerceIn(50, 150)).apply()
    }

    fun saveHitPosition(position: Int) {
        prefs.edit().putInt("hit_position", position.coerceIn(240, 480)).apply()
    }

    fun saveLaneWidthOffsetPx(offsetPx: Int) {
        prefs.edit().putInt("lane_width_offset_px", offsetPx.coerceIn(0, 40)).apply()
    }

    fun savePlayfieldZoomPercent(percent: Int) {
        prefs.edit().putInt("playfield_zoom_percent", percent.coerceIn(50, 100)).apply()
    }

    fun saveTargetRefreshRate(rate: Int) {
        prefs.edit().putInt("target_refresh_rate", rate.coerceIn(60, 120)).apply()
    }

    fun saveJudgmentDifficulty(mode: Int) {
        prefs.edit().putInt("judgment_difficulty", mode.coerceIn(0, 2)).apply()
    }

    fun saveMusicVolumePercent(percent: Int) {
        prefs.edit().putInt("music_volume_percent", percent.coerceIn(0, 100)).apply()
    }

    fun saveHitsoundVolumePercent(percent: Int) {
        prefs.edit().putInt("hitsound_volume_percent", percent.coerceIn(0, 100)).apply()
    }

    fun saveCustomStageLeftPath(path: String?) {
        if (path.isNullOrBlank()) {
            prefs.edit().remove("custom_stage_left_path").apply()
        } else {
            prefs.edit().putString("custom_stage_left_path", path).apply()
        }
    }

    fun saveCustomStageRightPath(path: String?) {
        if (path.isNullOrBlank()) {
            prefs.edit().remove("custom_stage_right_path").apply()
        } else {
            prefs.edit().putString("custom_stage_right_path", path).apply()
        }
    }
}
