package app.scriptlet.ui

import android.os.Build
import android.provider.Settings
import android.view.HapticFeedbackConstants
import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.scriptlet.engine.SampleScripts

// Brand colours come from the shared tokens (docs/ART_DIRECTION.md).
private val BrandPink = Tokens.Pink
private val BrandOrange = Tokens.Orange
private val BrandPurple = Tokens.Purple
private val BrandSky = Tokens.Sky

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
    val name = if (idx >= 0) SampleScripts.all[idx].first else "見本"
    return OnboardingOffer(
        sampleKey = buildKey,
        headline = "これを、ホーム画面に置こう",
        body = "「$name」を置きます。中身はあとから変えられます。",
        primary = "ホーム画面に置く",
        secondary = "ほかの見本を見る",
    )
}

/** True when this saved flag means the person already finished or skipped. */
internal fun isOnboardingComplete(savedVersion: Int): Boolean = savedVersion >= 3

private data class Worry(
    val label: String,
    val mirror: String,
    val buildKey: String?,
)

private val worries = listOf(
    Worry(
        label = "天気や予定を、パッと見たい",
        mirror = "天気や予定を、パッと見たい",
        buildKey = "showcase-weather",
    ),
    Worry(
        label = "好きな見た目に、飾りたい",
        mirror = "好きな見た目に、飾りたい",
        buildKey = "showcase-countdown",
    ),
    Worry(
        label = "まだわからない",
        mirror = "",
        buildKey = null,
    ),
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

@Composable
private fun rememberReducedMotion(): Boolean {
    val context = LocalContext.current
    return remember {
        runCatching {
            Settings.Global.getFloat(
                context.contentResolver,
                Settings.Global.ANIMATOR_DURATION_SCALE,
                1f,
            ) == 0f
        }.getOrDefault(false)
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
) {
    val haptics = rememberHaptics()
    val reducedMotion = rememberReducedMotion()
    var step by remember {
        mutableStateOf(if (startOnOfferFor != null) Step.Offer else Step.Welcome)
    }
    var worry by remember {
        mutableStateOf(
            startOnOfferFor?.let { key -> worries.firstOrNull { it.buildKey == key } },
        )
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
                Step.Welcome -> WelcomeStep(reducedMotion)
                Step.Wish -> WishStep { chosen ->
                    worry = chosen
                    haptics(2)
                    step = Step.Offer
                }
                Step.Offer -> OfferStep(worry)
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
                        .background(if (i == current) BrandPink else MaterialTheme.colorScheme.outlineVariant),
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
private fun WelcomeStep(reducedMotion: Boolean) {
    Column(
        modifier = Modifier.fillMaxSize(),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Spacer(Modifier.height(12.dp))
        Box(modifier = Modifier.fillMaxWidth().weight(1f), contentAlignment = Alignment.Center) {
            HomeMock(reducedMotion)
        }
        Text(
            "ホーム画面に、好きなカードを置ける",
            style = MaterialTheme.typography.headlineSmall,
            fontWeight = FontWeight.Bold,
            textAlign = TextAlign.Center,
        )
        Spacer(Modifier.height(8.dp))
        Text(
            "見本を選んで置くだけ。プログラムは書かなくて大丈夫です。",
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
        modifier = Modifier.fillMaxSize(),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Spacer(Modifier.height(24.dp))
        Text(
            "どんなホーム画面にしたい？",
            style = MaterialTheme.typography.headlineSmall,
            fontWeight = FontWeight.Bold,
            textAlign = TextAlign.Center,
        )
        Spacer(Modifier.height(6.dp))
        Text(
            "いちばん近いものを、1つ選んでください。",
            style = MaterialTheme.typography.bodyLarge,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center,
        )
        Spacer(Modifier.height(20.dp))
        worries.forEach { w ->
            val isSelected = selected == w
            Card(
                modifier = Modifier.fillMaxWidth().padding(vertical = 5.dp)
                    .clickable(enabled = selected == null) {
                        selected = w
                        onChoose(w)
                    },
                border = if (isSelected) androidx.compose.foundation.BorderStroke(2.dp, BrandPink) else null,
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
private fun OfferStep(worry: Worry?) {
    val offer = onboardingOffer(worry?.buildKey)
    val idx = offer.sampleKey?.let { SampleScripts.keys.indexOf(it) } ?: -1
    val sampleName = if (idx >= 0) SampleScripts.all[idx].first else null
    Column(
        modifier = Modifier.fillMaxSize(),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Spacer(Modifier.height(12.dp))
        Box(modifier = Modifier.fillMaxWidth().weight(1f), contentAlignment = Alignment.Center) {
            SampleOfferCard(sampleName)
        }
        if (!worry?.mirror.isNullOrEmpty()) {
            Text(
                "「${worry.mirror}」",
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.primary,
                textAlign = TextAlign.Center,
            )
            Spacer(Modifier.height(6.dp))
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

@Composable
private fun SampleOfferCard(sampleName: String?) {
    val emoji = if (sampleName != null) sampleName.substringBefore(' ') else "🌤"
    val title = if (sampleName != null) sampleName.substringAfter(' ', sampleName) else "見本"
    Card(
        modifier = Modifier.width(280.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.primaryContainer),
    ) {
        Column(
            modifier = Modifier.padding(22.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Text(emoji, fontSize = 52.sp)
            Spacer(Modifier.height(10.dp))
            Text(
                title,
                style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.Bold,
                textAlign = TextAlign.Center,
            )
            Spacer(Modifier.height(4.dp))
            Text(
                "ホーム画面に置くカード",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center,
            )
        }
    }
}

@Composable
private fun MiniWidgetCard(title: String, body: String, accent: Color, modifier: Modifier = Modifier) {
    Card(
        modifier = modifier,
        colors = CardDefaults.cardColors(containerColor = Tokens.SlateDark),
    ) {
        Column(modifier = Modifier.padding(10.dp)) {
            Box(modifier = Modifier.size(10.dp).clip(CircleShape).background(accent))
            Spacer(Modifier.height(6.dp))
            Text(title, color = Color.White, style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.Bold)
            Text(body, color = Tokens.MockTextSub, style = MaterialTheme.typography.labelSmall)
        }
    }
}

@Composable
private fun PulseAlpha(reducedMotion: Boolean, content: @Composable (Float) -> Unit) {
    if (reducedMotion) {
        content(1f)
        return
    }
    val transition = rememberInfiniteTransition(label = "pulse")
    val a by transition.animateFloat(
        initialValue = 0.45f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(tween(1150), RepeatMode.Reverse),
        label = "pulseAlpha",
    )
    content(a)
}

/** A phone-shaped home screen with one empty slot, so the first page shows where the card goes. */
@Composable
private fun HomeMock(reducedMotion: Boolean) {
    Box(
        modifier = Modifier
            .width(230.dp)
            .height(300.dp)
            .clip(RoundedCornerShape(28.dp))
            .background(Tokens.SlateFrame)
            .border(3.dp, MaterialTheme.colorScheme.outline, RoundedCornerShape(28.dp))
            .padding(14.dp),
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            MiniWidgetCard("9:41", "おはようございます", BrandPink, Modifier.fillMaxWidth())
            PulseAlpha(reducedMotion) { a ->
                Box(
                    modifier = Modifier.fillMaxWidth().height(64.dp).clip(RoundedCornerShape(16.dp))
                        .border(2.dp, BrandOrange.copy(alpha = a), RoundedCornerShape(16.dp)),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        "＋ ここに置ける",
                        color = BrandOrange.copy(alpha = a),
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.Bold,
                    )
                }
            }
        }
    }
}
