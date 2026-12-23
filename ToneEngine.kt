package com.pripnet.radio

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import android.os.Build
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.math.PI
import kotlin.math.sin

object ToneEngine {

    private const val SAMPLE_RATE = 44100
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    fun playPttStart(profile: RadioToneProfile) {
        scope.launch {
            val pcm = when (profile) {
                RadioToneProfile.CLASSIC -> buildSequence(
                    listOf(
                        ToneSegment(1620.0, 58, 0.55),
                        ToneSegment(0.0, 32, 0.0),
                        ToneSegment(1780.0, 68, 0.60)
                    )
                )
                RadioToneProfile.DIGITAL -> buildSequence(
                    listOf(
                        ToneSegment(1440.0, 48, 0.50),
                        ToneSegment(1920.0, 56, 0.55)
                    )
                )
                RadioToneProfile.CRISP -> buildSequence(
                    listOf(
                        ToneSegment(1700.0, 45, 0.50),
                        ToneSegment(0.0, 26, 0.0),
                        ToneSegment(1700.0, 52, 0.52)
                    )
                )
            }
            playPcm(pcm)
        }
    }

    fun playPttEnd(profile: RadioToneProfile) {
        scope.launch {
            val freq = when (profile) {
                RadioToneProfile.CLASSIC -> 1140.0
                RadioToneProfile.DIGITAL -> 1060.0
                RadioToneProfile.CRISP -> 1220.0
            }
            val pcm = buildSequence(listOf(ToneSegment(freq, 52, 0.42)))
            playPcm(pcm)
        }
    }

    fun playAlert(context: Context? = null) {
        context?.let { vibrateAlert(it) }
        scope.launch {
            // 4-pulse rhythmic alert (pi-pi-pi-pi)
            val pcm = buildSequence(
                listOf(
                    ToneSegment(1760.0, 72, 0.68),
                    ToneSegment(0.0, 68, 0.0),
                    ToneSegment(1760.0, 72, 0.68),
                    ToneSegment(0.0, 68, 0.0),
                    ToneSegment(1760.0, 72, 0.68),
                    ToneSegment(0.0, 68, 0.0),
                    ToneSegment(1760.0, 88, 0.72)
                )
            )
            playPcm(pcm)
        }
    }

    fun vibrateShort(context: Context) {
        val vibrator = getVibrator(context) ?: return
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            vibrator.vibrate(VibrationEffect.createOneShot(28L, VibrationEffect.DEFAULT_AMPLITUDE))
        } else {
            @Suppress("DEPRECATION")
            vibrator.vibrate(28L)
        }
    }

    private fun vibrateAlert(context: Context) {
        val vibrator = getVibrator(context) ?: return
        val pattern = longArrayOf(0, 75, 65, 75, 65, 75, 65, 95)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            vibrator.vibrate(VibrationEffect.createWaveform(pattern, -1))
        } else {
            @Suppress("DEPRECATION")
            vibrator.vibrate(pattern, -1)
        }
    }

    private fun getVibrator(context: Context): Vibrator? {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            val manager = context.getSystemService(Context.VIBRATOR_MANAGER_SERVICE) as? VibratorManager
            manager?.defaultVibrator
        } else {
            @Suppress("DEPRECATION")
            context.getSystemService(Context.VIBRATOR_SERVICE) as? Vibrator
        }
    }

    private data class ToneSegment(val freqHz: Double, val durationMs: Int, val volume: Double)

    private fun buildSequence(segments: List<ToneSegment>): ShortArray {
        val totalSamples = segments.sumOf { (SAMPLE_RATE * it.durationMs) / 1000 }
        val output = ShortArray(totalSamples)
        var offset = 0

        for (seg in segments) {
            val count = (SAMPLE_RATE * seg.durationMs) / 1000
            val fadeSamples = (SAMPLE_RATE * 6) / 1000 // 6ms anti-click envelope
            for (i in 0 until count) {
                val sample = if (seg.freqHz <= 0.0) {
                    0.0
                } else {
                    val env = when {
                        i < fadeSamples -> i.toDouble() / fadeSamples
                        i > count - fadeSamples -> (count - i).toDouble() / fadeSamples
                        else -> 1.0
                    }
                    val t = i.toDouble() / SAMPLE_RATE
                    // Fundamental + slight 2nd harmonic for crisp radio speaker timbre
                    val wave = sin(2.0 * PI * seg.freqHz * t) * 0.85 +
                        sin(2.0 * PI * seg.freqHz * 2.0 * t) * 0.15
                    wave * seg.volume * env
                }
                if (offset + i < output.size) {
                    output[offset + i] = (sample * Short.MAX_VALUE).toInt()
                        .coerceIn(Short.MIN_VALUE.toInt(), Short.MAX_VALUE.toInt())
                        .toShort()
                }
            }
            offset += count
        }
        return output
    }

    private suspend fun playPcm(samples: ShortArray) {
        if (samples.isEmpty()) return
        val byteSize = samples.size * 2
        val track = try {
            AudioTrack.Builder()
                .setAudioAttributes(
                    AudioAttributes.Builder()
                        .setUsage(AudioAttributes.USAGE_ASSISTANCE_SONIFICATION)
                        .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                        .build()
                )
                .setAudioFormat(
                    AudioFormat.Builder()
                        .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                        .setSampleRate(SAMPLE_RATE)
                        .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
                        .build()
                )
                .setBufferSizeInBytes(byteSize)
                .setTransferMode(AudioTrack.MODE_STATIC)
                .build()
        } catch (_: Exception) {
            return
        }

        try {
            track.write(samples, 0, samples.size)
            track.play()
            val durationMs = (samples.size * 1000L) / SAMPLE_RATE
            delay(durationMs + 60L)
        } catch (_: Exception) {
            // Ignore audio focus race
        } finally {
            try {
                track.stop()
            } catch (_: Exception) {
            }
            try {
                track.release()
            } catch (_: Exception) {
            }
        }
    }
}
