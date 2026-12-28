package app.scriptlet.widget

import android.content.ComponentName
import android.content.Context
import android.appwidget.AppWidgetManager
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.glance.GlanceId
import androidx.glance.GlanceModifier
import androidx.glance.LocalSize
import androidx.glance.action.ActionParameters
import androidx.glance.appwidget.AppWidgetId
import androidx.glance.appwidget.GlanceAppWidget
import androidx.glance.appwidget.GlanceAppWidgetReceiver
import androidx.glance.appwidget.SizeMode
import androidx.glance.appwidget.action.ActionCallback
import androidx.glance.appwidget.action.actionRunCallback
import androidx.glance.appwidget.cornerRadius
import androidx.glance.appwidget.provideContent
import androidx.glance.background
import androidx.glance.layout.Alignment
import androidx.glance.layout.padding
import androidx.glance.layout.Box
import androidx.glance.layout.fillMaxSize
import androidx.glance.text.Text
import androidx.glance.action.actionStartActivity
import androidx.glance.action.clickable
import app.scriptlet.data.ScriptItem
import app.scriptlet.engine.RunResult
import app.scriptlet.engine.homeScreenError
import app.scriptlet.engine.ScriptEngine
import app.scriptlet.engine.WIDGET_RUN_BUDGET_MS
import app.scriptlet.engine.WIDGET_SCRIPT_BUDGET_MS
import app.scriptlet.engine.WidgetNode
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/** Tap on the widget re-runs its script. */
class RefreshAction : ActionCallback {
    @android.annotation.SuppressLint("RestrictedApi") // AppWidgetId: see BaseScriptletWidget
    override suspend fun onAction(
        context: Context,
        glanceId: GlanceId,
        parameters: ActionParameters,
    ) {
        val appWidgetId = (glanceId as? AppWidgetId)?.appWidgetId ?: return
        WidgetKinds.requestRefresh(context, appWidgetId)
    }
}

/** Tap on an unconfigured widget opens its own config screen. */
class ConfigureAction : ActionCallback {
    @android.annotation.SuppressLint("RestrictedApi") // AppWidgetId: see BaseScriptletWidget
    override suspend fun onAction(
        context: Context,
        glanceId: GlanceId,
        parameters: ActionParameters,
    ) {
        val appWidgetId = (glanceId as? AppWidgetId)?.appWidgetId ?: return
        val intent = android.content.Intent(context, WidgetConfigActivity::class.java)
            .putExtra(android.appwidget.AppWidgetManager.EXTRA_APPWIDGET_ID, appWidgetId)
            .addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK)
        context.startActivity(intent)
    }
}

/** The three widget size kinds and their receivers, in picker order. */
object WidgetKinds {
    // Glance keeps an active session after publishing RemoteViews. Keep
    // its invalidation signal separate from the request to start a session.
    internal val refreshVersions = MutableStateFlow<Map<Int, Long>>(emptyMap())

    internal fun invalidate(appWidgetIds: IntArray) {
        refreshVersions.update { versions ->
            versions + appWidgetIds.associateWith { (versions[it] ?: 0L) + 1L }
        }
    }

    internal fun forget(appWidgetIds: IntArray) {
        refreshVersions.update { it - appWidgetIds.toSet() }
    }

    @android.annotation.SuppressLint("RestrictedApi")
    suspend fun requestRefresh(context: Context, appWidgetId: Int) {
        // The animation widget is not a Glance widget: updating it through
        // Glance would overwrite its frame view. Its receiver renders it and
        // starts the frame service.
        if (isAnimProvider(providerClassName(context, appWidgetId))) {
            context.sendBroadcast(
                android.content.Intent(context, AnimWidgetReceiver::class.java)
                    .setAction(AnimWidgetReceiver.ACTION_TAP)
                    .putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, appWidgetId),
            )
            return
        }
        invalidate(intArrayOf(appWidgetId))
        widgetFor(context, appWidgetId).update(context, AppWidgetId(appWidgetId))
    }

    internal fun isAnimProvider(className: String?): Boolean =
        className == AnimWidgetReceiver::class.java.name

    val receiverClasses: List<Class<out BaseScriptletWidgetReceiver>> = listOf(
        ScriptletWidgetSmallReceiver::class.java,
        ScriptletWidgetReceiver::class.java,
        ScriptletWidgetLargeReceiver::class.java,
    )

    /** The provider class name that owns [appWidgetId], or null when unknown. */
    fun providerClassName(context: Context, appWidgetId: Int): String? = try {
        android.appwidget.AppWidgetManager.getInstance(context)
            .getAppWidgetInfo(appWidgetId)?.provider?.className
    } catch (t: Throwable) {
        null
    }

    /** The widget implementation that owns [appWidgetId], by its provider. */
    fun widgetFor(context: Context, appWidgetId: Int): GlanceAppWidget {
        val providerClass = providerClassName(context, appWidgetId)
        return when (providerClass) {
            ScriptletWidgetSmallReceiver::class.java.name -> ScriptletWidgetSmall()
            ScriptletWidgetLargeReceiver::class.java.name -> ScriptletWidgetLarge()
            else -> ScriptletWidget()
        }
    }
}

