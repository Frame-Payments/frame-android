package com.framepayments.framesdk.accounts

import com.framepayments.framesdk.EmptyRequest
import com.framepayments.framesdk.FrameAuthMode
import com.framepayments.framesdk.FrameNetworking
import com.framepayments.framesdk.NetworkingError
import com.framepayments.framesdk.managers.SiftManager
import com.framepayments.framesdk.payoutsessions.decodePayoutAccountResource

/** Provides coroutine and callback-based operations for managing accounts. */
object AccountsAPI {
    // MARK: Methods using coroutines

    /**
     * Creates a new account and emits a Sift login event on success.
     *
     * @param request The account creation payload.
     * @return A pair of the created [AccountObjects.Account] and any [NetworkingError].
     */
    suspend fun createAccount(request: AccountRequests.CreateAccountRequest): Pair<AccountObjects.Account?, NetworkingError?> {
        val endpoint = AccountEndpoints.CreateAccount
        val (data, error) = FrameNetworking.performDataTaskWithRequest(endpoint, request)
        val decodedResponse = data?.let { FrameNetworking.parseResponse<AccountObjects.Account>(it) }
        decodedResponse?.let {
            val email = it.profile?.individual?.email ?: it.profile?.business?.email ?: ""
            val siftId = it.siftUserId
            if (!siftId.isNullOrEmpty()) {
                SiftManager.collectLoginEvent(customerId = siftId, email = email, overwrite = true)
            } else {
                SiftManager.collectLoginEvent(customerId = it.id ?: "", email = email, overwrite = false)
            }
        }
        return Pair(decodedResponse, error)
    }

    /**
     * Updates an existing account.
     *
     * @param accountId The ID of the account to update.
     * @param request The fields to update.
     * @return A pair of the updated [AccountObjects.Account] and any [NetworkingError].
     */
    suspend fun updateAccount(accountId: String, request: AccountRequests.UpdateAccountRequest): Pair<AccountObjects.Account?, NetworkingError?> {
        if (accountId.isEmpty()) return Pair(null, null)
        val endpoint = AccountEndpoints.UpdateAccount(accountId)
        val (data, error) = FrameNetworking.performDataTaskWithRequest(endpoint, request)
        return Pair(data?.let { FrameNetworking.parseResponse<AccountObjects.Account>(it) }, error)
    }

    /**
     * Retrieves a paginated list of accounts, optionally filtered.
     *
     * @param status Filter by account status.
     * @param type Filter by account type.
     * @param externalId Filter by the merchant-assigned external ID.
     * @param includeDisabled When `true`, includes disabled accounts in the results.
     * @param page Page number to retrieve.
     * @param perPage Number of results per page.
     * @return A pair of the [AccountResponses.ListAccountsResponse] and any [NetworkingError].
     */
    suspend fun getAccounts(
        status: AccountObjects.AccountStatus? = null,
        type: AccountObjects.AccountType? = null,
        externalId: String? = null,
        includeDisabled: Boolean = false,
        page: Int? = null,
        perPage: Int? = null
    ): Pair<AccountResponses.ListAccountsResponse?, NetworkingError?> {
        val endpoint = AccountEndpoints.GetAccounts(status = status, type = type, externalId = externalId, includeDisabled = includeDisabled, page = page, perPage = perPage)
        val (data, error) = FrameNetworking.performDataTask(endpoint)
        return Pair(data?.let { FrameNetworking.parseResponse<AccountResponses.ListAccountsResponse>(it) }, error)
    }

    /**
     * Retrieves a single account by ID and emits a Sift login event on success.
     *
     * @param accountId The ID of the account to retrieve.
     * @param forTesting When `true`, suppresses the Sift login event.
     * @param auth Credential for the request. Defaults to the publishable key. Checkout passes a
     *   `chk_sess_` token here.
     * @return A pair of the [AccountObjects.Account] and any [NetworkingError].
     */
    suspend fun getAccountWith(
        accountId: String,
        forTesting: Boolean = false,
        auth: FrameAuthMode = FrameAuthMode.Publishable,
    ): Pair<AccountObjects.Account?, NetworkingError?> {
        if (accountId.isEmpty()) return Pair(null, null)
        val endpoint = AccountEndpoints.GetAccountWith(accountId)
        val (data, error) = FrameNetworking.performDataTask(endpoint, auth)
        if (error != null) return Pair(null, error)
        val decodedResponse = decodePayoutAccountResource(data)
        if (!forTesting) {
            decodedResponse?.let {
                val email = it.profile?.individual?.email ?: it.profile?.business?.email ?: ""
                val siftId = it.siftUserId
                if (!siftId.isNullOrEmpty()) {
                    SiftManager.collectLoginEvent(customerId = siftId, email = email, overwrite = true)
                } else {
                    SiftManager.collectLoginEvent(customerId = it.id ?: "", email = email, overwrite = false)
                }
            }
        }
        return Pair(decodedResponse, error)
    }

