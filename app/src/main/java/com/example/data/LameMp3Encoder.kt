package com.example.data

import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import android.util.Log
import com.naman14.androidlame.AndroidLame
import com.naman14.androidlame.LameBuilder
import java.io.File
import java.io.FileOutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder

/**
 * MediaExtractor + MediaCodec ile çözdüğü ses verisini TAndroidLame kullanarak MP3'e dönüştüren kodlayıcı.
 */
object LameMp3Encoder {
    private const val TAG = "LameMp3Encoder"

    /**
     * Kaynak ses dosyasını (M4A/WebM) PCM'e çözüp belirtilen bit hızında MP3 dosyasına kodlar.
     * Başarılıysa ve çıktı dosyası boyutu > 0 ise true döner.
     */
    fun convertToMp3(
        inputFile: File,
        outputMp3File: File,
        targetBitrateKbps: Int
    ): Boolean {
        val extractor = MediaExtractor()
        var codec: MediaCodec? = null
        var androidLame: AndroidLame? = null
        var fos: FileOutputStream? = null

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

            codec = MediaCodec.createDecoderByType(mime).apply {
                configure(inputFormat, null, null, 0)
                start()
            }

            if (outputMp3File.exists()) outputMp3File.delete()
            fos = FileOutputStream(outputMp3File)

            fun initLame(sr: Int, ch: Int): AndroidLame {
                val safeCh = ch.coerceIn(1, 2)
                return LameBuilder()
                    .setInSampleRate(sr)
                    .setOutSampleRate(sr)
                    .setOutChannels(safeCh)
                    .setOutBitrate(targetBitrateKbps)
                    .setQuality(2)
                    .build()
            }

            val bufferInfo = MediaCodec.BufferInfo()
            var isInputEos = false
            var isOutputEos = false
            var mp3Buffer = ByteArray(16384)

            while (!isOutputEos) {
                if (!isInputEos) {
                    val inputIndex = codec.dequeueInputBuffer(10_000L)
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

                val outputIndex = codec.dequeueOutputBuffer(bufferInfo, 10_000L)
                if (outputIndex >= 0) {
                    val outputBuffer = codec.getOutputBuffer(outputIndex)
                    if (outputBuffer != null && bufferInfo.size > 0) {
                        if (androidLame == null) {
                            androidLame = initLame(sampleRate, channelCount)
                        }

                        val pcmBytes = ByteArray(bufferInfo.size)
                        outputBuffer.position(bufferInfo.offset)
                        outputBuffer.get(pcmBytes)

                        val shortCount = pcmBytes.size / 2
                        val pcmShorts = ShortArray(shortCount)
                        ByteBuffer.wrap(pcmBytes)
                            .order(ByteOrder.LITTLE_ENDIAN)
                            .asShortBuffer()
                            .get(pcmShorts)

                        val neededMp3Size = (7200 + shortCount * 1.25).toInt()
                        if (mp3Buffer.size < neededMp3Size) {
                            mp3Buffer = ByteArray(neededMp3Size)
                        }

                        val encodedBytes = if (channelCount >= 2) {
                            val samplesPerChannel = shortCount / channelCount
                            val left = ShortArray(samplesPerChannel)
                            val right = ShortArray(samplesPerChannel)
                            for (i in 0 until samplesPerChannel) {
                                left[i] = pcmShorts[i * channelCount]
                                right[i] = pcmShorts[i * channelCount + 1]
                            }
                            androidLame!!.encode(left, right, samplesPerChannel, mp3Buffer)
                        } else {
                            androidLame!!.encode(pcmShorts, pcmShorts, shortCount, mp3Buffer)
                        }
                        if (encodedBytes > 0) {
                            fos.write(mp3Buffer, 0, encodedBytes)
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

            if (androidLame != null) {
                val flushed = androidLame!!.flush(mp3Buffer)
                if (flushed > 0) {
                    fos.write(mp3Buffer, 0, flushed)
                }
            }
            fos.flush()

            outputMp3File.exists() && outputMp3File.length() > 0L
        } catch (e: Throwable) {
            Log.e(TAG, "LAME MP3 kodlama hatası: ${e.message}", e)
            false
        } finally {
            runCatching { fos?.close() }
            runCatching { androidLame?.close() }
            runCatching { codec?.stop() }
            runCatching { codec?.release() }
            runCatching { extractor.release() }
        }
    }
}
