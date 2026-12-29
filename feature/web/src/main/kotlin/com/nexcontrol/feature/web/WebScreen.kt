package com.nexcontrol.feature.web

import android.annotation.SuppressLint
import android.app.Activity
import android.app.DownloadManager
import android.content.Intent
import android.graphics.Bitmap
import android.net.Uri
import android.net.http.SslError
import android.os.Environment
import android.os.Message
import android.view.ViewGroup
import android.webkit.CookieManager
import android.webkit.HttpAuthHandler
import android.webkit.SslErrorHandler
import android.webkit.URLUtil
import android.webkit.ValueCallback
import android.webkit.WebChromeClient
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.ArrowForward
import androidx.compose.material.icons.automirrored.filled.OpenInNew
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.LockOpen
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.net.toUri
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.nexcontrol.core.model.ConnectionId
import com.nexcontrol.core.model.WebConfig
import com.nexcontrol.core.ui.components.ConfirmationDialog
import com.nexcontrol.core.ui.components.HideKeyboardOnLeave
import com.nexcontrol.core.ui.theme.CodeTextStyle
import com.nexcontrol.core.ui.theme.Spacing
import kotlinx.coroutines.launch
import java.net.URI

/** A certificate problem waiting for the user's decision (all SSL errors of one host share it). */
private class PendingSsl(
    val host: String,
    val port: Int,
    val info: CertInfo,
    val problem: SslProblem,
    val handlers: MutableList<SslErrorHandler>,
) {
    var existingPin by mutableStateOf<String?>(null)
    var needsPrompt by mutableStateOf(false)
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun WebRoute(
    connectionId: ConnectionId,
    onBack: () -> Unit,
    onHome: () -> Unit,
    viewModel: WebViewModel = hiltViewModel(),
) {
    LaunchedEffect(connectionId) { viewModel.load(connectionId) }
    val state by viewModel.state.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val resources = LocalResources.current
    val scope = rememberCoroutineScope()
    var webView by remember { mutableStateOf<WebView?>(null) }
    var progress by remember { mutableIntStateOf(0) }
    var title by remember { mutableStateOf<String?>(null) }
    var currentUrl by remember { mutableStateOf<String?>(null) }
    var loadError by remember { mutableStateOf<String?>(null) }
    var canGoBack by remember { mutableStateOf(false) }
    var canGoForward by remember { mutableStateOf(false) }
    var pending by remember { mutableStateOf<PendingSsl?>(null) }
    val trustedThisSession = remember { mutableMapOf<String, String>() }
    var chooserCallback by remember { mutableStateOf<ValueCallback<Array<Uri>>?>(null) }
    val ready = state as? WebUiState.Ready

    val chooser = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
        chooserCallback?.onReceiveValue(WebChromeClient.FileChooserParams.parseResult(result.resultCode, result.data))
        chooserCallback = null
    }

    BackHandler(enabled = canGoBack) { webView?.goBack() }

    fun handleSslError(handler: SslErrorHandler, error: SslError) {
        val cert = error.certificate?.leaf()
        val uri = runCatching { URI(error.url) }.getOrNull()
        if (cert == null || uri?.host == null) {
            handler.cancel()
            loadError = resources.getString(R.string.web_ssl_error)
            return
        }
        val host = uri.host
        val port = if (uri.port > 0) uri.port else DEFAULT_HTTPS_PORT
        val info = cert.toInfo()
        val key = "$host:$port"
        if (trustedThisSession[key] == info.fingerprint) {
            handler.proceed()
            return
        }
        val current = pending
        if (current != null) {
            if (current.host == host && current.port == port && current.info.fingerprint == info.fingerprint) {
                current.handlers += handler
            } else {
                handler.cancel()
            }
            return
        }
        val entry = PendingSsl(host, port, info, error.problem(), mutableListOf(handler))
        pending = entry
        scope.launch {
            val pin = viewModel.pinnedFingerprint(host, port)
            if (pin == info.fingerprint) {
                // Matches the pin the user approved earlier: the only case where we proceed silently.
                trustedThisSession[key] = pin
                entry.handlers.forEach { it.proceed() }
                pending = null
            } else {
                entry.existingPin = pin
                entry.needsPrompt = true
            }
        }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(title ?: ready?.name.orEmpty(), maxLines = 1) },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, stringResource(com.nexcontrol.core.ui.R.string.ui_back))
                    }
                },
                actions = {
                    if (ready != null) {
                        IconButton(onClick = {
                            val url = webView?.url ?: ready.config.resolvedUrl
                            context.startActivity(Intent(Intent.ACTION_VIEW, url.toUri()).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                        }) { Icon(Icons.AutoMirrored.Filled.OpenInNew, stringResource(R.string.web_open_external)) }
                    }
                    IconButton(onClick = onHome) { Icon(Icons.Filled.Home, stringResource(com.nexcontrol.core.ui.R.string.ui_home)) }
                },
            )
        },
    ) { padding ->
        Column(Modifier.padding(padding).fillMaxSize()) {
            if (ready != null) {
                BrowserBar(
                    url = currentUrl ?: ready.config.resolvedUrl,
                    failed = loadError != null,
                    loading = progress in 1..99,
                    canGoBack = canGoBack,
                    canGoForward = canGoForward,
                    onBack = { webView?.goBack() },
                    onForward = { webView?.goForward() },
                    onReload = { loadError = null; webView?.reload() },
                    onStop = { webView?.stopLoading() },
                )
            }
            // Clipped: a WebView can draw outside its bounds (over the address bar, after the certificate prompt).
            Box(Modifier.weight(1f).fillMaxWidth().clipToBounds()) {
                when (val s = state) {
                    WebUiState.Loading -> Unit
                    WebUiState.NotFound -> Message(stringResource(R.string.web_not_found))
                    WebUiState.CleartextBlocked -> Message(stringResource(R.string.web_cleartext_blocked))
                    is WebUiState.Ready -> {
                        HideKeyboardOnLeave()
                        AndroidView(
                            modifier = Modifier.fillMaxSize(),
                            factory = { ctx ->
                                WebView(ctx).apply {
                                    // AndroidView defaults to WRAP_CONTENT, and a wrap_content WebView lays the page
                                    // out with a zero-height viewport: every vh/dvh unit becomes 0 and full-height
                                    // apps (e.g. the Proxmox mobile UI) render blank.
                                    layoutParams = ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
                                    configure(s.config)
                                    var fallbackTried = false
                                    webViewClient = NexWebClient(
                                        username = s.config.username,
                                        password = s.password,
                                        onStarted = { url -> loadError = null; currentUrl = url },
                                        onTitle = { title = it },
                                        onHistory = { view, url ->
                                            canGoBack = view.canGoBack()
                                            canGoForward = view.canGoForward()
                                            currentUrl = url
                                        },
                                        onSsl = ::handleSslError,
                                        onMainFrameError = { view, code, description ->
                                            val fallback = s.config.copy(url = s.config.httpFallbackUrl)
                                            if (code == WebViewClient.ERROR_FAILED_SSL_HANDSHAKE && !s.config.hasExplicitScheme &&
                                                !fallbackTried && fallback.cleartextAllowed
                                            ) {
                                                // The server does not speak TLS: fall back to HTTP for this connection only.
                                                fallbackTried = true
                                                view.loadUrl(s.config.httpFallbackUrl)
                                            } else {
                                                loadError = resources.getString(R.string.web_load_error, description)
                                            }
                                        },
                                    )
                                    webChromeClient = object : WebChromeClient() {
                                        override fun onProgressChanged(view: WebView, newProgress: Int) {
                                            progress = newProgress
                                        }

                                        override fun onReceivedTitle(view: WebView, t: String?) {
                                            title = t?.takeIf { it.isNotBlank() }
                                        }

                                        override fun onShowFileChooser(
                                            view: WebView,
                                            callback: ValueCallback<Array<Uri>>,
                                            params: FileChooserParams,
                                        ): Boolean {
                                            chooserCallback?.onReceiveValue(null)
                                            chooserCallback = callback
                                            return runCatching { chooser.launch(params.createIntent()) }
                                                .onFailure {
                                                    callback.onReceiveValue(null)
                                                    chooserCallback = null
                                                }.isSuccess
                                        }

                                        // Consoles (noVNC, xterm.js) open in a new window: show them in this one.
                                        override fun onCreateWindow(view: WebView, isDialog: Boolean, isUserGesture: Boolean, resultMsg: Message): Boolean {
                                            val popup = WebView(view.context)
                                            popup.webViewClient = object : WebViewClient() {
                                                override fun shouldOverrideUrlLoading(v: WebView, request: WebResourceRequest): Boolean {
                                                    view.loadUrl(request.url.toString())
                                                    v.destroy()
                                                    return true
                                                }
                                            }
                                            (resultMsg.obj as WebView.WebViewTransport).webView = popup
                                            resultMsg.sendToTarget()
                                            return true
                                        }
                                    }
                                    setDownloadListener { url, userAgent, contentDisposition, mime, _ ->
                                        runCatching {
                                            val request = DownloadManager.Request(url.toUri())
                                                .setMimeType(mime)
                                                .addRequestHeader("Cookie", CookieManager.getInstance().getCookie(url).orEmpty())
                                                .addRequestHeader("User-Agent", userAgent)
                                                .setNotificationVisibility(DownloadManager.Request.VISIBILITY_VISIBLE_NOTIFY_COMPLETED)
                                                .setDestinationInExternalPublicDir(
                                                    Environment.DIRECTORY_DOWNLOADS,
                                                    URLUtil.guessFileName(url, contentDisposition, mime),
                                                )
                                            (context.getSystemService(DownloadManager::class.java)).enqueue(request)
                                        }.onFailure { loadError = resources.getString(R.string.web_download_failed) }
                                    }
                                    // Chromium remembers "proceed" decisions for the whole process; forget them so every
                                    // visit goes through our pin check (a forgotten or changed pin must prompt again).
                                    clearSslPreferences()
                                    loadUrl(s.config.resolvedUrl)
                                    webView = this
                                }
                            },
                            onRelease = {
                                it.destroy()
                                webView = null
                            },
                        )
                        if (progress in 1..99) {
                            LinearProgressIndicator(progress = { progress / PROGRESS_MAX }, modifier = Modifier.fillMaxWidth())
                        }
                        loadError?.let { message ->
                            ErrorPage(message) {
                                loadError = null
                                webView?.reload()
                            }
                        }
                    }
                }
            }
        }
    }

    pending?.takeIf { it.needsPrompt }?.let { p ->
        val target = "${p.host}:${p.port}"
        val resolve: (Boolean) -> Unit = { accept ->
            scope.launch {
                if (accept) {
                    viewModel.pin(p.host, p.port, p.info.fingerprint)
                    trustedThisSession["${p.host}:${p.port}"] = p.info.fingerprint
                    p.handlers.forEach { it.proceed() }
                } else {
                    p.handlers.forEach { it.cancel() }
                    loadError = resources.getString(R.string.web_cert_rejected)
                }
                // proceed() resumes the blocked requests; reloading on top of that would start a second load.
                pending = null
            }
        }
        val details = certDetails(p.info)
        if (p.existingPin == null) {
            AlertDialog(
                onDismissRequest = { resolve(false) },
                title = { Text(stringResource(R.string.web_cert_title)) },
                text = {
                    Column(verticalArrangement = Arrangement.spacedBy(Spacing.sm)) {
                        Text(stringResource(R.string.web_cert_message, target, problemText(p.problem)))
                        Text(details, style = CodeTextStyle)
                    }
                },
                confirmButton = { TextButton(onClick = { resolve(true) }) { Text(stringResource(R.string.web_cert_trust)) } },
                dismissButton = { TextButton(onClick = { resolve(false) }) { Text(stringResource(com.nexcontrol.core.ui.R.string.ui_cancel)) } },
            )
        } else {
            // A different certificate than the pinned one could be an attack: require typing the host.
            ConfirmationDialog(
                title = stringResource(R.string.web_cert_changed_title),
                message = stringResource(R.string.web_cert_changed_message, target),
                details = "${stringResource(R.string.web_cert_previous)}:\n${p.existingPin}\n\n${stringResource(R.string.web_cert_presented)}:\n$details",
                confirmLabel = stringResource(R.string.web_cert_replace),
                typedConfirmation = p.host,
                onConfirm = { resolve(true) },
                onDismiss = { resolve(false) },
            )
        }
    }
}

