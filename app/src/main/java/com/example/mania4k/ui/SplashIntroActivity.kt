package com.example.mania4k.ui

import android.content.Intent
import android.content.pm.ActivityInfo
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Color
import android.media.MediaPlayer
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.View
import android.view.animation.AccelerateInterpolator
import android.view.animation.OvershootInterpolator
import android.widget.TextView
import androidx.activity.enableEdgeToEdge
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.lifecycle.lifecycleScope
import com.example.mania4k.BeatmapLibraryScanner
import com.example.mania4k.GamePreloadCache
import com.example.mania4k.R
import com.example.mania4k.beatmap.BeatmapSetGroup
import com.example.mania4k.SongSelectActivity
import com.example.mania4k.data.settings.ManiaGameSettings
import com.example.mania4k.skin.Mania4KSkinManager
import com.example.mania4k.ui.widget.NeonSpinnerView
import com.example.mania4k.ui.widget.ShearedPillView
import com.example.mania4k.ui.widget.SplashBackdropView
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class SplashIntroActivity : AppCompatActivity() {

    private val handler = Handler(Looper.getMainLooper())
    private var mediaPlayer: MediaPlayer? = null
    private var isNavigating: Boolean = false

    private lateinit var splashBackdrop: SplashBackdropView
    private lateinit var neonSpinner: NeonSpinnerView
    private lateinit var tvStatus: TextView
    private lateinit var brandContainer: View

    override fun onCreate(savedInstanceState: Bundle?) {
        requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        hideSystemBars()
        setContentView(R.layout.activity_splash_intro)

        splashBackdrop = findViewById(R.id.splashBackdrop)
        neonSpinner = findViewById(R.id.neonSpinner)
        tvStatus = findViewById(R.id.tvLoadingStatus)
        brandContainer = findViewById(R.id.brandContainer)

        val pillLogo = findViewById<ShearedPillView>(R.id.pillLogoFrame)
        pillLogo.fillColor = Color.parseColor("#0B101E")
        pillLogo.strokeColor = Color.parseColor("#2CE6FF")
        pillLogo.strokeWidthPx = 2f
        pillLogo.enablePlayAccentBorder(true)

        startIntroAudioAndAnimations()
        startAsyncLoadingPipeline()
    }

    private fun hideSystemBars() {
        val controller = WindowCompat.getInsetsController(window, window.decorView)
        controller.systemBarsBehavior =
            WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        controller.hide(WindowInsetsCompat.Type.systemBars())
    }

    private fun startIntroAudioAndAnimations() {
        brandContainer.alpha = 0f
        brandContainer.translationY = 20f
        brandContainer.scaleX = 0.92f
        brandContainer.scaleY = 0.92f
        brandContainer.animate()
            .alpha(1f)
            .translationY(0f)
            .scaleX(1f)
            .scaleY(1f)
            .setDuration(550L)
            .setInterpolator(OvershootInterpolator(1.08f))
            .start()
    }

    private fun startAsyncLoadingPipeline() {
        lifecycleScope.launch(Dispatchers.IO) {
            withContext(Dispatchers.Main) {
                tvStatus.text = "Initializing audio & skin engine..."
            }
            ManiaGameSettings(this@SplashIntroActivity).load()
            Mania4KSkinManager.refreshCustomStageBitmaps(this@SplashIntroActivity)
            delay(150L)

            withContext(Dispatchers.Main) {
                tvStatus.text = "Scanning 4K beatmap library..."
            }
            val scannedCharts = BeatmapLibraryScanner.scanSaved4KCharts(this@SplashIntroActivity, forceRefresh = true)
            GamePreloadCache.cachedCharts = scannedCharts
            delay(150L)

            withContext(Dispatchers.Main) {
                tvStatus.text = "Sorting & grouping beatmap library..."
            }
            val grouped = BeatmapSetGroup.groupCharts(scannedCharts)
            GamePreloadCache.cachedBeatmapGroups = grouped
            delay(150L)

            withContext(Dispatchers.Main) {
                tvStatus.text = "Buffering audio & artwork..."
            }

            if (scannedCharts.isNotEmpty()) {
                val initialChart = scannedCharts.filter { it.backgroundFile != null && it.backgroundFile.exists() }.randomOrNull()
                    ?: scannedCharts.random()
                val initialGroup = grouped.firstOrNull { g -> g.charts.any { it.id == initialChart.id } }

                GamePreloadCache.activeChart = initialChart
                GamePreloadCache.activeGroup = initialGroup
                BeatmapLibraryScanner.activeTrackChartId = initialChart.id

                val bgFile = initialChart.backgroundFile
                if (bgFile != null && bgFile.exists()) {
                    try {
                        val displayMetrics = resources.displayMetrics
                        val reqW = maxOf(displayMetrics.widthPixels, 1920)
                        val reqH = maxOf(displayMetrics.heightPixels, 1080)

                        val opts = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                        BitmapFactory.decodeFile(bgFile.absolutePath, opts)
                        var sampleSize = 1
                        if (opts.outWidth > reqW * 2 || opts.outHeight > reqH * 2) {
                            var w = opts.outWidth / 2
                            var h = opts.outHeight / 2
                            while (w >= reqW && h >= reqH) {
                                w /= 2
                                h /= 2
                                sampleSize *= 2
                            }
                        }
                        val decodeOpts = BitmapFactory.Options().apply {
                            inSampleSize = sampleSize
                            inPreferredConfig = Bitmap.Config.ARGB_8888
                        }
                        val bmp = BitmapFactory.decodeFile(bgFile.absolutePath, decodeOpts)
                        GamePreloadCache.preloadedActiveWallpaper = bmp
                        if (bmp != null) {
                            GamePreloadCache.wallpaperLruCache.put(bgFile.absolutePath, bmp)
                        }
                    } catch (_: Exception) {}

                    try {
                        val opts = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                        BitmapFactory.decodeFile(bgFile.absolutePath, opts)
                        var sampleSize = 1
                        while (opts.outWidth / sampleSize >= 256 && opts.outHeight / sampleSize >= 256) {
                            sampleSize *= 2
                        }
                        val decodeOpts = BitmapFactory.Options().apply { inSampleSize = sampleSize }
                        GamePreloadCache.preloadedActiveCover = BitmapFactory.decodeFile(bgFile.absolutePath, decodeOpts)
                    } catch (_: Exception) {}
                }
            }

            GamePreloadCache.isPreloaded = true
            val count = scannedCharts.size

            withContext(Dispatchers.Main) {
                tvStatus.text = if (count > 0) "Loaded $count beatmaps!" else "Ready!"
            }
            delay(200L)

            withContext(Dispatchers.Main) {
                performSmoothExitAndNavigate()
            }
        }
    }

    private fun performSmoothExitAndNavigate() {
        if (isNavigating) return
        isNavigating = true

        val density = resources.displayMetrics.density
        tvStatus.animate()
            .alpha(0f)
            .translationY(10f * density)
            .setDuration(140L)
            .start()

        neonSpinner.animate()
            .alpha(0f)
            .setDuration(140L)
            .withEndAction {
                navigateToMainMenu()
            }
            .start()
    }

    private fun navigateToMainMenu() {
        releaseAudio()
        splashBackdrop.stopAnimation()
        neonSpinner.stopAnimation()

        val intent = Intent(this, MainMenuActivity::class.java).apply {
            putExtra("EXTRA_FROM_SPLASH", true)
            addFlags(Intent.FLAG_ACTIVITY_NO_ANIMATION)
        }
        startActivity(intent)

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            overrideActivityTransition(OVERRIDE_TRANSITION_OPEN, 0, 0)
            overrideActivityTransition(OVERRIDE_TRANSITION_CLOSE, 0, 0)
        } else {
            @Suppress("DEPRECATION")
            overridePendingTransition(0, 0)
        }
        finish()
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            @Suppress("DEPRECATION")
            overridePendingTransition(0, 0)
        }
    }

    private fun releaseAudio() {
        try {
            mediaPlayer?.let { mp ->
                if (mp.isPlaying) {
                    mp.stop()
                }
                mp.release()
            }
        } catch (_: Exception) {
            // Failsafe
        } finally {
            mediaPlayer = null
        }
    }

    override fun onDestroy() {
        brandContainer.animate().cancel()
        splashBackdrop.stopAnimation()
        neonSpinner.stopAnimation()
        releaseAudio()
        super.onDestroy()
    }
}