    /**
     * Deletes an account by ID.
     *
     * @param accountId The ID of the account to delete.
     * @return A pair of the deleted [AccountObjects.Account] and any [NetworkingError].
     */
    suspend fun deleteAccountWith(accountId: String): Pair<AccountObjects.Account?, NetworkingError?> {
        if (accountId.isEmpty()) return Pair(null, null)
        val endpoint = AccountEndpoints.DeleteAccountWith(accountId)
        val (data, error) = FrameNetworking.performDataTask(endpoint)
        return Pair(data?.let { FrameNetworking.parseResponse<AccountObjects.Account>(it) }, error)
    }

    /**
     * Searches for accounts matching the given criteria.
     *
     * @param email Filter by email address.
     * @param externalId Filter by merchant-assigned external ID.
     * @param type Filter by account type.
     * @param status Filter by account status.
     * @param createdBefore ISO-8601 timestamp; return accounts created before this time.
     * @param createdAfter ISO-8601 timestamp; return accounts created after this time.
     * @return A pair of the [AccountResponses.SearchAccountsResponse] and any [NetworkingError].
     */
    suspend fun searchAccounts(
        email: String? = null,
        externalId: String? = null,
        type: AccountObjects.AccountType? = null,
        status: AccountObjects.AccountStatus? = null,
        createdBefore: String? = null,
        createdAfter: String? = null
    ): Pair<AccountResponses.SearchAccountsResponse?, NetworkingError?> {
        val endpoint = AccountEndpoints.SearchAccounts(
            email = email, externalId = externalId, type = type,
            status = status, createdBefore = createdBefore, createdAfter = createdAfter
        )
        val (data, error) = FrameNetworking.performDataTask(endpoint)
        return Pair(data?.let { FrameNetworking.parseResponse<AccountResponses.SearchAccountsResponse>(it) }, error)
    }

    /**
     * Elects a payment method as the account's payout destination (its primary bank).
     *
     * Accepts `onb_sess_`, `pyt_sess_`, or a secret key. A publishable key is rejected.
     *
     * @param accountId The ID of the account.
     * @param request The payment method to elect.
     * @return A pair of the updated [AccountObjects.Account] and any [NetworkingError].
     */
    suspend fun electPayoutMethod(
        accountId: String,
        request: AccountRequests.ElectPayoutMethodRequest
    ): Pair<AccountObjects.Account?, NetworkingError?> {
        if (accountId.isEmpty()) return Pair(null, null)
        val endpoint = AccountEndpoints.ElectPayoutMethod(accountId)
        val (data, error) = FrameNetworking.performDataTaskWithRequest(endpoint, request)
        if (error != null) return Pair(null, error)
        return Pair(decodePayoutAccountResource(data), null)
    }

    /**
     * Restricts an account, preventing it from processing payments.
     *
     * @param accountId The ID of the account to restrict.
     * @return A pair of the updated [AccountObjects.Account] and any [NetworkingError].
     */
    suspend fun restrictAccount(accountId: String): Pair<AccountObjects.Account?, NetworkingError?> {
        if (accountId.isEmpty()) return Pair(null, null)
        val endpoint = AccountEndpoints.RestrictAccount(accountId)
        val (data, error) = FrameNetworking.performDataTaskWithRequest(endpoint, EmptyRequest(null))
        return Pair(data?.let { FrameNetworking.parseResponse<AccountObjects.Account>(it) }, error)
    }

