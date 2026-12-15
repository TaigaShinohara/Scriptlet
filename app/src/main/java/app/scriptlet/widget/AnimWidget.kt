package app.scriptlet.widget

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.BroadcastReceiver
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.ServiceInfo
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.os.Build
import android.os.IBinder
import android.os.PowerManager
import android.os.SystemClock
import android.widget.RemoteViews
import app.scriptlet.R
import app.scriptlet.data.StoreProvider
import app.scriptlet.engine.CanvasRenderer
import app.scriptlet.engine.RunResult
import app.scriptlet.engine.ScriptEngine
import kotlinx.coroutines.CancellableContinuation
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import java.io.ByteArrayOutputStream
import java.io.File

/**
 * Phase A prototype — the "frame barrage" animation lane.
 *
 * Normal widgets render through Glance/RemoteViews, which the launcher only
 * rebuilds on discrete updates; there is no per-frame redraw path. This lane
 * sidesteps that: a dedicated provider whose RemoteViews hold ONE ImageView,
 * and a foreground service that re-runs the script per frame, rasterizes its
 * canvas through [CanvasRenderer], and swaps the bitmap via
 * [AppWidgetManager.updateAppWidget]. Deliberately separate from the Glance
 * widgets so the experiment can never destabilize them.
 *
 * Scope limits (Phase A, by design):
 *  - Only canvas-only scripts animate (the tree's single child is a canvas).
 *  - Scripts opt in with Script.animate({fps}); without it the widget shows
 *    frame 0 as a still image.
 *  - The loop runs only while the screen is on, and the service stops itself
 *    when no animation widgets remain.
 */

private const val ANIM_RUN_BUDGET_MS = 3_000L

/** What one render attempt produced for an animation widget. */
sealed interface AnimOutcome {
    /** A live frame; keep animating at [fps]. */
    data class Frame(val bitmap: Bitmap, val fps: Int) : AnimOutcome

    /** A still image (placeholder or non-animated script); push once, recheck rarely. */
    data class Still(val bitmap: Bitmap) : AnimOutcome

    /** Transient failure; keep the previous frame. */
    data object Failed : AnimOutcome
}

object AnimRenderer {

    /** The single canvas a script may animate, or null when it is not canvas-only. */
    private fun soleCanvas(tree: app.scriptlet.engine.WidgetNode) =
        when {
            tree.type == "canvas" -> tree
            tree.children.size == 1 && tree.children[0].type == "canvas" -> tree.children[0]
            else -> null
        }

    suspend fun renderOnce(
        context: Context,
        engine: ScriptEngine,
        appWidgetId: Int,
        frame: Int,
        elapsedMs: Long,
    ): AnimOutcome {
        val store = StoreProvider.get(context)
        val config = WidgetConfigStore(context)
        val mappedId = config.scriptIdFor(appWidgetId)
            ?: return AnimOutcome.Still(placeholder(context, "タップして、出すものを選んでください"))
        val script = store.scripts.value.firstOrNull { it.id == mappedId }
            ?: return AnimOutcome.Still(placeholder(context, "前に入っていたものが見つかりません。タップして選び直してください"))
        val result = try {
            engine.runWithin(ANIM_RUN_BUDGET_MS, script.id, script.code, frame, elapsedMs)
        } catch (t: Throwable) {
            null
        }
        return when (result) {
            is RunResult.Success -> {
                val canvas = soleCanvas(result.tree)
                    ?: return AnimOutcome.Still(
                        placeholder(context, "動くウィジェットは、絵を描く見本専用です"),
                    )
                val bmp = CanvasRenderer.render(canvas.opsJson, canvas.width, canvas.height)
                    ?: return AnimOutcome.Failed
                val fps = result.animationFps
                if (fps != null) {
                    AnimOutcome.Frame(bmp, fps)
                } else {
                    AnimOutcome.Still(bmp)
                }
            }
            else -> AnimOutcome.Failed
        }
    }

