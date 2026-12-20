package com.example.mania4k

import android.animation.ValueAnimator
import android.content.Context
import android.media.AudioAttributes
import android.media.MediaPlayer
import android.media.SoundPool
import android.net.Uri
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.DefaultRenderersFactory
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.audio.AudioSink
import androidx.media3.exoplayer.audio.DefaultAudioSink
import androidx.media3.exoplayer.audio.TeeAudioProcessor
import com.example.mania4k.audio.ExoFftAudioBufferSink
import com.example.mania4k.data.settings.ManiaGameSettings
import com.example.mania4k.ui.widget.CyanAudioEqualizerView
import java.io.File
import kotlin.math.abs

@OptIn(UnstableApi::class)
class RhythmAudioController(private val context: Context) {

    val exoFftSink = ExoFftAudioBufferSink()
    private var exoPlayer: ExoPlayer? = null
    private var mediaPlayer: MediaPlayer? = null

    private var isPrepared: Boolean = false
    private var pendingStart: Boolean = false
    private var pendingLeadInMs: Long = 0L
    private var pendingCompletion: (() -> Unit)? = null
    private var onPreparedCallback: (() -> Unit)? = null
    private var fadeAnimator: ValueAnimator? = null
    private var currentAudioPath: String? = null

    private val leadInHandler = Handler(Looper.getMainLooper())
    private var leadInRunnable: Runnable? = null

    var songDurationMs: Long = 0L
        private set

    var playbackSpeed: Float = 1.0f

    val previewPositionMs: Long
        get() = try {
            exoPlayer?.currentPosition?.coerceAtLeast(0L) ?: 0L
        } catch (_: Exception) {
            0L
        }

    val previewDurationMs: Long
        get() = try {
            val dur = exoPlayer?.duration ?: 0L
            if (dur > 0L && dur != C.TIME_UNSET) dur else 0L
        } catch (_: Exception) {
            0L
        }

    val isPreviewPlaying: Boolean
        get() = (exoPlayer?.isPlaying == true)

    fun seekPreviewMusic(positionMs: Long) {
        val player = exoPlayer ?: return
        try {
            val dur = previewDurationMs
            val targetMs = if (dur > 0L) positionMs.coerceIn(0L, dur) else positionMs.coerceAtLeast(0L)
            player.seekTo(targetMs)
        } catch (e: Exception) {
            e.printStackTrace()
        }
    }

    val currentAudioSessionId: Int
        get() = try {
            mediaPlayer?.audioSessionId ?: 0
        } catch (_: Exception) {
            0
        }

    // Monotonic interpolation & smoothing state for smooth note scrolling
    private var lastReportedSongPosMs: Long = 0L
    private var lastReportedElapsedMs: Long = 0L
    @Volatile
    private var smoothedSongTimeMs: Double = 0.0
    private var lastFrameElapsedMs: Long = 0L
    private var lastSyncNanos: Long = 0L
    private var lastPollElapsedMs: Long = 0L
    private var isMusicPlaying: Boolean = false
    private var audioStarted: Boolean = false

    fun getInterpolatedSongTimeMs(frameTimeNanos: Long = 0L): Long {
        val mp = mediaPlayer ?: return 0L
        if (!isMusicPlaying) return lastReportedSongPosMs
        val now = SystemClock.elapsedRealtime()
        val elapsed = (now - lastReportedElapsedMs).coerceAtLeast(0)
        return (lastReportedSongPosMs + (elapsed * playbackSpeed)).toLong()
    }

    // Low-latency SoundPool for tap/hold hitsounds
    private val soundPool: SoundPool
    private var hitSoundId: Int = 0
    private var hitSoundLoaded: Boolean = false

    init {
        val attrs = AudioAttributes.Builder()
            .setUsage(AudioAttributes.USAGE_GAME)
            .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
            .build()

        soundPool = SoundPool.Builder()
            .setMaxStreams(8)
            .setAudioAttributes(attrs)
            .build()
    }

    private var musicVolumeFraction: Float = 1.0f
    private var hitsoundVolumeFraction: Float = 1.0f