    /**
     * Removes a restriction from an account.
     *
     * @param accountId The ID of the account to unrestrict.
     * @return A pair of the updated [AccountObjects.Account] and any [NetworkingError].
     */
    suspend fun unrestrictAccount(accountId: String): Pair<AccountObjects.Account?, NetworkingError?> {
        if (accountId.isEmpty()) return Pair(null, null)
        val endpoint = AccountEndpoints.UnrestrictAccount(accountId)
        val (data, error) = FrameNetworking.performDataTaskWithRequest(endpoint, EmptyRequest(null))
        return Pair(data?.let { FrameNetworking.parseResponse<AccountObjects.Account>(it) }, error)
    }

    /**
     * Initiates a phone verification for an account.
     *
     * @param accountId The ID of the account whose phone number to verify.
     * @return A pair of the [AccountObjects.PhoneVerification] and any [NetworkingError].
     */
    suspend fun createPhoneVerification(accountId: String): Pair<AccountObjects.PhoneVerification?, NetworkingError?> {
        if (accountId.isEmpty()) return Pair(null, null)
        val endpoint = AccountEndpoints.CreatePhoneVerification(accountId)
        val (data, error) = FrameNetworking.performDataTaskWithRequest(endpoint, EmptyRequest(null))
        return Pair(data?.let { FrameNetworking.parseResponse<AccountObjects.PhoneVerification>(it) }, error)
    }

    /**
     * Confirms a phone verification using the code sent to the account holder.
     *
     * @param accountId The ID of the account.
     * @param verificationId The ID of the pending phone verification.
     * @param request The confirmation payload containing the one-time code.
     * @return A pair of the confirmed [AccountObjects.PhoneVerification] and any [NetworkingError].
     */
    suspend fun confirmPhoneVerification(accountId: String, verificationId: String, request: AccountRequests.ConfirmPhoneVerificationRequest): Pair<AccountObjects.PhoneVerification?, NetworkingError?> {
        if (accountId.isEmpty()) return Pair(null, null)
        val endpoint = AccountEndpoints.ConfirmPhoneVerification(accountId, verificationId)
        val (data, error) = FrameNetworking.performDataTaskWithRequest(endpoint, request)
        return Pair(data?.let { FrameNetworking.parseResponse<AccountObjects.PhoneVerification>(it) }, error)
    }

    /**
     * Creates a Quiltt Connector bank-link session for the account.
     *
     * Omit [bankLinkId] for a new link (FRA-8536 onboarding). Pass a bank-link id to reconnect
     * (FRA-8548); onboarding first-link does not pass it.
     *
     * Auth: default bearer (secret / `onb_sess_` / `pyt_sess_`). A publishable key is rejected.
     * When Quiltt is flagged off the API returns `422` with `code: bank_linking_unavailable`
     * ([NetworkingError.isBankLinkingUnavailable]); fall back to [getPlaidLinkToken].
     *
     * @param accountId The ID of the account.
     * @param bankLinkId Optional existing bank-link id for reconnect mode (FRA-8548).
     * @return A pair of the [AccountResponses.BankLinkSessionResponse] and any [NetworkingError].
     */
    suspend fun createBankLinkSession(
        accountId: String,
        bankLinkId: String? = null
    ): Pair<AccountResponses.BankLinkSessionResponse?, NetworkingError?> {
        if (accountId.isEmpty()) return Pair(null, null)
        val endpoint = AccountEndpoints.GetBankLinkSession(accountId, bankLinkId)
        val (data, error) = FrameNetworking.performDataTask(endpoint)
        if (error != null) return Pair(null, error)
        return Pair(data?.let { FrameNetworking.parseResponse<AccountResponses.BankLinkSessionResponse>(it) }, null)
    }

    /**
     * Alias of [createBankLinkSession] matching the GET endpoint name.
     *
     * @param accountId The ID of the account.
     * @param bankLinkId Optional existing bank-link id for reconnect mode.
     * @return A pair of the [AccountResponses.BankLinkSessionResponse] and any [NetworkingError].
     */
    suspend fun getBankLinkSession(
        accountId: String,
        bankLinkId: String? = null
    ): Pair<AccountResponses.BankLinkSessionResponse?, NetworkingError?> =
        createBankLinkSession(accountId, bankLinkId)

