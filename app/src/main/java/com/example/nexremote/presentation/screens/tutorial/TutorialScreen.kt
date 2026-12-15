package com.example.nexremote.presentation.screens.tutorial

import android.annotation.SuppressLint
import android.graphics.Color as AndroidColor
import android.net.Uri
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Replay
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.webkit.WebViewAssetLoader
import com.example.nexremote.presentation.theme.NexSpacing
import java.io.ByteArrayInputStream

internal object TutorialWebPolicy {
  const val ENTRY_URL = "https://appassets.androidplatform.net/assets/tutorial/index.html"
  val ALLOWED_HOSTS = setOf("appassets.androidplatform.net", "cdnjs.cloudflare.com")

  fun isAllowedHost(uri: Uri?): Boolean {
    val host = uri?.host?.lowercase() ?: return false
    return host in ALLOWED_HOSTS
  }

  fun isCloseAction(uri: Uri?): Boolean {
    return uri?.host?.equals("appassets.androidplatform.net", ignoreCase = true) == true &&
      uri.path?.endsWith("/close") == true
  }
}

@SuppressLint("SetJavaScriptEnabled")
@Composable
fun TutorialScreen(
  onBackClick: () -> Unit,
  modifier: Modifier = Modifier,
  onReplayGuideClick: () -> Unit = {},
) {
  val context = LocalContext.current
  val lifecycleOwner = LocalLifecycleOwner.current
  val latestOnBack by rememberUpdatedState(onBackClick)
  var webViewRef by remember { mutableStateOf<WebView?>(null) }

  BackHandler {
    latestOnBack()
  }

  DisposableEffect(lifecycleOwner) {
    val observer =
      LifecycleEventObserver { _, event ->
        when (event) {
          Lifecycle.Event.ON_PAUSE -> webViewRef?.onPause()
          Lifecycle.Event.ON_RESUME -> webViewRef?.onResume()
          else -> Unit
        }
      }
    lifecycleOwner.lifecycle.addObserver(observer)
    onDispose {
      lifecycleOwner.lifecycle.removeObserver(observer)
    }
  }

  val assetLoader =
    remember(context) {
      WebViewAssetLoader.Builder()
        .addPathHandler("/assets/", WebViewAssetLoader.AssetsPathHandler(context))
        .build()
    }

  Column(
    modifier =
      modifier
        .fillMaxSize()
        .background(MaterialTheme.colorScheme.background),
  ) {
    // Minimal top bar containing only the close/back arrow
    Row(
      modifier = Modifier.fillMaxWidth().padding(horizontal = NexSpacing.xs, vertical = NexSpacing.xs),
      verticalAlignment = Alignment.CenterVertically,
    ) {
      IconButton(
        onClick = { latestOnBack() },
        modifier = Modifier.minimumInteractiveComponentSize().testTag("tutorial_back_button"),
      ) {
        Icon(
          imageVector = Icons.AutoMirrored.Rounded.ArrowBack,
          contentDescription = "Close tutorial",
          tint = MaterialTheme.colorScheme.onBackground,
        )
      }
    }

    Box(modifier = Modifier.weight(1f).fillMaxWidth()) {
      AndroidView(
        factory = { ctx ->
          WebView(ctx).apply {
            setBackgroundColor(AndroidColor.TRANSPARENT)
            settings.apply {
              javaScriptEnabled = true
              domStorageEnabled = true
              allowFileAccess = false
              allowContentAccess = false
              mixedContentMode = WebSettings.MIXED_CONTENT_NEVER_ALLOW
              @Suppress("DEPRECATION")
              allowFileAccessFromFileURLs = false
              @Suppress("DEPRECATION")
              allowUniversalAccessFromFileURLs = false
            }
            webViewClient =
              object : WebViewClient() {
                override fun shouldOverrideUrlLoading(
                  view: WebView?,
                  request: WebResourceRequest?,
                ): Boolean {
                  val uri = request?.url
                  if (TutorialWebPolicy.isCloseAction(uri)) {
                    view?.post { latestOnBack() }
                    return true
                  }
                  if (!TutorialWebPolicy.isAllowedHost(uri)) {
                    return true
                  }
                  return false
                }

                override fun shouldInterceptRequest(
                  view: WebView?,
                  request: WebResourceRequest?,
                ): WebResourceResponse? {
                  val uri = request?.url
                  if (!TutorialWebPolicy.isAllowedHost(uri)) {
                    return WebResourceResponse(
                      "text/plain",
                      "utf-8",
                      ByteArrayInputStream(ByteArray(0)),
                    )
                  }
                  if (uri?.host?.equals("appassets.androidplatform.net", ignoreCase = true) == true) {
                    return assetLoader.shouldInterceptRequest(uri)
                  }
                  return null
                }
              }
            webViewRef = this
            loadUrl(TutorialWebPolicy.ENTRY_URL)
          }
        },
        onRelease = { webView ->
          if (webViewRef === webView) {
            webViewRef = null
          }
          webView.stopLoading()
          webView.onPause()
          webView.destroy()
        },
        modifier = Modifier.fillMaxSize().testTag("tutorial_webview"),
      )
    }

    Row(
      modifier =
        Modifier
          .fillMaxWidth()
          .background(MaterialTheme.colorScheme.surface)
          .padding(horizontal = NexSpacing.md, vertical = NexSpacing.xs),
      horizontalArrangement = Arrangement.Center,
      verticalAlignment = Alignment.CenterVertically,
    ) {
      OutlinedButton(
        onClick = onReplayGuideClick,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.45f)),
        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp),
        modifier =
          Modifier
            .minimumInteractiveComponentSize()
            .testTag("tutorial_replay_guide_button"),
      ) {
        Icon(
          imageVector = Icons.Rounded.Replay,
          contentDescription = null,
          tint = MaterialTheme.colorScheme.primary,
          modifier = Modifier.size(16.dp),
        )
        Spacer(modifier = Modifier.width(8.dp))
        Text(
          text = "গাইড আবার দেখুন",
          style = MaterialTheme.typography.labelLarge,
          color = MaterialTheme.colorScheme.primary,
        )
      }
    }
  }
}
