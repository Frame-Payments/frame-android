package com.framepayments.frameonboarding.views

import androidx.activity.compose.BackHandler
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import com.framepayments.frameonboarding.classes.OnboardingConfig
import com.framepayments.frameonboarding.quiltt.QuilttConnectorService
import com.framepayments.frameonboarding.viewmodels.FrameOnboardingViewModel
import com.framepayments.framesdk.FrameNetworking
import com.framepayments.framesdk.FrameResult
import com.framepayments.framesdk_ui.reusable.refreshesSonarSession
import com.framepayments.framesdk_ui.theme.FrameTheme

/**
 * A standalone "add a payout bank account" screen that can be presented outside the onboarding flow.
 *
 * Use this when a merchant wants to prompt an existing user to add a payout account at an
 * arbitrary point in their app, rather than as a step inside
 * [com.framepayments.frameonboarding.views.OnboardingContainerView]. The screen offers the same
 * Quiltt Connector bank link (Plaid fallback) and manual routing/account entry used during
 * onboarding.
 *
 * @param accountId The Frame account ID the new payout method is attached to. Required — bank
 *   linking cannot be opened without it.
 * @param clientSecret The onboarding-session token (`onb_sess_…`) or payout-session token
 *   (`pyt_sess_…`) minted by your server and handed to your app. Required. While this screen is
 *   presented every request authenticates with this token, scoping it to a single account.
 * @param onResult Called with a [FrameResult] when the screen finishes or is cancelled. When
 *   null, system Back is left to the host. [FrameResult.Completed.id] is a payment-method id
 *   (Plaid / manual) or a pending bank-link id (Quiltt).
 */
@Composable
fun FrameAddPayoutMethodView(
    accountId: String,
    clientSecret: String,
    onResult: ((FrameResult) -> Unit)? = null
) {
    FrameAddPayoutMethodView(
        accountId = accountId,
        clientSecret = clientSecret,
        bankLinkAppLauncherUrl = QuilttConnectorService.DEFAULT_APP_LAUNCHER_URL,
        onResult = onResult
    )
}

/**
 * Standalone add-payout screen with a merchant-hosted Quiltt OAuth App Link.
 *
 * @param accountId The Frame account ID the new payout method is attached to.
 * @param clientSecret The onboarding-session or payout-session token (`onb_sess_…` / `pyt_sess_…`).
 * @param bankLinkAppLauncherUrl HTTPS App Link for Quiltt OAuth redirects.
 * @param onResult Called with a [FrameResult] when the screen finishes or is cancelled.
 */
@Composable
fun FrameAddPayoutMethodView(
    accountId: String,
    clientSecret: String,
    bankLinkAppLauncherUrl: String,
    onResult: ((FrameResult) -> Unit)? = null
) {
    // Keyed on accountId/clientSecret/launcher: a keyless remember would keep the first VM
    // instance (and its captured OnboardingConfig) across a recomposition that passes a different
    // account, silently continuing to operate on the old one.
    val viewModel = remember(accountId, clientSecret, bankLinkAppLauncherUrl) {
        FrameOnboardingViewModel(
            OnboardingConfig(
                accountId = accountId,
                clientSecret = clientSecret,
                bankLinkAppLauncherUrl = bankLinkAppLauncherUrl
            )
        )
    }
    DisposableEffect(viewModel) { onDispose { viewModel.close() } }
    val snackbarHostState = remember { SnackbarHostState() }
    val onboardingData by viewModel.onboardingData.collectAsState()
    val userError by viewModel.userErrorMessage.collectAsState()
    // Guards against emitting Cancelled on dismiss when an account was already added.
    var didFinish by remember { mutableStateOf(false) }

    fun finishCancelled() {
        if (didFinish) return
        didFinish = true
        onResult?.invoke(FrameResult.Cancelled)
    }

    BackHandler(enabled = onResult != null && !didFinish) { finishCancelled() }

    DisposableEffect(clientSecret) {
        val previous = FrameNetworking.currentOnboardingSessionToken()
        FrameNetworking.beginOnboardingSession(clientSecret)
        onDispose {
            FrameNetworking.endOnboardingSession(clientSecret)
            if (previous != null && previous != clientSecret) {
                FrameNetworking.beginOnboardingSession(previous)
            }
        }
    }

    LaunchedEffect(onboardingData.selectedPayoutMethodId, onboardingData.selectedBankLinkId) {
        val id = onboardingData.selectedPayoutMethodId ?: onboardingData.selectedBankLinkId
        if (id != null && !didFinish) {
            didFinish = true
            onResult?.invoke(FrameResult.Completed(id))
        }
    }

    LaunchedEffect(userError) {
        val msg = userError ?: return@LaunchedEffect
        snackbarHostState.showSnackbar(msg)
        viewModel.clearUserErrorMessage()
    }

    FrameTheme {
        Scaffold(
            modifier = Modifier.refreshesSonarSession(accountId = accountId),
            snackbarHost = { SnackbarHost(snackbarHostState) }
        ) { padding ->
            AddPayoutMethodScreen(
                viewModel = viewModel,
                onBack = { finishCancelled() }
            )
        }
    }
}
