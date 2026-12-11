package com.framepayments.framesdk.accounts

import com.framepayments.framesdk.FrameMetadata
import com.google.gson.annotations.SerializedName

/** Namespace for account API response types. */
object AccountResponses {

    /**
     * Paginated list of accounts returned by [AccountsAPI.getAccounts].
     *
     * @property meta Pagination metadata.
     * @property data The list of accounts on the current page.
     */
    data class ListAccountsResponse(
        val meta: FrameMetadata? = null,
        val data: List<AccountObjects.Account>? = null
    )

    /**
     * Paginated list of accounts returned by [AccountsAPI.searchAccounts].
     *
     * @property meta Pagination metadata.
     * @property data The list of matching accounts.
     */
    data class SearchAccountsResponse(
        val meta: FrameMetadata? = null,
        val data: List<AccountObjects.Account>? = null
    )

    /**
     * Quiltt Connector session from `GET /v1/accounts/{id}/bank_link_session`.
     *
     * @property sessionToken Short-lived token passed to `QuilttConnector.authenticate`.
     * @property connectorId Quiltt connector id for `connect` / `reconnect`.
     * @property expiresAt Unix timestamp when [sessionToken] expires.
     * @property connectionId Connection to reconnect. `null` for a new link. When set, open the
     *   Connector in reconnect mode and do not create a bank link again.
     */
    data class BankLinkSessionResponse(
        @SerializedName("session_token") val sessionToken: String? = null,
        @SerializedName("connector_id") val connectorId: String? = null,
        @SerializedName("expires_at") val expiresAt: Long? = null,
        @SerializedName("connection_id") val connectionId: String? = null
    )

    /**
     * Response containing a Plaid Link token for initiating a bank-account connection.
     *
     * @deprecated Prefer [BankLinkSessionResponse]. Kept for Quiltt flag-off fallback.
     * @property linkToken The short-lived token passed to the Plaid Link SDK.
     */
    @Deprecated("Prefer BankLinkSessionResponse / createBankLinkSession. Kept for bank_linking_unavailable fallback.")
    data class PlaidLinkTokenResponse(
        @SerializedName("link_token") val linkToken: String?
    )
}
