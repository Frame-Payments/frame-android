package com.framepayments.frameonboarding.quiltt

import android.view.ViewGroup
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import app.quiltt.connector.QuilttConnector
import app.quiltt.connector.QuilttConnectorConnectConfiguration
import app.quiltt.connector.QuilttConnectorWebView

/**
 * Full-screen Quiltt Connector WebView in connect mode (first-link).
 *
 * Reconnect mode belongs to FRA-8548 and is not presented here.
 *
 * @param session Session from [QuilttConnectorService.sessionToLaunch].
 * @param appLauncherUrl HTTPS App Link for OAuth redirects (merchant-configured).
 * @param onSuccess Connector exited successfully with an optional connection id.
 * @param onDismissed Customer aborted without linking (silent).
 * @param onError Connector reported a failure without a usable connection id.
 */
@Composable
fun QuilttConnectorOverlay(
    session: QuilttSessionToLaunch,
    appLauncherUrl: String = QuilttConnectorService.DEFAULT_APP_LAUNCHER_URL,
    onSuccess: (connectionId: String?) -> Unit,
    onDismissed: () -> Unit,
    onError: (message: String?) -> Unit = { onDismissed() }
) {
    val context = LocalContext.current
    val connector = remember(session.sessionToken, session.connectorId) {
        QuilttConnector(context).also { it.authenticate(session.sessionToken) }
    }
    val webViewHolder = remember { arrayOfNulls<QuilttConnectorWebView>(1) }

    Dialog(
        onDismissRequest = onDismissed,
        properties = DialogProperties(
            usePlatformDefaultWidth = false,
            dismissOnBackPress = true,
            dismissOnClickOutside = false
        )
    ) {
        AndroidView(
            modifier = Modifier.fillMaxSize(),
            factory = { _ ->
                val view: QuilttConnectorWebView = connector.connect(
                    config = QuilttConnectorConnectConfiguration(
                        connectorId = session.connectorId,
                        appLauncherUrl = appLauncherUrl
                    ),
                    onExitSuccess = { metadata -> onSuccess(metadata.connectionId) },
                    onExitAbort = { onDismissed() },
                    onExitError = { metadata ->
                        // Some error exits still include a connection id — treat as success.
                        val id = metadata.connectionId
                        if (!id.isNullOrBlank()) {
                            onSuccess(id)
                        } else {
                            onError(null)
                        }
                    }
                )
                webViewHolder[0] = view
                view.layoutParams = ViewGroup.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.MATCH_PARENT
                )
                view
            }
        )
    }

    DisposableEffect(Unit) {
        onDispose {
            webViewHolder[0]?.destroy()
        }
    }
}
