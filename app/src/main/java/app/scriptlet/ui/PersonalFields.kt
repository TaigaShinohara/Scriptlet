package app.scriptlet.ui

import android.content.Context
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.DatePicker
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberDatePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import app.scriptlet.engine.Deadline
import app.scriptlet.engine.FieldLiteral
import app.scriptlet.engine.FieldType
import app.scriptlet.engine.Place
import app.scriptlet.engine.Places
import app.scriptlet.engine.ScriptField
import app.scriptlet.engine.isRealDate
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneOffset

/** The place chosen last, offered first in the next widget that needs one. Stays on the device. */
internal object MyPlace {
    private fun prefs(context: Context) = context.getSharedPreferences("my_place", Context.MODE_PRIVATE)

    fun load(context: Context): Place? {
        val name = prefs(context).getString("name", null) ?: return null
        return Places.all.firstOrNull { it.name == name }
    }

    fun save(context: Context, place: Place) {
        prefs(context).edit().putString("name", place.name).apply()
    }
}

/**
 * The form for a script's own values. [onChange] receives the variable and
 * its new JavaScript literal, only ever a valid one; while something typed
 * cannot be used, the field says why and [onProblem] is told.
 */
@Composable
internal fun PersonalFields(
    fields: List<ScriptField>,
    onChange: (String, String) -> Unit,
    onPlace: (Place) -> Unit,
    onProblem: (String, Boolean) -> Unit,
) {
    Column(verticalArrangement = Arrangement.spacedBy(Tokens.ItemSpacing)) {
        fields.forEach { field ->
            androidx.compose.runtime.key(field.variable) {
                val change = { literal: String -> onChange(field.variable, literal) }
                val problem = { bad: Boolean -> onProblem(field.variable, bad) }
                when (field.type) {
                    FieldType.PLACE -> PlaceField(field, onPlace)
                    FieldType.TEXT -> TextInput(
                        label = field.label,
                        value = field.text,
                        hint = field.hint,
                        check = { if (it.isBlank()) "入力してください" else null },
                        onProblem = problem,
                    ) { change(FieldLiteral.text(it)) }
                    FieldType.NUMBER -> NumberInput(field, 0, 999_999_999_999, "数字を入れてください", problem, change)
                    FieldType.COUNT -> NumberInput(field, 1, 999_999_999_999, "1以上の数字を入れてください", problem, change)
                    FieldType.DAY -> NumberInput(field, 1, 31, "1から31の数字を入れてください", problem, change)
                    FieldType.DATE -> DateButton(field.label, field.text, field.hint) { change(FieldLiteral.text(it)) }
                    FieldType.MONTHDAY -> MonthDayField(field, change)
                    FieldType.LINES -> TextInput(
                        label = field.label,
                        value = field.lines.joinToString("\n"),
                        hint = field.hint,
                        singleLine = false,
                        check = { if (it.isBlank()) "1つ以上書いてください" else null },
                        onProblem = problem,
                    ) { text -> change(FieldLiteral.lines(text.lines().filter { it.isNotBlank() })) }
                    FieldType.WEEK -> WeekField(field, change)
                    FieldType.DEADLINES -> DeadlinesField(field, onProblem, change)
                }
            }
        }
    }
}

@Composable
private fun TextInput(
    label: String,
    value: String,
    hint: String = "",
    singleLine: Boolean = true,
    keyboard: KeyboardType = KeyboardType.Text,
    modifier: Modifier = Modifier.fillMaxWidth(),
    check: (String) -> String? = { null },
    onProblem: (Boolean) -> Unit = {},
    onValid: (String) -> Unit,
) {
    // Keeps what was typed while it is not usable yet; a value changed from
    // outside (another place in the app, the code itself) replaces it.
    var text by remember(value) { mutableStateOf(value) }
    val error = check(text)
    OutlinedTextField(
        value = text,
        onValueChange = {
            text = it
            val bad = check(it) != null
            onProblem(bad)
            if (!bad) onValid(it)
        },
        label = { Text(label) },
        supportingText = (error ?: hint.ifEmpty { null })?.let { { Text(it) } },
        isError = error != null,
        singleLine = singleLine,
        minLines = if (singleLine) 1 else 3,
        keyboardOptions = KeyboardOptions(keyboardType = keyboard),
        shape = RoundedCornerShape(16.dp),
        modifier = modifier,
    )
}

