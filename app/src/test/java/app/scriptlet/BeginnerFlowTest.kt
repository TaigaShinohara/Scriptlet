package app.scriptlet

import app.scriptlet.engine.SampleScripts
import app.scriptlet.engine.WidgetNode
import app.scriptlet.engine.editorOpensOnTheWriting
import app.scriptlet.engine.sampleKeyForExactCode
import app.scriptlet.ui.isOnboardingComplete
import app.scriptlet.ui.onboardingOffer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** The first-run choices and the words around placing a widget. */
class BeginnerFlowTest {

    @Test
    fun finishedOnboardingStaysFinished() {
        assertFalse(isOnboardingComplete(0))
        assertTrue(isOnboardingComplete(3))
        assertTrue(isOnboardingComplete(4))
    }

    @Test
    fun weatherWishOffersThatSampleOnTheHomeScreen() {
        val offer = onboardingOffer("showcase-weather")
        assertEquals("showcase-weather", offer.sampleKey)
        assertEquals("ホーム画面に置く", offer.primary)
        assertEquals("ほかの見本を見る", offer.secondary)
        val name = SampleScripts.all[SampleScripts.keys.indexOf("showcase-weather")].first
        assertTrue(offer.body.contains(name))
    }

    @Test
    fun unsureWishGoesToTheSamples() {
        val offer = onboardingOffer(null)
        assertNull(offer.sampleKey)
        assertEquals("見本を見る", offer.primary)
        assertNull(offer.secondary)
    }

    @Test
    fun unknownSampleKeyDoesNotInventAScript() {
        val offer = onboardingOffer("does-not-exist")
        assertEquals("does-not-exist", offer.sampleKey)
        assertTrue(offer.body.contains("見本"))
    }

    @Test
    fun samplesOpenOnTheWidgetAndABlankPageOpensOnTheWriting() {
        val weather = SampleScripts.all[SampleScripts.keys.indexOf("showcase-weather")].second
        assertFalse(editorOpensOnTheWriting(weather))
        assertEquals("showcase-weather", sampleKeyForExactCode(weather))
        assertTrue(editorOpensOnTheWriting("// ここにスクリプトを書く\nconst widget = new ListWidget();\n"))
        assertNull(sampleKeyForExactCode("const widget = new ListWidget();\n"))
    }

    @Test
    fun pinFailureTellsYouTheManualWay() {
        assertTrue(pinResultMessage(true).contains("確認"))
        val denied = pinResultMessage(false)
        assertTrue(denied.contains("長押し"))
        assertTrue(denied.contains("ウィジェット"))
    }

    @Test
    fun editorPreviewKeepsTheTitleAndDropsTheChart() {
        val title = WidgetNode(type = "text", value = "東京の天気")
        val node = WidgetNode(
            type = "widget",
            children = listOf(
                title,
                WidgetNode(type = "spacer"),
                WidgetNode(type = "canvas"),
                WidgetNode(type = "text", value = "週の天気"),
            ),
        )
        val hero = previewHero(node)
        assertEquals(listOf("text"), hero.children.map { it.type })
        assertEquals("東京の天気", hero.children.single().value)
    }

    @Test
    fun englishEngineErrorsBecomePlainJapanese() {
        assertEquals(
            "見本の書き方と見比べてください。",
            plainError("Unexpected token", hasLine = true),
        )
        assertTrue(plainError("40秒以内に終わりませんでした", hasLine = false).contains("40秒"))
    }

    @Test
    fun editorPreviewKeepsADrawingThatIsTheWholeWidget() {
        val node = WidgetNode(type = "widget", children = listOf(WidgetNode(type = "canvas")))
        assertEquals(1, previewHero(node).children.size)
    }
}
