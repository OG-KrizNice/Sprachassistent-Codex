package de.kriz.sprachassistent

import android.content.Context
import android.util.AtomicFile
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.text.Normalizer
import java.time.LocalDate
import java.time.LocalTime
import java.util.Locale
import java.util.UUID

internal enum class MemoryKind(val label: String) {
    TASK("Aufgabe"), REMINDER("Erinnerung"), FACT("Merken"), ACTIVITY("Aktivität")
}

private val legacyCategories = mapOf(
    "SHOPPING" to "Einkaufen", "SPORT" to "Sport", "HOME" to "Haus und Garten",
    "WORK" to "Arbeit", "PERSONAL" to "Privat", "OTHER" to "Sonstiges"
)

private val categorySeparators = Regex("[^\\p{L}\\p{N}]+")

internal const val MAX_MEMORY_CATEGORY_LENGTH = 48

internal fun memoryCategoryKey(value: String): String =
    Normalizer.normalize(value, Normalizer.Form.NFKC).lowercase(Locale.ROOT)
        .replace(categorySeparators, " ").trim()

internal fun memoryCategory(value: String, known: Collection<String> = emptyList()): String {
    val candidate = value.filterNot(Char::isISOControl).trim().replace(Regex("\\s+"), " ")
        .take(MAX_MEMORY_CATEGORY_LENGTH).trimEnd()
    val key = memoryCategoryKey(candidate)
    if (key.isBlank()) return "Sonstiges"
    return known.firstOrNull { memoryCategoryKey(it) == key } ?: candidate
}

internal enum class MemoryStatus { SUGGESTED, OPEN, DONE, DISMISSED }

internal data class MemoryEntry(
    val id: String = UUID.randomUUID().toString(),
    val title: String,
    val kind: MemoryKind,
    val category: String,
    val due: LocalDate? = null,
    val sources: Set<LocalDate> = emptySet(),
    val status: MemoryStatus = MemoryStatus.SUGGESTED,
    val matchTitle: String = title,
    val time: LocalTime? = null,
    val notify: Boolean = false,
    val hiddenFrom: MemoryStatus? = null
) {
    val actionable get() = kind == MemoryKind.TASK || kind == MemoryKind.REMINDER

    fun hide() = copy(status = MemoryStatus.DISMISSED, hiddenFrom = status)

    fun showAgain() = copy(
        status = hiddenFrom?.takeUnless { it == MemoryStatus.DISMISSED } ?: MemoryStatus.OPEN,
        hiddenFrom = null
    )
}

internal data class MemoryArchive(
    val entries: List<MemoryEntry> = emptyList(),
    val scanned: Map<LocalDate, String> = emptyMap()
)

internal fun parseMemorySuggestions(
    raw: String, source: LocalDate, sourceText: String, knownCategories: Collection<String>
): List<MemoryEntry> {
    val json = raw.trim().removePrefix("```json").removePrefix("```").removeSuffix("```").trim()
    val items = JSONArray(json)
    return (0 until minOf(items.length(), 30)).mapNotNull { index ->
        val item = items.optJSONObject(index) ?: return@mapNotNull null
        val title = (item.opt("title") as? String)?.trim()?.takeIf { it.length in 2..180 && '\n' !in it }
            ?: return@mapNotNull null
        val kind = MemoryKind.entries.firstOrNull { it.name == item.optString("kind") }
            ?: return@mapNotNull null
        val category = memoryCategory(item.opt("category") as? String ?: "", knownCategories)
        val due = if (kind == MemoryKind.TASK || kind == MemoryKind.REMINDER)
            resolveMemoryDate(item.optString("when"), source, sourceText) else null
        MemoryEntry(title = title, kind = kind, category = category, due = due, sources = setOf(source))
    }.also { require(items.length() == 0 || it.isNotEmpty()) { "Gemma hat keine gültigen Gedächtniseinträge geliefert." } }
}

internal fun parseMemoryDate(value: String): LocalDate? =
    runCatching { LocalDate.parse(value) }.getOrNull()?.takeIf { it.year in 1900..9999 }