@Composable
private fun NumberInput(
    field: ScriptField,
    min: Long,
    max: Long,
    message: String,
    onProblem: (Boolean) -> Unit,
    onChange: (String) -> Unit,
) {
    // Full-width digits come out of a Japanese keyboard; toLongOrNull reads them.
    fun read(s: String) = s.trim().replace(",", "").toLongOrNull()?.takeIf { it in min..max }
    TextInput(
        label = field.label,
        value = field.raw,
        hint = field.hint,
        keyboard = KeyboardType.Number,
        check = { if (read(it) == null) message else null },
        onProblem = onProblem,
    ) { read(it)?.let { n -> onChange(n.toString()) } }
}

/** A value picked from a list or a calendar: label above, current value on the button. */
@Composable
private fun PickButton(label: String, value: String, hint: String = "", modifier: Modifier = Modifier, onClick: () -> Unit) {
    Column(modifier) {
        Text(label, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        OutlinedButton(
            onClick = onClick,
            shape = RoundedCornerShape(16.dp),
            modifier = Modifier.fillMaxWidth().heightIn(min = 52.dp)
                .semantics { contentDescription = "$label、$value、変える" },
        ) {
            Text(value, style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
            Text("変える")
        }
        if (hint.isNotEmpty()) {
            Text(hint, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

@Composable
private fun PlaceField(field: ScriptField, onPlace: (Place) -> Unit) {
    var open by remember { mutableStateOf(false) }
    PickButton(field.label, field.place?.name ?: "", field.hint) { open = true }
    if (open) {
        PlaceDialog(current = field.place?.name, onDismiss = { open = false }) {
            open = false
            onPlace(it)
        }
    }
}

@Composable
internal fun PlaceDialog(current: String?, onDismiss: () -> Unit, onPick: (Place) -> Unit) {
    var query by remember { mutableStateOf("") }
    val found = Places.search(query)
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("地域を選ぶ") },
        text = {
            Column {
                OutlinedTextField(
                    value = query,
                    onValueChange = { query = it },
                    label = { Text("市や県の名前") },
                    singleLine = true,
                    shape = RoundedCornerShape(16.dp),
                    modifier = Modifier.fillMaxWidth(),
                )
                if (found.isEmpty()) {
                    Text(
                        "見つかりません。県の名前で探して、近い市を選んでください。",
                        modifier = Modifier.padding(top = Tokens.ItemSpacing),
                    )
                }
                LazyColumn(modifier = Modifier.heightIn(max = 320.dp).padding(top = Tokens.SmallSpacing)) {
                    items(found, key = { it.pref + it.name }) { place ->
                        Row(
                            modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp).clickable { onPick(place) }
                                .padding(horizontal = 4.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            val chosen = place.name == current
                            Text(
                                (if (chosen) "✓ " else "") + place.name,
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = if (chosen) FontWeight.Bold else FontWeight.Normal,
                                modifier = Modifier.weight(1f),
                            )
                            Text(
                                place.pref,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                }
            }
        },
        confirmButton = {},
        dismissButton = { TextButton(onClick = onDismiss) { Text("やめる") } },
    )
}

internal fun dateLabel(date: String): String =
    if (isRealDate(date)) LocalDate.parse(date).let { "${it.year}年${it.monthValue}月${it.dayOfMonth}日" } else "選んでいません"

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun DateButton(
    label: String,
    date: String,
    hint: String = "",
    modifier: Modifier = Modifier,
    onPick: (String) -> Unit,
) {
    var open by remember { mutableStateOf(false) }
    PickButton(label, dateLabel(date), if (date.isEmpty()) hint else "", modifier) { open = true }
    if (open) {
        val state = rememberDatePickerState(
            initialSelectedDateMillis = date.takeIf(::isRealDate)
                ?.let { LocalDate.parse(it).atStartOfDay().toInstant(ZoneOffset.UTC).toEpochMilli() },
        )
        DatePickerDialog(
            onDismissRequest = { open = false },
            confirmButton = {
                TextButton(
                    enabled = state.selectedDateMillis != null,
                    onClick = {
                        open = false
                        state.selectedDateMillis?.let {
                            onPick(Instant.ofEpochMilli(it).atZone(ZoneOffset.UTC).toLocalDate().toString())
                        }
                    },
                ) { Text("決める") }
            },
            dismissButton = { TextButton(onClick = { open = false }) { Text("やめる") } },
        ) { DatePicker(state) }
    }
}

@Composable
private fun MonthDayField(field: ScriptField, onChange: (String) -> Unit) {
    val (month, day) = field.text.split("-").map { it.toInt() }
    fun write(m: Int, d: Int) {
        // 2024 is a leap year, so February offers the 29th.
        val last = LocalDate.of(2024, m, 1).lengthOfMonth()
        onChange(FieldLiteral.text("%02d-%02d".format(m, minOf(d, last))))
    }
    Row(horizontalArrangement = Arrangement.spacedBy(Tokens.SmallSpacing)) {
        MenuButton(field.label + "（月）", "${month}月", (1..12).map { "${it}月" }, Modifier.weight(1f)) { write(it + 1, day) }
        val days = LocalDate.of(2024, month, 1).lengthOfMonth()
        MenuButton(field.label + "（日）", "${day}日", (1..days).map { "${it}日" }, Modifier.weight(1f)) { write(month, it + 1) }
    }
}

@Composable
private fun MenuButton(label: String, value: String, options: List<String>, modifier: Modifier, onPick: (Int) -> Unit) {
    var open by remember { mutableStateOf(false) }
    Column(modifier) {
        PickButton(label, value) { open = true }
        DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            options.forEachIndexed { i, text ->
                DropdownMenuItem(text = { Text(text) }, onClick = { open = false; onPick(i) })
            }
        }
    }
}

@Composable
private fun WeekField(field: ScriptField, onChange: (String) -> Unit) {
    val week = field.lines
    Column(verticalArrangement = Arrangement.spacedBy(Tokens.SmallSpacing)) {
        Text(field.label, style = MaterialTheme.typography.titleMedium)
        if (field.hint.isNotEmpty()) {
            Text(field.hint, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        // Monday first, the way collection calendars are printed.
        listOf(1, 2, 3, 4, 5, 6, 0).forEach { d ->
            TextInput(label = "日月火水木金土"[d] + "曜日", value = week[d]) { text ->
                onChange(FieldLiteral.lines(week.mapIndexed { i, old -> if (i == d) text else old }))
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun DeadlinesField(
    field: ScriptField,
    onProblem: (String, Boolean) -> Unit,
    onChange: (String) -> Unit,
) {
    val items = field.deadlines
    fun write(next: List<Deadline>) = onChange(FieldLiteral.deadlines(next))
    fun set(index: Int, item: Deadline) = write(items.mapIndexed { i, old -> if (i == index) item else old })
    Column(verticalArrangement = Arrangement.spacedBy(Tokens.ItemSpacing)) {
        Text(field.label, style = MaterialTheme.typography.titleMedium)
        items.forEachIndexed { i, item ->
            Card(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(Tokens.CardRadius),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant),
            ) {
                Column(
                    modifier = Modifier.padding(Tokens.CardPadding),
                    verticalArrangement = Arrangement.spacedBy(Tokens.SmallSpacing),
                ) {
                    TextInput(
                        label = "名前",
                        value = item.title,
                        check = { if (it.isBlank()) "入力してください" else null },
                        onProblem = { onProblem("${field.variable}.$i", it) },
                    ) { set(i, item.copy(title = it)) }
                    DateButton("日付", item.date) { set(i, item.copy(date = it)) }
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(Tokens.SmallSpacing)) {
                        listOf("" to "1回だけ", "monthly" to "毎月", "yearly" to "毎年").forEach { (key, label) ->
                            ChoiceChip(label, item.repeat == key) { set(i, item.copy(repeat = key)) }
                        }
                    }
                    TextInput(
                        label = "金額（なくてもよい）",
                        value = item.amount?.toString() ?: "",
                        keyboard = KeyboardType.Number,
                        check = { if (it.isBlank() || it.trim().toLongOrNull() in 0L..999_999_999_999L) null else "数字を入れてください" },
                        onProblem = { onProblem("${field.variable}.$i.amount", it) },
                    ) { set(i, item.copy(amount = it.trim().toLongOrNull())) }
                    TextButton(onClick = {
                        // Rows shift up, so a warning may no longer belong to its row.
                        items.indices.forEach { n ->
                            onProblem("${field.variable}.$n", false)
                            onProblem("${field.variable}.$n.amount", false)
                        }
                        write(items.filterIndexed { n, _ -> n != i })
                    }) { Text("この期限を消す") }
                }
            }
        }
        OutlinedButton(
            onClick = {
                write(items + Deadline("新しい期限", LocalDate.now().plusMonths(1).toString(), "", null))
            },
            modifier = Modifier.fillMaxWidth(),
        ) { Text("＋ 期限を足す") }
    }
}
