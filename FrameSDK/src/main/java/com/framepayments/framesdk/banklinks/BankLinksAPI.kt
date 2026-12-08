package com.framepayments.framesdk.banklinks

import com.framepayments.framesdk.FrameNetworking
import com.framepayments.framesdk.NetworkingError
import kotlinx.coroutines.delay

/**
 * Creates and retrieves bank links for Quiltt Connector flows.
 *
 * Auth: default bearer (secret key, `onb_sess_`, or `pyt_sess_`). A publishable key is rejected.
 *
 * ## Open decision (FRA-8536 / FRA-8547)
 *
 * `POST /v1/bank_links` returns a pending bank link with [BankLinkObjects.BankLink.paymentMethodId]
 * null. FRA-8547 (GrailPay attach) is what sets that field. Same approach as frame-js (FRA-8537):
 * [waitForPaymentMethod] polls until it is set (timeout + clear error). Until attach ships (or the
 * backend changes), Quiltt connect will time out on poll where attach is not live.
 *
 * Leave open: ship polling now vs wait for attach vs soft-pending without electing payout.
 * This SDK ships polling now (matching frame-js).
 */
object BankLinksAPI {

    /**
     * Records a bank the account linked, from the connection id the Connector returns on exit.
     *
     * Returns a pending bank link with no payment method yet. Poll with [waitForPaymentMethod]
     * (or [getBankLinkWith]) until [BankLinkObjects.BankLink.paymentMethodId] is set.
     *
     * When the feature flag is off the API returns `422` with `code: bank_linking_unavailable`.
     * Callers should fall back to Plaid — see [NetworkingError.isBankLinkingUnavailable].
     *
     * @param request Account id and Connector connection id.
     * @return A pair of the created [BankLinkObjects.BankLink] and any [NetworkingError].
     */
    suspend fun createBankLink(
        request: BankLinkRequests.CreateBankLinkRequest
    ): Pair<BankLinkObjects.BankLink?, NetworkingError?> {
        val endpoint = BankLinkEndpoints.CreateBankLink
        val (data, error) = FrameNetworking.performDataTaskWithRequest(endpoint, request)
        if (error != null) return Pair(null, error)
        return Pair(data?.let { FrameNetworking.parseResponse<BankLinkObjects.BankLink>(it) }, null)
    }

    /**
     * Retrieves a bank link by id.
     *
     * @param bankLinkId The bank-link identifier.
     * @return A pair of the [BankLinkObjects.BankLink] and any [NetworkingError].
     */
    suspend fun getBankLinkWith(bankLinkId: String): Pair<BankLinkObjects.BankLink?, NetworkingError?> {
        if (bankLinkId.isEmpty()) return Pair(null, null)
        val endpoint = BankLinkEndpoints.GetBankLinkWith(bankLinkId)
        val (data, error) = FrameNetworking.performDataTask(endpoint)
        if (error != null) return Pair(null, error)
        return Pair(data?.let { FrameNetworking.parseResponse<BankLinkObjects.BankLink>(it) }, null)
    }

    /**
     * Alias of [getBankLinkWith] matching frame-node `BankLinksAPI.retrieve`.
     *
     * @param bankLinkId The bank-link identifier.
     * @return A pair of the [BankLinkObjects.BankLink] and any [NetworkingError].
     */
    suspend fun retrieve(bankLinkId: String): Pair<BankLinkObjects.BankLink?, NetworkingError?> =
        getBankLinkWith(bankLinkId)

    /**
     * Polls [getBankLinkWith] until [BankLinkObjects.BankLink.paymentMethodId] is set, or until
     * [timeoutMs] elapses.
     *
     * Open decision (FRA-8536): until FRA-8547 attach is live, this times out in environments
     * where verification does not create a payment method. Callers should surface a clear error
     * (see the default message) rather than treating a pending link as electable.
     *
     * @param bankLinkId The bank-link identifier returned by [createBankLink].
     * @param timeoutMs Max time to wait. Default 60s.
     * @param intervalMs Delay between polls. Default 2s.
     * @return A pair of the verified bank link (with payment method) and any [NetworkingError].
     *   On timeout, returns `null` and a [NetworkingError.ServerError] with a clear message.
     */
    suspend fun waitForPaymentMethod(
        bankLinkId: String,
        timeoutMs: Long = DEFAULT_POLL_TIMEOUT_MS,
        intervalMs: Long = DEFAULT_POLL_INTERVAL_MS
    ): Pair<BankLinkObjects.BankLink?, NetworkingError?> {
        if (bankLinkId.isEmpty()) return Pair(null, null)
        val deadline = System.currentTimeMillis() + timeoutMs
        var latest: BankLinkObjects.BankLink? = null
        while (System.currentTimeMillis() < deadline) {
            val (bankLink, error) = getBankLinkWith(bankLinkId)
            if (error != null) return Pair(null, error)
            latest = bankLink
            if (!bankLink?.paymentMethodId.isNullOrEmpty()) {
                return Pair(bankLink, null)
            }
            delay(intervalMs)
        }
        return Pair(
            latest,
            NetworkingError.ServerError(
                statusCode = 408,
                errorDescription = PAYMENT_METHOD_PENDING_TIMEOUT_MESSAGE
            )
        )
    }

    /**
     * Callback variant of [createBankLink].
     *
     * @param request Account id and Connector connection id.
     * @param completionHandler Called with the created bank link or a [NetworkingError].
     */
    fun createBankLink(
        request: BankLinkRequests.CreateBankLinkRequest,
        completionHandler: (BankLinkObjects.BankLink?, NetworkingError?) -> Unit
    ) {
        val endpoint = BankLinkEndpoints.CreateBankLink
        FrameNetworking.performDataTaskWithRequest(endpoint, request) { data, error ->
            completionHandler(data?.let { FrameNetworking.parseResponse<BankLinkObjects.BankLink>(it) }, error)
        }
    }

    /**
     * Callback variant of [getBankLinkWith].
     *
     * @param bankLinkId The bank-link identifier.
     * @param completionHandler Called with the bank link or a [NetworkingError].
     */
    fun getBankLinkWith(
        bankLinkId: String,
        completionHandler: (BankLinkObjects.BankLink?, NetworkingError?) -> Unit
    ) {
        if (bankLinkId.isEmpty()) return completionHandler(null, null)
        val endpoint = BankLinkEndpoints.GetBankLinkWith(bankLinkId)
        FrameNetworking.performDataTask(endpoint) { data, error ->
            completionHandler(data?.let { FrameNetworking.parseResponse<BankLinkObjects.BankLink>(it) }, error)
        }
    }

    /** Default poll timeout matching frame-js `waitForBankLinkPaymentMethod` (60s). */
    const val DEFAULT_POLL_TIMEOUT_MS: Long = 60_000L

    /** Default poll interval matching frame-js (2s). */
    const val DEFAULT_POLL_INTERVAL_MS: Long = 2_000L

    /**
     * Clear error when polling times out before FRA-8547 sets `payment_method_id`.
     */
    const val PAYMENT_METHOD_PENDING_TIMEOUT_MESSAGE: String =
        "Your bank was linked, but verification is still pending. Please try again in a moment."
}
