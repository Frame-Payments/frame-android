package com.framepayments.framesdk.banklinks

import com.framepayments.framesdk.FrameNetworkingEndpoints
import com.framepayments.framesdk.QueryItem

/** Sealed class defining bank-link API endpoints and their routing metadata. */
sealed class BankLinkEndpoints : FrameNetworkingEndpoints {
    /** `POST /v1/bank_links`: records a Connector connection for an account. */
    object CreateBankLink : BankLinkEndpoints()

    /**
     * `GET /v1/bank_links/{id}`: retrieves a bank link (poll until [BankLinkObjects.BankLink.paymentMethodId] is set).
     *
     * @property bankLinkId The bank-link identifier returned by create.
     */
    data class GetBankLinkWith(val bankLinkId: String) : BankLinkEndpoints()

    override val endpointURL: String
        get() = when (this) {
            is CreateBankLink -> "/v1/bank_links"
            is GetBankLinkWith -> "/v1/bank_links/${this.bankLinkId}"
        }

    override val httpMethod: String
        get() = when (this) {
            is CreateBankLink -> "POST"
            is GetBankLinkWith -> "GET"
        }

    override val queryItems: List<QueryItem>?
        get() = null
}
