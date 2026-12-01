package org.murenamapbridge.app

import android.annotation.SuppressLint
import android.net.Uri
import android.os.Bundle
import android.webkit.CookieManager
import android.webkit.GeolocationPermissions
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Directions
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.MyLocation
import androidx.compose.material.icons.filled.OpenInNew
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import kotlinx.coroutines.launch
import org.json.JSONObject

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            MaterialTheme {
                MurenaMapBridgeScreen()
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MurenaMapBridgeScreen() {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val originStore = remember { OriginStore(context) }
    val savedOrigin by originStore.originFlow.collectAsState(initial = "")

    var originStreet by remember { mutableStateOf("") }
    var destinationQuery by remember { mutableStateOf("") }
    var autoOpenOnPlaceClick by remember { mutableStateOf(false) }
    var showControls by remember { mutableStateOf(true) }
    var loadProgress by remember { mutableIntStateOf(0) }
    var detectedTarget by remember { mutableStateOf<ParsedMapTarget?>(null) }
    var webViewRef by remember { mutableStateOf<WebView?>(null) }

    LaunchedEffect(savedOrigin) {
        if (originStreet.isBlank() && savedOrigin.isNotBlank()) {
            originStreet = savedOrigin
        }
    }

    BackHandler(enabled = webViewRef?.canGoBack() == true) {
        webViewRef?.goBack()
    }

    fun injectPrefillIntoPage(street: String) {
        if (street.isBlank()) return
        val quoted = JSONObject.quote(street)
        val js = """
            (function() {
                var val = $quoted;
                var inputs = document.querySelectorAll('input[aria-label*="Starting"], input[aria-label*="origem"], input[placeholder*="starting"], input[placeholder*="origem"], input.tactile-searchbox-input');
                if (inputs.length > 0) {
                    var el = inputs[0];
                    el.focus();
                    el.value = val;
                    el.dispatchEvent(new Event('input', { bubbles: true }));
                    el.dispatchEvent(new Event('change', { bubbles: true }));
                }
            })();
        """.trimIndent()
        webViewRef?.evaluateJavascript(js, null)
    }

    fun loadGoogleMaps(useDirections: Boolean) {
        val orig = originStreet.trim()
        val dest = destinationQuery.trim()
        scope.launch { originStore.saveOrigin(orig) }

        val url = when {
            useDirections && orig.isNotBlank() && dest.isNotBlank() -> {
                "https://www.google.com/maps/dir/${Uri.encode(orig)}/${Uri.encode(dest)}/?layer=t"
            }
            useDirections && orig.isNotBlank() -> {
                "https://www.google.com/maps/dir/${Uri.encode(orig)}//?layer=t"
            }
            dest.isNotBlank() -> {
                "https://www.google.com/maps/search/${Uri.encode(dest)}/?layer=t"
            }
            orig.isNotBlank() -> {
                "https://www.google.com/maps/dir/${Uri.encode(orig)}//?layer=t"
            }
            else -> "https://www.google.com/maps/@38.7223,-9.1393,12z?layer=t"
        }
        webViewRef?.loadUrl(url)
    }

    fun forcePrefill() {
        val orig = originStreet.trim()
        if (orig.isBlank()) return
        scope.launch { originStore.saveOrigin(orig) }
        injectPrefillIntoPage(orig)
        loadGoogleMaps(useDirections = true)
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("MurenaMapBridge (No GPS)") },
                actions = {
                    IconButton(onClick = { webViewRef?.reload() }) {
                        Icon(Icons.Default.Refresh, contentDescription = "Reload Map")
                    }
                    IconButton(onClick = { showControls = !showControls }) {
                        Icon(
                            if (showControls) Icons.Default.ExpandLess else Icons.Default.ExpandMore,
                            contentDescription = "Toggle Controls"
                        )
                    }
                }
            )
        },
        floatingActionButton = {
            detectedTarget?.let { target ->
                ExtendedFloatingActionButton(
                    onClick = { MapsLauncher.openInMurenaMaps(context, target) },
                    icon = { Icon(Icons.Default.OpenInNew, contentDescription = null) },
                    text = {
                        Text(
                            target.label?.take(22)?.let { "Murena Maps: $it" }
                                ?: "Open in Murena Maps"
                        )
                    }
                )
            }
        }
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
        ) {
            if (loadProgress in 1..99) {
                LinearProgressIndicator(
                    progress = { loadProgress / 100f },
                    modifier = Modifier.fillMaxWidth()
                )
            }

            if (showControls) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 12.dp, vertical = 6.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        OutlinedTextField(
                            value = originStreet,
                            onValueChange = { originStreet = it },
                            label = { Text("Start Street (no GPS)") },
                            singleLine = true,
                            modifier = Modifier.weight(1f)
                        )
                        OutlinedButton(onClick = { forcePrefill() }) {
                            Icon(Icons.Default.MyLocation, contentDescription = null)
                            Spacer(Modifier.width(4.dp))
                            Text("Force Prefill")
                        }
                    }
                    OutlinedTextField(
                        value = destinationQuery,
                        onValueChange = { destinationQuery = it },
                        label = { Text("Destination or place to search") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Button(
                            onClick = { loadGoogleMaps(useDirections = true) },
                            modifier = Modifier.weight(1f)
                        ) {
                            Icon(Icons.Default.Directions, contentDescription = null)
                            Spacer(Modifier.width(4.dp))
                            Text("Route + Traffic")
                        }
                        OutlinedButton(
                            onClick = { loadGoogleMaps(useDirections = false) },
                            modifier = Modifier.weight(1f)
                        ) {
                            Icon(Icons.Default.Search, contentDescription = null)
                            Spacer(Modifier.width(4.dp))
                            Text("Search Place")
                        }
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text(
                            "Auto-open Murena Maps on place click",
                            style = MaterialTheme.typography.bodySmall
                        )
                        Switch(
                            checked = autoOpenOnPlaceClick,
                            onCheckedChange = { autoOpenOnPlaceClick = it }
                        )
                    }
                }
            }

            Box(modifier = Modifier.weight(1f).fillMaxWidth()) {
                PrivacyGoogleMapsWebView(
                    initialUrl = "https://www.google.com/maps/@38.7223,-9.1393,12z?layer=t",
                    onWebViewCreated = { webViewRef = it },
                    onProgressChanged = { loadProgress = it },
                    onUrlChanged = { url ->
                        val parsed = GoogleMapsUrlParser.parse(url)
                        if (parsed != null) {
                            detectedTarget = parsed
                            if (autoOpenOnPlaceClick && url.contains("/maps/place/")) {
                                MapsLauncher.openInMurenaMaps(context, parsed)
                            }
                        }
                    },
                    onExternalMapIntent = { url ->
                        val parsed = GoogleMapsUrlParser.parse(url)
                        if (parsed != null) {
                            MapsLauncher.openInMurenaMaps(context, parsed)
                        }
                    }
                )
            }
        }
    }
}

