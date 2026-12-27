package app.scriptlet

import app.scriptlet.engine.Deadline
import app.scriptlet.engine.FieldLiteral
import app.scriptlet.engine.FieldType
import app.scriptlet.engine.Places
import app.scriptlet.engine.SampleScripts
import app.scriptlet.engine.fieldSummary
import app.scriptlet.engine.homeScreenError
import app.scriptlet.engine.scriptFields
import app.scriptlet.engine.withField
import app.scriptlet.engine.withPlace
import app.scriptlet.ui.codeFromReply
import app.scriptlet.ui.fixRequest
import app.scriptlet.ui.isOwnRequest
import app.scriptlet.ui.makeRequest
import app.scriptlet.widget.firstLook
import app.scriptlet.widget.nextDayStart
import app.scriptlet.widget.staleLabel
import java.time.LocalDateTime
import java.time.ZoneId
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Values people change without the code, and the words around them. */
class ScriptFieldsTest {
    private fun code(key: String) = SampleScripts.all[SampleScripts.keys.indexOf(key)].second

    @Test
    fun everyDeclarationInTheSamplesIsReadable() {
        for ((i, sample) in SampleScripts.all.withIndex()) {
            val declared = Regex("(?m)^\\s*// @edit ").findAll(sample.second).count()
            assertEquals(SampleScripts.keys[i], declared, scriptFields(sample.second).size)
        }
    }

    @Test
    fun everySampleAboutAPlaceLetsPeopleChangeIt() {
        val osaka = Places.search("大阪").first()
        for ((i, sample) in SampleScripts.all.withIndex()) {
            val key = SampleScripts.keys[i]
            if (!Regex("latitude=|\\blat\\b").containsMatchIn(sample.second) || key == "quake") continue
            // The night sky and the skies computed on the spot have no place to ask for.
            val fields = scriptFields(sample.second).filter { it.type == FieldType.PLACE }
            assertTrue("$key has no place field", fields.isNotEmpty())
            assertEquals(osaka.name, scriptFields(withPlace(sample.second, osaka)).first { it.type == FieldType.PLACE }.place?.name)
        }
    }

    @Test
    fun aValueSurvivesTheTripEvenWithQuotesAndNewlines() {
        val source = "// @edit text 名前 | ひとこと\nconst WHO = \"a;b\";\nconst REST = 1;\n"
        val value = "ゆう\"き\\ ; '猫'\n二行目</script>"
        val changed = withField(source, "WHO", FieldLiteral.text(value))
        val field = scriptFields(changed).single()
        assertEquals(value, field.text)
        assertEquals("名前", field.label)
        assertEquals("ひとこと", field.hint)
        assertTrue(changed.endsWith(";\nconst REST = 1;\n"))
    }

    @Test
    fun aValueTheFormCannotReadIsLeftToTheCode() {
        assertTrue(scriptFields("// @edit day 日\nconst D = today();\n").isEmpty())
        assertTrue(scriptFields("// @edit monthday 日\nconst D = \"02-31\";\n").isEmpty())
        assertTrue(scriptFields("// @edit unknown 日\nconst D = 1;\n").isEmpty())
        val code = "const D = 1;"
        assertEquals(code, withField(code, "D", "2"))
    }

    @Test
    fun editingDeadlinesKeepsKeysTheAppDoesNotKnow() {
        val source = "// @edit deadlines 期限\nconst ITEMS=[{title:\"税\",date:\"2027-03-15\",kind:\"手続き\"}];\n"
        val field = scriptFields(source).single()
        val changed = field.deadlines.map { it.copy(title = "確定申告") } + Deadline("保険", "2027-04-01", "yearly", 1200)
        val after = scriptFields(withField(source, "ITEMS", FieldLiteral.deadlines(changed))).single()
        assertTrue(after.raw.contains("手続き"))
        assertEquals(listOf("確定申告", "保険"), after.deadlines.map { it.title })
        assertEquals("確定申告、保険", fieldSummary(withField(source, "ITEMS", FieldLiteral.deadlines(changed))))
    }

    @Test
    fun placesCoverEveryPrefecture() {
        assertEquals(47, Places.all.map { it.pref }.toSet().size)
        assertTrue(Places.search("札幌").any { it.name == "札幌" })
        for (p in Places.all) assertTrue(p.name, p.lat in 24.0..46.0 && p.lon in 122.0..146.0)
    }

