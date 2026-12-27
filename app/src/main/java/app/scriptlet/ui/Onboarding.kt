package app.scriptlet.ui

import android.os.Build
import android.view.HapticFeedbackConstants
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.selection.selectable
import androidx.compose.ui.semantics.Role
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.wrapContentHeight
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.LaunchedEffect
import app.scriptlet.previewHero
import app.scriptlet.engine.WidgetNode
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import app.scriptlet.engine.SampleScripts
import app.scriptlet.engine.scriptFields

/**
 * What the last onboarding page offers. A build key means "place this
 * sample"; null means the person was not sure, so the only step is to
 * browse the samples.
 */
internal data class OnboardingOffer(
    val sampleKey: String?,
    val headline: String,
    val body: String,
    val primary: String,
    val secondary: String?,
)

internal fun onboardingOffer(buildKey: String?): OnboardingOffer {
    if (buildKey == null) {
        return OnboardingOffer(
            sampleKey = null,
            headline = "見本から選べます",
            body = "天気も時計も予定も、気に入ったものをホーム画面に置けます。",
            primary = "見本を見る",
            secondary = null,
        )
    }
    val idx = SampleScripts.keys.indexOf(buildKey)
    val editable = idx >= 0 && scriptFields(SampleScripts.all[idx].second).isNotEmpty()
    return OnboardingOffer(
        sampleKey = buildKey,
        headline = if (editable) "あなた用に変えましょう" else "ホーム画面に飾りましょう",
        body = if (editable) "入力するだけです。" else "毎日ひらくたび、目に入ります。",
        primary = if (editable) "自分用にする" else "ホーム画面に置く",
        secondary = "ほかの見本を見る",
    )
}

/** True when this saved flag means the person already finished or skipped. */
internal fun isOnboardingComplete(savedVersion: Int): Boolean = savedVersion >= 3

private data class Worry(val label: String, val buildKey: String?)

private val worries = listOf(
    Worry("今日の天気", "showcase-weather"),
    Worry("ゴミの日", "trash-day"),
    Worry("支払いや更新の期限", "deadline-radar"),
    Worry("誕生日や記念日", "birthday"),
    Worry("絵を飾りたい", "daily-art"),
    Worry("まだわからない", null),
)

private enum class Step { Welcome, Wish, Offer }

@Composable
private fun rememberHaptics(): (Int) -> Unit {
    val view = LocalView.current
    return remember(view) {
        { tier: Int ->
            runCatching {
                when (tier) {
                    1 -> view.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP)
                    else -> if (Build.VERSION.SDK_INT >= 30) {
                        view.performHapticFeedback(HapticFeedbackConstants.CONFIRM)
                    } else {
                        view.performHapticFeedback(HapticFeedbackConstants.LONG_PRESS)
                    }
                }
            }
        }
    }
}

/**
 * First launch is three short steps: what this is, what you want, and
 * putting that sample on the home screen. Writing is never required here.
 *
 * [startOnOfferFor] is for screenshots of the last step. Null stays on welcome.
 */
@Composable
fun OnboardingScreen(
    onPlace: (name: String, code: String, desc: String) -> Unit,
    onSkip: () -> Unit,
    startOnOfferFor: String? = null,
    startOnWishes: Boolean = false,
    initialPreviews: Map<String, WidgetNode>? = null,
) {
    val haptics = rememberHaptics()
    var step by remember {
        mutableStateOf(if (startOnOfferFor != null) Step.Offer else if (startOnWishes) Step.Wish else Step.Welcome)
    }
    var worry by remember {
        mutableStateOf(
            startOnOfferFor?.let { key -> worries.firstOrNull { it.buildKey == key } },
        )
    }

    val context = LocalContext.current
    var previews by remember { mutableStateOf(initialPreviews.orEmpty()) }
    LaunchedEffect(context) {
        if (initialPreviews == null) previews = FeedPreviews.load(context)
    }

    BackHandler(enabled = step != Step.Welcome) {
        step = if (step == Step.Offer) Step.Wish else Step.Welcome
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .statusBarsPadding()
            .navigationBarsPadding()
            .padding(20.dp),
    ) {
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
            TextButton(onClick = onSkip) { Text("スキップ") }
        }
        Box(modifier = Modifier.fillMaxWidth().weight(1f)) {
            when (step) {
                Step.Welcome -> WelcomeStep(previews)
                Step.Wish -> WishStep { chosen ->
                    worry = chosen
                    haptics(2)
                    step = Step.Offer
                }
                Step.Offer -> OfferStep(worry, previews)
            }
        }
        Row(
            modifier = Modifier.fillMaxWidth().padding(vertical = 10.dp),
            horizontalArrangement = Arrangement.Center,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            val current = when (step) {
                Step.Welcome -> 0
                Step.Wish -> 1
                Step.Offer -> 2
            }
            repeat(3) { i ->
                Box(
                    modifier = Modifier
                        .padding(horizontal = 3.dp)
                        .size(if (i == current) 10.dp else 7.dp)
                        .clip(CircleShape)
                        .background(if (i == current) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant),
                )
            }
        }
        val offer = onboardingOffer(worry?.buildKey)
        when (step) {
            Step.Welcome -> {
                Button(
                    onClick = {
                        haptics(1)
                        step = Step.Wish
                    },
                    modifier = Modifier.fillMaxWidth(),
                ) { Text("つぎへ") }
            }
            Step.Wish -> {
                // Choosing a card is the way forward. No second button.
            }
            Step.Offer -> {
                Button(
                    onClick = {
                        haptics(2)
                        val key = offer.sampleKey
                        val idx = if (key != null) SampleScripts.keys.indexOf(key) else -1
                        if (idx >= 0) {
                            val (name, code) = SampleScripts.all[idx]
                            onPlace(name, code, SampleScripts.descs.getOrElse(idx) { "" })
                        } else {
                            onSkip()
                        }
                    },
                    modifier = Modifier.fillMaxWidth(),
                ) { Text(offer.primary) }
                if (offer.secondary != null) {
                    Spacer(Modifier.height(8.dp))
                    OutlinedButton(onClick = onSkip, modifier = Modifier.fillMaxWidth()) {
                        Text(offer.secondary)
                    }
                }
            }
        }
    }
}

