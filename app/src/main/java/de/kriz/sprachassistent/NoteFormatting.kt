package de.kriz.sprachassistent

import android.graphics.Color
import android.graphics.Typeface
import android.text.Editable
import android.text.Spannable
import android.text.SpannableString
import android.text.Spanned
import android.text.TextPaint
import android.text.style.AbsoluteSizeSpan
import android.text.style.BackgroundColorSpan
import android.text.style.CharacterStyle
import android.text.style.ForegroundColorSpan
import android.text.style.StyleSpan
import android.text.style.TypefaceSpan
import android.text.style.UnderlineSpan
import org.json.JSONArray
import org.json.JSONObject

internal fun applyNoteStyle(text: Editable, replacement: CharacterStyle, start: Int, end: Int) {
    clearNoteStyle(text, start, end) {
        val style = it.underlying
        when (replacement) {
            is ForegroundColorSpan -> style is ForegroundColorSpan
            is BackgroundColorSpan -> style is BackgroundColorSpan
            else -> style.javaClass == replacement.javaClass
        }
    }
    val apply = when (replacement) {
        is StyleSpan -> replacement.style != Typeface.NORMAL
        is BackgroundColorSpan -> replacement.backgroundColor != Color.TRANSPARENT
        is ForegroundColorSpan -> replacement.foregroundColor != Color.TRANSPARENT
        else -> true
    }
    if (apply) setStyle(text, replacement, start, end, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
}

internal fun clearNoteStyle(
    text: Editable, start: Int, end: Int,
    matches: (CharacterStyle) -> Boolean = { it.isNoteStyle() }
) {
    val flags = Spanned.SPAN_EXCLUSIVE_EXCLUSIVE
    text.getSpans(start, end, CharacterStyle::class.java).filter {
        matches(it) && text.getSpanStart(it) < end && text.getSpanEnd(it) > start
    }.forEach { old ->
        val oldStart = text.getSpanStart(old)
        val oldEnd = text.getSpanEnd(old)
        text.removeSpan(old)
        if (oldStart < start) setStyle(text, old.underlying, oldStart, start, flags)
        if (oldEnd > end) setStyle(text, old.underlying, end, oldEnd, flags)
    }
}

private fun CharacterStyle.isNoteStyle(): Boolean = when (underlying) {
    is StyleSpan, is UnderlineSpan, is TypefaceSpan, is AbsoluteSizeSpan,
    is ForegroundColorSpan, is BackgroundColorSpan -> true
    else -> false
}

private fun setStyle(text: Spannable, style: CharacterStyle, start: Int, end: Int, flags: Int) {
    val copy = when (style) {
        is StyleSpan -> StyleSpan(style.style)
        is UnderlineSpan -> UnderlineSpan()
        is TypefaceSpan -> TypefaceSpan(style.family)
        is AbsoluteSizeSpan -> AbsoluteSizeSpan(style.size, style.dip)
        is NoteForegroundSpan -> NoteForegroundSpan(style.foregroundColor, style.display)
        is NoteMarkerSpan -> NoteMarkerSpan(style.backgroundColor, style.display)
        is ForegroundColorSpan -> ForegroundColorSpan(style.foregroundColor)
        is BackgroundColorSpan -> BackgroundColorSpan(style.backgroundColor)
        else -> return
    }
    text.setSpan(copy, start, end, flags)
}

// Keep the saved colors stable for exports while drawing a suitable variant in dark mode.
internal class NoteForegroundSpan(color: Int, val display: Int) : ForegroundColorSpan(color) {
    override fun updateDrawState(paint: TextPaint) {
        paint.color = display
    }
}

internal class NoteMarkerSpan(color: Int, val display: Int) : BackgroundColorSpan(color) {
    override fun updateDrawState(paint: TextPaint) {
        paint.bgColor = display
    }
}

internal fun encodeNote(text: Spanned): String {
    val spans = JSONArray()
    text.getSpans(0, text.length, CharacterStyle::class.java).forEach { span ->
        val item = JSONObject()
            .put("start", text.getSpanStart(span)).put("end", text.getSpanEnd(span))
        when (span) {
            is StyleSpan -> item.put("style", span.style)
            is UnderlineSpan -> item.put("underline", true)
            is TypefaceSpan -> item.put("family", span.family)
            is AbsoluteSizeSpan -> item.put("size", span.size)
            is ForegroundColorSpan -> item.put("color", span.foregroundColor)
            is BackgroundColorSpan -> item.put("highlight", span.backgroundColor)
            else -> return@forEach
        }
        spans.put(item)
    }
    return JSONObject().put("text", text.toString()).put("spans", spans).toString()
}

internal fun decodeNote(encoded: String): Spanned {
    if (encoded.isBlank()) return SpannableString("")
    val document = JSONObject(encoded)
    val text = SpannableString(document.getString("text"))
    val spans = document.getJSONArray("spans")
    repeat(spans.length()) { index ->
        val item = spans.getJSONObject(index)
        val start = item.getInt("start")
        val end = item.getInt("end")
        if (start !in 0 until end || end > text.length) return@repeat
        val span = when {
            item.has("style") -> StyleSpan(item.getInt("style"))
            item.has("underline") -> UnderlineSpan()
            item.has("family") -> TypefaceSpan(item.getString("family"))
            item.has("size") -> AbsoluteSizeSpan(item.getInt("size"), true)
            item.has("color") -> ForegroundColorSpan(item.getInt("color"))
            item.has("highlight") -> BackgroundColorSpan(item.getInt("highlight"))
            else -> return@repeat
        }
        text.setSpan(span, start, end, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
    }
    return text
}
