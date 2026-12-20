package com.example.mania4k.skin

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Matrix
import android.util.Log
import com.example.mania4k.ManiaJudgment
import com.example.mania4k.R
import com.example.mania4k.data.settings.ManiaGameSettings
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import kotlin.math.roundToInt

object Mania4KSkinManager {

    private const val TAG = "SkinDebug"

    private var activeSkinId: String = Mania4KSkinRepository.DEFAULT_SKIN_BAR
    private var activeConfig: Mania4KSkinConfig? = null
    private var assetResolver: Mania4KAssetResolver? = null

    // Cached Bitmaps for active custom 4K skin
    private val keyIdleBitmaps = arrayOfNulls<Bitmap>(4)
    private val keyPressedBitmaps = arrayOfNulls<Bitmap>(4)
    private val noteHeadBitmaps = arrayOfNulls<Bitmap>(4)
    private val holdHeadBitmaps = arrayOfNulls<Bitmap>(4)
    private val holdBodyBitmaps = arrayOfNulls<Bitmap>(4)
    private val holdTailBitmaps = arrayOfNulls<Bitmap>(4)

    // Cached Judgment Bitmaps
    private var hit0Bitmap: Bitmap? = null
    private var hit50Bitmap: Bitmap? = null
    private var hit100Bitmap: Bitmap? = null
    private var hit200Bitmap: Bitmap? = null
    private var hit300Bitmap: Bitmap? = null
    private var hit300gBitmap: Bitmap? = null

    // Cached Stage Side-Graphics Bitmaps
    private var stageLeftBitmap: Bitmap? = null
    private var stageRightBitmap: Bitmap? = null

    val isCustomOskActive: Boolean
        get() = assetResolver != null && activeConfig != null

    val active4KConfig: Mania4KSkinConfig?
        get() = activeConfig

    suspend fun loadActiveSkin(context: Context): String = withContext(Dispatchers.IO) {
        val repo = Mania4KSkinRepository(context)
        val skinId = repo.getActiveSkinId()
        setActiveSkin(context, skinId)
        skinId
    }

