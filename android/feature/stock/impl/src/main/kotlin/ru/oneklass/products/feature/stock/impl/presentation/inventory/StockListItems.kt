package ru.oneklass.products.feature.stock.impl.presentation.inventory

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.ChevronRight
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.dimensionResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import ru.oneklass.products.core.designsystem.R as DesignSystemR
import ru.oneklass.products.core.designsystem.theme.StoreType
import ru.oneklass.products.core.designsystem.theme.palette
import ru.oneklass.products.feature.stock.impl.R

@Composable
internal fun InventorySearchField(query: String, onQueryChange: (String) -> Unit) {
    val touch = dimensionResource(DesignSystemR.dimen.ds_touch)
    val clearDescription = stringResource(R.string.inventory_search_clear_cd)
    val searchLabel = stringResource(R.string.inventory_search_label)
    OutlinedTextField(
        value = query,
        onValueChange = onQueryChange,
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = touch)
            .semantics { contentDescription = searchLabel },
        singleLine = true,
        textStyle = StoreType.search.copy(color = palette.ink),
        placeholder = {
            Text(
                text = stringResource(R.string.inventory_search_placeholder),
                style = StoreType.search,
                color = palette.muted
            )
        },
        leadingIcon = {
            Icon(
                imageVector = Icons.Outlined.Search,
                contentDescription = null,
                tint = palette.muted
            )
        },
        trailingIcon = if (query.isNotEmpty()) {
            {
                IconButton(
                    onClick = { onQueryChange("") },
                    modifier = Modifier
                        .size(touch)
                        .semantics { contentDescription = clearDescription }
                ) {
                    Icon(
                        imageVector = Icons.Outlined.Close,
                        contentDescription = null,
                        tint = palette.ink
                    )
                }
            }
        } else {
            null
        },
        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
        shape = MaterialTheme.shapes.small,
        colors = OutlinedTextFieldDefaults.colors(
            focusedContainerColor = palette.surface,
            unfocusedContainerColor = palette.surface,
            focusedBorderColor = palette.primary,
            unfocusedBorderColor = palette.line,
            focusedTextColor = palette.ink,
            unfocusedTextColor = palette.ink,
            cursorColor = palette.primary
        )
    )
}

@Composable
internal fun InventoryFilterRow(filters: List<StockFilterOption>, onToggleFilter: (String) -> Unit) {
    val touch = dimensionResource(DesignSystemR.dimen.ds_touch)
    val gap = dimensionResource(DesignSystemR.dimen.ds_compact_gap)
    LazyRow(horizontalArrangement = Arrangement.spacedBy(gap)) {
        items(
            items = filters,
            key = { filter -> filter.id },
            contentType = { "filter_chip" }
        ) { filter ->
            FilterChip(
                selected = filter.selected,
                onClick = { onToggleFilter(filter.id) },
                modifier = Modifier.heightIn(min = touch),
                label = {
                    Text(
                        text = filter.label,
                        style = MaterialTheme.typography.labelMedium
                    )
                },
                colors = FilterChipDefaults.filterChipColors(
                    containerColor = palette.surface,
                    labelColor = palette.ink,
                    selectedContainerColor = palette.ink,
                    selectedLabelColor = palette.surface
                ),
                border = FilterChipDefaults.filterChipBorder(
                    enabled = true,
                    selected = filter.selected,
                    borderColor = palette.line,
                    selectedBorderColor = palette.ink
                )
            )
        }
    }
}

@Composable
internal fun StockPositionRow(
    item: StockPositionItem,
    freshness: StockFreshness,
    showSelection: Boolean,
    isSelected: Boolean,
    onOpen: () -> Unit
) {
    val touch = dimensionResource(DesignSystemR.dimen.ds_touch)
    val lineWidth = dimensionResource(DesignSystemR.dimen.ds_line)
    val thinLine = dimensionResource(DesignSystemR.dimen.ds_thin)
    val padding = dimensionResource(DesignSystemR.dimen.ds_panel_padding)
    val itemGap = dimensionResource(DesignSystemR.dimen.ds_item_gap)
    val shape = MaterialTheme.shapes.medium
    val openDescription = stringResource(R.string.inventory_position_open_cd, item.productName)
    val skuText = item.sku?.takeIf { it.isNotBlank() }?.let { sku ->
        stringResource(R.string.inventory_sku_format, sku)
    } ?: stringResource(R.string.inventory_sku_missing)

    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = touch)
            .clip(shape)
            .semantics {
                if (showSelection) selected = isSelected
                contentDescription = openDescription
            }
            .clickable(role = Role.Button, onClick = onOpen),
        shape = shape,
        color = if (isSelected) palette.primarySoft else palette.surface,
        border = BorderStroke(
            width = if (isSelected) thinLine else lineWidth,
            color = if (isSelected) palette.primary else palette.line
        ),
        shadowElevation = lineWidth
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(padding),
            verticalAlignment = Alignment.Top,
            horizontalArrangement = Arrangement.spacedBy(itemGap)
        ) {
            InventoryPhotoPlaceholder(
                thumbnailUrl = item.thumbnailUrl,
                contentDescription = item.productName,
                size = dimensionResource(R.dimen.inventory_photo_size)
            )
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(dimensionResource(DesignSystemR.dimen.ds_xs))
            ) {
                Text(
                    text = item.productName,
                    style = MaterialTheme.typography.titleMedium,
                    color = palette.ink,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
                item.variantName?.takeIf { it.isNotBlank() }?.let { variantName ->
                    Text(
                        text = variantName,
                        style = StoreType.unit,
                        color = palette.muted,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                Text(
                    text = skuText,
                    style = StoreType.unit,
                    color = palette.muted
                )
                InventoryStockBadges(
                    quantity = item.warehouseAvailable,
                    unit = item.unit,
                    freshness = freshness,
                    isStoreUnavailable = item.isStoreUnavailable
                )
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(dimensionResource(DesignSystemR.dimen.ds_thin))
                ) {
                    Text(
                        text = stringResource(R.string.inventory_position_open_hint),
                        style = MaterialTheme.typography.labelSmall,
                        color = palette.primary
                    )
                    Icon(
                        imageVector = Icons.Outlined.ChevronRight,
                        contentDescription = null,
                        modifier = Modifier.size(dimensionResource(DesignSystemR.dimen.ds_step_icon)),
                        tint = palette.primary
                    )
                }
            }
        }
    }
}
