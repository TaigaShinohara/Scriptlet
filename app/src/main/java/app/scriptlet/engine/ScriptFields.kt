package app.scriptlet.engine

import org.json.JSONArray
import org.json.JSONObject
import org.json.JSONTokener

/**
 * Values a script lets people change without touching its code.
 *
 * A script declares one with a comment on the line above a constant:
 *
 *     // @edit place 地域
 *     const PLACE = {"name":"東京","lat":35.6762,"lon":139.6503};
 *
 * The script text stays the only copy of the value, so nothing about saved
 * scripts or placed widgets changes, and scripts written by hand or by an AI
 * get the same form. An optional hint follows the label after " | ".
 * A declaration that cannot be read is skipped; the script still runs.
 */
internal enum class FieldType(val key: String) {
    PLACE("place"),
    TEXT("text"),

    /** A whole number, zero or more. */
    NUMBER("number"),

    /** A whole number, one or more. */
    COUNT("count"),

    /** Day of the month, 1 to 31. */
    DAY("day"),

    /** "2026-01-31", or "" when the script picks its own start. */
    DATE("date"),

    /** "04-29": a day that comes every year. */
    MONTHDAY("monthday"),

    /** A list of short texts. */
    LINES("lines"),

    /** Seven texts, Sunday first. */
    WEEK("week"),

    /** A list of { title, date, repeat, amount }. */
    DEADLINES("deadlines"),
}

internal data class ScriptField(
    val type: FieldType,
    val label: String,
    val hint: String,
    val variable: String,
    /** The JavaScript literal as written. */
    val raw: String,
    val start: Int,
    val end: Int,
) {
    private fun parsed(): Any? = runCatching { JSONTokener(raw).nextValue() }.getOrNull()

    val text: String get() = if (raw.startsWith("\"") || raw.startsWith("'")) parsed() as? String ?: "" else raw

    val place: Place? get() = (parsed() as? JSONObject)?.let {
        val name = it.optString("name")
        val lat = it.optDouble("lat")
        val lon = it.optDouble("lon")
        if (name.isEmpty() || lat.isNaN() || lon.isNaN()) null else Place(name, "", lat, lon)
    }

    val lines: List<String> get() = (parsed() as? JSONArray)?.let { a -> List(a.length()) { a.optString(it) } }.orEmpty()

    val deadlines: List<Deadline> get() = (parsed() as? JSONArray)?.let { a ->
        List(a.length()) { a.optJSONObject(it) }.filterNotNull().map(Deadline::from)
    }.orEmpty()

    /** True when [raw] really holds a value of this type. */
    fun isReadable(): Boolean = when (type) {
        FieldType.PLACE -> place != null
        FieldType.TEXT -> parsed() is String && raw.first() in "\"'"
        FieldType.NUMBER, FieldType.COUNT, FieldType.DAY -> raw.matches(Regex("\\d{1,12}"))
        FieldType.DATE -> raw.first() in "\"'" && (text.isEmpty() || isRealDate(text))
        FieldType.MONTHDAY -> raw.first() in "\"'" && isRealDate("2024-$text")
        FieldType.LINES -> parsed() is JSONArray
        FieldType.WEEK -> lines.size == 7
        FieldType.DEADLINES -> parsed() is JSONArray
    }

    /** A few words that tell two copies of the same widget apart, or null. */
    val summary: String? get() = when (type) {
        FieldType.PLACE -> place?.name
        FieldType.TEXT -> text.takeIf { it.isNotBlank() }
        FieldType.DATE -> text.takeIf { it.isNotEmpty() }?.replace('-', '/')
        FieldType.MONTHDAY -> text.split("-").let { (m, d) -> "${m.toInt()}月${d.toInt()}日" }
        FieldType.DAY -> "毎月${raw}日"
        FieldType.LINES -> lines.take(3).joinToString("、") { it.substringBefore("：") }.takeIf { it.isNotEmpty() }
        FieldType.DEADLINES -> deadlines.take(2).joinToString("、") { it.title }.takeIf { it.isNotEmpty() }
        FieldType.NUMBER, FieldType.COUNT, FieldType.WEEK -> null
    }
}