@Composable
private fun problemText(problem: SslProblem): String = stringResource(
    when (problem) {
        SslProblem.UNTRUSTED -> R.string.web_problem_untrusted
        SslProblem.HOSTNAME_MISMATCH -> R.string.web_problem_hostname
        SslProblem.EXPIRED -> R.string.web_problem_expired
        SslProblem.NOT_YET_VALID -> R.string.web_problem_not_yet_valid
        SslProblem.INVALID -> R.string.web_problem_invalid
    },
)

@Composable
private fun certDetails(info: CertInfo): String = buildString {
    appendLine("${stringResource(R.string.web_cert_subject)}: ${info.subject}")
    appendLine("${stringResource(R.string.web_cert_issuer)}: ${info.issuer}")
    if (info.sans.isNotEmpty()) appendLine("${stringResource(R.string.web_cert_sans)}: ${info.sans.joinToString(", ")}")
    appendLine("${stringResource(R.string.web_cert_valid)}: ${info.notBefore} → ${info.notAfter}")
    append("SHA-256: ${info.fingerprint}")
}

@Composable
private fun BrowserBar(
    url: String,
    failed: Boolean,
    loading: Boolean,
    canGoBack: Boolean,
    canGoForward: Boolean,
    onBack: () -> Unit,
    onForward: () -> Unit,
    onReload: () -> Unit,
    onStop: () -> Unit,
) {
    val secure = url.startsWith("https://", ignoreCase = true) && !failed
    Row(
        Modifier.fillMaxWidth().padding(horizontal = Spacing.xs),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        IconButton(onClick = onBack, enabled = canGoBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, stringResource(R.string.web_history_back)) }
        IconButton(onClick = onForward, enabled = canGoForward) { Icon(Icons.AutoMirrored.Filled.ArrowForward, stringResource(R.string.web_history_forward)) }
        if (loading) {
            IconButton(onClick = onStop) { Icon(Icons.Filled.Close, stringResource(R.string.web_stop)) }
        } else {
            IconButton(onClick = onReload) { Icon(Icons.Filled.Refresh, stringResource(R.string.web_reload)) }
        }
        Row(Modifier.weight(1f).padding(horizontal = Spacing.xs), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Spacing.xs)) {
            Icon(
                if (secure) Icons.Filled.Lock else Icons.Filled.LockOpen,
                contentDescription = stringResource(if (secure) R.string.web_secure else R.string.web_not_secure),
                tint = if (secure) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.error,
            )
            Text(
                if (secure) url.removePrefix("https://") else stringResource(R.string.web_not_secure) + " · " + url.removePrefix("http://").removePrefix("https://"),
                style = MaterialTheme.typography.bodySmall,
                maxLines = 1,
            )
        }
    }
}

