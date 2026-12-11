package com.framepayments.frameonboarding.classes

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.framepayments.framesdk.accounts.AccountObjects
import com.framepayments.framesdk_ui.theme.FrameTheme

internal class OnboardingState(
    startStep: OnboardingStep = OnboardingStep.VerificationWelcome
) {
    var currentStep by mutableStateOf(startStep)
        private set

    fun goTo(step: OnboardingStep) {
        currentStep = step
    }
}

/**
 * Represents a single screen in the onboarding flow.
 *
 * The ordered list of steps is computed from [OnboardingConfig.requiredCapabilities] by
 * [com.framepayments.frameonboarding.classes.computeOrderedSteps]. Merchants do not create
 * or navigate steps directly; use [OnboardingContainerView] to drive the full flow.
 */
sealed class OnboardingStep {
    /** Introductory welcome screen shown at the start of the flow. */
    data object VerificationWelcome: OnboardingStep()
    /** Screen collecting personal information and phone/DOB for identity verification. */
    data object VerifyIdentification: OnboardingStep()
    /** Screen checking the customer's geolocation for compliance. */
    data object GeolocationVerification: OnboardingStep()
    /** Screen listing the customer's existing payment methods for selection. */
    data object SelectPaymentMethod: OnboardingStep()
    /** Screen for adding a new payment Card. */
    data object AddPaymentMethod: OnboardingStep()
    /** Screen for verifying the customer's Card via 3D Secure. */
    data object VerifyYourCard: OnboardingStep()
    /** Screen listing the customer's existing payout methods for selection. */
    data object SelectPayoutMethod: OnboardingStep()
    /** Screen for adding a new payout method (bank account). */
    data object AddPayoutMethod: OnboardingStep()
    /** Legal entity details for a business account. */
    data object BusinessDetails: OnboardingStep()
    /** Owners and controllers for a business account. */
    data object OwnersAndControllers: OnboardingStep()
    /** Confirmation screen shown after all verification data has been submitted. */
    data object VerificationSubmitted: OnboardingStep()
}

/**
 * Capability names that map to backend capability strings and drive the onboarding step sequence.
 *
 * Pass one or more values in [OnboardingConfig.requiredCapabilities] to control which screens
 * appear in the flow. Mirrors the iOS `FrameObjects.Capabilities` enum.
 *
 * @property apiValue The backend API string for this capability.
 */
enum class Capabilities(val apiValue: String) {
    /** Know Your Customer identity verification. */
    KYC("kyc"),
    /** KYC with pre-filled identity data via Prove. */
    KYC_PREFILL("kyc_prefill"),
    /** Government-issued photo ID verification via Persona. */
    IDV("idv"),
    /** Phone number verification via OTP. */
    PHONE_VERIFICATION("phone_verification"),
    /** Creator Shield fraud-protection capability. */
    CREATOR_SHIELD("creator_shield"),
    /** Card ownership verification via 3D Secure. */
    CARD_VERIFICATION("card_verification"),
    /** Ability to send funds from a Card. */
    CARD_SEND("card_send"),
    /** Ability to receive funds to a Card. */
    CARD_RECEIVE("card_receive"),
    /** Billing address verification. */
    ADDRESS_VERIFICATION("address_verification"),
    /** Bank account ownership verification. */
    BANK_ACCOUNT_VERIFICATION("bank_account_verification"),
    /** Ability to send funds from a bank account. */
    BANK_ACCOUNT_SEND("bank_account_send"),
    /** Ability to receive funds to a bank account. */
    BANK_ACCOUNT_RECEIVE("bank_account_receive"),
    /** Geographic compliance check. */
    GEO_COMPLIANCE("geo_compliance"),
    /** Age verification (must be 18+). */
    AGE_VERIFICATION("age_verification")
}

/** Mirrors the server's `Accounts::Capabilities::DependencyGraph::EDGES`. */
private val capabilityDependencyEdges: Map<Capabilities, List<Capabilities>> = mapOf(
    Capabilities.KYC_PREFILL to listOf(Capabilities.KYC, Capabilities.PHONE_VERIFICATION),
    Capabilities.CREATOR_SHIELD to listOf(Capabilities.KYC, Capabilities.AGE_VERIFICATION),
    Capabilities.KYC to listOf(Capabilities.PHONE_VERIFICATION)
)

/** Transitive closure of what these capabilities drag in with them, themselves included. */
fun capabilitiesWithDependencies(capabilities: List<Capabilities>): Set<Capabilities> {
    val reached = mutableSetOf<Capabilities>()
    val pending = capabilities.toMutableList()
    while (pending.isNotEmpty()) {
        val capability = pending.removeAt(pending.size - 1)
        if (!reached.add(capability)) continue
        pending.addAll(capabilityDependencyEdges[capability].orEmpty())
    }
    return reached
}

