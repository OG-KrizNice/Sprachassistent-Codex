package de.kriz.sprachassistent

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import android.text.Spanned
import android.text.SpannableStringBuilder
import android.util.AtomicFile
import org.json.JSONObject
import java.io.File
import java.io.IOException
import java.security.MessageDigest
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.UUID

internal data class DayNote(
    val richText: String = "",
    val summary: String = "",
    val summarySource: String = ""
) {
    val formattedNote: Spanned get() = decodeNote(richText)
}

internal data class DayAttachment(val file: File, val name: String, val mimeType: String)

internal fun recordingDay(file: File): LocalDate {
    val date = file.nameWithoutExtension.removePrefix("Aufnahme_").take(8)
    return runCatching { LocalDate.parse(date, DateTimeFormatter.BASIC_ISO_DATE) }
        .getOrElse { Instant.ofEpochMilli(file.lastModified()).atZone(ZoneId.systemDefault()).toLocalDate() }
}

internal fun daySource(recordings: List<File>, note: DayNote): String = buildString {
    recordings.forEach { file ->
        val analysis = AnalysisStore.load(file)
        val text = analysis?.transcript.orEmpty()
        if (text.isNotBlank()) {
            val label = file.nameWithoutExtension.substringAfter('_').substringAfter('_').take(6)
            val time = if (label.length == 6 && label.all(Char::isDigit)) {
                "${label.take(2)}:${label.substring(2, 4)}"
            } else file.nameWithoutExtension
            appendLine("Aufnahme $time")
            appendLine(text)
            appendLine()
        }
    }
    val manual = note.formattedNote.toString().trim()
    if (manual.isNotBlank()) {
        appendLine("Eigene Notizen")
        appendLine(manual)
    }
}.trim()

internal fun sourceDigest(recordings: List<File>, source: String): String {
    val digest = MessageDigest.getInstance("SHA-256")
    recordings.forEach { file ->
        digest.update(file.name.toByteArray())
        digest.update(0.toByte())
    }
    digest.update(source.toByteArray())
    return digest.digest().joinToString("") { "%02x".format(it) }
}

internal class DayStore(private val context: Context) {
    private val root = File(context.filesDir, "days")

    fun dates(): List<LocalDate> = root.listFiles().orEmpty().filter(File::isDirectory).mapNotNull {
        runCatching { LocalDate.parse(it.name) }.getOrNull()
    }

    fun load(date: LocalDate): DayNote = synchronized(noteLock) {
        val file = AtomicFile(noteFile(date))
        val json = try {
            JSONObject(file.readFully().toString(Charsets.UTF_8))
        } catch (_: java.io.FileNotFoundException) {
            return@synchronized DayNote()
        }
        DayNote(json.optString("richText"), json.optString("summary"), json.optString("summarySource"))
    }

    fun update(date: LocalDate, change: (DayNote) -> DayNote): DayNote = synchronized(noteLock) {
        val updated = change(load(date))
        val target = noteFile(date)
        ensureDirectory(checkNotNull(target.parentFile))
        val json = JSONObject().put("richText", updated.richText)
            .put("summary", updated.summary).put("summarySource", updated.summarySource)
        val file = AtomicFile(target)
        val output = file.startWrite()
        try {
            output.write(json.toString().toByteArray())
            file.finishWrite(output)
        } catch (error: Exception) {
            file.failWrite(output)
            throw error
        }
        updated
    }

    fun appendManualText(date: LocalDate, text: String): DayNote {
        val entry = text.trim()
        require(entry.isNotEmpty()) { "Bitte gib zuerst Text ein." }
        return update(date) { current ->
            val merged = SpannableStringBuilder(current.formattedNote)
            if (merged.isNotEmpty()) merged.append("\n\n")
            merged.append(entry)
            current.copy(richText = encodeNote(merged))
        }
    }

    fun attachments(date: LocalDate): List<DayAttachment> =
        attachmentRoot(date).listFiles().orEmpty().filter { it.isDirectory && !it.name.startsWith(".") }
            .sortedBy { it.lastModified() }.mapNotNull { directory ->
                runCatching {
                    val json = JSONObject(File(directory, "info.json").readText())
                    val name = json.getString("name")
                    val file = File(directory, "data/$name")
                    if (file.isFile) DayAttachment(file, name, json.getString("mime")) else null
                }.getOrNull()
            }

    fun importAttachment(date: LocalDate, uri: Uri) {
        val resolver = context.contentResolver
        val displayName = resolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)
            ?.use { if (it.moveToFirst()) it.getString(0) else null }
        val name = displayName.orEmpty().replace(Regex("""[\p{Cntrl}/\\]"""), "_")
            .trim().trim('.').takeLast(78).ifBlank { "Datei" }
        val mime = resolver.getType(uri)
            ?: android.webkit.MimeTypeMap.getSingleton().getMimeTypeFromExtension(name.substringAfterLast('.', "").lowercase())
            ?: "application/octet-stream"
        val id = UUID.randomUUID().toString()
        val parent = attachmentRoot(date)
        val staging = File(parent, ".$id")
        try {
            ensureDirectory(File(staging, "data"))
            val input = resolver.openInputStream(uri) ?: throw IOException("Datei kann nicht gelesen werden.")
            input.use { data -> File(staging, "data/$name").outputStream().use { data.copyTo(it) } }
            File(staging, "info.json").writeText(JSONObject().put("name", name).put("mime", mime).toString())
            if (!staging.renameTo(File(parent, id))) throw IOException("Datei konnte nicht gespeichert werden.")
        } finally {
            staging.deleteRecursively()
        }
    }

    fun deleteAttachment(attachment: DayAttachment) {
        val directory = checkNotNull(attachment.file.parentFile?.parentFile)
        if (!directory.deleteRecursively()) throw IOException("Datei konnte nicht entfernt werden.")
    }

    private companion object { val noteLock = Any() }

    private fun noteFile(date: LocalDate) = File(File(root, date.toString()), "note.json")
    private fun attachmentRoot(date: LocalDate) = File(File(root, date.toString()), "attachments")

    private fun ensureDirectory(directory: File) {
        if (!directory.isDirectory && !directory.mkdirs() && !directory.isDirectory) {
            throw IOException("Ordner konnte nicht angelegt werden.")
        }
    }
}
