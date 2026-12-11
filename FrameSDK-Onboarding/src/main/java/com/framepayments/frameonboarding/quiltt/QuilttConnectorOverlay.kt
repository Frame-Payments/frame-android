package com.framepayments.frameonboarding.quiltt

import android.view.ViewGroup
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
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
 * Reconnect mode is not presented here.
 *
 * @param session Session from [QuilttConnectorService.sessionToLaunch].
 * @param appLauncherUrl HTTPS App Link for OAuth redirects (merchant-configured).
 * @param onSuccess Connector exited successfully with an optional connection id.
 * @param onDismissed Customer aborted without linking (silent).
 * @param onError Connector reported a failure (user-visible).
 */
@Composable
fun QuilttConnectorOverlay(
    session: QuilttSessionToLaunch,
    appLauncherUrl: String = QuilttConnectorService.DEFAULT_APP_LAUNCHER_URL,
    onSuccess: (connectionId: String?) -> Unit,
    onDismissed: () -> Unit,
    onError: (message: String?) -> Unit
) {
    val context = LocalContext.current
    val connector = remember(session.sessionToken, session.connectorId) {
        QuilttConnector(context).also { it.authenticate(session.sessionToken) }
    }
    val webViewHolder = remember { arrayOfNulls<QuilttConnectorWebView>(1) }
    val currentOnSuccess = rememberUpdatedState(onSuccess)
    val currentOnDismissed = rememberUpdatedState(onDismissed)
    val currentOnError = rememberUpdatedState(onError)

    Dialog(
        onDismissRequest = { currentOnDismissed.value() },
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
                    onExitSuccess = { metadata -> currentOnSuccess.value(metadata.connectionId) },
                    onExitAbort = { currentOnDismissed.value() },
                    // Match frame-js: Connector errors are failures, not silent cancels or success.
                    onExitError = { currentOnError.value(null) }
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
