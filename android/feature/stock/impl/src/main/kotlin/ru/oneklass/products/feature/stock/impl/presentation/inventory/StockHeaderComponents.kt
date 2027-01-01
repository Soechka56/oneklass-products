package ru.oneklass.products.feature.stock.impl.presentation.inventory

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.ArrowDropDown
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.Storefront
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.dimensionResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import ru.oneklass.products.core.designsystem.R as DesignSystemR
import ru.oneklass.products.core.designsystem.components.GroupTitle
import ru.oneklass.products.core.designsystem.components.Hint
import ru.oneklass.products.core.designsystem.theme.StoreType
import ru.oneklass.products.core.designsystem.theme.palette
import ru.oneklass.products.core.model.StoreId
import ru.oneklass.products.feature.stock.impl.R

@Composable
internal fun InventoryStoreHeader(
    allowedStores: List<StockStoreOption>,
    activeStore: StockStoreOption?,
    storeStatus: StockStoreStatus,
    onSelectStore: (StoreId) -> Unit,
    onRefresh: () -> Unit,
    canRefresh: Boolean,
    modifier: Modifier = Modifier
) {
    var menuExpanded by remember { mutableStateOf(false) }
    val canSwitch = allowedStores.size > 1
    val touch = dimensionResource(DesignSystemR.dimen.ds_touch)
    val itemGap = dimensionResource(DesignSystemR.dimen.ds_item_gap)
    val refreshDescription = stringResource(R.string.inventory_refresh_cd)

    Column(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(itemGap)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(itemGap)
        ) {
            GroupTitle(
                text = stringResource(R.string.inventory_screen_title),
                modifier = Modifier.weight(1f)
            )
            IconButton(
                onClick = onRefresh,
                enabled = canRefresh,
                modifier = Modifier
                    .size(touch)
                    .semantics { contentDescription = refreshDescription }
            ) {
                Icon(
                    imageVector = Icons.Outlined.Refresh,
                    contentDescription = null,
                    tint = if (canRefresh) palette.ink else palette.muted
                )
            }
        }
        Box(modifier = Modifier.fillMaxWidth()) {
            InventoryStoreSelector(
                activeStore = activeStore,
                storeStatus = storeStatus,
                canSwitch = canSwitch,
                onClick = { menuExpanded = true }
            )
            if (canSwitch) {
                InventoryStoreMenu(
                    allowedStores = allowedStores,
                    activeStoreId = activeStore?.id,
                    expanded = menuExpanded,
                    onDismiss = { menuExpanded = false },
                    onSelectStore = { storeId ->
                        menuExpanded = false
                        onSelectStore(storeId)
                    }
                )
            }
        }
    }
}

@Composable
private fun InventoryStoreSelector(
    activeStore: StockStoreOption?,
    storeStatus: StockStoreStatus,
    canSwitch: Boolean,
    onClick: () -> Unit
) {
    val touch = dimensionResource(DesignSystemR.dimen.ds_touch)
    val lineWidth = dimensionResource(DesignSystemR.dimen.ds_line)
    val itemGap = dimensionResource(DesignSystemR.dimen.ds_item_gap)
    val spaceXs = dimensionResource(DesignSystemR.dimen.ds_xs)
    val switchDescription = stringResource(R.string.inventory_store_switch_cd)
    val isUnavailable = storeStatus is StockStoreStatus.Unavailable || activeStore?.isAvailable == false
    val containerColor = if (isUnavailable) palette.dangerBg else palette.surfaceTint
    val borderColor = if (isUnavailable) palette.danger else palette.lineStrong
    val contentTint = if (isUnavailable) palette.danger else palette.ink
    val selectorModifier = Modifier
        .fillMaxWidth()
        .heightIn(min = touch)
        .then(
            if (canSwitch) {
                Modifier.semantics {
                    role = Role.DropdownList
                    contentDescription = switchDescription
                }
            } else {
                Modifier
            }
        )

    Surface(
        onClick = onClick,
        enabled = canSwitch,
        modifier = selectorModifier,
        shape = MaterialTheme.shapes.small,
        color = containerColor,
        border = BorderStroke(lineWidth, borderColor)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = itemGap, vertical = spaceXs),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(itemGap)
        ) {
            Icon(
                imageVector = Icons.Outlined.Storefront,
                contentDescription = null,
                modifier = Modifier.size(dimensionResource(DesignSystemR.dimen.ds_nav_icon)),
                tint = contentTint
            )
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = stringResource(R.string.inventory_store_label),
                    style = StoreType.unit,
                    color = palette.muted
                )
                Text(
                    text = resolveStoreTitle(activeStore = activeStore, storeStatus = storeStatus),
                    style = MaterialTheme.typography.titleSmall,
                    color = contentTint,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
                activeStore?.address?.takeIf { it.isNotBlank() }?.let { address ->
                    Hint(text = address)
                }
            }
            if (isUnavailable) {
                InventoryToneBadge(
                    label = stringResource(R.string.inventory_store_unavailable_badge),
                    background = palette.surface,
                    border = palette.danger,
                    contentColor = palette.danger
                )
            }
            if (canSwitch) {
                Icon(
                    imageVector = Icons.Outlined.ArrowDropDown,
                    contentDescription = null,
                    tint = palette.ink
                )
            }
        }
    }
}

@Composable
private fun InventoryStoreMenu(
    allowedStores: List<StockStoreOption>,
    activeStoreId: StoreId?,
    expanded: Boolean,
    onDismiss: () -> Unit,
    onSelectStore: (StoreId) -> Unit
) {
    val touch = dimensionResource(DesignSystemR.dimen.ds_touch)
    val unavailableLabel = stringResource(R.string.inventory_store_unavailable_badge)
    DropdownMenu(expanded = expanded, onDismissRequest = onDismiss) {
        allowedStores.forEach { store ->
            val isCurrent = store.id == activeStoreId
            val subtitle = if (!store.isAvailable) unavailableLabel else store.address?.takeIf { it.isNotBlank() }
            DropdownMenuItem(
                text = {
                    Column {
                        Text(
                            text = store.name,
                            style = if (isCurrent) {
                                MaterialTheme.typography.titleSmall
                            } else {
                                MaterialTheme.typography.bodyMedium
                            },
                            color = if (store.isAvailable) palette.ink else palette.muted
                        )
                        if (subtitle != null) {
                            Text(
                                text = subtitle,
                                style = StoreType.unit,
                                color = if (store.isAvailable) palette.muted else palette.danger
                            )
                        }
                    }
                },
                enabled = store.isAvailable,
                modifier = Modifier.heightIn(min = touch),
                onClick = { onSelectStore(store.id) }
            )
        }
    }
}

@Composable
private fun resolveStoreTitle(activeStore: StockStoreOption?, storeStatus: StockStoreStatus): String = when {
    activeStore != null -> activeStore.name
    storeStatus is StockStoreStatus.NoAllowedStores -> stringResource(R.string.inventory_store_no_allowed_title)
    storeStatus is StockStoreStatus.Unavailable -> stringResource(R.string.inventory_store_unavailable_title)
    else -> stringResource(R.string.inventory_store_selection_title)
}
