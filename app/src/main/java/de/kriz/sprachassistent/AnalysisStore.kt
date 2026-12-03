package de.kriz.sprachassistent

import android.util.AtomicFile
import org.json.JSONObject
import java.io.File

data class RecordingAnalysis(
    val transcript: String,
    val summary: String,
    val originalTranscript: String = transcript
)

object AnalysisStore {
    @Synchronized
    fun load(audioFile: File): RecordingAnalysis? = runCatching {
        val json = JSONObject(AtomicFile(sidecar(audioFile)).readFully().toString(Charsets.UTF_8))
        val transcript = json.optString("transcript")
        RecordingAnalysis(transcript, json.optString("summary"), json.optString("originalTranscript", transcript))
    }.getOrNull()

    @Synchronized
    fun save(audioFile: File, analysis: RecordingAnalysis) {
        val target = AtomicFile(sidecar(audioFile))
        val json = JSONObject()
            .put("transcript", analysis.transcript)
            .put("summary", analysis.summary)
            .put("originalTranscript", analysis.originalTranscript)
        val output = target.startWrite()
        try {
            output.write(json.toString().toByteArray())
            target.finishWrite(output)
        } catch (error: Exception) {
            target.failWrite(output)
            throw error
        }
    }

    @Synchronized
    fun delete(audioFile: File) {
        AtomicFile(sidecar(audioFile)).delete()
    }

    private fun sidecar(audioFile: File) = File(audioFile.parentFile, "${audioFile.nameWithoutExtension}.analysis.json")
}
