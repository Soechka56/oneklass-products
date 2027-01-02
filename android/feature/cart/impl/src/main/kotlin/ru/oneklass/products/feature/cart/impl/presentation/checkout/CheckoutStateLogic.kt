package ru.oneklass.products.feature.cart.impl.presentation.checkout

import java.util.Locale
import ru.oneklass.products.core.designsystem.format.MoneyFormatter
import ru.oneklass.products.core.model.FulfillmentType
import ru.oneklass.products.feature.cart.api.domain.model.CartLine
import ru.oneklass.products.feature.cart.api.domain.model.CartLineIssue
import ru.oneklass.products.feature.cart.api.domain.model.CartOperationException
import ru.oneklass.products.feature.cart.api.domain.model.CheckoutAddressInput

private val COUNTRY_CODE_REGEX = Regex("^[A-Z]{2}$")
private val POSTAL_CODE_REGEX = Regex("^\\d{5,6}(-\\d{4})?$")
private val WHITESPACE_REGEX = Regex("\\s+")
private val DELIVERY_NOT_APPLICABLE_CODES = setOf("SHIPPING_METHOD_NOT_APPLICABLE", "DELIVERY_METHOD_NOT_APPLICABLE")
private val STREET_PREFIXES = listOf("ул.", "ул ", "пр.", "пр-т", "пер.", "наб.", "б-р", "ш.", "пл.")
private val HOUSE_OR_APT_PREFIXES = listOf(
    "д.",
    "д ",
    "дом ",
    "кв.",
    "кв ",
    "корп.",
    "корп ",
    "стр.",
    "стр ",
    "подъезд",
    "apt",
    "unit",
    "suite",
    "#"
)

internal fun isCheckoutEditable(state: CheckoutUiState): Boolean = when (state.submissionState) {
    CheckoutSubmissionState.Submitting,
    is CheckoutSubmissionState.ConfirmationRequired,
    is CheckoutSubmissionState.VerifyingResult,
    is CheckoutSubmissionState.Confirmed
    -> false
    CheckoutSubmissionState.Idle,
    is CheckoutSubmissionState.PaymentUnavailable,
    is CheckoutSubmissionState.Deferred,
    is CheckoutSubmissionState.Failed
    -> true
}

internal fun hasAvailablePayment(state: CheckoutUiState): Boolean =
    state.paymentStatus !is CheckoutPaymentStatus.Unavailable &&
        state.submissionState !is CheckoutSubmissionState.PaymentUnavailable

internal fun selectedPickupPoint(state: CheckoutUiState): CheckoutPickupPoint? {
    val selectedId = state.selectedPickupPointId ?: return null
    return state.pickupPoints.firstOrNull { it.id == selectedId }
}

internal fun canConfirmPickupSelection(sheet: PickupPointSheetState): Boolean {
    val candidateId = sheet.pendingPointId
    return sheet.isEditable &&
        !sheet.isLoading &&
        candidateId != null &&
        sheet.points.any { it.id == candidateId }
}

internal fun totalItemCount(lines: List<CheckoutLineItem>): Int = lines.fold(0) { acc, line ->
    val safeQty = line.quantity.coerceAtLeast(0)
    (acc.toLong() + safeQty).coerceAtMost(Int.MAX_VALUE.toLong()).toInt()
}

internal fun hasCartReviewIssues(state: CheckoutUiState): Boolean =
    state.priceReview is CheckoutPriceReviewState.Required ||
        state.lines.any { it.isUnavailable || it.availabilityChanged || it.priceChanged }

internal fun isFulfillmentReady(state: CheckoutUiState): Boolean = when (state.fulfillment) {
    FulfillmentType.PICKUP -> selectedPickupPoint(state) != null
    FulfillmentType.DELIVERY -> {
        val delivery = state.delivery
        val ratesState = delivery.ratesState
        val hasConfirmedRate = ratesState is CheckoutDeliveryRatesState.Loaded &&
            delivery.selectedRateId != null &&
            ratesState.rates.any { it.id == delivery.selectedRateId }
        delivery.address.isNotBlank() &&
            delivery.addressError == null &&
            hasConfirmedRate
    }
}

