package com.framepayments.framesdk.banklinks

import com.google.gson.annotations.SerializedName

/** Namespace for bank-link resource types returned by the Frame API. */
object BankLinkObjects {

    /**
     * Status of a [BankLink] as returned by `POST` / `GET /v1/bank_links`.
     *
     * `PENDING` means the Connector finished; FRA-8547 attach has not yet set
     * [BankLink.paymentMethodId]. `VERIFIED` means a payment method exists. Onboarding
     * continues with a pending link (no client poll).
     */
    enum class BankLinkStatus {
        /** Connector finished; payment method not attached yet. */
        @SerializedName("pending") PENDING,
        /** Bank verified and ACH payment method attached. */
        @SerializedName("verified") VERIFIED
    }

    /**
     * A bank an account linked through the Quiltt Connector. Holds no account numbers.
     *
     * Once the bank is verified and numbers are fetched (FRA-8547), Frame creates the ACH
     * payment method and sets [paymentMethodId]. Clients may continue with a pending link.
     *
     * @property id Unique bank-link identifier.
     * @property objectType Always `"bank_link"`.
     * @property accountId Frame account that owns this link.
     * @property paymentMethodId ACH payment method once attach completes; `null` while pending.
     * @property status `pending` or `verified`.
     * @property institutionName Human-readable bank name when known.
     * @property lastFour Last four digits of the linked account when known.
     * @property created Unix timestamp of creation.
     * @property updated Unix timestamp of last update.
     * @property livemode Whether this object was created in live mode.
     */
    data class BankLink(
        val id: String? = null,
        @SerializedName("object") val objectType: String? = null,
        @SerializedName("account_id") val accountId: String? = null,
        @SerializedName("payment_method_id") val paymentMethodId: String? = null,
        val status: BankLinkStatus? = null,
        @SerializedName("institution_name") val institutionName: String? = null,
        @SerializedName("last_four") val lastFour: String? = null,
        val created: Long? = null,
        val updated: Long? = null,
        val livemode: Boolean? = null
    )
}
