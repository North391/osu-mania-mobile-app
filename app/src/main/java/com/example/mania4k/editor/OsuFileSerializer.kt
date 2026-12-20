package com.example.mania4k.editor

import com.example.mania4k.ManiaNote
import java.io.File
import java.io.FileOutputStream
import java.io.OutputStreamWriter
import java.nio.charset.StandardCharsets

object OsuFileSerializer {

    fun laneToOsuX(lane: Int): Int {
        return when (lane.coerceIn(0, 3)) {
            0 -> 64
            1 -> 192
            2 -> 320
            3 -> 448
            else -> 64
        }
    }

    fun serializeOsuFile(
        osuFile: File,
        audioFilename: String,
        bgFilename: String?,
        title: String,
        artist: String,
        creator: String,
        version: String,
        bpm: Double,
        offsetMs: Long,
        overallDifficulty: Float,
        hpDrainRate: Float,
        notes: List<ManiaNote>
    ): Boolean {
        return try {
            val sortedNotes = notes.sortedBy { it.startTimeMs }
            val beatLengthMs = if (bpm > 0) 60000.0 / bpm else 500.0

            OutputStreamWriter(FileOutputStream(osuFile), StandardCharsets.UTF_8).use { writer ->
                writer.write("osu file format v14\n\n")

                writer.write("[General]\n")
                writer.write("AudioFilename: $audioFilename\n")
                writer.write("AudioLeadIn: 0\n")
                writer.write("Mode: 3\n")
                writer.write("LetterboxInBreaks: 0\n")
                writer.write("SpecialStyle: 0\n")
                writer.write("WidescreenStoryboard: 1\n\n")

                writer.write("[Editor]\n")
                writer.write("DistanceSpacing: 1\n")
                writer.write("BeatDivisor: 4\n")
                writer.write("GridSize: 4\n")
                writer.write("TimelineZoom: 1\n\n")

                writer.write("[Metadata]\n")
                writer.write("Title:$title\n")
                writer.write("TitleUnicode:$title\n")
                writer.write("Artist:$artist\n")
                writer.write("ArtistUnicode:$artist\n")
                writer.write("Creator:$creator\n")
                writer.write("Version:$version\n")
                writer.write("Source:\n")
                writer.write("Tags:\n")
                writer.write("BeatmapID:0\n")
                writer.write("BeatmapSetID:-1\n\n")

                writer.write("[Difficulty]\n")
                writer.write("HPDrainRate:$hpDrainRate\n")
                writer.write("CircleSize:4\n")
                writer.write("OverallDifficulty:$overallDifficulty\n")
                writer.write("ApproachRate:5\n")
                writer.write("SliderMultiplier:1.4\n")
                writer.write("SliderTickRate:1\n\n")

                writer.write("[Events]\n")
                writer.write("//Background and Video events\n")
                if (!bgFilename.isNullOrBlank()) {
                    writer.write("0,0,\"$bgFilename\",0,0\n")
                }
                writer.write("//Break Tracks\n")
                writer.write("//Storyboard Sound Samples\n\n")

                writer.write("[TimingPoints]\n")
                writer.write("$offsetMs,$beatLengthMs,4,1,0,100,1,0\n\n")

                writer.write("[HitObjects]\n")
                for (note in sortedNotes) {
                    val x = laneToOsuX(note.lane)
                    val startTime = note.startTimeMs
                    if (note.isHoldNote && note.endTimeMs != null) {
                        val endTime = maxOf(note.endTimeMs, startTime + 1)
                        writer.write("$x,192,$startTime,128,0,$endTime:0:0:0:0:\n")
                    } else {
                        writer.write("$x,192,$startTime,1,0,0:0:0:0:\n")
                    }
                }
            }
            true
        } catch (e: Exception) {
            e.printStackTrace()
            false
        }
    }
}
