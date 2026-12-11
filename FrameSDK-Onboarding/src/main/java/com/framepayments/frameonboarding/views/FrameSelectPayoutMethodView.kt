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
import com.framepayments.framesdk.FrameObjects
import com.framepayments.framesdk.FrameResult
import com.framepayments.framesdk_ui.reusable.refreshesSonarSession
import com.framepayments.framesdk_ui.theme.FrameTheme

/**
 * A standalone "choose a payout account" screen that can be presented outside the onboarding flow.
 *
 * Lists the account's saved ACH payout methods and lets the applicant add a new one.
 *
 * Adding via Plaid or manual entry returns to the list with the payment method selected; Continue
 * elects it as the primary payout destination. Adding via Quiltt stores a pending bank-link id
 * (no client elect); Continue completes with that bank-link id.
 *
 * @param accountId The Frame account ID whose payout method is being selected.
 * @param clientSecret The onboarding-session token (`onb_sess_…`) or payout-session token
 *   (`pyt_sess_…`) minted by your server and handed to your app. Required. While this screen is
 *   presented every request authenticates with this token, scoping it to a single account.
 * @param payoutMethods ACH methods fetched on the host backend. When null, saved banks are loaded
 *   with [clientSecret].
 * @param onResult Called with a [FrameResult] when the screen finishes or is cancelled. On
 *   [FrameResult.Completed] the id is an elected payment-method id or a pending bank-link id
 *   (Quiltt). When null, system Back on the selection screen is left to the host.
 */
@Composable
fun FrameSelectPayoutMethodView(
    accountId: String,
    clientSecret: String,
    payoutMethods: List<FrameObjects.PaymentMethod>? = null,
    onResult: ((FrameResult) -> Unit)? = null
) {
    FrameSelectPayoutMethodView(
        accountId = accountId,
        clientSecret = clientSecret,
        payoutMethods = payoutMethods,
        bankLinkAppLauncherUrl = QuilttConnectorService.DEFAULT_APP_LAUNCHER_URL,
        onResult = onResult
    )
}

/**
 * Standalone select-payout screen with a merchant-hosted Quiltt OAuth App Link.
 *
 * @param accountId The Frame account ID whose payout method is being selected.
 * @param clientSecret The onboarding-session or payout-session token (`onb_sess_…` / `pyt_sess_…`).
 * @param payoutMethods ACH methods fetched on the host backend. When null, saved banks are loaded
 *   with [clientSecret].
 * @param bankLinkAppLauncherUrl HTTPS App Link for Quiltt OAuth redirects.
 * @param onResult Called with a [FrameResult] when the screen finishes or is cancelled.
 */
@Composable
fun FrameSelectPayoutMethodView(
    accountId: String,
    clientSecret: String,
    payoutMethods: List<FrameObjects.PaymentMethod>? = null,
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
    val savedPayoutMethods by viewModel.savedPayoutMethods.collectAsState()
    val userError by viewModel.userErrorMessage.collectAsState()
    val primaryPayoutMethodId by viewModel.primaryPayoutMethodId.collectAsState()
    val isPerformingAction by viewModel.isPerformingAction.collectAsState()
    // Guards against emitting Cancelled on dismiss once a selection has succeeded.
    var didFinish by remember { mutableStateOf(false) }
    var showAddPayout by remember { mutableStateOf(false) }
    // The selection when Add opened; only a different id afterwards means a bank was added.
    var selectedIdWhenAddOpened by remember { mutableStateOf<String?>(null) }

    LaunchedEffect(accountId, clientSecret) {
        viewModel.loadSavedPaymentMethods(payoutMethods)
        viewModel.launchCheckExistingAccount(updateCapabilities = false)
    }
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

    LaunchedEffect(userError) {
        val msg = userError ?: return@LaunchedEffect
        snackbarHostState.showSnackbar(msg)
        viewModel.clearUserErrorMessage()
    }

    LaunchedEffect(
        showAddPayout,
        onboardingData.selectedPayoutMethodId,
        onboardingData.selectedBankLinkId
    ) {
        val id = onboardingData.selectedPayoutMethodId ?: onboardingData.selectedBankLinkId
        if (showAddPayout && id != null && id != selectedIdWhenAddOpened) {
            showAddPayout = false
        }
    }

    fun finish(result: FrameResult) {
        if (didFinish) return
        didFinish = true
        onResult?.invoke(result)
    }

    BackHandler(enabled = showAddPayout || (onResult != null && !didFinish)) {
        when {
            // An election in flight would otherwise be abandoned mid-request.
            isPerformingAction -> Unit
            showAddPayout -> showAddPayout = false
            else -> finish(FrameResult.Cancelled)
        }
    }

    FrameTheme {
        Scaffold(
            modifier = Modifier.refreshesSonarSession(accountId = accountId),
            snackbarHost = { SnackbarHost(snackbarHostState) }
        ) { padding ->
            if (showAddPayout) {
                AddPayoutMethodScreen(
                    viewModel = viewModel,
                    onBack = { if (!isPerformingAction) showAddPayout = false }
                )
            } else {
                SelectPayoutMethodScreen(
                    savedMethods = savedPayoutMethods,
                    selectedId = onboardingData.selectedPayoutMethodId
                        ?: onboardingData.selectedBankLinkId,
                    primaryId = primaryPayoutMethodId,
                    isLoading = isPerformingAction,
                    // Selecting only selects — the flow completes on Continue, so the applicant
                    // can change their mind before committing.
                    onSelect = { id -> viewModel.onPayoutMethodSelected(id) },
                    onAddPayout = {
                        selectedIdWhenAddOpened = onboardingData.selectedPayoutMethodId
                            ?: onboardingData.selectedBankLinkId
                        showAddPayout = true
                    },
                    onBack = { finish(FrameResult.Cancelled) },
                    onContinue = {
                        viewModel.electSelectedPayoutMethod { id -> finish(FrameResult.Completed(id)) }
                    }
                )
            }
        }
    }
}
