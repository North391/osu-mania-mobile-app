package com.example.mania4k.skin

import java.io.File

object SkinIniParser {

    private data class IniSection(
        val name: String,
        val properties: MutableMap<String, String> = LinkedHashMap()
    )

    fun parse(skinDir: File, defaultSkinId: String): SkinParseResult {
        // Case-insensitive lookup for skin.ini (handles Skin.ini, SKIN.INI, etc.)
        val iniFile = skinDir.listFiles()?.firstOrNull { it.isFile && it.name.equals("skin.ini", ignoreCase = true) }
        if (iniFile == null || !iniFile.exists()) {
            val fallbackMeta = SkinMetadata(
                id = defaultSkinId,
                name = skinDir.name,
                author = "Unknown",
                version = "1.0",
                folderPath = skinDir.absolutePath,
                is4KSupported = false
            )
            return SkinParseResult(
                metadata = fallbackMeta,
                config4K = null,
                is4KSupported = false,
                errorMessage = "skin.ini not found in skin directory"
            )
        }

        return try {
            val content = readUtf8TextWithoutBom(iniFile)
            val sections = parseSections(content)

            // Extract [General]
            val generalSection = sections.firstOrNull { it.name.equals("General", ignoreCase = true) }
            val rawName = generalSection?.properties?.get("name") ?: skinDir.name
            val rawAuthor = generalSection?.properties?.get("author") ?: "Unknown"
            val rawVersion = generalSection?.properties?.get("version") ?: "1.0"

            // Find [Mania] section with Keys: 4
            val maniaSections = sections.filter { it.name.equals("Mania", ignoreCase = true) }
            val mania4KSection = maniaSections.firstOrNull { section ->
                val keysStr = section.properties["keys"] ?: section.properties["key"]
                val keysInt = keysStr?.replace(Regex("[^0-9]"), "")?.toIntOrNull()
                keysInt == 4
            }

            val is4KSupported = mania4KSection != null
            val config4K = mania4KSection?.let { parseMania4KConfig(it.properties) }

            val metadata = SkinMetadata(
                id = defaultSkinId,
                name = rawName,
                author = rawAuthor,
                version = rawVersion,
                folderPath = skinDir.absolutePath,
                is4KSupported = is4KSupported
            )

            SkinParseResult(
                metadata = metadata,
                config4K = config4K,
                is4KSupported = is4KSupported,
                errorMessage = if (!is4KSupported) "Skin does not contain a 4K [Mania] section (Keys: 4)" else null
            )
        } catch (e: Exception) {
            val fallbackMeta = SkinMetadata(
                id = defaultSkinId,
                name = skinDir.name,
                author = "Unknown",
                version = "1.0",
                folderPath = skinDir.absolutePath,
                is4KSupported = false
            )
            SkinParseResult(
                metadata = fallbackMeta,
                config4K = null,
                is4KSupported = false,
                errorMessage = "Failed to parse skin.ini: ${e.message}"
            )
        }
    }

    private fun readUtf8TextWithoutBom(file: File): String {
        val bytes = file.readBytes()
        if (bytes.size >= 3 && bytes[0] == 0xEF.toByte() && bytes[1] == 0xBB.toByte() && bytes[2] == 0xBF.toByte()) {
            return String(bytes, 3, bytes.size - 3, Charsets.UTF_8)
        }
        return String(bytes, Charsets.UTF_8)
    }

    private fun parseSections(content: String): List<IniSection> {
        val sections = mutableListOf<IniSection>()
        var currentSection: IniSection? = null

        content.lines().forEach { rawLine ->
            var line = rawLine.trim()
            if (line.startsWith("\uFEFF")) {
                line = line.substring(1).trim()
            }
            var commentIdx = line.indexOf("//")
            if (commentIdx < 0) {
                commentIdx = line.indexOf(';')
            }
            if (commentIdx >= 0) {
                line = line.substring(0, commentIdx).trim()
            }
            if (line.isEmpty()) return@forEach

            if (line.startsWith("[") && line.contains("]")) {
                val secName = line.substring(1, line.indexOf("]")).trim()
                currentSection = IniSection(secName)
                sections.add(currentSection)
            } else if (currentSection != null) {
                val colonIdx = line.indexOfAny(charArrayOf(':', '='))
                if (colonIdx > 0) {
                    val key = line.substring(0, colonIdx).trim().lowercase()
                    val value = line.substring(colonIdx + 1).trim()
                        .removeSurrounding("\"").removeSurrounding("'")
                        .replace("\\", "/").trim()
                    if (value.isNotEmpty()) {
                        currentSection.properties[key] = value
                    }
                }
            }
        }

        return sections
    }

    private fun parseMania4KConfig(props: Map<String, String>): Mania4KSkinConfig {
        fun getStr(key: String): String? = props[key.lowercase()]
        fun getFloat(key: String): Float? = getStr(key)?.toFloatOrNull()
        fun getInt(key: String): Int? = getStr(key)?.toIntOrNull()
        fun getBool(key: String): Boolean? {
            val v = getStr(key)?.lowercase() ?: return null
            return v == "1" || v == "true" || v == "yes"
        }

        fun getFloatList(key: String): List<Float> {
            val raw = getStr(key) ?: return emptyList()
            return raw.split(",")
                .mapNotNull { it.trim().toFloatOrNull() }
        }

        val keyImage = (0..3).map { getStr("keyimage$it") }
        val keyImageD = (0..3).map { getStr("keyimage${it}d") }
        val noteImage = (0..3).map { getStr("noteimage$it") }
        val noteImageH = (0..3).map { getStr("noteimage${it}h") }
        val noteImageL = (0..3).map { getStr("noteimage${it}l") }
        val noteImageT = (0..3).map { getStr("noteimage${it}t") }

        return Mania4KSkinConfig(
            keys = 4,
            columnStart = getFloat("columnstart"),
            columnWidth = getFloatList("columnwidth"),
            columnSpacing = getFloatList("columnspacing"),
            columnLineWidth = getFloatList("columnlinewidth"),
            hitPosition = getFloat("hitposition"),
            scorePosition = getFloat("scoreposition"),
            comboPosition = getFloat("comboposition"),
            judgementLine = getBool("judgementline"),
            keysUnderNotes = getBool("keysundernotes"),
            upsideDown = getBool("upsidedown"),
            keyFlipWhenUpsideDown = getBool("keyflipwhenupsidedown"),
            widthForNoteHeightScale = getFloat("widthfornoteheightscale"),
            lightFramePerSecond = getInt("lightframepersecond"),
            specialStyle = getInt("specialstyle"),

            keyImage = keyImage,
            keyImageD = keyImageD,
            noteImage = noteImage,
            noteImageH = noteImageH,
            noteImageL = noteImageL,
            noteImageT = noteImageT,

            stageLeft = getStr("stageleft"),
            stageRight = getStr("stageright"),
            stageBottom = getStr("stagebottom"),
            stageHint = getStr("stagehint"),
            warningArrow = getStr("warningarrow"),
            hit0 = getStr("hit0"),
            hit50 = getStr("hit50"),
            hit100 = getStr("hit100"),
            hit200 = getStr("hit200"),
            hit300 = getStr("hit300"),
            hit300g = getStr("hit300g"),
            lightingN = getStr("lightingn"),
            lightingL = getStr("lightingl")
        )
    }
}
