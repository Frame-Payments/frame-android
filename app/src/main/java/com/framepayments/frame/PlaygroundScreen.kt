package com.framepayments.frame

import android.app.Activity
import android.app.Application
import android.content.Intent
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.BottomSheetDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import kotlinx.coroutines.launch
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.viewmodel.compose.viewModel
import com.framepayments.frameonboarding.classes.Capabilities
import com.framepayments.frameonboarding.classes.OnboardingResult
import com.framepayments.frameonboarding.views.FrameAddPaymentMethodView
import com.framepayments.frameonboarding.views.FrameAddPayoutMethodView
import com.framepayments.frameonboarding.views.FrameSelectPayoutMethodView
import com.framepayments.frameonboarding.views.OnboardingContainerView
import com.framepayments.frameonboarding.classes.OnboardingConfig
import com.framepayments.frameonboarding.quiltt.QuilttConnectorOverlay
import com.framepayments.framesdk.FrameResult
import com.framepayments.framesdk_ui.buttons.FrameGooglePayButton
import com.plaid.link.FastOpenPlaidLink
import com.plaid.link.Plaid
import com.plaid.link.PlaidHandler
import com.plaid.link.configuration.LinkTokenConfiguration
import com.plaid.link.result.LinkExit
import com.plaid.link.result.LinkSuccess
import com.withpersona.sdk2.inquiry.Inquiry

/** Which standalone entry-point view to launch, acting on [ContentViewModel.accountId]. */
private enum class StandaloneView {
    ADD_PAYMENT_METHOD, ADD_PAYOUT_METHOD, SELECT_PAYOUT_METHOD
}

/** Stand-in withdrawable balance for the example payout. The SDK does not fetch balance. */
private const val examplePayoutAvailableCents = 5_000

private data class DemoResultMessage(val title: String, val body: String)