/**
 */
internal enum class OnboardingFlowSegment(val order: Int, val analyticsName: String) {
    PERSONAL_INFORMATION(0, "personalInformation"),
    BUSINESS_DETAILS(1, "businessDetails"),
    OWNERS_AND_CONTROLLERS(2, "ownersAndControllers"),
    CONFIRM_PAYMENT_METHOD(3, "confirmPaymentMethod"),
    CONFIRM_PAYOUT_METHOD(4, "confirmBankAccount"),
    VERIFICATION_SUBMITTED(5, "verificationSubmitted")
}

internal fun Capabilities.toFlowSegment(): OnboardingFlowSegment = when (this) {
    Capabilities.KYC, Capabilities.KYC_PREFILL, Capabilities.IDV, Capabilities.PHONE_VERIFICATION, Capabilities.CREATOR_SHIELD,
    Capabilities.AGE_VERIFICATION, Capabilities.GEO_COMPLIANCE ->
        OnboardingFlowSegment.PERSONAL_INFORMATION
    Capabilities.CARD_VERIFICATION, Capabilities.CARD_SEND, Capabilities.CARD_RECEIVE, Capabilities.ADDRESS_VERIFICATION ->
        OnboardingFlowSegment.CONFIRM_PAYMENT_METHOD
    Capabilities.BANK_ACCOUNT_VERIFICATION, Capabilities.BANK_ACCOUNT_SEND, Capabilities.BANK_ACCOUNT_RECEIVE ->
        OnboardingFlowSegment.CONFIRM_PAYOUT_METHOD
}

internal fun OnboardingFlowSegment.toSteps(): List<OnboardingStep> = when (this) {
    OnboardingFlowSegment.PERSONAL_INFORMATION -> listOf(
        OnboardingStep.VerificationWelcome,
        OnboardingStep.VerifyIdentification
    )
    OnboardingFlowSegment.CONFIRM_PAYMENT_METHOD -> listOf(
        OnboardingStep.SelectPaymentMethod,
        OnboardingStep.AddPaymentMethod
    )
    OnboardingFlowSegment.CONFIRM_PAYOUT_METHOD -> listOf(
        OnboardingStep.SelectPayoutMethod,
        OnboardingStep.AddPayoutMethod
    )
    OnboardingFlowSegment.BUSINESS_DETAILS -> listOf(OnboardingStep.BusinessDetails)
    OnboardingFlowSegment.OWNERS_AND_CONTROLLERS -> listOf(OnboardingStep.OwnersAndControllers)
    OnboardingFlowSegment.VERIFICATION_SUBMITTED -> listOf(OnboardingStep.VerificationSubmitted)
}

/**
 * Builds the ordered list of onboarding steps from required capabilities.
 *
 * [originallyRequiredCapabilities] is what the host asked for at launch. When the shrinking
 * [requiredCapabilities] list is empty because every requested capability is already granted,
 * the flow lands on the final screen rather than falling back to personal information.
 * An empty host config (nothing requested) still starts at personal information.
 */
internal fun computeFlowSegments(
    requiredCapabilities: List<Capabilities>,
    originallyRequiredCapabilities: List<Capabilities> = requiredCapabilities,
    accountType: AccountObjects.AccountType = AccountObjects.AccountType.INDIVIDUAL
): List<OnboardingFlowSegment> {
    val base = capabilityFlowSegments(requiredCapabilities, originallyRequiredCapabilities)
    if (accountType != AccountObjects.AccountType.BUSINESS) return base
    val withBusiness = (
        base.filter { it != OnboardingFlowSegment.VERIFICATION_SUBMITTED } + listOf(
            OnboardingFlowSegment.PERSONAL_INFORMATION,
            OnboardingFlowSegment.BUSINESS_DETAILS,
            OnboardingFlowSegment.OWNERS_AND_CONTROLLERS
        )
    ).distinct().sortedBy { it.order }
    return if (base.contains(OnboardingFlowSegment.VERIFICATION_SUBMITTED)) {
        withBusiness + OnboardingFlowSegment.VERIFICATION_SUBMITTED
    } else {
        withBusiness
    }
}

