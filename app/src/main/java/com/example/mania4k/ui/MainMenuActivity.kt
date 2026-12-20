package com.example.mania4k.ui

import android.animation.Animator
import android.animation.AnimatorListenerAdapter
import android.animation.ValueAnimator
import android.content.Context
import android.content.Intent
import android.content.pm.ActivityInfo
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Color
import android.graphics.drawable.BitmapDrawable
import android.media.MediaPlayer
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.MotionEvent
import android.view.View
import android.view.ViewAnimationUtils
import android.view.WindowManager
import android.view.animation.DecelerateInterpolator
import android.view.animation.PathInterpolator
import com.example.mania4k.ActiveBeatmapState
import android.widget.ImageView
import android.widget.TextView
import android.widget.Toast
import androidx.activity.OnBackPressedCallback
import androidx.activity.enableEdgeToEdge
import androidx.annotation.OptIn
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.interpolator.view.animation.FastOutSlowInInterpolator
import androidx.lifecycle.lifecycleScope
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.RawResourceDataSource
import androidx.media3.exoplayer.DefaultRenderersFactory
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.audio.AudioSink
import androidx.media3.exoplayer.audio.DefaultAudioSink
import androidx.media3.exoplayer.audio.TeeAudioProcessor
import com.example.mania4k.BeatmapLibraryScanner
import com.example.mania4k.GamePreloadCache
import com.example.mania4k.Mania4KChart
import com.example.mania4k.R
import com.example.mania4k.SongSelectActivity
import com.example.mania4k.audio.ExoFftAudioBufferSink
import com.example.mania4k.data.settings.ManiaGameSettings
import com.example.mania4k.data.stats.ManiaUserStatsRepository
import com.example.mania4k.data.stats.PlayerLevelCalculator
import com.example.mania4k.ui.widget.OsuDroidRibbonView
import com.example.mania4k.ui.widget.OsuMenuCircleView
import com.example.mania4k.ui.widget.ShearedPillView
import com.example.mania4k.ui.widget.ShockwaveRingView
import com.example.mania4k.ui.widget.SongChangeFlashView
import com.example.mania4k.ui.widget.SplashBackdropView
import com.example.mania4k.ui.widget.TouchFxOverlayView
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

object WelcomeToOsuPlayer {
    private var currentPlayer: MediaPlayer? = null
    val isPlaying: Boolean
        get() = currentPlayer?.isPlaying == true

    fun play(context: Context, onComplete: (() -> Unit)? = null) {
        release()
        try {
            currentPlayer = MediaPlayer.create(context.applicationContext, R.raw.welcome_to_osu)?.apply {
                setVolume(0.90f, 0.90f)
                setOnCompletionListener { mp ->
                    mp.release()
                    if (currentPlayer === mp) currentPlayer = null
                    onComplete?.invoke()
                }
                setOnErrorListener { mp, _, _ ->
                    mp.release()
                    if (currentPlayer === mp) currentPlayer = null
                    onComplete?.invoke()
                    true
                }
                start()
            }
        } catch (_: Exception) {
            release()
            onComplete?.invoke()
        }
    }

    fun release() {
        currentPlayer?.runCatching {
            if (isPlaying) stop()
            release()
        }
        currentPlayer = null
    }
}

@OptIn(UnstableApi::class)
class MainMenuActivity : AppCompatActivity() {

    private val handler = Handler(Looper.getMainLooper())
    private var exoPlayer: ExoPlayer? = null
    private var exitAudioPlayer: MediaPlayer? = null
    private val exoFftSink = ExoFftAudioBufferSink()

    private lateinit var menuBackdrop: SplashBackdropView
    private lateinit var songChangeFlash: SongChangeFlashView
    private lateinit var ivMenuBeatmapBg: ImageView
    private lateinit var osuCircleView: OsuMenuCircleView
    private lateinit var menuDrawerContainer: View
    private lateinit var menuRoot: View

    private lateinit var tvMenuSongTitle: TextView
    private var touchFxOverlayView: TouchFxOverlayView? = null

    private var isMenuOpen = false
    private var isNavigating = false
    private var menuAnimator: ValueAnimator? = null

    private var currentChart: Mania4KChart? = null
    private var loadedCharts: List<Mania4KChart> = emptyList()
    private val musicHistoryList = mutableListOf<Mania4KChart>()
    private var musicHistoryIndex = -1
    private var isWelcomeSoundActive = false

    override fun dispatchTouchEvent(ev: MotionEvent): Boolean {
        touchFxOverlayView?.handleTouchEvent(ev)
        return super.dispatchTouchEvent(ev)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        isWelcomeSoundActive = intent.getBooleanExtra("EXTRA_FROM_SPLASH", false)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            overrideActivityTransition(OVERRIDE_TRANSITION_OPEN, 0, 0)
        } else {
            @Suppress("DEPRECATION")
            overridePendingTransition(0, 0)
        }
        requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        hideSystemBars()
        setContentView(R.layout.activity_main_menu)

