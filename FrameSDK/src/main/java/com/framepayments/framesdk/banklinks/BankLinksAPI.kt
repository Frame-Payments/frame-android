package com.framepayments.framesdk.banklinks

import com.framepayments.framesdk.FrameNetworking
import com.framepayments.framesdk.NetworkingError
import kotlinx.coroutines.delay

/**
 * Creates and retrieves bank links for Quiltt Connector flows.
 *
 * Auth: default bearer (secret key, `onb_sess_`, or `pyt_sess_`). A publishable key is rejected.
 *
 * Onboarding continues after [createBankLink] with a pending bank link — no client polling and
 * no client elect. The backend attaches the ACH payment method and elects payout when none is set.
 */
object BankLinksAPI {

    /**
     * Records a bank the account linked, from the connection id the Connector returns on exit.
     *
     * Returns a pending bank link with no payment method yet. Onboarding continues with the
     * bank-link id; do not require [BankLinkObjects.BankLink.paymentMethodId] before proceeding.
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
     * Not used by the onboarding happy path (continue with a pending bank link after create).
     * Kept for callers that explicitly need to wait for attach.
     *
     * @param bankLinkId The bank-link identifier returned by [createBankLink].
     * @param timeoutMs Max time to wait. Default 60s.
     * @param intervalMs Delay between polls. Default 2s.
     * @return A pair of the verified bank link (with payment method) and any [NetworkingError].
     *   On timeout, returns the latest pending snapshot (may be null) and a
     *   [NetworkingError.ServerError] with [PAYMENT_METHOD_PENDING_TIMEOUT_MESSAGE].
     */
    internal suspend fun waitForPaymentMethod(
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
            val bankLink = if (error == null) {
                data?.let { FrameNetworking.parseResponse<BankLinkObjects.BankLink>(it) }
            } else {
                null
            }
            completionHandler(bankLink, error)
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
            val bankLink = if (error == null) {
                data?.let { FrameNetworking.parseResponse<BankLinkObjects.BankLink>(it) }
            } else {
                null
            }
            completionHandler(bankLink, error)
        }
    }

    /** Default poll timeout for [waitForPaymentMethod] (60s). */
    internal const val DEFAULT_POLL_TIMEOUT_MS: Long = 60_000L

    /** Default poll interval for [waitForPaymentMethod] (2s). */
    internal const val DEFAULT_POLL_INTERVAL_MS: Long = 2_000L

    /** Clear error when [waitForPaymentMethod] times out before attach sets `payment_method_id`. */
    internal const val PAYMENT_METHOD_PENDING_TIMEOUT_MESSAGE: String =
        "Your bank was linked, but verification is still pending. Please try again in a moment."
}