    /**
     * Retrieves a Plaid Link token for the given account to initiate a bank-account connection flow.
     *
     * @deprecated Prefer [createBankLinkSession]. Kept for Quiltt `bank_linking_unavailable` fallback.
     * @param accountId The ID of the account for which to generate the token.
     * @return A pair of the [AccountResponses.PlaidLinkTokenResponse] and any [NetworkingError].
     */
    @Deprecated(
        "Prefer createBankLinkSession for Quiltt Connector. Kept for bank_linking_unavailable fallback.",
        ReplaceWith("createBankLinkSession(accountId)")
    )
    suspend fun getPlaidLinkToken(accountId: String): Pair<AccountResponses.PlaidLinkTokenResponse?, NetworkingError?> {
        if (accountId.isEmpty()) return Pair(null, null)
        @Suppress("DEPRECATION")
        val endpoint = AccountEndpoints.GetPlaidLinkToken(accountId, androidPackageName = "com.framepayments.frame")
        val (data, error) = FrameNetworking.performDataTask(endpoint)
        @Suppress("DEPRECATION")
        return Pair(data?.let { FrameNetworking.parseResponse<AccountResponses.PlaidLinkTokenResponse>(it) }, error)
    }

    // MARK: Methods using callbacks

    /**
     * Creates a new account and emits a Sift login event on success.
     *
     * @param request The account creation payload.
     * @param completionHandler Called with the created [AccountObjects.Account] or a [NetworkingError].
     */
    fun createAccount(request: AccountRequests.CreateAccountRequest, completionHandler: (AccountObjects.Account?, NetworkingError?) -> Unit) {
        val endpoint = AccountEndpoints.CreateAccount
        FrameNetworking.performDataTaskWithRequest(endpoint, request) { data, error ->
            val decodedResponse = data?.let { FrameNetworking.parseResponse<AccountObjects.Account>(it) }
            decodedResponse?.let {
                val email = it.profile?.individual?.email ?: it.profile?.business?.email ?: ""
                val siftId = it.siftUserId
                if (!siftId.isNullOrEmpty()) {
                    SiftManager.collectLoginEvent(customerId = siftId, email = email, overwrite = true)
                } else {
                    SiftManager.collectLoginEvent(customerId = it.id ?: "", email = email, overwrite = false)
                }
            }
            completionHandler(decodedResponse, error)
        }
    }

    /**
     * Updates an existing account.
     *
     * @param accountId The ID of the account to update.
     * @param request The fields to update.
     * @param completionHandler Called with the updated [AccountObjects.Account] or a [NetworkingError].
     */
    fun updateAccount(accountId: String, request: AccountRequests.UpdateAccountRequest, completionHandler: (AccountObjects.Account?, NetworkingError?) -> Unit) {
        if (accountId.isEmpty()) return completionHandler(null, null)
        val endpoint = AccountEndpoints.UpdateAccount(accountId)
        FrameNetworking.performDataTaskWithRequest(endpoint, request) { data, error ->
            completionHandler(data?.let { FrameNetworking.parseResponse<AccountObjects.Account>(it) }, error)
        }
    }

    /**
     * Retrieves a paginated list of accounts, optionally filtered.
     *
     * @param status Filter by account status.
     * @param type Filter by account type.
     * @param externalId Filter by the merchant-assigned external ID.
     * @param includeDisabled When `true`, includes disabled accounts in the results.
     * @param page Page number to retrieve.
     * @param perPage Number of results per page.
     * @param completionHandler Called with the [AccountResponses.ListAccountsResponse] or a [NetworkingError].
     */
    fun getAccounts(
        status: AccountObjects.AccountStatus? = null,
        type: AccountObjects.AccountType? = null,
        externalId: String? = null,
        includeDisabled: Boolean = false,
        page: Int? = null,
        perPage: Int? = null,
        completionHandler: (AccountResponses.ListAccountsResponse?, NetworkingError?) -> Unit
    ) {
        val endpoint = AccountEndpoints.GetAccounts(status = status, type = type, externalId = externalId, includeDisabled = includeDisabled, page = page, perPage = perPage)
        FrameNetworking.performDataTask(endpoint) { data, error ->
            completionHandler(data?.let { FrameNetworking.parseResponse<AccountResponses.ListAccountsResponse>(it) }, error)
        }
    }