@Composable
private fun ErrorPage(message: String, onRetry: () -> Unit) {
    Column(
        Modifier.fillMaxSize().padding(Spacing.xl),
        verticalArrangement = Arrangement.spacedBy(Spacing.md, Alignment.CenterVertically),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text(message, style = MaterialTheme.typography.bodyLarge)
        Button(onClick = onRetry) { Text(stringResource(R.string.web_retry)) }
    }
}

@Composable
private fun Message(text: String) {
    Box(Modifier.fillMaxSize().padding(Spacing.xl), contentAlignment = Alignment.Center) { Text(text) }
}

@SuppressLint("SetJavaScriptEnabled")
private fun WebView.configure(config: WebConfig) {
    settings.apply {
        javaScriptEnabled = config.javaScriptEnabled
        domStorageEnabled = config.javaScriptEnabled
        allowFileAccess = false
        allowContentAccess = false
        mixedContentMode = WebSettings.MIXED_CONTENT_NEVER_ALLOW
        setSupportMultipleWindows(true)
        javaScriptCanOpenWindowsAutomatically = true
        setSupportZoom(true)
        builtInZoomControls = true
        displayZoomControls = false
        // Behave like Chrome: pages without a viewport meta tag (most admin UIs) get a desktop-width
        // layout that is zoomed to fit, instead of being squeezed into the phone's width.
        useWideViewPort = true
        loadWithOverviewMode = true
        if (config.desktopSite) {
            userAgentString = userAgentString.replace("Mobile", "").replace("; wv", "")
        }
    }
    CookieManager.getInstance().apply {
        setAcceptCookie(true)
        setAcceptThirdPartyCookies(this@configure, true)
    }
}

