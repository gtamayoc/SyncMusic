package com.giutaca123.syncmusic.ui

import android.annotation.SuppressLint
import android.net.Uri
import android.view.ViewGroup
import android.webkit.CookieManager
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.giutaca123.syncmusic.data.ytmusic.SapisidHashGenerator
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import java.util.concurrent.atomic.AtomicBoolean

data class CapturedYouTubeMusicAuth(
    val cookie: String,
    val authUser: String = "0",
    val pageId: String? = null,
    val clientVersion: String? = null
)

private const val YTM_LOGIN_URL =
    "https://accounts.google.com/ServiceLogin?ltmpl=music&service=youtube&continue=https%3A%2F%2Fmusic.youtube.com%2F"

private const val YTM_SESSION_PROBE_JS = """
(function() {
  try {
    var d = (window.ytcfg && window.ytcfg.data_) || {};
    var loggedIn = Boolean(d.LOGGED_IN);
    var sessionIndex = d.SESSION_INDEX != null ? String(d.SESSION_INDEX) : "0";
    var delegated = d.DELEGATED_SESSION_ID != null ? String(d.DELEGATED_SESSION_ID) : "";
    var clientVersion = d.INNERTUBE_CLIENT_VERSION != null ? String(d.INNERTUBE_CLIENT_VERSION) : "";
    return JSON.stringify({
      loggedIn: loggedIn,
      sessionIndex: sessionIndex,
      delegatedSessionId: delegated,
      clientVersion: clientVersion
    });
  } catch (e) {
    return "{}";
  }
})();
"""

private data class YtCfgSnapshot(
    val loggedIn: Boolean = false,
    val sessionIndex: String = "0",
    val delegatedSessionId: String? = null,
    val clientVersion: String? = null
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun YouTubeMusicLoginDialog(
    onAuthCaptured: (CapturedYouTubeMusicAuth) -> Unit,
    onDismiss: () -> Unit
) {
    val capturedOnce = remember { AtomicBoolean(false) }
    var webViewRef by remember { mutableStateOf<WebView?>(null) }
    var isSessionReady by remember { mutableStateOf(false) }
    var isConfirming by remember { mutableStateOf(false) }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        Surface(
            modifier = Modifier
                .fillMaxSize()
                .navigationBarsPadding()
        ) {
            Column(modifier = Modifier.fillMaxSize()) {
                TopAppBar(
                    title = { Text("YouTube Music") },
                    navigationIcon = {
                        IconButton(onClick = onDismiss) {
                            Icon(
                                imageVector = Icons.Default.Close,
                                contentDescription = "Cerrar"
                            )
                        }
                    },
                    actions = {
                        TextButton(
                            enabled = isSessionReady && !isConfirming,
                            onClick = {
                                val wv = webViewRef ?: return@TextButton
                                isConfirming = true
                                val cookieManager = CookieManager.getInstance()
                                cookieManager.flush()
                                val mergedCookies = readMergedYouTubeCookies(cookieManager)
                                wv.evaluateJavascript(YTM_SESSION_PROBE_JS) { raw ->
                                    val cfg = parseYtCfgSnapshot(raw)
                                    if (SapisidHashGenerator.hasAuthCookies(mergedCookies) &&
                                        capturedOnce.compareAndSet(false, true)
                                    ) {
                                        onAuthCaptured(
                                            CapturedYouTubeMusicAuth(
                                                cookie = mergedCookies,
                                                authUser = cfg.sessionIndex.ifBlank { "0" },
                                                pageId = cfg.delegatedSessionId?.takeIf { it.isNotBlank() },
                                                clientVersion = cfg.clientVersion?.takeIf { it.isNotBlank() }
                                            )
                                        )
                                    } else {
                                        isConfirming = false
                                    }
                                }
                            }
                        ) {
                            Text("Usar esta cuenta")
                        }
                    }
                )

                Surface(
                    tonalElevation = 2.dp,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(
                        text = if (isSessionReady) {
                            "Sesión detectada. Si usas otro canal o cuenta de marca, cámbialo en tu foto de perfil y pulsa «Usar esta cuenta»."
                        } else {
                            "Inicia sesión con tu cuenta de Google en YouTube Music."
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 10.dp)
                    )
                }

                AndroidView(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth(),
                    factory = { context ->
                        createYouTubeMusicWebView(
                            context = context,
                            onSessionStateChanged = { ready ->
                                isSessionReady = ready
                            }
                        ).also { webViewRef = it }
                    },
                    onRelease = { webView ->
                        if (webViewRef === webView) {
                            webViewRef = null
                        }
                        webView.stopLoading()
                        webView.destroy()
                    }
                )
            }
        }
    }
}