/** Everything provideGlance needs, computed before composition starts. */
private class PreparedWidget(
    val script: ScriptItem?,
    val mappedId: String?,
    val result: RunResult?,
    val images: Map<String, android.graphics.Bitmap>,
    val options: WidgetOptions,
    /** When [result] is an earlier success shown because this run failed: the time it was made. */
    val staleSince: Long? = null,
)

/** Tells that the display is the earlier one, and from when. */
internal fun staleLabel(since: Long, now: Long): String {
    val zone = java.time.ZoneId.systemDefault()
    val then = java.time.Instant.ofEpochMilli(since).atZone(zone)
    val today = java.time.Instant.ofEpochMilli(now).atZone(zone).toLocalDate()
    val time = "%d:%02d".format(then.hour, then.minute)
    val day = if (then.toLocalDate() == today) "" else "${then.monthValue}/${then.dayOfMonth} "
    return "⚠ $day${time}の内容"
}

private fun lastGoodStore(context: Context) =
    LastGoodStore(java.io.File(context.filesDir, "widget-last"))

abstract class BaseScriptletWidget : GlanceAppWidget() {

    // The real cell size, so a canvas drawn wider than the widget can be
    // scaled to fit. Nothing else depends on the size, so fixed steps (which
    // only report a lower bound) had no use here.
    override val sizeMode: SizeMode = SizeMode.Exact

