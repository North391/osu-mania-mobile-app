package com.example.mania4k.audio

import android.os.Handler
import android.os.Looper
import androidx.annotation.OptIn
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.audio.TeeAudioProcessor
import com.example.mania4k.ui.widget.CyanAudioEqualizerView
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.sin

/**
 * Zero-Permission Real-Time Audio Energy Tap:
 * Attaches directly to ExoPlayer's DefaultRenderersFactory TeeAudioProcessor, reading live 16-bit PCM audio frames
 * from playing tracks without requiring RECORD_AUDIO permission.
 * Computes a fast 40-band magnitude spectrum + bass energy and dispatches to the visualizer UI thread-safely.
 */
@OptIn(UnstableApi::class)
class ExoFftAudioBufferSink : TeeAudioProcessor.AudioBufferSink {

    companion object {
        private const val FFT_SIZE = 1024
        private const val NUM_BARS = 40
        private const val SILENCE_THRESHOLD_MAG = 0.8f
    }

    private val mainHandler = Handler(Looper.getMainLooper())

    private var sampleRateHz: Int = 44100
    private var channelCount: Int = 2

    private val sampleWindow = FloatArray(FFT_SIZE)
    private var windowPos: Int = 0

    private val real = FloatArray(FFT_SIZE)
    private val imag = FloatArray(FFT_SIZE)
    private val hannWindow = FloatArray(FFT_SIZE)

    private val rawBarHeights = FloatArray(NUM_BARS)
    private val calculatedBars = FloatArray(NUM_BARS)

    private var equalizerView: CyanAudioEqualizerView? = null

    var onFftCalculated: ((FloatArray, Float) -> Unit)? = null

    init {
        for (i in 0 until FFT_SIZE) {
            hannWindow[i] = 0.5f * (1.0f - cos(2.0 * Math.PI * i / (FFT_SIZE - 1).toDouble()).toFloat())
        }
    }

    fun setEqualizerView(view: CyanAudioEqualizerView?) {
        equalizerView = view
    }

    override fun flush(sampleRateHz: Int, channelCount: Int, encoding: Int) {
        this.sampleRateHz = if (sampleRateHz > 0) sampleRateHz else 44100
        this.channelCount = if (channelCount > 0) channelCount else 2
        windowPos = 0
    }

    override fun handleBuffer(buffer: ByteBuffer) {
        if (buffer.remaining() <= 0) return

        val dup = buffer.asReadOnlyBuffer().order(ByteOrder.LITTLE_ENDIAN)
        val channels = channelCount.coerceAtLeast(1)
        val bytesPerSample = 2 * channels

        while (dup.remaining() >= bytesPerSample) {
            val leftShort = dup.short.toInt()
            val leftMono = leftShort / 32768.0f

            val monoSample = if (channels >= 2) {
                val rightShort = dup.short.toInt()
                val rightMono = rightShort / 32768.0f
                (leftMono + rightMono) * 0.5f
            } else {
                leftMono
            }

            if (channels > 2) {
                for (c in 2 until channels) {
                    if (dup.remaining() >= 2) {
                        dup.short
                    }
                }
            }

            sampleWindow[windowPos++] = monoSample

            if (windowPos == FFT_SIZE) {
                processWindowFft()
                windowPos = 0
            }
        }
    }

    private fun processWindowFft() {
        for (i in 0 until FFT_SIZE) {
            real[i] = sampleWindow[i] * hannWindow[i]
            imag[i] = 0.0f
        }

        runInPlaceFft1024(real, imag)

        val numBins = FFT_SIZE / 2
        val nyquistHz = sampleRateHz / 2.0
        val binResolutionHz = nyquistHz / numBins.toDouble()

        val minFreqHz = 50.0
        val maxFreqHz = 11000.0

        var maxBassSum = 0f
        var activeSignalCount = 0

        for (i in 0 until NUM_BARS) {
            val freqLow = minFreqHz * (maxFreqHz / minFreqHz).pow(i.toDouble() / NUM_BARS.toDouble())
            val freqHigh = minFreqHz * (maxFreqHz / minFreqHz).pow((i + 1).toDouble() / NUM_BARS.toDouble())

            val startBin = (freqLow / binResolutionHz).toInt().coerceIn(1, numBins - 1)
            val endBin = (freqHigh / binResolutionHz).toInt().coerceIn(startBin + 1, numBins)

            var sumMag = 0f
            var count = 0
            for (bin in startBin until endBin) {
                val r = real[bin]
                val im = imag[bin]
                val mag = hypot(r, im)
                sumMag += mag
                count++
            }
            val avgMag = if (count > 0) sumMag / count else 0f

            if (avgMag < SILENCE_THRESHOLD_MAG) {
                rawBarHeights[i] = 0f
                continue
            }

            activeSignalCount++

            val compressedMag = (avgMag - SILENCE_THRESHOLD_MAG).coerceAtLeast(0f).pow(0.58f)
            val bandRatio = i.toFloat() / (NUM_BARS - 1).toFloat()
            val bandGain = 1.0f + 2.2f * bandRatio
            val scaledMag = compressedMag * bandGain

            val normHeight = (scaledMag / 20f).coerceIn(0f, 1f)
            rawBarHeights[i] = normHeight

            if (i < 5) {
                maxBassSum += normHeight
            }
        }

        if (activeSignalCount == 0) {
            for (i in 0 until NUM_BARS) {
                calculatedBars[i] = 0f
            }
        } else {
            for (i in 0 until NUM_BARS) {
                val left = rawBarHeights[max(0, i - 1)]
                val center = rawBarHeights[i]
                val right = rawBarHeights[min(NUM_BARS - 1, i + 1)]
                calculatedBars[i] = 0.20f * left + 0.60f * center + 0.20f * right
            }
        }

        val bassEnergy = (maxBassSum / 5f).coerceIn(0f, 1f)
        val barCopy = calculatedBars.clone()

        mainHandler.post {
            onFftCalculated?.invoke(barCopy, bassEnergy)
            equalizerView?.run {
                setAudioPlaying(activeSignalCount > 0)
                updateFftBars(barCopy)
            }
        }
    }

    private fun runInPlaceFft1024(real: FloatArray, imag: FloatArray) {
        val n = FFT_SIZE
        var j = 0
        for (i in 0 until n - 1) {
            if (i < j) {
                val tempR = real[i]
                real[i] = real[j]
                real[j] = tempR
                val tempI = imag[i]
                imag[i] = imag[j]
                imag[j] = tempI
            }
            var k = n shr 1
            while (k <= j) {
                j -= k
                k = k shr 1
            }
            j += k
        }

        var len = 2
        while (len <= n) {
            val halfLen = len shr 1
            val angle = -2.0 * Math.PI / len
            val wStepR = cos(angle).toFloat()
            val wStepI = sin(angle).toFloat()

            var i = 0
            while (i < n) {
                var wR = 1.0f
                var wI = 0.0f
                for (k in 0 until halfLen) {
                    val pos = i + k
                    val matchPos = pos + halfLen
                    val uR = real[pos]
                    val uI = imag[pos]
                    val vR = real[matchPos] * wR - imag[matchPos] * wI
                    val vI = real[matchPos] * wI + imag[matchPos] * wR

                    real[pos] = uR + vR
                    imag[pos] = uI + vI
                    real[matchPos] = uR - vR
                    imag[matchPos] = uI - vI

                    val nextWR = wR * wStepR - wI * wStepI
                    val nextWI = wR * wStepI + wI * wStepR
                    wR = nextWR
                    wI = nextWI
                }
                i += len
            }
            len = len shl 1
        }
    }
}
