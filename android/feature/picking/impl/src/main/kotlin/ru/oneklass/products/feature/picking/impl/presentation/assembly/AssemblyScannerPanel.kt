package ru.oneklass.products.feature.picking.impl.presentation.assembly

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Block
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.ErrorOutline
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.outlined.QrCodeScanner
import androidx.compose.material.icons.outlined.WarningAmber
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.dimensionResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import ru.oneklass.products.core.designsystem.R as DsR
import ru.oneklass.products.core.designsystem.components.Action
import ru.oneklass.products.core.designsystem.components.Hint
import ru.oneklass.products.core.designsystem.components.Panel
import ru.oneklass.products.core.designsystem.theme.palette
import ru.oneklass.products.feature.picking.impl.R

@Composable
internal fun ScannerPanel(
    barcodeDraft: String,
    feedback: ScanFeedbackUi,
    canSubmit: Boolean,
    inputEnabled: Boolean,
    onDraftChange: (String) -> Unit,
    onSubmit: () -> Unit,
    modifier: Modifier = Modifier
) {
    val itemGap = dimensionResource(DsR.dimen.ds_item_gap)
    val iconSize = dimensionResource(DsR.dimen.ds_nav_icon)
    Panel(modifier = modifier) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(itemGap)
        ) {
            Icon(
                imageVector = Icons.Outlined.QrCodeScanner,
                contentDescription = null,
                modifier = Modifier.size(iconSize),
                tint = palette.primary
            )
            Text(
                text = stringResource(R.string.assembly_scan_title),
                style = MaterialTheme.typography.titleMedium
            )
        }
        OutlinedTextField(
            value = barcodeDraft,
            onValueChange = onDraftChange,
            modifier = Modifier.fillMaxWidth(),
            enabled = inputEnabled,
            label = { Text(stringResource(R.string.assembly_scan_input_label)) },
            placeholder = { Text(stringResource(R.string.assembly_scan_input_placeholder)) },
            singleLine = true,
            keyboardOptions = KeyboardOptions(
                keyboardType = KeyboardType.Number,
                imeAction = ImeAction.Done
            ),
            keyboardActions = KeyboardActions(
                onDone = { if (canSubmit) onSubmit() }
            ),
            colors = OutlinedTextFieldDefaults.colors(
                focusedBorderColor = palette.primary,
                unfocusedBorderColor = palette.lineStrong,
                focusedTextColor = palette.ink,
                unfocusedTextColor = palette.ink,
                disabledBorderColor = palette.line,
                disabledTextColor = palette.muted,
                focusedLabelColor = palette.primary,
                unfocusedLabelColor = palette.muted,
                cursorColor = palette.primary
            )
        )
        Action(
            title = stringResource(R.string.assembly_scan_submit),
            onClick = onSubmit,
            enabled = canSubmit,
            modifier = Modifier.fillMaxWidth()
        )
        Hint(text = stringResource(R.string.assembly_scan_hint))
        ScanFeedbackCard(feedback = feedback)
    }
}

@Composable
internal fun ScanFeedbackCard(feedback: ScanFeedbackUi, modifier: Modifier = Modifier) {
    val presentation = scanFeedbackPresentation(feedback)
    val borderWidth = dimensionResource(DsR.dimen.ds_line)
    val spaceXs = dimensionResource(DsR.dimen.ds_xs)
    val itemGap = dimensionResource(DsR.dimen.ds_item_gap)
    val iconSize = dimensionResource(DsR.dimen.ds_nav_icon)
    Surface(
        modifier = modifier
            .fillMaxWidth()
            .semantics { liveRegion = LiveRegionMode.Polite },
        shape = MaterialTheme.shapes.small,
        color = presentation.containerColor,
        contentColor = presentation.contentColor,
        border = BorderStroke(borderWidth, presentation.borderColor)
    ) {
        Row(
            modifier = Modifier.padding(itemGap),
            verticalAlignment = Alignment.Top,
            horizontalArrangement = Arrangement.spacedBy(itemGap)
        ) {
            if (presentation.showProgress) {
                CircularProgressIndicator(
                    modifier = Modifier.size(dimensionResource(DsR.dimen.ds_progress_small)),
                    color = presentation.contentColor,
                    strokeWidth = dimensionResource(DsR.dimen.ds_progress_stroke)
                )
            } else {
                Icon(
                    imageVector = presentation.icon,
                    contentDescription = null,
                    modifier = Modifier.size(iconSize),
                    tint = presentation.iconTint
                )
            }
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(spaceXs)
            ) {
                Text(
                    text = presentation.title,
                    style = MaterialTheme.typography.titleSmall
                )
                presentation.body?.let { bodyText ->
                    Text(
                        text = bodyText,
                        style = MaterialTheme.typography.bodySmall
                    )
                }
            }
        }
    }
}

