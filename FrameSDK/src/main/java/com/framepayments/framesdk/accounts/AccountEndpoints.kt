package com.framepayments.framesdk.accounts

import com.framepayments.framesdk.FrameNetworkingEndpoints
import com.framepayments.framesdk.QueryItem

/** Sealed class defining all account API endpoints and their routing metadata. */
sealed class AccountEndpoints : FrameNetworkingEndpoints {
    /** Endpoint for creating a new account. */
    object CreateAccount : AccountEndpoints()
    /** Endpoint for updating an existing account. */
    data class UpdateAccount(val accountId: String) : AccountEndpoints()
    /** Endpoint for listing accounts with optional filters. */
    data class GetAccounts(
        val status: AccountObjects.AccountStatus? = null,
        val type: AccountObjects.AccountType? = null,
        val externalId: String? = null,
        val includeDisabled: Boolean = false,
        val page: Int? = null,
        val perPage: Int? = null
    ) : AccountEndpoints()
    /** Endpoint for retrieving a single account by ID. */
    data class GetAccountWith(val accountId: String) : AccountEndpoints()
    /** Endpoint for deleting an account by ID. */
    data class DeleteAccountWith(val accountId: String) : AccountEndpoints()
    /** Endpoint for searching accounts by criteria. */
    data class SearchAccounts(
        val email: String? = null,
        val externalId: String? = null,
        val type: AccountObjects.AccountType? = null,
        val status: AccountObjects.AccountStatus? = null,
        val createdBefore: String? = null,
        val createdAfter: String? = null
    ) : AccountEndpoints()
    /** Endpoint for restricting an account from transacting. */
    data class RestrictAccount(val accountId: String) : AccountEndpoints()
    /** Endpoint for removing a restriction from an account. */
    data class UnrestrictAccount(val accountId: String) : AccountEndpoints()
    /**
     * `GET /v1/accounts/{id}/bank_link_session`: Quiltt Connector session for bank linking.
     *
     * @property accountId Frame account id.
     * @property bankLinkId Optional existing bank-link id for reconnect mode.
     */
    data class GetBankLinkSession(
        val accountId: String,
        val bankLinkId: String? = null
    ) : AccountEndpoints()

    /**
     * Endpoint for obtaining a Plaid Link token for an account.
     *
     * @deprecated Prefer [GetBankLinkSession]. Kept for Quiltt flag-off fallback.
     */
    @Deprecated("Prefer GetBankLinkSession for Quiltt Connector. Kept for bank_linking_unavailable fallback.")
    data class GetPlaidLinkToken(val accountId: String, val androidPackageName: String) : AccountEndpoints()
    /** Endpoint for initiating a phone verification for an account. */
    data class CreatePhoneVerification(val accountId: String) : AccountEndpoints()
    /** Endpoint for confirming a phone verification with a one-time code. */
    data class ConfirmPhoneVerification(val accountId: String, val verificationId: String) : AccountEndpoints()
    /** `POST /v1/accounts/{id}/elect_payout_method`: makes a payment method the account's payout destination. */
    data class ElectPayoutMethod(val accountId: String) : AccountEndpoints()

    @Suppress("DEPRECATION")
    override val endpointURL: String
        get() = when (this) {
            is CreateAccount, is GetAccounts -> "/v1/accounts"
            is UpdateAccount -> "/v1/accounts/${this.accountId}"
            is GetAccountWith -> "/v1/accounts/${this.accountId}"
            is DeleteAccountWith -> "/v1/accounts/${this.accountId}"
            is SearchAccounts -> "/v1/accounts/search"
            is RestrictAccount -> "/v1/accounts/${this.accountId}/restrict"
            is UnrestrictAccount -> "/v1/accounts/${this.accountId}/unrestrict"
            is GetBankLinkSession -> "/v1/accounts/${this.accountId}/bank_link_session"
            is GetPlaidLinkToken -> "/v1/accounts/${this.accountId}/plaid_link_token"
            is CreatePhoneVerification -> "/v1/accounts/${this.accountId}/phone_verifications"
            is ConfirmPhoneVerification -> "/v1/accounts/${this.accountId}/phone_verifications/${this.verificationId}/confirm"
            is ElectPayoutMethod -> "/v1/accounts/${this.accountId}/elect_payout_method"
        }

    override val httpMethod: String
        get() = when (this) {
            is CreateAccount, is RestrictAccount, is UnrestrictAccount,
            is CreatePhoneVerification, is ConfirmPhoneVerification, is ElectPayoutMethod -> "POST"
            is UpdateAccount -> "PATCH"
            is DeleteAccountWith -> "DELETE"
            else -> "GET"
        }

    @Suppress("DEPRECATION")
    override val queryItems: List<QueryItem>?
        get() = when (this) {
            is GetAccounts -> {
                val items = mutableListOf<QueryItem>()
                status?.let { items.add(QueryItem("status", it.name.lowercase())) }
                type?.let { items.add(QueryItem("type", it.name.lowercase())) }
                externalId?.let { items.add(QueryItem("external_id", it)) }
                items.add(QueryItem("include_disabled", includeDisabled.toString()))
                page?.let { items.add(QueryItem("page", it.toString())) }
                perPage?.let { items.add(QueryItem("per_page", it.toString())) }
                items
            }
            is SearchAccounts -> {
                val items = mutableListOf<QueryItem>()
                email?.let { items.add(QueryItem("email", it)) }
                externalId?.let { items.add(QueryItem("external_id", it)) }
                type?.let { items.add(QueryItem("type", it.name.lowercase())) }
                status?.let { items.add(QueryItem("status", it.name.lowercase())) }
                createdBefore?.let { items.add(QueryItem("created_before", it)) }
                createdAfter?.let { items.add(QueryItem("created_after", it)) }
                items
            }
            is GetBankLinkSession -> bankLinkId?.let { listOf(QueryItem("bank_link", it)) }
            is GetPlaidLinkToken -> listOf(QueryItem("android_package_name", androidPackageName))
            else -> null
        }
}
