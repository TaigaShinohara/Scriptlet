package app.scriptlet

import app.scriptlet.engine.FieldLiteral
import app.scriptlet.engine.Places
import app.scriptlet.engine.SampleScripts
import app.scriptlet.engine.withField
import app.scriptlet.engine.withPlace
import java.io.File
import java.util.concurrent.TimeUnit
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test

/**
 * Runs the bundled sample scripts for real, with a fixed clock and a stub of
 * the widget API. The app's QuickJS is a native Android library, so the JVM
 * tests use Node; without Node on the PATH the script tests are skipped.
 */
class SampleScriptBehaviorTest {
    private fun code(key: String) = SampleScripts.all[SampleScripts.keys.indexOf(key)].second

    private val stub = """
        const out = [], circles = [], store = {};
        const RealDate = Date;
        let clock = 0;
        globalThis.Date = class extends RealDate {
          constructor(...a) { if (a.length) super(...a); else super(clock); }
          static now() { return clock; }
        };
        function node() {
          return new Proxy({}, { get(t, k) {
            if (k in t) return t[k];
            if (k === "then") return undefined;
            return (...a) => {
              if (k === "addText" || k === "text") out.push(String(k === "text" ? a[2] : a[0]));
              if (k === "circle") circles.push(a);
              return node();
            };
          }, set(t, k, v) { t[k] = v; return true; } });
        }
        globalThis.ListWidget = function () { return node(); };
        globalThis.Color = function () {};
        globalThis.Font = new Proxy({}, { get: () => () => ({}) });
        globalThis.Script = { setWidget() {} };
        globalThis.Storage = { get: k => k in store ? store[k] : null, set: (k, v) => { store[k] = String(v); } };
        globalThis.fetch = async () => { throw new Error("offline"); };
        const AsyncFunction = Object.getPrototypeOf(async function () {}).constructor;
        async function run(at) {
          out.length = 0; circles.length = 0; clock = RealDate.parse(at);
          await new AsyncFunction(SAMPLE)();
          return out.join("|");
        }
    """

    /** Runs [body] with the sample bound to SAMPLE; returns what it printed. */
    private fun node(key: String, body: String, edit: (String) -> String = { it }): List<String> {
        val hasNode = runCatching { ProcessBuilder("node", "-v").start().waitFor() == 0 }.getOrDefault(false)
        assumeTrue("Node is not installed", hasNode)
        val sample = File.createTempFile("sample", ".js").apply { writeText(edit(code(key))); deleteOnExit() }
        val main = File.createTempFile("run", ".js").apply {
            writeText(
                "const SAMPLE = require('fs').readFileSync(${'"'}${sample.absolutePath}${'"'}, 'utf8');\n" +
                    stub + "\n(async () => {\n" + body + "\n})().catch(e => { console.error(e); process.exit(1); });\n",
            )
            deleteOnExit()
        }
        val process = ProcessBuilder("node", main.absolutePath)
            .redirectErrorStream(true)
            .apply { environment()["TZ"] = "Asia/Tokyo" }
            .start()
        val output = process.inputStream.bufferedReader().readText()
        assertTrue(process.waitFor(30, TimeUnit.SECONDS))
        assertEquals(output, 0, process.exitValue())
        return output.trim().lines()
    }

    /** A week of forecast saved on 12/1 at 09:00; day N has a high of 10+N. */
    private val savedForecast = """
        const days = [0, 1, 2, 3, 4, 5, 6];
        store.wx_cache = JSON.stringify({
          current: { temperature_2m: 99, apparent_temperature: 98, weather_code: 0,
                     relative_humidity_2m: 50, wind_speed_10m: 3, wind_direction_10m: 0, pressure_msl: 1010 },
          hourly: { temperature_2m: days.flatMap(n => Array(24).fill(n)),
                    precipitation_probability: days.flatMap(() => Array(24).fill(0)) },
          daily: { time: days.map(n => "2026-12-0" + (n + 1)),
                   weather_code: days.map(() => 3),
                   temperature_2m_max: days.map(n => 10 + n),
                   temperature_2m_min: days.map(n => n),
                   sunrise: days.map(n => "2026-12-0" + (n + 1) + "T06:30"),
                   sunset: days.map(n => "2026-12-0" + (n + 1) + "T16:30"),
                   precipitation_probability_max: days.map(() => 0),
                   uv_index_max: days.map(() => 2) }
        });
        store.wx_cache_at = String(RealDate.parse("2026-12-01T09:00:00+09:00"));
    """

