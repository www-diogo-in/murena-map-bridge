package org.murenamapbridge.app

import android.Manifest
import android.annotation.SuppressLint
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.webkit.CookieManager
import android.webkit.GeolocationPermissions
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Directions
import androidx.compose.material.icons.filled.Map
import androidx.compose.material.icons.filled.MyLocation
import androidx.compose.material.icons.filled.OpenInBrowser
import androidx.compose.material.icons.filled.OpenInNew
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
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
import androidx.compose.ui.text.style.TextOverflow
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

    var selectedTab by remember { mutableIntStateOf(0) }

    var originStreet by remember { mutableStateOf("") }
    var destinationQuery by remember { mutableStateOf("") }
    var biasLat by remember { mutableStateOf<Double?>(null) }
    var biasLon by remember { mutableStateOf<Double?>(null) }

    var searchResults by remember { mutableStateOf<List<PlaceResult>>(emptyList()) }
    var isSearching by remember { mutableStateOf(false) }

    var autoOpenOnPlaceClick by remember { mutableStateOf(false) }
    var loadProgress by remember { mutableIntStateOf(0) }
    var detectedTarget by remember { mutableStateOf<ParsedMapTarget?>(null) }
    var webViewRef by remember { mutableStateOf<WebView?>(null) }
    var pendingMapUrl by remember { mutableStateOf("https://www.google.com/maps/@38.7223,-9.1393,12z?layer=t") }

    LaunchedEffect(savedOrigin) {
        if (originStreet.isBlank() && savedOrigin.isNotBlank()) {
            originStreet = savedOrigin
        }
    }

    fun fetchCurrentPositionToStreet() {
        val loc = LocationHelper.getBestLastKnownLocation(context)
        if (loc == null) {
            Toast.makeText(context, "Could not get GPS fix. Type your street manually.", Toast.LENGTH_SHORT).show()
            return
        }
        biasLat = loc.latitude
        biasLon = loc.longitude
        scope.launch {
            isSearching = true
            val street = PlaceSearchClient.reverseGeocode(loc.latitude, loc.longitude)
                ?: "${"%.5f".format(loc.latitude)}, ${"%.5f".format(loc.longitude)}"
            originStreet = street
            originStore.saveOrigin(street)
            isSearching = false
            Toast.makeText(context, "Start street updated", Toast.LENGTH_SHORT).show()
        }
    }

    val permissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestMultiplePermissions()
    ) { grants ->
        val granted = grants[Manifest.permission.ACCESS_FINE_LOCATION] == true ||
            grants[Manifest.permission.ACCESS_COARSE_LOCATION] == true
        if (granted) {
            fetchCurrentPositionToStreet()
        } else {
            Toast.makeText(context, "Location permission denied", Toast.LENGTH_SHORT).show()
        }
    }

    fun requestCurrentPosition() {
        if (LocationHelper.hasLocationPermission(context)) {
            fetchCurrentPositionToStreet()
        } else {
            permissionLauncher.launch(
                arrayOf(
                    Manifest.permission.ACCESS_FINE_LOCATION,
                    Manifest.permission.ACCESS_COARSE_LOCATION
                )
            )
        }
    }

    fun runNativeSearch() {
        val q = destinationQuery.trim()
        if (q.isEmpty()) return
        scope.launch {
            originStore.saveOrigin(originStreet)
            isSearching = true
            searchResults = PlaceSearchClient.searchPlaces(q, biasLat, biasLon)
            isSearching = false
            if (searchResults.isEmpty()) {
                Toast.makeText(context, "No results found. Try Google Map tab.", Toast.LENGTH_SHORT).show()
            }
        }
    }

    fun buildGoogleMapsUrl(orig: String, dest: String, useDirections: Boolean): String {
        return when {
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
    }

    fun openInGoogleMapTab(destOverride: String? = null, useDirections: Boolean = true) {
        val orig = originStreet.trim()
        val dest = (destOverride ?: destinationQuery).trim()
        scope.launch { originStore.saveOrigin(orig) }
        val url = buildGoogleMapsUrl(orig, dest, useDirections)
        pendingMapUrl = url
        selectedTab = 1
        webViewRef?.loadUrl(url)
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

    BackHandler(enabled = selectedTab == 1 && webViewRef?.canGoBack() == true) {
        webViewRef?.goBack()
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("MurenaMapBridge") },
                actions = {
                    if (selectedTab == 1) {
                        IconButton(onClick = { webViewRef?.reload() }) {
                            Icon(Icons.Default.Refresh, contentDescription = "Reload Map")
                        }
                        IconButton(onClick = {
                            val url = webViewRef?.url ?: pendingMapUrl
                            runCatching {
                                context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)))
                            }
                        }) {
                            Icon(Icons.Default.OpenInBrowser, contentDescription = "Open in Browser")
                        }
                    }
                }
            )
        },
        floatingActionButton = {
            if (selectedTab == 1) {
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
        },
        bottomBar = {
            NavigationBar {
                NavigationBarItem(
                    selected = selectedTab == 0,
                    onClick = { selectedTab = 0 },
                    icon = { Icon(Icons.Default.Search, contentDescription = "Search") },
                    label = { Text("Search") }
                )
                NavigationBarItem(
                    selected = selectedTab == 1,
                    onClick = { selectedTab = 1 },
                    icon = { Icon(Icons.Default.Map, contentDescription = "Google Map") },
                    label = { Text("Google Map") }
                )
            }
        }
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
        ) {
            if (isSearching || (selectedTab == 1 && loadProgress in 1..99)) {
                LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
            }

            if (selectedTab == 0) {
                SearchOnlyTab(
                    originStreet = originStreet,
                    onOriginChange = { originStreet = it },
                    onUseGps = { requestCurrentPosition() },
                    destinationQuery = destinationQuery,
                    onDestinationChange = { destinationQuery = it },
                    onSearch = { runNativeSearch() },
                    onOpenGoogleTraffic = { openInGoogleMapTab(useDirections = true) },
                    results = searchResults,
                    onOpenMurenaMaps = { place ->
                        MapsLauncher.openInMurenaMaps(
                            context,
                            ParsedMapTarget(
                                label = place.name,
                                latitude = place.latitude,
                                longitude = place.longitude
                            )
                        )
                    },
                    onOpenPlaceTraffic = { place ->
                        openInGoogleMapTab(
                            destOverride = "${place.latitude},${place.longitude}",
                            useDirections = true
                        )
                    }
                )
            } else {
                GoogleMapTab(
                    originStreet = originStreet,
                    onOriginChange = { originStreet = it },
                    onUseGps = { requestCurrentPosition() },
                    onForcePrefill = {
                        val orig = originStreet.trim()
                        if (orig.isNotBlank()) {
                            scope.launch { originStore.saveOrigin(orig) }
                            injectPrefillIntoPage(orig)
                            openInGoogleMapTab(useDirections = true)
                        }
                    },
                    autoOpenOnPlaceClick = autoOpenOnPlaceClick,
                    onToggleAutoOpen = { autoOpenOnPlaceClick = it },
                    initialUrl = pendingMapUrl,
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

@Composable
private fun SearchOnlyTab(
    originStreet: String,
    onOriginChange: (String) -> Unit,
    onUseGps: () -> Unit,
    destinationQuery: String,
    onDestinationChange: (String) -> Unit,
    onSearch: () -> Unit,
    onOpenGoogleTraffic: () -> Unit,
    results: List<PlaceResult>,
    onOpenMurenaMaps: (PlaceResult) -> Unit,
    onOpenPlaceTraffic: (PlaceResult) -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            OutlinedTextField(
                value = originStreet,
                onValueChange = onOriginChange,
                label = { Text("Start Street (saved locally)") },
                singleLine = true,
                modifier = Modifier.weight(1f)
            )
            OutlinedButton(onClick = onUseGps) {
                Icon(Icons.Default.MyLocation, contentDescription = "Use GPS")
                Spacer(Modifier.width(4.dp))
                Text("GPS")
            }
        }

        OutlinedTextField(
            value = destinationQuery,
            onValueChange = onDestinationChange,
            label = { Text("Search place, restaurant, street...") },
            singleLine = true,
            modifier = Modifier.fillMaxWidth()
        )

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Button(onClick = onSearch, modifier = Modifier.weight(1f)) {
                Icon(Icons.Default.Search, contentDescription = null)
                Spacer(Modifier.width(4.dp))
                Text("Search Places")
            }
            OutlinedButton(onClick = onOpenGoogleTraffic, modifier = Modifier.weight(1f)) {
                Icon(Icons.Default.Directions, contentDescription = null)
                Spacer(Modifier.width(4.dp))
                Text("Google Traffic")
            }
        }

        Spacer(Modifier.height(4.dp))

        if (results.isEmpty()) {
            Box(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth(),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    "Search any place above to see results and open directly in Murena Maps.",
                    style = MaterialTheme.typography.bodyMedium
                )
            }
        } else {
            LazyColumn(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                items(results) { place ->
                    Card(modifier = Modifier.fillMaxWidth()) {
                        Column(modifier = Modifier.padding(12.dp)) {
                            Text(
                                text = place.name,
                                style = MaterialTheme.typography.titleSmall,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            if (place.subtitle.isNotBlank()) {
                                Text(
                                    text = place.subtitle,
                                    style = MaterialTheme.typography.bodySmall,
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                            Spacer(Modifier.height(8.dp))
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                Button(onClick = { onOpenMurenaMaps(place) }) {
                                    Icon(Icons.Default.OpenInNew, contentDescription = null)
                                    Spacer(Modifier.width(4.dp))
                                    Text("Murena Maps")
                                }
                                OutlinedButton(onClick = { onOpenPlaceTraffic(place) }) {
                                    Icon(Icons.Default.Directions, contentDescription = null)
                                    Spacer(Modifier.width(4.dp))
                                    Text("Traffic")
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun GoogleMapTab(
    originStreet: String,
    onOriginChange: (String) -> Unit,
    onUseGps: () -> Unit,
    onForcePrefill: () -> Unit,
    autoOpenOnPlaceClick: Boolean,
    onToggleAutoOpen: (Boolean) -> Unit,
    initialUrl: String,
    onWebViewCreated: (WebView) -> Unit,
    onProgressChanged: (Int) -> Unit,
    onUrlChanged: (String) -> Unit,
    onExternalMapIntent: (String) -> Unit
) {
    Column(modifier = Modifier.fillMaxSize()) {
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
                    onValueChange = onOriginChange,
                    label = { Text("Start Street") },
                    singleLine = true,
                    modifier = Modifier.weight(1f)
                )
                IconButton(onClick = onUseGps) {
                    Icon(Icons.Default.MyLocation, contentDescription = "Use GPS")
                }
                OutlinedButton(onClick = onForcePrefill) {
                    Text("Force Prefill")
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
                Switch(checked = autoOpenOnPlaceClick, onCheckedChange = onToggleAutoOpen)
            }
        }

        Box(modifier = Modifier.weight(1f).fillMaxWidth()) {
            PrivacyGoogleMapsWebView(
                initialUrl = initialUrl,
                onWebViewCreated = onWebViewCreated,
                onProgressChanged = onProgressChanged,
                onUrlChanged = onUrlChanged,
                onExternalMapIntent = onExternalMapIntent
            )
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
                settings.userAgentString =
                    "Mozilla/5.0 (Linux; Android 14; Pixel 7) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Mobile Safari/537.36"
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
                        CookieManager.getInstance().flush()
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