    fun applyVolumesFromSettings(context: Context) {
        val prefs = ManiaGameSettings(context).load()
        musicVolumeFraction = (prefs.musicVolumePercent / 100f).coerceIn(0f, 1f)
        hitsoundVolumeFraction = (prefs.hitsoundVolumePercent / 100f).coerceIn(0f, 1f)

        exoPlayer?.let { player ->
            try {
                player.volume = musicVolumeFraction
            } catch (_: Exception) {}
        }
        mediaPlayer?.let { mp ->
            try {
                if (mp.isPlaying) {
                    mp.setVolume(musicVolumeFraction, musicVolumeFraction)
                }
            } catch (_: Exception) {}
        }
    }

    fun loadCustomHitsound(hitsoundFile: File?) {
        if (hitsoundFile != null && hitsoundFile.exists()) {
            try {
                hitSoundLoaded = false
                hitSoundId = soundPool.load(hitsoundFile.absolutePath, 1)
                soundPool.setOnLoadCompleteListener { _, sampleId, status ->
                    if (status == 0 && sampleId == hitSoundId) {
                        hitSoundLoaded = true
                    }
                }
                return
            } catch (e: Exception) {
                e.printStackTrace()
            }
        }
        hitSoundLoaded = true
    }

    fun loadDefaultHitsoundRes(resId: Int) {
        try {
            hitSoundLoaded = false
            hitSoundId = soundPool.load(context, resId, 1)
            soundPool.setOnLoadCompleteListener { _, sampleId, status ->
                if (status == 0 && sampleId == hitSoundId) {
                    hitSoundLoaded = true
                }
            }
        } catch (e: Exception) {
            e.printStackTrace()
        }
    }

    fun playHitsound(lane: Int = 0, volume: Float = 1.0f) {
        if (hitSoundId != 0) {
            try {
                val effectiveVol = volume * hitsoundVolumeFraction
                soundPool.play(hitSoundId, effectiveVol, effectiveVol, 1, 0, 1.0f)
            } catch (e: Exception) {
                e.printStackTrace()
            }
        }
    }

    companion object {
        @Volatile
        private var activePlayer: MediaPlayer? = null

        fun stopGlobalMusic() {
            val player = activePlayer
            activePlayer = null
            if (player != null) {
                try {
                    if (player.isPlaying) {
                        player.stop()
                    }
                    player.release()
                } catch (_: Exception) {}
            }
        }
    }