    // Glance 1.1.1 marks AppWidgetId @RestrictTo(LIBRARY_GROUP), yet casting the
    // GlanceId to it is the only public way to learn which widget instance is
    // being rendered (Glance's own samples do exactly this) — hence the
    // targeted suppression rather than a workaround.
    @android.annotation.SuppressLint("RestrictedApi")
    override suspend fun provideGlance(context: Context, id: GlanceId): Unit = coroutineScope {
        val appWidgetId = (id as? AppWidgetId)?.appWidgetId
        val versionAtStart = appWidgetId?.let { WidgetKinds.refreshVersions.value[it] }
        val render = MutableStateFlow(prepareSafely(context, appWidgetId))

        if (appWidgetId != null) {
            launch {
                WidgetKinds.refreshVersions.map { it[appWidgetId] }.distinctUntilChanged().collect { version ->
                    if (version != null && version != versionAtStart) {
                        // A failed preparation keeps what is already shown.
                        prepareSafely(context, appWidgetId)?.let { render.value = it }
                    }
                }
            }
        }

        provideContent {
            val current by render.collectAsState()
            val prepared = current
            if (prepared == null) {
                Box(
                    modifier = GlanceModifier.fillMaxSize().clickable(
                        actionStartActivity(ComponentName(context, app.scriptlet.MainActivity::class.java)),
                    ),
                ) { Text("Scriptlet") }
                return@provideContent
            }
            val script = prepared.script
            val result = prepared.result
            val options = prepared.options
            var frame: GlanceModifier = GlanceModifier.fillMaxSize()
            val bgColor = options.bgHex?.let {
                try {
                    androidx.compose.ui.graphics.Color(android.graphics.Color.parseColor(it))
                } catch (_: Throwable) {
                    null
                }
            }
            val needsFallbackSurface = script == null || result is RunResult.Error || result !is RunResult.Success
            if (needsFallbackSurface) {
                // Keep unconfigured/error widgets clearly visible on any wallpaper.
                frame = frame
                    .background(androidx.glance.unit.ColorProvider(androidx.compose.ui.graphics.Color(0xFFFFFBF7)))
                    .cornerRadius(24.dp)
                    .padding(16.dp)
            } else {
                if (bgColor != null) {
                    frame = frame.background(androidx.glance.unit.ColorProvider(bgColor))
                }
                // Corner radius is its own choice. It used to apply only when a
                // background color was set, so "no background, rounded" matched
                // the config preview and then came out square on the home screen.
                if (options.cornerDp > 0) {
                    frame = frame.cornerRadius(options.cornerDp.dp)
                }
            }
            if (options.paddingDp > 0) {
                frame = frame.padding(options.paddingDp.dp)
            }
            // A configured widget re-runs on tap. An unconfigured one opens
            // its OWN config screen (for this exact widget id), so a widget
            // whose launcher configure flow never completed — or whose
            // script was deleted — can be fixed in place, without the
            // delete-and-re-add dance the old placeholder demanded.
            val tapAction = if (script != null) {
                frame.clickable(actionRunCallback<RefreshAction>())
            } else if (appWidgetId != null) {
                frame.clickable(actionRunCallback<ConfigureAction>())
            } else {
                frame.clickable(
                    actionStartActivity(
                        ComponentName(context, app.scriptlet.MainActivity::class.java),
                    ),
                )
            }
            val fallbackStyle = androidx.glance.text.TextStyle(
                color = androidx.glance.unit.ColorProvider(androidx.compose.ui.graphics.Color(0xFF2C1E26)),
            )
            Box(modifier = tapAction) {
                when {
                    script != null && result is RunResult.Success -> {
                        val width = LocalSize.current.width.value - options.paddingDp * 2
                        val fit = contentFit(
                            result.tree,
                            width = width,
                            height = LocalSize.current.height.value - options.paddingDp * 2,
                            textScale = options.textScale,
                            images = imageSizes(context, prepared.images),
                            measureText = deviceTextMeasurer(context),
                        )
                        GlanceTree(
                            result.tree,
                            prepared.images,
                            textScale = options.textScale * fit.text,
                            availableWidth = width,
                            gapScale = fit.gap,
                        )
                        if (prepared.staleSince != null) {
                            Box(
                                modifier = GlanceModifier.fillMaxSize().padding(4.dp),
                                contentAlignment = Alignment.BottomEnd,
                            ) {
                                Text(
                                    staleLabel(prepared.staleSince, System.currentTimeMillis()),
                                    style = fallbackStyle.copy(fontSize = 10.sp),
                                    modifier = GlanceModifier
                                        .background(androidx.glance.unit.ColorProvider(androidx.compose.ui.graphics.Color(0xFFFFFBF7)))
                                        .cornerRadius(6.dp)
                                        .padding(horizontal = 4.dp),
                                )
                            }
                        }
                    }
                    script != null && result is RunResult.Error -> Text(
                        text = homeScreenError(result.message),
                        style = fallbackStyle,
                        maxLines = 6,
                    )
                    script != null -> Text("Scriptlet", style = fallbackStyle)
                    appWidgetId == null -> Text("Scriptlet", style = fallbackStyle)
                    prepared.mappedId == null -> Text(
                        "まだ何も入っていません。タップして、出すものを選んでください。",
                        style = fallbackStyle,
                        maxLines = 6,
                    )
                    else -> Text(
                        "前に入っていたものが見つかりません。タップして選び直してください。",
                        style = fallbackStyle,
                        maxLines = 6,
                    )
                }
            }
        }
    }

    private suspend fun prepareSafely(context: Context, appWidgetId: Int?): PreparedWidget? = try {
        prepare(context, appWidgetId)
    } catch (e: CancellationException) {
        throw e
    } catch (_: Throwable) {
        // A failed preparation still leaves a tappable widget in the launcher.
        null
    }