private fun readMergedYouTubeCookies(cookieManager: CookieManager): String {
    return SapisidHashGenerator.mergeCookieHeaders(
        cookieManager.getCookie("https://music.youtube.com"),
        cookieManager.getCookie("https://youtube.com")
    )
}

private fun parseYtCfgSnapshot(rawJsResult: String?): YtCfgSnapshot {
    if (rawJsResult.isNullOrBlank() || rawJsResult == "null") return YtCfgSnapshot()
    return runCatching {
        val unwrapped = Json.parseToJsonElement(rawJsResult).jsonPrimitive.contentOrNull ?: return@runCatching YtCfgSnapshot()
        val obj = Json.parseToJsonElement(unwrapped).jsonObject
        YtCfgSnapshot(
            loggedIn = obj["loggedIn"]?.jsonPrimitive?.booleanOrNull ?: false,
            sessionIndex = obj["sessionIndex"]?.jsonPrimitive?.contentOrNull?.trim().orEmpty().ifBlank { "0" },
            delegatedSessionId = obj["delegatedSessionId"]?.jsonPrimitive?.contentOrNull?.trim()?.takeIf { it.isNotBlank() },
            clientVersion = obj["clientVersion"]?.jsonPrimitive?.contentOrNull?.trim()?.takeIf { it.isNotBlank() }
        )
    }.getOrDefault(YtCfgSnapshot())
}

@SuppressLint("SetJavaScriptEnabled")
private fun createYouTubeMusicWebView(
    context: android.content.Context,
    onSessionStateChanged: (Boolean) -> Unit
): WebView {
    return WebView(context).apply {
        layoutParams = ViewGroup.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT,
            ViewGroup.LayoutParams.MATCH_PARENT
        )
        val cookieManager = CookieManager.getInstance()
        cookieManager.setAcceptCookie(true)
        cookieManager.setAcceptThirdPartyCookies(this, true)

        settings.javaScriptEnabled = true
        settings.domStorageEnabled = true
        settings.allowFileAccess = false
        settings.allowContentAccess = false
        settings.userAgentString = SapisidHashGenerator.sanitizeWebViewUserAgent(settings.userAgentString)

        fun inspectSession(view: WebView?, url: String?) {
            val host = url?.let { runCatching { Uri.parse(it).host }.getOrNull() }
            if (!host.equals("music.youtube.com", ignoreCase = true)) {
                onSessionStateChanged(false)
                return
            }
            val mergedCookies = readMergedYouTubeCookies(cookieManager)
            val hasCookies = SapisidHashGenerator.hasAuthCookies(mergedCookies)
            if (!hasCookies) {
                onSessionStateChanged(false)
                return
            }
            view?.evaluateJavascript(YTM_SESSION_PROBE_JS) { raw ->
                val cfg = parseYtCfgSnapshot(raw)
                onSessionStateChanged(cfg.loggedIn || hasCookies)
            } ?: onSessionStateChanged(true)
        }

        webViewClient = object : WebViewClient() {
            override fun onPageFinished(view: WebView?, url: String?) {
                super.onPageFinished(view, url)
                inspectSession(view, url)
            }

            override fun doUpdateVisitedHistory(view: WebView?, url: String?, isReload: Boolean) {
                super.doUpdateVisitedHistory(view, url, isReload)
                inspectSession(view, url)
            }
        }

        loadUrl(YTM_LOGIN_URL)
    }
}
