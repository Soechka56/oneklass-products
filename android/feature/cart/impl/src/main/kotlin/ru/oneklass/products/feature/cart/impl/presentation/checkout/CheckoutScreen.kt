package ru.oneklass.products.feature.cart.impl.presentation.checkout

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.dimensionResource
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.ImeAction
import ru.oneklass.products.core.designsystem.R as DsR
import ru.oneklass.products.core.designsystem.components.Action
import ru.oneklass.products.core.designsystem.components.GroupTitle
import ru.oneklass.products.core.designsystem.components.Hint
import ru.oneklass.products.core.designsystem.components.PairRow
import ru.oneklass.products.core.designsystem.components.Panel
import ru.oneklass.products.core.designsystem.format.MoneyFormatter
import ru.oneklass.products.core.designsystem.layout.WindowLayout
import ru.oneklass.products.core.designsystem.layout.windowLayoutFor
import ru.oneklass.products.core.designsystem.theme.palette
import ru.oneklass.products.core.model.FulfillmentType
import ru.oneklass.products.feature.cart.api.domain.model.CheckoutFailureReason
import ru.oneklass.products.feature.cart.impl.R

private const val MAX_PICKUP_COMMENT_LINES = 3

@Composable
fun CheckoutScreen(state: CheckoutUiState, onIntent: (CheckoutIntent) -> Unit, modifier: Modifier = Modifier) {
    val editable = isCheckoutEditable(state)
    val dockState = resolveCheckoutDockState(state)
    val sectionGap = dimensionResource(R.dimen.checkout_section_gap)
    val bottomSpacer = dimensionResource(R.dimen.checkout_bottom_spacer)

    Surface(
        modifier = modifier.fillMaxSize(),
        color = palette.bg,
        contentColor = palette.ink
    ) {
        Column(modifier = Modifier.fillMaxSize()) {
            BoxWithConstraints(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
            ) {
                val layout = windowLayoutFor(maxWidth)
                if (layout == WindowLayout.Wide) {
                    Row(
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(horizontal = sectionGap),
                        horizontalArrangement = Arrangement.spacedBy(sectionGap)
                    ) {
                        LazyColumn(
                            modifier = Modifier
                                .weight(1f)
                                .fillMaxHeight(),
                            contentPadding = PaddingValues(vertical = sectionGap),
                            verticalArrangement = Arrangement.spacedBy(sectionGap)
                        ) {
                            primaryCheckoutItems(state = state, editable = editable, onIntent = onIntent)
                            item(key = "left_bottom_spacer", contentType = "spacer") {
                                Spacer(modifier = Modifier.height(bottomSpacer))
                            }
                        }
                        LazyColumn(
                            modifier = Modifier
                                .weight(1f)
                                .fillMaxHeight(),
                            contentPadding = PaddingValues(vertical = sectionGap),
                            verticalArrangement = Arrangement.spacedBy(sectionGap)
                        ) {
                            secondaryCheckoutItems(state = state)
                            item(key = "right_bottom_spacer", contentType = "spacer") {
                                Spacer(modifier = Modifier.height(bottomSpacer))
                            }
                        }
                    }
                } else {
                    LazyColumn(
                        modifier = Modifier.fillMaxSize(),
                        contentPadding = PaddingValues(sectionGap),
                        verticalArrangement = Arrangement.spacedBy(sectionGap)
                    ) {
                        primaryCheckoutItems(state = state, editable = editable, onIntent = onIntent)
                        secondaryCheckoutItems(state = state)
                        item(key = "bottom_spacer", contentType = "spacer") {
                            Spacer(modifier = Modifier.height(bottomSpacer))
                        }
                    }
                }
            }
            CheckoutDockBar(dockState = dockState, onIntent = onIntent)
        }
    }

    if (state.pickupSheet.isVisible && editable) {
        CheckoutPickupModalSheet(
            state = state.pickupSheet.copy(isEditable = state.pickupSheet.isEditable && editable),
            onIntent = onIntent
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun CheckoutPickupModalSheet(state: PickupPointSheetState, onIntent: (CheckoutIntent) -> Unit) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    ModalBottomSheet(
        onDismissRequest = { onIntent(CheckoutIntent.DismissPickupSheet) },
        sheetState = sheetState,
        dragHandle = null,
        containerColor = palette.surface,
        contentColor = palette.ink
    ) {
        PickupPointSheet(
            state = state,
            onIntent = onIntent
        )
    }
}

private fun LazyListScope.primaryCheckoutItems(
    state: CheckoutUiState,
    editable: Boolean,
    onIntent: (CheckoutIntent) -> Unit
) {
    item(key = "heading", contentType = "heading") {
        Column(verticalArrangement = Arrangement.spacedBy(dimensionResource(DsR.dimen.ds_compact_gap))) {
            Text(
                text = stringResource(R.string.checkout_title),
                style = MaterialTheme.typography.headlineSmall
            )
            Hint(text = stringResource(R.string.checkout_subtitle))
        }
    }
    if (state.submissionState !is CheckoutSubmissionState.Idle) {
        item(key = "submission_status", contentType = "status_banner") {
            SubmissionStatusSection(state = state.submissionState, onIntent = onIntent)
        }
    }
    val review = state.priceReview
    if (review is CheckoutPriceReviewState.Required && editable) {
        item(key = "price_review", contentType = "price_review") {
            CheckoutStatusBanner(
                title = stringResource(R.string.checkout_price_review_title),
                body = review.message ?: stringResource(R.string.checkout_price_review_body),
                tone = CheckoutBannerTone.WARNING,
                actionLabel = stringResource(R.string.checkout_price_review_action),
                actionEnabled = true,
                onAction = { onIntent(CheckoutIntent.ReturnToCart) }
            )
        }
    }
    item(key = "contacts", contentType = "contacts") {
        ContactsPanel(state = state, editable = editable, onIntent = onIntent)
    }
    item(key = "fulfillment", contentType = "fulfillment") {
        Panel {
            GroupTitle(text = stringResource(R.string.checkout_fulfillment_title))
            CheckoutFulfillmentSelector(
                selected = state.fulfillment,
                enabled = editable,
                onSelect = { onIntent(CheckoutIntent.SelectFulfillment(it)) }
            )
        }
    }
    item(key = "method_params", contentType = "method_params") {
        when (state.fulfillment) {
            FulfillmentType.PICKUP -> PickupSummaryPanel(
                state = state,
                editable = editable,
                onIntent = onIntent
            )
            FulfillmentType.DELIVERY -> DeliveryAddressForm(
                state = state.delivery.copy(isEditable = state.delivery.isEditable && editable),
                onIntent = onIntent
            )
        }
    }
}

private fun LazyListScope.secondaryCheckoutItems(state: CheckoutUiState) {
    item(key = "shortage_rule", contentType = "shortage_rule") {
        Panel {
            GroupTitle(text = stringResource(R.string.checkout_shortage_title))
            Hint(text = stringResource(R.string.checkout_shortage_body))
        }
    }
    item(key = "payment", contentType = "payment") {
        PaymentPanel(paymentStatus = state.paymentStatus)
    }
    item(key = "lines_header", contentType = "lines_header") {
        Panel {
            GroupTitle(text = stringResource(R.string.checkout_lines_title))
            if (state.lines.isEmpty()) {
                Hint(text = stringResource(R.string.checkout_lines_empty))
            }
        }
    }
    items(
        items = state.lines,
        key = { item -> item.lineId },
        contentType = { "checkout_line" }
    ) { line ->
        Panel {
            CheckoutLineRow(item = line)
        }
    }
    item(key = "summary", contentType = "summary") {
        CheckoutSummaryPanel(
            fulfillment = state.fulfillment,
            itemCount = totalItemCount(state.lines),
            summary = state.summary
        )
    }
}

@Composable
private fun SubmissionStatusSection(state: CheckoutSubmissionState, onIntent: (CheckoutIntent) -> Unit) {
    when (state) {
        CheckoutSubmissionState.Idle -> Unit
        CheckoutSubmissionState.Submitting -> CheckoutStatusBanner(
            title = stringResource(R.string.checkout_status_submitting_title),
            body = stringResource(R.string.checkout_status_submitting_body),
            tone = CheckoutBannerTone.INFO,
            showProgress = true
        )
        is CheckoutSubmissionState.ConfirmationRequired -> ConfirmationRequiredBanner(
            state = state,
            onIntent = onIntent
        )
        is CheckoutSubmissionState.VerifyingResult -> CheckoutStatusBanner(
            title = stringResource(R.string.checkout_status_verifying_title),
            body = state.message ?: stringResource(
                if (state.isChecking) {
                    R.string.checkout_status_verifying_checking
                } else {
                    R.string.checkout_status_verifying_body
                }
            ),
            tone = CheckoutBannerTone.WARNING,
            showProgress = state.isChecking,
            actionLabel = stringResource(R.string.checkout_dock_verify_result),
            actionEnabled = !state.isChecking,
            onAction = { onIntent(CheckoutIntent.VerifyOrderResult) }
        )
        is CheckoutSubmissionState.PaymentUnavailable -> CheckoutStatusBanner(
            title = stringResource(R.string.checkout_payment_unavailable_title),
            body = state.reason ?: stringResource(R.string.checkout_payment_unavailable_body),
            tone = CheckoutBannerTone.WARNING
        )
        is CheckoutSubmissionState.Deferred -> CheckoutStatusBanner(
            title = stringResource(R.string.checkout_status_deferred_title),
            body = state.reason ?: stringResource(R.string.checkout_status_deferred_body),
            tone = CheckoutBannerTone.INFO
        )
        is CheckoutSubmissionState.Failed -> CheckoutStatusBanner(
            title = stringResource(R.string.checkout_status_failed_title),
            body = resolveFailureBody(state),
            tone = CheckoutBannerTone.ERROR,
            actionLabel = stringResource(R.string.checkout_price_review_action),
            actionEnabled = true,
            onAction = { onIntent(CheckoutIntent.ReturnToCart) }
        )
        is CheckoutSubmissionState.Confirmed -> ConfirmedOrderSummaryCard(
            confirmed = state,
            onIntent = onIntent
        )
    }
}

@Composable
private fun ConfirmationRequiredBanner(
    state: CheckoutSubmissionState.ConfirmationRequired,
    onIntent: (CheckoutIntent) -> Unit
) {
    val confirmationBody = buildString {
        if (!state.orderNumber.isNullOrBlank()) {
            append(stringResource(R.string.checkout_status_confirmed_number, state.orderNumber))
            append('\n')
        }
        append(state.message ?: stringResource(R.string.checkout_status_confirmation_required_body))
    }
    CheckoutStatusBanner(
        title = stringResource(R.string.checkout_status_confirmation_required_title),
        body = confirmationBody,
        tone = CheckoutBannerTone.WARNING,
        actionLabel = stringResource(R.string.checkout_dock_verify_result),
        actionEnabled = true,
        onAction = { onIntent(CheckoutIntent.VerifyOrderResult) }
    )
}

@Composable
private fun ConfirmedOrderSummaryCard(
    confirmed: CheckoutSubmissionState.Confirmed,
    onIntent: (CheckoutIntent) -> Unit
) {
    val gap = dimensionResource(DsR.dimen.ds_item_gap)
    val lineWidth = dimensionResource(DsR.dimen.ds_line)
    val hasFacts = confirmed.fulfillment != null ||
        !confirmed.placeLabel.isNullOrBlank() ||
        confirmed.itemCount != null ||
        confirmed.total != null
    Surface(
        modifier = Modifier.fillMaxWidth(),
        color = palette.surfaceSoft,
        contentColor = palette.ink,
        shape = MaterialTheme.shapes.medium,
        border = BorderStroke(lineWidth, palette.lineStrong)
    ) {
        Column(
            modifier = Modifier.padding(dimensionResource(DsR.dimen.ds_panel_padding)),
            verticalArrangement = Arrangement.spacedBy(gap)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(gap)
            ) {
                Icon(
                    imageVector = Icons.Outlined.CheckCircle,
                    contentDescription = null,
                    modifier = Modifier.size(dimensionResource(DsR.dimen.ds_nav_icon)),
                    tint = palette.ink
                )
                Column(verticalArrangement = Arrangement.spacedBy(dimensionResource(DsR.dimen.ds_thin))) {
                    Text(
                        text = stringResource(R.string.checkout_status_confirmed_title),
                        style = MaterialTheme.typography.titleMedium,
                        color = palette.ink
                    )
                    val number = confirmed.orderNumber?.trim()?.takeIf { it.isNotEmpty() }
                    if (number != null) {
                        Text(
                            text = stringResource(R.string.checkout_status_confirmed_number, number),
                            style = MaterialTheme.typography.titleSmall,
                            color = palette.ink
                        )
                    }
                }
            }
            Text(
                text = stringResource(R.string.checkout_status_confirmed_body),
                style = MaterialTheme.typography.bodyMedium,
                color = palette.muted
            )
            if (hasFacts) {
                HorizontalDivider(thickness = lineWidth, color = palette.line)
                confirmed.fulfillment?.let { fulfillment ->
                    val fulfillmentLabel = stringResource(
                        if (fulfillment == FulfillmentType.PICKUP) {
                            R.string.checkout_fulfillment_pickup
                        } else {
                            R.string.checkout_fulfillment_delivery
                        }
                    )
                    PairRow(
                        label = stringResource(R.string.checkout_confirmed_fulfillment_label),
                        value = fulfillmentLabel
                    )
                }
                confirmed.placeLabel?.trim()?.takeIf { it.isNotEmpty() }?.let { place ->
                    val placeTitleRes = if (confirmed.fulfillment == FulfillmentType.DELIVERY) {
                        R.string.checkout_confirmed_delivery_address_label
                    } else {
                        R.string.checkout_confirmed_pickup_point_label
                    }
                    PairRow(
                        label = stringResource(placeTitleRes),
                        value = place
                    )
                }
                confirmed.itemCount?.takeIf { it > 0 }?.let { count ->
                    PairRow(
                        label = stringResource(R.string.checkout_confirmed_items_label),
                        value = pluralStringResource(R.plurals.checkout_items_count, count, count)
                    )
                }
                confirmed.total?.let { total ->
                    PairRow(
                        label = stringResource(R.string.checkout_confirmed_total_label),
                        value = MoneyFormatter.formatPlain(total)
                    )
                }
            }
            Action(
                title = stringResource(R.string.checkout_dock_open_order),
                onClick = { onIntent(CheckoutIntent.OpenConfirmedOrder) },
                modifier = Modifier.fillMaxWidth()
            )
        }
    }
}

@Composable
private fun ContactsPanel(state: CheckoutUiState, editable: Boolean, onIntent: (CheckoutIntent) -> Unit) {
    val nameErrorText = when (state.recipientNameError) {
        RecipientFieldError.NAME_REQUIRED -> stringResource(R.string.checkout_recipient_name_required)
        null -> null
    }
    Panel {
        GroupTitle(text = stringResource(R.string.checkout_contacts_title))
        if (!state.contactDetails.isNullOrBlank()) {
            Hint(text = state.contactDetails)
        }
        OutlinedTextField(
            value = state.recipientName,
            onValueChange = {
                if (editable) onIntent(CheckoutIntent.UpdateRecipientName(it))
            },
            modifier = Modifier.fillMaxWidth(),
            enabled = editable,
            label = { Text(stringResource(R.string.checkout_recipient_name_label)) },
            placeholder = { Text(stringResource(R.string.checkout_recipient_name_placeholder)) },
            isError = nameErrorText != null,
            supportingText = nameErrorText?.let { text ->
                {
                    Text(
                        text = text,
                        color = palette.danger,
                        style = MaterialTheme.typography.bodySmall
                    )
                }
            },
            singleLine = true,
            shape = MaterialTheme.shapes.small,
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Next)
        )
        if (state.fulfillment == FulfillmentType.PICKUP) {
            OutlinedTextField(
                value = state.pickupComment,
                onValueChange = {
                    if (editable) onIntent(CheckoutIntent.UpdateComment(it))
                },
                modifier = Modifier.fillMaxWidth(),
                enabled = editable,
                label = { Text(stringResource(R.string.checkout_pickup_comment_label)) },
                placeholder = { Text(stringResource(R.string.checkout_pickup_comment_placeholder)) },
                minLines = 1,
                maxLines = MAX_PICKUP_COMMENT_LINES,
                shape = MaterialTheme.shapes.small,
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done)
            )
        }
    }
}

