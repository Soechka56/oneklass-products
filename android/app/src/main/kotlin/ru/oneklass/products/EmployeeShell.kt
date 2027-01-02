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
import androidx.compose.material.icons.automirrored.outlined.Assignment
import androidx.compose.material.icons.outlined.Inventory2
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

private data class EmployeeTabItem(val tab: EmployeeTab, val icon: ImageVector, val label: String)

@Composable
internal fun EmployeeNavigationShell(
    selectedTab: EmployeeTab,
    onSelectTab: (EmployeeTab) -> Unit,
    onProfile: () -> Unit,
    modifier: Modifier = Modifier,
    content: @Composable BoxScope.() -> Unit
) {
    val tabs = listOf(
        EmployeeTabItem(
            tab = EmployeeTab.QUEUE,
            icon = Icons.AutoMirrored.Outlined.Assignment,
            label = stringResource(R.string.app_nav_queue)
        ),
        EmployeeTabItem(
            tab = EmployeeTab.STOCK,
            icon = Icons.Outlined.Inventory2,
            label = stringResource(R.string.app_nav_stock)
        )
    )

    Column(modifier = modifier.fillMaxSize().navigationBarsPadding()) {
        BrandHeader(onProfileClick = onProfile)
        BoxWithConstraints(modifier = Modifier.weight(1f).fillMaxWidth()) {
            val layout = windowLayoutFor(maxWidth)
            if (layout == WindowLayout.Wide) {
                Row(modifier = Modifier.fillMaxSize()) {
                    EmployeeNavRail(tabs = tabs, selectedTab = selectedTab, onSelectTab = onSelectTab)
                    Box(modifier = Modifier.weight(1f).fillMaxSize(), content = content)
                }
            } else {
                Column(modifier = Modifier.fillMaxSize()) {
                    Box(modifier = Modifier.weight(1f).fillMaxWidth(), content = content)
                    EmployeeNavBar(tabs = tabs, selectedTab = selectedTab, onSelectTab = onSelectTab)
                }
            }
        }
    }
}

@Composable
private fun EmployeeNavBar(tabs: List<EmployeeTabItem>, selectedTab: EmployeeTab, onSelectTab: (EmployeeTab) -> Unit) {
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
            val iconSize = dimensionResource(DesignR.dimen.ds_nav_icon)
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
                        Icon(
                            imageVector = item.icon,
                            contentDescription = null,
                            modifier = Modifier.size(iconSize)
                        )
                        EmployeeTabLabel(label = item.label)
                    }
                }
            }
        }
    }
}

@Composable
private fun EmployeeNavRail(tabs: List<EmployeeTabItem>, selectedTab: EmployeeTab, onSelectTab: (EmployeeTab) -> Unit) {
    val iconSize = dimensionResource(DesignR.dimen.ds_nav_icon)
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
                    icon = {
                        Icon(
                            imageVector = item.icon,
                            contentDescription = null,
                            modifier = Modifier.size(iconSize)
                        )
                    },
                    label = { EmployeeTabLabel(label = item.label) },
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
private fun EmployeeTabLabel(label: String) {
    Text(
        text = label,
        style = StoreType.navLabel,
        maxLines = 1,
        overflow = TextOverflow.Ellipsis
    )
}

@Preview(name = "EmployeeShell Compact Light", widthDp = 360)
@Preview(name = "EmployeeShell Compact 1.5x", widthDp = 320, fontScale = 1.5f)
@Preview(name = "EmployeeShell Wide Dark", widthDp = 840, uiMode = Configuration.UI_MODE_NIGHT_YES)
@Composable
private fun EmployeeShellPreview() {
    OneKlassTheme {
        EmployeeNavigationShell(
            selectedTab = EmployeeTab.QUEUE,
            onSelectTab = {},
            onProfile = {}
        ) {}
    }
}
