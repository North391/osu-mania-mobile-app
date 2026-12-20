package com.example.mania4k

import android.content.Context
import android.media.AudioAttributes
import android.media.MediaPlayer
import android.util.Log
import com.example.mania4k.skin.Mania4KSkinManager

object ResultAudioPlayer {
    private const val TAG = "ResultAudioPlayer"
    private var currentPlayer: MediaPlayer? = null
    var hasPlayedResultSound: Boolean = false

    fun playResultClearSound(context: Context) {
        if (hasPlayedResultSound) {
            Log.d(TAG, "Result sound already played for this run, skipping.")
            return
        }

        release()
        hasPlayedResultSound = true

        try {
            val customApplauseFile = Mania4KSkinManager.getApplauseFile()
            val mp = MediaPlayer().apply {
                setAudioAttributes(
                    AudioAttributes.Builder()
                        .setUsage(AudioAttributes.USAGE_GAME)
                        .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
                        .build()
                )
                if (customApplauseFile != null && customApplauseFile.exists() && customApplauseFile.isFile) {
                    setDataSource(customApplauseFile.absolutePath)
                } else {
                    val afd = context.resources.openRawResourceFd(R.raw.applause)
                    if (afd != null) {
                        setDataSource(afd.fileDescriptor, afd.startOffset, afd.length)
                        afd.close()
                    } else {
                        return
                    }
                }
                setVolume(0.95f, 0.95f)
                setOnCompletionListener { player ->
                    player.release()
                    if (currentPlayer === player) {
                        currentPlayer = null
                    }
                }
                setOnErrorListener { player, _, _ ->
                    player.release()
                    if (currentPlayer === player) {
                        currentPlayer = null
                    }
                    true
                }
                prepareAsync()
                setOnPreparedListener { player ->
                    try {
                        player.start()
                    } catch (e: Exception) {
                        Log.e(TAG, "Error starting result clear player", e)
                    }
                }
            }
            currentPlayer = mp
        } catch (e: Exception) {
            Log.e(TAG, "Failed to initialize ResultAudioPlayer", e)
            release()
        }
    }

    fun resetFlag() {
        hasPlayedResultSound = false
    }

    fun release() {
        currentPlayer?.runCatching {
            if (isPlaying) stop()
            release()
        }
        currentPlayer = null
    }
}
