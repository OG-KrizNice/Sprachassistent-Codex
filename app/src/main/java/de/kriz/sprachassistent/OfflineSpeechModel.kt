package de.kriz.sprachassistent

import android.content.Context
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.job
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.util.concurrent.TimeUnit
import java.util.zip.ZipInputStream

/** Installs the German Vosk model into app-private storage for fully offline inference. */
class OfflineSpeechModel(context: Context) {
    private val appContext = context.applicationContext
    private val client = OkHttpClient.Builder()
        .connectTimeout(30, TimeUnit.SECONDS)
        .readTimeout(0, TimeUnit.MILLISECONDS)
        .build()

    val modelDirectory: File
        get() = File(File(appContext.filesDir, "speech-models"), MODEL_DIRECTORY_NAME)

    val isInstalled: Boolean
        get() = File(modelDirectory, "am/final.mdl").isFile &&
            File(modelDirectory, "conf/model.conf").isFile

    suspend fun ensureInstalled(onProgress: (downloaded: Long, total: Long) -> Unit): File =
        withContext(Dispatchers.IO) {
            if (isInstalled) return@withContext modelDirectory

            val parent = modelDirectory.parentFile
                ?: throw IOException("Der Ordner für das deutsche Sprachmodell ist nicht verfügbar.")
            if (!parent.exists() && !parent.mkdirs()) {
                throw IOException("Der Ordner für das deutsche Sprachmodell konnte nicht erstellt werden.")
            }
            val archive = File(parent, "$MODEL_DIRECTORY_NAME.zip.part")
            val temporaryDirectory = File(parent, "$MODEL_DIRECTORY_NAME.tmp")
            archive.delete()
            temporaryDirectory.deleteRecursively()

            val request = Request.Builder().url(MODEL_URL).build()
            val call = client.newCall(request)
            val context = currentCoroutineContext()
            context.job.invokeOnCompletion { if (!context.job.isActive) call.cancel() }

            try {
                call.execute().use { response ->
                    if (!response.isSuccessful) {
                        throw IOException("Das deutsche Sprachmodell konnte nicht geladen werden (HTTP ${response.code}).")
                    }
                    val body = response.body ?: throw IOException("Der Modelldownload war leer.")
                    val total = body.contentLength()
                    var downloaded = 0L
                    onProgress(0L, total)
                    body.byteStream().use { input ->
                        FileOutputStream(archive).use { output ->
                            val buffer = ByteArray(DEFAULT_BUFFER_SIZE * 8)
                            while (true) {
                                context.ensureActive()
                                val count = input.read(buffer)
                                if (count < 0) break
                                output.write(buffer, 0, count)
                                downloaded += count
                                onProgress(downloaded, total)
                            }
                            output.fd.sync()
                        }
                    }
                    if (downloaded == 0L || (total > 0 && downloaded != total)) {
                        throw IOException("Der Modelldownload ist unvollständig. Bitte starte die Auswertung erneut.")
                    }
                }

                extractSafely(archive, temporaryDirectory, context)
                val extractedModel = temporaryDirectory.listFiles()
                    ?.firstOrNull { it.isDirectory && File(it, "am/final.mdl").isFile }
                    ?: throw IOException("Das heruntergeladene Archiv enthält kein gültiges deutsches Sprachmodell.")
                if (!File(extractedModel, "conf/model.conf").isFile) {
                    throw IOException("Das deutsche Sprachmodell ist unvollständig.")
                }
                modelDirectory.deleteRecursively()
                if (!extractedModel.renameTo(modelDirectory)) {
                    throw IOException("Das Sprachmodell konnte nicht im App-Speicher installiert werden.")
                }
                modelDirectory
            } finally {
                archive.delete()
                temporaryDirectory.deleteRecursively()
            }
        }

    private fun extractSafely(archive: File, destination: File, context: kotlin.coroutines.CoroutineContext) {
        if (!destination.mkdirs()) throw IOException("Temporärer Modellordner konnte nicht erstellt werden.")
        var extractedBytes = 0L
        ZipInputStream(archive.inputStream().buffered()).use { zip ->
            while (true) {
                context.ensureActive()
                val entry = zip.nextEntry ?: break
                val output = File(destination, entry.name)
                val canonicalDestination = destination.canonicalFile
                if (output.canonicalFile != canonicalDestination &&
                    !output.canonicalFile.path.startsWith(canonicalDestination.path + File.separator)
                ) {
                    throw IOException("Das Sprachmodellarchiv enthält einen ungültigen Dateipfad.")
                }
                if (entry.isDirectory) {
                    if (!output.exists() && !output.mkdirs()) {
                        throw IOException("Ein Ordner des Sprachmodells konnte nicht erstellt werden.")
                    }
                } else {
                    output.parentFile?.let { if (!it.exists() && !it.mkdirs()) throw IOException("Modelldatei konnte nicht gespeichert werden.") }
                    FileOutputStream(output).use { stream ->
                        val buffer = ByteArray(DEFAULT_BUFFER_SIZE * 8)
                        while (true) {
                            context.ensureActive()
                            val count = zip.read(buffer)
                            if (count < 0) break
                            extractedBytes += count
                            if (extractedBytes > MAX_EXTRACTED_BYTES) {
                                throw IOException("Das Sprachmodellarchiv ist unerwartet groß.")
                            }
                            stream.write(buffer, 0, count)
                        }
                    }
                }
                zip.closeEntry()
            }
        }
    }

    companion object {
        const val MODEL_SIZE_LABEL = "ca. 45 MB"
        private const val MODEL_DIRECTORY_NAME = "vosk-model-small-de-0.15"
        private const val MODEL_URL =
            "https://alphacephei.com/vosk/models/vosk-model-small-de-0.15.zip"
        private const val MAX_EXTRACTED_BYTES = 300L * 1024L * 1024L
    }
}
