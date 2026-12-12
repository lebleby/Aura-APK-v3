package com.example.data

import android.content.Context
import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import android.net.Uri
import android.util.Log
import java.io.File
import java.io.FileOutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.PI
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * Ses dosyalarının ilk 5 saniyesindeki RMS genliğini hesaplayan ve 440Hz test tonu üreten yardımcı sınıf.
 */
object AudioRmsAnalyzer {
    private const val TAG = "AudioRmsAnalyzer"
    private const val FIVE_SECONDS_US = 5_000_000L

    /**
     * Verilen ses dosyasının (veya URI'nin) ilk 5 saniyesini PCM'e çözer ve normalize edilmiş RMS genliğini döner.
     */
    fun calculateFirst5SecondsRms(
        context: Context,
        filePath: String? = null,
        contentUri: Uri? = null
    ): Double {
        val extractor = MediaExtractor()
        var codec: MediaCodec? = null
        try {
            when {
                !filePath.isNullOrBlank() && File(filePath).exists() -> extractor.setDataSource(filePath)
                contentUri != null -> extractor.setDataSource(context, contentUri, null)
                else -> return 0.0
            }

            var audioTrackIndex = -1
            var audioFormat: MediaFormat? = null
            for (i in 0 until extractor.trackCount) {
                val format = extractor.getTrackFormat(i)
                val mime = format.getString(MediaFormat.KEY_MIME)
                if (mime != null && mime.startsWith("audio/")) {
                    audioTrackIndex = i
                    audioFormat = format
                    break
                }
            }
            if (audioTrackIndex < 0 || audioFormat == null) return 0.0

            extractor.selectTrack(audioTrackIndex)
            val mime = audioFormat.getString(MediaFormat.KEY_MIME) ?: return 0.0
            codec = MediaCodec.createDecoderByType(mime).apply {
                configure(audioFormat, null, null, 0)
                start()
            }

            val bufferInfo = MediaCodec.BufferInfo()
            var isInputEos = false
            var isOutputEos = false
            var sumSquares = 0.0
            var sampleCount = 0L

            while (!isOutputEos) {
                if (!isInputEos) {
                    val inputIndex = codec.dequeueInputBuffer(10_000L)
                    if (inputIndex >= 0) {
                        val inputBuffer = codec.getInputBuffer(inputIndex)
                        if (inputBuffer != null) {
                            val sampleSize = extractor.readSampleData(inputBuffer, 0)
                            val sampleTime = extractor.sampleTime
                            if (sampleSize < 0 || sampleTime > FIVE_SECONDS_US) {
                                codec.queueInputBuffer(
                                    inputIndex,
                                    0,
                                    0,
                                    0L,
                                    MediaCodec.BUFFER_FLAG_END_OF_STREAM
                                )
                                isInputEos = true
                            } else {
                                codec.queueInputBuffer(inputIndex, 0, sampleSize, sampleTime, 0)
                                extractor.advance()
                            }
                        }
                    }
                }

                val outputIndex = codec.dequeueOutputBuffer(bufferInfo, 10_000L)
                if (outputIndex >= 0) {
                    val outputBuffer = codec.getOutputBuffer(outputIndex)
                    if (outputBuffer != null && bufferInfo.size > 0) {
                        val pcmBytes = ByteArray(bufferInfo.size)
                        outputBuffer.position(bufferInfo.offset)
                        outputBuffer.get(pcmBytes)

                        val shortBuffer = ByteBuffer.wrap(pcmBytes)
                            .order(ByteOrder.LITTLE_ENDIAN)
                            .asShortBuffer()
                        while (shortBuffer.hasRemaining()) {
                            val sample = shortBuffer.get().toDouble() / 32768.0
                            sumSquares += sample * sample
                            sampleCount++
                        }
                    }
                    codec.releaseOutputBuffer(outputIndex, false)
                    if ((bufferInfo.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0) {
                        isOutputEos = true
                    }
                } else if (outputIndex == MediaCodec.INFO_TRY_AGAIN_LATER && isInputEos) {
                    // Giriş bittiğinde dekoder boşaltılana kadar döngüye devam et
                }
            }

            return if (sampleCount > 0L) sqrt(sumSquares / sampleCount.toDouble()) else 0.0
        } catch (e: Exception) {
            Log.e(TAG, "RMS hesaplanamadı: ${e.message}", e)
            return 0.0
        } finally {
            runCatching { codec?.stop() }
            runCatching { codec?.release() }
            runCatching { extractor.release() }
        }
    }

    /**
     * Hata ayıklama amacıyla önbellekte 440Hz frekansında 2 saniyelik WAV sinüs dalgası dosyası üretir.
     */
    fun generateTestToneWav(
        cacheDir: File,
        frequencyHz: Double = 440.0,
        durationSeconds: Int = 2
    ): File {
        val sampleRate = 44100
        val numSamples = sampleRate * durationSeconds
        val dataSize = numSamples * 2
        val outFile = File(cacheDir, "aura_test_tone_440hz.wav")

        val pcmBuffer = ByteBuffer.allocate(44 + dataSize).order(ByteOrder.LITTLE_ENDIAN)
        // RIFF/WAVE başlığı yaz
        pcmBuffer.put("RIFF".toByteArray(Charsets.US_ASCII))
        pcmBuffer.putInt(36 + dataSize)
        pcmBuffer.put("WAVE".toByteArray(Charsets.US_ASCII))
        pcmBuffer.put("fmt ".toByteArray(Charsets.US_ASCII))
        pcmBuffer.putInt(16) // PCM alt parça boyutu
        pcmBuffer.putShort(1.toShort()) // PCM formatı
        pcmBuffer.putShort(1.toShort()) // Mono kanal
        pcmBuffer.putInt(sampleRate)
        pcmBuffer.putInt(sampleRate * 2) // Bayt hızı
        pcmBuffer.putShort(2.toShort()) // Blok hizalama
        pcmBuffer.putShort(16.toShort()) // Örnek başına bit
        pcmBuffer.put("data".toByteArray(Charsets.US_ASCII))
        pcmBuffer.putInt(dataSize)

        for (i in 0 until numSamples) {
            val angle = 2.0 * PI * i.toDouble() * frequencyHz / sampleRate.toDouble()
            // Açılış/kapanış tıklamalarını önlemek için kısa yumuşatma uygula
            val envelope = when {
                i < 441 -> i / 441.0
                i > numSamples - 441 -> (numSamples - i) / 441.0
                else -> 1.0
            }
            val sample = (sin(angle) * 0.55 * envelope * Short.MAX_VALUE).toInt().toShort()
            pcmBuffer.putShort(sample)
        }

        FileOutputStream(outFile).use { fos ->
            fos.write(pcmBuffer.array())
            fos.flush()
        }
        return outFile
    }
}