    @Test
    fun onlyTheCodeIsTakenFromAnAiReply() {
        val code = "// メモ\nconst widget = new ListWidget();\nScript.setWidget(widget);"
        assertEquals(code, codeFromReply("もちろんです！\n```javascript\n$code\n```\n使い方は…"))
        assertEquals(code, codeFromReply("はい、どうぞ。\n$code\nこれで表示できます。"))
        assertEquals(code, codeFromReply("例:\n```\nconst a = 1;\n```\n本体:\n```js\n$code\n```"))
        assertNull(codeFromReply("すみません、できません。"))
        assertTrue(makeRequest("習い事").contains("@edit"))
        assertTrue(makeRequest("習い事").trimEnd().endsWith("習い事"))
    }

    @Test
    fun theRequestItselfIsNeverTakenForTheReply() {
        for (request in listOf(makeRequest("習い事"), fixRequest(code("birthday"), "1行目あたり。"))) {
            assertTrue(isOwnRequest(request))
            assertNull(codeFromReply(request))
        }
        assertFalse(isOwnRequest(code("birthday")))
    }

    @Test
    fun theHomeScreenNeverShowsCodeWords() {
        for (m in listOf(
            "TypeError: undefined is not a function",
            "fetch: https のURLだけ使えます",
            "Error: HTTP 503",
            "スクリプトの最後で Script.setWidget(widget) を呼ぶか",
            "SocketTimeoutException: timeout",
        )) {
            assertFalse(m, Regex("[A-Za-z]{2,}|スクリプト").containsMatchIn(homeScreenError(m)))
        }
        assertTrue(homeScreenError("Error: 天気を取得できませんでした。通信を確認してください。").startsWith("天気を"))
    }

    @Test
    fun keptContentTellsWhenItIsFrom() {
        fun ms(t: String) = LocalDateTime.parse(t).atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()
        assertEquals("⚠ 21:05の内容", staleLabel(ms("2026-12-27T21:05"), ms("2026-12-27T23:00")))
        assertEquals("⚠ 12/26 7:00の内容", staleLabel(ms("2026-12-26T07:00"), ms("2026-12-27T23:00")))
    }

    @Test
    fun aWidgetWithoutItsOwnBackgroundIsPlacedOnAWhiteCard() {
        assertEquals("#ffffff", firstLook(code("deadline-radar")).bgHex)
        assertNull(firstLook(code("trash-day")).bgHex)
    }

    @Test
    fun untouchedCopiesFromEarlierVersionsBecomeEditable() {
        for (key in listOf("showcase-weather", "trash-day", "birthday", "deadline-radar", "payday", "lunch", "cooking", "cleaning", "analog-clock", "anim-bounce")) {
            val old = javaClass.getResource("/shipped-0.31.0/$key.js")!!.readText()
            assertEquals(key, code(key), SampleScripts.upgradePreset(old))
        }
    }

    @Test
    fun aCopyTheUserEditedKeepsTheirWords() {
        val trash = javaClass.getResource("/shipped-0.31.0/trash-day.js")!!.readText().replace("プラスチック", "ペットボトル")
        assertEquals(trash, SampleScripts.upgradePreset(trash))
        val radar = javaClass.getResource("/shipped-0.31.0/deadline-radar.js")!!.readText().replace("サブスク更新", "車検")
        val upgraded = SampleScripts.upgradePreset(radar)
        assertEquals(1, scriptFields(upgraded).size)
        assertTrue(scriptFields(upgraded).single().deadlines.any { it.title == "車検" })
    }

    @Test
    fun widgetsAreRedrawnJustAfterMidnight() {
        val tokyo = ZoneId.of("Asia/Tokyo")
        fun ms(t: String) = LocalDateTime.parse(t).atZone(tokyo).toInstant().toEpochMilli()
        assertEquals(ms("2027-01-01T00:00:05"), nextDayStart(ms("2026-12-31T23:59:59"), tokyo))
        assertEquals(ms("2027-01-02T00:00:05"), nextDayStart(ms("2027-01-01T00:00:05"), tokyo))
    }
}
