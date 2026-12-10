package dev.zophop.ui.chats

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioManager
import android.media.AudioTrack
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlin.math.PI
import kotlin.math.exp
import kotlin.math.sin

class InChatSoundPlayer(
    context: Context,
) {
        private val appContext = context.applicationContext ?: context
        private val audioManager = appContext.getSystemService(Context.AUDIO_SERVICE) as? AudioManager
        private val soundScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

        @Volatile
        var isEnabled: Boolean = true

        fun playSentSound() {
            if (!canPlaySound()) return
            soundScope.launch {
                val pcmData = generateSentSoundPcm()
                playPcm(pcmData)
            }
        }

        fun playReceivedSound() {
            if (!canPlaySound()) return
            soundScope.launch {
                val pcmData = generateReceivedSoundPcm()
                playPcm(pcmData)
            }
        }

        private fun canPlaySound(): Boolean {
            if (!isEnabled) return false
            val mode = audioManager?.ringerMode ?: AudioManager.RINGER_MODE_NORMAL
            return mode == AudioManager.RINGER_MODE_NORMAL
        }

        private fun playPcm(pcmData: ShortArray) {
            runCatching {
                val sampleRate = 44100
                val bufferSize = pcmData.size * 2
                val audioTrack =
                    AudioTrack.Builder()
                        .setAudioAttributes(
                            AudioAttributes.Builder()
                                .setUsage(AudioAttributes.USAGE_ASSISTANCE_SONIFICATION)
                                .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                                .build(),
                        )
                        .setAudioFormat(
                            AudioFormat.Builder()
                                .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                                .setSampleRate(sampleRate)
                                .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
                                .build(),
                        )
                        .setBufferSizeInBytes(bufferSize)
                        .setTransferMode(AudioTrack.MODE_STATIC)
                        .build()

                audioTrack.write(pcmData, 0, pcmData.size)
                audioTrack.play()
                val durationMs = (pcmData.size.toFloat() / sampleRate * 1000).toLong() + 30L
                Thread.sleep(durationMs)
                audioTrack.stop()
                audioTrack.release()
            }
        }

        private fun generateSentSoundPcm(): ShortArray {
            val sampleRate = 44100
            val durationSec = 0.040 // 40ms
            val totalSamples = (sampleRate * durationSec).toInt()
            val result = ShortArray(totalSamples)

            val startFreq = 750.0
            val endFreq = 1350.0

            for (i in 0 until totalSamples) {
                val t = i.toDouble() / sampleRate
                val progress = t / durationSec
                val currentFreq = startFreq + (endFreq - startFreq) * progress
                val phase = 2.0 * PI * currentFreq * t
                val envelope = exp(-5.0 * progress) * sin(PI * progress.coerceIn(0.0, 1.0))
                val sampleValue = (sin(phase) * envelope * 0.35 * Short.MAX_VALUE).toInt()
                result[i] = sampleValue.coerceIn(Short.MIN_VALUE.toInt(), Short.MAX_VALUE.toInt()).toShort()
            }
            return result
        }

        private fun generateReceivedSoundPcm(): ShortArray {
            val sampleRate = 44100
            val durationSec = 0.065 // 65ms total
            val totalSamples = (sampleRate * durationSec).toInt()
            val result = ShortArray(totalSamples)

            val f1 = 1100.0
            val f2 = 1550.0
            val t1End = 0.025 // 25ms tone 1
            val pauseEnd = 0.035 // 10ms gap

            for (i in 0 until totalSamples) {
                val t = i.toDouble() / sampleRate
                val sampleValue =
                    when {
                        t < t1End -> {
                            val prog = t / t1End
                            val env = sin(PI * prog) * exp(-2.0 * prog)
                            (sin(2.0 * PI * f1 * t) * env * 0.30 * Short.MAX_VALUE).toInt()
                        }
                        t in t1End..pauseEnd -> 0
                        else -> {
                            val prog = (t - pauseEnd) / (durationSec - pauseEnd)
                            val env = sin(PI * prog) * exp(-3.0 * prog)
                            (sin(2.0 * PI * f2 * t) * env * 0.30 * Short.MAX_VALUE).toInt()
                        }
                    }
                result[i] = sampleValue.coerceIn(Short.MIN_VALUE.toInt(), Short.MAX_VALUE.toInt()).toShort()
            }
            return result
        }
    }