    private suspend fun prepare(context: Context, appWidgetId: Int?): PreparedWidget {
        val store = app.scriptlet.data.StoreProvider.get(context)
        val config = WidgetConfigStore(context)
        val scripts = store.scripts.value
        // The per-instance mapping is the ONLY source of truth for what this
        // widget shows. There is deliberately no fallback to another script:
        // an unconfigured instance used to render whichever script had been
        // edited most recently, so placed widgets silently turned into
        // different widgets than the one chosen for them.
        val mappedId = appWidgetId?.let { config.scriptIdFor(it) }
        val script = mappedId?.let { mid -> scripts.firstOrNull { it.id == mid } }

        val result: RunResult? = if (script != null) {
            // The widget has its own budget. Close this engine even when a
            // timed-out detached run is still waiting on network or native code.
            try {
                ScriptEngine(store).use { engine ->
                    engine.runWithin(
                        WIDGET_RUN_BUDGET_MS,
                        script.id,
                        script.code,
                        runBudgetMs = WIDGET_SCRIPT_BUDGET_MS,
                    )
                } ?: RunResult.Error(
                    "時間内に読み込めませんでした。タップすると、もう一度試します。",
                    null,
                    emptyList(),
                )
            } catch (e: CancellationException) {
                throw e
            } catch (t: Throwable) {
                RunResult.Error(t.message ?: "", null, emptyList())
            }
        } else {
            null
        }

        var shown = result
        var staleSince: Long? = null
        if (appWidgetId != null && script != null) {
            val lastGood = lastGoodStore(context)
            if (result is RunResult.Success) {
                lastGood.save(appWidgetId, script.id, script.code, result.treeJson)
            } else {
                val previous = lastGood.load(appWidgetId, script.id, script.code)?.let { json ->
                    runCatching { WidgetNode.fromJson(json) }.getOrNull()
                }
                if (previous != null) {
                    shown = RunResult.Success(previous, emptyList())
                    staleSince = lastGood.savedAt(appWidgetId)
                }
            }
        }

        val images = if (shown is RunResult.Success) {
            try {
                app.scriptlet.engine.ImageResolver.resolveAll(shown.tree)
            } catch (e: CancellationException) {
                throw e
            } catch (t: Throwable) {
                emptyMap()
            }
        } else {
            emptyMap()
        }

        val options = appWidgetId?.let { config.optionsFor(it) } ?: WidgetOptions()
        return PreparedWidget(script, mappedId, shown, images, options, staleSince)
    }
}

/** Standard kind: 4×2. The original widget — existing placements keep working. */
class ScriptletWidget : BaseScriptletWidget()

/** Small kind: 2×2, for one-glance numbers and clocks. */
class ScriptletWidgetSmall : BaseScriptletWidget()

/** Large kind: 4×4, for calendars, charts and boards. */
class ScriptletWidgetLarge : BaseScriptletWidget()

abstract class BaseScriptletWidgetReceiver : GlanceAppWidgetReceiver() {
    override fun onUpdate(context: Context, appWidgetManager: AppWidgetManager, appWidgetIds: IntArray) {
        DayChangeReceiver.schedule(context)
        WidgetKinds.invalidate(appWidgetIds)
        super.onUpdate(context, appWidgetManager, appWidgetIds)
    }

    override fun onDeleted(context: Context, appWidgetIds: IntArray) {
        super.onDeleted(context, appWidgetIds)
        WidgetKinds.forget(appWidgetIds)
        val config = WidgetConfigStore(context)
        val lastGood = lastGoodStore(context)
        appWidgetIds.forEach {
            config.remove(it)
            lastGood.remove(it)
        }
    }
}

class ScriptletWidgetReceiver : BaseScriptletWidgetReceiver() {
    override val glanceAppWidget: GlanceAppWidget = ScriptletWidget()
}

class ScriptletWidgetSmallReceiver : BaseScriptletWidgetReceiver() {
    override val glanceAppWidget: GlanceAppWidget = ScriptletWidgetSmall()
}

class ScriptletWidgetLargeReceiver : BaseScriptletWidgetReceiver() {
    override val glanceAppWidget: GlanceAppWidget = ScriptletWidgetLarge()
}

/** Receives the pinned widget id from requestPinAppWidget and binds the requested script immediately. */
class PinWidgetReceiver : android.content.BroadcastReceiver() {
    @android.annotation.SuppressLint("RestrictedApi")
    override fun onReceive(context: Context, intent: android.content.Intent) {
        val appWidgetId = intent.getIntExtra(
            android.appwidget.AppWidgetManager.EXTRA_APPWIDGET_ID,
            android.appwidget.AppWidgetManager.INVALID_APPWIDGET_ID,
        )
        val scriptId = intent.getStringExtra(WidgetConfigActivity.EXTRA_SCRIPT_ID)
        if (appWidgetId == android.appwidget.AppWidgetManager.INVALID_APPWIDGET_ID || scriptId.isNullOrBlank()) {
            return
        }
        val config = WidgetConfigStore(context)
        if (config.scriptIdFor(appWidgetId) == null) {
            val code = app.scriptlet.data.StoreProvider.get(context).scripts.value.firstOrNull { it.id == scriptId }?.code
            val isAnim = WidgetKinds.providerClassName(context, appWidgetId) == AnimWidgetReceiver::class.java.name
            config.setConfig(
                appWidgetId,
                scriptId,
                if (code == null || isAnim) WidgetOptions() else firstLook(code),
            )
        }
        val pending = goAsync()
        val appContext = context.applicationContext
        CoroutineScope(Dispatchers.Default).launch {
            try {
                WidgetKinds.requestRefresh(appContext, appWidgetId)
            } finally {
                pending.finish()
            }
        }
    }
}
