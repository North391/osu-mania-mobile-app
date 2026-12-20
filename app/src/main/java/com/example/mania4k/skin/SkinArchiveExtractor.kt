package com.example.mania4k.skin

import android.content.ContentResolver
import android.content.Context
import android.net.Uri
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.InputStream
import java.util.UUID
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream

object SkinArchiveExtractor {

    private const val MAX_TOTAL_UNCOMPRESSED_BYTES = 300 * 1024 * 1024L // 300MB zip bomb threshold
    private const val MAX_ENTRY_COUNT = 2500

    suspend fun extractAndValidateOsk(
        context: Context,
        uri: Uri,
        contentResolver: ContentResolver
    ): SkinParseResult = withContext(Dispatchers.IO) {
        val tempId = UUID.randomUUID().toString()
        val tempDir = File(context.filesDir, "temp_skins/$tempId").apply { mkdirs() }
        val finalSkinsDir = File(context.filesDir, "skins").apply { mkdirs() }

        try {
            val inputStream = contentResolver.openInputStream(uri)
                ?: return@withContext SkinParseResult(
                    metadata = SkinMetadata("", "", "", "", "", false),
                    config4K = null,
                    is4KSupported = false,
                    errorMessage = "Failed to open input stream for selected file"
                )

            inputStream.use { stream ->
                unzipToDirectory(stream, tempDir)
            }

            // Auto-detect actual skin root (handles archives with outer folders or root files)
            val detectedSkinRoot = findSkinRoot(tempDir) ?: tempDir

            // Parse skin.ini (supports Skin.ini, SKIN.INI, etc.)
            val parseResult = SkinIniParser.parse(detectedSkinRoot, tempId)

            if (!parseResult.is4KSupported) {
                tempDir.deleteRecursively()
                return@withContext parseResult
            }

            // Move skin root to permanent storage
            val finalSkinDir = File(finalSkinsDir, tempId).apply { mkdirs() }
            detectedSkinRoot.copyRecursively(finalSkinDir, overwrite = true)
            tempDir.deleteRecursively()

            val finalMeta = parseResult.metadata.copy(
                id = tempId,
                folderPath = finalSkinDir.absolutePath
            )

            SkinParseResult(
                metadata = finalMeta,
                config4K = parseResult.config4K,
                is4KSupported = true
            )
        } catch (e: Exception) {
            tempDir.deleteRecursively()
            SkinParseResult(
                metadata = SkinMetadata("", "", "", "", "", false),
                config4K = null,
                is4KSupported = false,
                errorMessage = "Extraction failed: ${e.localizedMessage ?: e.message}"
            )
        }
    }

    private fun unzipToDirectory(inputStream: InputStream, destinationDir: File) {
        val destCanonicalPath = destinationDir.canonicalPath + File.separator
        val zipStream = ZipInputStream(inputStream, Charsets.UTF_8)

        var entryCount = 0
        var totalBytes = 0L
        val buffer = ByteArray(8192)

        while (true) {
            val entry: ZipEntry = try {
                zipStream.nextEntry ?: break
            } catch (e: Exception) {
                break
            }
            entryCount++
            if (entryCount > MAX_ENTRY_COUNT) {
                throw IllegalStateException("Archive contains too many files (zip bomb protection)")
            }

            val entryName = entry.name.replace('\\', '/')
            val destFile = File(destinationDir, entryName)

            // Security check: Zip Slip protection
            if (!destFile.canonicalPath.startsWith(destCanonicalPath) && destFile.canonicalPath != destinationDir.canonicalPath) {
                throw SecurityException("Illegal ZIP entry path traversal: ${entry.name}")
            }

            if (entry.isDirectory) {
                destFile.mkdirs()
            } else {
                destFile.parentFile?.mkdirs()
                destFile.outputStream().use { out ->
                    while (true) {
                        val read = zipStream.read(buffer)
                        if (read <= 0) break
                        totalBytes += read
                        if (totalBytes > MAX_TOTAL_UNCOMPRESSED_BYTES) {
                            throw IllegalStateException("Archive size exceeds maximum allowed limit (zip bomb protection)")
                        }
                        out.write(buffer, 0, read)
                    }
                }
            }
            try {
                zipStream.closeEntry()
            } catch (_: Exception) {}
        }
    }

    /**
     * Recursively locates the directory containing skin.ini (ignoring case) closest to top level.
     */
    private fun findSkinRoot(dir: File): File? {
        val iniFile = dir.listFiles()?.firstOrNull { it.isFile && it.name.equals("skin.ini", ignoreCase = true) }
        if (iniFile != null) {
            return dir
        }
        val subDirs = dir.listFiles()?.filter { it.isDirectory } ?: emptyList()
        for (sub in subDirs) {
            val found = findSkinRoot(sub)
            if (found != null) return found
        }
        return null
    }
}