@SuppressLint("SetJavaScriptEnabled")
@Composable
private fun PrivacyGoogleMapsWebView(
    initialUrl: String,
    onWebViewCreated: (WebView) -> Unit,
    onProgressChanged: (Int) -> Unit,
    onUrlChanged: (String) -> Unit,
    onExternalMapIntent: (String) -> Unit
) {
    AndroidView(
        modifier = Modifier.fillMaxSize(),
        factory = { context ->
            WebView(context).apply {
                val cookieManager = CookieManager.getInstance()
                cookieManager.setAcceptCookie(true)
                cookieManager.setAcceptThirdPartyCookies(this, true)

                settings.javaScriptEnabled = true
                settings.domStorageEnabled = true
                settings.databaseEnabled = true
                settings.loadWithOverviewMode = true
                settings.useWideViewPort = true
                settings.mixedContentMode = WebSettings.MIXED_CONTENT_COMPATIBILITY_MODE
                settings.userAgentString = settings.userAgentString
                    .replace("; wv", "")
                    .replace("Version/4.0 ", "")
                settings.setGeolocationEnabled(false)

                webChromeClient = object : WebChromeClient() {
                    override fun onProgressChanged(view: WebView?, newProgress: Int) {
                        onProgressChanged(newProgress)
                    }

                    override fun onGeolocationPermissionsShowPrompt(
                        origin: String?,
                        callback: GeolocationPermissions.Callback?
                    ) {
                        callback?.invoke(origin, false, false)
                    }
                }

                webViewClient = object : WebViewClient() {
                    override fun shouldOverrideUrlLoading(
                        view: WebView?,
                        request: WebResourceRequest?
                    ): Boolean {
                        val url = request?.url?.toString() ?: return false
                        if (url.startsWith("geo:") || url.startsWith("intent:")) {
                            onExternalMapIntent(url)
                            return true
                        }
                        return false
                    }

                    override fun doUpdateVisitedHistory(
                        view: WebView?,
                        url: String?,
                        isReload: Boolean
                    ) {
                        super.doUpdateVisitedHistory(view, url, isReload)
                        if (url != null) {
                            onUrlChanged(url)
                        }
                    }

                    override fun onPageFinished(view: WebView?, url: String?) {
                        super.onPageFinished(view, url)
                        if (url != null) {
                            onUrlChanged(url)
                        }
                    }
                }

                loadUrl(initialUrl)
                onWebViewCreated(this)
            }
        }
    )
}