    suspend fun setActiveSkin(context: Context, skinId: String) = withContext(Dispatchers.IO) {
        val repo = Mania4KSkinRepository(context)
        repo.setActiveSkinId(skinId)
        activeSkinId = skinId

        recycleBitmaps()

        val skinDir = repo.getSkinDir(skinId)
        if (skinDir != null && skinDir.exists()) {
            val parseResult = SkinIniParser.parse(skinDir, skinId)
            if (parseResult.is4KSupported && parseResult.config4K != null) {
                val resolver = Mania4KAssetResolver(skinDir)
                assetResolver = resolver
                activeConfig = parseResult.config4K

                // Pre-decode and cache 4K note & key assets with fallbacks
                val config = parseResult.config4K
                for (lane in 0..3) {
                    val defaultKeyName = if (lane == 0 || lane == 3) "mania-key1" else "mania-key2"
                    val defaultKeyPressedName = if (lane == 0 || lane == 3) "mania-key1d" else "mania-key2d"

                    keyIdleBitmaps[lane] = resolver.loadBitmap(config.keyImage.getOrNull(lane))
                        ?: resolver.loadBitmap(defaultKeyName)
                        ?: resolver.loadBitmap("mania-key${lane + 1}")
                        ?: resolver.loadBitmap("mania-key$lane")
                        ?: resolver.loadBitmap("KeyImage$lane")
                        ?: resolver.loadBitmap("mania-stage-hint")

                    keyPressedBitmaps[lane] = resolver.loadBitmap(config.keyImageD.getOrNull(lane))
                        ?: resolver.loadBitmap(defaultKeyPressedName)
                        ?: resolver.loadBitmap("mania-key${lane + 1}D")
                        ?: resolver.loadBitmap("mania-key${lane + 1}d")
                        ?: resolver.loadBitmap("KeyImage${lane}D")
                        ?: keyIdleBitmaps[lane]

                    noteHeadBitmaps[lane] = resolver.loadBitmap(config.noteImage.getOrNull(lane))
                        ?: resolver.loadBitmap("mania-note${lane + 1}")
                        ?: resolver.loadBitmap("mania-note$lane")
                        ?: resolver.loadBitmap("NoteImage$lane")

                    holdHeadBitmaps[lane] = resolver.loadBitmap(config.noteImageH.getOrNull(lane))
                        ?: resolver.loadBitmap("mania-note${lane + 1}H")
                        ?: resolver.loadBitmap("mania-note${lane + 1}h")
                        ?: noteHeadBitmaps[lane]

                    holdBodyBitmaps[lane] = resolver.loadBitmap(config.noteImageL.getOrNull(lane))
                        ?: resolver.loadBitmap("mania-note${lane + 1}L")
                        ?: resolver.loadBitmap("mania-note${lane + 1}l")

                    val rawTail = resolver.loadBitmap(config.noteImageT.getOrNull(lane))
                        ?: resolver.loadBitmap("mania-note${lane + 1}T")
                        ?: resolver.loadBitmap("mania-note${lane + 1}t")

                    val isFallbackToHead = (rawTail == null)
                    val baseTail = rawTail
                        ?: resolver.loadBitmap(config.noteImageH.getOrNull(lane))
                        ?: resolver.loadBitmap("mania-note${lane + 1}H")
                        ?: resolver.loadBitmap("mania-note${lane + 1}h")
                        ?: noteHeadBitmaps[lane]

                    val skinVersion = parseResult.metadata.versionFloat
                    val shouldFlipTail = (skinVersion >= 2.5f || isFallbackToHead)

                    holdTailBitmaps[lane] = if (baseTail != null && shouldFlipTail) {
                        flipBitmapVertically(baseTail)
                    } else {
                        baseTail
                    }
                }

                val skinVer = parseResult.metadata.version
                Log.d("LnDiag", "SkinVersion=$skinVer, UpsideDown=${config.upsideDown}, KeysUnderNotes=${config.keysUnderNotes}, TailAsset0=${config.noteImageT.getOrNull(0) ?: "FALLBACK_H"}")
                Log.d(TAG, "Key Bitmaps Loaded: K0=${keyIdleBitmaps[0]} K1=${keyIdleBitmaps[1]} K2=${keyIdleBitmaps[2]} K3=${keyIdleBitmaps[3]}")

                // Pre-decode and cache Judgment assets (supports mania-hitX or hitX)
                hit0Bitmap = resolver.loadBitmap(config.hit0) ?: resolver.loadBitmap("mania-hit0") ?: resolver.loadBitmap("hit0")
                hit50Bitmap = resolver.loadBitmap(config.hit50) ?: resolver.loadBitmap("mania-hit50") ?: resolver.loadBitmap("hit50")
                hit100Bitmap = resolver.loadBitmap(config.hit100) ?: resolver.loadBitmap("mania-hit100") ?: resolver.loadBitmap("hit100")
                hit200Bitmap = resolver.loadBitmap(config.hit200) ?: resolver.loadBitmap("mania-hit200") ?: resolver.loadBitmap("hit200")
                hit300Bitmap = resolver.loadBitmap(config.hit300) ?: resolver.loadBitmap("mania-hit300") ?: resolver.loadBitmap("hit300")
                hit300gBitmap = resolver.loadBitmap(config.hit300g) ?: resolver.loadBitmap("mania-hit300g") ?: resolver.loadBitmap("hit300g")
            } else {
                assetResolver = null
                activeConfig = null
            }
        } else {
            assetResolver = null
            activeConfig = null
        }
        refreshCustomStageBitmaps(context)
    }