    /** Builds the RemoteViews for one animation widget showing [bitmap]. */
    fun remoteViews(context: Context, appWidgetId: Int, bitmap: Bitmap): RemoteViews {
        val views = RemoteViews(context.packageName, R.layout.widget_anim)
        views.setImageViewBitmap(R.id.anim_image, bitmap)
        val config = WidgetConfigStore(context)
        val mapped = config.scriptIdFor(appWidgetId)
        val scriptReady = mapped != null &&
            StoreProvider.get(context).scripts.value.any { it.id == mapped }
        val pending = if (!scriptReady) {
            val intent = Intent(context, WidgetConfigActivity::class.java).apply {
                putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, appWidgetId)
                flags = Intent.FLAG_ACTIVITY_NEW_TASK
            }
            PendingIntent.getActivity(
                context,
                appWidgetId,
                intent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
            )
        } else {
            // A configured animation re-runs, the same way a still widget does.
            val intent = Intent(context, AnimWidgetReceiver::class.java).apply {
                action = AnimWidgetReceiver.ACTION_TAP
                putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, appWidgetId)
            }
            PendingIntent.getBroadcast(
                context,
                appWidgetId,
                intent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
            )
        }
        views.setOnClickPendingIntent(R.id.anim_image, pending)
        return views
    }

    fun push(context: Context, appWidgetId: Int, bitmap: Bitmap) {
        try {
            AppWidgetManager.getInstance(context)
                .updateAppWidget(appWidgetId, remoteViews(context, appWidgetId, bitmap))
        } catch (_: Throwable) {
            // A vanished widget or an oversized bitmap must never kill the loop.
        }
    }

    private fun lastFrames(context: Context) =
        AnimLastFrameStore(File(context.filesDir, "widget-anim-last"))

    private fun mappedScript(context: Context, appWidgetId: Int) =
        WidgetConfigStore(context).scriptIdFor(appWidgetId)?.let { id ->
            StoreProvider.get(context).scripts.value.firstOrNull { it.id == id }
        }

    /** Keeps [bitmap] to show again when a later redraw of this widget fails. */
    fun remember(context: Context, appWidgetId: Int, bitmap: Bitmap) {
        val script = mappedScript(context, appWidgetId) ?: return
        val png = ByteArrayOutputStream()
        if (!bitmap.compress(Bitmap.CompressFormat.PNG, 100, png)) return
        lastFrames(context).save(appWidgetId, script.id, script.code, png.toByteArray())
    }

    /** The picture [remember] kept for the script this widget still shows. */
    fun remembered(context: Context, appWidgetId: Int): Bitmap? {
        val script = mappedScript(context, appWidgetId) ?: return null
        val png = lastFrames(context).load(appWidgetId, script.id, script.code) ?: return null
        return BitmapFactory.decodeByteArray(png, 0, png.size)
    }

    fun forget(context: Context, appWidgetId: Int) {
        lastFrames(context).remove(appWidgetId)
    }

    /** Soft placeholder card for states the user resolves by tapping. */
    fun placeholder(context: Context, message: String): Bitmap {
        val w = 440
        val h = 260
        val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bmp)
        val bg = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.parseColor("#FCE7F1") }
        canvas.drawRoundRect(RectF(0f, 0f, w.toFloat(), h.toFloat()), 36f, 36f, bg)
        val text = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#3D2C34")
            textSize = 30f
            textAlign = Paint.Align.CENTER
        }
        // Crude two-line wrap: the messages are short and fixed.
        val words = message.split("。")
        val lines = words.filter { it.isNotBlank() }.map { if (it.endsWith("。")) it else "$it。" }
        val startY = h / 2f - (lines.size - 1) * 22f
        lines.forEachIndexed { i, line ->
            canvas.drawText(line, w / 2f, startY + i * 44f, text)
        }
        return bmp
    }
}

/** Starts/stops the animation service; safe to call from anywhere. */
object WidgetAnimator {
    fun animWidgetIds(context: Context): IntArray =
        AppWidgetManager.getInstance(context)
            .getAppWidgetIds(ComponentName(context, AnimWidgetReceiver::class.java))

    /**
     * Starts the service when at least one animation widget exists.
     * False means Android refused the start (common right after a reboot,
     * until the user opens the app). True means it started, or there was
     * nothing to animate.
     */
    fun start(context: Context): Boolean {
        if (animWidgetIds(context).isEmpty()) return true
        return try {
            val intent = Intent(context, AnimService::class.java)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                context.startForegroundService(intent)
            } else {
                context.startService(intent)
            }
            true
        } catch (_: Exception) {
            // Background starts are restricted on Android 12+. The caller
            // shows that on the widget; opening the app tries again.
            false
        }
    }

    fun stop(context: Context) {
        try {
            context.stopService(Intent(context, AnimService::class.java))
        } catch (_: Exception) {
        }
    }
}

