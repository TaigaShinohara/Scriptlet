package app.scriptlet.widget

import android.Manifest
import android.app.Activity
import android.appwidget.AppWidgetManager
import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.selection.selectable
import androidx.compose.ui.semantics.Role
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import app.scriptlet.ui.ChoiceChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.lifecycle.lifecycleScope
import app.scriptlet.engine.RunResult
import app.scriptlet.engine.homeScreenError
import app.scriptlet.engine.ScriptEngine
import app.scriptlet.engine.WidgetNode
import app.scriptlet.scriptSummary
import app.scriptlet.ui.Tokens
import app.scriptlet.ui.WidgetPreview
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

/** Shown when a widget is placed: pick the script and the frame customization for this widget instance. */
class WidgetConfigActivity : ComponentActivity() {
    private val store by lazy { app.scriptlet.data.StoreProvider.get(this) }
    private val engineInstance = lazy { ScriptEngine(store) }
    private val engine by engineInstance

    /** Non-null while the permission dialog is up: the value of wasConfigured at save time. */
    private var pendingWasConfigured: Boolean? = null

    private val notificationPermission =
        registerForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
            val wasConfigured = pendingWasConfigured ?: return@registerForActivityResult
            pendingWasConfigured = null
            // The activity may have been recreated behind the dialog, and
            // onCreate resets the result to CANCELED.
            setResult(
                Activity.RESULT_OK,
                Intent().putExtra(
                    AppWidgetManager.EXTRA_APPWIDGET_ID,
                    intent.getIntExtra(
                        AppWidgetManager.EXTRA_APPWIDGET_ID,
                        AppWidgetManager.INVALID_APPWIDGET_ID,
                    ),
                ),
            )
            if (granted) WidgetAnimator.start(this)
            leave(wasConfigured)
        }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        pendingWasConfigured?.let { outState.putBoolean(STATE_PENDING, it) }
    }

    /** Closes after a decision; a newly added widget goes to the home screen. */
    private fun leave(wasConfigured: Boolean) {
        if (!wasConfigured) {
            // Adding: jump to the home screen so
            // the placed widget is right there.
            try {
                startActivity(
                    Intent(Intent.ACTION_MAIN)
                        .addCategory(Intent.CATEGORY_HOME)
                        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
                )
            } catch (e: Exception) {
                // No launcher to go to: just close.
            }
        }
        finish()
    }

    override fun onDestroy() {
        if (engineInstance.isInitialized()) engine.close()
        super.onDestroy()
    }


    private suspend fun refreshWidget(appWidgetId: Int) {
        if (WidgetKinds.providerClassName(this, appWidgetId) ==
            AnimWidgetReceiver::class.java.name
        ) {
            // Animation lane: render frame 0 right away, then hand over to
            // the frame-swap service (started here, in the foreground, which
            // is the one reliable FGS start point).
            when (val outcome = AnimRenderer.renderOnce(this, engine, appWidgetId, 0, 0)) {
                is AnimOutcome.Frame -> AnimRenderer.push(this, appWidgetId, outcome.bitmap)
                is AnimOutcome.Still -> AnimRenderer.push(this, appWidgetId, outcome.bitmap)
                AnimOutcome.Failed -> Unit
            }
            WidgetAnimator.start(this)
            return
        }
        WidgetKinds.requestRefresh(this, appWidgetId)
    }

    companion object {
        /** Extra carrying the script id when the widget was pinned from inside the app. */
        const val EXTRA_SCRIPT_ID = "script_id"
        private const val STATE_PENDING = "pending_was_configured"
    }

    @OptIn(ExperimentalLayoutApi::class)
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val appWidgetId = intent?.extras?.getInt(
            AppWidgetManager.EXTRA_APPWIDGET_ID,
            AppWidgetManager.INVALID_APPWIDGET_ID,
        ) ?: AppWidgetManager.INVALID_APPWIDGET_ID

        if (savedInstanceState?.containsKey(STATE_PENDING) == true) {
            pendingWasConfigured = savedInstanceState.getBoolean(STATE_PENDING)
        }

        // If the user backs out, the widget must not be added.
        setResult(Activity.RESULT_CANCELED)
        if (appWidgetId == AppWidgetManager.INVALID_APPWIDGET_ID) {
            finish()
            return
        }

        val config = WidgetConfigStore(this)
        // First-time setup (this widget had no script yet) counts as
        // "adding": after deciding, go straight to the home screen so the
        // user sees the widget where it landed (user request, 2026-11-17).
        // Re-configuring an already-set widget stays in the app.
        val wasConfigured = config.scriptIdFor(appWidgetId) != null
        val preselectId = intent?.extras?.getString(EXTRA_SCRIPT_ID)
            ?.takeIf { id -> store.scripts.value.any { it.id == id } }
            ?: config.scriptIdFor(appWidgetId)
        val existing = if (wasConfigured) {
            config.optionsFor(appWidgetId)
        } else {
            store.scripts.value.firstOrNull { it.id == preselectId }?.let { firstLook(it.code) } ?: WidgetOptions()
        }
        val isAnim = WidgetKinds.providerClassName(this, appWidgetId) ==
            AnimWidgetReceiver::class.java.name

        val bgOptions: List<Pair<String, String?>> = listOf(
            "なし" to null,
            "白" to "#ffffff",
            "黒" to "#111827",
            "ピンク" to "#fce7f1",
            "紫" to "#f1e6f7",
            "水色" to "#e0f2fb",
            "紺" to "#1f2937",
        )
        val padOptions = listOf("なし" to 0, "ふつう" to 8, "広め" to 16)
        val cornerOptions = listOf("なし" to 0, "ふつう" to 12, "丸め" to 24)
        val scaleOptions = listOf("ふつう" to 1f, "大きめ" to 1.2f, "最大" to 1.4f)

        setContent {
            app.scriptlet.ui.ScriptletTheme {
                val scripts by store.scripts.collectAsState()
                // rememberSaveable, not remember: with plain remember, a
                // rotation or process recreation silently reset the picks
                // back to the preselection, and deciding then saved a
                // different script than the one the user had tapped.
                var selectedId by rememberSaveable { mutableStateOf(preselectId) }
                var bgIdx by rememberSaveable {
                    mutableIntStateOf(bgOptions.indexOfFirst { it.second == existing.bgHex }.coerceAtLeast(0))
                }
                var padIdx by rememberSaveable {
                    mutableIntStateOf(padOptions.indexOfFirst { it.second == existing.paddingDp }.coerceAtLeast(0))
                }
                var cornerIdx by rememberSaveable {
                    mutableIntStateOf(cornerOptions.indexOfFirst { it.second == existing.cornerDp }.coerceAtLeast(0))
                }
                var scaleIdx by rememberSaveable {
                    mutableIntStateOf(scaleOptions.indexOfFirst { it.second == existing.textScale }.coerceAtLeast(0))
                }

                // Live framed preview: run the selected script once per
                // selection and draw its tree inside the chosen frame, so the
                // look can be checked *before* deciding (the in-app editor
                // preview intentionally stays frame-less).
                var previewTree by remember { mutableStateOf<WidgetNode?>(null) }
                var previewNote by remember { mutableStateOf<String?>(null) }
                LaunchedEffect(selectedId) {
                    val script = scripts.firstOrNull { it.id == selectedId }
                    previewTree = null
                    previewNote = if (script == null) null else "読み込んでいます…"
                    if (script != null) {
                        try {
                            val r = engine.runWithin(40_000, script.id, script.code)
                            when (r) {
                                is RunResult.Success -> {
                                    previewTree = r.tree
                                    previewNote = null
                                }
                                is RunResult.Error -> previewNote = homeScreenError(r.message)
                                null -> previewNote =
                                    "時間内に読み込めませんでした。あとで、もう一度試してください。"
                            }
                        } catch (e: CancellationException) {
                            throw e
                        } catch (e: Exception) {
                            previewNote = homeScreenError(e.message ?: "")
                        }
                    }
                }

                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(MaterialTheme.colorScheme.background)
                        // No Scaffold here, so consume the system-bar insets
                        // explicitly: without this the title slides under the
                        // status bar (seen on device).
                        .statusBarsPadding()
                        .navigationBarsPadding()
                        .padding(horizontal = 16.dp),
                ) {
                    Column(
                        modifier = Modifier
                            .weight(1f)
                            .verticalScroll(rememberScrollState()),
                    ) {
                        Spacer(Modifier.height(16.dp))
                        Text(
                            "表示する内容",
                            style = MaterialTheme.typography.titleLarge,
                        )
                        Spacer(Modifier.height(8.dp))
                        if (scripts.isEmpty()) {
                            Text(
                                "先にアプリで見本を選んでください。",
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        scripts.forEach { script ->
                            val selected = script.id == selectedId
                            Card(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(vertical = 4.dp)
                                    .selectable(selected, role = Role.RadioButton) {
                                        selectedId = script.id
                                        if (!wasConfigured) {
                                            val look = firstLook(script.code)
                                            bgIdx = bgOptions.indexOfFirst { it.second == look.bgHex }
                                            cornerIdx = cornerOptions.indexOfFirst { it.second == look.cornerDp }
                                        }
                                    },
                                shape = RoundedCornerShape(Tokens.CardRadius),
                                border = if (selected) {
                                    BorderStroke(2.dp, MaterialTheme.colorScheme.primary)
                                } else {
                                    null
                                },
                                colors = if (selected) {
                                    CardDefaults.cardColors(
                                        containerColor = MaterialTheme.colorScheme.primaryContainer,
                                    )
                                } else {
                                    CardDefaults.cardColors()
                                },
                            ) {
                                Column(modifier = Modifier.padding(16.dp)) {
                                    Text(
                                        (if (selected) "✓ " else "") + script.name,
                                        style = MaterialTheme.typography.titleMedium,
                                    )
                                    val summary = scriptSummary(script)
                                    if (summary.isNotEmpty()) {
                                        Text(
                                            summary,
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        )
                                    }
                                }
                            }
                        }

                        Spacer(Modifier.height(20.dp))
                        if (isAnim) {
                            Text("見た目", style = MaterialTheme.typography.titleLarge)
                            Text(
                                "動く絵の見た目は固定です。決定後に通知の許可を求めることがあります。",
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.padding(top = 8.dp),
                            )
                        } else {
                        Text("見た目（任意）", style = MaterialTheme.typography.titleLarge)

                        @Composable
                        fun chipRow(
                            label: String,
                            options: List<Pair<String, *>>,
                            selected: Int,
                            onSelect: (Int) -> Unit,
                        ) {
                            Text(label, style = MaterialTheme.typography.titleSmall, modifier = Modifier.padding(top = 12.dp, bottom = 4.dp))
                            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                options.forEachIndexed { i, (name, _) ->
                                    ChoiceChip(name, i == selected) { onSelect(i) }
                                }
                            }
                        }

                        chipRow("背景色", bgOptions, bgIdx) { bgIdx = it }
                        chipRow("余白", padOptions, padIdx) { padIdx = it }
                        chipRow("角丸", cornerOptions, cornerIdx) { cornerIdx = it }
                        chipRow("文字の大きさ", scaleOptions, scaleIdx) { scaleIdx = it }
                        }
                        Spacer(Modifier.height(16.dp))
                    }

                    if (selectedId != null) {
                        Spacer(Modifier.height(16.dp))
                        Text(
                            if (isAnim) "プレビュー" else "プレビュー（外枠つき）",
                            style = MaterialTheme.typography.titleMedium,
                        )
                        Text(
                            "実際の表示と少し異なる場合があります。",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        Spacer(Modifier.height(Tokens.SmallSpacing))
                        val bgHex = if (isAnim) null else bgOptions[bgIdx].second
                        val frameColor = bgHex?.let {
                            runCatching { Color(android.graphics.Color.parseColor(it)) }.getOrNull()
                        }
                        val cornerDp = if (isAnim) 0 else cornerOptions[cornerIdx].second
                        var frame = Modifier.fillMaxWidth().heightIn(max = 200.dp).clip(RoundedCornerShape(cornerDp.dp))
                        if (frameColor != null) frame = frame.background(frameColor)
                        frame = frame.padding((if (isAnim) 0 else padOptions[padIdx].second).dp)
                        Box(modifier = frame) {
                            val baseDensity = LocalDensity.current
                            CompositionLocalProvider(
                                LocalDensity provides Density(
                                    baseDensity.density,
                                    baseDensity.fontScale * (if (isAnim) 1f else scaleOptions[scaleIdx].second),
                                ),
                            ) {
                                val tree = previewTree
                                if (tree != null) {
                                    app.scriptlet.ui.InkFor(frameColor ?: Color.Unspecified) {
                                        WidgetPreview(tree, Modifier.fillMaxWidth())
                                    }
                                } else {
                                    Text(
                                        previewNote ?: "",
                                        style = MaterialTheme.typography.bodyMedium,
                                        // White only on the dark frames; light
                                        // frames keep the default readable tone.
                                        color = when {
                                            bgHex == "#111827" || bgHex == "#1f2937" -> Color.White
                                            frameColor != null -> Tokens.PreviewInk
                                            else -> MaterialTheme.colorScheme.onSurfaceVariant
                                        },
                                    )
                                }
                            }
                        }
                    }


                    // The decision stays reachable: fixed at the bottom,
                    // outside the scroll area.
                    Button(
                        enabled = selectedId != null,
                        onClick = {
                            val sid = selectedId ?: return@Button
                            // One synchronous commit for mapping + options:
                            // the choice must be durable before RESULT_OK,
                            // even if the process dies right after deciding.
                            config.setConfig(
                                appWidgetId,
                                sid,
                                if (isAnim) {
                                    WidgetOptions()
                                } else {
                                    WidgetOptions(
                                        bgHex = bgOptions[bgIdx].second,
                                        paddingDp = padOptions[padIdx].second,
                                        cornerDp = cornerOptions[cornerIdx].second,
                                        textScale = scaleOptions[scaleIdx].second,
                                    )
                                },
                            )
                            val result = Intent().putExtra(
                                AppWidgetManager.EXTRA_APPWIDGET_ID,
                                appWidgetId,
                            )
                            setResult(Activity.RESULT_OK, result)
                            lifecycleScope.launch {
                                try {
                                    refreshWidget(appWidgetId)
                                } catch (e: Exception) {
                                    // The mapping is saved; the periodic
                                    // update will still pick it up.
                                }
                                if (isAnim && needsNotificationPermission()) {
                                    pendingWasConfigured = wasConfigured
                                    notificationPermission.launch(Manifest.permission.POST_NOTIFICATIONS)
                                } else {
                                    leave(wasConfigured)
                                }
                            }
                        },
                        modifier = Modifier.fillMaxWidth().padding(vertical = 12.dp),
                    ) {
                        Text("この内容で決定")
                    }
                }
            }
        }
    }
}
