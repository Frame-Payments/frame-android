package com.framepayments.frameonboarding.quiltt

import com.framepayments.framesdk.NetworkingError
import com.framepayments.framesdk.accounts.AccountsAPI
import com.framepayments.framesdk.banklinks.BankLinkObjects
import com.framepayments.framesdk.banklinks.BankLinkRequests
import com.framepayments.framesdk.banklinks.BankLinksAPI
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/** Outcome of a Quiltt Connector first-link flow (session → connect → create). */
sealed class QuilttConnectorResult {
    /**
     * Connector finished and `POST /bank_links` returned a bank link.
     *
     * [bankLink]'s `paymentMethodId` is usually null until the backend attaches the ACH method.
     * Callers continue with the bank-link id; do not client-poll or client-elect.
     */
    data class Success(
        /** Pending or verified bank link from create. */
        val bankLink: BankLinkObjects.BankLink
    ) : QuilttConnectorResult()

    /** API, networking, or Connector failure to surface to the customer. */
    data class Failure(
        /** Underlying error when available. */
        val error: NetworkingError?,
        /** User-facing copy when [error] is null or opaque. */
        val message: String? = null
    ) : QuilttConnectorResult()

    /** Customer dismissed the Connector without linking (silent). */
    data object Dismissed : QuilttConnectorResult()

    /**
     * Quiltt is flagged off (`422 bank_linking_unavailable`). Callers should fall back to Plaid.
     */
    data object BankLinkingUnavailable : QuilttConnectorResult()
}

/**
 * Session payload the UI needs to open the Quiltt Connector WebView in connect mode.
 *
 * @property sessionToken Passed to `QuilttConnector.authenticate`.
 * @property connectorId Quiltt connector id for connect.
 */
data class QuilttSessionToLaunch(
    val sessionToken: String,
    val connectorId: String
)

/**
 * Manages Quiltt first-link: session → Connector (connect mode) → `POST /bank_links`.
 *
 * No client polling and no client elect after create. A pending [BankLinkObjects.BankLink] is
 * enough to continue; the backend attaches the payment method and elects payout when needed.
 * Reconnect (session `connection_id`, skip create) is a separate flow.
 *
 * Usage:
 *  1. Call [startSession]. Observe [sessionToLaunch] — when non-null, show the Connector UI.
 *  2. After launching the WebView, call [clearSessionToLaunch].
 *  3. On Connector success, call [handleConnectorSuccess]. On abort, call [onDismissed].
 *     On Connector error without a connection, call [onConnectorError].
 *  4. Observe [result] for the final outcome (including [QuilttConnectorResult.BankLinkingUnavailable]).
 *
 * @property accountId Frame account that will own the bank link.
 */
class QuilttConnectorService(
    val accountId: String
) {
    private val _sessionToLaunch = MutableStateFlow<QuilttSessionToLaunch?>(null)
    /** Non-null when the UI should present the Quiltt Connector WebView. */
    val sessionToLaunch: StateFlow<QuilttSessionToLaunch?> = _sessionToLaunch.asStateFlow()

    private val _isConnecting = MutableStateFlow(false)
    /** True while a network step or Connector handoff is in flight. */
    val isConnecting: StateFlow<Boolean> = _isConnecting.asStateFlow()

    private val _result = MutableStateFlow<QuilttConnectorResult?>(null)
    /** Final outcome once the flow settles. */
    val result: StateFlow<QuilttConnectorResult?> = _result.asStateFlow()

    /**
     * Fetches a bank-link session for a new link (no `bank_link` query). On
     * `bank_linking_unavailable`, sets [QuilttConnectorResult.BankLinkingUnavailable] so callers
     * can start Plaid.
     */
    suspend fun startSession() {
        if (_isConnecting.value || _sessionToLaunch.value != null) return
        _isConnecting.value = true
        _result.value = null
        // First-link only: omit bank_link so connection_id stays null.
        val (session, err) = AccountsAPI.createBankLinkSession(accountId, bankLinkId = null)
        if (err?.isBankLinkingUnavailable == true) {
            _isConnecting.value = false
            _result.value = QuilttConnectorResult.BankLinkingUnavailable
            return
        }
        val token = session?.sessionToken
        val connectorId = session?.connectorId
        if (token.isNullOrEmpty() || connectorId.isNullOrEmpty()) {
            _isConnecting.value = false
            android.util.Log.w("QuilttConnectorService", "Failed to fetch bank_link_session: $err")
            _result.value = QuilttConnectorResult.Failure(err)
            return
        }
        _sessionToLaunch.value = QuilttSessionToLaunch(
            sessionToken = token,
            connectorId = connectorId
        )
        // Keep connecting true across the Connector sheet; cleared by success / dismiss / error.
    }

    /** Clears [sessionToLaunch] so a LaunchedEffect will not re-open the Connector. */
    fun clearSessionToLaunch() {
        _sessionToLaunch.value = null
    }

    /**
     * After Connector `onExitSuccess`, creates the bank link and continues with the pending id.
     *
     * Does not poll for `payment_method_id` and does not elect payout.
     *
     * @param connectionId Connection id from Connector metadata.
     */
    suspend fun handleConnectorSuccess(connectionId: String?) {
        _isConnecting.value = true
        try {
            if (connectionId.isNullOrBlank()) {
                _result.value = QuilttConnectorResult.Failure(
                    error = null,
                    message = "Unable to connect bank account. Please try again."
                )
                return
            }

            val (created, createErr) = BankLinksAPI.createBankLink(
                BankLinkRequests.CreateBankLinkRequest(
                    account = accountId,
                    connectionId = connectionId
                )
            )
            if (createErr?.isBankLinkingUnavailable == true) {
                _result.value = QuilttConnectorResult.BankLinkingUnavailable
                return
            }
            if (created == null || created.id.isNullOrBlank()) {
                _result.value = QuilttConnectorResult.Failure(createErr)
                return
            }
            _result.value = QuilttConnectorResult.Success(created)
        } finally {
            _isConnecting.value = false
        }
    }

    /** Records dismiss when the customer aborts the Connector UI (silent cancel). */
    fun onDismissed() {
        _isConnecting.value = false
        _result.value = QuilttConnectorResult.Dismissed
    }

    /**
     * Surfaces a Connector failure (distinct from user abort).
     *
     * @param message Optional Connector-provided copy; a generic fallback is used when blank.
     */
    fun onConnectorError(message: String? = null) {
        _isConnecting.value = false
        _result.value = QuilttConnectorResult.Failure(
            error = null,
            message = message?.takeIf { it.isNotBlank() }
                ?: "Unable to connect bank account. Please try again."
        )
    }

    /** Clears [result] after the UI has handled it. */
    fun clearResult() {
        _result.value = null
    }

    /** Shared defaults for Quiltt Connector presentation. */
    companion object {
        /**
         * HTTPS App Link merchants must register for Quiltt OAuth redirects.
         * Override via [com.framepayments.frameonboarding.classes.OnboardingConfig.bankLinkAppLauncherUrl].
         */
        const val DEFAULT_APP_LAUNCHER_URL: String = "https://framepayments.com/bank-link-return"
    }
}