    @Test
    fun weatherFromAnEarlierDayIsShiftedToToday() {
        val (text) = node("showcase-weather", savedForecast + """console.log(await run("2026-12-03T12:00:00+09:00"));""")
        assertTrue(text, text.contains("前回 12/1 09:00"))
        assertTrue(text, text.contains("予報 ↑12° ↓2°"))
        assertTrue(text, text.contains("| 2°|"))
        assertFalse(text, text.contains("99°"))
        assertFalse(text, text.contains("体感"))
        assertFalse(text, text.contains("湿度"))
        assertEquals(text, 5, Regex("\\|曇り\\|").findAll(text).count())
    }

    @Test
    fun weatherSavedEarlierTodayKeepsItsReadings() {
        val (text) = node("showcase-weather", savedForecast + """console.log(await run("2026-12-01T12:00:00+09:00"));""")
        assertTrue(text, text.contains("前回 09:00"))
        assertTrue(text, text.contains("体感 98° ↑10° ↓0°"))
    }

    @Test
    fun weatherOlderThanItsForecastIsNotShown() {
        // The script fails, so the app keeps the earlier display and says when it is from.
        val (text) = node(
            "showcase-weather",
            savedForecast + """console.log(await run("2026-12-20T12:00:00+09:00").catch(e => "ERR " + e.message));""",
        )
        assertTrue(text, text.startsWith("ERR "))
        assertTrue(text, text.contains("通信を確認してください"))
    }

    @Test
    fun paydayLastsTheWholeDay() {
        val lines = node(
            "payday",
            """
            for (const at of ["2026-12-25T08:00", "2026-12-25T18:00", "2026-12-26T00:30"]) {
              console.log(await run(at + ":00+09:00"));
            }
            """,
        )
        assertTrue(lines[0], lines[0].contains("今日です！"))
        assertTrue(lines[1], lines[1].contains("今日です！"))
        assertTrue(lines[2], lines[2].contains("あと 30 日"))
    }

    @Test
    fun paydayOnThe31stFallsOnTheLastDayOfShortMonths() {
        val lines = node(
            "payday",
            """
            for (const at of ["2027-02-28T09:00", "2027-02-10T09:00", "2028-02-29T09:00", "2027-04-30T09:00", "2027-01-31T23:00"]) {
              console.log(await run(at + ":00+09:00"));
            }
            """,
        ) { withField(it, "PAYDAY", "31") }
        for (i in listOf(0, 2, 3, 4)) assertTrue(lines[i], lines[i].contains("今日です！"))
        assertTrue(lines[1], lines[1].contains("あと 18 日"))
    }

    @Test
    fun leapDayBirthdayComesEveryYear() {
        val lines = node(
            "birthday",
            """
            for (const at of ["2027-02-28T09:00", "2028-02-28T09:00", "2028-02-29T09:00"]) {
              console.log(await run(at + ":00+09:00"));
            }
            """,
        ) { withField(withField(it, "DAY", "\"02-29\""), "WHO", FieldLiteral.text("はるか")) }
        assertTrue(lines[0], lines[0].contains("はるかの誕生日") && lines[0].contains("今日です！"))
        assertTrue(lines[1], lines[1].contains("|1|"))
        assertTrue(lines[2], lines[2].contains("今日です！"))
    }

    @Test
    fun trashForSomeWeeksShowsOnlyInThoseWeeks() {
        // Wednesdays: 1/6 is the first, 1/13 the second, 1/27 the fourth.
        val week = listOf("", "", "", "第2・4 燃えないゴミ、びん", "", "", "")
        val lines = node(
            "trash-day",
            """
            for (const d of ["06", "13", "20", "27"]) console.log(await run("2027-01-" + d + "T09:00:00+09:00"));
            """,
        ) { withField(it, "RULES", FieldLiteral.lines(week)) }
        assertEquals(listOf("びん", "燃えないゴミ、びん", "びん", "燃えないゴミ、びん"), lines.map { it.split("|")[1] })
    }

    @Test
    fun forecastOfThePreviousPlaceIsNeverShownForTheNewOne() {
        val osaka = Places.search("大阪").first()
        val (text) = node(
            "showcase-weather",
            savedForecast + """console.log(await run("2026-12-01T12:00:00+09:00").catch(e => "ERR " + e.message));""",
        ) { withPlace(it, osaka) }
        assertTrue(text, text.startsWith("ERR "))
        assertTrue(text, text.contains("通信"))
    }

