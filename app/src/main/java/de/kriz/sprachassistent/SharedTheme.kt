package de.kriz.sprachassistent

import android.content.Context
import android.net.Uri
import androidx.compose.ui.graphics.Color
import org.json.JSONArray
import org.json.JSONObject
import org.json.JSONTokener
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.util.UUID

private const val MAX_THEME_BYTES = 64 * 1024
internal const val MAX_THEME_ENTRIES = 24
private val legacyColors = listOf("background", "surface", "raised", "line", "primary", "text", "muted", "focus", "error")
private val paletteColors = legacyColors + listOf("onPrimary", "statusBar", "onStatusBar", "navigationBar", "onNavigationBar")
private val rgbPattern = Regex("^#[0-9a-fA-F]{6}$")

internal data class SharedGradient(val angle: Int, val stops: List<Pair<Float, Color>>)
internal data class SharedPalette(val colors: Map<String, Color>, val gradient: SharedGradient? = null) {
    operator fun get(key: String) = colors[key]
}

internal data class SharedTheme(val name: String, val mode: Appearance, val light: SharedPalette, val dark: SharedPalette) {
    fun palette(isDark: Boolean) = if (isDark) dark else light
}

internal data class ImportedTheme(val id: String, val source: String, val theme: SharedTheme)

internal data class ThemeLibrary(
    val entries: List<ImportedTheme> = emptyList(),
    val selectedId: String? = null,
    val modeOverride: Appearance? = null
) {
    val selected: ImportedTheme? get() = entries.firstOrNull { it.id == selectedId }

    fun select(id: String?) = copy(selectedId = id, modeOverride = null)

    fun remove(id: String): ThemeLibrary {
        val remaining = entries.filterNot { it.id == id }
        return if (selectedId != id) copy(entries = remaining)
        else ThemeLibrary(remaining, remaining.firstOrNull()?.id, null)
    }
}

internal fun parseSharedTheme(source: String): SharedTheme {
    val reader = JSONTokener(source.removePrefix("\uFEFF"))
    val root = reader.nextValue() as? JSONObject ?: error("Die Datei muss ein JSON-Objekt enthalten.")
    require(reader.nextClean() == '\u0000') { "Nach dem Theme stehen weitere Daten." }
    val rawName = root.opt("name")
    require(!root.has("name") || (rawName is String && rawName.length <= 60)) { "Der Designname darf höchstens 60 Zeichen haben." }
    val name = (rawName as? String)?.trim().orEmpty().ifEmpty { "Importiertes Design" }

    if (!root.has("version")) {
        val old = if (root.has("EigeneFarben")) root.getJSONObject("EigeneFarben") else root
        val colors = readThemeColors(old, legacyColors, requireAll = false).toMutableMap()
        colors["surface"]?.let { colors["statusBar"] = it; colors["navigationBar"] = it }
        colors["text"]?.let { colors["onStatusBar"] = it; colors["onNavigationBar"] = it }
        colors["primary"]?.let { colors["onPrimary"] = contrastForeground(it) }
        val palette = SharedPalette(colors)
        return SharedTheme(name, Appearance.SYSTEM, palette, palette)
    }

    require((root.opt("version") as? Number)?.toDouble() == 1.0) { "Diese Theme-Version wird nicht unterstützt." }
    val mode = when (root.opt("mode")) {
        "light" -> Appearance.LIGHT
        "dark" -> Appearance.DARK
        "system" -> Appearance.SYSTEM
        else -> error("Der Darstellungsmodus muss light, dark oder system sein.")
    }
    val palettes = root.getJSONObject("palettes")
    val gradients = if (root.has("gradients")) root.getJSONObject("gradients") else null
    fun palette(key: String): SharedPalette {
        val source = palettes.getJSONObject(key)
        val colors = readThemeColors(source, paletteColors, requireAll = true).toMutableMap()
        for (role in listOf("inactiveTab", "onInactiveTab")) {
            if (source.has(role)) colors[role] = parseThemeColor(source.opt(role))
        }
        return SharedPalette(colors, if (gradients?.has(key) == true) readGradient(gradients.getJSONObject(key)) else null)
    }
    return SharedTheme(name, mode, palette("light"), palette("dark"))
}