class AnimWidgetReceiver : AppWidgetProvider() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action == ACTION_TAP) {
            val id = intent.getIntExtra(
                AppWidgetManager.EXTRA_APPWIDGET_ID,
                AppWidgetManager.INVALID_APPWIDGET_ID,
            )
            if (id != AppWidgetManager.INVALID_APPWIDGET_ID) {
                onUpdate(context, AppWidgetManager.getInstance(context), intArrayOf(id))
            }
            return
        }
        super.onReceive(context, intent)
    }

    override fun onUpdate(context: Context, manager: AppWidgetManager, appWidgetIds: IntArray) {
        val pending = goAsync()
        CoroutineScope(SupervisorJob() + Dispatchers.Default).launch {
            try {
                val animated = mutableListOf<Int>()
                ScriptEngine(StoreProvider.get(context)).use { engine ->
                    for (id in appWidgetIds) {
                        when (val outcome = AnimRenderer.renderOnce(context, engine, id, 0, 0)) {
                            is AnimOutcome.Frame -> {
                                AnimRenderer.push(context, id, outcome.bitmap)
                                AnimRenderer.remember(context, id, outcome.bitmap)
                                animated += id
                            }
                            is AnimOutcome.Still -> {
                                AnimRenderer.push(context, id, outcome.bitmap)
                                AnimRenderer.remember(context, id, outcome.bitmap)
                            }
                            // The launcher may have lost the picture (reboot),
                            // so send the kept one rather than nothing.
                            AnimOutcome.Failed -> AnimRenderer.push(
                                context, id,
                                AnimRenderer.remembered(context, id)
                                    ?: AnimRenderer.placeholder(context, "読み込み中…"),
                            )
                        }
                    }
                }
                if (!WidgetAnimator.start(context) && animated.isNotEmpty()) {
                    val paused = AnimRenderer.placeholder(
                        context,
                        "アプリを開くと、アニメが動き出します。",
                    )
                    for (id in animated) AnimRenderer.push(context, id, paused)
                }
            } finally {
                pending.finish()
            }
        }
    }

    companion object {
        const val ACTION_TAP = "app.scriptlet.action.ANIM_TAP"
    }

    override fun onDeleted(context: Context, appWidgetIds: IntArray) {
        super.onDeleted(context, appWidgetIds)
        val config = WidgetConfigStore(context)
        appWidgetIds.forEach {
            config.remove(it)
            AnimRenderer.forget(context, it)
        }
        // Wake a loop that is parked for a dark screen, so it can see that
        // nothing is left and stop. While the screen is on it notices on
        // its own within a tick.
        AnimService.noteWidgetsChanged()
    }
}

/**
 * The frame-barrage loop. Foreground service (type specialUse — the only
 * type with no cumulative runtime cap; dataSync would be throttled to
 * 6h/24h on Android 15+). Drawing runs only while the screen is on.
 * While the screen is off the loop suspends until the next screen-on
 * (or until the last widget is removed). It does not wake every tick.
 */
class AnimService : Service() {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private var loopJob: Job? = null
    private var engine: ScriptEngine? = null

    private val screenLock = Any()

    @Volatile private var screenOn = true

    private var screenWaiter: CancellableContinuation<Unit>? = null

    private val states = AnimStates()