private class NexWebClient(
    private val username: String,
    private val password: String?,
    private val onStarted: (String?) -> Unit,
    private val onTitle: (String?) -> Unit,
    private val onHistory: (WebView, String?) -> Unit,
    private val onSsl: (SslErrorHandler, SslError) -> Unit,
    private val onMainFrameError: (WebView, Int, String) -> Unit,
) : WebViewClient() {
    private var authTried = false

    override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean {
        val scheme = request.url.scheme?.lowercase()
        // Stay inside the app for web links; never hand file:, intent: or custom schemes to the page.
        return scheme != "http" && scheme != "https"
    }

    override fun onPageStarted(view: WebView, url: String?, favicon: Bitmap?) = onStarted(url)

    override fun onPageFinished(view: WebView, url: String?) {
        onTitle(view.title?.takeIf { it.isNotBlank() })
        onHistory(view, url)
    }

    override fun doUpdateVisitedHistory(view: WebView, url: String?, isReload: Boolean) = onHistory(view, url)

    override fun onReceivedHttpAuthRequest(view: WebView, handler: HttpAuthHandler, host: String?, realm: String?) {
        if (!authTried && username.isNotBlank() && password != null) {
            authTried = true
            handler.proceed(username, password)
        } else {
            handler.cancel()
        }
    }

    // Only ever proceeds through [onSsl], which requires a stored pin that matches the presented certificate.
    override fun onReceivedSslError(view: WebView, handler: SslErrorHandler, error: SslError) = onSsl(handler, error)

    override fun onReceivedError(view: WebView, request: WebResourceRequest, error: WebResourceError) {
        if (request.isForMainFrame) onMainFrameError(view, error.errorCode, error.description.toString())
    }
}

private const val DEFAULT_HTTPS_PORT = 443
private const val PROGRESS_MAX = 100f
