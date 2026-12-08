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
import app.quiltt.connector.QuilttConnectorReconnectConfiguration
import app.quiltt.connector.QuilttConnectorWebView

/**
 * Full-screen Quiltt Connector WebView presented as a dialog.
 *
 * @param session Session from [QuilttConnectorService.sessionToLaunch].
 * @param appLauncherUrl HTTPS App Link for OAuth redirects (merchant-configured).
 * @param onSuccess Connector exited successfully with an optional connection id.
 * @param onDismissed Customer aborted or the Connector errored without a connection.
 */
@Composable
fun QuilttConnectorOverlay(
    session: QuilttSessionToLaunch,
    appLauncherUrl: String = QuilttConnectorService.DEFAULT_APP_LAUNCHER_URL,
    onSuccess: (connectionId: String?) -> Unit,
    onDismissed: () -> Unit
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
                val settleSuccess: (String?) -> Unit = { connectionId ->
                    onSuccess(connectionId)
                }
                val settleDismiss: () -> Unit = { onDismissed() }

                val view: QuilttConnectorWebView = if (!session.connectionId.isNullOrBlank()) {
                    connector.reconnect(
                        config = QuilttConnectorReconnectConfiguration(
                            connectorId = session.connectorId,
                            appLauncherUrl = appLauncherUrl,
                            connectionId = session.connectionId
                        ),
                        onExitSuccess = { metadata -> settleSuccess(metadata.connectionId) },
                        onExitAbort = { settleDismiss() },
                        onExitError = { metadata ->
                            // A reconnect can still succeed with a connection id on some errors.
                            val id = metadata.connectionId
                            if (!id.isNullOrBlank()) settleSuccess(id) else settleDismiss()
                        }
                    )
                } else {
                    connector.connect(
                        config = QuilttConnectorConnectConfiguration(
                            connectorId = session.connectorId,
                            appLauncherUrl = appLauncherUrl
                        ),
                        onExitSuccess = { metadata -> settleSuccess(metadata.connectionId) },
                        onExitAbort = { settleDismiss() },
                        onExitError = { metadata ->
                            val id = metadata.connectionId
                            if (!id.isNullOrBlank()) settleSuccess(id) else settleDismiss()
                        }
                    )
                }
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