internal fun canSubmitOrder(state: CheckoutUiState): Boolean = state.canSubmit &&
    (
        state.submissionState is CheckoutSubmissionState.Idle ||
            state.submissionState is CheckoutSubmissionState.Failed
        ) &&
    !hasCartReviewIssues(state) &&
    hasAvailablePayment(state) &&
    state.lines.isNotEmpty() &&
    state.recipientNameError == null &&
    isFulfillmentReady(state)

internal fun resolveCheckoutDockState(state: CheckoutUiState): CheckoutDockState {
    val confirmedTotal = (state.submissionState as? CheckoutSubmissionState.Confirmed)?.total
    val totalText = (confirmedTotal ?: state.summary.total)?.let(MoneyFormatter::formatPlain)
    return when (val submission = state.submissionState) {
        CheckoutSubmissionState.Submitting -> CheckoutDockState(
            action = CheckoutDockAction.SUBMITTING,
            enabled = false,
            showProgress = true,
            totalText = totalText
        )
        is CheckoutSubmissionState.ConfirmationRequired -> CheckoutDockState(
            action = CheckoutDockAction.VERIFY_RESULT,
            enabled = true,
            showProgress = false,
            totalText = totalText
        )
        is CheckoutSubmissionState.VerifyingResult -> CheckoutDockState(
            action = CheckoutDockAction.VERIFY_RESULT,
            enabled = !submission.isChecking,
            showProgress = submission.isChecking,
            totalText = totalText
        )
        is CheckoutSubmissionState.Confirmed -> CheckoutDockState(
            action = CheckoutDockAction.OPEN_ORDER,
            enabled = true,
            showProgress = false,
            totalText = totalText
        )
        is CheckoutSubmissionState.PaymentUnavailable,
        is CheckoutSubmissionState.Deferred
        -> if (hasCartReviewIssues(state)) {
            CheckoutDockState(
                action = CheckoutDockAction.RETURN_TO_CART,
                enabled = true,
                showProgress = false,
                totalText = totalText
            )
        } else {
            CheckoutDockState(
                action = CheckoutDockAction.SUBMIT,
                enabled = false,
                showProgress = false,
                totalText = totalText
            )
        }
        CheckoutSubmissionState.Idle,
        is CheckoutSubmissionState.Failed -> {
            if (hasCartReviewIssues(state)) {
                CheckoutDockState(
                    action = CheckoutDockAction.RETURN_TO_CART,
                    enabled = true,
                    showProgress = false,
                    totalText = totalText
                )
            } else {
                CheckoutDockState(
                    action = CheckoutDockAction.SUBMIT,
                    enabled = canSubmitOrder(state),
                    showProgress = false,
                    totalText = totalText
                )
            }
        }
    }
}

internal fun mapCheckoutLineItem(line: CartLine): CheckoutLineItem {
    val insufficientStock = line.issues
        .filterIsInstance<CartLineIssue.InsufficientStock>()
        .firstOrNull { issue ->
            val available = issue.availableQuantity
            available == null || line.quantity > available
        }
    val adjusted = line.issues.filterIsInstance<CartLineIssue.QuantityAdjusted>().lastOrNull()
    val variantAvailable = line.quantityAvailable
    val stockShort = variantAvailable != null && line.quantity > variantAvailable
    val availabilityChanged = !line.isUnavailable && (insufficientStock != null || adjusted != null || stockShort)
    val availableQty = insufficientStock?.availableQuantity ?: variantAvailable?.takeIf { stockShort }
    return CheckoutLineItem(
        lineId = line.lineId,
        title = line.productName,
        quantity = line.quantity,
        variantName = line.variantName.takeIf { it.isNotBlank() },
        totalPrice = line.totalPrice,
        isUnavailable = line.isUnavailable,
        priceChanged = line.hasPriceChange,
        availabilityChanged = availabilityChanged,
        availableQuantity = availableQty,
        adjustedFromQuantity = adjusted?.requestedQuantity
    )
}