    fun refreshCustomStageBitmaps(context: Context) {
        val settings = ManiaGameSettings(context).load()
        val resolver = assetResolver
        val config = activeConfig

        val leftResId = context.resources.getIdentifier("mania_stage_left", "drawable", context.packageName)
        val rightResId = context.resources.getIdentifier("mania_stage_right", "drawable", context.packageName)

        val customLeft = settings.customStageLeftPath?.let { File(it) }?.takeIf { it.exists() && it.isFile }
        stageLeftBitmap = customLeft?.let { loadFileBitmap(it, maxDimensionPx = 1080) }
            ?: resolver?.loadBitmap(config?.stageLeft, maxDimensionPx = 1080)
            ?: resolver?.loadBitmap("mania-stage-left", maxDimensionPx = 1080)
            ?: resolver?.loadBitmap("stage-left", maxDimensionPx = 1080)
            ?: loadResourceBitmap(context, leftResId)

        val customRight = settings.customStageRightPath?.let { File(it) }?.takeIf { it.exists() && it.isFile }
        stageRightBitmap = customRight?.let { loadFileBitmap(it, maxDimensionPx = 1080) }
            ?: resolver?.loadBitmap(config?.stageRight, maxDimensionPx = 1080)
            ?: resolver?.loadBitmap("mania-stage-right", maxDimensionPx = 1080)
            ?: resolver?.loadBitmap("stage-right", maxDimensionPx = 1080)
            ?: loadResourceBitmap(context, rightResId)
    }

    private fun loadFileBitmap(file: File, maxDimensionPx: Int = 1080): Bitmap? {
        return try {
            val boundsOpts = BitmapFactory.Options().apply {
                inJustDecodeBounds = true
            }
            BitmapFactory.decodeFile(file.absolutePath, boundsOpts)

            var sampleSize = 1
            var w = boundsOpts.outWidth
            var h = boundsOpts.outHeight
            while (w > maxDimensionPx || h > maxDimensionPx) {
                w /= 2
                h /= 2
                sampleSize *= 2
            }

            val decodeOpts = BitmapFactory.Options().apply {
                inSampleSize = sampleSize
                inPreferredConfig = Bitmap.Config.ARGB_8888
            }
            BitmapFactory.decodeFile(file.absolutePath, decodeOpts)
        } catch (e: Exception) {
            Log.e(TAG, "Error decoding file bitmap from ${file.absolutePath}", e)
            null
        }
    }

    /**
     * Pre-scales cached bitmaps to the target column pixel width once on layout calculation,
     * ensuring 0ms texture resampling overhead during rendering.
     */
    fun preScaleBitmapsForLaneWidth(laneWidthPx: Float) {
        val targetW = laneWidthPx.toInt().coerceAtLeast(10)
        if (targetW <= 0) return

        fun scaleArray(arr: Array<Bitmap?>) {
            for (i in arr.indices) {
                val src = arr[i] ?: continue
                if (src.isRecycled) continue
                if (src.width != targetW) {
                    val aspect = src.height.toFloat() / src.width.toFloat().coerceAtLeast(1f)
                    val targetH = (targetW * aspect).roundToInt().coerceAtLeast(1)
                    val scaled = Bitmap.createScaledBitmap(src, targetW, targetH, true)
                    if (scaled != src) {
                        src.recycle()
                        arr[i] = scaled
                    }
                }
            }
        }

        scaleArray(keyIdleBitmaps)
        scaleArray(keyPressedBitmaps)
        scaleArray(noteHeadBitmaps)
        scaleArray(holdHeadBitmaps)
        scaleArray(holdBodyBitmaps)
        scaleArray(holdTailBitmaps)
    }

    fun getKeyIdleBitmap(lane: Int): Bitmap? = keyIdleBitmaps.getOrNull(lane.coerceIn(0, 3))
    fun getKeyPressedBitmap(lane: Int): Bitmap? = keyPressedBitmaps.getOrNull(lane.coerceIn(0, 3))
    fun getNoteHeadBitmap(lane: Int): Bitmap? = noteHeadBitmaps.getOrNull(lane.coerceIn(0, 3))
    fun getHoldHeadBitmap(lane: Int): Bitmap? = holdHeadBitmaps.getOrNull(lane.coerceIn(0, 3)) ?: getNoteHeadBitmap(lane)
    fun getHoldBodyBitmap(lane: Int): Bitmap? = holdBodyBitmaps.getOrNull(lane.coerceIn(0, 3))
    fun getHoldTailBitmap(lane: Int): Bitmap? = holdTailBitmaps.getOrNull(lane.coerceIn(0, 3))