private fun capabilityFlowSegments(
    requiredCapabilities: List<Capabilities>,
    originallyRequiredCapabilities: List<Capabilities>
): List<OnboardingFlowSegment> {
    if (requiredCapabilities.isEmpty()) {
        return if (originallyRequiredCapabilities.isEmpty()) {
            listOf(
                OnboardingFlowSegment.PERSONAL_INFORMATION,
                OnboardingFlowSegment.VERIFICATION_SUBMITTED
            )
        } else {
            listOf(OnboardingFlowSegment.VERIFICATION_SUBMITTED)
        }
    }
    val segmentSet = requiredCapabilities.map { it.toFlowSegment() }.toMutableSet()
    return (segmentSet.sortedBy { it.order } + OnboardingFlowSegment.VERIFICATION_SUBMITTED).distinct()
}

internal fun computeOrderedSteps(
    requiredCapabilities: List<Capabilities>,
    originallyRequiredCapabilities: List<Capabilities> = requiredCapabilities,
    accountType: AccountObjects.AccountType = AccountObjects.AccountType.INDIVIDUAL
): List<OnboardingStep> {
    return computeFlowSegments(requiredCapabilities, originallyRequiredCapabilities, accountType)
        .flatMap { it.toSteps() }
}

internal fun OnboardingStep.toFlowSegment(): OnboardingFlowSegment = when (this) {
    OnboardingStep.VerificationWelcome,
    OnboardingStep.VerifyIdentification,
    OnboardingStep.GeolocationVerification -> OnboardingFlowSegment.PERSONAL_INFORMATION
    OnboardingStep.SelectPaymentMethod,
    OnboardingStep.AddPaymentMethod,
    OnboardingStep.VerifyYourCard -> OnboardingFlowSegment.CONFIRM_PAYMENT_METHOD
    OnboardingStep.SelectPayoutMethod,
    OnboardingStep.AddPayoutMethod -> OnboardingFlowSegment.CONFIRM_PAYOUT_METHOD
    OnboardingStep.BusinessDetails -> OnboardingFlowSegment.BUSINESS_DETAILS
    OnboardingStep.OwnersAndControllers -> OnboardingFlowSegment.OWNERS_AND_CONTROLLERS
    OnboardingStep.VerificationSubmitted -> OnboardingFlowSegment.VERIFICATION_SUBMITTED
}

/**
 * Terminal outcome of an onboarding session delivered to the merchant via the
 * [OnboardingContainerView] `onResult` callback.
 */
sealed class OnboardingResult {
    /** The customer dismissed the onboarding flow before completing all steps. */
    data object Cancelled : OnboardingResult()

    /**
     * All required capability steps were completed and every one was granted.
     *
     * @property paymentMethodId ID of the payment method added during the flow, if any.
     * @property accountId ID of the onboarded Frame account. Needed to scope follow-up calls,
     *   and present even when no payment method was added.
     */
    data class Completed(
        val paymentMethodId: String?,
        val accountId: String? = null
    ) : OnboardingResult()

    /**
     * The flow ran to completion but the applicant was not approved.
     *
     * @property paymentMethodId ID of the payment method added during the flow, if any.
     * @property accountId ID of the onboarded Frame account. Still returned — the account
     *   exists and the host needs it to scope a retry or a status check.
     * @property outcome The applicant's actual verification status.
     */
    data class FinishedUnverified(
        val paymentMethodId: String?,
        val outcome: OnboardingOutcome,
        val accountId: String? = null
    ) : OnboardingResult()

    /**
     * The onboarding flow encountered an unrecoverable error.
     *
     * @property message Human-readable description of the failure.
     */
    data class Failed(val message: String) : OnboardingResult()
}

/**
 * Configuration for an onboarding session passed to [OnboardingContainerView].
 *
 * @property accountId Pre-existing Frame account ID to resume onboarding for, or null to create
 *   a new account during the flow.
 * @property clientSecret Onboarding-session token (`onb_sess_…`) minted by your backend
 *   (`POST /v1/onboarding_sessions`). Required. Every onboarding request authenticates with it,
 *   scoping the flow to a single account.
 * @property requiredCapabilities Capabilities the customer must satisfy; determines which
 *   onboarding steps are shown.
 * @property skipInitNetwork When true, suppresses network calls during ViewModel init (for
 *   Compose previews and design tools).
 * @property theme Optional [FrameTheme] applied to all onboarding screens. Defaults to
 *   [FrameTheme.default] when null.
 * @property showIntroScreen When false (default), the "Verify Your Identity" welcome screen is omitted
 *   and the first capability-driven step is shown immediately.
 * @property showCompletionScreen When false, the "Verification Submitted" screen is omitted
 *   and the flow completes immediately after the last capability step.
 * @property accountType Which flow to present. [AccountObjects.AccountType.BUSINESS] requires an
 *   existing business account. Defaults to individual so existing callers stay on that flow.
 * @property bankLinkAppLauncherUrl HTTPS App Link the Quiltt Connector uses for OAuth bank
 *   redirects. Merchants must host this URL and declare it in their Android App Links manifest.
 *   Defaults to [com.framepayments.frameonboarding.quiltt.QuilttConnectorService.DEFAULT_APP_LAUNCHER_URL].
 */
