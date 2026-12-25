package io.github.fractalxg.colmir12

import android.webkit.WebResourceRequest
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView

@Composable
internal fun SearchSources(search: SearchEvidence) {
    val links = LocalUriHandler.current
    Column(Modifier.fillMaxWidth().padding(top = 12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        HorizontalDivider()
        Text(when {
            !search.used -> "Resposta sem consulta à web"
            search.sources.isEmpty() -> "Busca realizada sem referências verificáveis"
            else -> "Fontes da pesquisa"
        }, style = MaterialTheme.typography.labelLarge, color = RingPalette.muted)
        for (source in search.sources) {
            TextButton({ links.openUri(source.uri) }) { Text(source.title) }
        }
        // Render Google's supplied search suggestions unchanged, with no script or local file access.
        search.suggestions?.let { html ->
            AndroidView(
                modifier = Modifier.fillMaxWidth().heightIn(min = 56.dp),
                factory = { context ->
                    WebView(context).apply {
                        settings.apply {
                            javaScriptEnabled = false
                            allowFileAccess = false
                            allowContentAccess = false
                            blockNetworkLoads = true
                            domStorageEnabled = false
                        }
                        webViewClient = object : WebViewClient() {
                            override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean {
                                val url = request.url.toString()
                                if (request.isForMainFrame && request.hasGesture() && safeWebLink(url)) links.openUri(url)
                                return true
                            }
                        }
                        loadDataWithBaseURL(null, html, "text/html", "UTF-8", null)
                    }
                },
                onRelease = { it.destroy() }
            )
        }
    }
}
