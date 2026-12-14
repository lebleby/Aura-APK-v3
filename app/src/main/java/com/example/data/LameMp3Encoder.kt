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

/**
 * MediaExtractor + MediaCodec ile çözdüğü ses verisini TAndroidLame kullanarak MP3'e dönüştüren kodlayıcı.
 * Ultra hızlı arka plan kodlaması için kalite=9, 16384 örnek toplu akış tamponlama,
 * sıfır ara tahsisli PCM ayrıştırma ve akıcı yüzdelik ilerleme bildirimi kullanır.
 */
object LameMp3Encoder {
    private const val TAG = "LameMp3Encoder"
    private const val STREAM_CHUNK_SAMPLES = 16384
    private const val FILE_IO_BUFFER_BYTES = 131072
    private const val MP3_BUFFER_SIZE = 32768 // >= 1.25 * 16384 + 7200 = 27680
    private const val MAX_INPUT_BATCH_PER_LOOP = 4

    /**
     * Kaynak ses dosyasını (M4A/WebM) yüksek verimli akış halinde PCM'e çözüp
     * tam 16384 örneklik bloklarla doğrudan çıktı MP3 dosyasına kodlar.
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
            var lastReportedPercent = 0

            // Büyük sabit tamponlar ile minimum JNI geçişi ve sıfır ara nesne tahsisi
            val leftChunk = ShortArray(STREAM_CHUNK_SAMPLES)
            val rightChunk = ShortArray(STREAM_CHUNK_SAMPLES)
            val mp3Buffer = ByteArray(MP3_BUFFER_SIZE)
            var pcmBytesReusable = ByteArray(STREAM_CHUNK_SAMPLES * 4)
            var bufferedSamples = 0
            var bufferedChannels = channelCount.coerceAtLeast(1)

            fun flushBufferedSamples() {
                if (bufferedSamples <= 0) return
                val lame = androidLame ?: initLame(sampleRate, bufferedChannels).also { androidLame = it }
                val encoded = if (bufferedChannels >= 2) {
                    lame.encode(leftChunk, rightChunk, bufferedSamples, mp3Buffer)
                } else {
                    lame.encode(leftChunk, leftChunk, bufferedSamples, mp3Buffer)
                }
                if (encoded > 0) {
                    bos.write(mp3Buffer, 0, encoded)
                }
                bufferedSamples = 0
            }

            onProgress(0)

            while (!isOutputEos) {
                if (isCancelled()) {
                    return false
                }

                // Dekoder giriş hattını doyurmak için hazır giriş tamponlarını seri biçimde besle
                if (!isInputEos) {
                    var fed = 0
                    while (fed < MAX_INPUT_BATCH_PER_LOOP && !isInputEos) {
                        val inputIndex = codec.dequeueInputBuffer(0L)
                        if (inputIndex < 0) break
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
                        fed++
                    }
                }

                var outputWaitUs = if (isInputEos) 1500L else 500L
                while (true) {
                    if (isCancelled()) return false
                    val outputIndex = codec.dequeueOutputBuffer(bufferInfo, outputWaitUs)
                    outputWaitUs = 0L

                    if (outputIndex >= 0) {
                        val outputBuffer = codec.getOutputBuffer(outputIndex)
                        if (outputBuffer != null && bufferInfo.size > 0) {
                            val ch = channelCount.coerceAtLeast(1)
                            if (androidLame == null) {
                                androidLame = initLame(sampleRate, ch)
                                bufferedChannels = ch
                            } else if (bufferedChannels != ch) {
                                flushBufferedSamples()
                                bufferedChannels = ch
                            }

                            val byteCount = bufferInfo.size
                            if (pcmBytesReusable.size < byteCount) {
                                pcmBytesReusable = ByteArray(byteCount)
                            }
                            outputBuffer.position(bufferInfo.offset)
                            outputBuffer.get(pcmBytesReusable, 0, byteCount)

                            if (ch >= 2) {
                                val stride = ch * 2
                                var byteIdx = 0
                                val limit = byteCount - 3
                                while (byteIdx <= limit) {
                                    val l = ((pcmBytesReusable[byteIdx + 1].toInt() shl 8) or
                                        (pcmBytesReusable[byteIdx].toInt() and 0xFF)).toShort()
                                    val r = ((pcmBytesReusable[byteIdx + 3].toInt() shl 8) or
                                        (pcmBytesReusable[byteIdx + 2].toInt() and 0xFF)).toShort()
                                    leftChunk[bufferedSamples] = l
                                    rightChunk[bufferedSamples] = r
                                    bufferedSamples++
                                    if (bufferedSamples == STREAM_CHUNK_SAMPLES) {
                                        val encoded = androidLame!!.encode(leftChunk, rightChunk, bufferedSamples, mp3Buffer)
                                        if (encoded > 0) {
                                            bos.write(mp3Buffer, 0, encoded)
                                        }
                                        bufferedSamples = 0
                                    }
                                    byteIdx += stride
                                }
                            } else {
                                var byteIdx = 0
                                val limit = byteCount - 1
                                while (byteIdx <= limit) {
                                    leftChunk[bufferedSamples] = ((pcmBytesReusable[byteIdx + 1].toInt() shl 8) or
                                        (pcmBytesReusable[byteIdx].toInt() and 0xFF)).toShort()
                                    bufferedSamples++
                                    if (bufferedSamples == STREAM_CHUNK_SAMPLES) {
                                        val encoded = androidLame!!.encode(leftChunk, leftChunk, bufferedSamples, mp3Buffer)
                                        if (encoded > 0) {
                                            bos.write(mp3Buffer, 0, encoded)
                                        }
                                        bufferedSamples = 0
                                    }
                                    byteIdx += 2
                                }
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
                            break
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
                            bufferedChannels = channelCount.coerceAtLeast(1)
                        }
                    } else {
                        break
                    }
                }
            }

            if (isCancelled()) return false

            flushBufferedSamples()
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
