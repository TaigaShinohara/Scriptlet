package app.scriptlet

import app.scriptlet.data.ScriptItem
import app.scriptlet.engine.FETCH_DEADLINE_MS
import app.scriptlet.engine.ImageResolver
import app.scriptlet.engine.MAX_CANVAS_PIXELS
import app.scriptlet.engine.MAX_STORAGE_FILE_CHARS
import app.scriptlet.engine.MAX_STORAGE_SCRIPT_CHARS
import app.scriptlet.engine.MAX_STORAGE_VALUE_CHARS
import app.scriptlet.engine.MAX_WIDGET_CANVAS_BYTES
import app.scriptlet.engine.SCRIPT_RUN_GRACE_MS
import app.scriptlet.engine.SampleScripts
import app.scriptlet.engine.WIDGET_RUN_BUDGET_MS
import app.scriptlet.engine.WIDGET_SCRIPT_BUDGET_MS
import app.scriptlet.engine.WidgetNode
import app.scriptlet.engine.canvasAreaScale
import app.scriptlet.engine.canvasPixelSize
import app.scriptlet.engine.cssHexToAndroid
import app.scriptlet.engine.existingTemplateId
import app.scriptlet.engine.fetchAttemptDeadlineNs
import app.scriptlet.engine.PRIVATE_NET_MESSAGE
import app.scriptlet.engine.Prelude
import app.scriptlet.engine.httpsOnlyRefusal
import app.scriptlet.engine.isBlockedAddress
import app.scriptlet.engine.privateAddressRefusal
import app.scriptlet.engine.readCapped
import app.scriptlet.engine.refusalForFetchTarget
import app.scriptlet.engine.resolveRedirect
import app.scriptlet.engine.webLinkOrNull
import java.net.InetAddress
import app.scriptlet.engine.scriptTitleFromCode
import app.scriptlet.engine.scriptWantsAnimation
import app.scriptlet.engine.storageLimitMessage
import app.scriptlet.widget.AnimLoopStep
import app.scriptlet.widget.AnimWidgetReceiver
import app.scriptlet.widget.WidgetKinds
import app.scriptlet.widget.animLoopStep
import app.scriptlet.ui.bundledDataSources
import app.scriptlet.widget.canvasFitScale
import app.scriptlet.widget.glanceChildGroups
import app.scriptlet.widget.innerWidth
import java.io.IOException
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class ReviewRegressionTest {
    @Test
    fun hugeImagesAreShrunkWhileDecoding() {
        assertEquals(1, ImageResolver.sampleSizeFor(512, 100))
        assertEquals(2, ImageResolver.sampleSizeFor(513, 513))
        assertEquals(64, ImageResolver.sampleSizeFor(30_000, 30_000))
    }

    @Test
    fun rockPaperScissorsAdviceNamesTheRightHands() {
        val code = SampleScripts.all[SampleScripts.keys.indexOf("janken")].second
        assertTrue(code.contains("""name: "グー", win: "✋ パー", lose: "✌ チョキ""""))
        assertTrue(code.contains("""name: "チョキ", win: "✊ グー", lose: "✋ パー""""))
        assertTrue(code.contains("""name: "パー", win: "✌ チョキ", lose: "✊ グー""""))
    }

    @Test
    fun onlyTheAnimationProviderLeavesTheGlanceUpdatePath() {
        assertTrue(WidgetKinds.isAnimProvider(AnimWidgetReceiver::class.java.name))
        WidgetKinds.receiverClasses.forEach { assertFalse(WidgetKinds.isAnimProvider(it.name)) }
        assertFalse(WidgetKinds.isAnimProvider(null))
    }

    @Test
    fun readsFullResponseAtLimit() {
        val bytes = ByteArray(10_000) { it.toByte() }
        assertArrayEquals(bytes, bytes.inputStream().readCapped(bytes.size))
        assertArrayEquals(bytes, bytes.inputStream().readCapped(bytes.size + 1))
    }

    @Test
    fun rejectsResponseThatExceedsLimitByOneByte() {
        // The first read fills the normal buffer, and the last crosses the cap.
        assertThrows(IOException::class.java) {
            ByteArray(10_001).inputStream().readCapped(10_000)
        }
    }

    @Test
    fun glanceGroupsPreserveEveryChildWithinTheContainerLimit() {
        val nodes = (1..102).map { WidgetNode(type = "text", value = "Item $it") }
        assertEquals(nodes, flattenGlanceGroups(nodes))
    }

    @Test
    fun glanceGroupsKeepFlexibleSpacersInTheSameParentWhenPossible() {
        val fixed = List(8) { WidgetNode(type = "text", value = "Item $it") }
        val space = WidgetNode(type = "spacer", length = -1)
        val nodes = fixed + space + fixed + space + fixed
        val groups = glanceChildGroups(nodes)
        assertEquals(listOf(8, 1, 8, 1, 8), groups.map { it.size })
        assertEquals(nodes, flattenGlanceGroups(nodes))
    }

    @Test
    fun widgetHostWaitsLongerThanAFullFetchSoTheScriptCanUseItsCache() {
        // The old 18s host cap was shorter than the 28s fetch, so a slow
        // network never reached the script's catch.
        assertTrue(WIDGET_SCRIPT_BUDGET_MS > FETCH_DEADLINE_MS)
        assertEquals(FETCH_DEADLINE_MS + SCRIPT_RUN_GRACE_MS, WIDGET_SCRIPT_BUDGET_MS)
        assertTrue(WIDGET_RUN_BUDGET_MS > WIDGET_SCRIPT_BUDGET_MS)
        assertTrue(SCRIPT_RUN_GRACE_MS >= 2_000L)
    }

    @Test
    fun fetchKeepsItsFullWindowWhenTheCallerHasNoBudget() {
        val now = 1_000_000_000_000L
        val deadline = fetchAttemptDeadlineNs(now, Long.MAX_VALUE)
        assertEquals(now + FETCH_DEADLINE_MS * 1_000_000L, deadline)
    }

    @Test
    fun fetchStopsEarlyEnoughForTheScriptCatchToRun() {
        val now = 5_000_000_000L
        val budgetMs = FETCH_DEADLINE_MS + SCRIPT_RUN_GRACE_MS
        val runDeadline = now + budgetMs * 1_000_000L
        val deadline = fetchAttemptDeadlineNs(now, runDeadline)
        val fetchEndsMs = (deadline - now) / 1_000_000L
        val leftForCatchMs = (runDeadline - deadline) / 1_000_000L
        assertEquals(FETCH_DEADLINE_MS, fetchEndsMs)
        assertTrue(leftForCatchMs >= SCRIPT_RUN_GRACE_MS)
    }

    @Test
    fun shortCallerBudgetFailsTheFetchWhileLeavingTheCatchSomeTime() {
        val now = 0L
        val runDeadline = 10_000L * 1_000_000L
        val deadline = fetchAttemptDeadlineNs(now, runDeadline)
        assertEquals(runDeadline - SCRIPT_RUN_GRACE_MS * 1_000_000L, deadline)
        assertTrue(deadline < now + FETCH_DEADLINE_MS * 1_000_000L)
    }

    @Test
    fun animationLoopParksWhileTheScreenIsOffAndWidgetsRemain() {
        assertEquals(AnimLoopStep.ParkUntilScreenOn, animLoopStep(screenOn = false, widgetCount = 2))
        assertEquals(AnimLoopStep.Render, animLoopStep(screenOn = true, widgetCount = 2))
        assertEquals(AnimLoopStep.CountEmpty, animLoopStep(screenOn = false, widgetCount = 0))
        assertEquals(AnimLoopStep.CountEmpty, animLoopStep(screenOn = true, widgetCount = 0))
    }

    @Test
    fun eightDigitCssColorsPutTransparencyFirst() {
        assertEquals("#2effffff", cssHexToAndroid("#ffffff2e"))
        assertEquals("#18000000", cssHexToAndroid("#00000018"))
        assertEquals("#112233", cssHexToAndroid("#112233"))
        assertEquals("#abc", cssHexToAndroid(" #abc "))
    }

    @Test
    fun weatherCanvasesTogetherStayUnderTheBinderBudget() {
        val sizes = listOf(304 to 76, 304 to 40, 304 to 130)
        val areas = sizes.map { (w, h) -> canvasPixelSize(w, h).let { it.first * it.second } }
        val bytes = areas.map { it * 4 }
        assertTrue(bytes.sum() > MAX_WIDGET_CANVAS_BYTES)
        val scale = canvasAreaScale(bytes)
        val fitted = areas.mapIndexed { index, area ->
            val cap = (area * scale * scale).toInt().coerceAtLeast(1)
            val (w, h) = canvasPixelSize(sizes[index].first, sizes[index].second, cap)
            w * h * 4
        }
        assertTrue(fitted.sum() <= MAX_WIDGET_CANVAS_BYTES)
    }

    @Test
    fun oneCanvasStaysUnderItsOwnCap() {
        val (w, h) = canvasPixelSize(400, 400)
        assertTrue(w * h <= MAX_CANVAS_PIXELS)
        assertTrue(w >= 1 && h >= 1)
    }

    @Test
    fun httpAddressesAreRefusedBeforeAnyConnection() {
        assertNull(httpsOnlyRefusal("https://example.com/a"))
        assertEquals("このアプリでは https だけ使えます", httpsOnlyRefusal("http://example.com/a"))
        assertEquals("fetch: https のURLだけ使えます", httpsOnlyRefusal("file:///tmp/x"))
    }

    @Test
    fun storageRefusesOversizedValues() {
        assertNull(storageLimitMessage(10, 10, 10))
        assertTrue(storageLimitMessage(MAX_STORAGE_VALUE_CHARS + 1, 0, 0)!!.contains("1件"))
        assertTrue(storageLimitMessage(10, MAX_STORAGE_SCRIPT_CHARS + 1, 0)!!.contains("このスクリプト"))
        assertTrue(storageLimitMessage(10, 10, MAX_STORAGE_FILE_CHARS + 1)!!.contains("全体"))
    }

    @Test
    fun animationScriptsAreRecognizedForThePinChooser() {
        assertTrue(scriptWantsAnimation("var x = Script.animate(function(){ return null })"))
        assertTrue(scriptWantsAnimation("Script . animate ("))
        assertFalse(scriptWantsAnimation("var animate = 1"))
    }

    @Test
    fun recoveredScriptTitleComesFromTheFirstComment() {
        assertEquals(
            "東京の天気",
            scriptTitleFromCode("// プリセット: 東京の天気\nfunction x(){}", "abcdef012345"),
        )
        assertEquals("abcdef01", scriptTitleFromCode("function x(){}", "abcdef012345"))
    }

    @Test
    fun onboardingOpensTheSeededTemplateInsteadOfACopy() {
        val weatherIndex = SampleScripts.keys.indexOf("showcase-weather")
        val weather = SampleScripts.all[weatherIndex]
        val seeded = ScriptItem("id-weather", weather.first, weather.second, 1L)
        assertEquals("id-weather", existingTemplateId(listOf(seeded), "別名", weather.second))
        val upgraded = seeded.copy(code = weather.second + "\n// upgraded")
        assertEquals("id-weather", existingTemplateId(listOf(upgraded), weather.first, weather.second))
        assertNull(existingTemplateId(emptyList(), weather.first, weather.second))
        val helloIndex = SampleScripts.keys.indexOf("hello")
        val hello = SampleScripts.all[helloIndex]
        val helloItem = ScriptItem("id-hello", hello.first, hello.second + "\n// x", 1L)
        assertNull(existingTemplateId(listOf(helloItem), hello.first, hello.second))
    }

    @Test
    fun kaleidoscopeRingUsesTheDocumentedArgumentOrder() {
        val code = SampleScripts.all[SampleScripts.keys.indexOf("kaleido")].second
        assertTrue(code.contains("cv.ring(cx,cy,88,2,0,360,\"#00000022\")"))
        assertFalse(code.contains("cv.ring(cx,cy,88,2,\"#00000022\",0,360)"))
    }

    @Test
    fun deletedScriptIsNamedDifferentlyFromAnUnconfiguredWidget() {
        assertEquals("天気", placedWidgetCaption("id", "天気"))
        assertEquals("削除されたので選び直してください", placedWidgetCaption("missing", null))
        assertEquals("未設定（スクリプトが選ばれていません）", placedWidgetCaption(null, null))
    }

    @Test
    fun fetchReportsTheRealStatusAndStillThrowsOnHttpErrors() {
        assertFalse(Prelude.SOURCE.contains("status: 200"))
        assertTrue(Prelude.SOURCE.contains("ok: status >= 200 && status < 300"))
        assertTrue(Prelude.SOURCE.contains("error.status = status"))
        assertTrue(Prelude.SOURCE.contains("throw error"))
    }

    @Test
    fun fetchRefusesPrivateAndLoopbackTargets() {
        assertEquals(PRIVATE_NET_MESSAGE, privateAddressRefusal("https://127.0.0.1/secret"))
        assertEquals(PRIVATE_NET_MESSAGE, privateAddressRefusal("https://10.1.2.3/a"))
        assertEquals(PRIVATE_NET_MESSAGE, privateAddressRefusal("https://192.168.0.8/a"))
        assertEquals(PRIVATE_NET_MESSAGE, privateAddressRefusal("https://172.16.5.5/a"))
        assertEquals(PRIVATE_NET_MESSAGE, privateAddressRefusal("https://169.254.1.1/a"))
        assertEquals(PRIVATE_NET_MESSAGE, privateAddressRefusal("https://localhost/a"))
        assertEquals(PRIVATE_NET_MESSAGE, refusalForFetchTarget("https://[::1]/a"))
        assertNull(privateAddressRefusal("https://8.8.8.8/"))
        assertEquals("このアプリでは https だけ使えます", refusalForFetchTarget("http://8.8.8.8/"))
        assertTrue(isBlockedAddress(InetAddress.getByName("100.64.0.1")))
        assertTrue(isBlockedAddress(InetAddress.getByName("0.0.0.1")))
        assertFalse(isBlockedAddress(InetAddress.getByName("1.1.1.1")))
    }

    @Test
    fun redirectsAreResolvedAndRechecked() {
        assertEquals(
            "https://192.168.1.9/next",
            resolveRedirect("https://example.com/a", "https://192.168.1.9/next"),
        )
        assertEquals(
            "https://example.com/next",
            resolveRedirect("https://example.com/dir/a", "/next"),
        )
        assertEquals(PRIVATE_NET_MESSAGE, refusalForFetchTarget("https://192.168.1.9/next"))
        assertNull(resolveRedirect("https://example.com/a", "   "))
    }

    @Test
    fun linksOpenOnlyWebAddresses() {
        assertEquals("https://example.com/a", webLinkOrNull(" https://example.com/a "))
        assertEquals("http://example.com/a", webLinkOrNull("http://example.com/a"))
        assertNull(webLinkOrNull("intent://scan/#Intent;end"))
        assertNull(webLinkOrNull("file:///etc/passwd"))
        assertNull(webLinkOrNull("javascript:alert(1)"))
        assertNull(webLinkOrNull(null))
    }

    private fun flattenGlanceGroups(nodes: List<WidgetNode>): List<WidgetNode> {
        val groups = glanceChildGroups(nodes)
        assertTrue(groups.size <= 10)
        return groups.flatMap { group ->
            if (group.size == 1) group else flattenGlanceGroups(group)
        }
    }

    @Test
    fun canvasWiderThanTheWidgetShrinksAndSmallerOnesKeepTheirSize() {
        // 300dp weather canvas in a 292dp wide widget with 14dp padding each side.
        val root = WidgetNode(type = "widget", padding = listOf(14, 14, 14, 14))
        val room = innerWidth(root, 292f, isRoot = true)
        assertEquals(264f, room, 0f)
        assertEquals(264f, 300 * canvasFitScale(300, room), 0.01f)
        assertEquals(1f, canvasFitScale(120, room), 0f)
        assertEquals(1f, canvasFitScale(300, 0f), 0f)
        val fixed = WidgetNode(type = "stack", width = 100)
        assertEquals(100f, innerWidth(fixed, 264f, isRoot = false), 0f)
    }

    @Test
    fun everyServiceTheSamplesFetchFromIsCredited() {
        val fetched = SampleScripts.all.flatMap { (_, code) ->
            Regex("""https://(?:api\.|ja\.)?([a-z0-9-]+\.[a-z.]+)/[^"]*"(?:\s*\+|\)|;)""").findAll(code)
                .map { it.groupValues[1] }.toList()
        }.toSet() - setOf("nta.go.jp", "tax.metro.tokyo.lg.jp")
        assertTrue(fetched.isNotEmpty())
        fetched.forEach { host -> assertTrue(host, bundledDataSources.any { host in it.url }) }
        val uncredited = SampleScripts.all.filter { (_, code) -> "api.open-meteo.com" in code && "Weather data by Open-Meteo.com" !in code }
        assertEquals(emptyList<String>(), uncredited.map { it.first })
    }
}
