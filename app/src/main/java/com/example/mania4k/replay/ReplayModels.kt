package com.example.mania4k.replay

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.util.UUID

enum class ReplayAction {
    DOWN,
    UP
}

data class ReplayEvent(
    val timeMs: Long,
    val lane: Int,
    val action: ReplayAction
)

data class ReplayData(
    val replayId: String,
    val chartId: String,
    val osuFilePath: String,
    val recordedAtMs: Long,
    val events: List<ReplayEvent>
)

class ReplayStorage(private val context: Context) {

    private val replayDir: File
        get() = File(context.filesDir, "replays").apply {
            if (!exists()) mkdirs()
        }

    fun saveReplay(
        chartId: String,
        osuFilePath: String,
        events: List<ReplayEvent>
    ): String {
        val id = UUID.randomUUID().toString()
        val file = File(replayDir, "$id.rply")

        val jsonEvents = JSONArray()
        for (ev in events) {
            jsonEvents.put(
                JSONObject().apply {
                    put("t", ev.timeMs)
                    put("l", ev.lane)
                    put("a", ev.action.name)
                }
            )
        }

        val root = JSONObject().apply {
            put("id", id)
            put("chartId", chartId)
            put("osuFilePath", osuFilePath)
            put("recordedAtMs", System.currentTimeMillis())
            put("events", jsonEvents)
        }

        file.writeText(root.toString(), Charsets.UTF_8)
        return file.absolutePath
    }

    fun loadReplay(replayFilePath: String?): ReplayData? {
        if (replayFilePath.isNullOrBlank()) return null
        val file = File(replayFilePath)
        if (!file.exists() || !file.isFile) return null

        return try {
            val root = JSONObject(file.readText(Charsets.UTF_8))
            val eventsArray = root.optJSONArray("events") ?: JSONArray()
            val parsedEvents = ArrayList<ReplayEvent>(eventsArray.length())

            for (i in 0 until eventsArray.length()) {
                val obj = eventsArray.optJSONObject(i) ?: continue
                val actionStr = obj.optString("a", ReplayAction.DOWN.name)
                val action = runCatching { ReplayAction.valueOf(actionStr) }
                    .getOrDefault(ReplayAction.DOWN)
                parsedEvents.add(
                    ReplayEvent(
                        timeMs = obj.optLong("t", 0L),
                        lane = obj.optInt("l", 0).coerceIn(0, 3),
                        action = action
                    )
                )
            }

            ReplayData(
                replayId = root.optString("id", ""),
                chartId = root.optString("chartId", ""),
                osuFilePath = root.optString("osuFilePath", ""),
                recordedAtMs = root.optLong("recordedAtMs", 0L),
                events = parsedEvents.sortedBy { it.timeMs }
            )
        } catch (_: Exception) {
            null
        }
    }
}