@Composable
private fun WelcomeStep(previews: Map<String, WidgetNode>) {
    Column(
        modifier = Modifier.fillMaxSize(),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Spacer(Modifier.height(12.dp))
        Box(modifier = Modifier.fillMaxWidth().weight(1f), contentAlignment = Alignment.Center) {
            HomeMock(previews)
        }
        Spacer(Modifier.height(16.dp))
        Text(
            "必要なことを、ホーム画面に",
            style = MaterialTheme.typography.headlineSmall,
            fontWeight = FontWeight.Bold,
            textAlign = TextAlign.Center,
        )
        Spacer(Modifier.height(8.dp))
        Text(
            "見本を選んで、自分用に変えるだけ。",
            style = MaterialTheme.typography.bodyLarge,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center,
        )
        Spacer(Modifier.height(16.dp))
    }
}

@Composable
private fun WishStep(onChoose: (Worry) -> Unit) {
    var selected by remember { mutableStateOf<Worry?>(null) }
    Column(
        modifier = Modifier.fillMaxSize().verticalScroll(rememberScrollState()),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Spacer(Modifier.height(24.dp))
        Text(
            "ホーム画面で見たいのは？",
            style = MaterialTheme.typography.headlineSmall,
            fontWeight = FontWeight.Bold,
            textAlign = TextAlign.Center,
        )
        Spacer(Modifier.height(20.dp))
        worries.forEach { w ->
            val isSelected = selected == w
            Card(
                modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp)
                    .selectable(isSelected, enabled = selected == null, role = Role.RadioButton) {
                        selected = w
                        onChoose(w)
                    },
                shape = RoundedCornerShape(Tokens.CardRadius),
                border = if (isSelected) androidx.compose.foundation.BorderStroke(2.dp, MaterialTheme.colorScheme.primary) else null,
                colors = if (isSelected) {
                    CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.primaryContainer)
                } else {
                    CardDefaults.cardColors()
                },
            ) {
                Text(
                    (if (isSelected) "✓ " else "") + w.label,
                    style = MaterialTheme.typography.titleMedium,
                    modifier = Modifier.padding(16.dp),
                )
            }
        }
    }
}

@Composable
private fun OfferStep(worry: Worry?, previews: Map<String, WidgetNode>) {
    val offer = onboardingOffer(worry?.buildKey)
    Column(
        modifier = Modifier.fillMaxSize(),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Spacer(Modifier.height(12.dp))
        Box(modifier = Modifier.fillMaxWidth().weight(1f), contentAlignment = Alignment.Center) {
            val tree = previews[offer.sampleKey]
            if (tree != null) {
                Card(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(Tokens.CardRadius),
                ) {
                    WidgetPreview(
                        previewHero(tree),
                        Modifier.fillMaxWidth().padding(Tokens.SmallSpacing).clip(RoundedCornerShape(16.dp)),
                    )
                }
            } else {
                HomeMock(previews)
            }
        }
        Text(
            offer.headline,
            style = MaterialTheme.typography.headlineSmall,
            fontWeight = FontWeight.Bold,
            textAlign = TextAlign.Center,
        )
        Spacer(Modifier.height(8.dp))
        Text(
            offer.body,
            style = MaterialTheme.typography.bodyLarge,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center,
        )
        Spacer(Modifier.height(16.dp))
    }
}

/** The keys on the first page's home screen: what opens is what the samples really look like. */
private val welcomeKeys = listOf("showcase-weather", "trash-day", "birthday")

/** A phone-shaped home screen holding the real samples, drawn smaller. */
@Composable
private fun HomeMock(previews: Map<String, WidgetNode>) {
    val density = LocalDensity.current
    Column(
        modifier = Modifier
            .width(270.dp)
            .heightIn(max = 430.dp)
            .clip(RoundedCornerShape(28.dp))
            .background(Tokens.SlateFrame)
            .border(3.dp, MaterialTheme.colorScheme.outline, RoundedCornerShape(28.dp))
            .padding(12.dp)
            .clipToBounds(),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        for (key in welcomeKeys) {
            val tree = previews[key] ?: continue
            Box(
                Modifier.fillMaxWidth().heightIn(max = 170.dp).clip(RoundedCornerShape(16.dp)),
                contentAlignment = Alignment.TopCenter,
            ) {
                CompositionLocalProvider(
                    LocalDensity provides Density(density.density * 0.72f, 1f),
                ) {
                    WidgetPreview(
                        tree,
                        Modifier.wrapContentHeight(Alignment.Top, unbounded = true).fillMaxWidth(),
                    )
                }
            }
        }
    }
}