internal fun resolveMemoryDate(expression: String, source: LocalDate, sourceText: String): LocalDate? {
    val phrase = expression.trim().lowercase(Locale.ROOT)
    if (phrase.isBlank() || phrase.length > 10) return null
    val quoted = Regex("(?<![\\p{L}\\p{N}])${Regex.escape(phrase)}(?![\\p{L}\\p{N}])")
    if (!quoted.containsMatchIn(sourceText.lowercase(Locale.ROOT))) return null
    return when (phrase) {
        "heute", "today" -> source
        "morgen", "tomorrow" -> source.plusDays(1)
        "übermorgen" -> source.plusDays(2)
        else -> {
            val german = Regex("""(\d{1,2})\.(\d{1,2})\.(\d{4})""").matchEntire(phrase)
            if (german == null) parseMemoryDate(phrase)
            else {
                val (_, day, month, year) = german.groupValues
                parseMemoryDate("$year-${month.padStart(2, '0')}-${day.padStart(2, '0')}")
            }
        }
    }
}

internal fun mergeMemorySuggestions(existing: List<MemoryEntry>, proposals: List<MemoryEntry>): List<MemoryEntry> {
    fun normalized(value: String) = value.lowercase(Locale.ROOT).replace(Regex("[^\\p{L}\\p{N}]+"), " ").trim()
    val entries = existing.toMutableList()
    val categories = entries.mapTo(linkedSetOf()) { it.category }
    for (proposal in proposals) {
        val title = normalized(proposal.title)
        if (title.isBlank()) continue
        val match = entries.indexOfFirst {
            (it.kind == proposal.kind || it.actionable && proposal.actionable) &&
                (normalized(it.title) == title || normalized(it.matchTitle) == title) &&
                (it.due == proposal.due || it.due == null || proposal.due == null)
        }
        if (match == -1) {
            val category = memoryCategory(proposal.category, categories)
            categories.add(category)
            entries.add(proposal.copy(category = category))
        }
        else entries[match] = entries[match].let {
            it.copy(
                due = if (it.status == MemoryStatus.SUGGESTED) it.due ?: proposal.due else it.due,
                sources = it.sources + proposal.sources
            )
        }
    }
    return entries
}

internal class MemoryStore(context: Context) {
    private val file = AtomicFile(File(context.filesDir, "assistant-memory.json"))

    fun load(): MemoryArchive {
        val source = try {
            file.readFully().toString(Charsets.UTF_8)
        } catch (missing: java.io.FileNotFoundException) {
            if (file.baseFile.exists()) throw missing
            return MemoryArchive()
        }
        val root = JSONObject(source)
        val entries = root.getJSONArray("entries")
        val scanned = root.getJSONObject("scanned")
        return MemoryArchive(
            entries = List(entries.length()) { index ->
                val item = entries.getJSONObject(index)
                val sources = item.getJSONArray("sources")
                MemoryEntry(
                    id = item.getString("id"),
                    title = item.getString("title"),
                    kind = MemoryKind.valueOf(item.getString("kind")),
                    category = item.getString("category").let { legacyCategories[it] ?: memoryCategory(it) },
                    due = parseMemoryDate(item.optString("due")),
                    sources = (0 until sources.length()).map { LocalDate.parse(sources.getString(it)) }.toSet(),
                    status = MemoryStatus.valueOf(item.getString("status")),
                    matchTitle = item.getString("matchTitle"),
                    time = parseMemoryTime(item.optString("time")),
                    notify = item.optBoolean("notify"),
                    hiddenFrom = MemoryStatus.entries.firstOrNull { it.name == item.optString("hiddenFrom") }
                )
            },
            scanned = scanned.keys().asSequence().associate { LocalDate.parse(it) to scanned.getString(it) }
        )
    }

    fun save(archive: MemoryArchive) {
        val entries = JSONArray()
        archive.entries.forEach { entry ->
            entries.put(JSONObject().put("id", entry.id).put("title", entry.title)
                .put("matchTitle", entry.matchTitle).put("kind", entry.kind.name)
                .put("category", entry.category).put("due", entry.due?.toString())
                .put("status", entry.status.name).put("sources", JSONArray(entry.sources.map(LocalDate::toString)))
                .put("time", entry.time?.toString()).put("notify", entry.notify)
                .put("hiddenFrom", entry.hiddenFrom?.name))
        }
        val scanned = JSONObject()
        archive.scanned.forEach { (date, digest) -> scanned.put(date.toString(), digest) }
        val bytes = JSONObject().put("entries", entries).put("scanned", scanned).toString().toByteArray(Charsets.UTF_8)
        val output = file.startWrite()
        try {
            output.write(bytes)
            file.finishWrite(output)
        } catch (error: Exception) {
            file.failWrite(output)
            throw error
        }
    }
}

internal fun parseMemoryTime(value: String): LocalTime? =
    if (Regex("[0-9]{2}:[0-9]{2}").matches(value)) runCatching { LocalTime.parse(value) }.getOrNull() else null
