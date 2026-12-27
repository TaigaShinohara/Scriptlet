package app.scriptlet.ui

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.TextButton
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import app.scriptlet.EmojiTile
import app.scriptlet.PlaceRequest
import app.scriptlet.data.DeletedScript
import app.scriptlet.data.ScriptStore
import app.scriptlet.engine.SampleScripts
import app.scriptlet.engine.WidgetNode
import app.scriptlet.engine.scriptFields
import app.scriptlet.pinResultMessage
import app.scriptlet.rememberWidgetPinner
import app.scriptlet.splitLeadingEmoji
import kotlinx.coroutines.launch
import android.content.Context

/**
 * The discovery feed: every bundled preset as a big card — featured
 * first, then the newest additions, then the rest. Browsing is the
 * point.
 *
 * The cards never run scripts (user direction 2026-11-27: running
 * every preset for real — fetches included — made the feed heavy).
 * v0.29.1 first shipped a skeleton placeholder, but the user found it
 * told him nothing about what a widget shows (2026-11-28), so since
 * v0.29.2 the preview zone renders a bundled SAMPLE tree per preset
 * (see [FeedPreviews]): the real layout with sample data, labelled
 * サンプル表示. Real execution happens only in the editor's preview,
 * exactly as before. Nothing in the feed runs a script, so opening
 * and scrolling the feed costs no engine runs and no network.
 *
 * A preset with `@edit` values opens its form first (自分用にして置く,
 * v0.32.0); the others go straight to the home screen. Looking at a
 * preset never saves anything: only placing or 保存 does.
 *
 * Since v0.24.0 the feed is the app's home; since v0.25.0 my set opens
 * from the feed's floating 「📚 マイセット」 button (no bottom tab
 * bar). Cards can be bookmarked with 🔖; bookmarks persist in
 * SharedPreferences and the chip at the top filters the feed down to
 * them. The scroll state is hoisted to the app level so tab switches
 * keep the position.
 */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
