package ru.oneklass.products

import android.content.res.Configuration
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ReceiptLong
import androidx.compose.material.icons.outlined.GridView
import androidx.compose.material.icons.outlined.ShoppingCart
import androidx.compose.material3.Badge
import androidx.compose.material3.BadgedBox
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.NavigationRail
import androidx.compose.material3.NavigationRailItem
import androidx.compose.material3.NavigationRailItemDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.VerticalDivider
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.dimensionResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import ru.oneklass.products.account.BrandHeader
import ru.oneklass.products.core.designsystem.R as DesignR
import ru.oneklass.products.core.designsystem.layout.WindowLayout
import ru.oneklass.products.core.designsystem.layout.windowLayoutFor
import ru.oneklass.products.core.designsystem.theme.OneKlassTheme
import ru.oneklass.products.core.designsystem.theme.StoreType
import ru.oneklass.products.core.designsystem.theme.palette

private data class CustomerTabItem(
    val tab: CustomerTab,
    val icon: ImageVector,
    val label: String,
    val badgeCount: Int = 0
)

@Composable
internal fun CustomerNavigationShell(
    selectedTab: CustomerTab,
    cartCount: Int,
    onSelectTab: (CustomerTab) -> Unit,
    onProfile: () -> Unit,
    modifier: Modifier = Modifier,
    content: @Composable BoxScope.() -> Unit
) {
    val tabs = listOf(
        CustomerTabItem(
            tab = CustomerTab.CATALOG,
            icon = Icons.Outlined.GridView,
            label = stringResource(R.string.app_nav_catalog)
        ),
        CustomerTabItem(
            tab = CustomerTab.CART,
            icon = Icons.Outlined.ShoppingCart,
            label = stringResource(R.string.app_nav_cart),
            badgeCount = cartCount.coerceAtLeast(0)
        ),
        CustomerTabItem(
            tab = CustomerTab.ORDERS,
            icon = Icons.AutoMirrored.Outlined.ReceiptLong,
            label = stringResource(R.string.app_nav_orders)
        )
    )

    Column(modifier = modifier.fillMaxSize().navigationBarsPadding()) {
        BrandHeader(onProfileClick = onProfile)
        BoxWithConstraints(modifier = Modifier.weight(1f).fillMaxWidth()) {
            val layout = windowLayoutFor(maxWidth)
            if (layout == WindowLayout.Wide) {
                Row(modifier = Modifier.fillMaxSize()) {
                    CustomerNavRail(tabs = tabs, selectedTab = selectedTab, onSelectTab = onSelectTab)
                    Box(modifier = Modifier.weight(1f).fillMaxSize(), content = content)
                }
            } else {
                Column(modifier = Modifier.fillMaxSize()) {
                    Box(modifier = Modifier.weight(1f).fillMaxWidth(), content = content)
                    CustomerNavBar(tabs = tabs, selectedTab = selectedTab, onSelectTab = onSelectTab)
                }
            }
        }
    }
}

@Composable
private fun CustomerNavBar(tabs: List<CustomerTabItem>, selectedTab: CustomerTab, onSelectTab: (CustomerTab) -> Unit) {
    HorizontalDivider(
        thickness = dimensionResource(DesignR.dimen.ds_line),
        color = palette.line
    )
    Surface(
        modifier = Modifier.fillMaxWidth(),
        color = palette.surface
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = dimensionResource(DesignR.dimen.ds_nav_bar))
                .selectableGroup(),
            verticalAlignment = Alignment.CenterVertically
        ) {
            val touchSize = dimensionResource(DesignR.dimen.ds_touch)
            val thinGap = dimensionResource(DesignR.dimen.ds_thin)
            tabs.forEach { item ->
                val active = item.tab == selectedTab
                val color = if (active) palette.primary else palette.muted
                CompositionLocalProvider(LocalContentColor provides color) {
                    Column(
                        modifier = Modifier
                            .weight(1f)
                            .heightIn(min = touchSize)
                            .selectable(
                                selected = active,
                                role = Role.Tab,
                                onClick = { onSelectTab(item.tab) }
                            ),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(thinGap, Alignment.CenterVertically)
                    ) {
                        CustomerTabIcon(item = item)
                        CustomerTabLabel(label = item.label)
                    }
                }
            }
        }
    }
}

@Composable
private fun CustomerNavRail(tabs: List<CustomerTabItem>, selectedTab: CustomerTab, onSelectTab: (CustomerTab) -> Unit) {
    Row {
        NavigationRail(
            containerColor = palette.surface,
            windowInsets = WindowInsets(0)
        ) {
            tabs.forEach { item ->
                val active = item.tab == selectedTab
                NavigationRailItem(
                    selected = active,
                    onClick = { onSelectTab(item.tab) },
                    icon = { CustomerTabIcon(item = item) },
                    label = { CustomerTabLabel(label = item.label) },
                    colors = NavigationRailItemDefaults.colors(
                        indicatorColor = palette.surface,
                        selectedIconColor = palette.primary,
                        selectedTextColor = palette.primary,
                        unselectedIconColor = palette.muted,
                        unselectedTextColor = palette.muted
                    )
                )
            }
        }
        VerticalDivider(
            thickness = dimensionResource(DesignR.dimen.ds_line),
            color = palette.line
        )
    }
}

@Composable
private fun CustomerTabIcon(item: CustomerTabItem) {
    val iconSize = dimensionResource(DesignR.dimen.ds_nav_icon)
    BadgedBox(
        badge = {
            if (item.badgeCount > 0) {
                Badge(
                    containerColor = palette.primary,
                    contentColor = palette.primaryInk
                ) {
                    Text(text = item.badgeCount.toString())
                }
            }
        }
    ) {
        Icon(
            imageVector = item.icon,
            contentDescription = null,
            modifier = Modifier.size(iconSize)
        )
    }
}

@Composable
private fun CustomerTabLabel(label: String) {
    Text(
        text = label,
        style = StoreType.navLabel,
        maxLines = 1,
        overflow = TextOverflow.Ellipsis
    )
}

@Preview(name = "CustomerShell Compact Light", widthDp = 360)
@Preview(name = "CustomerShell Compact 1.5x", widthDp = 320, fontScale = 1.5f)
@Preview(name = "CustomerShell Wide Dark", widthDp = 840, uiMode = Configuration.UI_MODE_NIGHT_YES)
@Composable
private fun CustomerShellPreview() {
    OneKlassTheme {
        CustomerNavigationShell(
            selectedTab = CustomerTab.CATALOG,
            cartCount = 2,
            onSelectTab = {},
            onProfile = {}
        ) {}
    }
}