    private fun flipBitmapVertically(src: Bitmap): Bitmap {
        if (src.isRecycled) return src
        return try {
            val matrix = Matrix().apply { postScale(1f, -1f) }
            Bitmap.createBitmap(src, 0, 0, src.width, src.height, matrix, true)
        } catch (_: Exception) {
            src
        }
    }

    fun getApplauseFile(): File? {
        val resolver = assetResolver ?: return null
        return resolver.resolveAssetFile("applause.wav")
            ?: resolver.resolveAssetFile("applause.mp3")
            ?: resolver.resolveAssetFile("applause.ogg")
            ?: resolver.resolveAssetFile("applause")
    }

    fun getHitsoundFile(): File? {
        val resolver = assetResolver ?: return null
        return resolver.resolveAssetFile("normal-hitnormal.wav")
            ?: resolver.resolveAssetFile("normal-hitnormal.mp3")
            ?: resolver.resolveAssetFile("soft-hitnormal.wav")
            ?: resolver.resolveAssetFile("soft-hitnormal.mp3")
            ?: resolver.resolveAssetFile("drum-hitnormal.wav")
            ?: resolver.resolveAssetFile("hitsound.wav")
            ?: resolver.resolveAssetFile("hitnormal.wav")
            ?: resolver.resolveAssetFile("hitsound")
    }

    fun getJudgmentBitmap(judgment: ManiaJudgment): Bitmap? {
        return when (judgment) {
            ManiaJudgment.MAX -> hit300gBitmap ?: hit300Bitmap
            ManiaJudgment.PERFECT_300 -> hit300Bitmap
            ManiaJudgment.GREAT_200 -> hit200Bitmap
            ManiaJudgment.GOOD_100 -> hit100Bitmap
            ManiaJudgment.MEH_50 -> hit50Bitmap
            ManiaJudgment.MISS -> hit0Bitmap
        }
    }

    private fun recycleBitmaps() {
        fun releaseArray(arr: Array<Bitmap?>) {
            for (i in arr.indices) {
                arr[i]?.recycle()
                arr[i] = null
            }
        }
        releaseArray(keyIdleBitmaps)
        releaseArray(keyPressedBitmaps)
        releaseArray(noteHeadBitmaps)
        releaseArray(holdHeadBitmaps)
        releaseArray(holdBodyBitmaps)
        releaseArray(holdTailBitmaps)

        stageLeftBitmap?.recycle(); stageLeftBitmap = null
        stageRightBitmap?.recycle(); stageRightBitmap = null

        hit0Bitmap?.recycle(); hit0Bitmap = null
        hit50Bitmap?.recycle(); hit50Bitmap = null
        hit100Bitmap?.recycle(); hit100Bitmap = null
        hit200Bitmap?.recycle(); hit200Bitmap = null
        hit300Bitmap?.recycle(); hit300Bitmap = null
        hit300gBitmap?.recycle(); hit300gBitmap = null
    }

    fun getStageLeftBitmap(context: Context? = null): Bitmap? {
        if ((stageLeftBitmap == null || stageLeftBitmap?.isRecycled == true) && context != null) {
            refreshCustomStageBitmaps(context)
        }
        return stageLeftBitmap
    }

    fun getStageRightBitmap(context: Context? = null): Bitmap? {
        if ((stageRightBitmap == null || stageRightBitmap?.isRecycled == true) && context != null) {
            refreshCustomStageBitmaps(context)
        }
        return stageRightBitmap
    }

    private fun loadResourceBitmap(context: Context, resId: Int): Bitmap? {
        return try {
            val opts = BitmapFactory.Options().apply {
                inPreferredConfig = Bitmap.Config.ARGB_8888
            }
            BitmapFactory.decodeResource(context.resources, resId, opts)
        } catch (e: Exception) {
            Log.e(TAG, "Error decoding resource bitmap $resId", e)
            null
        }
    }
}
