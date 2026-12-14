package com.example.data

import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import android.util.Log
import com.naman14.androidlame.AndroidLame
import com.naman14.androidlame.LameBuilder
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.BufferedOutputStream
import java.io.File
import java.io.FileOutputStream
import java.io.OutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.ShortBuffer

/**
 * MediaExtractor + MediaCodec ile çözdüğü ses verisini TAndroidLame kullanarak MP3'e dönüştüren kodlayıcı.
 *
 * Hız ve bellek optimizasyonları:
 * - Off-heap `ByteBuffer.allocateDirect()` ile MediaCodec doğrudan tamponlarından zero-heap-byte-copy aktarımı
 * - 8192 örneklik toplu akış tamponlama (küçük 1024'lük JNI çağrı yükünü önler)
 * - Stereo için tek interleaved `ShortArray` JNI aktarımı (`encodeBufferInterLeaved`)
 * - En hızlı CBR LAME yapılandırması: `quality=9`, `VbrMode.VBR_OFF`
 * - Tekil global LAME native durumu (`glf`) için eşzamanlı dönüşüm koruması
 */
object LameMp3Encoder {
    private const val TAG = "LameMp3Encoder"
    internal const val STREAM_CHUNK_SAMPLES = 8192
    internal const val FILE_IO_BUFFER_BYTES = 131072
    internal const val MP3_BUFFER_SIZE = 24576 // >= 1.25 * 8192 + 7200 = 17440
    private const val MAX_INPUT_BATCH_PER_LOOP = 8

    // libandroidlame.so C katmanında tek bir global `glf` işaretçisi tuttuğu için
    // paralel indirmelerin native kodlayıcı durumunu bozmasını önler.
    private val lameNativeLock = Any()

    internal interface LameEncodeSink {
        fun encodeInterleaved(interleavedPcm: ShortArray, samples: Int, mp3Out: ByteArray): Int
        fun encodeMono(monoPcm: ShortArray, samples: Int, mp3Out: ByteArray): Int
        fun flush(mp3Out: ByteArray): Int
        fun close()
    }

    private class AndroidLameSink(
        private val androidLame: AndroidLame
    ) : LameEncodeSink {
        override fun encodeInterleaved(
            interleavedPcm: ShortArray,
            samples: Int,
            mp3Out: ByteArray
        ): Int = androidLame.encodeBufferInterLeaved(interleavedPcm, samples, mp3Out)

        override fun encodeMono(
            monoPcm: ShortArray,
            samples: Int,
            mp3Out: ByteArray
        ): Int = androidLame.encode(monoPcm, monoPcm, samples, mp3Out)

        override fun flush(mp3Out: ByteArray): Int = androidLame.flush(mp3Out)

        override fun close() = androidLame.close()
    }

