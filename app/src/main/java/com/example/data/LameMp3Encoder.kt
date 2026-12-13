package com.example.data

import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import android.util.Log
import com.naman14.androidlame.AndroidLame
import com.naman14.androidlame.LameBuilder
import java.io.BufferedOutputStream
import java.io.File
import java.io.FileOutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder

/**
 * MediaExtractor + MediaCodec ile çözdüğü ses verisini TAndroidLame kullanarak MP3'e dönüştüren kodlayıcı.
 * Hızlı kodlama için kalite=9, >=8192 örnek tamponlama ve yüzdelik ilerleme bildirimi kullanır.
 */
object LameMp3Encoder {
    private const val TAG = "LameMp3Encoder"
    private const val STREAM_CHUNK_SAMPLES = 2048
    private const val FILE_IO_BUFFER_BYTES = 65536
    private const val MP3_BUFFER_SIZE = 16384

    /**
     * Kaynak ses dosyasını (M4A/WebM) küçük parçalar halinde PCM'e çözüp
     * belleğe biriktirmeden doğrudan çıktı MP3 dosyasına akış halinde (streaming) kodlar.
     */
    fun convertToMp3(
        inputFile: File,
        outputMp3File: File,
        targetBitrateKbps: Int,
        isCancelled: () -> Boolean = { false },
        onProgress: (percent: Int) -> Unit = {}
    ): Boolean {
        val extractor = MediaExtractor()
        var codec: MediaCodec? = null
        var androidLame: AndroidLame? = null
        var bos: BufferedOutputStream? = null

        return try {
            if (isCancelled()) return false
            extractor.setDataSource(inputFile.absolutePath)

            var audioTrackIndex = -1
            var inputFormat: MediaFormat? = null
            for (i in 0 until extractor.trackCount) {
                val fmt = extractor.getTrackFormat(i)
                val mime = fmt.getString(MediaFormat.KEY_MIME)
                if (mime != null && mime.startsWith("audio/")) {
                    audioTrackIndex = i
                    inputFormat = fmt
                    break
                }
            }
            if (audioTrackIndex < 0 || inputFormat == null) {
                Log.e(TAG, "Ses izi bulunamadı: ${inputFile.name}")
                return false
            }

            extractor.selectTrack(audioTrackIndex)
            val mime = inputFormat.getString(MediaFormat.KEY_MIME) ?: return false
            var sampleRate = if (inputFormat.containsKey(MediaFormat.KEY_SAMPLE_RATE)) {
                inputFormat.getInteger(MediaFormat.KEY_SAMPLE_RATE)
            } else 44100
            var channelCount = if (inputFormat.containsKey(MediaFormat.KEY_CHANNEL_COUNT)) {
                inputFormat.getInteger(MediaFormat.KEY_CHANNEL_COUNT)
            } else 2
            val totalDurationUs = if (inputFormat.containsKey(MediaFormat.KEY_DURATION)) {
                inputFormat.getLong(MediaFormat.KEY_DURATION)
            } else 0L
            val inputFileBytes = inputFile.length().coerceAtLeast(1L)

            codec = MediaCodec.createDecoderByType(mime).apply {
                configure(inputFormat, null, null, 0)
                start()
            }

            if (outputMp3File.exists()) outputMp3File.delete()
            bos = BufferedOutputStream(FileOutputStream(outputMp3File), FILE_IO_BUFFER_BYTES)

            fun initLame(sr: Int, ch: Int): AndroidLame {
                val safeCh = ch.coerceIn(1, 2)
                return LameBuilder()
                    .setInSampleRate(sr)
                    .setOutSampleRate(sr)
                    .setOutChannels(safeCh)
                    .setOutBitrate(targetBitrateKbps)
                    // En hızlı LAME ön ayarı (lame_set_quality(9))
                    .setQuality(9)
                    .build()
            }

            val bufferInfo = MediaCodec.BufferInfo()
            var isInputEos = false
            var isOutputEos = false
            var accumulatedInputBytes = 0L
            var lastReportedPercent = -1

            // Küçük sabit parçalar ile sıfır bellek biriktirme (streaming encode)
            val leftChunk = ShortArray(STREAM_CHUNK_SAMPLES)
            val rightChunk = ShortArray(STREAM_CHUNK_SAMPLES)
            val mp3Buffer = ByteArray(MP3_BUFFER_SIZE)
            var pcmShortsReusable = ShortArray(STREAM_CHUNK_SAMPLES * 2)

            onProgress(0)

            while (!isOutputEos) {
                if (isCancelled()) {
                    return false
                }

                if (!isInputEos) {
                    val inputIndex = codec.dequeueInputBuffer(2500L)
                    if (inputIndex >= 0) {
                        val inputBuffer = codec.getInputBuffer(inputIndex)
                        if (inputBuffer != null) {
                            val sampleSize = extractor.readSampleData(inputBuffer, 0)
                            if (sampleSize < 0) {
                                codec.queueInputBuffer(
                                    inputIndex,
                                    0,
                                    0,
                                    0L,
                                    MediaCodec.BUFFER_FLAG_END_OF_STREAM
                                )
                                isInputEos = true
                            } else {
                                accumulatedInputBytes += sampleSize.toLong()
                                codec.queueInputBuffer(
                                    inputIndex,
                                    0,
                                    sampleSize,
                                    extractor.sampleTime,
                                    0
                                )
                                extractor.advance()
                            }
                        }
                    }
                }

                val outputIndex = codec.dequeueOutputBuffer(bufferInfo, 2500L)
                if (outputIndex >= 0) {
                    val outputBuffer = codec.getOutputBuffer(outputIndex)
                    if (outputBuffer != null && bufferInfo.size > 0) {
                        if (androidLame == null) {
                            androidLame = initLame(sampleRate, channelCount)
                        }

                        val byteCount = bufferInfo.size
                        val totalShorts = byteCount / 2
                        if (pcmShortsReusable.size < totalShorts) {
                            pcmShortsReusable = ShortArray(totalShorts)
                        }
                        outputBuffer.position(bufferInfo.offset)
                        outputBuffer.limit(bufferInfo.offset + byteCount)
                        outputBuffer.slice().order(ByteOrder.LITTLE_ENDIAN).asShortBuffer()
                            .get(pcmShortsReusable, 0, totalShorts)

                        val ch = channelCount.coerceAtLeast(1)
                        val totalSamples = totalShorts / ch
                        var offset = 0

                        // Akış halinde parça parça kodla ve doğrudan dosyaya yaz
                        while (offset < totalSamples) {
                            val chunkLen = minOf(STREAM_CHUNK_SAMPLES, totalSamples - offset)
                            if (ch >= 2) {
                                for (i in 0 until chunkLen) {
                                    val idx = (offset + i) * ch
                                    leftChunk[i] = pcmShortsReusable[idx]
                                    rightChunk[i] = pcmShortsReusable[idx + 1]
                                }
                                val encoded = androidLame!!.encode(leftChunk, rightChunk, chunkLen, mp3Buffer)
                                if (encoded > 0) {
                                    bos.write(mp3Buffer, 0, encoded)
                                }
                            } else {
                                for (i in 0 until chunkLen) {
                                    leftChunk[i] = pcmShortsReusable[offset + i]
                                }
                                val encoded = androidLame!!.encode(leftChunk, leftChunk, chunkLen, mp3Buffer)
                                if (encoded > 0) {
                                    bos.write(mp3Buffer, 0, encoded)
                                }
                            }
                            offset += chunkLen
                        }

                        val percent = when {
                            totalDurationUs > 0L ->
                                ((bufferInfo.presentationTimeUs * 100L) / totalDurationUs).toInt().coerceIn(0, 99)
                            else ->
                                ((accumulatedInputBytes * 100L) / inputFileBytes).toInt().coerceIn(0, 99)
                        }
                        if (percent > lastReportedPercent) {
                            lastReportedPercent = percent
                            onProgress(percent)
                        }
                    }
                    codec.releaseOutputBuffer(outputIndex, false)

                    if ((bufferInfo.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0) {
                        isOutputEos = true
                    }
                } else if (outputIndex == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) {
                    val newFormat = codec.outputFormat
                    if (newFormat.containsKey(MediaFormat.KEY_SAMPLE_RATE)) {
                        sampleRate = newFormat.getInteger(MediaFormat.KEY_SAMPLE_RATE)
                    }
                    if (newFormat.containsKey(MediaFormat.KEY_CHANNEL_COUNT)) {
                        channelCount = newFormat.getInteger(MediaFormat.KEY_CHANNEL_COUNT)
                    }
                    if (androidLame == null) {
                        androidLame = initLame(sampleRate, channelCount)
                    }
                }
            }

            if (isCancelled()) return false

            if (androidLame != null) {
                val flushed = androidLame!!.flush(mp3Buffer)
                if (flushed > 0) {
                    bos.write(mp3Buffer, 0, flushed)
                }
            }
            bos.flush()
            onProgress(100)

            outputMp3File.exists() && outputMp3File.length() > 0L
        } catch (e: Throwable) {
            Log.e(TAG, "LAME MP3 streaming kodlama hatası: ${e.message}", e)
            false
        } finally {
            runCatching { bos?.close() }
            runCatching { androidLame?.close() }
            runCatching { codec?.stop() }
            runCatching { codec?.release() }
            runCatching { extractor.release() }
        }
    }
}
