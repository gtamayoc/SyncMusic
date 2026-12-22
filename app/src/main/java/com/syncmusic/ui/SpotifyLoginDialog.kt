package com.syncmusic.ui

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Bitmap
import android.net.Uri
import android.view.ViewGroup
import android.webkit.CookieManager
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.webkit.WebViewCompat
import androidx.webkit.WebViewFeature
import com.syncmusic.data.spotify.SpotifyWebTokenExtractor

private const val SPOTIFY_LOGIN_URL =
    "https://accounts.spotify.com/login?continue=https%3A%2F%2Fopen.spotify.com%2F"
private const val SPOTIFY_PLAYER_URL = "https://open.spotify.com/"

private const val SPOTIFY_LAYOUT_FIX_JS = """
(function() {
  function applyFix() {
    if (document.getElementById('__syncmusic_layout_fix')) return;
    var style = document.createElement('style');
    style.id = '__syncmusic_layout_fix';
    style.textContent = 'html, body, #__next { height: 100% !important; min-height: 100vh !important; } main { min-height: 100vh !important; }';
    (document.head || document.documentElement).appendChild(style);
  }
  if (document.head || document.documentElement) {
    applyFix();
  } else {
    document.addEventListener('DOMContentLoaded', applyFix, { once: true });
  }
})();
"""

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SpotifyLoginDialog(
    onPlayerSignedIn: (String?, String?) -> Unit,
    onDismiss: () -> Unit
) {
    var loadProgress by remember { mutableIntStateOf(0) }
    var isVerifying by remember { mutableStateOf(false) }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        Surface(modifier = Modifier.fillMaxSize()) {
            Column(modifier = Modifier.fillMaxSize()) {
                TopAppBar(
                    title = {
                        Column {
                            Text("Iniciar sesión en Spotify")
                            if (isVerifying) {
                                Text(
                                    text = "Verificando cuenta...",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                    },
                    navigationIcon = {
                        IconButton(onClick = onDismiss) {
                            Icon(
                                imageVector = Icons.Default.Close,
                                contentDescription = "Cerrar"
                            )
                        }
                    }
                )

                if (loadProgress in 1..99 || isVerifying) {
                    LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                }

                AndroidView(
                    modifier = Modifier.fillMaxSize(),
                    factory = { context ->
                        createSpotifyLoginWebView(
                            context = context,
                            onProgressChanged = { progress -> loadProgress = progress },
                            onCheckingSession = { isVerifying = it },
                            onPlayerSignedIn = onPlayerSignedIn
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
private fun createSpotifyLoginWebView(
    context: Context,
    onProgressChanged: (Int) -> Unit,
    onCheckingSession: (Boolean) -> Unit,
    onPlayerSignedIn: (String?, String?) -> Unit
): WebView {
    return WebView(context).apply {
        layoutParams = ViewGroup.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT,
            ViewGroup.LayoutParams.MATCH_PARENT
        )

        val cookieManager = CookieManager.getInstance()
        cookieManager.setAcceptCookie(true)
        cookieManager.setAcceptThirdPartyCookies(this, true)

        fun hasSpotifyCookie() =
            SpotifyWebTokenExtractor.hasSpDcCookie(cookieManager.getCookie(SPOTIFY_PLAYER_URL))

        var completed = false
        var playerLoaded = false
        var pendingAccess: String? = null
        var pendingClient: String? = null

        fun completeLogin(timedOut: Boolean = false) {
            if (completed || !playerLoaded || !isAttachedToWindow) return
            if (!SpotifyWebTokenExtractor.isPlayerUrl(url) || !hasSpotifyCookie()) return
            onCheckingSession(true)
            if (!timedOut && (pendingAccess == null || pendingClient == null)) return
            completed = true
            cookieManager.flush()
            onPlayerSignedIn(pendingAccess, pendingClient)
            pendingAccess = null
            pendingClient = null
        }

        val timeout = Runnable { completeLogin(timedOut = true) }

        fun playerReady(pageUrl: String?) {
            if (completed || playerLoaded || !SpotifyWebTokenExtractor.isPlayerUrl(pageUrl)) return
            playerLoaded = true
            completeLogin()
            if (!completed) postDelayed(timeout, 8_000L)
        }

        settings.javaScriptEnabled = true
        settings.domStorageEnabled = true
        settings.allowFileAccess = false
        settings.allowContentAccess = false
        settings.userAgentString = SpotifyWebTokenExtractor.DESKTOP_CHROME_USER_AGENT

        if (WebViewFeature.isFeatureSupported(WebViewFeature.DOCUMENT_START_SCRIPT)) {
            WebViewCompat.addDocumentStartJavaScript(
                this,
                SPOTIFY_LAYOUT_FIX_JS,
                setOf("https://accounts.spotify.com")
            )
        }

        webChromeClient = object : WebChromeClient() {
            override fun onProgressChanged(view: WebView?, newProgress: Int) {
                super.onProgressChanged(view, newProgress)
                onProgressChanged(newProgress)
            }
        }

        webViewClient = object : WebViewClient() {
            override fun shouldOverrideUrlLoading(
                view: WebView?,
                request: WebResourceRequest?
            ): Boolean {
                val urlStr = request?.url?.toString()
                return SpotifyWebTokenExtractor.shouldBlockExternalNavigation(urlStr)
            }

            override fun onPageStarted(view: WebView?, url: String?, favicon: Bitmap?) {
                super.onPageStarted(view, url, favicon)
                playerLoaded = false
                onCheckingSession(false)
                removeCallbacks(timeout)
                pendingAccess = null
                pendingClient = null
            }

            override fun onPageCommitVisible(view: WebView?, url: String?) {
                super.onPageCommitVisible(view, url)
                playerReady(url)
            }

            override fun onPageFinished(view: WebView?, url: String?) {
                super.onPageFinished(view, url)
                val host = url?.let { runCatching { Uri.parse(it).host }.getOrNull() }
                if (host.equals("accounts.spotify.com", ignoreCase = true)) {
                    view?.evaluateJavascript(SPOTIFY_LAYOUT_FIX_JS, null)
                } else {
                    playerReady(url)
                }
            }

            override fun shouldInterceptRequest(
                view: WebView?,
                request: WebResourceRequest?
            ): WebResourceResponse? {
                val headers = request?.requestHeaders
                if (!headers.isNullOrEmpty() && SpotifyWebTokenExtractor.isPlayerApiUrl(request.url.toString())) {
                    val token = SpotifyWebTokenExtractor.extractBearerToken(headers)
                    val client = SpotifyWebTokenExtractor.extractClientToken(headers)
                    if (token != null) {
                        post {
                            if (completed || !isAttachedToWindow || !SpotifyWebTokenExtractor.isPlayerUrl(url)) return@post
                            pendingAccess = token
                            pendingClient = client
                            completeLogin()
                        }
                    }
                }
                return super.shouldInterceptRequest(view, request)
            }
        }

        loadUrl(SPOTIFY_LOGIN_URL)
    }
}