data class OnboardingConfig(
    val accountId: String? = null,
    val clientSecret: String,
    val requiredCapabilities: List<Capabilities> = emptyList(),
    val accountType: AccountObjects.AccountType = AccountObjects.AccountType.INDIVIDUAL,
    val skipInitNetwork: Boolean = false,
    val theme: FrameTheme? = null,
    val showIntroScreen: Boolean = false,
    val showCompletionScreen: Boolean = true,
    val bankLinkAppLauncherUrl: String =
        com.framepayments.frameonboarding.quiltt.QuilttConnectorService.DEFAULT_APP_LAUNCHER_URL,
) {
    init {
        require(clientSecret.isNotBlank()) {
            "OnboardingConfig.clientSecret is required. Mint it on your backend with POST /v1/onboarding_sessions."
        }
    }
}

internal data class PaymentMethodSummary(
    val id: String,
    val brand: String,
    val last4: String,
    val exp: String,
    val hasBillingAddress: Boolean = true
)

/**
 * Mutable draft state for the manual card entry form used when Evervault UI is unavailable.
 *
 * @property cardNumber Raw card number digits as entered by the customer.
 * @property expiryMonth Two-digit expiration month (e.g. "01").
 * @property expiryYear Two- or four-digit expiration year (e.g. "26" or "2026").
 * @property cvc Three- or four-digit card security code.
 */
data class PaymentCardDraft(
    val cardNumber: String = "",
    val expiryMonth: String = "",
    val expiryYear: String = "",
    val cvc: String = ""
)

/**
 * Mutable draft state for the ACH bank account form.
 *
 * @property routingNumber US 9-digit ABA routing number.
 * @property accountNumber Bank account number (4–17 digits).
 * @property accountTypeLabel Human-readable account type selected by the customer ("Checking" or "Savings").
 */
data class BankAccountDraft(
    val routingNumber: String = "",
    val accountNumber: String = "",
    val accountTypeLabel: String = "Checking"
)

internal data class OnboardingData(
    // Step 1: Payment Methods
    val selectedPaymentMethodId: String? = null,
    val cardVerificationCode: String? = null,

    // Step 3: Payout Methods
    val selectedPayoutMethodId: String? = null,
    /**
     * Pending Quiltt bank-link id after Connector success. Continues the payout step without
     * client elect. Cleared when the customer picks another saved method or completes Plaid /
     * manual add.
     */
    val selectedBankLinkId: String? = null,

    // Personal information (collected in UserIdentificationView)
    val firstName: String? = null,
    val lastName: String? = null,
    val email: String? = null,
    val dateOfBirth: String? = null,
    val ssnLast4: String? = null,
    val addressLine1: String? = null,
    val addressLine2: String? = null,
    val city: String? = null,
    val stateCode: String? = null,
    val postalCode: String? = null,
    val country: String? = null,
    val phoneNumber: String? = null,
    // Government-ID (Persona) no-SSN verification. When [identityVerifiedViaGovId] is true the
    // customer verified with a government ID instead of an SSN: the SSN input is optional and
    // omitted from account submit. [govIdInquiryId] is the Persona inquiry that produced it.
    val identityVerifiedViaGovId: Boolean = false,
    val govIdInquiryId: String? = null,
    // Set from the account's capabilities: `individual.identity_document` (backend step-up, so
    // Persona runs on Continue) and `individual.kyc` (rejected details the applicant must correct).
    val identityDocumentRequired: Boolean = false,
    val correctedKycDetailsRequired: Boolean = false,
    // IDs set after API calls
    val customerIdentityId: String? = null,
    val resolvedAccountId: String? = null,
) {
    /** A demand for corrected details outranks both gov-ID signals — a hidden SSN field can't be fixed. */
    val skipsSsnEntry: Boolean
        get() = !correctedKycDetailsRequired && (identityVerifiedViaGovId || identityDocumentRequired)
}

internal interface OnboardingCoordinator {
    val config: OnboardingConfig

    /** host app calls this to start */
    fun start()

    /** SDK calls this when user finishes or exits */
    fun finish(result: OnboardingResult)

    /** SDK calls this to move between screens */
    fun goTo(step: OnboardingStep)

    /** host app can call to close */
    fun cancel() = finish(OnboardingResult.Cancelled)
}
