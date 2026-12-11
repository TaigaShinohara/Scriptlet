package app.scriptlet.ui

import android.annotation.SuppressLint
import android.content.Intent
import android.view.ViewGroup
import android.webkit.WebResourceRequest
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import java.net.URLEncoder

/**
 * The form that receives reports about AI output. Google Play asks apps that
 * generate content with AI to let people report it without leaving the app,
 * so the form is shown inside a dialog. It collects the text and an optional
 * note, and no sign-in or email address.
 */
internal object AiReport {
    const val FORM_URL =
        "https://docs.google.com/forms/d/e/1FAIpQLSfb-vBvcYcVwbYHsV8kSSqLWSi6coOO69e6t9_e5Q6TCTexwA/viewform"
    private const val TEXT_ENTRY = "entry.1708356136"

    /** Keeps the address short enough for the form to accept it. */
    const val MAX_PREFILL_CHARS = 1_000

    /** The form's address with the generated text already filled in. */
    fun formUrl(generated: String): String {
        val text = generated.trim().take(MAX_PREFILL_CHARS)
        val base = "$FORM_URL?usp=pp_url&embedded=true"
        return if (text.isEmpty()) base else "$base&$TEXT_ENTRY=" + URLEncoder.encode(text, "UTF-8")
    }

    /** The form's own pages stay in the dialog. Any other link is not followed there. */
    fun staysInDialog(url: String): Boolean = url.startsWith(FORM_URL.removeSuffix("viewform"))

    fun usesAi(code: String): Boolean = Regex("""\bAI\s*\.\s*generate\s*\(""").containsMatchIn(code)
}

/** Full-screen dialog holding the report form. */
@SuppressLint("SetJavaScriptEnabled") // Google Forms does not submit without it; only the form's pages load here.
@Composable
internal fun AiReportDialog(generated: String, onDismiss: () -> Unit) {
    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false)) {
        Surface(modifier = Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
            Column(modifier = Modifier.fillMaxSize().systemBarsPadding().imePadding()) {
                Row(
                    modifier = Modifier.fillMaxWidth().padding(start = Tokens.ScreenPadding, end = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text("AIの文章を報告", style = MaterialTheme.typography.titleMedium)
                    Spacer(Modifier.weight(1f))
                    TextButton(onClick = onDismiss) { Text("閉じる") }
                }
                AndroidView(
                    // A WebView paints outside its slot and would cover the close button.
                    modifier = Modifier.fillMaxWidth().weight(1f).clipToBounds(),
                    factory = { context ->
                        WebView(context).apply {
                            layoutParams = ViewGroup.LayoutParams(
                                ViewGroup.LayoutParams.MATCH_PARENT,
                                ViewGroup.LayoutParams.MATCH_PARENT,
                            )
                            settings.javaScriptEnabled = true
                            settings.allowFileAccess = false
                            settings.allowContentAccess = false
                            webViewClient = object : WebViewClient() {
                                override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean {
                                    if (AiReport.staysInDialog(request.url.toString())) return false
                                    if (request.isForMainFrame && request.hasGesture()) {
                                        runCatching { context.startActivity(Intent(Intent.ACTION_VIEW, request.url)) }
                                    }
                                    return true
                                }
                            }
                            loadUrl(AiReport.formUrl(generated))
                        }
                    },
                    onRelease = { it.destroy() },
                )
            }
        }
    }
}
