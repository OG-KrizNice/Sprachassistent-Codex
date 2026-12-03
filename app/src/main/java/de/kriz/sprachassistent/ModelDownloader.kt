package de.kriz.sprachassistent

import android.content.Context
import android.os.SystemClock
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlin.coroutines.resumeWithException
import kotlin.coroutines.resume
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.util.concurrent.TimeUnit

internal class ModelDownloader(context: Context) {
    private val appContext = context.applicationContext
    private val client = OkHttpClient.Builder()
        .connectTimeout(30, TimeUnit.SECONDS)
        .readTimeout(30, TimeUnit.SECONDS)
        .build()

    val modelFile: File
        get() = File(File(appContext.filesDir, "models"), MODEL_FILENAME)

    val isInstalled: Boolean
        get() = modelFile.isFile && modelFile.length() >= MINIMUM_VALID_MODEL_BYTES

    val partialBytes: Long get() = File(modelFile.parentFile, "$MODEL_FILENAME.part").length()

    suspend fun download(onProgress: (ModelTransfer) -> Unit): File = withContext(Dispatchers.IO) {
        val request = Request.Builder().url(MODEL_URL)
        val offset = partialBytes
        if (offset > 0) request.header("Range", "bytes=$offset-")
        val call = client.newCall(request.build())
        suspendCancellableCoroutine { continuation ->
            continuation.invokeOnCancellation { call.cancel() }
            try {
                val file = receive(call, offset, { continuation.isActive }, onProgress)
                continuation.resume(file)
            } catch (error: Exception) {
                if (continuation.isActive) continuation.resumeWithException(error)
            }
        }
    }

    private fun receive(
        call: okhttp3.Call,
        offset: Long,
        isActive: () -> Boolean,
        onProgress: (ModelTransfer) -> Unit
    ): File {
        val directory = modelFile.parentFile ?: throw IOException("Modellordner konnte nicht erstellt werden.")
        if (!directory.exists() && !directory.mkdirs()) throw IOException("Modellordner konnte nicht erstellt werden.")
        if (isInstalled) return modelFile

        val partialFile = File(directory, "$MODEL_FILENAME.part")
        call.execute().use { response ->
            val range = response.header("Content-Range")
            if (response.code == 416 && offset >= MINIMUM_VALID_MODEL_BYTES && range == "bytes */$offset") {
                return finalizeModel(partialFile)
            }
            if (!response.isSuccessful) throw IOException("Modelldownload fehlgeschlagen (HTTP ${response.code}).")
            val body = response.body ?: throw IOException("Der Download hat keine Modelldaten geliefert.")
            val append = response.code == 206
            val matchedRange = range?.let { CONTENT_RANGE.matchEntire(it) }
            val totalFromRange = matchedRange?.groupValues?.get(3)?.toLongOrNull()
            if (append && (matchedRange?.groupValues?.get(1)?.toLongOrNull() != offset ||
                    totalFromRange == null || totalFromRange <= offset)) {
                throw IOException("Der Server hat einen ungültigen Downloadbereich geliefert.")
            }
            val initialBytes = if (append) offset else 0L
            val responseLength = body.contentLength()
            val total = totalFromRange ?: if (responseLength >= 0) initialBytes + responseLength else -1L
            var downloaded = initialBytes
            var sampledBytes = initialBytes
            var sampledAt = SystemClock.elapsedRealtime()
            var speed: Long? = null
            onProgress(ModelTransfer(downloaded, total))
            body.byteStream().use { input ->
                FileOutputStream(partialFile, append).use { output ->
                    val buffer = ByteArray(DEFAULT_BUFFER_SIZE * 8)
                    while (isActive()) {
                        val count = input.read(buffer)
                        if (count < 0) break
                        output.write(buffer, 0, count)
                        downloaded += count
                        val now = SystemClock.elapsedRealtime()
                        val elapsed = now - sampledAt
                        if (elapsed >= 1000L) {
                            speed = (downloaded - sampledBytes) * 1000L / elapsed
                            onProgress(ModelTransfer(downloaded, total, speed))
                            sampledBytes = downloaded
                            sampledAt = now
                        }
                    }
                    if (!isActive()) throw kotlinx.coroutines.CancellationException()
                    output.fd.sync()
                }
            }
            onProgress(ModelTransfer(downloaded, total, speed))

            if (total > 0 && partialFile.length() != total) {
                throw IOException("Der Download ist unvollständig. Beim nächsten Versuch wird er fortgesetzt.")
            }
            if (!isActive()) throw kotlinx.coroutines.CancellationException()
            return finalizeModel(partialFile)
        }
    }

    private fun finalizeModel(partialFile: File): File {
        if (partialFile.length() < MINIMUM_VALID_MODEL_BYTES) {
            partialFile.delete()
            throw IOException("Die heruntergeladene Datei ist zu klein. Bitte starte den Download erneut.")
        }
        if (!partialFile.renameTo(modelFile)) throw IOException("Das fertige Modell konnte nicht gespeichert werden.")
        return modelFile
    }

    companion object {
        const val MODEL_SIZE_LABEL = "3,66 GB"
        private const val MODEL_FILENAME = "gemma-4-E4B-it.litertlm"
        private const val MODEL_URL =
            "https://huggingface.co/litert-community/gemma-4-E4B-it-litert-lm/resolve/main/gemma-4-E4B-it.litertlm"
        private const val MINIMUM_VALID_MODEL_BYTES = 3_000_000_000L
        private val CONTENT_RANGE = Regex("""bytes (\d+)-(\d+)/(\d+)""")
    }
}

internal data class ModelTransfer(val downloaded: Long, val total: Long, val bytesPerSecond: Long? = null) {
    val progress: Float? get() = if (total > 0) (downloaded.toDouble() / total).toFloat().coerceIn(0f, 1f) else null
    val amount: String get() = if (total > 0) "${formatBytes(downloaded)} von ${formatBytes(total)}" else formatBytes(downloaded)
    val speed: String get() = bytesPerSecond?.let { "${formatBytes(it)}/s" } ?: "Tempo wird ermittelt"

    private fun formatBytes(bytes: Long): String {
        val (value, unit) = when {
            bytes >= 1_000_000_000L -> bytes / 1_000_000_000.0 to "GB"
            bytes >= 1_000_000L -> bytes / 1_000_000.0 to "MB"
            else -> bytes / 1000.0 to "kB"
        }
        return String.format(java.util.Locale.GERMANY, "%.2f %s", value, unit)
    }
}