    @Test
    fun plantAndEggCountFromTheFirstRunInsteadOfAFixedDate() {
        val plant = node(
            "plant",
            """
            console.log(await run("2031-05-01T09:00:00+09:00"));
            console.log(await run("2031-05-05T09:00:00+09:00"));
            """,
        )
        assertTrue(plant[0], plant[0].contains("つぎの水やりまで 4 日") && plant[0].contains("前回から 0 日"))
        assertTrue(plant[1], plant[1].contains("今日が水やりの日！"))
        val egg = node("monster-egg", """console.log(await run("2031-05-01T09:00:00+09:00"));""")
        assertTrue(egg[0], egg[0].contains("あと 14 日"))
    }

    @Test
    fun deadlineExamplesStayInTheFuture() {
        val (text) = node("deadline-radar", """console.log(await run("2031-07-01T09:00:00+09:00"));""")
        assertEquals(text, 3, Regex("あと \\d+ 日").findAll(text).count())
    }

    @Test
    fun planetsRunCounterclockwiseSeenFromTheNorth() {
        // Around the March equinox the Earth is at heliocentric longitude 180°
        // (left of the Sun); a month later it has moved on, which is downward.
        val lines = node(
            "orbit",
            """
            for (const at of ["2026-03-20", "2026-04-20"]) {
              await run(at + "T12:00:00+09:00");
              const earth = circles.find(c => c[2] === 4.4);
              console.log(earth[0] + " " + earth[1]);
            }
            """,
        )
        val (march, april) = lines.map { line -> line.split(" ").map { it.toDouble() } }
        assertTrue(lines.toString(), march[0] < 116 - 50)
        assertTrue(lines.toString(), april[1] > march[1] + 20)
    }

    @Test
    fun computedTideIsNotTaggedAsLiveData() {
        assertFalse(SampleScripts.tags.getValue("tide").contains("📡 最新情報"))
        assertFalse(code("tide").contains("fetch("))
    }

    /** The chosen place has to reach the request, not only the title. */
    @Test
    fun aChosenPlaceIsWhatEveryForecastAsksFor() {
        val sapporo = Places.all.first { it.name == "札幌" }
        val forecasts = SampleScripts.keys.filter { "PLACE.lat" in code(it) && "api.open-meteo.com" in code(it) }
        assertTrue(forecasts.toString(), forecasts.size >= 6)
        forecasts.forEach { key ->
            val asked = node(
                key,
                """
                const urls = [];
                globalThis.fetch = async u => { urls.push(String(u)); throw new Error("offline"); };
                try { await run("2026-12-01T09:00:00+09:00"); } catch (e) {}
                console.log(urls[0]);
                """,
            ) { withPlace(it, sapporo) }.first()
            assertTrue("$key: $asked", "latitude=${sapporo.lat}&longitude=${sapporo.lon}" in asked)
        }
    }

    /** Making the lists editable must not change what anyone sees today. */
    @Test
    fun editableListsShowTheSameThingAsBefore() {
        val body = """
            const days = [];
            for (let d = 1; d <= 28; d++) days.push(await run("2026-12-" + String(d).padStart(2, "0") + "T09:00:00+09:00"));
            console.log(JSON.stringify(days));
        """
        for (key in listOf("lunch", "cooking", "cleaning")) {
            val before = javaClass.getResource("/shipped-0.31.0/$key.js")!!.readText()
            assertEquals(key, node(key, body) { before }, node(key, body))
        }
    }

    @Test
    fun aListLineWithoutAHintIsShownAsItIs() {
        val text = node("lunch", """console.log(await run("2026-12-01T09:00:00+09:00"));""") {
            withField(it, "MENU", FieldLiteral.lines(listOf("駅前のそば屋")))
        }.single()
        assertTrue(text, "駅前のそば屋" in text && "undefined" !in text)
    }

    /** A sample that swallows the failure would paint it over the content the app keeps. */
    @Test
    fun withoutAConnectionEverySampleLeavesTheEarlierContentAlone() {
        val online = SampleScripts.keys.filter { "await fetch(" in code(it) }
        assertTrue(online.toString(), online.size >= 11)
        online.forEach { key ->
            val said = node(
                key,
                """
                let said = "FINISHED";
                try { await run("2026-12-01T09:00:00+09:00"); } catch (e) { said = e.message; }
                console.log(said);
                """,
            ).single()
            assertTrue("$key: $said", Regex("[ぁ-ん]").containsMatchIn(said) && "offline" !in said)
        }
    }
}
