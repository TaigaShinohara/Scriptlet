package app.scriptlet

import android.Manifest
import android.appwidget.AppWidgetManager
import android.content.ComponentName
import android.content.Context
import android.provider.Settings
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.LocalActivityResultRegistryOwner
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.clickable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.background
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.Color
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.wrapContentHeight
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FloatingActionButton
import app.scriptlet.ui.ToolbarAction
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.RadioButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.togetherWith
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import app.scriptlet.data.ScriptItem
import app.scriptlet.data.ScriptStore
import app.scriptlet.engine.AiStatus
import app.scriptlet.engine.OnDeviceAi
import app.scriptlet.ui.AiReport
import app.scriptlet.ui.AiReportDialog
import app.scriptlet.ui.AiMakerScreen
import app.scriptlet.ui.MyPlace
import app.scriptlet.ui.PersonalFields
import app.scriptlet.ui.codeFromReply
import app.scriptlet.ui.fixRequest
import app.scriptlet.ui.isOwnRequest
import app.scriptlet.ui.NO_REPLY_MESSAGE
import app.scriptlet.ui.readClipboard
import app.scriptlet.ui.sendToAi
import app.scriptlet.ui.PublicLinks
import app.scriptlet.ui.bundledDataSources
import app.scriptlet.engine.RunResult
import app.scriptlet.engine.fieldSummary
import app.scriptlet.engine.isConnectionTrouble
import app.scriptlet.engine.plainError
import app.scriptlet.engine.scriptFields
import app.scriptlet.engine.withField
import app.scriptlet.engine.withPlace
import app.scriptlet.engine.SampleScripts
import app.scriptlet.engine.ScriptEngine
import app.scriptlet.engine.scriptWantsAnimation
import app.scriptlet.ui.Tokens
import app.scriptlet.ui.WidgetPreview
import android.content.Intent
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableIntStateOf
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.withResumed
import app.scriptlet.widget.ScriptletWidgetReceiver
import app.scriptlet.widget.WidgetConfigActivity
import app.scriptlet.widget.WidgetConfigStore
import app.scriptlet.widget.WidgetAnimator
import app.scriptlet.widget.WidgetKinds
import app.scriptlet.widget.needsNotificationPermission
import kotlinx.coroutines.launch

class MainActivity : ComponentActivity() {
    private val store by lazy { app.scriptlet.data.StoreProvider.get(this) }
    private val engineInstance = lazy { ScriptEngine(store) }
    private val engine by engineInstance
    private val session by lazy { ViewModelProvider(this)[ScriptletSession::class.java] }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // Animation lane: if animated widgets are placed, (re)start their
        // frame service now — app-open is a reliable foreground start point,
        // and WidgetAnimator no-ops when none exist.
        WidgetAnimator.start(this)
        setContent {
            app.scriptlet.ui.ScriptletTheme {
                androidx.compose.material3.Surface(modifier = Modifier.fillMaxSize()) {
                    ScriptletApp(store, engine, session)
                }
            }
        }
    }

    override fun onDestroy() {
        if (engineInstance.isInitialized()) engine.close()
        super.onDestroy()
    }
}

/** One-line summary for pickers: stored description, else sample description by name, else the first real code line. */
/** Splits a leading emoji cluster off a script name for the list tile: (emoji, rest). */
fun splitLeadingEmoji(name: String): Pair<String?, String> {
    var idx = 0
    var found = false
    while (idx < name.length) {
        val cp = name.codePointAt(idx)
        val pictographic = cp in 0x1F000..0x1FAFF || cp in 0x2600..0x27BF ||
            cp in 0x2300..0x23FF || cp in 0x2B00..0x2BFF
        val glue = cp == 0xFE0F || cp == 0x200D || cp == 0x20E3
        if (pictographic) {
            found = true
            idx += Character.charCount(cp)
        } else if (glue && found) {
            idx += Character.charCount(cp)
        } else {
            break
        }
    }
    if (!found) return null to name
    val rest = name.substring(idx).trim()
    return name.substring(0, idx) to rest.ifEmpty { name }
}

/**
 * Face tile for a script: its leading emoji (or first letter) on a soft
 * brand tint, rotated through the 4 brand roles by a stable seed hash.
 * Shared by the list cards and the new-script chooser so a script looks
 * like the same friendly tool in both places.
 */
@Composable
fun EmojiTile(name: String, seed: String, size: Dp = 48.dp, emojiSize: Int = 24) {
    val (emoji, _) = splitLeadingEmoji(name)
    val tileTints = listOf(Tokens.Pink, Tokens.Orange, Tokens.Purple, Tokens.Sky)
    val tint = tileTints[(seed.hashCode() and Int.MAX_VALUE) % tileTints.size]
    Box(
        modifier = Modifier.size(size)
            .background(tint.copy(alpha = 0.16f), RoundedCornerShape(16.dp)),
        contentAlignment = Alignment.Center,
    ) {
        if (emoji != null) {
            Text(emoji, fontSize = emojiSize.sp)
        } else {
            Text(
                name.take(1),
                style = MaterialTheme.typography.titleLarge,
                // The brand inks are too dark to read on the dark scheme.
                color = if (isSystemInDarkTheme()) MaterialTheme.colorScheme.onSurface else tint,
                fontWeight = FontWeight.Bold,
            )
        }
    }
}

/** One line under the name: the person's own values first, otherwise what it does. */
fun scriptSummary(item: ScriptItem): String =
    fieldSummary(item.code) ?: item.desc.ifBlank { SampleScripts.descForName(item.name).orEmpty() }

/** What the placed-widget list says for one home-screen widget. */
internal fun placedWidgetCaption(mappedId: String?, scriptName: String?): String = when {
    scriptName != null -> scriptName
    mappedId != null -> "削除されたので選び直してください"
    else -> "まだ何も選ばれていません"
}

/** What the snackbar says after asking the home screen to place a widget. */
internal fun pinResultMessage(accepted: Boolean): String = if (accepted) {
    "出てきた確認で「追加」を押すと、ホーム画面に置けます"
} else {
    "このホーム画面は、アプリから直接置けません。ホーム画面を長押しして、「ウィジェット」から Scriptlet を選んでください。"
}

/** Which home-screen widget a script is pinned onto. */
internal enum class HomeWidgetKind(
    val label: String,
    val detail: String,
    val receiver: Class<*>,
) {
    SMALL("小さめ", "時計や一言むき", app.scriptlet.widget.ScriptletWidgetSmallReceiver::class.java),
    STANDARD("ふつう", "天気や予定むき", ScriptletWidgetReceiver::class.java),
    LARGE("大きめ", "グラフや一覧むき", app.scriptlet.widget.ScriptletWidgetLargeReceiver::class.java),
    ANIM("動く", "動く絵むき。通知の許可を聞かれます", app.scriptlet.widget.AnimWidgetReceiver::class.java),
}

/** Asks the launcher to pin a widget for [scriptId] and binds it via [PinWidgetReceiver] when placed. */
internal fun requestPinWidget(context: Context, scriptId: String, kind: HomeWidgetKind = HomeWidgetKind.STANDARD): Boolean {
    val manager = AppWidgetManager.getInstance(context)
    if (!manager.isRequestPinAppWidgetSupported) return false
    val provider = ComponentName(context, kind.receiver)
    val extras = Bundle().apply {
        putString(WidgetConfigActivity.EXTRA_SCRIPT_ID, scriptId)
        app.scriptlet.data.StoreProvider.get(context).scripts.value.firstOrNull { it.id == scriptId }?.let { item ->
            val face = android.widget.RemoteViews(context.packageName, R.layout.widget_pin_preview)
            face.setTextViewText(R.id.pin_preview_name, item.name)
            face.setTextViewText(R.id.pin_preview_summary, scriptSummary(item))
            putParcelable(AppWidgetManager.EXTRA_APPWIDGET_PREVIEW, face)
        }
    }
    val callbackIntent = Intent(context, app.scriptlet.widget.PinWidgetReceiver::class.java).apply {
        putExtra(WidgetConfigActivity.EXTRA_SCRIPT_ID, scriptId)
    }
    val flags = android.app.PendingIntent.FLAG_UPDATE_CURRENT or
        if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.S) {
            android.app.PendingIntent.FLAG_MUTABLE
        } else {
            0
        }
    val callback = android.app.PendingIntent.getBroadcast(
        context,
        scriptId.hashCode(),
        callbackIntent,
        flags,
    )
    return manager.requestPinAppWidget(provider, extras, callback)
}

