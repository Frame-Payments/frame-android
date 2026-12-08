package com.framepayments.frameonboarding.quiltt

import com.framepayments.framesdk.FrameObjects
import com.framepayments.framesdk.NetworkingError
import com.framepayments.framesdk.accounts.AccountResponses
import com.framepayments.framesdk.accounts.AccountsAPI
import com.framepayments.framesdk.banklinks.BankLinkRequests
import com.framepayments.framesdk.banklinks.BankLinksAPI
import com.framepayments.framesdk.paymentmethods.PaymentMethodsAPI
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/** Outcome of a Quiltt Connector bank-link flow (session → connect → create → poll). */
sealed class QuilttConnectorResult {
    /** Bank linked and ACH payment method attached (FRA-8547). */
    data class Success(
        /** Payment method created once attach sets `payment_method_id`. */
        val paymentMethod: FrameObjects.PaymentMethod
    ) : QuilttConnectorResult()

    /** API or networking failure. */
    data class Failure(
        /** Underlying error when available. */
        val error: NetworkingError?,
        /** User-facing copy when [error] is null or opaque. */
        val message: String? = null
    ) : QuilttConnectorResult()

    /** Customer dismissed the Connector without linking. */
    data object Dismissed : QuilttConnectorResult()

    /**
     * Quiltt is flagged off (`422 bank_linking_unavailable`). Callers should fall back to Plaid.
     */
    data object BankLinkingUnavailable : QuilttConnectorResult()
}

/**
 * Session payload the UI needs to open the Quiltt Connector WebView.
 *
 * @property sessionToken Passed to `QuilttConnector.authenticate`.
 * @property connectorId Quiltt connector id for connect / reconnect.
 * @property connectionId When non-null, open reconnect mode (do not create a bank link).
 * @property reconnectBankLinkId Bank-link id to poll after reconnect, when the session was
 *   requested with `?bank_link=`.
 */
data class QuilttSessionToLaunch(
    val sessionToken: String,
    val connectorId: String,
    val connectionId: String?,
    val reconnectBankLinkId: String?
)

/**
 * Manages Quiltt bank-link session, Connector handoff, create, and poll-until-payment-method.
 *
 * ## Open decision (FRA-8536 / FRA-8547)
 *
 * Polls until `payment_method_id` is set (same as frame-js FRA-8537). Until FRA-8547 attach ships,
 * connect can time out on poll. Leave open: poll now vs wait for attach vs soft-pending without
 * electing payout — this service ships polling now.
 *
 * Usage:
 *  1. Call [startSession]. Observe [sessionToLaunch] — when non-null, show the Connector UI.
 *  2. After launching the WebView, call [clearSessionToLaunch].
 *  3. On Connector success, call [handleConnectorSuccess]. On abort, call [onDismissed].
 *  4. Observe [result] for the final outcome (including [QuilttConnectorResult.BankLinkingUnavailable]).
 *
 * @property accountId Frame account that will own the bank link.
 * @property bankLinkId Optional existing bank-link id for reconnect.
 */
class QuilttConnectorService(
    val accountId: String,
    val bankLinkId: String? = null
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
     * Fetches a bank-link session. On `bank_linking_unavailable`, sets
     * [QuilttConnectorResult.BankLinkingUnavailable] so callers can start Plaid.
     */
    suspend fun startSession() {
        if (_isConnecting.value || _sessionToLaunch.value != null) return
        _isConnecting.value = true
        _result.value = null
        val (session, err) = AccountsAPI.createBankLinkSession(accountId, bankLinkId)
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
            connectorId = connectorId,
            connectionId = session.connectionId,
            reconnectBankLinkId = bankLinkId
        )
        // Keep connecting true across the Connector sheet; cleared by success / dismiss.
    }

    /** Clears [sessionToLaunch] so a LaunchedEffect will not re-open the Connector. */
    fun clearSessionToLaunch() {
        _sessionToLaunch.value = null
    }

    /**
     * After Connector `onExitSuccess`, create (or reconnect-poll) the bank link, wait for
     * `payment_method_id`, then load the payment method.
     *
     * @param connectionId Connection id from Connector metadata.
     * @param wasReconnect True when the session had a non-null `connection_id` (reconnect mode).
     * @param reconnectBankLinkId Bank-link id to poll when reconnecting.
     */
    suspend fun handleConnectorSuccess(
        connectionId: String?,
        wasReconnect: Boolean,
        reconnectBankLinkId: String?
    ) {
        _isConnecting.value = true
        try {
            if (connectionId.isNullOrBlank()) {
                _result.value = QuilttConnectorResult.Failure(
                    error = null,
                    message = "Unable to connect bank account. Please try again."
                )
                return
            }

            val bankLinkIdToPoll: String = if (wasReconnect) {
                // Reconnect: no create; poll the same bank link when id is available.
                if (reconnectBankLinkId.isNullOrBlank()) {
                    _result.value = QuilttConnectorResult.Failure(
                        error = null,
                        message = "Bank reconnect succeeded. Please try again once verification finishes."
                    )
                    return
                }
                reconnectBankLinkId
            } else {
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
                val id = created?.id
                if (id.isNullOrBlank()) {
                    _result.value = QuilttConnectorResult.Failure(createErr)
                    return
                }
                id
            }

            // Open decision (FRA-8536): poll until payment_method_id (FRA-8547 attach).
            val (verified, pollErr) = BankLinksAPI.waitForPaymentMethod(bankLinkIdToPoll)
            val paymentMethodId = verified?.paymentMethodId
            if (paymentMethodId.isNullOrBlank()) {
                _result.value = QuilttConnectorResult.Failure(
                    error = pollErr,
                    message = pollErr?.let { null }
                        ?: BankLinksAPI.PAYMENT_METHOD_PENDING_TIMEOUT_MESSAGE
                )
                return
            }

            val (paymentMethod, pmErr) = PaymentMethodsAPI.getPaymentMethodWith(paymentMethodId)
            _result.value = if (paymentMethod != null) {
                QuilttConnectorResult.Success(paymentMethod)
            } else {
                QuilttConnectorResult.Failure(pmErr)
            }
        } finally {
            _isConnecting.value = false
        }
    }

    /** Records dismiss when the customer aborts the Connector UI. */
    fun onDismissed() {
        _isConnecting.value = false
        _result.value = QuilttConnectorResult.Dismissed
    }

    /** Clears [result] after the UI has handled it. */
    fun clearResult() {
        _result.value = null
    }

    /** Shared defaults for Quiltt Connector presentation. */
    companion object {
        /**
         * HTTPS App Link merchants must register for Quiltt OAuth redirects.
         * Override per-app when presenting the Connector (see Quiltt Android docs).
         */
        const val DEFAULT_APP_LAUNCHER_URL: String = "https://framepayments.com/bank-link-return"
    }
}