internal fun isDeliveryMethodNotApplicableError(error: Throwable): Boolean {
    val code = (error as? CartOperationException)?.errorCode?.trim()?.uppercase(Locale.ROOT)
    return code != null && code in DELIVERY_NOT_APPLICABLE_CODES
}

internal fun parseCheckoutAddressInput(
    rawAddress: String,
    recipientName: String,
    defaultCity: String,
    defaultPostalCode: String,
    defaultCountryCode: String?,
    fallbackCountryCode: String
): CheckoutAddressInput {
    val segments = rawAddress.split(',').map { it.trim() }.filter { it.isNotEmpty() }.toMutableList()
    val baseCountry = defaultCountryCode?.trim()?.uppercase(Locale.ROOT)
        ?.takeIf { COUNTRY_CODE_REGEX.matches(it) }
        ?: fallbackCountryCode

    var countryCode = baseCountry
    if (segments.size > 1) {
        val countryIdx = segments.indexOfLast { COUNTRY_CODE_REGEX.matches(it) }
        if (countryIdx >= 0) {
            countryCode = segments.removeAt(countryIdx)
        }
    }

    var postalCode: String? = null
    if (segments.size > 1) {
        val postalIdx = segments.indexOfLast { POSTAL_CODE_REGEX.matches(it) }
        if (postalIdx >= 0) {
            postalCode = segments.removeAt(postalIdx)
        }
    }

    val extractedCity = extractCitySegment(segments)
    val street = segments.joinToString(", ").ifBlank { rawAddress.trim() }
    val resolvedPostal = postalCode ?: if (countryCode == fallbackCountryCode) defaultPostalCode else ""
    val nameParts = recipientName.trim().split(WHITESPACE_REGEX).filter { it.isNotEmpty() }

    return CheckoutAddressInput(
        streetAddress1 = street,
        city = extractedCity ?: defaultCity,
        postalCode = resolvedPostal,
        countryCode = countryCode,
        firstName = nameParts.firstOrNull().orEmpty(),
        lastName = if (nameParts.size > 1) nameParts.drop(1).joinToString(" ") else ""
    )
}

private fun extractCitySegment(segments: MutableList<String>): String? {
    val explicitIdx = if (segments.size >= 2) {
        segments.indexOfFirst { seg ->
            val lower = seg.lowercase(Locale.ROOT)
            lower.startsWith("г.") || lower.startsWith("г ")
        }
    } else {
        -1
    }
    return when {
        segments.size < 2 -> null
        explicitIdx >= 0 -> segments.removeAt(explicitIdx)
            .drop(2)
            .trim()
            .takeIf { it.isNotEmpty() }
        else -> {
            val first = segments.first()
            val secondLower = segments[1].lowercase(Locale.ROOT)
            val last = segments.last()
            val secondStartsWithHouseOrApt = HOUSE_OR_APT_PREFIXES.any { secondLower.startsWith(it) }
            when {
                looksLikeCityName(first) && !secondStartsWithHouseOrApt -> segments.removeAt(0)
                !looksLikeCityName(first) && looksLikeCityName(last) -> segments.removeAt(segments.lastIndex)
                else -> null
            }
        }
    }
}

private fun looksLikeCityName(segment: String): Boolean {
    val lower = segment.lowercase(Locale.ROOT)
    return segment.none(Char::isDigit) &&
        STREET_PREFIXES.none { lower.startsWith(it) } &&
        HOUSE_OR_APT_PREFIXES.none { lower.startsWith(it) }
}
