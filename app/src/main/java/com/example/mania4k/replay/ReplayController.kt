package com.example.mania4k.replay

import android.content.Context

class ReplayController(
    private val context: Context,
    private val chartId: String,
    private val osuFilePath: String,
    private val isReplayMode: Boolean,
    loadedEvents: List<ReplayEvent> = emptyList()
) {
    private val storage = ReplayStorage(context)
    private val recordedEvents = ArrayList<ReplayEvent>(512)
    private val playbackEvents: List<ReplayEvent> = loadedEvents.sortedBy { it.timeMs }
    private var playbackIndex = 0

    val hasReplayMode: Boolean
        get() = isReplayMode

    fun recordLanePress(songTimeMs: Long, lane: Int) {
        if (isReplayMode) return
        recordedEvents.add(
            ReplayEvent(
                timeMs = songTimeMs.coerceAtLeast(0L),
                lane = lane.coerceIn(0, 3),
                action = ReplayAction.DOWN
            )
        )
    }

    fun recordLaneRelease(songTimeMs: Long, lane: Int) {
        if (isReplayMode) return
        recordedEvents.add(
            ReplayEvent(
                timeMs = songTimeMs.coerceAtLeast(0L),
                lane = lane.coerceIn(0, 3),
                action = ReplayAction.UP
            )
        )
    }

    /**
     * Advances through playback events whose timestamp has been reached on the song clock,
     * invoking lane press/release handlers passing the exact recorded event timestamp.
     */
    fun dispatchDueEvents(
        currentSongTimeMs: Long,
        onLaneDown: (lane: Int, eventTimeMs: Long) -> Unit,
        onLaneUp: (lane: Int, eventTimeMs: Long) -> Unit
    ) {
        if (!isReplayMode) return

        while (playbackIndex < playbackEvents.size &&
            playbackEvents[playbackIndex].timeMs <= currentSongTimeMs
        ) {
            val ev = playbackEvents[playbackIndex]
            when (ev.action) {
                ReplayAction.DOWN -> onLaneDown(ev.lane, ev.timeMs)
                ReplayAction.UP -> onLaneUp(ev.lane, ev.timeMs)
            }
            playbackIndex++
        }
    }

    /**
     * Persists recorded inputs to a `.rply` file on completion.
     * Returns null in replay mode or if no events were recorded.
     */
    fun saveRecordedReplay(): String? {
        if (isReplayMode || recordedEvents.isEmpty()) return null
        return storage.saveReplay(
            chartId = chartId,
            osuFilePath = osuFilePath,
            events = recordedEvents
        )
    }

    fun resetPlayback() {
        playbackIndex = 0
    }
}