package com.syncmusic.ui

import android.annotation.SuppressLint
import android.net.Uri
import android.view.ViewGroup
import android.webkit.CookieManager
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.syncmusic.data.ytmusic.SapisidHashGenerator
import java.util.concurrent.atomic.AtomicBoolean

private const val YTM_LOGIN_URL =
    "https://accounts.google.com/ServiceLogin?ltmpl=music&service=youtube&passive=true&continue=https%3A%2F%2Fmusic.youtube.com%2F"

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun YouTubeMusicLoginDialog(
    onCookiesCaptured: (String) -> Unit,
    onDismiss: () -> Unit
) {
    val capturedOnce = remember { AtomicBoolean(false) }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        Surface(modifier = Modifier.fillMaxSize()) {
            Column(modifier = Modifier.fillMaxSize()) {
                TopAppBar(
                    title = { Text("Iniciar sesión en YouTube Music") },
                    navigationIcon = {
                        IconButton(onClick = onDismiss) {
                            Icon(
                                imageVector = Icons.Default.Close,
                                contentDescription = "Cerrar"
                            )
                        }
                    }
                )

                AndroidView(
                    modifier = Modifier.fillMaxSize(),
                    factory = { context ->
                        createYouTubeMusicWebView(
                            context = context,
                            onAuthCookiesFound = { cookies ->
                                if (capturedOnce.compareAndSet(false, true)) {
                                    onCookiesCaptured(cookies)
                                }
                            }
                        )
                    },
                    onRelease = { webView ->
                        webView.stopLoading()
                        webView.destroy()
                    }
                )
            }
        }
    }
}

@SuppressLint("SetJavaScriptEnabled")
private fun createYouTubeMusicWebView(
    context: android.content.Context,
    onAuthCookiesFound: (String) -> Unit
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

        webViewClient = object : WebViewClient() {
            override fun onPageFinished(view: WebView?, url: String?) {
                super.onPageFinished(view, url)
                val host = url?.let { runCatching { Uri.parse(it).host }.getOrNull() }
                if (host.equals("music.youtube.com", ignoreCase = true)) {
                    val cookies = cookieManager.getCookie("https://music.youtube.com")
                    if (SapisidHashGenerator.hasAuthCookies(cookies) && cookies != null) {
                        cookieManager.flush()
                        onAuthCookiesFound(cookies)
                    }
                }
            }
        }

        loadUrl(YTM_LOGIN_URL)
    }
}