/** One dated item. Keys this app does not know are carried along untouched. */
internal data class Deadline(
    val title: String,
    val date: String,
    /** "", "monthly" or "yearly". */
    val repeat: String,
    val amount: Long?,
    private val rest: Map<String, Any> = emptyMap(),
) {
    fun toJson(): JSONObject = JSONObject().apply {
        put("title", title)
        put("date", date)
        if (repeat.isNotEmpty()) put("repeat", repeat)
        if (amount != null) put("amount", amount)
        rest.forEach { (k, v) -> put(k, v) }
    }

    companion object {
        fun from(o: JSONObject): Deadline {
            val known = setOf("title", "date", "repeat", "amount")
            return Deadline(
                title = o.optString("title"),
                date = o.optString("date"),
                repeat = o.optString("repeat"),
                amount = if (o.has("amount")) o.optLong("amount") else null,
                rest = o.keys().asSequence().filter { it !in known }.associateWith { o.get(it) },
            )
        }
    }
}

internal fun isRealDate(text: String): Boolean {
    val m = Regex("(\\d{4})-(\\d{2})-(\\d{2})").matchEntire(text) ?: return false
    val (y, mo, d) = m.destructured
    return runCatching { java.time.LocalDate.of(y.toInt(), mo.toInt(), d.toInt()) }.isSuccess
}

private val declaration = Regex(
    """^[ \t]*//[ \t]*@edit[ \t]+([a-z]+)[ \t]+(.+?)[ \t]*\r?\n[ \t]*const[ \t]+([A-Za-z_$][\w$]*)[ \t]*=[ \t]*""",
    RegexOption.MULTILINE,
)

/** The editable values of [code], in the order they appear. */
internal fun scriptFields(code: String): List<ScriptField> = declaration.findAll(code).mapNotNull { m ->
    val type = FieldType.entries.firstOrNull { it.key == m.groupValues[1] } ?: return@mapNotNull null
    val start = m.range.last + 1
    val end = literalEnd(code, start)
    if (end <= start) return@mapNotNull null
    ScriptField(
        type = type,
        label = m.groupValues[2].substringBefore(" | ").trim(),
        hint = m.groupValues[2].substringAfter(" | ", "").trim(),
        variable = m.groupValues[3],
        raw = code.substring(start, end).trim(),
        start = start,
        end = end,
    ).takeIf { it.isReadable() }
}.distinctBy { it.variable }.toList()

/** Index of the `;` that closes the literal starting at [from], or -1. */
private fun literalEnd(code: String, from: Int): Int {
    var depth = 0
    var quote: Char? = null
    var i = from
    while (i < code.length) {
        val c = code[i]
        when {
            quote != null -> if (c == '\\') i++ else if (c == quote) quote = null
            c == '"' || c == '\'' -> quote = c
            c == '[' || c == '{' -> depth++
            c == ']' || c == '}' -> depth--
            c == ';' && depth == 0 -> return i
        }
        i++
    }
    return -1
}

/** [code] with the value of [variable] replaced. The code is returned as is when there is no such field. */
internal fun withField(code: String, variable: String, literal: String): String {
    val field = scriptFields(code).firstOrNull { it.variable == variable } ?: return code
    return code.substring(0, field.start) + literal + code.substring(field.end)
}

internal object FieldLiteral {
    fun text(value: String): String = JSONObject.quote(value)

    fun place(value: Place): String =
        """{"name":${JSONObject.quote(value.name)},"lat":${value.lat},"lon":${value.lon}}"""

    fun lines(values: List<String>): String = JSONArray(values).toString()

    fun deadlines(values: List<Deadline>): String =
        if (values.isEmpty()) "[]" else values.joinToString(",\n", "[\n", "\n]") { " " + it.toJson() }
}

/** [code] about [place] instead, for every place it asks for. */
internal fun withPlace(code: String, place: Place): String =
    scriptFields(code).filter { it.type == FieldType.PLACE }
        .fold(code) { acc, f -> withField(acc, f.variable, FieldLiteral.place(place)) }

/** What makes this copy of a widget the user's own, or null when it has no values. */
internal fun fieldSummary(code: String): String? =
    scriptFields(code).mapNotNull { it.summary }.take(2).joinToString(" ・ ").takeIf { it.isNotEmpty() }
