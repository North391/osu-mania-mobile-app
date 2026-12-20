package com.example.mania4k.skin

data class SkinMetadata(
    val id: String,
    val name: String,
    val author: String,
    val version: String,
    val folderPath: String,
    val is4KSupported: Boolean,
    val importedAtMs: Long = System.currentTimeMillis()
) {
    val versionFloat: Float
        get() = runCatching {
            if (version.equals("latest", ignoreCase = true)) 2.7f
            else version.replace(Regex("[^0-9.]"), "").toFloatOrNull() ?: 1.0f
        }.getOrDefault(1.0f)
}

data class Mania4KSkinConfig(
    val keys: Int = 4,
    val columnStart: Float? = null,
    val columnWidth: List<Float> = emptyList(),
    val columnSpacing: List<Float> = emptyList(),
    val columnLineWidth: List<Float> = emptyList(),
    val hitPosition: Float? = null,
    val scorePosition: Float? = null,
    val comboPosition: Float? = null,
    val judgementLine: Boolean? = null,
    val keysUnderNotes: Boolean? = null,
    val upsideDown: Boolean? = null,
    val keyFlipWhenUpsideDown: Boolean? = null,
    val widthForNoteHeightScale: Float? = null,
    val lightFramePerSecond: Int? = null,
    val specialStyle: Int? = null,

    // 4K Asset Paths from skin.ini
    val keyImage: List<String?> = List(4) { null },
    val keyImageD: List<String?> = List(4) { null },
    val noteImage: List<String?> = List(4) { null },
    val noteImageH: List<String?> = List(4) { null },
    val noteImageL: List<String?> = List(4) { null },
    val noteImageT: List<String?> = List(4) { null },

    val stageLeft: String? = null,
    val stageRight: String? = null,
    val stageBottom: String? = null,
    val stageHint: String? = null,
    val warningArrow: String? = null,
    val hit0: String? = null,
    val hit50: String? = null,
    val hit100: String? = null,
    val hit200: String? = null,
    val hit300: String? = null,
    val hit300g: String? = null,
    val lightingN: String? = null,
    val lightingL: String? = null
)

data class SkinParseResult(
    val metadata: SkinMetadata,
    val config4K: Mania4KSkinConfig?,
    val is4KSupported: Boolean,
    val errorMessage: String? = null
)
