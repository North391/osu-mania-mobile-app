package com.example.mania4k.skin

import android.content.ContentResolver
import android.content.Context
import android.content.SharedPreferences
import android.net.Uri
import com.example.mania4k.ManiaSkinType
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

class Mania4KSkinRepository(private val context: Context) {

    companion object {
        private const val PREFS_NAME = "mania_skin_repository"
        private const val KEY_ACTIVE_SKIN_ID = "active_skin_id"
        private const val KEY_SKIN_REGISTRY = "skin_registry_json"

        const val DEFAULT_SKIN_BAR = "bar"
        const val DEFAULT_SKIN_CIRCLE = "circle"
        const val DEFAULT_SKIN_ARROW = "arrow"
    }

    private val prefs: SharedPreferences =
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    private val skinsDir: File
        get() = File(context.filesDir, "skins").apply { if (!exists()) mkdirs() }

    suspend fun getAllSkins(): List<SkinMetadata> = withContext(Dispatchers.IO) {
        val list = mutableListOf<SkinMetadata>()

        // Built-in default skins
        list.add(SkinMetadata(DEFAULT_SKIN_BAR, ManiaSkinType.BAR.displayName, "Built-in", "1.0", "", true))
        list.add(SkinMetadata(DEFAULT_SKIN_CIRCLE, ManiaSkinType.CIRCLE.displayName, "Built-in", "1.0", "", true))
        list.add(SkinMetadata(DEFAULT_SKIN_ARROW, ManiaSkinType.ARROW.displayName, "Built-in", "1.0", "", true))

        // Custom imported skins from storage
        val registeredSkins = loadRegistry()
        val customSkins = mutableListOf<SkinMetadata>()

        val subFolders = skinsDir.listFiles()?.filter { it.isDirectory } ?: emptyList()
        for (folder in subFolders) {
            val parseResult = SkinIniParser.parse(folder, folder.name)
            val regMeta = registeredSkins.firstOrNull { it.id == folder.name }

            val meta = parseResult.metadata.copy(
                id = folder.name,
                name = regMeta?.name ?: parseResult.metadata.name,
                author = regMeta?.author ?: parseResult.metadata.author,
                folderPath = folder.absolutePath,
                is4KSupported = parseResult.is4KSupported
            )
            customSkins.add(meta)
        }

        list.addAll(customSkins)
        list
    }

    fun getActiveSkinId(): String {
        return prefs.getString(KEY_ACTIVE_SKIN_ID, DEFAULT_SKIN_BAR) ?: DEFAULT_SKIN_BAR
    }

    fun setActiveSkinId(id: String) {
        prefs.edit().putString(KEY_ACTIVE_SKIN_ID, id).apply()
    }

    suspend fun importSkinFromUri(uri: Uri, contentResolver: ContentResolver): SkinParseResult =
        withContext(Dispatchers.IO) {
            val result = SkinArchiveExtractor.extractAndValidateOsk(context, uri, contentResolver)
            if (result.is4KSupported) {
                saveSkinToRegistry(result.metadata)
                setActiveSkinId(result.metadata.id)
            }
            result
        }

    suspend fun deleteSkin(skinId: String): Boolean = withContext(Dispatchers.IO) {
        if (skinId == DEFAULT_SKIN_BAR || skinId == DEFAULT_SKIN_CIRCLE || skinId == DEFAULT_SKIN_ARROW) {
            return@withContext false
        }

        val skinFolder = File(skinsDir, skinId)
        if (skinFolder.exists()) {
            skinFolder.deleteRecursively()
        }

        val registry = loadRegistry().filterNot { it.id == skinId }
        saveRegistry(registry)

        if (getActiveSkinId() == skinId) {
            setActiveSkinId(DEFAULT_SKIN_BAR)
        }
        true
    }

    fun getSkinDir(skinId: String): File? {
        val folder = File(skinsDir, skinId)
        return if (folder.exists() && folder.isDirectory) folder else null
    }

    private fun saveSkinToRegistry(meta: SkinMetadata) {
        val list = loadRegistry().filterNot { it.id == meta.id }.toMutableList()
        list.add(meta)
        saveRegistry(list)
    }

    private fun loadRegistry(): List<SkinMetadata> {
        val raw = prefs.getString(KEY_SKIN_REGISTRY, null) ?: return emptyList()
        return try {
            val arr = JSONArray(raw)
            val list = mutableListOf<SkinMetadata>()
            for (i in 0 until arr.length()) {
                val obj = arr.getJSONObject(i)
                list.add(
                    SkinMetadata(
                        id = obj.optString("id", ""),
                        name = obj.optString("name", ""),
                        author = obj.optString("author", ""),
                        version = obj.optString("version", "1.0"),
                        folderPath = obj.optString("folderPath", ""),
                        is4KSupported = obj.optBoolean("is4KSupported", true)
                    )
                )
            }
            list
        } catch (_: Exception) {
            emptyList()
        }
    }

    private fun saveRegistry(list: List<SkinMetadata>) {
        val arr = JSONArray()
        for (item in list) {
            arr.put(
                JSONObject().apply {
                    put("id", item.id)
                    put("name", item.name)
                    put("author", item.author)
                    put("version", item.version)
                    put("folderPath", item.folderPath)
                    put("is4KSupported", item.is4KSupported)
                }
            )
        }
        prefs.edit().putString(KEY_SKIN_REGISTRY, arr.toString()).apply()
    }
}