    /**
     * Retrieves a single account by ID and emits a Sift login event on success.
     *
     * @param accountId The ID of the account to retrieve.
     * @param completionHandler Called with the [AccountObjects.Account] or a [NetworkingError].
     */
    fun getAccountWith(accountId: String, completionHandler: (AccountObjects.Account?, NetworkingError?) -> Unit) {
        if (accountId.isEmpty()) return completionHandler(null, null)
        val endpoint = AccountEndpoints.GetAccountWith(accountId)
        FrameNetworking.performDataTask(endpoint, FrameAuthMode.Publishable) { data, error ->
            if (error != null) {
                completionHandler(null, error)
                return@performDataTask
            }
            val decodedResponse = decodePayoutAccountResource(data)
            decodedResponse?.let {
                val email = it.profile?.individual?.email ?: it.profile?.business?.email ?: ""
                val siftId = it.siftUserId
                if (!siftId.isNullOrEmpty()) {
                    SiftManager.collectLoginEvent(customerId = siftId, email = email, overwrite = true)
                } else {
                    SiftManager.collectLoginEvent(customerId = it.id ?: "", email = email, overwrite = false)
                }
            }
            completionHandler(decodedResponse, null)
        }
    }

    /**
     * Deletes an account by ID.
     *
     * @param accountId The ID of the account to delete.
     * @param completionHandler Called with the deleted [AccountObjects.Account] or a [NetworkingError].
     */
    fun deleteAccountWith(accountId: String, completionHandler: (AccountObjects.Account?, NetworkingError?) -> Unit) {
        if (accountId.isEmpty()) return completionHandler(null, null)
        val endpoint = AccountEndpoints.DeleteAccountWith(accountId)
        FrameNetworking.performDataTask(endpoint) { data, error ->
            completionHandler(data?.let { FrameNetworking.parseResponse<AccountObjects.Account>(it) }, error)
        }
    }

    /**
     * Searches for accounts matching the given criteria.
     *
     * @param email Filter by email address.
     * @param externalId Filter by merchant-assigned external ID.
     * @param type Filter by account type.
     * @param status Filter by account status.
     * @param createdBefore ISO-8601 timestamp; return accounts created before this time.
     * @param createdAfter ISO-8601 timestamp; return accounts created after this time.
     * @param completionHandler Called with the [AccountResponses.SearchAccountsResponse] or a [NetworkingError].
     */
    fun searchAccounts(
        email: String? = null,
        externalId: String? = null,
        type: AccountObjects.AccountType? = null,
        status: AccountObjects.AccountStatus? = null,
        createdBefore: String? = null,
        createdAfter: String? = null,
        completionHandler: (AccountResponses.SearchAccountsResponse?, NetworkingError?) -> Unit
    ) {
        val endpoint = AccountEndpoints.SearchAccounts(
            email = email, externalId = externalId, type = type,
            status = status, createdBefore = createdBefore, createdAfter = createdAfter
        )
        FrameNetworking.performDataTask(endpoint) { data, error ->
            completionHandler(data?.let { FrameNetworking.parseResponse<AccountResponses.SearchAccountsResponse>(it) }, error)
        }
    }

    /**
     * Restricts an account, preventing it from processing payments.
     *
     * @param accountId The ID of the account to restrict.
     * @param completionHandler Called with the updated [AccountObjects.Account] or a [NetworkingError].
     */
    fun restrictAccount(accountId: String, completionHandler: (AccountObjects.Account?, NetworkingError?) -> Unit) {
        if (accountId.isEmpty()) return completionHandler(null, null)
        val endpoint = AccountEndpoints.RestrictAccount(accountId)
        FrameNetworking.performDataTaskWithRequest(endpoint, EmptyRequest(null)) { data, error ->
            completionHandler(data?.let { FrameNetworking.parseResponse<AccountObjects.Account>(it) }, error)
        }
    }

    /**
     * Removes a restriction from an account.
     *
     * @param accountId The ID of the account to unrestrict.
     * @param completionHandler Called with the updated [AccountObjects.Account] or a [NetworkingError].
     */
    fun unrestrictAccount(accountId: String, completionHandler: (AccountObjects.Account?, NetworkingError?) -> Unit) {
        if (accountId.isEmpty()) return completionHandler(null, null)
        val endpoint = AccountEndpoints.UnrestrictAccount(accountId)
        FrameNetworking.performDataTaskWithRequest(endpoint, EmptyRequest(null)) { data, error ->
            completionHandler(data?.let { FrameNetworking.parseResponse<AccountObjects.Account>(it) }, error)
        }
    }

