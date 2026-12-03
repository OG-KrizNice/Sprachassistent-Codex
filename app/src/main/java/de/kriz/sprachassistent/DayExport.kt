package de.kriz.sprachassistent

import android.content.ClipData
import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.graphics.pdf.PdfDocument
import android.text.Layout
import android.text.SpannableStringBuilder
import android.text.TextPaint
import android.text.style.StyleSpan
import androidx.core.content.FileProvider
import java.io.File
import java.io.OutputStream
import java.time.LocalDate
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

internal class DayExport(
    val date: LocalDate,
    private val note: DayNote,
    private val recordings: List<File>,
    private val attachments: List<DayAttachment>
) {
    val title = "Tagesübersicht · ${date.format(java.time.format.DateTimeFormatter.ofPattern("dd.MM.yyyy"))}"
    private val input = daySource(recordings, note)
    private val summaryCurrent = note.summarySource == sourceDigest(recordings, input)
    private val missing = recordings.count { AnalysisStore.load(it)?.transcript.isNullOrBlank() }

    val text: String
        get() = document().toString()

    private fun document(): CharSequence = SpannableStringBuilder().apply {
        fun heading(value: String) {
            val start = length
            append(value).append("\n")
            setSpan(StyleSpan(android.graphics.Typeface.BOLD), start, length, android.text.Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
        }
        heading(title)
        if (note.summary.isNotBlank()) {
            append("\n")
            heading(if (summaryCurrent) "Zusammenfassung" else "Zusammenfassung (älterer Stand)")
            append(note.summary).append("\n")
        }
        if (note.formattedNote.isNotBlank()) {
            append("\n")
            heading("Eigene Notizen")
            append(note.formattedNote).append("\n")
        }
        if (note.summary.isBlank() || !summaryCurrent) {
            val transcriptsOnly = daySource(recordings, DayNote())
            if (transcriptsOnly.isNotBlank()) {
                append("\n")
                heading("Transkripte")
                append(transcriptsOnly).append("\n")
            }
        }
        if (attachments.isNotEmpty()) {
            append("\n")
            heading("Anhänge")
            attachments.forEach { append("• ").append(it.name).append("\n") }
        }
        if (recordings.isNotEmpty()) {
            append("\n")
            heading("Aufnahmen")
            if (missing > 0) append("$missing Aufnahme(n) ohne Transkript.\n")
            recordings.forEach { append("• ").append(it.name).append("\n") }
        }
    }

    fun writePdf(output: OutputStream) {
        val content = document()
        val paint = TextPaint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.BLACK
            textSize = 11f
        }
        val layout = android.text.StaticLayout.Builder.obtain(content, 0, content.length, paint, 515)
            .setAlignment(Layout.Alignment.ALIGN_NORMAL).setLineSpacing(2f, 1f).build()
        val pdf = PdfDocument()
        try {
            var firstLine = 0
            var pageNumber = 1
            while (firstLine < layout.lineCount) {
                val top = layout.getLineTop(firstLine)
                var endLine = firstLine + 1
                while (endLine < layout.lineCount && layout.getLineTop(endLine + 1) - top <= 762) endLine++
                val page = pdf.startPage(PdfDocument.PageInfo.Builder(595, 842, pageNumber++).create())
                page.canvas.translate(40f, 40f)
                page.canvas.clipRect(0, 0, 515, layout.getLineTop(endLine) - top)
                page.canvas.translate(0f, -top.toFloat())
                layout.draw(page.canvas)
                pdf.finishPage(page)
                firstLine = endLine
            }
            pdf.writeTo(output)
        } finally {
            pdf.close()
        }
    }

    fun writeZip(output: OutputStream) {
        ZipOutputStream(output).use { zip ->
            fun entry(name: String, write: () -> Unit) {
                zip.putNextEntry(ZipEntry(name))
                write()
                zip.closeEntry()
            }
            entry("Tagesuebersicht.pdf") { writePdf(zip) }
            entry("Tagesuebersicht.txt") { zip.write(text.toByteArray()) }
            val transcripts = daySource(recordings, DayNote())
            if (transcripts.isNotBlank()) entry("Transkripte.txt") { zip.write(transcripts.toByteArray()) }
            recordings.forEach { file -> entry("Audio/${file.name}") { file.inputStream().use { it.copyTo(zip) } } }
            attachments.forEachIndexed { index, attachment ->
                entry("Anhaenge/${index + 1}-${attachment.name}") { attachment.file.inputStream().use { it.copyTo(zip) } }
            }
        }
    }

    fun createShareFile(context: Context, kind: DayShare): File {
        val parent = File(context.cacheDir, "day-exports")
        val cutoff = System.currentTimeMillis() - 24 * 60 * 60 * 1000L
        parent.listFiles().orEmpty().filter { it.lastModified() < cutoff }.forEach { it.deleteRecursively() }
        val directory = File(parent, java.util.UUID.randomUUID().toString())
        check(directory.mkdirs()) { "Exportordner konnte nicht angelegt werden." }
        val file = File(directory, "Tagesuebersicht-$date.${kind.extension}")
        try {
            file.outputStream().use { output ->
                when (kind) {
                    DayShare.PDF -> writePdf(output)
                    DayShare.ZIP -> writeZip(output)
                    DayShare.TXT -> output.write(text.toByteArray())
                }
            }
            directory.setLastModified(System.currentTimeMillis())
            return file
        } catch (error: Exception) {
            directory.deleteRecursively()
            throw error
        }
    }
}

internal enum class DayShare(val mime: String, val extension: String) {
    PDF("application/pdf", "pdf"),
    ZIP("application/zip", "zip"),
    TXT("text/plain", "txt")
}

internal fun shareDay(context: Context, title: String, text: String? = null, file: File? = null, mime: String = "text/plain") {
    val intent = Intent(Intent.ACTION_SEND).apply {
        type = mime
        putExtra(Intent.EXTRA_SUBJECT, title)
        if (text != null) putExtra(Intent.EXTRA_TEXT, text)
        if (file != null) {
            val uri = FileProvider.getUriForFile(context, "${context.packageName}.files", file)
            putExtra(Intent.EXTRA_STREAM, uri)
            clipData = ClipData.newRawUri(file.name, uri)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
    }
    context.startActivity(Intent.createChooser(intent, "Tagesübersicht teilen"))
}

internal fun openAttachment(context: Context, attachment: DayAttachment) {
    val uri = FileProvider.getUriForFile(context, "${context.packageName}.files", attachment.file)
    val intent = Intent(Intent.ACTION_VIEW).apply {
        setDataAndType(uri, attachment.mimeType)
        addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    }
    context.startActivity(intent)
}
