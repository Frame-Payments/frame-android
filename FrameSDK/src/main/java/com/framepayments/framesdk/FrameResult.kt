package com.framepayments.framesdk

/**
 * Outcome of a Frame UI flow (checkout, cart, onboarding).
 *
 * - [Completed.id] carries the resource id produced by the flow:
 *   `FrameCheckoutView` / `FrameCartView` → Transfer id.
 *   `FramePayoutView` → Transfer id created with the payout session.
 *   `OnboardingContainerView` → the selected PaymentMethod id, or empty string if the flow
 *   completed without one.
 *   `FrameAddPayoutMethodView` / `FrameSelectPayoutMethodView` → PaymentMethod id (Plaid /
 *   manual) or pending bank-link id (Quiltt; `bl_…` prefix). Attach/elect for Quiltt run on the
 *   backend.
 * - [Cancelled] is emitted when the user dismisses the surface without completing.
 * - [Failed] is emitted for terminal errors that can't be retried in-flow.
 */
sealed class FrameResult {
    /** Emitted when the user completes the flow. [id] is the resource produced by the flow. */
    data class Completed(val id: String) : FrameResult()

    /** Emitted when the user dismisses the surface without completing. */
    data object Cancelled : FrameResult()

    /**
     * Emitted for terminal errors that cannot be retried in-flow.
     *
     * @property error The underlying exception that caused the failure.
     */
    data class Failed(val error: Throwable) : FrameResult()
}

/**
 * Thrown when [FrameNetworking.initializeWithAPIKey] has not been called before a Frame
 * SDK component is used, or when required configuration values are missing or invalid.
 *
 * @param message Description of the configuration problem.
 */
class FrameConfigurationError(message: String) : RuntimeException(message)

/** Raised from [FrameResult.Failed] for a checkout-flow charge outcome the caller should message distinctly. */
sealed class FrameCheckoutError(message: String) : Exception(message) {
    /** The issuer declined the charge, optionally with a message safe to show the cardholder. */
    class Declined(
        /** Message safe to show the cardholder, or null when the API gave none. */
        val cardholderMessage: String?
    ) : FrameCheckoutError(cardholderMessage ?: "Your card was declined. Try another payment method.")

    /** The charge did not reach a terminal state in time. Not a decline: it may still settle. */
    class Unresolved : FrameCheckoutError("We could not confirm this payment. Check your bank before trying again.")

    /** A 3D Secure challenge was required but could not be started. */
    class ThreeDSecureUnavailable : FrameCheckoutError("Card verification could not be started. Please try again.")

    /** User-facing message for the toast surface, prefixed to match [NetworkingError.toastMessage]. */
    fun toastMessage(): String = "Error: $message"
}