private fun readThemeColors(obj: JSONObject, keys: List<String>, requireAll: Boolean): Map<String, Color> {
    val result = buildMap {
        for (key in keys) {
            require(!requireAll || obj.has(key)) { "Die Farbe $key fehlt." }
            if (obj.has(key)) put(key, parseThemeColor(obj.opt(key)))
        }
    }
    require(result.isNotEmpty()) { "Keine bekannten Farben gefunden." }
    return result
}

private fun parseThemeColor(raw: Any?): Color {
    require(raw is String && rgbPattern.matches(raw)) { "Farben müssen das Format #RRGGBB haben." }
    return Color(raw.substring(1).toLong(16) or 0xff000000L)
}

private fun readGradient(obj: JSONObject): SharedGradient {
    fun integer(value: Any?): Int {
        val number = (value as? Number)?.toDouble() ?: error("Verlaufswerte müssen ganzzahlig sein.")
        val integer = number.toInt()
        require(integer.toDouble() == number) { "Verlaufswerte müssen ganzzahlig sein." }
        return integer
    }
    val angle = integer(obj.opt("angle"))
    require(angle in 0..359) { "Der Winkel muss zwischen 0 und 359 liegen." }
    val stops = obj.getJSONArray("stops")
    require(stops.length() in 2..5) { "Der Verlauf braucht zwei bis fünf Farbstopps." }
    var previous = -1
    val values = (0 until stops.length()).map { index ->
        val stop = stops.getJSONObject(index)
        val position = integer(stop.opt("at"))
        require(position in 0..100 && position > previous) { "Die Verlaufstopps müssen aufsteigend sein." }
        previous = position
        position / 100f to parseThemeColor(stop.opt("color"))
    }
    require(values.first().first == 0f && values.last().first == 1f) { "Der Verlauf beginnt bei 0 und endet bei 100." }
    return SharedGradient(angle, values)
}

internal fun loadBundledCatalog(context: Context): Map<String, SharedTheme> {
    val source = context.resources.openRawResource(R.raw.canva_themes_catalog).bufferedReader().use { it.readText() }
    val entries = JSONObject(source).getJSONArray("themes")
    return (0 until entries.length()).associate { index ->
        val entry = entries.getJSONObject(index)
        entry.getString("id") to parseSharedTheme(entry.toString())
    }
}

internal class ThemeLibraryStore(private val context: Context, private val catalogIds: Set<String>) {
    private val preferences = context.getSharedPreferences("shared_app_themes", Context.MODE_PRIVATE)

    fun load(): ThemeLibrary = runCatching {
        val data = preferences.getString("library", null) ?: return ThemeLibrary()
        val document = JSONObject(data)
        val list = document.getJSONArray("entries")
        val entries = (0 until minOf(list.length(), MAX_THEME_ENTRIES)).mapNotNull { index ->
            runCatching {
                val entry = list.getJSONObject(index)
                val source = entry.getString("source")
                ImportedTheme(entry.getString("id"), source, parseSharedTheme(source))
            }.getOrNull()
        }.distinctBy { it.id }
        val override = Appearance.entries.firstOrNull { it.name == document.optString("override") }
        val selected = document.optString("selected").takeIf { id -> id in catalogIds || entries.any { it.id == id } }
        ThemeLibrary(entries, selected, if (selected != null) override else null)
    }.getOrDefault(ThemeLibrary())

    fun readImport(uri: Uri): ImportedTheme {
        val input = context.contentResolver.openInputStream(uri) ?: throw IOException("Datei nicht lesbar.")
        val source = input.use {
            val result = ByteArrayOutputStream()
            val buffer = ByteArray(4096)
            while (true) {
                val length = it.read(buffer)
                if (length < 0) break
                require(result.size() + length <= MAX_THEME_BYTES) { "Die Datei darf höchstens 64 KB groß sein." }
                result.write(buffer, 0, length)
            }
            val decoder = Charsets.UTF_8.newDecoder()
            decoder.decode(java.nio.ByteBuffer.wrap(result.toByteArray())).toString()
        }
        return ImportedTheme(UUID.randomUUID().toString(), source, parseSharedTheme(source))
    }

    fun save(library: ThemeLibrary) {
        val entries = JSONArray()
        library.entries.forEach { entries.put(JSONObject().put("id", it.id).put("source", it.source)) }
        val data = JSONObject().put("entries", entries).put("selected", library.selectedId.orEmpty())
            .put("override", library.modeOverride?.name.orEmpty())
        check(preferences.edit().putString("library", data.toString()).commit()) { "Das Design konnte nicht gespeichert werden." }
    }
}