/** Renders a [FrameResult] as a title/body pair for [DemoResultMessage], matching the FrameExample-iOS pattern. */
private fun FrameResult.toDemoMessage(title: String): DemoResultMessage = when (this) {
    is FrameResult.Completed -> DemoResultMessage(title, "Completed: $id")
    is FrameResult.Cancelled -> DemoResultMessage(title, "Cancelled")
    is FrameResult.Failed -> DemoResultMessage(title, "Failed: ${error.message}")
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PlaygroundScreen(
    viewModel: ContentViewModel = viewModel()
) {
    val onboardingMintState by viewModel.onboardingMintState.collectAsState()
    val accountId by viewModel.accountId.collectAsState()
    val plaidService by viewModel.plaidService.collectAsState()
    val demoAlert by viewModel.demoAlert.collectAsState()
    val personaInquiryToLaunch by viewModel.personaInquiryToLaunch.collectAsState()
    val isVerifyingIdentity by viewModel.isVerifyingIdentity.collectAsState()
    val plaidToken by remember(plaidService) {
        plaidService?.linkToken ?: kotlinx.coroutines.flow.MutableStateFlow(null)
    }.collectAsState()
    val isConnectingPlaid by remember(plaidService) {
        plaidService?.isConnecting ?: kotlinx.coroutines.flow.MutableStateFlow(false)
    }.collectAsState()
    val quilttSession by viewModel.quilttSessionToLaunch.collectAsState()
    val isConnectingBank by viewModel.isConnectingBank.collectAsState()
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val application = context.applicationContext as Application
    var showOnboarding by remember { mutableStateOf(false) }
    // Which standalone entry-point demo to launch, acting on viewModel.accountId.
    var pendingStandaloneView by remember { mutableStateOf<StandaloneView?>(null) }
    var demoResultMessage by remember { mutableStateOf<DemoResultMessage?>(null) }
    var isMintingCheckout by remember { mutableStateOf(false) }
    var isMintingPayout by remember { mutableStateOf(false) }

    val depositLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) { result ->
        result.data?.getStringExtra("accountId")?.takeIf { it.isNotBlank() }?.let(viewModel::setAccountId)
    }

    val payoutLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) { result ->
        result.data?.getStringExtra("accountId")?.takeIf { it.isNotBlank() }?.let(viewModel::setAccountId)
        val transferId = result.data?.getStringExtra("transferId")
        demoResultMessage = when {
            result.resultCode == Activity.RESULT_OK && transferId != null ->
                DemoResultMessage("Payout", "Completed: $transferId")
            else -> DemoResultMessage("Payout", "Cancelled")
        }
    }

    val plaidLauncher = rememberLauncherForActivityResult(FastOpenPlaidLink()) { result ->
        when (result) {
            is LinkSuccess -> {
                val plaidAccount = result.metadata.accounts.firstOrNull()
                viewModel.handlePlaidSuccess(
                    publicToken = result.publicToken,
                    plaidAccountId = plaidAccount?.id ?: "",
                    institutionName = result.metadata.institution?.name,
                    subtype = plaidAccount?.subtype?.json
                )
            }
            is LinkExit -> {
                result.error?.let { err ->
                    android.util.Log.w(
                        "Plaid",
                        "Exit error: code=${err.errorCode}, message='${err.displayMessage}'"
                    )
                }
                viewModel.onPlaidDismissed()
            }
            else -> viewModel.onPlaidDismissed()
        }
    }

    val personaLauncher = rememberLauncherForActivityResult(Inquiry.Contract(context)) { response ->
        viewModel.onPersonaInquiryResult(response)
    }

    LaunchedEffect(personaInquiryToLaunch) {
        personaInquiryToLaunch?.let { inquiry ->
            viewModel.launchPendingPersonaInquiry(personaLauncher)
        }
    }

    LaunchedEffect(plaidToken) {
        plaidToken?.let { token ->
            plaidService?.clearLinkToken()
            val configuration = LinkTokenConfiguration.Builder()
                .token(token)
                .build()
            val handler: PlaidHandler = Plaid.create(application, configuration)
            plaidLauncher.launch(handler)
        }
    }

    quilttSession?.let { session ->
        QuilttConnectorOverlay(
            session = session,
            onSuccess = { connectionId ->
                val wasReconnect = !session.connectionId.isNullOrBlank()
                viewModel.clearQuilttSessionToLaunch()
                viewModel.handleQuilttSuccess(
                    connectionId = connectionId,
                    wasReconnect = wasReconnect,
                    reconnectBankLinkId = session.reconnectBankLinkId
                )
            },
            onDismissed = {
                viewModel.onQuilttDismissed()
            }
        )
    }

    if (showOnboarding) {
        val dismissOnboarding = {
            showOnboarding = false
            // Clear the minted token so the next launch mints a fresh one.
            viewModel.clearOnboardingClientSecret()
        }
        val onboardingSheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
        val customTheme = rememberDemoTheme()
        ModalBottomSheet(
            onDismissRequest = dismissOnboarding,
            sheetState = onboardingSheetState,
            // Match ProgressIndicator so teal continues through the drag-handle region.
            containerColor = customTheme.colors.onboardingHeaderBackground,
            dragHandle = {
                BottomSheetDefaults.DragHandle(
                    color = Color.White.copy(alpha = 0.45f)
                )
            },
        ) {
            // Fills the sheet so the multi-step flow gets the height it expects; without it the
            // sheet wraps its content and each step resizes the sheet as the user advances.
            Box(modifier = Modifier.fillMaxSize()) {
                // Wait for the onboarding-session token to be minted before launching the flow.
                // Rendering OnboardingContainerView with a null clientSecret would start onboarding
                // requests (e.g. the ToS token) before beginOnboardingSession runs, leaving those
                // early requests unscoped to the account. Gating on the minted token guarantees the
                // session is active before the first call.
                when (val mintState = onboardingMintState) {
                    is OnboardingMintState.Loading, OnboardingMintState.Idle -> {
                        Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                            CircularProgressIndicator(color = Color.White)
                        }
                    }
                    is OnboardingMintState.Error -> {
                        // Minting failed — show why and let the user retry or back out, instead of
                        // spinning forever on the gate above.
                        Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                            Column(
                                modifier = Modifier.padding(24.dp),
                                horizontalAlignment = Alignment.CenterHorizontally
                            ) {
                                Text(
                                    text = "Couldn't start onboarding",
                                    style = MaterialTheme.typography.titleMedium,
                                    fontWeight = FontWeight.Bold,
                                    color = Color.White
                                )
                                Spacer(modifier = Modifier.height(8.dp))
                                Text(
                                    text = mintState.message,
                                    style = MaterialTheme.typography.bodyMedium,
                                    textAlign = TextAlign.Center,
                                    color = Color.White.copy(alpha = 0.85f)
                                )
                                Spacer(modifier = Modifier.height(24.dp))
                                Button(onClick = {
                                    if (mintState.business) viewModel.mintBusinessOnboarding()
                                    else viewModel.mintOnboardingClientSecret(accountId)
                                }) {
                                    Text("Retry")
                                }
                                Spacer(modifier = Modifier.height(8.dp))
                                TextButton(onClick = dismissOnboarding) {
                                    Text("Cancel", color = Color.White)
                                }
                            }
                        }
                    }
                    is OnboardingMintState.Ready -> {
                        // Demo: show how a host app overrides the SDK theme. The override is shared
                        // with CartTestActivity / CheckoutActivity so onboarding, cart, and checkout
                        // all render with the same custom branding while running the playground.
                        OnboardingContainerView(
                            config = OnboardingConfig(
                                // The clientSecret is scoped to the account it was minted for (see
                                // mintOnboardingClientSecret) — accountId must be passed too, or onboarding
                                // creates a brand-new account the session was never scoped to, and every
                                // request after that gets PII-gated (profile withheld, prefill silently fails).
                                accountId = mintState.accountId,
                                clientSecret = mintState.clientSecret,
                                accountType = mintState.accountType,
                                requiredCapabilities = listOf(
                                    Capabilities.KYC_PREFILL,
                                    Capabilities.AGE_VERIFICATION,
                                    Capabilities.PHONE_VERIFICATION
                                ),
                                theme = customTheme
                            ),
                            onResult = { result ->
                                dismissOnboarding()
                                when (result) {
                                    is OnboardingResult.Completed -> {
                                        // Matches FrameExample-iOS's onResult handler: the account onboarding
                                        // just resolved becomes the account every other demo acts on next.
                                        result.accountId?.let(viewModel::setAccountId)
                                        demoResultMessage = DemoResultMessage("Onboarding", "Completed: ${result.paymentMethodId}")
                                    }
                                    is OnboardingResult.FinishedUnverified -> {
                                        // The flow ran to the end but the applicant isn't verified — still worth
                                        // surfacing rather than treating it the same as a full success. The
                                        // account still exists and is still what follow-up demos should use.
                                        result.accountId?.let(viewModel::setAccountId)
                                        demoResultMessage = DemoResultMessage("Onboarding", "Finished unverified: ${result.outcome}")
                                    }
                                    is OnboardingResult.Cancelled -> Unit
                                    is OnboardingResult.Failed ->
                                        demoResultMessage = DemoResultMessage("Onboarding", "Failed: ${result.message}")
                                }
                            }
                        )
                    }
                }
            }
        }
    }

    val standaloneView = pendingStandaloneView
    if (standaloneView != null) {
        val standaloneSheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
        ModalBottomSheet(
            onDismissRequest = {
                pendingStandaloneView = null
                viewModel.clearOnboardingClientSecret()
            },
            sheetState = standaloneSheetState
        ) {
            // Fills the sheet so these flows get the height they expect; without it the sheet
            // wraps its content and resizes as the user advances.
            Box(modifier = Modifier.fillMaxSize()) {
                val dismissStandalone = {
                    pendingStandaloneView = null
                    viewModel.clearOnboardingClientSecret()
                }
                when (val mintState = onboardingMintState) {
                    is OnboardingMintState.Loading, OnboardingMintState.Idle -> {
                        Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                            CircularProgressIndicator()
                        }
                    }
                    is OnboardingMintState.Error -> {
                        Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                            Column(
                                modifier = Modifier.padding(24.dp),
                                horizontalAlignment = Alignment.CenterHorizontally
                            ) {
                                Text(
                                    text = "Couldn't start",
                                    style = MaterialTheme.typography.titleMedium,
                                    fontWeight = FontWeight.Bold
                                )
                                Spacer(modifier = Modifier.height(8.dp))
                                Text(
                                    text = mintState.message,
                                    style = MaterialTheme.typography.bodyMedium,
                                    textAlign = TextAlign.Center
                                )
                                Spacer(modifier = Modifier.height(24.dp))
                                Button(onClick = { viewModel.mintOnboardingClientSecret(accountId) }) {
                                    Text("Retry")
                                }
                                Spacer(modifier = Modifier.height(8.dp))
                                TextButton(onClick = dismissStandalone) { Text("Cancel") }
                            }
                        }
                    }
                    is OnboardingMintState.Ready -> {
                        val finish = { message: DemoResultMessage ->
                            dismissStandalone()
                            demoResultMessage = message
                        }
                        when (standaloneView) {
                            StandaloneView.ADD_PAYMENT_METHOD -> FrameAddPaymentMethodView(
                                accountId = mintState.accountId,
                                clientSecret = mintState.clientSecret,
                                onResult = { finish(it.toDemoMessage("Add Payment Method")) }
                            )
                            StandaloneView.ADD_PAYOUT_METHOD -> FrameAddPayoutMethodView(
                                accountId = mintState.accountId,
                                clientSecret = mintState.clientSecret,
                                onResult = { finish(it.toDemoMessage("Add Payout Method")) }
                            )
                            StandaloneView.SELECT_PAYOUT_METHOD -> FrameSelectPayoutMethodView(
                                accountId = mintState.accountId,
                                clientSecret = mintState.clientSecret,
                                onResult = { finish(it.toDemoMessage("Select Payout Method")) }
                            )
                        }
                    }
                }
            }
        }
    }

    Scaffold(modifier = Modifier.fillMaxSize()) { padding ->
        // Do not use fillMaxSize() with verticalScroll() on the same node — it can measure
        // unbounded height (Int.MAX_VALUE) and crash Scaffold layout.
        Column(
            modifier = Modifier
                .padding(padding)
                .padding(16.dp)
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
        ) {
            Text(
                text = "Frame Payments\nSDK Playground",
                style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.SemiBold,
                textAlign = TextAlign.Center,
                modifier = Modifier.fillMaxWidth()
            )
            Spacer(modifier = Modifier.height(8.dp))
            Text(
                text = "Tap a button below to exercise the SDK after you have entered your API key!",
                style = MaterialTheme.typography.bodyMedium,
                textAlign = TextAlign.Center,
                modifier = Modifier.fillMaxWidth()
            )
            Spacer(modifier = Modifier.height(24.dp))

            if (accountId.isNotBlank()) {
                // Matches FrameExample-iOS's Apple Pay button placement: the wallet button leads,
                // ahead of the rest of the demo actions. Visibility of the button itself is gated
                // by Google Pay device/config readiness. Keyed on accountId so configure() (which
                // re-checks readiness over the network) only re-runs when the account actually
                // changes, not on every unrelated recomposition of this screen.
                key(accountId) {
                    AndroidView(
                        factory = { ctx ->
                            FrameGooglePayButton(ctx).apply {
                                configure(
                                    amountCents = 35000,
                                    owner = FrameGooglePayButton.Owner.Account(accountId),
                                    onResult = { result ->
                                        when (result) {
                                            is FrameGooglePayButton.Result.Success ->
                                                demoResultMessage = DemoResultMessage("Google Pay", "Completed: ${result.id}")
                                            is FrameGooglePayButton.Result.Failure ->
                                                demoResultMessage = DemoResultMessage("Google Pay", "Failed: ${result.message}")
                                            is FrameGooglePayButton.Result.Cancelled -> Unit
                                            is FrameGooglePayButton.Result.PaymentMethodCreated -> Unit
                                        }
                                    }
                                )
                            }
                        },
                        modifier = Modifier.fillMaxWidth()
                    )
                    Spacer(modifier = Modifier.height(8.dp))
                }
            }
            PlaygroundButton(
                text = if (isMintingCheckout) "Opening Checkout…" else "Checkout",
                enabled = !isMintingCheckout,
            ) {
                if (isMintingCheckout) return@PlaygroundButton
                isMintingCheckout = true
                scope.launch {
                    try {
                        val secret = viewModel.mintCheckoutClientSecret(
                            accountId,
                            amountCents = CartTestActivity.lockedAmountCents,
                        )
                        if (secret != null) {
                            val intent = Intent(context, CartTestActivity::class.java).apply {
                                putExtra("accountId", viewModel.accountId.value)
                                putExtra("checkoutClientSecret", secret.clientSecret)
                                putExtra("checkoutClientSecretExpiresAt", secret.expiresAt)
                                secret.amountCents?.let { putExtra("checkoutAmountCents", it) }
                                secret.amountCurrency?.let { putExtra("checkoutAmountCurrency", it) }
                            }
                            context.startActivity(intent)
                        }
                    } finally {
                        isMintingCheckout = false
                    }
                }
            }
            PlaygroundButton(text = "Deposit Funds") {
                depositLauncher.launch(
                    Intent(context, DepositActivity::class.java).apply {
                        putExtra("accountId", accountId)
                    }
                )
            }
            PlaygroundButton(
                text = if (isMintingPayout) "Opening Payout…" else "Initiate Payout",
                enabled = !isMintingPayout,
            ) {
                if (isMintingPayout) return@PlaygroundButton
                isMintingPayout = true
                scope.launch {
                    try {
                        val secret = viewModel.mintPayoutClientSecret(
                            accountId,
                            amountCents = examplePayoutAvailableCents,
                        )
                        if (secret != null) {
                            payoutLauncher.launch(
                                Intent(context, PayoutActivity::class.java).apply {
                                    putExtra("accountId", viewModel.accountId.value)
                                    putExtra("payoutClientSecret", secret.clientSecret)
                                    putExtra("payoutClientSecretExpiresAt", secret.expiresAt)
                                    putExtra("payoutAmountCents", secret.amountCents)
                                    putExtra("payoutAmountCurrency", secret.amountCurrency)
                                }
                            )
                        }
                    } finally {
                        isMintingPayout = false
                    }
                }
            }
            PlaygroundButton(text = "Show Onboarding Flow") {
                // Example app has no backend. Production apps mint POST /v1/onboarding_sessions
                // on their server with sk_ and pass the client secret in.
                viewModel.mintOnboardingClientSecret(accountId)
                showOnboarding = true
            }
            PlaygroundButton(text = "Show Business Onboarding") {
                viewModel.mintBusinessOnboarding()
                showOnboarding = true
            }
            PlaygroundButton(
                text = when {
                    isConnectingBank || isConnectingPlaid -> "Connecting bank…"
                    else -> "Test Bank Link (Quiltt / Plaid)"
                },
                enabled = !isConnectingBank && !isConnectingPlaid,
                onClick = { viewModel.startBankLink() }
            )
            PlaygroundButton(
                text = if (isVerifyingIdentity) "Verifying Identity…" else "Test Identity Verification",
                enabled = !isVerifyingIdentity,
                onClick = { viewModel.startIdentityVerification() }
            )
            PlaygroundButton(text = "Add Payment Method (standalone)") {
                // Example app has no backend. Production apps mint POST /v1/onboarding_sessions
                // on their server with sk_ and pass the client secret in.
                viewModel.mintOnboardingClientSecret(accountId)
                pendingStandaloneView = StandaloneView.ADD_PAYMENT_METHOD
            }
            PlaygroundButton(text = "Add Payout Method (standalone)") {
                // Example app has no backend. Production apps mint POST /v1/onboarding_sessions
                // on their server with sk_ and pass the client secret in.
                viewModel.mintOnboardingClientSecret(accountId)
                pendingStandaloneView = StandaloneView.ADD_PAYOUT_METHOD
            }
            PlaygroundButton(text = "Select Payout Method (standalone)") {
                // Example app has no backend. Production apps mint POST /v1/onboarding_sessions
                // on their server with sk_ and pass the client secret in.
                viewModel.mintOnboardingClientSecret(accountId)
                pendingStandaloneView = StandaloneView.SELECT_PAYOUT_METHOD
            }
        }
    }

    demoAlert?.let { message ->
        AlertDialog(
            onDismissRequest = { viewModel.clearDemoAlert() },
            title = { Text(message.title) },
            text = { Text(message.body) },
            confirmButton = {
                TextButton(onClick = { viewModel.clearDemoAlert() }) { Text("OK") }
            }
        )
    }

    demoResultMessage?.let { message ->
        AlertDialog(
            onDismissRequest = { demoResultMessage = null },
            title = { Text(message.title) },
            text = { Text(message.body) },
            confirmButton = {
                TextButton(onClick = { demoResultMessage = null }) { Text("OK") }
            }
        )
    }
}

@Composable
private fun PlaygroundButton(
    text: String,
    enabled: Boolean = true,
    onClick: () -> Unit
) {
    Button(
        onClick = onClick,
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 4.dp),
        enabled = enabled,
        colors = ButtonDefaults.buttonColors(
            disabledContainerColor = ButtonDefaults.buttonColors().containerColor.copy(alpha = 0.3f),
            disabledContentColor = ButtonDefaults.buttonColors().contentColor.copy(alpha = 0.7f)
        )
    ) {
        Text(text = text, style = MaterialTheme.typography.titleSmall)
    }
}
