package app.scriptlet.ui

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp

/** What an outside AI needs to know to write for this app. Must stay in step with Prelude.kt and ScriptFields.kt. */
private const val AI_RULES = """あなたは「Scriptlet」というAndroidアプリ用のJavaScriptを書くアシスタントです。Scriptletは、JavaScriptを書くとホーム画面ウィジェットになるアプリです。以下のルールとAPIだけを使って、動くコードを1つだけ、コードブロックで出力してください。

【ルール】
- 最初に const widget = new ListWidget(); と書き、最後に Script.setWidget(widget); で終わる
- fetch を使うときは await fetch(...) と書く（トップレベルで await が使えます）
- 使えるのは下記のAPIだけ。それ以外の関数やライブラリは使わない
- 通信の失敗は、throw new Error("○○を取得できませんでした。通信を確認してください。") のように日本語で投げる（アプリが前回の表示を残します）
- 大事なことを1つだけ大きく（28以上）、ほかは小さく短く。横4×縦2マスに収まる量にする
- ウィジェットの中に、使い方やコードの説明を書かない

【使う人があとから変えられる値】
地域・日付・名前・金額などは、コードの先頭で定数にして、すぐ上の行に決まった形のコメントを付ける。アプリがこれを読んで入力欄を出します。値は JSON と同じ書き方で、最後に ; を付ける。
// @edit place 地域
const PLACE = {"name":"東京","lat":35.6762,"lon":139.6503};
// @edit text 名前
const WHO = "名前";
種類は、place（地域）、text（文字）、number（0以上の整数）、count（1以上の整数）、day（毎月の日 1〜31）、date（日付 "2026-01-31"）、monthday（毎年の日 "04-29"）、lines（文字の一覧 ["a","b"]）、week（日曜からの7つの文字）、deadlines（[{"title":"名前","date":"2026-01-31","repeat":"monthly","amount":500}]。repeat は monthly / yearly / なし、amount は省略可）

【API】
- widget.addText("文字") → Text。設定: font = Font.systemFont(14) / Font.boldSystemFont(14)、textColor = new Color("#333333")、align = "left" / "center" / "right"
- widget.addStack() → Stack。stack.layoutHorizontally() / stack.layoutVertically() で並び方、stack.spacing = 8 で間隔。中にも addText など同じ部品が入れられる
- widget.addSpacer(12) 余白 / widget.addDivider() 区切り線
- widget.addProgress(0.6) 進み具合バー（0〜1）
- widget.addImage("https://…") 画像
- widget.addCanvas(幅, 高さ) → Canvas。c.background("#色")、c.rect(x, y, w, h, "#色")、c.circle(x, y, r, "#色")、c.line(x1, y1, x2, y2, "#色", 太さ)、c.text(x, y, "文字", サイズ, "#色")、c.ring(x, y, r, 太さ, 開始角, 描く角度, "#色")（角度は度数）
- ヘルパー: PieChart(canvas, x, y, r, [[値, "#色"], ...])（値と色のペアの配列） / BarChart(canvas, x, y, w, h, [値...], 最大値, "#色")
- widget.backgroundColor = new Color("#ffffff") / widget.setPadding(12, 12, 12, 12)
- const res = await fetch("https://…"); const json = await res.json(); const text = await res.text(); 失敗は例外です。APIキーのいらない https の公開APIだけ使えます
- Storage.get("キー") / Storage.set("キー", "値") でスクリプトごとに保存できる（文字列のみ）
- const text = await AI.generate("プロンプト"); で端末AI（Gemini Nano）が文章を生成する。使えない端末では例外になるので、必ず try/catch で囲み、失敗したときは代わりの表示を出すこと
- Date、Math、JSON など通常の JavaScript が使える
"""

internal fun makeRequest(wish: String): String = AI_RULES + "\n【作りたいもの】\n" + wish.trim()

internal fun fixRequest(code: String, problem: String): String =
    AI_RULES + "\n【直してほしいこと】\n下のコードが、うまく表示されません。直したコード全体を出力してください。\n" +
        "起きたこと: " + problem.trim() + "\n\n```javascript\n" + code.trim() + "\n```"

/**
 * True for the request this app wrote. Sending it leaves it on the clipboard, so
 * it is what gets pasted when the AI's reply was not copied; its example is not a reply.
 */
internal fun isOwnRequest(text: String): Boolean = text.trimStart().startsWith(AI_RULES.lineSequence().first())