    /**
     * Plays a preview music track via Media3 ExoPlayer wired with TeeAudioProcessor PCM FFT buffer sink,
     * driving CyanAudioEqualizerView with zero microphone permissions required.
     */
    fun playPreviewMusic(
        audioFile: File,
        crossfadeDurationMs: Long = 1000L,
        previewStartMs: Long = 30000L,
        equalizerView: CyanAudioEqualizerView? = null
    ) {
        if (!audioFile.exists()) return

        exoFftSink.setEqualizerView(equalizerView)
        equalizerView?.setAudioPlaying(true)

        if (currentAudioPath == audioFile.absolutePath && isMusicPlaying && exoPlayer != null) {
            equalizerView?.setAudioPlaying(true)
            return
        }

        stopGlobalMusic()
        fadeAnimator?.cancel()
        releaseMusic()
        currentAudioPath = audioFile.absolutePath

        try {
            val teeProcessor = TeeAudioProcessor(exoFftSink)
            val renderersFactory = object : DefaultRenderersFactory(context) {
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

            val player = ExoPlayer.Builder(context, renderersFactory).build().apply {
                val mediaItem = MediaItem.fromUri(Uri.fromFile(audioFile))
                setMediaItem(mediaItem)
                repeatMode = Player.REPEAT_MODE_ONE
                volume = 0f
                prepare()
                if (previewStartMs > 0L) {
                    seekTo(previewStartMs)
                }
                playWhenReady = true
                addListener(object : Player.Listener {
                    override fun onIsPlayingChanged(isPlaying: Boolean) {
                        isMusicPlaying = isPlaying
                        if (!isPlaying) {
                            equalizerView?.setAudioPlaying(false)
                        }
                    }
                })
            }

            exoPlayer = player
            isMusicPlaying = true

            fadeAnimator = ValueAnimator.ofFloat(0f, 1f).apply {
                duration = crossfadeDurationMs
                addUpdateListener { anim ->
                    val vol = (anim.animatedValue as Float) * musicVolumeFraction
                    try {
                        player.volume = vol
                    } catch (_: Exception) {}
                }
                start()
            }
        } catch (e: Exception) {
            e.printStackTrace()
            isMusicPlaying = false
        }
    }

    fun prepareMusic(audioFile: File, onReady: (() -> Unit)? = null) {
        stopGlobalMusic()
        fadeAnimator?.cancel()
        releaseMusic()
        isPrepared = false
        pendingStart = false
        pendingLeadInMs = 0L
        onPreparedCallback = onReady
        currentAudioPath = audioFile.absolutePath

        try {
            val mp = MediaPlayer().apply {
                setAudioAttributes(
                    AudioAttributes.Builder()
                        .setUsage(AudioAttributes.USAGE_GAME)
                        .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
                        .build()
                )
                setDataSource(audioFile.absolutePath)
                setVolume(musicVolumeFraction, musicVolumeFraction)
                setOnPreparedListener {
                    isPrepared = true
                    try {
                        seekTo(0)
                    } catch (_: Exception) {}
                    songDurationMs = try {
                        duration.coerceAtLeast(0).toLong()
                    } catch (_: IllegalStateException) {
                        0L
                    }
                    onPreparedCallback?.invoke()
                    onPreparedCallback = null
                    if (pendingStart) {
                        startPreparedMusic(leadInMs = pendingLeadInMs, onCompletion = pendingCompletion)
                    }
                }
                setOnCompletionListener {
                    isMusicPlaying = false
                    pendingCompletion?.invoke()
                }
                setOnErrorListener { _, _, _ ->
                    isMusicPlaying = false
                    true
                }
                prepareAsync()
            }
            mediaPlayer = mp
            activePlayer = mp
        } catch (e: Exception) {
            e.printStackTrace()
            isPrepared = false
        }
    }

    fun startPreparedMusic(leadInMs: Long = 1800L, onCompletion: (() -> Unit)? = null) {
        val mp = mediaPlayer
        if (mp == null || !isPrepared) {
            pendingStart = true
            pendingLeadInMs = leadInMs
            pendingCompletion = onCompletion
            return
        }

        this.pendingCompletion = onCompletion
        mp.setOnCompletionListener {
            isMusicPlaying = false
            onCompletion?.invoke()
        }

        try {
            if (playbackSpeed != 1.0f && Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
                mp.playbackParams = mp.playbackParams.setSpeed(playbackSpeed)
            }
        } catch (e: Exception) {
            e.printStackTrace()
        }

        leadInRunnable?.let { leadInHandler.removeCallbacks(it) }

        val actualLeadIn = leadInMs.coerceAtLeast(0L)
        val now = SystemClock.elapsedRealtime()
        lastReportedSongPosMs = -actualLeadIn
        lastReportedElapsedMs = now
        lastFrameElapsedMs = now
        lastPollElapsedMs = now
        lastSyncNanos = 0L
        smoothedSongTimeMs = (-actualLeadIn).toDouble()
        audioStarted = false
        isMusicPlaying = true

        if (actualLeadIn > 0L) {
            val runnable = Runnable {
                try {
                    val startNow = SystemClock.elapsedRealtime()
                    mp.seekTo(0)
                    mp.start()
                    lastReportedSongPosMs = mp.currentPosition.coerceAtLeast(0).toLong()
                    lastReportedElapsedMs = startNow
                    lastFrameElapsedMs = startNow
                    audioStarted = true
                } catch (e: Exception) {
                    e.printStackTrace()
                }
            }
            leadInRunnable = runnable
            leadInHandler.postDelayed(runnable, actualLeadIn)
        } else {
            audioStarted = true
            try {
                mp.start()
            } catch (e: Exception) {
                e.printStackTrace()
            }
        }
    }

    fun startMusic(
        audioFile: File,
        startPositionMs: Long = 0L,
        leadInMs: Long = 1800L,
        onCompletion: (() -> Unit)? = null
    ) {
        stopGlobalMusic()
        fadeAnimator?.cancel()
        releaseMusic()
        currentAudioPath = audioFile.absolutePath

        leadInRunnable?.let { leadInHandler.removeCallbacks(it) }

        val seekMs = startPositionMs.coerceAtLeast(0L).toInt()
        val actualLeadIn = leadInMs.coerceAtLeast(0L)

        try {
            val mp = MediaPlayer().apply {
                setAudioAttributes(
                    AudioAttributes.Builder()
                        .setUsage(AudioAttributes.USAGE_GAME)
                        .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
                        .build()
                )
                setDataSource(audioFile.absolutePath)
                setVolume(musicVolumeFraction, musicVolumeFraction)
                setOnCompletionListener {
                    if (isMusicPlaying) {
                        isMusicPlaying = false
                        onCompletion?.invoke()
                    }
                }
                setOnErrorListener { _, _, _ ->
                    isMusicPlaying = false
                    true
                }
                prepare()
                if (seekMs > 0) {
                    try {
                        seekTo(seekMs)
                    } catch (_: Exception) {}
                }
            }

            val now = SystemClock.elapsedRealtime()
            mediaPlayer = mp
            activePlayer = mp
            songDurationMs = try {
                mp.duration.coerceAtLeast(0).toLong()
            } catch (_: IllegalStateException) {
                0L
            }

            try {
                if (playbackSpeed != 1.0f && Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
                    mp.playbackParams = mp.playbackParams.setSpeed(playbackSpeed)
                }
            } catch (e: Exception) {
                e.printStackTrace()
            }

            lastReportedSongPosMs = seekMs.toLong() - actualLeadIn
            lastReportedElapsedMs = now
            lastFrameElapsedMs = now
            lastPollElapsedMs = now
            lastSyncNanos = 0L
            smoothedSongTimeMs = (seekMs - actualLeadIn).toDouble()
            audioStarted = false
            isMusicPlaying = true

            if (actualLeadIn > 0L) {
                val runnable = Runnable {
                    try {
                        val startNow = SystemClock.elapsedRealtime()
                        mp.start()
                        lastReportedSongPosMs = mp.currentPosition.coerceAtLeast(0).toLong()
                        lastReportedElapsedMs = startNow
                        lastFrameElapsedMs = startNow
                        audioStarted = true
                    } catch (e: Exception) {
                        e.printStackTrace()
                    }
                }
                leadInRunnable = runnable
                leadInHandler.postDelayed(runnable, actualLeadIn)
            } else {
                audioStarted = true
                try {
                    mp.start()
                } catch (e: Exception) {
                    e.printStackTrace()
                }
            }
        } catch (e: Exception) {
            e.printStackTrace()
            isMusicPlaying = false
        }
    }

    fun pauseMusic() {
        try {
            exoPlayer?.pause()
        } catch (_: Exception) {}
        val mp = mediaPlayer ?: return
        if (mp.isPlaying) {
            val now = SystemClock.elapsedRealtime()
            lastReportedSongPosMs = mp.currentPosition.coerceAtLeast(0).toLong()
            lastReportedElapsedMs = now
            lastFrameElapsedMs = now
            smoothedSongTimeMs = lastReportedSongPosMs.toDouble()
            mp.pause()
            isMusicPlaying = false
        }
    }

    fun resumeMusic() {
        try {
            exoPlayer?.play()
        } catch (_: Exception) {}
        val mp = mediaPlayer ?: return
        if (isMusicPlaying) return
        try {
            val now = SystemClock.elapsedRealtime()
            mp.start()
            lastReportedSongPosMs = mp.currentPosition.coerceAtLeast(0).toLong()
            lastReportedElapsedMs = now
            lastFrameElapsedMs = now
            smoothedSongTimeMs = lastReportedSongPosMs.toDouble()
            isMusicPlaying = true
        } catch (_: IllegalStateException) {
        }
    }

    fun releaseMusic() {
        leadInRunnable?.let { leadInHandler.removeCallbacks(it) }
        leadInRunnable = null
        fadeAnimator?.cancel()
        fadeAnimator = null
        isMusicPlaying = false
        isPrepared = false
        pendingStart = false
        pendingLeadInMs = 0L
        pendingCompletion = null
        onPreparedCallback = null
        songDurationMs = 0L
        audioStarted = false
        currentAudioPath = null
        smoothedSongTimeMs = 0.0
        lastSyncNanos = 0L
        lastFrameElapsedMs = 0L
        lastPollElapsedMs = 0L

        try {
            exoPlayer?.run {
                stop()
                release()
            }
        } catch (_: Exception) {}
        exoPlayer = null

        val mp = mediaPlayer
        if (activePlayer === mp) {
            activePlayer = null
        }
        mediaPlayer?.run {
            try {
                if (isPlaying) stop()
            } catch (_: IllegalStateException) {
            }
            release()
        }
        mediaPlayer = null
        lastReportedSongPosMs = 0L
    }

    fun releaseAll() {
        releaseMusic()
        soundPool.release()
    }
}
