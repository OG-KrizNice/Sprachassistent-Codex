package de.kriz.sprachassistent

import android.media.AudioFormat
import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import org.json.JSONObject
import org.vosk.Model
import org.vosk.Recognizer
import java.io.File
import java.io.IOException
import java.nio.ByteOrder

/** Decodes the app's local M4A recording and recognizes it with the installed offline model. */
class LocalSpeechTranscriber {
    suspend fun transcribe(
        audioFile: File,
        modelDirectory: File,
        onStatus: (String) -> Unit
    ): String = withContext(Dispatchers.IO) {
        if (!audioFile.isFile || audioFile.length() == 0L) {
            throw IOException("Die Aufnahme ist leer oder nicht mehr vorhanden.")
        }
        if (!File(modelDirectory, "am/final.mdl").isFile) {
            throw IOException("Das deutsche Offline-Sprachmodell ist noch nicht installiert.")
        }

        onStatus("Aufnahme wird lokal vorbereitet …")
        val extractor = MediaExtractor()
        var codec: MediaCodec? = null
        var model: Model? = null
        var recognizer: Recognizer? = null
        try {
            extractor.setDataSource(audioFile.absolutePath)
            val audioTrack = (0 until extractor.trackCount).firstOrNull { index ->
                extractor.getTrackFormat(index).getString(MediaFormat.KEY_MIME)?.startsWith("audio/") == true
            } ?: throw IOException("In dieser Aufnahme wurde keine Audiospur gefunden.")
            val trackFormat = extractor.getTrackFormat(audioTrack)
            val mime = trackFormat.getString(MediaFormat.KEY_MIME)
                ?: throw IOException("Das Audioformat der Aufnahme ist nicht lesbar.")
            extractor.selectTrack(audioTrack)

            codec = MediaCodec.createDecoderByType(mime)
            trackFormat.setInteger(MediaFormat.KEY_PCM_ENCODING, AudioFormat.ENCODING_PCM_16BIT)
            codec.configure(trackFormat, null, null, 0)
            codec.start()

            model = Model(modelDirectory.absolutePath)

            onStatus("Gespräch wird vollständig offline transkribiert …")
            val transcript = StringBuilder()
            val info = MediaCodec.BufferInfo()
            var inputEnded = false
            var outputEnded = false
            var lastProgressUpdateMs = 0L
            var resampler: PcmResampler? = null
            val durationUs = trackFormat.getLongOrDefault(MediaFormat.KEY_DURATION, 0L)

            while (!outputEnded) {
                coroutineContext.ensureActive()
                if (!inputEnded) {
                    val inputIndex = codec.dequeueInputBuffer(TIMEOUT_US)
                    if (inputIndex >= 0) {
                        val inputBuffer = codec.getInputBuffer(inputIndex)
                            ?: throw IOException("Audio konnte nicht decodiert werden.")
                        val sampleSize = extractor.readSampleData(inputBuffer, 0)
                        if (sampleSize < 0) {
                            codec.queueInputBuffer(
                                inputIndex, 0, 0, 0L, MediaCodec.BUFFER_FLAG_END_OF_STREAM
                            )
                            inputEnded = true
                        } else {
                            codec.queueInputBuffer(inputIndex, 0, sampleSize, extractor.sampleTime, 0)
                            extractor.advance()
                        }
                    }
                }

                when (val outputIndex = codec.dequeueOutputBuffer(info, TIMEOUT_US)) {
                    MediaCodec.INFO_TRY_AGAIN_LATER -> Unit
                    MediaCodec.INFO_OUTPUT_FORMAT_CHANGED -> Unit
                    MediaCodec.INFO_OUTPUT_BUFFERS_CHANGED -> Unit
                    else -> if (outputIndex >= 0) {
                        val outputBuffer = codec.getOutputBuffer(outputIndex)
                        if (outputBuffer != null && info.size > 0) {
                            outputBuffer.position(info.offset)
                            outputBuffer.limit(info.offset + info.size)
                            val bytes = ByteArray(info.size)
                            outputBuffer.get(bytes)
                            val outputFormat = codec.outputFormat
                            val channels = outputFormat.getIntegerOrDefault(
                                MediaFormat.KEY_CHANNEL_COUNT,
                                trackFormat.getIntegerOrDefault(MediaFormat.KEY_CHANNEL_COUNT, 1)
                            )
                            val encoding = outputFormat.getIntegerOrDefault(
                                MediaFormat.KEY_PCM_ENCODING, AudioFormat.ENCODING_PCM_16BIT
                            )
                            if (encoding != AudioFormat.ENCODING_PCM_16BIT) {
                                throw IOException("Das Audio konnte nicht als 16-Bit-PCM decodiert werden.")
                            }
                            val pcmResampler = resampler ?: PcmResampler(
                                outputFormat.getIntegerOrDefault(
                                    MediaFormat.KEY_SAMPLE_RATE,
                                    trackFormat.getIntegerOrDefault(MediaFormat.KEY_SAMPLE_RATE, SPEECH_SAMPLE_RATE)
                                ),
                                SPEECH_SAMPLE_RATE
                            ).also { resampler = it }
                            val active = recognizer ?: Recognizer(
                                requireNotNull(model), SPEECH_SAMPLE_RATE.toFloat()
                            ).also { recognizer = it }
                            val pcm = pcmResampler.convert(monoPcm16(bytes, channels))
                            if (pcm.isNotEmpty() && active.acceptWaveForm(pcm, pcm.size)) {
                                appendText(transcript, active.result)
                            }

                            val now = System.currentTimeMillis()
                            if (durationUs > 0 && now - lastProgressUpdateMs > PROGRESS_UPDATE_MS) {
                                val progress = (info.presentationTimeUs.toDouble() / durationUs)
                                    .coerceIn(0.0, 1.0)
                                onStatus("Offline-Transkription: ${(progress * 100).toInt()} %")
                                lastProgressUpdateMs = now
                            }
                        }
                        outputEnded = (info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0
                        codec.releaseOutputBuffer(outputIndex, false)
                    }
                }
            }
            recognizer?.let { appendText(transcript, it.finalResult) }
            transcript.toString().trim().ifBlank {
                throw IOException("Es wurde kein verständlicher Sprachinhalt erkannt.")
            }
        } catch (error: CancellationException) {
            throw error
        } catch (error: IOException) {
            throw error
        } catch (error: Exception) {
            throw IOException(error.message ?: "Die lokale Spracherkennung ist fehlgeschlagen.", error)
        } finally {
            runCatching { codec?.stop() }
            runCatching { codec?.release() }
            extractor.release()
            runCatching { recognizer?.close() }
            runCatching { model?.close() }
        }
    }

    private fun monoPcm16(bytes: ByteArray, channels: Int): ByteArray {
        if (channels <= 1) return bytes
        val samples = bytes.size / Short.SIZE_BYTES
        val frames = samples / channels
        val mono = ByteArray(frames * Short.SIZE_BYTES)
        val input = java.nio.ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN)
        val output = java.nio.ByteBuffer.wrap(mono).order(ByteOrder.LITTLE_ENDIAN)
        repeat(frames) {
            var sum = 0L
            repeat(channels) { sum += input.short.toInt() }
            output.putShort((sum / channels).toInt().coerceIn(Short.MIN_VALUE.toInt(), Short.MAX_VALUE.toInt()).toShort())
        }
        return mono
    }

    private fun appendText(target: StringBuilder, resultJson: String) {
        val text = JSONObject(resultJson).optString("text").trim()
        if (text.isNotEmpty()) {
            if (target.isNotEmpty()) target.append(' ')
            target.append(text)
        }
    }

    private fun MediaFormat.getIntegerOrDefault(key: String, default: Int): Int =
        if (containsKey(key)) getInteger(key) else default

    private fun MediaFormat.getLongOrDefault(key: String, default: Long): Long =
        if (containsKey(key)) getLong(key) else default

    companion object {
        private const val SPEECH_SAMPLE_RATE = 16_000
        private const val TIMEOUT_US = 10_000L
        private const val PROGRESS_UPDATE_MS = 1_000L
    }
}
