package com.example

import com.example.data.LameMp3Encoder
import com.naman14.androidlame.LameBuilder
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.BufferedOutputStream
import java.io.ByteArrayOutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.ceil

/**
 * Doğrudan bellek (ByteBuffer.allocateDirect), 8192 örneklik toplu aktarım ve
 * hız odaklı CBR LAME (quality=9, VBR_OFF) yapılandırmasını doğrulayan ve
 * 3.5 dakikalık (210 sn) stereo şarkı üzerinden akış performansını ölçen testler.
 */
class LameMp3EncoderOptimizationTest {

    @Test
    fun lameBuilderUsesFastestCbrPresetWithExplicitVbrOff() {
        val stereoBuilder = LameMp3Encoder.createLameBuilder(
            sampleRate = 44100,
            channels = 2,
            targetBitrateKbps = 192
        )
        assertEquals(9, stereoBuilder.quality)
        assertEquals(LameBuilder.VbrMode.VBR_OFF, stereoBuilder.vbrMode)
        assertEquals(LameBuilder.Mode.JSTEREO, stereoBuilder.mode)
        assertEquals(44100, stereoBuilder.inSampleRate)
        assertEquals(44100, stereoBuilder.outSampleRate)
        assertEquals(2, stereoBuilder.outChannel)
        assertEquals(192, stereoBuilder.outBitrate)

        val monoBuilder = LameMp3Encoder.createLameBuilder(
            sampleRate = 48000,
            channels = 1,
            targetBitrateKbps = 128
        )
        assertEquals(9, monoBuilder.quality)
        assertEquals(LameBuilder.VbrMode.VBR_OFF, monoBuilder.vbrMode)
        assertEquals(LameBuilder.Mode.MONO, monoBuilder.mode)
        assertEquals(1, monoBuilder.outChannel)
    }

    @Test
    fun chunkAndOutputBuffersAreSizedFor8192Samples() {
        assertTrue(
            "Chunk size should be 4096 or 8192 (avoiding tiny 1024-sample chunks)",
            LameMp3Encoder.STREAM_CHUNK_SAMPLES == 4096 || LameMp3Encoder.STREAM_CHUNK_SAMPLES == 8192
        )
        assertEquals(8192, LameMp3Encoder.STREAM_CHUNK_SAMPLES)
        val minRequiredMp3Buf = (1.25 * LameMp3Encoder.STREAM_CHUNK_SAMPLES + 7200).toInt()
        assertTrue(LameMp3Encoder.MP3_BUFFER_SIZE >= minRequiredMp3Buf)
    }

    @Test
    fun directPcmChunkProcessorUsesDirectBufferAndPreservesSampleOrder() {
        val encodedLeft = mutableListOf<Short>()
        val encodedRight = mutableListOf<Short>()
        var flushed = false
        val out = ByteArrayOutputStream()

        val fakeSink = object : LameMp3Encoder.LameEncodeSink {
            override fun encodeInterleaved(interleavedPcm: ShortArray, samples: Int, mp3Out: ByteArray): Int {
                for (i in 0 until samples) {
                    encodedLeft.add(interleavedPcm[i * 2])
                    encodedRight.add(interleavedPcm[i * 2 + 1])
                }
                mp3Out[0] = 0xFF.toByte()
                mp3Out[1] = 0xFB.toByte()
                return 2
            }

            override fun encodeMono(monoPcm: ShortArray, samples: Int, mp3Out: ByteArray): Int {
                throw AssertionError("Stereo input must use encodeInterleaved, not mono")
            }

            override fun flush(mp3Out: ByteArray): Int {
                flushed = true
                mp3Out[0] = 0x00
                return 1
            }

            override fun close() = Unit
        }

        val processor = LameMp3Encoder.DirectPcmChunkProcessor(
            chunkSamples = LameMp3Encoder.STREAM_CHUNK_SAMPLES,
            mp3BufferSize = LameMp3Encoder.MP3_BUFFER_SIZE,
            outputStream = out,
            sinkProvider = { fakeSink }
        )

        assertTrue("PCM staging buffer must be off-heap direct ByteBuffer", processor.directPcmBuffer.isDirect)

        // 8192 sınırını aşacak biçimde 1152 örneklik AAC benzeri çerçeveler gönder (10 * 1152 = 11520 örnek)
        val frameSamples = 1152
        val totalFrames = 10
        val directDecoderFrame = ByteBuffer.allocateDirect(frameSamples * 4).order(ByteOrder.LITTLE_ENDIAN)
        var seq = 0
        repeat(totalFrames) {
            directDecoderFrame.clear()
            for (s in 0 until frameSamples) {
                directDecoderFrame.putShort((seq and 0x3FFF).toShort())
                directDecoderFrame.putShort((-(seq and 0x3FFF)).toShort())
                seq++
            }
            directDecoderFrame.flip()
            processor.appendPcmBuffer(directDecoderFrame, frameSamples * 4, sourceChannels = 2)
        }
        processor.finish()
        processor.close()

        val expectedSamples = frameSamples * totalFrames
        assertTrue(flushed)
        assertEquals(expectedSamples.toLong(), processor.totalSamplesEncoded)
        assertEquals(2, processor.encodeCallCount) // 8192 + 3328 -> yalnızca 2 JNI geçişi
        assertEquals(expectedSamples, encodedLeft.size)
        for (i in 0 until expectedSamples) {
            assertEquals((i and 0x3FFF).toShort(), encodedLeft[i])
            assertEquals((-(i and 0x3FFF)).toShort(), encodedRight[i])
        }
        assertEquals(5, out.size()) // 2 chunk * 2 byte + 1 flush byte
    }

