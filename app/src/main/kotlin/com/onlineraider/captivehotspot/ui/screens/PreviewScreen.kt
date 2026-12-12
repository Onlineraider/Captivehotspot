package com.onlineraider.captivehotspot.ui.screens

import com.onlineraider.captivehotspot.Strings
import android.annotation.SuppressLint
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.MaterialTheme
import com.onlineraider.captivehotspot.ui.components.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.unit.dp
import com.onlineraider.captivehotspot.Ports
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.net.HttpURLConnection
import java.net.URL

/** Shows the portal exactly as a client sees it, starting from the generate_204 probe redirect. */
@SuppressLint("SetJavaScriptEnabled")
@Composable
fun PreviewScreen(serverError: String?, modifier: Modifier = Modifier) {
    var probe by remember { mutableStateOf("Teste generate_204 …") }
    val base = "http://127.0.0.1:${Ports.HTTP}"

    LaunchedEffect(serverError) {
        if (serverError != null) {
            probe = serverError
            return@LaunchedEffect
        }
        probe = withContext(Dispatchers.IO) {
            try {
                val c = URL("$base/generate_204").openConnection() as HttpURLConnection
                c.instanceFollowRedirects = false
                c.connectTimeout = 3000
                c.readTimeout = 3000
                val code = c.responseCode
                val loc = c.getHeaderField("Location")
                c.disconnect()
                if (code in 300..399) Strings.trf("GET /generate_204 → %d Weiterleitung → %s\nGenau das sieht ein noch nicht angemeldeter Client.", code, loc ?: "?") else Strings.trf("GET /generate_204 → %d", code)
            } catch (e: Exception) {
                Strings.trf("Test fehlgeschlagen: %s", e.message ?: "")
            }
        }
    }

    Column(modifier.fillMaxSize().padding(horizontal = 16.dp, vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Card(
            shape = RoundedCornerShape(20.dp),
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerHighest),
            modifier = Modifier.fillMaxWidth(),
        ) {
            Text(probe, Modifier.padding(16.dp), style = MaterialTheme.typography.bodySmall)
        }
        if (serverError == null) {
            AndroidView(
                modifier = Modifier.fillMaxWidth().weight(1f).clip(RoundedCornerShape(20.dp)),
                factory = { ctx ->
                    WebView(ctx).apply {
                        settings.javaScriptEnabled = true
                        settings.domStorageEnabled = true
                        webViewClient = WebViewClient()
                        loadUrl("$base/generate_204")
                    }
                },
                onRelease = { it.destroy() },
            )
        }
    }
}