internal fun FeedScreen(
    store: ScriptStore,
    listState: androidx.compose.foundation.lazy.LazyListState,
    onOpenSample: (name: String, code: String, desc: String) -> Unit,
    onAiMaker: () -> Unit = {},
    onOpenMySet: () -> Unit = {},
    onHelp: () -> Unit = {},
    pendingPlace: PlaceRequest? = null,
    onPendingPlaceHandled: () -> Unit = {},
    undoDelete: DeletedScript? = null,
    onUndoHandled: () -> Unit = {},
    initialPreviews: Map<String, WidgetNode>? = null,
    initialQuery: String? = null,
) {
    val scripts by store.scripts.collectAsState()
    val context = LocalContext.current
    val bookmarkPrefs = remember {
        context.getSharedPreferences("feed_bookmarks", Context.MODE_PRIVATE)
    }
    var bookmarks by remember {
        mutableStateOf(bookmarkPrefs.getStringSet("keys", emptySet())?.toSet() ?: emptySet())
    }
    // Bundled sample trees for the preview zones (v0.29.2), loaded once
    // off the main thread; cards fall back to the skeleton until ready.
    var previews by remember(initialPreviews) { mutableStateOf(initialPreviews) }
    androidx.compose.runtime.LaunchedEffect(initialPreviews) {
        if (initialPreviews == null) previews = FeedPreviews.load(context)
    }
    // Feed filter: "all", "bm" (bookmarks) or a genre tag (v0.26.0).
    var filter by rememberSaveable { mutableStateOf("all") }
    // Null while the search field is closed.
    var query by rememberSaveable { mutableStateOf(initialQuery) }
    androidx.activity.compose.BackHandler(enabled = query != null) { query = null }
    // Action feedback (v0.28.0): every tap answers. 「入れる」 confirms
    // here instead of silently changing state.
    val snackbarHostState = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()
    var pinRequest by remember { mutableStateOf<PlaceRequest?>(null) }
    val pinWidget = rememberWidgetPinner { ok ->
        scope.launch {
            snackbarHostState.showSnackbar(
                message = pinResultMessage(ok),
                duration = if (ok) SnackbarDuration.Short else SnackbarDuration.Long,
            )
        }
    }
    androidx.compose.runtime.LaunchedEffect(pendingPlace) {
        if (pendingPlace != null) {
            pinRequest = pendingPlace
            onPendingPlaceHandled()
        }
    }
    androidx.compose.runtime.LaunchedEffect(undoDelete) {
        val pending = undoDelete ?: return@LaunchedEffect
        val r = snackbarHostState.showSnackbar(
            message = "『" + pending.item.name + "』を削除しました",
            actionLabel = "元に戻す",
            duration = SnackbarDuration.Long,
        )
        if (r == SnackbarResult.ActionPerformed) store.restore(pending)
        onUndoHandled()
    }
    fun toggleBookmark(key: String) {
        bookmarks = if (key in bookmarks) bookmarks - key else bookmarks + key
        bookmarkPrefs.edit().putStringSet("keys", bookmarks).apply()
    }
    val order = remember {
        SampleScripts.all.indices.sortedBy { idx ->
            when (SampleScripts.keys[idx]) {
                in SampleScripts.featuredKeys -> 0
                in SampleScripts.freshKeys -> 1
                else -> 2
            }
        }
    }

    val pendingPin = pinRequest
    if (pendingPin != null) {
        app.scriptlet.PinKindDialog(
            scriptName = pendingPin.name,
            code = pendingPin.code,
            onDismiss = { pinRequest = null },
            onConfirm = { kind ->
                pinRequest = null
                val existing = scripts.firstOrNull { it.code == pendingPin.code }
                val id = existing?.id ?: store.create(pendingPin.name, pendingPin.code, pendingPin.desc).id
                pinWidget(id, kind)
            },
        )
    }

    Scaffold(
        snackbarHost = { SnackbarHost(snackbarHostState) },
        topBar = {
            TopAppBar(
                title = { Text("見本") },
                actions = {
                    TextButton(onClick = { query = if (query == null) "" else null }) {
                        Text(if (query == null) "さがす" else "閉じる", fontWeight = FontWeight.Bold)
                    }
                    TextButton(onClick = onOpenMySet) {
                        Text("わたしの", fontWeight = FontWeight.Bold)
                    }
                    ToolbarAction("？", "使い方", onHelp)
                },
            )
        },
    ) { padding ->
        LazyColumn(
            state = listState,
            modifier = Modifier.fillMaxSize().padding(padding),
            contentPadding = PaddingValues(
                start = Tokens.ScreenPadding,
                end = Tokens.ScreenPadding,
                top = Tokens.ScreenPadding,
                bottom = Tokens.ScreenPadding,
            ),
            verticalArrangement = Arrangement.spacedBy(Tokens.ItemSpacing),
        ) {
            item {
                val typed = query
                if (typed != null) {
                    val focus = remember { androidx.compose.ui.focus.FocusRequester() }
                    androidx.compose.material3.OutlinedTextField(
                        value = typed,
                        onValueChange = { query = it },
                        label = { Text("ほしいもの（例: ゴミ、天気）") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth().focusRequester(focus),
                    )
                    androidx.compose.runtime.LaunchedEffect(Unit) { runCatching { focus.requestFocus() } }
                } else {
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        ChoiceChip("すべて", filter == "all") { filter = "all" }
                        ChoiceChip("お気に入り ${bookmarks.size}", filter == "bm") { filter = "bm" }
                        for (tag in SampleScripts.tagOrder) {
                            val count = SampleScripts.tags.values.count { tag in it }
                            ChoiceChip("$tag $count", filter == tag) { filter = tag }
                        }
                    }
                }
            }
            val typed = query
            val visible = if (typed != null) order.filter { SampleScripts.matches(it, typed) } else when (filter) {
                "bm" -> order.filter { SampleScripts.keys[it] in bookmarks }
                "all" -> order
                else -> order.filter { SampleScripts.tags[SampleScripts.keys[it]]?.contains(filter) == true }
            }
            if (visible.isEmpty()) {
                item {
                    Text(
                        when {
                            typed != null -> "ぴったりの見本はありません。"
                            filter == "bm" -> "見本の「お気に入り」を押すと、ここに並びます。"
                            else -> "このジャンルの見本はありません。"
                        },
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
            items(visible, key = { SampleScripts.keys[it] }) { index ->
                val key = SampleScripts.keys[index]
                val (name, code) = SampleScripts.all[index]
                val desc = SampleScripts.descs.getOrElse(index) { "" }
                val editable = remember(key) { scriptFields(code).isNotEmpty() }
              Box(
                modifier = Modifier.animateItem(
                    fadeInSpec = null,
                    placementSpec = tween(Motion.MEDIUM2, easing = Motion.Standard),
                    fadeOutSpec = tween(Motion.SHORT4, easing = Motion.StandardAccelerate),
                ),
              ) {
                FeedCard(
                    name = name,
                    desc = desc,
                    seed = key,
                    previewTree = previews?.get(key),
                    bookmarked = key in bookmarks,
                    tags = SampleScripts.tags[key] ?: emptyList(),
                    onToggleBookmark = { toggleBookmark(key) },
                    editable = editable,
                    onOpen = { onOpenSample(name, code, desc) },
                    onPlace = { pinRequest = PlaceRequest(name, code, desc) },
                )
              }
            }
            if (typed != null || filter == "all") {
                item {
                    Column(modifier = Modifier.fillMaxWidth().padding(vertical = Tokens.SmallSpacing)) {
                        Text("ほしいものがないときは", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                        Spacer(Modifier.height(Tokens.SmallSpacing))
                        androidx.compose.material3.OutlinedButton(onClick = onAiMaker, modifier = Modifier.fillMaxWidth()) {
                            Text("AIに作ってもらう")
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun FeedCard(
    name: String,
    desc: String,
    seed: String,
    previewTree: WidgetNode?,
    bookmarked: Boolean,
    tags: List<String> = emptyList(),
    editable: Boolean = false,
    onToggleBookmark: () -> Unit,
    onOpen: () -> Unit,
    onPlace: () -> Unit,
) {
    val (_, restName) = splitLeadingEmoji(name)
    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(Tokens.CardRadius),
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surface,
        ),
        elevation = CardDefaults.cardElevation(defaultElevation = 1.dp),
    ) {
        // Preview zone: the bundled sample tree (v0.29.2) — the real
        // layout with sample data, top-aligned so a tall widget crops
        // at the bottom like an image in a feed. Until the samples are
        // loaded (or for a preset without one), the skeleton dummy
        // from v0.29.1 stands in.
        Box(
            modifier = Modifier.fillMaxWidth().height(232.dp)
                .clip(RoundedCornerShape(topStart = Tokens.CardRadius, topEnd = Tokens.CardRadius))
                .background(MaterialTheme.colorScheme.surfaceVariant)
                .padding(12.dp),
            contentAlignment = Alignment.TopCenter,
        ) {
            if (previewTree != null) {
                WidgetPreview(previewTree, Modifier.clip(RoundedCornerShape(16.dp)))
                Box(
                    modifier = Modifier.align(Alignment.BottomEnd)
                        .clip(RoundedCornerShape(6.dp))
                        .background(MaterialTheme.colorScheme.surface.copy(alpha = 0.88f))
                        .padding(horizontal = 7.dp, vertical = 2.dp),
                ) {
                    Text(
                        "イメージ",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            } else {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Spacer(Modifier.height(30.dp))
                    EmojiTile(name = name, seed = seed, size = 64.dp, emojiSize = 32)
                    Spacer(Modifier.height(16.dp))
                    DummyBar(width = 190.dp)
                    Spacer(Modifier.height(9.dp))
                    DummyBar(width = 140.dp)
                    Spacer(Modifier.height(9.dp))
                    DummyBar(width = 165.dp)
                }
            }
        }
        Column(modifier = Modifier.padding(Tokens.CardPadding)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                EmojiTile(name = name, seed = seed, size = 40.dp, emojiSize = 20)
                Spacer(Modifier.size(Tokens.ItemSpacing))
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        restName,
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                    )
                    if (desc.isNotEmpty()) {
                        Text(
                            desc,
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    if (tags.isNotEmpty()) {
                        Text(
                            tags.joinToString(" "),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.tertiary,
                        )
                    }
                }
            }
            Spacer(Modifier.height(Tokens.ItemSpacing))
            Button(onClick = if (editable) onOpen else onPlace, modifier = Modifier.fillMaxWidth()) {
                Text(if (editable) "自分用にして置く" else "ホーム画面に置く", fontWeight = FontWeight.Bold)
            }
            val secondary = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.onSurfaceVariant)
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (editable) {
                    TextButton(colors = secondary, onClick = onPlace, modifier = Modifier.weight(1f)) {
                        Text("このまま置く")
                    }
                } else {
                    TextButton(colors = secondary, onClick = onOpen, modifier = Modifier.weight(1f)) {
                        Text("中身を見る")
                    }
                }
                Spacer(Modifier.size(8.dp))
                TextButton(colors = secondary, onClick = onToggleBookmark, modifier = Modifier.weight(1f)) {
                    Text(
                        if (bookmarked) "✓ お気に入り" else "お気に入り",
                        fontWeight = if (bookmarked) FontWeight.Bold else FontWeight.Normal,
                    )
                }
            }
        }
    }
}

/** One skeleton line of the feed's dummy preview. */
@Composable
private fun DummyBar(width: androidx.compose.ui.unit.Dp) {
    Box(
        modifier = Modifier.width(width).height(12.dp)
            .clip(RoundedCornerShape(6.dp))
            .background(MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.18f)),
    )
}
