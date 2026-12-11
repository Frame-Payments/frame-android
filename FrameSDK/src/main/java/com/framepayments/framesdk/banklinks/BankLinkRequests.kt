package com.framepayments.framesdk.banklinks

import com.google.gson.annotations.SerializedName

/** Namespace for bank-link request bodies. */
object BankLinkRequests {

    /**
     * Request body for `POST /v1/bank_links`.
     *
     * @property account Frame account id that owns the new bank link.
     * @property connectionId Connection id from the Quiltt Connector `onExitSuccess` metadata.
     */
    data class CreateBankLinkRequest(
        val account: String,
        @SerializedName("connection_id") val connectionId: String
    )
}