/**
 * [requestPinWidget], asking for the notification permission first when an
 * animation widget is being added. The pin goes ahead whatever the answer.
 */
@Composable
internal fun rememberWidgetPinner(onResult: (Boolean) -> Unit): (String, HomeWidgetKind) -> Unit {
    val context = LocalContext.current
    val pin = { id: String, kind: HomeWidgetKind -> onResult(requestPinWidget(context, id, kind)) }
    // Absent in screenshot tests, which have no Activity behind them.
    if (LocalActivityResultRegistryOwner.current == null) return pin
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    val scope = rememberCoroutineScope()
    // Saveable: the activity can be recreated behind the permission dialog.
    var pendingId by rememberSaveable { mutableStateOf<String?>(null) }
    val permission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        val id = pendingId ?: return@rememberLauncherForActivityResult
        pendingId = null
        // Already running for other widgets: re-post its notification.
        if (granted) WidgetAnimator.start(context)
        // The launcher only accepts a pin request from a foreground activity.
        scope.launch { lifecycle.withResumed { pin(id, HomeWidgetKind.ANIM) } }
    }
    return { id, kind ->
        if (kind == HomeWidgetKind.ANIM && context.needsNotificationPermission()) {
            pendingId = id
            permission.launch(Manifest.permission.POST_NOTIFICATIONS)
        } else {
            pin(id, kind)
        }
    }
}

@Composable
internal fun PinKindDialog(
    scriptName: String,
    code: String,
    onDismiss: () -> Unit,
    onConfirm: (HomeWidgetKind) -> Unit,
) {
    val kinds = HomeWidgetKind.entries
    var selected by remember {
        mutableStateOf(if (scriptWantsAnimation(code)) HomeWidgetKind.ANIM else HomeWidgetKind.STANDARD)
    }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("ホーム画面に置く") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()).selectableGroup()) {
                Text("「$scriptName」の種類を選択")
                kinds.forEach { kind ->
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 48.dp)
                            .selectable(selected == kind, role = Role.RadioButton) { selected = kind },
                    ) {
                        RadioButton(selected = selected == kind, onClick = null, modifier = Modifier.padding(12.dp))
                        Column {
                            Text(kind.label, style = MaterialTheme.typography.bodyLarge)
                            Text(
                                kind.detail,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = { onConfirm(selected) }) { Text("置く") }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("やめる") }
        },
    )
}

/**
 * Scripts changed (edited, renamed, duplicated, deleted): every placed
 * widget re-renders from the store, so push an update now instead of
 * leaving stale renderings on the home screen until the next periodic
 * update (up to 30 minutes later) or a manual tap.
 */
@android.annotation.SuppressLint("RestrictedApi") // AppWidgetId: same targeted suppression as WidgetConfigActivity (Glance 1.1.1 has no public id type)
fun refreshWidgetsAsync(context: Context) {
    val appContext = context.applicationContext
    kotlinx.coroutines.CoroutineScope(kotlinx.coroutines.Dispatchers.Default).launch {
        val manager = AppWidgetManager.getInstance(appContext)
        // All three size kinds: each placed widget is updated through the
        // implementation class that owns its provider.
        app.scriptlet.widget.WidgetKinds.receiverClasses.forEach { receiver ->
            val ids = manager.getAppWidgetIds(ComponentName(appContext, receiver))
            ids.forEach { id ->
                runCatching {
                    WidgetKinds.requestRefresh(appContext, id)
                }
            }
        }
    }
}

internal data class PlaceRequest(val name: String, val code: String, val desc: String)

internal class ScriptletSession : ViewModel() {
    var editor by mutableStateOf<EditorDraft?>(null)
    var showMySet by mutableStateOf(false)
    var showHelp by mutableStateOf(false)
    var showAiMaker by mutableStateOf(false)
    var replayOnboarding by mutableStateOf(false)
    var pendingPlace by mutableStateOf<PlaceRequest?>(null)
    var undoDelete by mutableStateOf<app.scriptlet.data.DeletedScript?>(null)
}

// Keep the draft in the screen value, so the outgoing animation can finish
// after the active draft is cleared. The ViewModel keeps large scripts out of Bundles.
private sealed interface AppScreen {
    enum class Page : AppScreen { Onboarding, Help, AiMaker, MySet, Feed }
    data class Edit(val draft: EditorDraft) : AppScreen
}

/** [runNow] shows the real result as soon as the editor opens. */
internal class EditorDraft(
    id: String?,
    name: String,
    code: String,
    val desc: String,
    val runNow: Boolean = scriptFields(code).isNotEmpty(),
) {
    constructor(item: ScriptItem) : this(item.id, item.name, item.code, item.desc)

    var currentId by mutableStateOf(id)
    var name by mutableStateOf(name)
    var code by mutableStateOf(code)
    var savedName by mutableStateOf(name)
    var savedCode by mutableStateOf(code)
}