    /**
     * Off-heap `ByteBuffer.allocateDirect()` üzerinde 16-bit PCM örneklerini 8192 örneklik
     * bloklarda biriktirip toplu olarak LAME kodlayıcıya aktaran akış işlemcisi.
     */
    internal class DirectPcmChunkProcessor(
        private val chunkSamples: Int = STREAM_CHUNK_SAMPLES,
        mp3BufferSize: Int = MP3_BUFFER_SIZE,
        private val outputStream: OutputStream,
        private val sinkProvider: (channels: Int) -> LameEncodeSink
    ) {
        internal val directPcmBuffer: ByteBuffer =
            ByteBuffer.allocateDirect(chunkSamples * 2 * 2).order(ByteOrder.LITTLE_ENDIAN)
        private val directShortView: ShortBuffer = directPcmBuffer.asShortBuffer()
        private val interleavedChunk = ShortArray(chunkSamples * 2)
        private val mp3Buffer = ByteArray(mp3BufferSize)

        private var activeSink: LameEncodeSink? = null
        private var configuredChannels: Int = 0
        private var multiChannelDirectScratch: ByteBuffer? = null
        private var multiChannelShortScratch: ShortBuffer? = null

        var totalSamplesEncoded: Long = 0L
            private set
        var encodeCallCount: Int = 0
            private set

        fun ensureConfigured(channelCount: Int) {
            val safeCh = channelCount.coerceIn(1, 2)
            if (activeSink == null) {
                configuredChannels = safeCh
                activeSink = sinkProvider(safeCh)
                directPcmBuffer.clear()
                directPcmBuffer.limit(chunkSamples * safeCh * 2)
            } else if (configuredChannels != safeCh) {
                flushBufferedSamples()
                configuredChannels = safeCh
                directPcmBuffer.clear()
                directPcmBuffer.limit(chunkSamples * safeCh * 2)
            }
        }

        fun appendPcmBuffer(sourceBuffer: ByteBuffer, byteCount: Int, sourceChannels: Int) {
            if (byteCount <= 0) return
            val srcCh = sourceChannels.coerceAtLeast(1)
            ensureConfigured(srcCh)

            if (srcCh <= 2) {
                val frameBytes = configuredChannels * 2
                val alignedBytes = (byteCount / frameBytes) * frameBytes
                if (alignedBytes <= 0) return

                val targetEnd = (sourceBuffer.position() + alignedBytes).coerceAtMost(sourceBuffer.limit())
                val prevLimit = sourceBuffer.limit()
                sourceBuffer.limit(targetEnd)
                try {
                    while (sourceBuffer.hasRemaining()) {
                        val remainingSpace = directPcmBuffer.remaining()
                        if (sourceBuffer.remaining() <= remainingSpace) {
                            // Doğrudan native-to-native bellek kopyası (ara ByteArray yok)
                            directPcmBuffer.put(sourceBuffer)
                        } else {
                            val sliceLimit = sourceBuffer.position() + remainingSpace
                            sourceBuffer.limit(sliceLimit)
                            directPcmBuffer.put(sourceBuffer)
                            sourceBuffer.limit(targetEnd)
                        }
                        if (!directPcmBuffer.hasRemaining()) {
                            encodeDirectChunk(chunkSamples)
                        }
                    }
                } finally {
                    sourceBuffer.limit(prevLimit)
                }
            } else {
                appendMultiChannelDownmix(sourceBuffer, byteCount, srcCh)
            }
        }

        private fun appendMultiChannelDownmix(
            sourceBuffer: ByteBuffer,
            byteCount: Int,
            sourceChannels: Int
        ) {
            val frameBytes = sourceChannels * 2
            val alignedBytes = (byteCount / frameBytes) * frameBytes
            if (alignedBytes <= 0) return

            val scratch = multiChannelDirectScratch?.takeIf { it.capacity() >= alignedBytes }
                ?: ByteBuffer.allocateDirect(alignedBytes).order(ByteOrder.LITTLE_ENDIAN).also {
                    multiChannelDirectScratch = it
                    multiChannelShortScratch = it.asShortBuffer()
                }
            val shortScratch = multiChannelShortScratch!!

            scratch.clear()
            scratch.limit(alignedBytes)
            val prevLimit = sourceBuffer.limit()
            sourceBuffer.limit((sourceBuffer.position() + alignedBytes).coerceAtMost(prevLimit))
            try {
                scratch.put(sourceBuffer)
            } finally {
                sourceBuffer.limit(prevLimit)
            }

            val totalFrames = alignedBytes / frameBytes
            shortScratch.clear()
            shortScratch.limit(totalFrames * sourceChannels)

            var frameIdx = 0
            while (frameIdx < totalFrames) {
                val baseIdx = frameIdx * sourceChannels
                directPcmBuffer.putShort(shortScratch.get(baseIdx))
                directPcmBuffer.putShort(shortScratch.get(baseIdx + 1))
                if (!directPcmBuffer.hasRemaining()) {
                    encodeDirectChunk(chunkSamples)
                }
                frameIdx++
            }
        }

        private fun encodeDirectChunk(sampleCount: Int) {
            val sink = activeSink ?: return
            if (sampleCount <= 0) return
            val totalShorts = sampleCount * configuredChannels
            directShortView.limit(totalShorts)
            directShortView.position(0)
            directShortView.get(interleavedChunk, 0, totalShorts)

            val encoded = if (configuredChannels >= 2) {
                sink.encodeInterleaved(interleavedChunk, sampleCount, mp3Buffer)
            } else {
                sink.encodeMono(interleavedChunk, sampleCount, mp3Buffer)
            }
            if (encoded > 0) {
                outputStream.write(mp3Buffer, 0, encoded)
            }
            totalSamplesEncoded += sampleCount
            encodeCallCount++

            directPcmBuffer.clear()
            directPcmBuffer.limit(chunkSamples * configuredChannels * 2)
        }

        fun flushBufferedSamples() {
            val frameBytes = configuredChannels.coerceAtLeast(1) * 2
            val samples = directPcmBuffer.position() / frameBytes
            if (samples > 0) {
                encodeDirectChunk(samples)
            }
        }

        fun finish() {
            flushBufferedSamples()
            val sink = activeSink ?: return
            val flushed = sink.flush(mp3Buffer)
            if (flushed > 0) {
                outputStream.write(mp3Buffer, 0, flushed)
            }
            outputStream.flush()
        }

        fun close() {
            runCatching { activeSink?.close() }
            activeSink = null
        }
    }