        menuRoot = findViewById(R.id.menuRoot)
        menuBackdrop = findViewById(R.id.menuBackdrop)
        songChangeFlash = findViewById(R.id.songChangeFlash)
        ivMenuBeatmapBg = findViewById(R.id.ivMenuBeatmapBg)
        osuCircleView = findViewById(R.id.osuCircleView)
        menuDrawerContainer = findViewById(R.id.menuDrawerContainer)

        tvMenuSongTitle = findViewById(R.id.tvMenuSongTitle)
        tvMenuSongTitle.isSelected = true // Enable marquee horizontal scrolling

        touchFxOverlayView = findViewById(R.id.touchFxOverlayView)

        setupMenuTabPillStyles()
        setupInteractions()
        setupMusicControls()
        bindProfileInfo()
        loadBeatmapLibraryCache()

        menuRoot.post {
            checkAndRunSplashRevealAnimation()
        }

        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() {
                if (isMenuOpen) {
                    toggleMenuState(false)
                } else {
                    performExitAppSequence()
                }
            }
        })

        // Connect zero-permission real-time audio FFT buffer sink directly to 360° radial visualizer
        exoFftSink.onFftCalculated = { fftBars, bassEnergy ->
            osuCircleView.updateAudioEnergy64(fftBars, bassEnergy)
        }
    }

    private fun checkAndRunSplashRevealAnimation() {
        val fromSplash = intent.getBooleanExtra("EXTRA_FROM_SPLASH", false)
        val splashRevealOverlay = findViewById<View>(R.id.splashRevealOverlay)
        val contentRevealContainer = findViewById<View>(R.id.contentRevealContainer)
        val shockwaveRingView = findViewById<ShockwaveRingView>(R.id.shockwaveRingView)

        val profileCard = findViewById<View>(R.id.btnMenuProfile)
        val musicCtrl = findViewById<View>(R.id.cardMenuMusicController)
        val versionText = findViewById<View>(R.id.tvMenuVersion)
        val downloader = findViewById<View>(R.id.btnDirectDownloader)

        if (!fromSplash) {
            splashRevealOverlay?.visibility = View.GONE
            splashRevealOverlay?.isClickable = false
            shockwaveRingView?.visibility = View.GONE
            contentRevealContainer?.alpha = 1f

            ivMenuBeatmapBg.scaleX = 1.0f
            ivMenuBeatmapBg.scaleY = 1.0f

            osuCircleView.scaleX = 1.0f
            osuCircleView.scaleY = 1.0f
            osuCircleView.alpha = 1f
            osuCircleView.translationX = 0f
            osuCircleView.translationY = 0f

            profileCard?.alpha = 1f
            profileCard?.translationX = 0f

            musicCtrl?.alpha = 1f
            musicCtrl?.translationY = 0f

            versionText?.alpha = 1f
            versionText?.translationX = 0f

            downloader?.alpha = 1f
            downloader?.translationX = 0f
            return
        }

        // Play "Welcome to osu!" sound when entering Main Menu from Splash,
        // and delay beatmap preview music by 2.0 seconds (2000ms)!
        WelcomeToOsuPlayer.play(this)
        handler.postDelayed({
            isWelcomeSoundActive = false
            if (!isFinishing && !isDestroyed) {
                exoPlayer?.playWhenReady = true
            }
        }, 2000L)

        // Clear extra so it only runs once on initial startup from Splash
        intent.removeExtra("EXTRA_FROM_SPLASH")

        val density = resources.displayMetrics.density
        val outQuint = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.LOLLIPOP) {
            PathInterpolator(0.22f, 1f, 0.36f, 1f)
        } else {
            DecelerateInterpolator(2.5f)
        }

        splashRevealOverlay?.visibility = View.VISIBLE
        splashRevealOverlay?.alpha = 1f
        splashRevealOverlay?.isClickable = true

        // 1. Frame 1 states: wallpaper scale = 1.06f, osuLogo.alpha = 1f, scale = 1.15f; HUDs off-edge at 0f alpha
        ivMenuBeatmapBg.scaleX = 1.06f
        ivMenuBeatmapBg.scaleY = 1.06f

        osuCircleView.scaleX = 1.15f
        osuCircleView.scaleY = 1.15f
        osuCircleView.alpha = 1f
        osuCircleView.translationX = 0f
        osuCircleView.translationY = 0f

        profileCard?.alpha = 0f
        profileCard?.translationX = -24f * density

        musicCtrl?.alpha = 0f
        musicCtrl?.translationY = -20f * density

        versionText?.alpha = 0f
        versionText?.translationX = -20f * density

        downloader?.alpha = 0f
        downloader?.translationX = 24f * density

        // 2. Wallpaper Depth Zoom-Settle (scaleX/scaleY 1.06f -> 1.0f over 750ms with outQuint)
        ivMenuBeatmapBg.animate()
            .scaleX(1.0f)
            .scaleY(1.0f)
            .setDuration(750L)
            .setInterpolator(outQuint)
            .withLayer()
            .start()

        val cxFloat = (osuCircleView.x + osuCircleView.width / 2f)
        val cyFloat = (osuCircleView.y + osuCircleView.height / 2f)
        val cxInt = cxFloat.toInt()
        val cyInt = cyFloat.toInt()
        val startRadius = (osuCircleView.width * 0.45f)
        val endRadius = Math.hypot(menuRoot.width.toDouble(), menuRoot.height.toDouble()).toFloat()

        // 3. Expanding Shockwave Ring View (0ms -> 700ms)
        if (shockwaveRingView != null && cxInt > 0 && cyInt > 0) {
            val maxShockwaveRadius = endRadius * 0.85f
            shockwaveRingView.visibility = View.VISIBLE
            ValueAnimator.ofFloat(0f, 1f).apply {
                duration = 6700L
                interpolator = outQuint
                addUpdateListener { a ->
                    val frac = a.animatedValue as Float
                    val r = startRadius + (maxShockwaveRadius - startRadius) * frac
                    val alphaNorm = (1f - frac * frac).coerceIn(0f, 1f)
                    shockwaveRingView.setShockwaveState(cxFloat, cyFloat, r, alphaNorm)
                }
                addListener(object : AnimatorListenerAdapter() {
                    override fun onAnimationEnd(animation: Animator) {
                        shockwaveRingView.visibility = View.GONE
                    }
                })
                start()
            }
        }

        // 4. [0ms -> 700ms] Circular Reveal Curtain (startRadius -> endRadius) over 700ms
        if (contentRevealContainer != null) {
            contentRevealContainer.alpha = 1f

            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.LOLLIPOP && contentRevealContainer.isAttachedToWindow && cxInt > 0 && cyInt > 0) {
                try {
                    val anim = ViewAnimationUtils.createCircularReveal(contentRevealContainer, cxInt, cyInt, startRadius, endRadius)
                    anim.duration = 6700L
                    anim.interpolator = outQuint
                    anim.start()
                } catch (_: Exception) {}
            }
        }

        // Fade out dark-navy #070A12 splashRevealOverlay (450ms)
        splashRevealOverlay?.animate()
            ?.alpha(0f)
            ?.setDuration(4450L)
            ?.setInterpolator(outQuint)
            ?.withLayer()
            ?.withEndAction {
                splashRevealOverlay.visibility = View.GONE
                splashRevealOverlay.isClickable = false
            }
            ?.start()

        // 5. [0ms -> 480ms] osu! Logo Lock-In (1.15f -> 1.0f)
        osuCircleView.animate()
            .scaleX(1.0f)
            .scaleY(1.0f)
            .setDuration(480L)
            .setInterpolator(outQuint)
            .withLayer()
            .start()

        // 6. Staggered Corner HUD Settle (each corner lands on its own beat, 320ms duration, outQuint)
        profileCard?.animate()?.translationX(0f)?.alpha(1f)?.setStartDelay(260L)?.setDuration(320L)?.setInterpolator(outQuint)?.withLayer()?.start()
        musicCtrl?.animate()?.translationY(0f)?.alpha(1f)?.setStartDelay(330L)?.setDuration(320L)?.setInterpolator(outQuint)?.withLayer()?.start()
        versionText?.animate()?.translationX(0f)?.alpha(1f)?.setStartDelay(400L)?.setDuration(320L)?.setInterpolator(outQuint)?.withLayer()?.start()
        downloader?.animate()?.translationX(0f)?.alpha(1f)?.setStartDelay(460L)?.setDuration(320L)?.setInterpolator(outQuint)?.withLayer()?.start()
    }

    private fun hideSystemBars() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            window.attributes.layoutInDisplayCutoutMode =
                WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
        }
        val controller = WindowCompat.getInsetsController(window, window.decorView)
        controller.systemBarsBehavior =
            WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        controller.hide(WindowInsetsCompat.Type.systemBars())
    }

    private fun setupMenuTabPillStyles() {
        val pillPlay = findViewById<OsuDroidRibbonView>(R.id.btnMenuPlay)
        val pillEdit = findViewById<OsuDroidRibbonView>(R.id.btnMenuEdit)
        val pillExit = findViewById<OsuDroidRibbonView>(R.id.btnMenuExit)

        val density = resources.displayMetrics.density

        // Row 1 (Play): Vibrant neon-pink-to-navy translucent gradient with crisp white/pink border
        pillPlay.setGradientColors(Color.parseColor("#D9FF4D94"), Color.parseColor("#E61A1026"))
        pillPlay.strokeColor = Color.parseColor("#FF4D94")
        pillPlay.strokeWidthPx = 1.5f * density
        pillPlay.shearXFactor = 0.25f // ~14° forward slant angle

        // Row 2 (Edit): Electric cyan-to-navy translucent gradient with #2CE6FF border
        pillEdit.setGradientColors(Color.parseColor("#CC1B4B66"), Color.parseColor("#E60F1629"))
        pillEdit.strokeColor = Color.parseColor("#2CE6FF")
        pillEdit.strokeWidthPx = 1.5f * density
        pillEdit.shearXFactor = 0.25f

        // Row 3 (Exit): Deep rose-crimson-to-navy translucent gradient with #FF4D94 border
        pillExit.setGradientColors(Color.parseColor("#CC591834"), Color.parseColor("#E6140D1A"))
        pillExit.strokeColor = Color.parseColor("#FF4D94")
        pillExit.strokeWidthPx = 1.5f * density
        pillExit.shearXFactor = 0.25f
    }

    private fun setupInteractions() {
        osuCircleView.setOnClickListener {
            toggleMenuState(!isMenuOpen)
        }

        menuRoot.setOnClickListener {
            if (isMenuOpen) {
                toggleMenuState(false)
            }
        }

        findViewById<View>(R.id.btnMenuProfile)?.setOnClickListener {
            launchSongSelection()
        }

        findViewById<View>(R.id.btnDirectDownloader)?.setOnClickListener {
            try {
                exoPlayer?.pause()
                val dialog = BeatmapDownloaderDialogFragment()
                dialog.onDismissListener = {
                    try {
                        exoPlayer?.play()
                    } catch (_: Exception) {}
                    loadBeatmapLibraryCache()
                }
                dialog.show(supportFragmentManager, BeatmapDownloaderDialogFragment.TAG)
            } catch (e: Exception) {
                e.printStackTrace()
            }
        }

        findViewById<View>(R.id.btnMenuPlay).setOnClickListener {
            launchSongSelection()
        }

        findViewById<View>(R.id.btnMenuEdit).setOnClickListener {
            try {
                exoPlayer?.pause()
                val dialog = EditorEntryDialogFragment()
                dialog.show(supportFragmentManager, EditorEntryDialogFragment.TAG)
            } catch (e: Exception) {
                e.printStackTrace()
            }
        }

        findViewById<View>(R.id.btnMenuExit).setOnClickListener {
            performExitAppSequence()
        }
    }

    private fun setupMusicControls() {
        findViewById<View>(R.id.btnMenuPrev).setOnClickListener {
            playPreviousBeatmapTrack()
        }

        findViewById<View>(R.id.btnMenuPlayTrack).setOnClickListener {
            exoPlayer?.play()
        }

        findViewById<View>(R.id.btnMenuPauseTrack).setOnClickListener {
            exoPlayer?.pause()
        }

        findViewById<View>(R.id.btnMenuStopTrack).setOnClickListener {
            exoPlayer?.pause()
            exoPlayer?.seekTo(0L)
        }

        findViewById<View>(R.id.btnMenuNext).setOnClickListener {
            playNextBeatmapTrack()
        }
    }

    private fun loadBeatmapLibraryCache() {
        if (GamePreloadCache.isPreloaded && GamePreloadCache.cachedCharts.isNotEmpty()) {
            val scanned = GamePreloadCache.cachedCharts
            loadedCharts = scanned
            val activeId = BeatmapLibraryScanner.activeTrackChartId ?: GamePreloadCache.activeChart?.id
            val chartToPlay = scanned.firstOrNull { it.id == activeId }
                ?: GamePreloadCache.activeChart ?: scanned.first()

            currentChart = chartToPlay
            BeatmapLibraryScanner.activeTrackChartId = chartToPlay.id
            GamePreloadCache.activeChart = chartToPlay

            if (musicHistoryList.isEmpty() || musicHistoryList.lastOrNull()?.id != chartToPlay.id) {
                musicHistoryList.add(chartToPlay)
                musicHistoryIndex = musicHistoryList.size - 1
            }

            val bgFile = chartToPlay.backgroundFile
            val cachedBmp = if (bgFile != null) GamePreloadCache.wallpaperLruCache.get(bgFile.absolutePath) else null

            if (cachedBmp != null && !cachedBmp.isRecycled) {
                ivMenuBeatmapBg.setImageBitmap(cachedBmp)
                ivMenuBeatmapBg.alpha = 1.0f
                GamePreloadCache.preloadedActiveWallpaper = cachedBmp
            } else {
                updateBeatmapBackground(bgFile)
            }

            tvMenuSongTitle.text = "${chartToPlay.artist} - ${chartToPlay.title}"
            tvMenuSongTitle.isSelected = true
            playChartTrack(chartToPlay)
            return
        }

        lifecycleScope.launch(Dispatchers.IO) {
            val scanned = BeatmapLibraryScanner.getLoadedCharts()
                ?: BeatmapLibraryScanner.scanSaved4KCharts(this@MainMenuActivity)
            withContext(Dispatchers.Main) {
                loadedCharts = scanned
                if (scanned.isNotEmpty()) {
                    val activeId = BeatmapLibraryScanner.activeTrackChartId
                    val matched = if (!activeId.isNullOrBlank()) {
                        scanned.firstOrNull { it.id == activeId }
                    } else null

                    val chartToPlay = matched ?: (scanned.filter { it.backgroundFile != null && it.backgroundFile.exists() }.randomOrNull() ?: scanned.random())

                    currentChart = chartToPlay
                    BeatmapLibraryScanner.activeTrackChartId = chartToPlay.id
                    GamePreloadCache.activeChart = chartToPlay

                    if (musicHistoryList.isEmpty() || musicHistoryList.lastOrNull()?.id != chartToPlay.id) {
                        musicHistoryList.add(chartToPlay)
                        musicHistoryIndex = musicHistoryList.size - 1
                    }

                    updateBeatmapBackground(chartToPlay.backgroundFile)
                    tvMenuSongTitle.text = "${chartToPlay.artist} - ${chartToPlay.title}"
                    tvMenuSongTitle.isSelected = true

                    playChartTrack(chartToPlay)
                } else {
                    if (exoPlayer == null) {
                        startBackgroundMenuMusic()
                    }
                }
            }
        }
    }

    private fun playChartTrack(chart: Mania4KChart) {
        val audioFile = chart.audioFile ?: return
        if (!audioFile.exists()) return
        try {
            val rawUri = Uri.fromFile(audioFile)
            if (exoPlayer == null) {
                val teeProcessor = TeeAudioProcessor(exoFftSink)
                val renderersFactory = object : DefaultRenderersFactory(this) {
                    override fun buildAudioSink(
                        context: Context,
                        enableFloatOutput: Boolean,
                        enableAudioTrackPlaybackParams: Boolean
                    ): AudioSink {
                        return DefaultAudioSink.Builder(context)
                            .setAudioProcessors(arrayOf(teeProcessor))
                            .build()
                    }
                }
                val player = ExoPlayer.Builder(this, renderersFactory).build()
                player.addListener(object : Player.Listener {
                    override fun onPlaybackStateChanged(state: Int) {
                        if (state == Player.STATE_ENDED) {
                            playNextBeatmapTrack()
                        }
                    }
                })
                exoPlayer = player
            }
            val player = exoPlayer ?: return
            player.stop()
            player.setMediaItem(MediaItem.fromUri(rawUri))
            player.repeatMode = Player.REPEAT_MODE_OFF // Auto-advance to next song on completion!
            val settings = ManiaGameSettings(this).load()
            player.volume = (settings.musicVolumePercent / 100f).coerceIn(0f, 1f)
            player.prepare()
            player.playWhenReady = !isWelcomeSoundActive && !WelcomeToOsuPlayer.isPlaying
        } catch (e: Exception) {
            e.printStackTrace()
        }
    }

    private fun playNextBeatmapTrack() {
        val chartsWithAudio = loadedCharts.filter { it.audioFile != null && it.audioFile.exists() }
        if (chartsWithAudio.isEmpty()) {
            startBackgroundMenuMusic()
            return
        }

        val nextChart: Mania4KChart
        if (musicHistoryIndex in 0 until musicHistoryList.size - 1) {
            musicHistoryIndex++
            nextChart = musicHistoryList[musicHistoryIndex]
        } else {
            val available = if (chartsWithAudio.size > 1 && currentChart != null) {
                chartsWithAudio.filter { it.id != currentChart?.id }
            } else {
                chartsWithAudio
            }
            nextChart = available.random()
            musicHistoryList.add(nextChart)
            musicHistoryIndex = musicHistoryList.size - 1
        }

        switchMainTrack(nextChart)
    }

    private fun playPreviousBeatmapTrack() {
        val player = exoPlayer
        if (player != null && player.currentPosition > 3000L) {
            player.seekTo(0L)
            return
        }

        if (musicHistoryIndex > 0 && musicHistoryIndex - 1 < musicHistoryList.size) {
            musicHistoryIndex--
            val prevChart = musicHistoryList[musicHistoryIndex]
            switchMainTrack(prevChart)
        } else {
            exoPlayer?.seekTo(0L)
        }
    }

    private fun switchMainTrack(chart: Mania4KChart) {
        currentChart = chart
        BeatmapLibraryScanner.activeTrackChartId = chart.id
        GamePreloadCache.activeChart = chart

        songChangeFlash.triggerFlash {
            updateBeatmapBackground(chart.backgroundFile)
        }

        tvMenuSongTitle.text = "${chart.artist} - ${chart.title}"
        tvMenuSongTitle.isSelected = true
        playChartTrack(chart)
    }

    private fun updateBeatmapBackground(bgFile: File?) {
        lifecycleScope.launch(Dispatchers.IO) {
            val bmp = if (bgFile != null && bgFile.exists()) {
                try {
                    val displayMetrics = resources.displayMetrics
                    val reqW = maxOf(displayMetrics.widthPixels, 1920)
                    val reqH = maxOf(displayMetrics.heightPixels, 1080)

                    val opts = BitmapFactory.Options().apply {
                        inJustDecodeBounds = true
                    }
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
                    BitmapFactory.decodeFile(bgFile.absolutePath, decodeOpts)
                } catch (_: Exception) {
                    null
                }
            } else null

            withContext(Dispatchers.Main) {
                if (bmp != null) {
                    ivMenuBeatmapBg.setImageBitmap(bmp)
                    ivMenuBeatmapBg.alpha = 1.0f
                    GamePreloadCache.preloadedActiveWallpaper = bmp
                    if (bgFile != null) {
                        GamePreloadCache.wallpaperLruCache.put(bgFile.absolutePath, bmp)
                    }
                } else {
                    ivMenuBeatmapBg.setImageDrawable(null)
                    GamePreloadCache.preloadedActiveWallpaper = null
                }
            }
        }
    }

    private fun bindProfileInfo() {
        lifecycleScope.launch(Dispatchers.IO) {
            val statsRepo = ManiaUserStatsRepository(this@MainMenuActivity)
            val stats = statsRepo.loadStats()
            val levelProgress = PlayerLevelCalculator.calculateLevel(stats.totalScore)

            withContext(Dispatchers.Main) {
                findViewById<TextView>(R.id.tvMenuUsername)?.text = stats.username
                findViewById<TextView>(R.id.tvMenuLevel)?.text = "LV. ${levelProgress.level}"

                val ivAvatar = findViewById<ImageView>(R.id.ivMenuAvatar)
                val path = stats.avatarPath
                if (!path.isNullOrBlank() && File(path).exists()) {
                    val bmp = BitmapFactory.decodeFile(path)
                    if (bmp != null && ivAvatar != null) {
                        ivAvatar.setImageBitmap(bmp)
                        return@withContext
                    }
                }
                ivAvatar?.setImageResource(R.mipmap.ic_launcher)
            }
        }
    }

    private fun toggleMenuState(open: Boolean) {
        if (isNavigating) return
        isMenuOpen = open

        menuAnimator?.cancel()
        osuCircleView.setIsMenuOpen(open)

        val density = resources.displayMetrics.density
        val screenW = resources.displayMetrics.widthPixels.toFloat()

        // 1. Target center X of open circle = ~29% of screen width (translationX = 29% - 50% = -21% of screen width)
        val targetCircleCenterX = screenW * 0.29f
        val currentCircleCenterX = screenW / 2f
        val targetCircleTransX = if (open) (targetCircleCenterX - currentCircleCenterX) else 0f
        val startCircleTransX = osuCircleView.translationX

        val btnPlay = findViewById<View>(R.id.btnMenuPlay)
        val btnEdit = findViewById<View>(R.id.btnMenuEdit)
        val btnExit = findViewById<View>(R.id.btnMenuExit)

        val tuckedTransX = -180f * density
        val targetRowTransX = if (open) 0f else tuckedTransX
        val targetRowAlpha = if (open) 1f else 0f

        if (open) {
            menuDrawerContainer.visibility = View.VISIBLE
            menuDrawerContainer.alpha = 1f
        }

        // Animate osu! logo circle translation at full crisp size (keep "osu!" text intact, scale = 1.0f)
        val anim = ValueAnimator.ofFloat(0f, 1f).apply {
            duration = 280L
            interpolator = FastOutSlowInInterpolator()
            addUpdateListener { a ->
                val frac = a.animatedValue as Float
                osuCircleView.translationX = startCircleTransX + (targetCircleTransX - startCircleTransX) * frac
                osuCircleView.scaleX = 1.0f
                osuCircleView.scaleY = 1.0f
                osuCircleView.setMorphProgress(0f) // Keep "osu!" logo wordmark visible
            }
        }
        menuAnimator = anim
        anim.start()

        // Staggered 25ms unroll animation per slanted ribbon row emerging from behind circle center
        val rows = listOf(btnPlay, btnEdit, btnExit)
        rows.forEachIndexed { index, row ->
            row.animate().cancel()
            val startDelayMs = if (open) (index * 25L) else 0L
            val animDurationMs = if (open) 280L else 220L

            if (open && row.alpha < 0.05f) {
                row.translationX = tuckedTransX
            }

            row.animate()
                .translationX(targetRowTransX)
                .alpha(targetRowAlpha)
                .setStartDelay(startDelayMs)
                .setDuration(animDurationMs)
                .setInterpolator(FastOutSlowInInterpolator())
                .start()
        }

        if (!open) {
            handler.postDelayed({
                if (!isMenuOpen) {
                    menuDrawerContainer.visibility = View.GONE
                }
            }, 280L)
        }
    }

    private fun startBackgroundMenuMusic() {
        try {
            val teeProcessor = TeeAudioProcessor(exoFftSink)
            val renderersFactory = object : DefaultRenderersFactory(this) {
                override fun buildAudioSink(
                    context: Context,
                    enableFloatOutput: Boolean,
                    enableAudioTrackPlaybackParams: Boolean
                ): AudioSink {
                    return DefaultAudioSink.Builder(context)
                        .setAudioProcessors(arrayOf(teeProcessor))
                        .build()
                }
            }

            val resId = runCatching {
                resources.getIdentifier("main_menu", "raw", packageName).takeIf { it != 0 }
                    ?: R.raw.welcome_to_osu
            }.getOrDefault(R.raw.welcome_to_osu)

            val rawUri = Uri.parse("android.resource://$packageName/$resId")

            val player = ExoPlayer.Builder(this, renderersFactory).build().apply {
                setMediaItem(MediaItem.fromUri(rawUri))
                repeatMode = Player.REPEAT_MODE_ONE
                val settings = ManiaGameSettings(this@MainMenuActivity).load()
                volume = (settings.musicVolumePercent / 100f).coerceIn(0f, 1f)
                prepare()
                playWhenReady = true
                addListener(object : Player.Listener {
                    override fun onPlaybackStateChanged(state: Int) {
                        if (state == Player.STATE_ENDED) {
                            playNextBeatmapTrack()
                        }
                    }
                })
            }
            exoPlayer = player
        } catch (e: Exception) {
            e.printStackTrace()
        }
    }

    private fun launchSongSelection() {
        if (isNavigating) return
        isNavigating = true

        val density = resources.displayMetrics.density
        val outQuint = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.LOLLIPOP) {
            PathInterpolator(0.22f, 1f, 0.36f, 1f)
        } else {
            DecelerateInterpolator(2.5f)
        }

        val btnPlay = findViewById<View>(R.id.btnMenuPlay)
        val btnEdit = findViewById<View>(R.id.btnMenuEdit)
        val pillExit = findViewById<View>(R.id.btnMenuExit)

        btnPlay?.isClickable = false
        btnEdit?.isClickable = false
        pillExit?.isClickable = false
        osuCircleView.isClickable = false

        // Cache active beatmap & wallpaper synchronously into in-memory singleton
        currentChart?.let { chart ->
            ActiveBeatmapState.activeChart = chart
            BeatmapLibraryScanner.activeTrackChartId = chart.id
        }
        (ivMenuBeatmapBg.drawable as? BitmapDrawable)?.bitmap?.let { bmp ->
            ActiveBeatmapState.cachedBackgroundBmp = bmp
        }

        // 1. Play Ribbon Tactile Pulse & Drift (0ms-220ms)
        btnPlay?.animate()
            ?.scaleX(1.04f)
            ?.scaleY(1.04f)
            ?.translationX(18f * density)
            ?.setDuration(220L)
            ?.setInterpolator(outQuint)
            ?.withLayer()
            ?.start()

        // 2. Edit & Exit Tuck (-32dp, alpha 1f -> 0.2f, 0ms-220ms)
        btnEdit?.animate()
            ?.translationX(-32f * density)
            ?.alpha(0.2f)
            ?.setDuration(220L)
            ?.setInterpolator(outQuint)
            ?.withLayer()
            ?.start()

        pillExit?.animate()
            ?.translationX(-32f * density)
            ?.alpha(0.2f)
            ?.setDuration(220L)
            ?.setInterpolator(outQuint)
            ?.withLayer()
            ?.start()

        // 3. Launch SongSelectActivity at 180ms
        handler.postDelayed({
            val chart = currentChart
            val intent = Intent(this, SongSelectActivity::class.java).apply {
                putExtra("EXTRA_FROM_MAIN_MENU", true)
                chart?.id?.let { putExtra("EXTRA_TARGET_CHART_ID", it) }
                chart?.backgroundFile?.absolutePath?.let { putExtra("EXTRA_BG_PATH", it) }
                chart?.title?.let { putExtra("EXTRA_TITLE", it) }
                chart?.artist?.let { putExtra("EXTRA_ARTIST", it) }
                chart?.creator?.let { putExtra("EXTRA_CREATOR", it) }
                chart?.version?.let { putExtra("EXTRA_VERSION", it) }
                chart?.lengthMs?.let { putExtra("EXTRA_LENGTH_MS", it) }
            }
            intent.addFlags(Intent.FLAG_ACTIVITY_NO_ANIMATION)
            startActivity(intent)

            if (Build.VERSION.SDK_INT >= 34) {
                overrideActivityTransition(OVERRIDE_TRANSITION_OPEN, 0, 0)
                overrideActivityTransition(OVERRIDE_TRANSITION_CLOSE, 0, 0)
            } else {
                @Suppress("DEPRECATION")
                overridePendingTransition(0, 0)
            }
        }, 110L)
    }

    private fun performExitAppSequence() {
        if (isNavigating) return
        isNavigating = true

        stopMusic()

        try {
            val player = MediaPlayer.create(this, R.raw.see_you_next_time)
            exitAudioPlayer = player
            player?.start()
        } catch (_: Exception) {}

        menuRoot.animate()
            .alpha(0f)
            .setDuration(850L)
            .withEndAction {
                try {
                    exitAudioPlayer?.release()
                } catch (_: Exception) {}
                exitAudioPlayer = null
                finishAffinity()
            }
            .start()
    }

    private fun stopMusic() {
        try {
            exoPlayer?.run {
                stop()
                release()
            }
        } catch (_: Exception) {}
        exoPlayer = null
    }

    override fun onPause() {
        super.onPause()
        try {
            exoPlayer?.pause()
        } catch (_: Exception) {}
    }

    override fun onResume() {
        super.onResume()
        isNavigating = false
        menuRoot.alpha = 1f
        hideSystemBars()
        bindProfileInfo()

        val density = resources.displayMetrics.density
        val screenW = resources.displayMetrics.widthPixels.toFloat()
        val targetCircleTransX = if (isMenuOpen) (screenW * 0.29f - screenW * 0.50f) else 0f

        // Re-enable clickability & restore Play/Edit/Exit + osu! logo to exact expanded positions on return
        osuCircleView.isClickable = true
        osuCircleView.translationX = targetCircleTransX
        osuCircleView.translationY = 0f
        osuCircleView.scaleX = 1f
        osuCircleView.scaleY = 1f
        osuCircleView.alpha = 1f

        val btnPlay = findViewById<View>(R.id.btnMenuPlay)
        val btnEdit = findViewById<View>(R.id.btnMenuEdit)
        val btnExit = findViewById<View>(R.id.btnMenuExit)

        btnPlay?.isClickable = true
        btnEdit?.isClickable = true
        btnExit?.isClickable = true

        val tuckedTransX = -180f * density
        btnPlay?.translationX = if (isMenuOpen) 0f else tuckedTransX
        btnPlay?.scaleX = 1f
        btnPlay?.scaleY = 1f
        btnPlay?.alpha = if (isMenuOpen) 1f else 0f

        btnEdit?.translationX = if (isMenuOpen) 0f else tuckedTransX
        btnEdit?.alpha = if (isMenuOpen) 1f else 0f

        btnExit?.translationX = if (isMenuOpen) 0f else tuckedTransX
        btnExit?.alpha = if (isMenuOpen) 1f else 0f

        findViewById<View>(R.id.btnMenuProfile)?.run { translationX = 0f; alpha = 1f }
        findViewById<View>(R.id.cardMenuMusicController)?.run { translationY = 0f; alpha = 1f }
        findViewById<View>(R.id.tvMenuVersion)?.run { translationX = 0f; alpha = 1f }
        findViewById<View>(R.id.btnDirectDownloader)?.run { translationX = 0f; alpha = 1f }

        loadBeatmapLibraryCache()
    }

    override fun onDestroy() {
        slideAnimatorCancel()
        stopMusic()
        try {
            exitAudioPlayer?.release()
        } catch (_: Exception) {}
        exitAudioPlayer = null
        menuBackdrop.stopAnimation()
        songChangeFlash.stopAnimation()
        super.onDestroy()
    }

    private fun slideAnimatorCancel() {
        menuAnimator?.cancel()
    }
}