@Composable
private fun ScriptletApp(store: ScriptStore, engine: ScriptEngine, session: ScriptletSession) {
    val appContext = LocalContext.current
    val prefs = remember {
        appContext.getSharedPreferences("scriptlet_prefs", Context.MODE_PRIVATE)
    }
    // First launch (per onboarding version): show the onboarding before the
    // list. Completing or skipping records the version and never shows again.
    var onboardingDone by remember {
        mutableStateOf(app.scriptlet.ui.isOnboardingComplete(prefs.getInt("onboarding_version", 0)))
    }
    val feedListState = androidx.compose.foundation.lazy.rememberLazyListState()
    fun openScript(id: String) {
        session.editor = store.scripts.value.firstOrNull { it.id == id }?.let(::EditorDraft)
    }

    /** Opens a sample without saving it: looking around must not fill 「わたしの」. */
    fun openSample(name: String, sampleCode: String, desc: String) {
        val code = MyPlace.load(appContext)?.let { withPlace(sampleCode, it) } ?: sampleCode
        session.editor = store.scripts.value.firstOrNull { it.code == code }?.let(::EditorDraft)
            ?: EditorDraft(null, name, code, desc)
    }

    // Screen transitions (v0.28.0): the M3 fade-through pattern — the
    // outgoing screen fades out, the incoming one fades in while scaling
    // from 92%, because the top-level screens have no spatial parent /
    // child relation. Reduced-motion (animator duration scale 0) snaps.
    val reducedMotion = remember {
        try {
            Settings.Global.getFloat(
                appContext.contentResolver,
                Settings.Global.ANIMATOR_DURATION_SCALE,
                1f,
            ) == 0f
        } catch (e: Exception) {
            false
        }
    }
    val draft = session.editor
    val screen = when {
        !onboardingDone || session.replayOnboarding -> AppScreen.Page.Onboarding
        session.showHelp -> AppScreen.Page.Help
        draft != null -> AppScreen.Edit(draft)
        session.showAiMaker -> AppScreen.Page.AiMaker
        session.showMySet -> AppScreen.Page.MySet
        else -> AppScreen.Page.Feed
    }
    // Without these the system back leaves the app from Help and My set.
    BackHandler(enabled = screen == AppScreen.Page.Help) { session.showHelp = false }
    BackHandler(enabled = screen == AppScreen.Page.AiMaker) { session.showAiMaker = false }
    BackHandler(enabled = screen == AppScreen.Page.MySet) { session.showMySet = false }
    // A replay started from Help closes on back. The onboarding's own handler
    // is registered later, so it takes the earlier pages first.
    BackHandler(enabled = session.replayOnboarding) { session.replayOnboarding = false }
    AnimatedContent(
        targetState = screen,
        transitionSpec = {
            if (reducedMotion) {
                EnterTransition.None togetherWith ExitTransition.None
            } else {
                (fadeIn(tween(app.scriptlet.ui.Motion.MEDIUM2, easing = app.scriptlet.ui.Motion.StandardDecelerate)) +
                    scaleIn(
                        initialScale = 0.92f,
                        animationSpec = tween(app.scriptlet.ui.Motion.MEDIUM2, easing = app.scriptlet.ui.Motion.StandardDecelerate),
                    )) togetherWith
                    fadeOut(tween(app.scriptlet.ui.Motion.SHORT4, easing = app.scriptlet.ui.Motion.StandardAccelerate))
            }
        },
        label = "screen",
    ) { currentScreen ->
        when (currentScreen) {
            AppScreen.Page.Onboarding -> app.scriptlet.ui.OnboardingScreen(
                onPlace = { name, code, desc ->
                    prefs.edit().putInt("onboarding_version", 3).apply()
                    onboardingDone = true
                    session.replayOnboarding = false
                    // Something to fill in comes before the home screen.
                    if (scriptFields(code).isNotEmpty()) {
                        openSample(name, code, desc)
                    } else {
                        session.pendingPlace = PlaceRequest(name, code, desc)
                    }
                },
                onSkip = {
                    prefs.edit().putInt("onboarding_version", 3).apply()
                    onboardingDone = true
                    session.replayOnboarding = false
                },
            )
            AppScreen.Page.Help -> HelpScreen(
                onBack = { session.showHelp = false },
                onReplayOnboarding = {
                    session.showHelp = false
                    session.replayOnboarding = true
                },
                onAiMaker = {
                    session.showHelp = false
                    session.showAiMaker = true
                },
            )
            AppScreen.Page.AiMaker -> AiMakerScreen(
                onBack = { session.showAiMaker = false },
                onMade = { name, code ->
                    session.showAiMaker = false
                    session.editor = EditorDraft(null, name, code, "", runNow = true).also {
                        // Not saved yet, so leaving the editor must keep it.
                        it.savedCode = ""
                    }
                },
            )
            AppScreen.Page.MySet -> ListScreen(
                store = store,
                onOpen = ::openScript,
                onNew = ::openSample,
                onAiMaker = { session.showAiMaker = true },
                onHelp = { session.showHelp = true },
                onBack = { session.showMySet = false },
                undoDelete = session.undoDelete,
                onUndoHandled = { session.undoDelete = null },
            )
            AppScreen.Page.Feed -> app.scriptlet.ui.FeedScreen(
                store = store,
                listState = feedListState,
                onOpenSample = ::openSample,
                onAiMaker = { session.showAiMaker = true },
                onOpenMySet = { session.showMySet = true },
                onHelp = { session.showHelp = true },
                pendingPlace = session.pendingPlace,
                onPendingPlaceHandled = { session.pendingPlace = null },
                undoDelete = session.undoDelete,
                onUndoHandled = { session.undoDelete = null },
            )
            is AppScreen.Edit -> {
                val editor = currentScreen.draft
                val active = session.editor === editor
                val items by store.scripts.collectAsState()
                val id = editor.currentId
                val missing = id != null && items.none { it.id == id }

                LaunchedEffect(active, missing) {
                    if (active && missing && session.editor === editor && store.scripts.value.none { it.id == id }) {
                        session.editor = null
                    }
                }

                EditorScreen(
                    store = store,
                    engine = engine,
                    draft = editor,
                    active = active,
                    onBack = {
                        if (session.editor === editor) session.editor = null
                    },
                    onDeleted = { session.undoDelete = it },
                )
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
// internal (not private) so the JVM screenshot tests in this module can
// render the real screen; no behaviour change.
internal fun ListScreen(
    store: ScriptStore,
    onOpen: (String) -> Unit,
    onNew: (String, String, String) -> Unit,
    onHelp: () -> Unit,
    onAiMaker: () -> Unit = {},
    onBack: () -> Unit = {},
    undoDelete: app.scriptlet.data.DeletedScript? = null,
    onUndoHandled: () -> Unit = {},
) {
    val context = LocalContext.current
    val scripts by store.scripts.collectAsState()
    // Placed-widget manager data: every widget instance on the home screen
    // and the script it currently shows. Configuring from the list writes
    // the same mapping the launcher's configure flow writes — a reliable
    // path when that flow never completes on the device (user report,
    // 2026-11-17: widgets stayed 「未設定」 and could not be set up).
    // Refreshed on every ON_RESUME so returning from the config screen
    // shows the new mapping.
    var resumeTick by remember { mutableIntStateOf(0) }
    val lifecycleOwner = LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) resumeTick++
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }
    val placedWidgets = remember(resumeTick, scripts) {
        val manager = AppWidgetManager.getInstance(context)
        val config = WidgetConfigStore(context)
        if (manager == null) {
            // No widget service in this environment (e.g. JVM screenshot
            // tests): the placed-widgets card simply has nothing to list.
            emptyList()
        } else {
            val still = WidgetKinds.receiverClasses.flatMap { cls ->
                val kindLabel = when (cls.simpleName) {
                    "ScriptletWidgetSmallReceiver" -> "小さめ"
                    "ScriptletWidgetLargeReceiver" -> "大きめ"
                    else -> "ふつう"
                }
                manager.getAppWidgetIds(ComponentName(context, cls)).map { id ->
                    Triple(id, kindLabel, config.scriptIdFor(id))
                }
            }
            val anim = manager.getAppWidgetIds(
                ComponentName(context, app.scriptlet.widget.AnimWidgetReceiver::class.java),
            ).map { id -> Triple(id, "動く", config.scriptIdFor(id)) }
            still + anim
        }
    }
    var showChooser by remember { mutableStateOf(false) }
    var pinItem by remember { mutableStateOf<ScriptItem?>(null) }
    // Action feedback (v0.28.0): pin results, duplicates and deletions
    // answer in a snackbar. The old pinNote was a small standing line
    // in the list flow — easy to miss and it never went away.
    val snackbarHostState = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()

    val pinWidget = rememberWidgetPinner { ok ->
        scope.launch {
            snackbarHostState.showSnackbar(
                message = pinResultMessage(ok),
                duration = if (ok) SnackbarDuration.Short else SnackbarDuration.Long,
            )
        }
    }
    LaunchedEffect(undoDelete) {
        val pending = undoDelete ?: return@LaunchedEffect
        val r = snackbarHostState.showSnackbar(
            message = "『" + pending.item.name + "』を削除しました",
            actionLabel = "元に戻す",
            duration = SnackbarDuration.Long,
        )
        if (r == SnackbarResult.ActionPerformed) {
            store.restore(pending)
            refreshWidgetsAsync(context)
        }
        onUndoHandled()
    }

    val pinning = pinItem
    if (pinning != null) {
        PinKindDialog(
            scriptName = pinning.name,
            code = pinning.code,
            onDismiss = { pinItem = null },
            onConfirm = { kind ->
                pinItem = null
                pinWidget(pinning.id, kind)
            },
        )
    }

    Scaffold(
        snackbarHost = { SnackbarHost(snackbarHostState) },
        topBar = {
            TopAppBar(
                title = { Text("わたしの") },
                navigationIcon = {
                    TextButton(onClick = onBack) {
                        Text(
                            "← 見本",
                            color = MaterialTheme.colorScheme.primary,
                            fontWeight = FontWeight.Bold,
                        )
                    }
                },
                actions = {
                    ToolbarAction("？", "使い方", onHelp)
                },
            )
        },
        floatingActionButton = {
            androidx.compose.material3.ExtendedFloatingActionButton(
                onClick = { showChooser = true },
                // Screen readers get only the icon's words here.
                icon = {
                    Text(
                        "＋",
                        style = MaterialTheme.typography.titleLarge,
                        modifier = Modifier.clearAndSetSemantics { contentDescription = "新規" },
                    )
                },
                text = { Text("新規") },
            )
        },
    ) { padding ->
        LazyColumn(
            modifier = Modifier.fillMaxSize().padding(padding),
            // Generous bottom padding so the last card can scroll fully
            // clear of the extended FAB (it used to stay half-hidden).
            contentPadding = PaddingValues(
                start = Tokens.ScreenPadding,
                end = Tokens.ScreenPadding,
                top = Tokens.ScreenPadding,
                bottom = 96.dp,
            ),
            verticalArrangement = Arrangement.spacedBy(Tokens.ItemSpacing),
        ) {
            // Noise audit (2026-11-22): the welcome band is gone. Its
            // headline repeated the onboarding hook verbatim and its body
            // re-explained what the cards and the FAB already show; the
            // list's job is picking a script, and the promise lives in the
            // onboarding (its canonical place).
            if (placedWidgets.isNotEmpty()) {
                item {
                    Card(
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(Tokens.CardRadius),
                        colors = CardDefaults.cardColors(
                            containerColor = MaterialTheme.colorScheme.surfaceVariant,
                        ),
                    ) {
                        Column(modifier = Modifier.padding(Tokens.CardPadding)) {
                            Text(
                                "ホーム画面に置いたもの",
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.Bold,
                            )
                            placedWidgets.forEach { (wid, kindLabel, mappedId) ->
                                val scriptName = scripts.firstOrNull { it.id == mappedId }?.name
                                val caption = placedWidgetCaption(mappedId, scriptName)
                                Row(
                                    modifier = Modifier.fillMaxWidth().padding(top = 8.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(
                                            caption,
                                            style = MaterialTheme.typography.bodyMedium,
                                            fontWeight = FontWeight.Bold,
                                        )
                                        Text(
                                            kindLabel,
                                            style = MaterialTheme.typography.bodySmall,
                                            color = if (scriptName != null) {
                                                MaterialTheme.colorScheme.onSurfaceVariant
                                            } else {
                                                // onSecondaryContainer, not
                                                // secondary: raw orange text
                                                // is 3.3:1 on this surface —
                                                // under the 4.5:1 floor for
                                                // small text (M3 audit).
                                                MaterialTheme.colorScheme.onSecondaryContainer
                                            },
                                        )
                                    }
                                    if (scriptName != null && mappedId != null) {
                                        TextButton(onClick = { onOpen(mappedId) }) {
                                            Text("内容", fontWeight = FontWeight.Bold)
                                        }
                                    }
                                    TextButton(onClick = {
                                        context.startActivity(
                                            Intent(context, WidgetConfigActivity::class.java)
                                                .putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, wid),
                                        )
                                    }) {
                                        Text(if (scriptName != null) "見た目" else "選ぶ", fontWeight = FontWeight.Bold)
                                    }
                                }
                            }
                        }
                    }
                }
            }
            items(scripts, key = { it.id }) { item ->
              Box(
                modifier = Modifier.animateItem(
                    fadeInSpec = null,
                    placementSpec = tween(app.scriptlet.ui.Motion.MEDIUM2, easing = app.scriptlet.ui.Motion.Standard),
                    fadeOutSpec = tween(app.scriptlet.ui.Motion.SHORT4, easing = app.scriptlet.ui.Motion.StandardAccelerate),
                ),
              ) {
                ScriptCard(
                    item = item,
                    onOpen = { onOpen(item.id) },
                    onPin = { pinItem = item },
                    onDuplicate = {
                        val copy = store.create(item.name + " のコピー", item.code, item.desc)
                        refreshWidgetsAsync(context)
                        scope.launch {
                            snackbarHostState.showSnackbar("『" + copy.name + "』を作りました")
                        }
                    },
                    onRename = { newName -> store.update(item.copy(name = newName)); refreshWidgetsAsync(context) },
                    onDelete = {
                        val deleted = store.delete(item.id) ?: return@ScriptCard
                        refreshWidgetsAsync(context)
                        scope.launch {
                            val r = snackbarHostState.showSnackbar(
                                message = "『" + item.name + "』を削除しました",
                                actionLabel = "元に戻す",
                                duration = SnackbarDuration.Short,
                            )
                            if (r == SnackbarResult.ActionPerformed) {
                                store.restore(deleted)
                                refreshWidgetsAsync(context)
                            }
                        }
                    },
                )
              }
            }
            if (scripts.isEmpty()) {
                item {
                    Text(
                        "まだありません。見本から選んで、ホーム画面に置けます。",
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }
    }

    if (showChooser) {
        // Wide custom dialog (the platform AlertDialog was too narrow to
        // read descriptions comfortably). Entries are mini-cards with the
        // same face tiles as the list, so picking feels like browsing a
        // shelf of ready-made tools — not reading a file menu.
        Dialog(
            onDismissRequest = { showChooser = false },
            properties = DialogProperties(usePlatformDefaultWidth = false),
        ) {
            Card(
                modifier = Modifier.fillMaxWidth(0.94f).fillMaxHeight(0.88f),
                shape = RoundedCornerShape(28.dp),
            ) {
                Column(modifier = Modifier.padding(20.dp)) {
                    Text(
                        "新しく作る",
                        style = MaterialTheme.typography.titleLarge,
                        fontWeight = FontWeight.Bold,
                    )
                    Spacer(Modifier.height(Tokens.ItemSpacing))
                    Column(
                        modifier = Modifier.weight(1f).verticalScroll(rememberScrollState()),
                        verticalArrangement = Arrangement.spacedBy(Tokens.SmallSpacing),
                    ) {
                        @Composable
                        fun sampleEntry(index: Int) {
                            val (sampleName, sampleCode) = SampleScripts.all[index]
                            val sampleDesc = SampleScripts.descs.getOrElse(index) { "" }
                            val (_, restName) = splitLeadingEmoji(sampleName)
                            Card(
                                modifier = Modifier.fillMaxWidth().clickable {
                                    showChooser = false
                                    onNew(sampleName, sampleCode, sampleDesc)
                                },
                                shape = RoundedCornerShape(16.dp),
                                colors = CardDefaults.cardColors(
                                    containerColor = MaterialTheme.colorScheme.surfaceVariant,
                                ),
                            ) {
                                Row(
                                    modifier = Modifier.padding(12.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    EmojiTile(
                                        name = sampleName,
                                        seed = SampleScripts.keys[index],
                                        size = 40.dp,
                                        emojiSize = 20,
                                    )
                                    Spacer(Modifier.size(Tokens.ItemSpacing))
                                    Column {
                                        Text(restName, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                                        if (sampleDesc.isNotEmpty()) {
                                            Text(
                                                sampleDesc,
                                                style = MaterialTheme.typography.bodyMedium,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                            )
                                        }
                                    }
                                }
                            }
                        }
                        Card(
                            modifier = Modifier.fillMaxWidth().clickable {
                                showChooser = false
                                onAiMaker()
                            },
                            shape = RoundedCornerShape(16.dp),
                            colors = CardDefaults.cardColors(
                                containerColor = MaterialTheme.colorScheme.primaryContainer,
                            ),
                        ) {
                            Row(
                                modifier = Modifier.padding(12.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                EmojiTile(name = "🪄 AI", seed = "ai", size = 40.dp, emojiSize = 20)
                                Spacer(Modifier.size(Tokens.ItemSpacing))
                                Column {
                                    Text("AIに作ってもらう", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                                    Text(
                                        "ほしいものを言葉で書くだけ",
                                        style = MaterialTheme.typography.bodyMedium,
                                        color = MaterialTheme.colorScheme.onPrimaryContainer,
                                    )
                                }
                            }
                        }
                        Spacer(Modifier.height(Tokens.SmallSpacing))
                        Text(
                            "おすすめの見本",
                            style = MaterialTheme.typography.titleMedium,
                            color = MaterialTheme.colorScheme.primary,
                            fontWeight = FontWeight.Bold,
                        )
                        SampleScripts.all.indices
                            .filter { SampleScripts.keys[it] in SampleScripts.featuredKeys }
                            .forEach { sampleEntry(it) }
                        Spacer(Modifier.height(Tokens.SmallSpacing))
                        Card(
                            modifier = Modifier.fillMaxWidth().clickable {
                                showChooser = false
                                onBack()
                            },
                            shape = RoundedCornerShape(16.dp),
                            colors = CardDefaults.cardColors(
                                containerColor = MaterialTheme.colorScheme.surfaceVariant,
                            ),
                        ) {
                            Row(
                                modifier = Modifier.padding(12.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                EmojiTile(name = "🌤 見本", seed = "feed", size = 40.dp, emojiSize = 20)
                                Spacer(Modifier.size(Tokens.ItemSpacing))
                                Column {
                                    Text("ほかの見本を見る", style = MaterialTheme.typography.titleMedium)
                                    Text(
                                        "カードを眺めながら選べます（全" + SampleScripts.all.size + "本）",
                                        style = MaterialTheme.typography.bodyMedium,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                }
                            }
                        }
                        Spacer(Modifier.height(Tokens.SmallSpacing))
                        Card(
                            modifier = Modifier.fillMaxWidth().clickable {
                                showChooser = false
                                onNew("新しいウィジェット", "// ここにスクリプトを書く\nconst widget = new ListWidget();\n", "")
                            },
                            shape = RoundedCornerShape(16.dp),
                            colors = CardDefaults.cardColors(
                                containerColor = MaterialTheme.colorScheme.surfaceVariant,
                            ),
                        ) {
                            Row(
                                modifier = Modifier.padding(12.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                EmojiTile(name = "✍️ まっさら", seed = "blank", size = 40.dp, emojiSize = 20)
                                Spacer(Modifier.size(Tokens.ItemSpacing))
                                Text("自分でコードを書く", style = MaterialTheme.typography.titleMedium)
                            }
                        }
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.End,
                    ) {
                        TextButton(onClick = { showChooser = false }) { Text("キャンセル") }
                    }
                }
            }
        }
    }
}

/**
 * Help: how the app works, a mini writing guide, troubleshooting, and the
 * door back into the onboarding. Static content only — nothing here runs
 * or saves anything; the one filled button is the onboarding replay.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
// internal for the JVM screenshot tests, same as ListScreen.
internal fun HelpScreen(onBack: () -> Unit, onReplayOnboarding: () -> Unit, onAiMaker: () -> Unit = {}) {
    val context = LocalContext.current
    val snackbarHostState = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()
    val versionName = remember {
        try {
            context.packageManager.getPackageInfo(context.packageName, 0).versionName ?: ""
        } catch (e: Exception) {
            ""
        }
    }
    Scaffold(
        snackbarHost = { SnackbarHost(snackbarHostState) },
        topBar = {
            TopAppBar(
                title = { Text("使い方") },
                navigationIcon = { TextButton(onClick = onBack) { Text("← 戻る") } },
            )
        },
    ) { padding ->
        Column(
            modifier = Modifier.fillMaxSize().padding(padding)
                .verticalScroll(rememberScrollState())
                .padding(Tokens.ScreenPadding),
            verticalArrangement = Arrangement.spacedBy(Tokens.ItemSpacing),
        ) {
            // Visual help (user direction, 2026-11-15): icons and shapes
            // carry the meaning, text only supports. Section heads get an
            // emoji tile in a brand tint; flows are drawn as steps.
            @Composable
            fun sectionHead(emoji: String, text: String, ink: Color) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Box(
                        modifier = Modifier.size(38.dp).clip(RoundedCornerShape(14.dp))
                            .background(ink.copy(alpha = 0.14f)),
                        contentAlignment = Alignment.Center,
                    ) { Text(emoji, fontSize = 19.sp) }
                    Spacer(Modifier.width(10.dp))
                    Text(
                        text,
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                    )
                }
            }
            @Composable
            fun body(text: String) {
                Text(text, style = MaterialTheme.typography.bodyMedium)
            }
            @Composable
            fun stepRow(num: Int, title: String, desc: String) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Box(
                        modifier = Modifier.size(28.dp).clip(CircleShape).background(MaterialTheme.colorScheme.primaryContainer),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(
                            num.toString(),
                            color = MaterialTheme.colorScheme.onPrimaryContainer,
                            fontWeight = FontWeight.Bold,
                            style = MaterialTheme.typography.titleSmall,
                        )
                    }
                    Spacer(Modifier.width(12.dp))
                    Column {
                        Text(title, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                        Text(
                            desc,
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }
            @Composable
            fun partCard(emoji: String, name: String, desc: String, ink: Color, modifier: Modifier) {
                Card(modifier = modifier, shape = RoundedCornerShape(Tokens.CardRadius)) {
                    Column(modifier = Modifier.padding(12.dp)) {
                        Box(
                            modifier = Modifier.size(34.dp).clip(RoundedCornerShape(13.dp))
                                .background(ink.copy(alpha = 0.14f)),
                            contentAlignment = Alignment.Center,
                        ) { Text(emoji, fontSize = 17.sp) }
                        Spacer(Modifier.height(6.dp))
                        Text(name, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                        Text(
                            desc,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }
            @Composable
            fun troubleRow(emoji: String, ink: Color, text: String) {
                Row(verticalAlignment = Alignment.Top) {
                    Box(
                        modifier = Modifier.size(34.dp).clip(RoundedCornerShape(13.dp))
                            .background(ink.copy(alpha = 0.14f)),
                        contentAlignment = Alignment.Center,
                    ) { Text(emoji, fontSize = 17.sp) }
                    Spacer(Modifier.width(10.dp))
                    Text(text, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
                }
            }

            sectionHead("🧭", "ホーム画面に置く手順", Tokens.Pink)
            stepRow(1, "見本を選ぶ", "地域や日付があるものは、自分用に変えられます。")
            stepRow(2, "種類を選ぶ", "大きさや動きを選び、「置く」を押します。")
            stepRow(3, "ホーム画面で確認する", "確認を押すと置けます。あとから「わたしの」で変えられます。")

            sectionHead("🔄", "更新のタイミング", Tokens.Sky)
            Row(horizontalArrangement = Arrangement.spacedBy(Tokens.ItemSpacing)) {
                partCard("🕐", "自動更新", "最短で30分ごと。日付が変わったあとも", Tokens.Sky, Modifier.weight(1f))
                partCard("👆", "タップ更新", "ウィジェットを押すと、その場で更新", Tokens.Pink, Modifier.weight(1f))
            }
            troubleRow("💡", Tokens.Sky, "時計は最後に更新した時刻を示します。")

            sectionHead("🪄", "ほしい見本がないとき", Tokens.Orange)
            body("ほしいものを言葉で書くと、AIアプリに頼めます。")
            OutlinedButton(onClick = onAiMaker, modifier = Modifier.fillMaxWidth()) { Text("AIに作ってもらう") }

            sectionHead("🛠", "うまくいかないとき", Tokens.Orange)
            troubleRow("📶", Tokens.Sky, "通信できないときは、前に出ていた内容が残ります。ウィジェットを押すと、もう一度試します。")
            troubleRow("🧩", Tokens.Orange, "何も出ないウィジェットは、押すと内容を選べます。置き直さなくて大丈夫です。")

            sectionHead("🔒", "プライバシーとデータの提供元", Tokens.Sky)
            body("ウィジェットは、中に書かれた接続先と通信します。用意した見本は、次のサービスの公開データを使っています。")
            val uriHandler = LocalUriHandler.current
            for (source in bundledDataSources) {
                TextButton(
                    onClick = { runCatching { uriHandler.openUri(source.url) } },
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Column(modifier = Modifier.fillMaxWidth()) {
                        Text(source.name, fontWeight = FontWeight.Bold)
                        Text(
                            source.usedFor,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }
            OutlinedButton(
                onClick = { runCatching { uriHandler.openUri(PublicLinks.PRIVACY_POLICY) } },
                modifier = Modifier.fillMaxWidth(),
            ) { Text("プライバシーポリシー") }
            OutlinedButton(
                onClick = { runCatching { uriHandler.openUri(PublicLinks.SUPPORT) } },
                modifier = Modifier.fillMaxWidth(),
            ) { Text("サポート・お問い合わせ") }

            var showWriting by rememberSaveable { mutableStateOf(false) }
            OutlinedButton(onClick = { showWriting = !showWriting }, modifier = Modifier.fillMaxWidth()) {
                Text((if (showWriting) "▲ " else "▼ ") + "自分でコードを書く人へ")
            }
            if (showWriting) {
            Card(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(Tokens.CardRadius),
                colors = CardDefaults.cardColors(
                    containerColor = MaterialTheme.colorScheme.surfaceVariant,
                ),
            ) {
                Text(
                    "const widget = new ListWidget();\n" +
                        "const t = widget.addText(\"こんにちは\");\n" +
                        "t.font = Font.boldSystemFont(18);\n" +
                        "Script.setWidget(widget);",
                    modifier = Modifier.padding(Tokens.CardPadding),
                    style = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace),
                )
            }
            Row(horizontalArrangement = Arrangement.spacedBy(Tokens.ItemSpacing)) {
                partCard("🔤", "addText", "文字を出す", Tokens.Pink, Modifier.weight(1f))
                partCard("🧱", "addStack", "横・縦に並べる", Tokens.Orange, Modifier.weight(1f))
            }
            Row(horizontalArrangement = Arrangement.spacedBy(Tokens.ItemSpacing)) {
                partCard("↔️", "addSpacer", "余白をあける", Tokens.Purple, Modifier.weight(1f))
                partCard("➖", "addDivider", "区切り線", Tokens.Sky, Modifier.weight(1f))
            }
            Row(horizontalArrangement = Arrangement.spacedBy(Tokens.ItemSpacing)) {
                partCard("🖼️", "addImage", "画像を出す", Tokens.Orange, Modifier.weight(1f))
                partCard("📊", "addProgress", "進み具合バー", Tokens.Pink, Modifier.weight(1f))
            }
            Row(horizontalArrangement = Arrangement.spacedBy(Tokens.ItemSpacing)) {
                partCard("🎨", "addCanvas", "自由に描く", Tokens.Purple, Modifier.weight(1f))
                partCard("🔗", "addLink", "リンクを置く", Tokens.Sky, Modifier.weight(1f))
            }
            Row(horizontalArrangement = Arrangement.spacedBy(Tokens.ItemSpacing)) {
                partCard("🌐", "fetch", "ネットからデータを取る", Tokens.Sky, Modifier.weight(1f))
                partCard("💾", "Storage", "値を保存する（スクリプトごと）", Tokens.Orange, Modifier.weight(1f))
            }
            body("色は new Color(\"#c2185b\")、文字の大きさは Font.systemFont(14) / Font.boldSystemFont(14) です。")
            Card(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(Tokens.CardRadius),
                colors = CardDefaults.cardColors(containerColor = Tokens.Sky.copy(alpha = 0.10f)),
            ) {
                Row(modifier = Modifier.padding(Tokens.CardPadding), verticalAlignment = Alignment.Top) {
                    Text("💡", fontSize = 18.sp)
                    Spacer(Modifier.width(8.dp))
                    Text(
                        "見本のコードを読むのが一番の近道です。数字や文字を1つ変えて、「見てみる」を押してください。",
                        style = MaterialTheme.typography.bodyMedium,
                        modifier = Modifier.weight(1f),
                    )
                }
            }
            troubleRow("🔎", Tokens.Pink, "表示できないときは、行の番号が出ます。その近くを見てください。")
            troubleRow("🔒", Tokens.Sky, "fetch は https の公開アドレスだけ使えます。自宅の機器や端末の中のアドレスにはつながりません。失敗は例外になり、成功したときの status はサーバの番号です。")
            troubleRow("⏱", Tokens.Purple, "40秒で止まったら、少し待ってから「見てみる」を押してください。")
            body("定数の上に // @edit place 地域 のように書くと、入力欄になります。書き方は見本のコードにあります。")
            }

            var showDeviceAi by rememberSaveable { mutableStateOf(false) }
            OutlinedButton(onClick = { showDeviceAi = !showDeviceAi }, modifier = Modifier.fillMaxWidth()) {
                Text((if (showDeviceAi) "▲ " else "▼ ") + "端末の中のAI（対応機種だけ）")
            }
            if (showDeviceAi) {
            body("スクリプトから AI.generate(...) で使える端末AI（Gemini Nano）の状態を確認できます。モデルの準備はここからだけ行います。スクリプトの実行中に勝手にダウンロードはしません。")
            var aiStatusText by remember { mutableStateOf<String?>(null) }
            var aiBusy by remember { mutableStateOf(false) }
            var aiSample by remember { mutableStateOf<String?>(null) }
            fun aiStatusLabel(s: AiStatus): String = when (s) {
                AiStatus.AVAILABLE -> "状態：いま使えます"
                AiStatus.NEEDS_DOWNLOAD -> "状態：モデルの準備が必要です"
                AiStatus.DOWNLOADING -> "状態：モデルをダウンロード中です"
                AiStatus.UNAVAILABLE -> "状態：この端末では使えません"
                AiStatus.CHECK_FAILED -> "状態：確認できませんでした（生成は直接試せます）"
            }
            OutlinedButton(
                enabled = !aiBusy,
                onClick = {
                    aiBusy = true
                    scope.launch {
                        aiStatusText = aiStatusLabel(OnDeviceAi.diagnose())
                        aiBusy = false
                    }
                },
                modifier = Modifier.fillMaxWidth(),
            ) { Text("状態を確認") }
            OutlinedButton(
                enabled = !aiBusy,
                onClick = {
                    aiBusy = true
                    aiStatusText = "モデルを準備しています…"
                    scope.launch {
                        aiStatusText = when (val status = OnDeviceAi.prepareModel()) {
                            AiStatus.AVAILABLE -> "モデルの準備ができました"
                            AiStatus.UNAVAILABLE, AiStatus.DOWNLOADING -> aiStatusLabel(status)
                            AiStatus.NEEDS_DOWNLOAD, AiStatus.CHECK_FAILED -> "モデルの準備に失敗しました"
                        }
                        aiBusy = false
                    }
                },
                modifier = Modifier.fillMaxWidth(),
            ) { Text("モデルを準備") }
            OutlinedButton(
                enabled = !aiBusy,
                onClick = {
                    aiBusy = true
                    aiSample = null
                    aiStatusText = "生成しています…"
                    scope.launch {
                        aiSample = try {
                            OnDeviceAi.verifyGeneration()
                        } catch (e: Exception) {
                            null
                        }
                        aiStatusText = if (aiSample != null) {
                            "生成できました"
                        } else {
                            "生成できませんでした"
                        }
                        aiBusy = false
                    }
                },
                modifier = Modifier.fillMaxWidth(),
            ) { Text("生成を試す") }
            if (aiBusy) {
                CircularProgressIndicator(modifier = Modifier.size(24.dp))
            }
            aiStatusText?.let {
                Text(it, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Bold)
            }
            aiSample?.let {
                Text(
                    "生成結果：" + it,
                    style = MaterialTheme.typography.bodyMedium,
                )
            }
            if (OnDeviceAi.lastErrorDetail.isNotEmpty()) {
                Text(
                    "詳細：" + OnDeviceAi.lastErrorDetail,
                    style = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace),
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }

            body("AIが作る文章には、誤りや不適切な内容が含まれることがあります。気になる文章は、アプリの中から報告できます。")
            var reportOpen by remember { mutableStateOf(false) }
            OutlinedButton(
                onClick = { reportOpen = true },
                modifier = Modifier.fillMaxWidth(),
            ) { Text("AIの文章を報告") }
            if (reportOpen) {
                AiReportDialog(generated = OnDeviceAi.lastOutput, onDismiss = { reportOpen = false })
            }
            }

            sectionHead("🔁", "最初から体験し直す", Tokens.Pink)
            Button(
                onClick = onReplayOnboarding,
                modifier = Modifier.fillMaxWidth(),
            ) { Text("最初の案内をもう一度見る") }

            Text(
                "Scriptlet" + if (versionName.isNotEmpty()) " v$versionName" else "",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
private fun ScriptCard(
    item: ScriptItem,
    onOpen: () -> Unit,
    onPin: () -> Unit,
    onDuplicate: () -> Unit,
    onRename: (String) -> Unit,
    onDelete: () -> Unit,
) {
    var menuOpen by remember { mutableStateOf(false) }
    var renameOpen by remember { mutableStateOf(false) }
    var deleteOpen by remember { mutableStateOf(false) }
    var renameText by remember { mutableStateOf(item.name) }

    Card(
        modifier = Modifier.fillMaxWidth().clickable { onOpen() },
        shape = RoundedCornerShape(Tokens.CardRadius),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(start = 16.dp, top = 12.dp, bottom = 12.dp, end = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            // Face tile (shared part): the list reads as a shelf of friendly
            // tools, not grey file rows.
            val (_, restName) = splitLeadingEmoji(item.name)
            EmojiTile(name = item.name, seed = item.id)
            Spacer(Modifier.size(Tokens.ItemSpacing))
            Column(modifier = Modifier.weight(1f)) {
                Text(restName, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                val summary = remember(item) { scriptSummary(item) }
                if (summary.isNotEmpty()) {
                    Spacer(Modifier.height(2.dp))
                    Text(
                        summary,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 2,
                    )
                }
                // Noise audit (2026-11-22): the "更新 MM/dd HH:mm" line is
                // gone — it measured the script without helping identify
                // or open it; name + summary carry the card.
            }
            ToolbarAction("⋮", "${item.name}の操作") { menuOpen = true }
            DropdownMenu(expanded = menuOpen, onDismissRequest = { menuOpen = false }) {
                // No 「開く」 item: tapping the card itself opens it — the
                // same action in two places is duplication (noise audit).
                DropdownMenuItem(text = { Text("ホーム画面に置く") }, onClick = { menuOpen = false; onPin() })
                DropdownMenuItem(text = { Text("複製") }, onClick = { menuOpen = false; onDuplicate() })
                DropdownMenuItem(text = { Text("名前を変更") }, onClick = { menuOpen = false; renameText = item.name; renameOpen = true })
                DropdownMenuItem(text = { Text("削除") }, onClick = { menuOpen = false; deleteOpen = true })
            }
        }
    }

    if (renameOpen) {
        AlertDialog(
            onDismissRequest = { renameOpen = false },
            title = { Text("名前を変更") },
            text = {
                OutlinedTextField(
                    value = renameText,
                    onValueChange = { renameText = it },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    if (renameText.isNotBlank()) onRename(renameText)
                    renameOpen = false
                }) { Text("変更") }
            },
            dismissButton = { TextButton(onClick = { renameOpen = false }) { Text("キャンセル") } },
        )
    }
    if (deleteOpen) {
        AlertDialog(
            onDismissRequest = { deleteOpen = false },
            title = { Text("削除しますか") },
            text = { Text("「${item.name}」を削除します。削除直後は「元に戻す」を選べます。") },
            confirmButton = {
                TextButton(onClick = { deleteOpen = false; onDelete() }) { Text("削除") }
            },
            dismissButton = { TextButton(onClick = { deleteOpen = false }) { Text("キャンセル") } },
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
// internal for the JVM screenshot tests, same as ListScreen.
internal fun EditorScreen(
    store: ScriptStore,
    engine: ScriptEngine,
    draft: EditorDraft,
    active: Boolean = true,
    onBack: () -> Unit,
    onDeleted: (app.scriptlet.data.DeletedScript) -> Unit = {},
    initialResult: RunResult? = null,
    /** False in screenshot tests, where the script engine cannot load. */
    livePreview: Boolean = true,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val snackbarHostState = remember { SnackbarHostState() }
    var currentId by draft::currentId
    var name by draft::name
    var code by draft::code
    var running by remember { mutableStateOf(false) }
    var result by remember { mutableStateOf(initialResult) }
    var editorMenu by remember { mutableStateOf(false) }
    var pasteNote by remember { mutableStateOf<String?>(null) }
    var askPin by remember { mutableStateOf(false) }
    var showCode by rememberSaveable {
        mutableStateOf(app.scriptlet.engine.editorOpensOnTheWriting(draft.code))
    }
    var bundled by remember { mutableStateOf<Map<String, app.scriptlet.engine.WidgetNode>?>(null) }
    var bigPreview by remember { mutableStateOf<RunResult.Success?>(null) }
    var pendingPaste by remember { mutableStateOf<String?>(null) }
    var deleteConfirm by remember { mutableStateOf(false) }

    // Dirty tracking compares against the last *saved* snapshot, not the item
    // as it was when the editor opened: otherwise every save leaves the editor
    // permanently "dirty" and each preview run rewrites the file (bumping the
    // updated-at timestamp and reshuffling the list) without any real change.
    var savedName by draft::savedName
    var savedCode by draft::savedCode

    fun save(): String {
        val id = currentId
        val savedId = if (id == null) {
            val created = store.create(name, code, draft.desc)
            currentId = created.id
            created.id
        } else {
            store.update(ScriptItem(id, name, code, 0, draft.desc))
            id
        }
        savedName = name
        savedCode = code
        refreshWidgetsAsync(context)
        return savedId
    }

    val fields = remember(code) { scriptFields(code) }
    var problems by remember { mutableStateOf(emptySet<String>()) }

    // The code behind the preview now on screen.
    var ranCode by remember { mutableStateOf<String?>(null) }

    suspend fun runCode() {
        running = true
        ranCode = code
        try {
            // An unsaved draft has no storage of its own, so a trial leaves nothing behind.
            result = engine.runWithin(40_000, currentId ?: "unsaved-draft", code) ?: RunResult.Error(
                "40秒以内に終わりませんでした。通信が混んでいるかもしれません。もう一度押してください。",
                null, emptyList(),
            )
        } catch (e: kotlinx.coroutines.CancellationException) {
            ranCode = ""
            throw e
        } catch (e: Exception) {
            result = RunResult.Error(e.message ?: "", null, emptyList())
        } finally {
            running = false
        }
    }

    fun doPaste() {
        val copied = readClipboard(context)
        if (copied != null && isOwnRequest(copied)) {
            pasteNote = NO_REPLY_MESSAGE
            return
        }
        // An AI's reply comes with talk around the code; plain code passes as it is.
        val text = copied?.let { codeFromReply(it) ?: it }
        if (!text.isNullOrEmpty()) {
            if (code.trim().length > 50 && text != code) {
                // Guard against wiping real work with a stray clipboard.
                pendingPaste = text
            } else {
                code = text
                pasteNote = "貼り付けました"
                scope.launch { runCode() }
            }
        } else {
            pasteNote = "コピーした内容がありません"
        }
    }

    fun isDirty(): Boolean = name != savedName || code != savedCode

    // A value changed in the form shows up by itself. Typing in the code does
    // not: half-written code would only flash errors.
    LaunchedEffect(code, showCode) {
        if (!livePreview || !active || showCode || ranCode == code) return@LaunchedEffect
        if (ranCode == null && !draft.runNow) return@LaunchedEffect
        if (ranCode != null) kotlinx.coroutines.delay(500)
        runCode()
    }

    LaunchedEffect(Unit) {
        bundled = app.scriptlet.ui.FeedPreviews.load(context)
    }

    fun backWithSave() {
        if (!active) return
        if (isDirty()) save()
        onBack()
    }
    BackHandler(enabled = active) { backWithSave() }

    // The draft lives only in memory. Save it whenever the editor leaves the
    // screen, so a process kill while the user is in another app loses nothing.
    val lifecycleOwner = LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner, draft, active) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_STOP && active && isDirty()) {
                // A script deleted elsewhere must not come back.
                val id = currentId
                if (id == null || store.scripts.value.any { it.id == id }) save()
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    Scaffold(
        snackbarHost = { SnackbarHost(snackbarHostState) },
        topBar = {
            TopAppBar(
                title = { Text(if (fields.isNotEmpty()) "自分用にする" else "ウィジェット") },
                navigationIcon = { TextButton(onClick = { backWithSave() }) { Text("← 戻る") } },
                actions = {
                    ToolbarAction("⋮", "その他の操作") { editorMenu = true }
                    DropdownMenu(expanded = editorMenu, onDismissRequest = { editorMenu = false }) {
                        DropdownMenuItem(
                            text = { Text(if (showCode) "コードを閉じる" else "コードを書き換える") },
                            onClick = { editorMenu = false; showCode = !showCode },
                        )
                        DropdownMenuItem(
                            text = { Text("コピーしたコードを貼る") },
                            onClick = { editorMenu = false; doPaste() },
                        )
                        if (currentId != null) {
                            DropdownMenuItem(
                                text = { Text("削除") },
                                onClick = { editorMenu = false; deleteConfirm = true },
                            )
                        }
                    }
                },
            )
        },
        bottomBar = {
            val pinWidget = rememberWidgetPinner { pinOk ->
                scope.launch {
                    snackbarHostState.showSnackbar(
                        message = pinResultMessage(pinOk),
                        duration = if (pinOk) SnackbarDuration.Short else SnackbarDuration.Long,
                    )
                }
            }
            if (askPin) {
                PinKindDialog(
                    scriptName = name.ifBlank { "無題" },
                    code = code,
                    onDismiss = { askPin = false },
                    onConfirm = { kind ->
                        askPin = false
                        val id = if (currentId == null || isDirty()) save() else currentId!!
                        pinWidget(id, kind)
                    },
                )
            }
            // The button stays above the keyboard while a value is typed.
            Column(
                modifier = Modifier.fillMaxWidth().navigationBarsPadding().imePadding()
                    .padding(horizontal = 16.dp, vertical = 12.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Button(
                    enabled = problems.isEmpty(),
                    onClick = { askPin = true },
                    modifier = Modifier.fillMaxWidth(),
                ) { Text("ホーム画面に置く") }
                // The form refreshes the preview by itself.
                if (fields.isEmpty() || showCode) OutlinedButton(
                    enabled = !running,
                    onClick = {
                        if (currentId != null && isDirty()) save()
                        scope.launch { runCode() }
                    },
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    if (running) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(18.dp),
                            strokeWidth = 2.dp,
                            color = MaterialTheme.colorScheme.primary,
                        )
                        Spacer(Modifier.width(8.dp))
                        Text("確認中…")
                    } else {
                        Text("見てみる")
                    }
                }
            }
        },
    ) { padding ->
        Column(
            modifier = Modifier.fillMaxSize().padding(padding)
                .verticalScroll(rememberScrollState()).padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(Tokens.ItemSpacing),
        ) {
            @Composable
            fun nameField() {
                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it },
                    label = { Text(if (fields.isEmpty()) "名前" else "一覧での名前") },
                    singleLine = true,
                    shape = RoundedCornerShape(16.dp),
                    modifier = Modifier.fillMaxWidth(),
                )
            }
            if (fields.isEmpty()) nameField()
            val sampleKey = app.scriptlet.engine.sampleKeyForExactCode(code)
            val bundledTree = if (!isDirty() && result == null && sampleKey != null) bundled?.get(sampleKey) else null
            if (bundledTree != null) {
                Text("見本", style = MaterialTheme.typography.titleMedium)
                Card(
                    modifier = Modifier.fillMaxWidth().heightIn(max = 180.dp),
                    shape = RoundedCornerShape(Tokens.CardRadius),
                ) {
                    WidgetPreview(
                        previewHero(bundledTree),
                        Modifier.fillMaxWidth().padding(8.dp).clip(RoundedCornerShape(16.dp)),
                    )
                }
                Text(
                    if (running) "最新の表示にしています…" else "「見てみる」で最新の表示に。",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            } else if (result == null && fields.isNotEmpty()) {
                // Holds the preview's place, so the form does not jump when it arrives.
                Card(
                    modifier = Modifier.fillMaxWidth().height(180.dp),
                    shape = RoundedCornerShape(Tokens.CardRadius),
                ) {
                    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                        Text("表示を用意しています…", style = MaterialTheme.typography.bodyMedium)
                    }
                }
            }
            if (showCode) {
                OutlinedTextField(
                    value = code,
                    onValueChange = { code = it },
                    label = { Text("コード") },
                    modifier = Modifier.fillMaxWidth().height(280.dp),
                    textStyle = MaterialTheme.typography.bodyMedium.copy(fontFamily = FontFamily.Monospace),
                    shape = RoundedCornerShape(20.dp),
                    colors = OutlinedTextFieldDefaults.colors(
                        unfocusedContainerColor = MaterialTheme.colorScheme.surfaceVariant,
                        focusedContainerColor = MaterialTheme.colorScheme.surfaceVariant,
                        unfocusedBorderColor = MaterialTheme.colorScheme.outlineVariant,
                    ),
                )
            }
            @Composable
            fun unsavedNote() {
                if (isDirty()) {
                    Text(
                        "まだ保存していません。戻ると保存されます",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
            // Under the form it cannot push the field someone is typing in.
            if (fields.isEmpty()) unsavedNote()
            pasteNote?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.primary) }

            AnimatedContent(
                targetState = result,
                transitionSpec = {
                    fadeIn(tween(app.scriptlet.ui.Motion.MEDIUM1, easing = app.scriptlet.ui.Motion.StandardDecelerate)) togetherWith
                        fadeOut(tween(app.scriptlet.ui.Motion.SHORT4, easing = app.scriptlet.ui.Motion.StandardAccelerate))
                },
                label = "editorPreview",
            ) { r ->
            Column(
                modifier = Modifier.fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(Tokens.ItemSpacing),
            ) {
            when (r) {
                is RunResult.Success -> {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text("いまの表示", style = MaterialTheme.typography.titleMedium)
                        if (running) CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp)
                        TextButton(onClick = { bigPreview = r }) { Text("全体を見る") }
                    }
                    Card(
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(Tokens.CardRadius),
                    ) {
                        // With a form below, a tall widget must not push it off the screen.
                        Box(if (fields.isEmpty()) Modifier else Modifier.heightIn(max = 220.dp).clipToBounds()) {
                            WidgetPreview(
                                r.tree,
                                Modifier.wrapContentHeight(Alignment.Top, unbounded = true).fillMaxWidth().padding(8.dp)
                                    .clip(RoundedCornerShape(16.dp)),
                            )
                        }
                    }
                    if (fields.isEmpty()) Text(
                        "ホーム画面では見え方が変わることがあります。",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    if (AiReport.usesAi(code)) {
                        var reportOpen by remember { mutableStateOf(false) }
                        TextButton(onClick = { reportOpen = true }) { Text("AIの文章を報告") }
                        if (reportOpen) {
                            AiReportDialog(generated = OnDeviceAi.lastOutput, onDismiss = { reportOpen = false })
                        }
                    }
                    if (r.logs.isNotEmpty()) {
                        Text("記録", style = MaterialTheme.typography.titleSmall)
                        Text(r.logs.joinToString("\n"), style = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace))
                    }
                }
                is RunResult.Error -> {
                    val offline = isConnectionTrouble(r.message)
                    // Line numbers only help someone who is looking at the code.
                    val line = r.line.takeIf { !offline && showCode }
                    val errorLineText = line?.let { ln -> code.lines().getOrNull(ln - 1)?.trim() }
                    // M3 feedback pattern: an error region is errorContainer
                    // with onErrorContainer content (audit, 2026-11-19).
                    Card(
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(Tokens.CardRadius),
                        colors = CardDefaults.cardColors(
                            containerColor = MaterialTheme.colorScheme.errorContainer,
                            contentColor = MaterialTheme.colorScheme.onErrorContainer,
                        ),
                    ) {
                        Column(modifier = Modifier.padding(16.dp)) {
                            Text("うまく出せませんでした", style = MaterialTheme.typography.titleMedium)
                            if (line != null) {
                                Text("${line}行目の近くを見てください")
                            }
                            Text(plainError(r.message, line != null), style = MaterialTheme.typography.bodyMedium)
                            if (!errorLineText.isNullOrEmpty()) {
                                Spacer(Modifier.height(4.dp))
                                Text(
                                    "そのあたりの文: $errorLineText",
                                    style = MaterialTheme.typography.bodySmall,
                                )
                            }
                            if (r.logs.isNotEmpty()) {
                                Spacer(Modifier.height(4.dp))
                                Text(r.logs.joinToString("\n"), style = MaterialTheme.typography.bodySmall)
                            }
                            if (offline) {
                                TextButton(enabled = !running, onClick = { scope.launch { runCode() } }) { Text("もう一度試す") }
                            } else {
                                var sent by rememberSaveable { mutableStateOf(false) }
                                TextButton(onClick = {
                                    val where = r.line?.let { "${it}行目あたり。" }.orEmpty()
                                    sendToAi(context, fixRequest(code, where + r.message))
                                    sent = true
                                }) { Text("AIに直してもらう") }
                                if (sent) TextButton(onClick = { doPaste() }) { Text("AIの返事を貼る") }
                            }
                        }
                    }
                }
                null -> {}
            }
            }
            }
            if (fields.isNotEmpty()) {
                PersonalFields(
                    fields = fields,
                    onChange = { variable, literal -> code = withField(code, variable, literal) },
                    onPlace = { place ->
                        MyPlace.save(context, place)
                        // 「東京の天気」 must not go on naming the city it left.
                        fields.firstNotNullOfOrNull { it.place }?.let { name = name.replace(it.name, place.name) }
                        code = withPlace(code, place)
                    },
                    onProblem = { key, bad -> problems = if (bad) problems + key else problems - key },
                )
                nameField()
                unsavedNote()
            }
        }
    }

    pendingPaste?.let { text ->
        AlertDialog(
            onDismissRequest = { pendingPaste = null },
            title = { Text("上書きしますか") },
            text = { Text("今の内容を、コピーした内容で置き換えます。") },
            confirmButton = {
                TextButton(onClick = {
                    code = text
                    pasteNote = "貼り付けました"
                    scope.launch { runCode() }
                    pendingPaste = null
                }) { Text("置き換える") }
            },
            dismissButton = { TextButton(onClick = { pendingPaste = null }) { Text("キャンセル") } },
        )
    }
    if (deleteConfirm) {
        AlertDialog(
            onDismissRequest = { deleteConfirm = false },
            title = { Text("削除しますか") },
            text = { Text("「$name」を削除します。削除直後は「元に戻す」を選べます。") },
            confirmButton = {
                TextButton(onClick = {
                    deleteConfirm = false
                    val deleted = currentId?.let { store.delete(it) }
                    refreshWidgetsAsync(context)
                    if (deleted != null) onDeleted(deleted)
                    onBack()
                }) { Text("削除") }
            },
            dismissButton = { TextButton(onClick = { deleteConfirm = false }) { Text("キャンセル") } },
        )
    }

    bigPreview?.let { bp ->
        Dialog(onDismissRequest = { bigPreview = null }) {
            Card(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(Tokens.CardRadius),
            ) {
                Column(modifier = Modifier.padding(16.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Text("全体", style = MaterialTheme.typography.titleMedium)
                        TextButton(onClick = { bigPreview = null }) { Text("閉じる") }
                    }
                    WidgetPreview(bp.tree, Modifier.fillMaxWidth().height(430.dp).padding(8.dp))
                }
            }
        }
    }
}

/** Title and numbers only. Charts stay out so this card does not cover the buttons below. */
internal fun previewHero(node: app.scriptlet.engine.WidgetNode): app.scriptlet.engine.WidgetNode {
    val kids = node.children
    val cut = kids.indexOfFirst { it.type == "canvas" || it.type == "image" }
    if (cut <= 0) return node
    val end = if (kids[cut - 1].type == "spacer") cut - 1 else cut
    if (end <= 0) return node
    return node.copy(children = kids.take(end))
}