    /**
     * Hız odaklı sabit bit hızlı (CBR) LAME yapılandırması üretir:
     * - `setQuality(9)` (en hızlı ön ayar)
     * - `setVbrMode(VbrMode.VBR_OFF)` (açık CBR modu, VBR yükü yok)
     */
    internal fun createLameBuilder(
        sampleRate: Int,
        channels: Int,
        targetBitrateKbps: Int
    ): LameBuilder {
        val safeCh = channels.coerceIn(1, 2)
        return LameBuilder()
            .setInSampleRate(sampleRate)
            .setOutSampleRate(sampleRate)
            .setOutChannels(safeCh)
            .setOutBitrate(targetBitrateKbps)
            .setQuality(9)
            .setVbrMode(LameBuilder.VbrMode.VBR_OFF)
            .setMode(if (safeCh == 1) LameBuilder.Mode.MONO else LameBuilder.Mode.JSTEREO)
    }

    /**
     * Dönüştürmeyi açıkça `Dispatchers.IO` üzerinde çalıştıran askıya alınabilir yardımcı.
     */
    suspend fun convertToMp3Async(
        inputFile: File,
        outputMp3File: File,
        targetBitrateKbps: Int,
        isCancelled: () -> Boolean = { false },
        onProgress: (percent: Int) -> Unit = {}
    ): Boolean = withContext(Dispatchers.IO) {
        convertToMp3(
            inputFile = inputFile,
            outputMp3File = outputMp3File,
            targetBitrateKbps = targetBitrateKbps,
            isCancelled = isCancelled,
            onProgress = onProgress
        )
    }

    /**
     * Kaynak ses dosyasını (M4A/WebM) off-heap doğrudan bellek akışı halinde PCM'e çözüp
     * 8192 örneklik CBR bloklarla doğrudan çıktı MP3 dosyasına kodlar.
     */
    fun convertToMp3(
        inputFile: File,
        outputMp3File: File,
        targetBitrateKbps: Int,
        isCancelled: () -> Boolean = { false },
        onProgress: (percent: Int) -> Unit = {}
    ): Boolean {
        if (isCancelled()) return false

        synchronized(lameNativeLock) {
            if (isCancelled()) return false

            val extractor = MediaExtractor()
            var codec: MediaCodec? = null
            var bos: BufferedOutputStream? = null
            var processor: DirectPcmChunkProcessor? = null

            return try {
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

                val chunkProcessor = DirectPcmChunkProcessor(
                    chunkSamples = STREAM_CHUNK_SAMPLES,
                    mp3BufferSize = MP3_BUFFER_SIZE,
                    outputStream = bos,
                    sinkProvider = { safeCh ->
                        val lame = createLameBuilder(
                            sampleRate = sampleRate,
                            channels = safeCh,
                            targetBitrateKbps = targetBitrateKbps
                        ).build()
                        AndroidLameSink(lame)
                    }
                )
                processor = chunkProcessor

                val bufferInfo = MediaCodec.BufferInfo()
                var isInputEos = false
                var isOutputEos = false
                var accumulatedInputBytes = 0L
                var lastReportedPercent = 0

                onProgress(0)

                while (!isOutputEos) {
                    if (isCancelled()) return false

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

                    var outputWaitUs = if (isInputEos) 2_000L else 1_000L
                    while (true) {
                        if (isCancelled()) return false
                        val outputIndex = codec.dequeueOutputBuffer(bufferInfo, outputWaitUs)
                        outputWaitUs = 0L

                        if (outputIndex >= 0) {
                            val outputBuffer = codec.getOutputBuffer(outputIndex)
                            if (outputBuffer != null && bufferInfo.size > 0) {
                                outputBuffer.position(bufferInfo.offset)
                                outputBuffer.limit(bufferInfo.offset + bufferInfo.size)
                                chunkProcessor.appendPcmBuffer(
                                    sourceBuffer = outputBuffer,
                                    byteCount = bufferInfo.size,
                                    sourceChannels = channelCount
                                )

                                val percent = when {
                                    totalDurationUs > 0L ->
                                        ((bufferInfo.presentationTimeUs * 100L) / totalDurationUs)
                                            .toInt()
                                            .coerceIn(0, 99)
                                    else ->
                                        ((accumulatedInputBytes * 100L) / inputFileBytes)
                                            .toInt()
                                            .coerceIn(0, 99)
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
                        } else {
                            break
                        }
                    }
                }

                if (isCancelled()) return false

                chunkProcessor.finish()
                onProgress(100)

                outputMp3File.exists() && outputMp3File.length() > 0L
            } catch (e: Throwable) {
                Log.e(TAG, "LAME MP3 streaming kodlama hatası: ${e.message}", e)
                false
            } finally {
                runCatching { bos?.close() }
                runCatching { processor?.close() }
                runCatching { codec?.stop() }
                runCatching { codec?.release() }
                runCatching { extractor.release() }
            }
        }
    }
}
