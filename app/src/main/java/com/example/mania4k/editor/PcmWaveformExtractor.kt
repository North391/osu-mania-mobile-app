package com.example.mania4k.editor

import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.nio.ByteOrder
import kotlin.math.abs
import kotlin.math.max

object PcmWaveformExtractor {

    suspend fun extractWaveformPeaks(
        audioFile: File,
        peaksPerSecond: Int = 100
    ): FloatArray = withContext(Dispatchers.IO) {
        if (!audioFile.exists() || audioFile.length() <= 0L) {
            return@withContext FloatArray(0)
        }

        val extractor = MediaExtractor()
        var codec: MediaCodec? = null

        try {
            extractor.setDataSource(audioFile.absolutePath)
            var audioTrackIdx = -1
            var format: MediaFormat? = null

            for (i in 0 until extractor.trackCount) {
                val f = extractor.getTrackFormat(i)
                val mime = f.getString(MediaFormat.KEY_MIME) ?: ""
                if (mime.startsWith("audio/")) {
                    audioTrackIdx = i
                    format = f
                    break
                }
            }

            if (audioTrackIdx < 0 || format == null) {
                return@withContext FloatArray(0)
            }

            extractor.selectTrack(audioTrackIdx)

            val mime = format.getString(MediaFormat.KEY_MIME)!!
            val sampleRate = format.getInteger(MediaFormat.KEY_SAMPLE_RATE)
            val channelCount = format.getInteger(MediaFormat.KEY_CHANNEL_COUNT)

            val samplesPerPeak = (sampleRate / peaksPerSecond).coerceAtLeast(1)

            codec = MediaCodec.createDecoderByType(mime)
            codec.configure(format, null, null, 0)
            codec.start()

            val info = MediaCodec.BufferInfo()
            var isInputEof = false
            var isOutputEof = false

            var currentPeakMax = 0f
            var samplesInPeak = 0
            var globalMaxPeak = 0.001f

            val rawPeaks = mutableListOf<Float>()

            while (!isOutputEof) {
                if (!isInputEof) {
                    val inIdx = codec.dequeueInputBuffer(1000L)
                    if (inIdx >= 0) {
                        val inBuf = codec.getInputBuffer(inIdx)
                        if (inBuf != null) {
                            val sampleSize = extractor.readSampleData(inBuf, 0)
                            if (sampleSize < 0) {
                                codec.queueInputBuffer(inIdx, 0, 0, 0L, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                                isInputEof = true
                            } else {
                                val presentationTimeUs = extractor.sampleTime
                                codec.queueInputBuffer(inIdx, 0, sampleSize, presentationTimeUs, 0)
                                extractor.advance()
                            }
                        }
                    }
                }

                val outIdx = codec.dequeueOutputBuffer(info, 1000L)
                if (outIdx >= 0) {
                    if ((info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0) {
                        isOutputEof = true
                    }

                    val outBuf = codec.getOutputBuffer(outIdx)
                    if (outBuf != null && info.size > 0) {
                        outBuf.position(info.offset)
                        outBuf.limit(info.offset + info.size)
                        val pcmBuf = outBuf.order(ByteOrder.LITTLE_ENDIAN).asShortBuffer()

                        val channels = channelCount.coerceAtLeast(1)
                        while (pcmBuf.hasRemaining()) {
                            val shortVal = pcmBuf.get()
                            val floatVal = abs(shortVal / 32768.0f)

                            currentPeakMax = max(currentPeakMax, floatVal)
                            samplesInPeak++

                            if (samplesInPeak >= samplesPerPeak) {
                                rawPeaks.add(currentPeakMax)
                                globalMaxPeak = max(globalMaxPeak, currentPeakMax)
                                currentPeakMax = 0f
                                samplesInPeak = 0
                            }

                            for (c in 1 until channels) {
                                if (pcmBuf.hasRemaining()) {
                                    pcmBuf.get()
                                }
                            }
                        }
                    }
                    codec.releaseOutputBuffer(outIdx, false)
                }
            }

            val normalized = FloatArray(rawPeaks.size) { i ->
                (rawPeaks[i] / globalMaxPeak).coerceIn(0f, 1f)
            }
            normalized
        } catch (e: Exception) {
            e.printStackTrace()
            FloatArray(0)
        } finally {
            try {
                codec?.stop()
                codec?.release()
            } catch (_: Exception) {}
            try {
                extractor.release()
            } catch (_: Exception) {}
        }
    }
}
