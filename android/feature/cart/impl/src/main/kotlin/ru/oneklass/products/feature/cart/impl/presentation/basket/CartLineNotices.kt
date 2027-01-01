package ru.oneklass.products.feature.cart.impl.presentation.basket

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.ErrorOutline
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.outlined.WarningAmber
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.dimensionResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import ru.oneklass.products.core.designsystem.R as DesignR
import ru.oneklass.products.core.designsystem.format.MoneyFormatter
import ru.oneklass.products.core.designsystem.theme.palette
import ru.oneklass.products.feature.cart.impl.R

@Composable
internal fun CartLineNotices(
    line: CartLineUiModel,
    retryEnabled: Boolean,
    accessibilityTitle: String,
    onIntent: (CartIntent) -> Unit
) {
    val previousUnitPrice = line.previousUnitPrice
    if (previousUnitPrice != null && previousUnitPrice != line.unitPrice) {
        val oldPrice = MoneyFormatter.formatPlain(previousUnitPrice)
        val newPrice = MoneyFormatter.formatPlain(line.unitPrice)
        LineNoticeBanner(
            text = stringResource(R.string.basket_line_price_changed, oldPrice, newPrice),
            icon = Icons.Outlined.WarningAmber,
            backgroundColor = palette.addBg,
            borderColor = palette.addBorder,
            contentColor = palette.addInk
        )
    }

    when (val availability = line.availability) {
        CartLineAvailability.InStock -> Unit
        is CartLineAvailability.LowStock -> {
            val message = if (availability.availableQuantity != null) {
                stringResource(R.string.basket_line_low_stock_limit, availability.availableQuantity)
            } else {
                stringResource(R.string.basket_line_low_stock)
            }
            LineNoticeBanner(
                text = message,
                icon = Icons.Outlined.WarningAmber,
                backgroundColor = palette.addBg,
                borderColor = palette.addBorder,
                contentColor = palette.addInk
            )
        }
        CartLineAvailability.Unavailable -> {
            LineNoticeBanner(
                text = stringResource(R.string.basket_line_unavailable),
                icon = Icons.Outlined.ErrorOutline,
                backgroundColor = palette.dangerBg,
                borderColor = palette.danger,
                contentColor = palette.danger
            )
        }
    }

    if (line.confirmedQuantity == 0 && !line.isUnavailable) {
        LineNoticeBanner(
            text = stringResource(R.string.basket_line_zero_quantity),
            icon = Icons.Outlined.Info,
            backgroundColor = palette.surfaceTint,
            borderColor = palette.lineStrong,
            contentColor = palette.muted
        )
    }

    if (line.isUpdating) {
        LineNoticeBanner(
            text = stringResource(R.string.basket_line_updating),
            icon = Icons.Outlined.Info,
            backgroundColor = palette.surfaceTint,
            borderColor = palette.line,
            contentColor = palette.muted
        )
    }

    val errorMessage = line.saveErrorMessage?.takeIf { it.isNotBlank() }
    if (errorMessage != null) {
        SaveErrorNotice(
            errorMessage = errorMessage,
            confirmedQuantity = line.confirmedQuantity,
            retryQuantity = line.retryQuantity,
            retryEnabled = retryEnabled,
            accessibilityTitle = accessibilityTitle,
            onRetry = { targetQty ->
                onIntent(CartIntent.RetryLineSave(line.lineId, line.variantId, targetQty))
            }
        )
    }
}

@Composable
private fun SaveErrorNotice(
    errorMessage: String,
    confirmedQuantity: Int,
    retryQuantity: Int?,
    retryEnabled: Boolean,
    accessibilityTitle: String,
    onRetry: (Int) -> Unit
) {
    val lineWidth = dimensionResource(DesignR.dimen.ds_line)
    val shape = RoundedCornerShape(dimensionResource(DesignR.dimen.ds_control_corner))
    val retryCd = stringResource(R.string.basket_line_retry_cd, accessibilityTitle)
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .background(palette.dangerBg, shape)
            .border(lineWidth, palette.danger, shape)
            .padding(
                horizontal = dimensionResource(R.dimen.basket_notice_padding_h),
                vertical = dimensionResource(R.dimen.basket_notice_padding_v)
            ),
        verticalArrangement = Arrangement.spacedBy(dimensionResource(DesignR.dimen.ds_xs))
    ) {
        Row(
            horizontalArrangement = Arrangement.spacedBy(dimensionResource(DesignR.dimen.ds_compact_gap)),
            verticalAlignment = Alignment.Top
        ) {
            Icon(
                imageVector = Icons.Outlined.ErrorOutline,
                contentDescription = null,
                tint = palette.danger,
                modifier = Modifier.size(dimensionResource(DesignR.dimen.ds_step_icon))
            )
            Column(verticalArrangement = Arrangement.spacedBy(dimensionResource(DesignR.dimen.ds_thin))) {
                Text(
                    text = errorMessage,
                    style = MaterialTheme.typography.bodySmall,
                    color = palette.danger
                )
                Text(
                    text = stringResource(R.string.basket_line_confirmed_qty, confirmedQuantity),
                    style = MaterialTheme.typography.labelSmall,
                    color = palette.danger
                )
            }
        }
        if (retryQuantity != null && retryEnabled) {
            TextButton(
                onClick = { onRetry(retryQuantity) },
                modifier = Modifier
                    .align(Alignment.End)
                    .heightIn(min = dimensionResource(DesignR.dimen.ds_touch))
                    .semantics { contentDescription = retryCd }
            ) {
                Text(
                    text = stringResource(R.string.basket_line_retry),
                    style = MaterialTheme.typography.labelMedium,
                    color = palette.danger
                )
            }
        }
    }
}

@Composable
private fun LineNoticeBanner(
    text: String,
    icon: ImageVector,
    backgroundColor: Color,
    borderColor: Color,
    contentColor: Color
) {
    val lineWidth = dimensionResource(DesignR.dimen.ds_line)
    val shape = RoundedCornerShape(dimensionResource(DesignR.dimen.ds_control_corner))
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .background(backgroundColor, shape)
            .border(lineWidth, borderColor, shape)
            .padding(
                horizontal = dimensionResource(R.dimen.basket_notice_padding_h),
                vertical = dimensionResource(R.dimen.basket_notice_padding_v)
            ),
        horizontalArrangement = Arrangement.spacedBy(dimensionResource(DesignR.dimen.ds_compact_gap)),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = contentColor,
            modifier = Modifier.size(dimensionResource(DesignR.dimen.ds_step_icon))
        )
        Text(
            text = text,
            style = MaterialTheme.typography.bodySmall,
            color = contentColor
        )
    }
}