    private val screenReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            when (intent.action) {
                Intent.ACTION_SCREEN_OFF -> {
                    synchronized(screenLock) { screenOn = false }
                }
                Intent.ACTION_SCREEN_ON -> {
                    // This runs on the main thread: ask, and let the loop
                    // restart the clocks itself.
                    states.requestResume()
                    synchronized(screenLock) { screenOn = true }
                    wakeScreenWaiter()
                }
            }
        }
    }

    private suspend fun awaitScreenOn() {
        suspendCancellableCoroutine { cont ->
            val on = synchronized(screenLock) {
                if (screenOn) {
                    true
                } else {
                    screenWaiter = cont
                    cont.invokeOnCancellation {
                        synchronized(screenLock) {
                            if (screenWaiter === cont) screenWaiter = null
                        }
                    }
                    false
                }
            }
            // Resume outside the lock. Resuming here continues the loop
            // immediately, and that loop must not run while the lock is held.
            if (on) cont.resume(Unit) { _, _, _ -> }
        }
    }

    private fun wakeScreenWaiter() {
        val waiter = synchronized(screenLock) {
            val current = screenWaiter
            screenWaiter = null
            current
        }
        // The handler form does not throw when the loop was already cancelled.
        waiter?.resume(Unit) { _, _, _ -> }
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        onWidgetsChanged = { wakeScreenWaiter() }
        engine = ScriptEngine(StoreProvider.get(this))
        val filter = IntentFilter().apply {
            addAction(Intent.ACTION_SCREEN_OFF)
            addAction(Intent.ACTION_SCREEN_ON)
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            registerReceiver(screenReceiver, filter, Context.RECEIVER_NOT_EXPORTED)
        } else {
            registerReceiver(screenReceiver, filter)
        }
        // SCREEN_OFF is not sticky, so a screen that is already off never
        // delivers it. Read the live state after registering. Broadcasts are
        // queued on this same thread until onCreate returns, so this read is
        // the state the loop must start from.
        synchronized(screenLock) {
            screenOn = getSystemService(PowerManager::class.java)?.isInteractive != false
        }
        startForegroundWithNotification()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_STOP) {
            stopSelf()
            return START_NOT_STICKY
        }
        // Post again on every start: a notification posted before the user
        // allowed notifications only appears once it is re-posted.
        startForegroundWithNotification()
        if (loopJob?.isActive != true) {
            loopJob = scope.launch { loop() }
        }
        return START_STICKY
    }

    override fun onDestroy() {
        onWidgetsChanged = null
        try {
            unregisterReceiver(screenReceiver)
        } catch (_: Exception) {
        }
        scope.cancel()
        wakeScreenWaiter()
        engine?.close()
        super.onDestroy()
    }

    private fun startForegroundWithNotification() {
        val channelId = "anim_widget"
        val nm = getSystemService(NotificationManager::class.java)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            nm?.createNotificationChannel(
                NotificationChannel(channelId, "アニメーションウィジェット", NotificationManager.IMPORTANCE_LOW),
            )
        }
        val stopIntent = PendingIntent.getService(
            this,
            1,
            Intent(this, AnimService::class.java).setAction(ACTION_STOP),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val openIntent = PendingIntent.getActivity(
            this,
            0,
            Intent(this, app.scriptlet.MainActivity::class.java)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val notification: Notification = Notification.Builder(this, channelId)
            .setSmallIcon(R.drawable.ic_launcher_foreground)
            .setContentTitle("Scriptlet アニメーション")
            .setContentText("ウィジェットをアニメーション中（画面オフで自動停止）")
            .setContentIntent(openIntent)
            .addAction(Notification.Action.Builder(null, "止める", stopIntent).build())
            .setOngoing(true)
            .build()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            startForeground(NOTIF_ID, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE)
        } else {
            startForeground(NOTIF_ID, notification)
        }
    }

    private suspend fun loop() {
        var emptyTicks = 0
        while (true) {
            val ids = WidgetAnimator.animWidgetIds(this)
            when (animLoopStep(screenOn, ids.size)) {
                AnimLoopStep.CountEmpty -> {
                    // Nothing to animate: give stragglers ~10s, then stop.
                    if (++emptyTicks > 20) {
                        stopSelf()
                        return
                    }
                    delay(100)
                }
                AnimLoopStep.ParkUntilScreenOn -> {
                    // Dark screen: suspend until it turns on (or the last widget
                    // is removed). A 100ms poll here would wake the CPU all night.
                    emptyTicks = 0
                    states.retain(ids.toList())
                    awaitScreenOn()
                }
                AnimLoopStep.Render -> {
                    emptyTicks = 0
                    states.retain(ids.toList())
                    val now = SystemClock.uptimeMillis()
                    states.applyResume(now)
                    for (id in ids) {
                        val state = states.get(id)
                        if (now < state.nextDueUptime) continue
                        if (state.startUptime == 0L) state.startUptime = now
                        val elapsed = now - state.startUptime
                        val eng = engine ?: continue
                        when (val outcome = AnimRenderer.renderOnce(this, eng, id, state.frame, elapsed)) {
                            is AnimOutcome.Frame -> {
                                AnimRenderer.push(this, id, outcome.bitmap)
                                // First frame only: writing every frame is too costly.
                                if (state.frame == 0) AnimRenderer.remember(this, id, outcome.bitmap)
                                state.intervalMs = (1_000L / outcome.fps).coerceIn(100L, 1_000L)
                                state.frame++
                                state.lastStill = null
                                state.nextDueUptime = SystemClock.uptimeMillis() + state.intervalMs
                            }
                            is AnimOutcome.Still -> {
                                // Push only on change: a non-animated canvas
                                // script (e.g. a clock) then behaves like a
                                // slow still widget instead of freezing, and
                                // placeholders are not re-sent every cycle.
                                if (state.lastStill?.sameAs(outcome.bitmap) != true) {
                                    AnimRenderer.push(this, id, outcome.bitmap)
                                    AnimRenderer.remember(this, id, outcome.bitmap)
                                    state.lastStill = outcome.bitmap
                                }
                                state.nextDueUptime = now + 30_000L
                            }
                            AnimOutcome.Failed -> {
                                state.nextDueUptime = now + maxOf(state.intervalMs, 1_000L)
                            }
                        }
                    }
                    delay(100)
                }
            }
        }
    }

    companion object {
        const val ACTION_STOP = "app.scriptlet.action.ANIM_STOP"
        private const val NOTIF_ID = 4201

        @Volatile
        private var onWidgetsChanged: (() -> Unit)? = null

        internal fun noteWidgetsChanged() {
            onWidgetsChanged?.invoke()
        }
    }
}
