package de.kriz.sprachassistent

import android.graphics.Color
import android.graphics.Typeface
import android.text.Editable
import android.text.SpannableString
import android.text.Spanned
import android.text.style.BackgroundColorSpan
import android.text.style.CharacterStyle
import android.text.style.ForegroundColorSpan
import android.text.style.StyleSpan
import android.text.style.TypefaceSpan
import android.text.style.UnderlineSpan
import android.view.Gravity
import android.widget.EditText
import android.widget.TextView
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.DialogProperties
import androidx.core.widget.doAfterTextChanged

@Composable
internal fun FormattedDayNote(richText: String) {
    val color = MaterialTheme.colorScheme.onSurface.toArgb()
    val dark = MaterialTheme.colorScheme.surface.luminance() < 0.3f
    val parsed = remember(richText, dark, color) { styledNote(richText, dark, color) }
    AndroidView(
        factory = { TextView(it).apply { setTextIsSelectable(true); textSize = 16f } },
        update = { it.text = parsed; it.setTextColor(color) },
        modifier = Modifier.fillMaxWidth()
    )
}

private enum class EditorTool(val label: String) {
    FORMAT(tr(R.string.ui_format)), FONT(tr(R.string.ui_schrift)), TEXT(tr(R.string.ui_textfarbe)), HIGHLIGHT(tr(R.string.ui_textmarker))
}

@Composable
internal fun DayNoteEditor(richText: String, onClose: () -> Unit, onSave: (String) -> Unit) {
    val colors = MaterialTheme.colorScheme
    val dark = colors.surface.luminance() < 0.3f
    val textColor = colors.onSurface.toArgb()
    val hintColor = colors.onSurfaceVariant.toArgb()
    var editor by remember { mutableStateOf<EditText?>(null) }
    var selected by remember { mutableStateOf<EditorTool?>(null) }
    var selection by remember { mutableStateOf<IntRange?>(null) }
    var message by remember { mutableStateOf(tr(R.string.ui_text_auswahlen_und_dann_ein_werkzeug_antippen)) }

    fun format(change: (Editable, Int, Int) -> Unit) {
        val field = editor ?: return
        val currentStart = minOf(field.selectionStart, field.selectionEnd)
        val currentEnd = maxOf(field.selectionStart, field.selectionEnd)
        val range = if (currentStart >= 0 && currentEnd > currentStart) currentStart until currentEnd
        else selection ?: return
        val start = range.first
        val end = range.last + 1
        if (start !in 0 until end || end > field.length() || field.text.isBlank()) {
            message = tr(R.string.ui_bitte_den_textabschnitt_erneut_markieren)
            return
        }
        change(field.text, start, end)
        selection = range
        field.setSelection(start, end)
        message = tr(R.string.ui_formatierung_angewendet)
    }

    fun apply(span: CharacterStyle) = format { text, start, end ->
        applyNoteStyle(text, span, start, end)
    }

    AlertDialog(
        onDismissRequest = onClose,
        modifier = Modifier.padding(horizontal = 16.dp).widthIn(max = 560.dp).fillMaxWidth(),
        properties = DialogProperties(usePlatformDefaultWidth = false),
        title = { Text(tr(R.string.ui_notiz_bearbeiten)) },
        text = {
            Column(
                Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Surface(
                    shape = MaterialTheme.shapes.medium,
                    color = colors.background,
                    border = BorderStroke(1.dp, colors.outlineVariant)
                ) {
                    AndroidView(
                        factory = { context ->
                            EditText(context).apply {
                                id = android.R.id.edit
                                gravity = Gravity.TOP or Gravity.START
                                textSize = 16f
                                setTextColor(textColor)
                                setHintTextColor(hintColor)
                                background = null
                                val inset = (12 * resources.displayMetrics.density).toInt()
                                setPadding(inset, inset, inset, inset)
                                minLines = 4
                                maxLines = 8
                                inputType = android.text.InputType.TYPE_CLASS_TEXT or
                                    android.text.InputType.TYPE_TEXT_FLAG_MULTI_LINE or
                                    android.text.InputType.TYPE_TEXT_FLAG_CAP_SENTENCES
                                hint = tr(R.string.ui_deine_notiz)
                                setText(styledNote(richText, dark, textColor), TextView.BufferType.EDITABLE)
                                doAfterTextChanged {
                                    selection = null
                                    selected = null
                                    message = tr(R.string.ui_text_auswahlen_und_dann_ein_werkzeug_antippen)
                                }
                                editor = this
                            }
                        },
                        modifier = Modifier.fillMaxWidth().heightIn(min = 132.dp, max = 224.dp)
                    )
                }
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    EditorTool.entries.forEach { tool ->
                        FilterChip(
                            selected = selected == tool,
                            onClick = {
                                if (selected == tool) {
                                    selected = null
                                } else {
                                    val field = editor
                                    val start = minOf(field?.selectionStart ?: -1, field?.selectionEnd ?: -1)
                                    val end = maxOf(field?.selectionStart ?: -1, field?.selectionEnd ?: -1)
                                    if (start >= 0 && start < end) {
                                        selection = start until end
                                        selected = tool
                                        message = tr(R.string.ui__1_s_zeichen_ausgewahlt, end - start)
                                    } else {
                                        selected = null
                                        selection = null
                                        message = tr(R.string.ui_bitte_zuerst_einen_textabschnitt_markieren)
                                    }
                                }
                            },
                            label = { Text(tool.label) }
                        )
                    }
                }
                when (selected) {
                    EditorTool.FORMAT -> FlowRow(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                        TextButton(onClick = { apply(StyleSpan(Typeface.BOLD)) }) { Text(tr(R.string.ui_fett)) }
                        TextButton(onClick = { apply(StyleSpan(Typeface.ITALIC)) }) { Text(tr(R.string.ui_kursiv)) }
                        TextButton(onClick = { apply(StyleSpan(Typeface.BOLD_ITALIC)) }) { Text(tr(R.string.ui_fett_kursiv)) }
                        TextButton(onClick = { apply(UnderlineSpan()) }) { Text(tr(R.string.ui_unterstreichen)) }
                        TextButton(onClick = { format { text, start, end -> clearNoteStyle(text, start, end) } }) {
                            Text(tr(R.string.ui_format_loschen))
                        }
                    }
                    EditorTool.FONT -> FlowRow(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                        listOf("Sans Serif" to "sans-serif", "Serif" to "serif", "Monospace" to "monospace").forEach { (name, family) ->
                            TextButton(onClick = { apply(TypefaceSpan(family)) }) { Text(name) }
                        }
                    }
                    EditorTool.TEXT -> ColorPalette(textPalette(textColor), dark) { option ->
                        apply(NoteForegroundSpan(if (option.reset) Color.TRANSPARENT else option.light, option.display(dark)))
                    }
                    EditorTool.HIGHLIGHT -> ColorPalette(markerPalette, dark) { option ->
                        apply(NoteMarkerSpan(option.light, option.display(dark)))
                    }
                    null -> Unit
                }
                Text(message, style = MaterialTheme.typography.bodySmall)
            }
        },
        confirmButton = {
            TextButton(onClick = {
                editor?.text?.let { text -> onSave(if (text.isBlank()) "" else encodeNote(text)) }
            }) { Text(tr(R.string.ui_speichern)) }
        },
        dismissButton = { TextButton(onClick = onClose) { Text(tr(R.string.ui_abbrechen)) } }
    )
}

