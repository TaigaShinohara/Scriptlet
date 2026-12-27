package app.scriptlet

import android.content.Context
import android.content.ContextWrapper
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember

import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.Surface
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import app.cash.paparazzi.DeviceConfig
import app.cash.paparazzi.Paparazzi
import app.scriptlet.data.ScriptStore
import app.scriptlet.engine.RunResult
import app.scriptlet.engine.SampleScripts
import app.scriptlet.engine.ScriptEngine
import app.scriptlet.ui.FeedPreviews
import app.scriptlet.ui.FeedScreen
import app.scriptlet.ui.LocalCanvasDispatcher
import app.scriptlet.ui.OnboardingScreen
import app.scriptlet.ui.ScriptletTheme
import java.io.File
import java.util.UUID
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

/** Snapshots use bundled samples and do not run JavaScript or request network data. */
class ScreenshotTest {

    companion object {
        /**
         * Paparazzi copies android.os.Build fields from layoutlib's
         * _Original_Build, whose FINGERPRINT (and a few siblings) are null
         * in the generic layoutlib build. Compose's PrefetchScheduler
         * static init calls toLowerCase() on FINGERPRINT and NPEs, which
         * kills any screen using a lazy layout. Fill the nulls with
         * harmless values before anything composes.
         */
        @org.junit.BeforeClass
        @JvmStatic
        fun patchNullBuildFields() {
            val unsafeClass = Class.forName("sun.misc.Unsafe")
            val theUnsafe = unsafeClass.getDeclaredField("theUnsafe")
            theUnsafe.isAccessible = true
            val unsafe = theUnsafe.get(null)
            val putObject = unsafeClass.getMethod(
                "putObject", Any::class.java, Long::class.javaPrimitiveType, Any::class.java
            )
            val staticFieldBase = unsafeClass.getMethod("staticFieldBase", java.lang.reflect.Field::class.java)
            val staticFieldOffset = unsafeClass.getMethod("staticFieldOffset", java.lang.reflect.Field::class.java)
            for (name in listOf("FINGERPRINT", "BRAND", "MODEL", "DEVICE", "PRODUCT", "MANUFACTURER")) {
                val field = android.os.Build::class.java.getField(name)
                if (field.get(null) == null) {
                    putObject.invoke(
                        unsafe,
                        staticFieldBase.invoke(unsafe, field),
                        staticFieldOffset.invoke(unsafe, field),
                        "paparazzi"
                    )
                }
            }
        }
    }

    @get:Rule
    val paparazzi = Paparazzi(deviceConfig = DeviceConfig.PIXEL_5)

    @get:Rule
    val storage = TemporaryFolder()

    private fun seededStore(): ScriptStore {
        val files = storage.newFolder()
        val context = object : ContextWrapper(paparazzi.context) {
            override fun getApplicationContext(): Context = this
            override fun getFilesDir(): File = files
        }
        // Use the normal seed path with fresh storage and stable tile colors.
        var nextId = 0L
        return ScriptStore(context) { UUID(0, ++nextId).toString() }
    }

    @Test
    fun listScreen_seededTemplates() {
        val store = seededStore()
        paparazzi.snapshot {
            ScriptletTheme {
                Surface(modifier = Modifier.fillMaxSize()) {
                    val context = LocalContext.current
                    // Layoutlib has no launcher widget host. Model that empty
                    // state without making a request to an unsupported service.
                    val withoutWidgetHost = remember(context) {
                        object : ContextWrapper(context) {
                            override fun getSystemService(name: String): Any? =
                                if (name == APPWIDGET_SERVICE) null else super.getSystemService(name)
                        }
                    }
                    CompositionLocalProvider(LocalContext provides withoutWidgetHost) {
                        ListScreen(
                            store = store,
                            onOpen = {},
                            onNew = { _, _, _ -> },
                            onHelp = {},
                        )
                    }
                }
            }
        }
    }

    @Test
    fun onboarding_firstPage() {
        val store = seededStore()
        paparazzi.snapshot {
            ScriptletTheme {
                Surface(modifier = Modifier.fillMaxSize()) {
                    OnboardingScreen(
                        onPlace = { _, _, _ -> },
                        onSkip = {},
                        initialPreviews = runBlocking { FeedPreviews.load(paparazzi.context) },
                    )
                }
            }
        }
    }

    @Test
    fun feedScreen_presetCards() {
        val store = seededStore()
        val previews = runBlocking { FeedPreviews.load(paparazzi.context) }
        assertEquals(SampleScripts.keys.toSet(), previews.keys)
        paparazzi.snapshot {
            ScriptletTheme {
                Surface(modifier = Modifier.fillMaxSize()) {
                    CompositionLocalProvider(LocalCanvasDispatcher provides Dispatchers.Unconfined) {
                        FeedScreen(
                            store = store,
                            listState = remember { LazyListState() },
                            onOpenSample = { _, _, _ -> },
                            initialPreviews = previews,
                        )
                    }
                }
            }
        }
    }

    @Test
    fun editorScreen_weatherTemplateLoaded() {
        val store = seededStore()
        val tree = runBlocking { FeedPreviews.load(paparazzi.context) }.getValue("showcase-weather")
        val weatherCode = SampleScripts.all[SampleScripts.keys.indexOf("showcase-weather")].second
        val weather = store.scripts.value.single { it.code == weatherCode }
        paparazzi.snapshot {
            ScriptletTheme {
                Surface(modifier = Modifier.fillMaxSize()) {
                    EditorScreen(
                        store = store,
                        engine = ScriptEngine(store),
                        draft = remember { EditorDraft(weather) },
                        onBack = {},
                        livePreview = false,
                        initialResult = RunResult.Success(tree, emptyList()),
                    )
                }
            }
        }
    }
}