@Composable
private fun PickupSummaryPanel(state: CheckoutUiState, editable: Boolean, onIntent: (CheckoutIntent) -> Unit) {
    val selected = selectedPickupPoint(state)
    Panel {
        GroupTitle(text = stringResource(R.string.checkout_pickup_section_title))
        if (state.pickupPoints.isEmpty()) {
            CheckoutStatusBanner(
                title = stringResource(R.string.checkout_pickup_empty_title),
                body = stringResource(R.string.checkout_pickup_empty_hint),
                tone = CheckoutBannerTone.WARNING,
                actionLabel = if (editable) stringResource(R.string.checkout_pickup_retry) else null,
                actionEnabled = editable,
                onAction = { onIntent(CheckoutIntent.RetryPickupPoints) }
            )
        } else {
            if (selected != null) {
                Text(
                    text = selected.name,
                    style = MaterialTheme.typography.titleMedium
                )
                if (!selected.address.isNullOrBlank()) {
                    Text(
                        text = selected.address,
                        style = MaterialTheme.typography.bodyMedium,
                        color = palette.muted
                    )
                }
                if (!selected.workingHours.isNullOrBlank()) {
                    Hint(text = selected.workingHours)
                }
            } else {
                Hint(text = stringResource(R.string.checkout_pickup_not_selected))
            }
            Action(
                title = stringResource(
                    if (selected != null) R.string.checkout_pickup_change else R.string.checkout_pickup_choose
                ),
                onClick = {
                    if (editable) onIntent(CheckoutIntent.OpenPickupSheet)
                },
                modifier = Modifier.fillMaxWidth(),
                enabled = editable
            )
        }
    }
}