private data class PaletteColor(val name: String, val light: Int, val night: Int = light, val reset: Boolean = false) {
    fun display(dark: Boolean) = if (dark) night else light
}

@Composable
private fun ColorPalette(options: List<PaletteColor>, dark: Boolean, onSelect: (PaletteColor) -> Unit) {
    FlowRow(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
        options.forEach { option ->
            val display = option.display(dark)
            FilterChip(
                selected = false,
                onClick = { onSelect(option) },
                label = { Text(option.name) },
                leadingIcon = if (display == Color.TRANSPARENT) null else ({
                    Box(Modifier.size(14.dp).clip(CircleShape).background(androidx.compose.ui.graphics.Color(display)))
                })
            )
        }
    }
}

private fun styledNote(richText: String, dark: Boolean, textColor: Int): Spanned {
    val parsed = decodeNote(richText)
    if (!dark) return parsed

    val styled = SpannableString(parsed)
    val palette = textPalette(textColor)
    styled.getSpans(0, styled.length, CharacterStyle::class.java).forEach { old ->
        val display = when (old) {
            is ForegroundColorSpan -> {
                val color = old.foregroundColor
                val night = palette.firstOrNull { it.light == color }?.night
                    ?: if (color == Color.rgb(23, 53, 45)) textColor else color
                NoteForegroundSpan(color, night)
            }
            is BackgroundColorSpan -> {
                val color = old.backgroundColor
                NoteMarkerSpan(color, markerPalette.firstOrNull { it.light == color }?.night ?: color)
            }
            else -> return@forEach
        }
        val start = styled.getSpanStart(old)
        val end = styled.getSpanEnd(old)
        val flags = styled.getSpanFlags(old)
        styled.removeSpan(old)
        styled.setSpan(display, start, end, flags)
    }
    return styled
}

private fun textPalette(base: Int) = listOf(
    PaletteColor(tr(R.string.ui_standard), base, reset = true),
    PaletteColor(tr(R.string.ui_rot), 0xFFAD2424.toInt(), 0xFFFF9C9C.toInt()),
    PaletteColor(tr(R.string.ui_orange), 0xFF994800.toInt(), 0xFFFFB77A.toInt()),
    PaletteColor(tr(R.string.ui_blau), 0xFF1952A6.toInt(), 0xFF9AC9FF.toInt()),
    PaletteColor(tr(R.string.ui_grun), 0xFF1B693D.toInt(), 0xFF9DE3AB.toInt()),
    PaletteColor(tr(R.string.ui_violett), 0xFF6A348C.toInt(), 0xFFE0B5FF.toInt())
)

private val markerPalette = listOf(
    PaletteColor(tr(R.string.ui_gelb), 0xFFFFE880.toInt(), 0xFF594708.toInt()),
    PaletteColor(tr(R.string.ui_grun), 0xFFBFECA8.toInt(), 0xFF295638.toInt()),
    PaletteColor(tr(R.string.ui_rosa), 0xFFFCC1DF.toInt(), 0xFF62304D.toInt()),
    PaletteColor(tr(R.string.ui_blau), 0xFFB2DBFF.toInt(), 0xFF284D70.toInt()),
    PaletteColor(tr(R.string.ui_orange), 0xFFFFCAA4.toInt(), 0xFF663D25.toInt()),
    PaletteColor(tr(R.string.ui_ohne_marker), Color.TRANSPARENT)
)
