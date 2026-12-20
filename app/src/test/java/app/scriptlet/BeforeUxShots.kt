package app.scriptlet

import android.content.Context
import android.content.ContextWrapper
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.Surface
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import app.cash.paparazzi.DeviceConfig
import app.cash.paparazzi.Paparazzi
import com.android.resources.NightMode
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
import org.junit.BeforeClass
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

/**
 * Extra renders of the app as it stood for the beginner review:
 * large text, dark mode, empty list, error, help, and the size dialog.
 * These are evidence, not a contract for layout pixels.
 */
class BeforeUxScale {
    companion object {
        @BeforeClass @JvmStatic
        fun patchNullBuildFields() = ScreenshotTest.patchNullBuildFields()
    }

    @get:Rule
    val paparazzi = Paparazzi(deviceConfig = DeviceConfig.PIXEL_5.copy(fontScale = 1.3f))

    @get:Rule
    val storage = TemporaryFolder()

    @Test
    fun feed_largeText() {
        val store = seededStore(storage, paparazzi)
        val previews = runBlocking { FeedPreviews.load(paparazzi.context) }
        paparazzi.snapshot {
            ScriptletTheme {
                Surface(modifier = Modifier.fillMaxSize()) {
                    CompositionLocalProvider(LocalCanvasDispatcher provides Dispatchers.Unconfined) {
                        FeedScreen(
                            store = store,
                            listState = remember { androidx.compose.foundation.lazy.LazyListState() },
                            onOpenScript = {},
                            initialPreviews = previews,
                        )
                    }
                }
            }
        }
    }

    @Test
    fun editor_largeText() {
        val store = seededStore(storage, paparazzi)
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
                    )
                }
            }
        }
    }

    @Test
    fun onboarding_largeText() {
        val store = seededStore(storage, paparazzi)
        paparazzi.snapshot {
            ScriptletTheme {
                Surface(modifier = Modifier.fillMaxSize()) {
                    OnboardingScreen(
                        onPlace = { _, _, _ -> },
                        onSkip = {},
                    )
                }
            }
        }
    }
}

class BeforeUxNight {
    companion object {
        @BeforeClass @JvmStatic
        fun patchNullBuildFields() = ScreenshotTest.patchNullBuildFields()
    }

    @get:Rule
    val paparazzi = Paparazzi(
        deviceConfig = DeviceConfig.PIXEL_5.copy(nightMode = NightMode.NIGHT),
    )

    @get:Rule
    val storage = TemporaryFolder()

    @Test
    fun editor_dark() {
        val store = seededStore(storage, paparazzi)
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
                    )
                }
            }
        }
    }

    @Test
    fun onboarding_dark() {
        val store = seededStore(storage, paparazzi)
        paparazzi.snapshot {
            ScriptletTheme {
                Surface(modifier = Modifier.fillMaxSize()) {
                    OnboardingScreen(
                        onPlace = { _, _, _ -> },
                        onSkip = {},
                    )
                }
            }
        }
    }
}

class BeforeUxStates {
    companion object {
        @BeforeClass @JvmStatic
        fun patchNullBuildFields() = ScreenshotTest.patchNullBuildFields()
    }

    @get:Rule
    val paparazzi = Paparazzi(deviceConfig = DeviceConfig.PIXEL_5)

    @get:Rule
    val storage = TemporaryFolder()

    @Test
    fun list_empty() {
        val store = seededStore(storage, paparazzi)
        store.scripts.value.map { it.id }.forEach { store.delete(it) }
        paparazzi.snapshot {
            ScriptletTheme {
                Surface(modifier = Modifier.fillMaxSize()) {
                    val context = LocalContext.current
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
    fun editor_error() {
        val store = seededStore(storage, paparazzi)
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
                        initialResult = RunResult.Error("Unexpected token", 4, emptyList()),
                    )
                }
            }
        }
    }

    @Test
    fun onboarding_offer() {
        runBlocking { FeedPreviews.load(paparazzi.context) }
        paparazzi.snapshot {
            ScriptletTheme {
                Surface(modifier = Modifier.fillMaxSize()) {
                    OnboardingScreen(
                        onPlace = { _, _, _ -> },
                        onSkip = {},
                        startOnOfferFor = "showcase-weather",
                    )
                }
            }
        }
    }

    @Test
    fun help_top() {
        paparazzi.snapshot {
            ScriptletTheme {
                Surface(modifier = Modifier.fillMaxSize()) {
                    HelpScreen(onBack = {}, onReplayOnboarding = {})
                }
            }
        }
    }

    @Test
    fun pin_dialog() {
        paparazzi.snapshot {
            ScriptletTheme {
                Surface(modifier = Modifier.fillMaxSize()) {
                    Box(Modifier.fillMaxSize()) {
                        PinKindDialog(
                            scriptName = "東京の天気",
                            code = "const widget = new ListWidget();",
                            onDismiss = {},
                            onConfirm = {},
                        )
                    }
                }
            }
        }
    }
}

private fun seededStore(storage: TemporaryFolder, paparazzi: Paparazzi): ScriptStore {
    val files = storage.newFolder()
    val context = object : ContextWrapper(paparazzi.context) {
        override fun getApplicationContext(): Context = this
        override fun getFilesDir(): File = files
    }
    var nextId = 0L
    return ScriptStore(context) { UUID(0, ++nextId).toString() }
}