@Composable
private fun PaymentPanel(paymentStatus: CheckoutPaymentStatus) {
    Panel {
        GroupTitle(text = stringResource(R.string.checkout_payment_title))
        when (paymentStatus) {
            is CheckoutPaymentStatus.Unavailable -> CheckoutStatusBanner(
                title = stringResource(R.string.checkout_payment_unavailable_title),
                body = paymentStatus.reason ?: stringResource(R.string.checkout_payment_unavailable_body),
                tone = CheckoutBannerTone.WARNING
            )
            CheckoutPaymentStatus.PendingConfirmation -> {
                Text(
                    text = stringResource(R.string.checkout_payment_pending_title),
                    style = MaterialTheme.typography.titleSmall
                )
                Hint(text = stringResource(R.string.checkout_payment_pending_body))
            }
            is CheckoutPaymentStatus.Available -> {
                val label = paymentStatus.methodLabel.ifBlank {
                    stringResource(R.string.checkout_payment_unpaid_allowed_title)
                }
                Text(
                    text = label,
                    style = MaterialTheme.typography.titleSmall
                )
                if (paymentStatus.isUnpaidAllowed) {
                    Hint(text = stringResource(R.string.checkout_payment_unpaid_allowed_body))
                }
            }
        }
    }
}

@Composable
private fun resolveFailureBody(state: CheckoutSubmissionState.Failed): String = when (state.reason) {
    CheckoutFailureReason.PAYMENT_NOT_COMPLETED -> stringResource(R.string.checkout_error_payment_not_completed)
    CheckoutFailureReason.INSUFFICIENT_STOCK -> stringResource(R.string.checkout_error_insufficient_stock)
    CheckoutFailureReason.PRODUCT_UNAVAILABLE -> stringResource(R.string.checkout_error_product_unavailable)
    CheckoutFailureReason.DELIVERY_METHOD_REQUIRED -> stringResource(R.string.checkout_error_delivery_method_required)
    CheckoutFailureReason.DELIVERY_METHOD_NOT_APPLICABLE ->
        stringResource(R.string.checkout_error_delivery_method_not_applicable)
    CheckoutFailureReason.ADDRESS_REQUIRED -> stringResource(R.string.checkout_error_address_required)
    CheckoutFailureReason.EMPTY_CHECKOUT -> stringResource(R.string.checkout_error_empty_checkout)
    CheckoutFailureReason.CHECKOUT_NOT_FOUND -> stringResource(R.string.checkout_error_checkout_not_found)
    CheckoutFailureReason.UNAUTHORIZED -> stringResource(R.string.checkout_error_unauthorized)
    CheckoutFailureReason.GENERIC -> state.message?.takeIf { it.isNotBlank() }
        ?: stringResource(R.string.checkout_error_generic)
}