/**
 * The script inside an AI's reply, or null when there is none. People copy the
 * whole reply, so the talk around the code has to go.
 */
internal fun codeFromReply(reply: String): String? {
    if (isOwnRequest(reply)) return null
    val blocks = Regex("""```[^\n]*\n(.*?)```""", RegexOption.DOT_MATCHES_ALL)
        .findAll(reply).map { it.groupValues[1].trim() }.toList()
    blocks.filter { "ListWidget" in it }.maxByOrNull { it.length }?.let { return it }
    if ("ListWidget" !in reply) return null
    val lines = reply.lines()
    val opening = Regex("""^\s*(//|/\*|const |let |var |function |async |class |try\b).*""")
    val first = lines.indexOfFirst { opening.matches(it) }.coerceAtLeast(0)
    val last = lines.indexOfLast { "Script.setWidget(" in it }.takeIf { it >= first } ?: lines.lastIndex
    return lines.subList(first, last + 1).joinToString("\n").trim()
}

internal fun readClipboard(context: Context): String? =
    (context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager).primaryClip
        ?.takeIf { it.itemCount > 0 }?.getItemAt(0)?.coerceToText(context)?.toString()?.takeIf { it.isNotBlank() }

internal fun copyToClipboard(context: Context, text: String) {
    (context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager)
        .setPrimaryClip(ClipData.newPlainText("Scriptlet", text))
}

internal const val NO_REPLY_MESSAGE = "AIの返事が見つかりません。返事をコピーしてから、もう一度押してください。"

/** Hands [text] to an app the person picks. It is copied too, for AI apps that take no shared text. */
internal fun sendToAi(context: Context, text: String) {
    copyToClipboard(context, text)
    val send = Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, text)
    runCatching { context.startActivity(Intent.createChooser(send, "お願いするAIを選ぶ")) }
}

/** From an idea in plain words to a widget: ask an AI app, then bring its reply back. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun AiMakerScreen(onBack: () -> Unit, onMade: (name: String, code: String) -> Unit) {
    val context = LocalContext.current
    var wish by rememberSaveable { mutableStateOf("") }
    var asked by rememberSaveable { mutableStateOf(false) }
    var note by remember { mutableStateOf<String?>(null) }

    fun paste() {
        val code = readClipboard(context)?.let(::codeFromReply)
        if (code == null) {
            note = NO_REPLY_MESSAGE
        } else {
            onMade(wish.trim().lineSequence().first().take(20).ifBlank { "AIで作ったもの" }, code)
        }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("AIに作ってもらう") },
                navigationIcon = { TextButton(onClick = onBack) { Text("← 戻る") } },
            )
        },
    ) { padding ->
        Column(
            modifier = Modifier.fillMaxSize().padding(padding).imePadding()
                .verticalScroll(rememberScrollState()).padding(Tokens.ScreenPadding),
            verticalArrangement = Arrangement.spacedBy(Tokens.ItemSpacing),
        ) {
            Text("1. 作りたいものを書く", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
            OutlinedTextField(
                value = wish,
                onValueChange = { wish = it },
                placeholder = { Text("例: 子どもの習い事の曜日と、持ち物を出したい") },
                minLines = 3,
                shape = RoundedCornerShape(20.dp),
                modifier = Modifier.fillMaxWidth(),
            )
            val ask = {
                sendToAi(context, makeRequest(wish))
                asked = true
            }
            Text("2. AIアプリに送る", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
            Text(
                "ふだん使っているAIアプリを選んで、送ってください。",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            // One filled button at a time: the step that comes next.
            if (asked) {
                OutlinedButton(onClick = ask, enabled = wish.isNotBlank(), modifier = Modifier.fillMaxWidth()) { Text("もう一度送る") }
            } else {
                Button(onClick = ask, enabled = wish.isNotBlank(), modifier = Modifier.fillMaxWidth()) { Text("AIアプリに送る") }
            }
            Text("3. 返事をコピーして戻る", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
            Text(
                "返事を丸ごとコピーして大丈夫です。",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            if (asked) {
                Button(onClick = ::paste, modifier = Modifier.fillMaxWidth()) { Text("返事を貼って確かめる") }
            } else {
                OutlinedButton(onClick = ::paste, modifier = Modifier.fillMaxWidth()) { Text("返事を貼って確かめる") }
            }
            note?.let { Text(it, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.error) }
        }
    }
}