    @Test
    fun benchmarkThreeAndHalfMinuteStereoSongPipelineOnDispatchersIo() = runBlocking(Dispatchers.IO) {
        val threadName = Thread.currentThread().name
        assertTrue(
            "Pipeline should run on Dispatchers.IO worker thread, got: $threadName",
            threadName.contains("DefaultDispatcher-worker") || threadName.contains("IO")
        )

        val sampleRate = 44100
        val durationSeconds = 210 // 3.5 dakikalık şarkı
        val totalStereoFrames = sampleRate * durationSeconds // 9,261,000 stereo örnek (~37 MB PCM)
        val aacFrameSamples = 1024
        val aacFrameBytes = aacFrameSamples * 4

        val decoderFrame = ByteBuffer.allocateDirect(aacFrameBytes).order(ByteOrder.LITTLE_ENDIAN)
        for (i in 0 until aacFrameSamples) {
            decoderFrame.putShort((i * 17).toShort())
            decoderFrame.putShort((-(i * 17)).toShort())
        }

        val devNullOutput = BufferedOutputStream(
            object : java.io.OutputStream() {
                var totalBytes = 0L
                override fun write(b: Int) { totalBytes++ }
                override fun write(b: ByteArray, off: Int, len: Int) { totalBytes += len }
            },
            LameMp3Encoder.FILE_IO_BUFFER_BYTES
        )

        var interleavedCalls = 0
        var monoCalls = 0
        val fakeFastNativeSink = object : LameMp3Encoder.LameEncodeSink {
            override fun encodeInterleaved(interleavedPcm: ShortArray, samples: Int, mp3Out: ByteArray): Int {
                interleavedCalls++
                // 192 kbps CBR çıktısı benzeri (~544 bayt / 1024 örnek)
                return (samples / 2).coerceAtMost(mp3Out.size)
            }

            override fun encodeMono(monoPcm: ShortArray, samples: Int, mp3Out: ByteArray): Int {
                monoCalls++
                return 0
            }

            override fun flush(mp3Out: ByteArray): Int = 128
            override fun close() = Unit
        }

        val processor = LameMp3Encoder.DirectPcmChunkProcessor(
            chunkSamples = LameMp3Encoder.STREAM_CHUNK_SAMPLES,
            mp3BufferSize = LameMp3Encoder.MP3_BUFFER_SIZE,
            outputStream = devNullOutput,
            sinkProvider = { fakeFastNativeSink }
        )

        val progressEvents = mutableListOf<Int>()
        var lastPercent = -1
        var processedFrames = 0L

        val startNs = System.nanoTime()
        while (processedFrames < totalStereoFrames) {
            val remaining = (totalStereoFrames - processedFrames).toInt()
            val frameSamples = minOf(aacFrameSamples, remaining)
            val frameBytes = frameSamples * 4
            decoderFrame.position(0)
            decoderFrame.limit(frameBytes)
            processor.appendPcmBuffer(decoderFrame, frameBytes, sourceChannels = 2)
            processedFrames += frameSamples

            val percent = ((processedFrames * 100L) / totalStereoFrames).toInt().coerceIn(0, 99)
            if (percent > lastPercent) {
                lastPercent = percent
                progressEvents.add(percent)
            }
        }
        processor.finish()
        progressEvents.add(100)
        processor.close()
        val elapsedMs = (System.nanoTime() - startNs) / 1_000_000.0

        val expectedCalls8192 = ceil(totalStereoFrames.toDouble() / LameMp3Encoder.STREAM_CHUNK_SAMPLES).toInt()
        val legacyCalls1024 = ceil(totalStereoFrames.toDouble() / 1024.0).toInt()

        assertEquals(totalStereoFrames.toLong(), processor.totalSamplesEncoded)
        assertEquals(expectedCalls8192, interleavedCalls)
        assertEquals(0, monoCalls)
        assertTrue("8192 chunks should cut JNI call count by ~8x vs 1024", interleavedCalls * 7 < legacyCalls1024)
        assertEquals((0..100).toList(), progressEvents)
        println(
            "Benchmark 3.5-min (44.1kHz stereo, $totalStereoFrames frames): " +
                "${String.format("%.2f", elapsedMs)} ms | JNI calls: $interleavedCalls (vs $legacyCalls1024 at 1024)"
        )
        // JVM doğrudan bellek aktarım hattı 3.5 dakikalık ses için 2 saniyenin çok altında tamamlanmalıdır
        assertTrue("Direct buffer pipeline took unexpectedly long: $elapsedMs ms", elapsedMs < 2000.0)
    }
}