    /**
     * Initiates a phone verification for an account.
     *
     * @param accountId The ID of the account whose phone number to verify.
     * @param completionHandler Called with the [AccountObjects.PhoneVerification] or a [NetworkingError].
     */
    fun createPhoneVerification(accountId: String, completionHandler: (AccountObjects.PhoneVerification?, NetworkingError?) -> Unit) {
        if (accountId.isEmpty()) return completionHandler(null, null)
        val endpoint = AccountEndpoints.CreatePhoneVerification(accountId)
        FrameNetworking.performDataTaskWithRequest(endpoint, EmptyRequest(null)) { data, error ->
            completionHandler(data?.let { FrameNetworking.parseResponse<AccountObjects.PhoneVerification>(it) }, error)
        }
    }

    /**
     * Confirms a phone verification using the code sent to the account holder.
     *
     * @param accountId The ID of the account.
     * @param verificationId The ID of the pending phone verification.
     * @param request The confirmation payload containing the one-time code.
     * @param completionHandler Called with the confirmed [AccountObjects.PhoneVerification] or a [NetworkingError].
     */
    fun confirmPhoneVerification(accountId: String, verificationId: String, request: AccountRequests.ConfirmPhoneVerificationRequest, completionHandler: (AccountObjects.PhoneVerification?, NetworkingError?) -> Unit) {
        if (accountId.isEmpty()) return completionHandler(null, null)
        val endpoint = AccountEndpoints.ConfirmPhoneVerification(accountId, verificationId)
        FrameNetworking.performDataTaskWithRequest(endpoint, request) { data, error ->
            completionHandler(data?.let { FrameNetworking.parseResponse<AccountObjects.PhoneVerification>(it) }, error)
        }
    }

    /**
     * Creates a Quiltt Connector bank-link session for the account.
     *
     * @param accountId The ID of the account.
     * @param bankLinkId Optional existing bank-link id for reconnect mode.
     * @param completionHandler Called with the [AccountResponses.BankLinkSessionResponse] or a [NetworkingError].
     */
    fun createBankLinkSession(
        accountId: String,
        bankLinkId: String? = null,
        completionHandler: (AccountResponses.BankLinkSessionResponse?, NetworkingError?) -> Unit
    ) {
        if (accountId.isEmpty()) return completionHandler(null, null)
        val endpoint = AccountEndpoints.GetBankLinkSession(accountId, bankLinkId)
        FrameNetworking.performDataTask(endpoint) { data, error ->
            completionHandler(data?.let { FrameNetworking.parseResponse<AccountResponses.BankLinkSessionResponse>(it) }, error)
        }
    }

    /**
     * Alias of [createBankLinkSession] matching the GET endpoint name.
     *
     * @param accountId The ID of the account.
     * @param bankLinkId Optional existing bank-link id for reconnect mode.
     * @param completionHandler Called with the [AccountResponses.BankLinkSessionResponse] or a [NetworkingError].
     */
    fun getBankLinkSession(
        accountId: String,
        bankLinkId: String? = null,
        completionHandler: (AccountResponses.BankLinkSessionResponse?, NetworkingError?) -> Unit
    ) = createBankLinkSession(accountId, bankLinkId, completionHandler)

    /**
     * Retrieves a Plaid Link token for the given account to initiate a bank-account connection flow.
     *
     * @deprecated Prefer [createBankLinkSession]. Kept for Quiltt `bank_linking_unavailable` fallback.
     * @param accountId The ID of the account for which to generate the token.
     * @param completionHandler Called with the [AccountResponses.PlaidLinkTokenResponse] or a [NetworkingError].
     */
    @Deprecated(
        "Prefer createBankLinkSession for Quiltt Connector. Kept for bank_linking_unavailable fallback.",
        ReplaceWith("createBankLinkSession(accountId, completionHandler = completionHandler)")
    )
    fun getPlaidLinkToken(accountId: String, completionHandler: (AccountResponses.PlaidLinkTokenResponse?, NetworkingError?) -> Unit) {
        if (accountId.isEmpty()) return completionHandler(null, null)
        @Suppress("DEPRECATION")
        val endpoint = AccountEndpoints.GetPlaidLinkToken(accountId, androidPackageName = "com.framepayments.frame")
        FrameNetworking.performDataTask(endpoint) { data, error ->
            @Suppress("DEPRECATION")
            completionHandler(data?.let { FrameNetworking.parseResponse<AccountResponses.PlaidLinkTokenResponse>(it) }, error)
        }
    }
}