private data class ScanFeedbackPresentation(
    val title: String,
    val body: String?,
    val containerColor: Color,
    val contentColor: Color,
    val borderColor: Color,
    val iconTint: Color,
    val icon: ImageVector,
    val showProgress: Boolean = false
)

@Composable
private fun scanFeedbackPresentation(feedback: ScanFeedbackUi): ScanFeedbackPresentation {
    val colors = palette
    return when (feedback) {
        ScanFeedbackUi.Idle -> ScanFeedbackPresentation(
            title = stringResource(R.string.assembly_scan_idle),
            body = null,
            containerColor = colors.surfaceSoft,
            contentColor = colors.ink,
            borderColor = colors.line,
            iconTint = colors.muted,
            icon = Icons.Outlined.Info
        )
        is ScanFeedbackUi.Submitting -> ScanFeedbackPresentation(
            title = if (feedback.barcode.isNullOrBlank()) {
                stringResource(R.string.assembly_scan_submitting)
            } else {
                stringResource(R.string.assembly_scan_submitting_code, feedback.barcode)
            },
            body = null,
            containerColor = colors.surfaceTint,
            contentColor = colors.ink,
            borderColor = colors.lineStrong,
            iconTint = colors.ink,
            icon = Icons.Outlined.Info,
            showProgress = true
        )
        is ScanFeedbackUi.PackCounted -> ScanFeedbackPresentation(
            title = stringResource(R.string.assembly_scan_counted_title),
            body = stringResource(
                R.string.assembly_scan_counted_body,
                feedback.productName,
                feedback.confirmedPickedQty,
                feedback.requiredQty
            ),
            containerColor = colors.addBg,
            contentColor = colors.addInk,
            borderColor = colors.addBorder,
            iconTint = colors.addInk,
            icon = Icons.Outlined.CheckCircle
        )
        is ScanFeedbackUi.ExtraItem -> ScanFeedbackPresentation(
            title = stringResource(R.string.assembly_scan_extra_title),
            body = stringResource(
                R.string.assembly_scan_extra_body,
                feedback.productName,
                feedback.confirmedPickedQty,
                feedback.requiredQty
            ),
            containerColor = colors.primarySoft,
            contentColor = colors.ink,
            borderColor = colors.primary,
            iconTint = colors.primary,
            icon = Icons.Outlined.WarningAmber
        )
        is ScanFeedbackUi.WrongBarcode -> wrongBarcodePresentation(feedback)
        is ScanFeedbackUi.ExpiredBatch -> expiredBatchPresentation(feedback)
        is ScanFeedbackUi.Rejected -> ScanFeedbackPresentation(
            title = stringResource(R.string.assembly_scan_rejected_title),
            body = feedback.message,
            containerColor = colors.dangerBg,
            contentColor = colors.danger,
            borderColor = colors.danger,
            iconTint = colors.danger,
            icon = Icons.Outlined.ErrorOutline
        )
    }
}

@Composable
private fun wrongBarcodePresentation(feedback: ScanFeedbackUi.WrongBarcode): ScanFeedbackPresentation {
    val colors = palette
    val reasonText = stringResource(
        when (feedback.reason) {
            WrongBarcodeReason.NOT_FOUND -> R.string.assembly_scan_wrong_not_found
            WrongBarcodeReason.NOT_IN_ORDER -> R.string.assembly_scan_wrong_not_in_order
        }
    )
    val body = if (feedback.barcode.isNullOrBlank()) {
        reasonText
    } else {
        "$reasonText ${stringResource(R.string.assembly_scan_wrong_code_suffix, feedback.barcode)}"
    }
    return ScanFeedbackPresentation(
        title = stringResource(R.string.assembly_scan_wrong_title),
        body = body,
        containerColor = colors.dangerBg,
        contentColor = colors.danger,
        borderColor = colors.danger,
        iconTint = colors.danger,
        icon = Icons.Outlined.ErrorOutline
    )
}

@Composable
private fun expiredBatchPresentation(feedback: ScanFeedbackUi.ExpiredBatch): ScanFeedbackPresentation {
    val colors = palette
    val productLine = when {
        !feedback.productName.isNullOrBlank() && !feedback.batchLabel.isNullOrBlank() -> stringResource(
            R.string.assembly_scan_expired_product,
            feedback.productName,
            feedback.batchLabel
        )
        !feedback.productName.isNullOrBlank() -> feedback.productName
        else -> null
    }
    val details = buildList {
        productLine?.let(::add)
        feedback.expiryLabel?.takeIf { it.isNotBlank() }?.let { date ->
            add(stringResource(R.string.assembly_scan_expired_date, date))
        }
        add(stringResource(R.string.assembly_scan_expired_body))
    }.joinToString(separator = "\n")
    return ScanFeedbackPresentation(
        title = stringResource(R.string.assembly_scan_expired_title),
        body = details,
        containerColor = colors.dangerBg,
        contentColor = colors.danger,
        borderColor = colors.danger,
        iconTint = colors.danger,
        icon = Icons.Outlined.Block
    )
}
