package ru.oneklass.products.core.designsystem.layout

import android.content.res.Configuration
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.selection.selectable
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ReceiptLong
import androidx.compose.material.icons.outlined.ShoppingCart
import androidx.compose.material.icons.outlined.Storefront
import androidx.compose.material3.Badge
import androidx.compose.material3.BadgedBox
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationRail
import androidx.compose.material3.NavigationRailItem
import androidx.compose.material3.NavigationRailItemDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.VerticalDivider
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.key
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.dimensionResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.Dp
import ru.oneklass.products.core.designsystem.R
import ru.oneklass.products.core.designsystem.components.GroupTitle
import ru.oneklass.products.core.designsystem.components.Hint
import ru.oneklass.products.core.designsystem.components.Panel
import ru.oneklass.products.core.designsystem.theme.OneKlassTheme
import ru.oneklass.products.core.designsystem.theme.StoreType
import ru.oneklass.products.core.designsystem.theme.palette

private const val MAX_BADGE_COUNT = 99

internal enum class AdaptiveNavigationChrome {
    BottomBar,
    SideRail
}

internal fun navigationChromeFor(width: Dp): AdaptiveNavigationChrome = when (windowLayoutFor(width)) {
    WindowLayout.Compact -> AdaptiveNavigationChrome.BottomBar
    WindowLayout.Wide -> AdaptiveNavigationChrome.SideRail
}

internal fun resolvedNavigationChrome(width: Dp, itemCount: Int): AdaptiveNavigationChrome? =
    if (itemCount > 0) navigationChromeFor(width) else null

internal sealed interface NavigationBadge {
    data object None : NavigationBadge

    data object Dot : NavigationBadge

    data class Count(val text: String) : NavigationBadge
}

internal fun formatNavigationBadge(badgeCount: Int, badgeDot: Boolean): NavigationBadge = when {
    badgeCount > MAX_BADGE_COUNT -> NavigationBadge.Count("$MAX_BADGE_COUNT+")
    badgeCount > 0 -> NavigationBadge.Count(badgeCount.toString())
    badgeDot -> NavigationBadge.Dot
    else -> NavigationBadge.None
}

/** Описание раздела адаптивной навигации без привязки к ролям и навигационному стеку. */
@Immutable
data class AdaptiveNavigationItem<T>(
    val id: T,
    val label: String,
    val icon: ImageVector,
    val badgeCount: Int = 0,
    val badgeDot: Boolean = false
) {
    init {
        require(label.isNotBlank()) { "Navigation item label must not be blank" }
        require(badgeCount >= 0) { "Navigation badgeCount must be non-negative: $badgeCount" }
    }
}

/**
 * Адаптивный каркас навигации: нижняя панель до 600 dp и боковая панель начиная с 600 dp.
 * Единый слот [content] не дублируется между ветками и сохраняет состояние при смене ширины.
 */
@Composable
fun <T> AdaptiveNavigationScaffold(
    items: List<AdaptiveNavigationItem<T>>,
    selectedId: T,
    onSelect: (T) -> Unit,
    modifier: Modifier = Modifier,
    content: @Composable () -> Unit
) {
    val lineWidth = dimensionResource(R.dimen.ds_line)
    BoxWithConstraints(modifier = modifier.fillMaxSize()) {
        val chrome = resolvedNavigationChrome(maxWidth, items.size)
        Row(modifier = Modifier.fillMaxSize().navigationBarsPadding()) {
            if (chrome == AdaptiveNavigationChrome.SideRail) {
                AdaptiveNavigationSideRail(
                    items = items,
                    selectedId = selectedId,
                    onSelect = onSelect
                )
                VerticalDivider(thickness = lineWidth, color = palette.line)
            }
            Column(modifier = Modifier.weight(1f).fillMaxHeight()) {
                Box(modifier = Modifier.weight(1f).fillMaxWidth()) {
                    content()
                }
                if (chrome == AdaptiveNavigationChrome.BottomBar) {
                    HorizontalDivider(thickness = lineWidth, color = palette.line)
                    AdaptiveNavigationBottomBar(
                        items = items,
                        selectedId = selectedId,
                        onSelect = onSelect
                    )
                }
            }
        }
    }
}

@Composable
private fun <T> AdaptiveNavigationBottomBar(
    items: List<AdaptiveNavigationItem<T>>,
    selectedId: T,
    onSelect: (T) -> Unit
) {
    val touchTarget = dimensionResource(R.dimen.ds_touch)
    val itemGap = dimensionResource(R.dimen.ds_thin)
    val itemPadding = dimensionResource(R.dimen.ds_xs)
    val navBarMinHeight = dimensionResource(R.dimen.ds_nav_bar)
    NavigationBar(
        modifier = Modifier.heightIn(min = navBarMinHeight),
        containerColor = palette.surface,
        windowInsets = WindowInsets(0)
    ) {
        items.forEach { item ->
            key(item.id) {
                val selected = item.id == selectedId
                val contentColor = if (selected) palette.primary else palette.muted
                Column(
                    modifier = Modifier
                        .weight(1f)
                        .heightIn(min = touchTarget)
                        .selectable(
                            selected = selected,
                            role = Role.Tab,
                            onClick = { onSelect(item.id) }
                        )
                        .padding(horizontal = itemPadding, vertical = itemGap),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(itemGap, Alignment.CenterVertically)
                ) {
                    CompositionLocalProvider(LocalContentColor provides contentColor) {
                        NavigationItemIcon(
                            icon = item.icon,
                            badgeCount = item.badgeCount,
                            badgeDot = item.badgeDot
                        )
                        NavigationItemLabel(label = item.label)
                    }
                }
            }
        }
    }
}

@Composable
private fun <T> AdaptiveNavigationSideRail(
    items: List<AdaptiveNavigationItem<T>>,
    selectedId: T,
    onSelect: (T) -> Unit
) {
    val touchTarget = dimensionResource(R.dimen.ds_touch)
    val itemColors = NavigationRailItemDefaults.colors(
        selectedIconColor = palette.primary,
        selectedTextColor = palette.primary,
        indicatorColor = palette.primarySoft,
        unselectedIconColor = palette.muted,
        unselectedTextColor = palette.muted
    )
    NavigationRail(
        containerColor = palette.surface,
        windowInsets = WindowInsets(0)
    ) {
        items.forEach { item ->
            key(item.id) {
                NavigationRailItem(
                    selected = item.id == selectedId,
                    onClick = { onSelect(item.id) },
                    icon = {
                        NavigationItemIcon(
                            icon = item.icon,
                            badgeCount = item.badgeCount,
                            badgeDot = item.badgeDot
                        )
                    },
                    modifier = Modifier.heightIn(min = touchTarget),
                    label = { NavigationItemLabel(label = item.label) },
                    colors = itemColors
                )
            }
        }
    }
}

@Composable
private fun NavigationItemIcon(icon: ImageVector, badgeCount: Int, badgeDot: Boolean) {
    val badge = formatNavigationBadge(badgeCount = badgeCount, badgeDot = badgeDot)
    BadgedBox(
        badge = {
            when (badge) {
                NavigationBadge.None -> Unit
                NavigationBadge.Dot -> Badge(containerColor = palette.primary)
                is NavigationBadge.Count -> Badge(
                    containerColor = palette.primary,
                    contentColor = palette.primaryInk
                ) {
                    Text(
                        text = badge.text,
                        maxLines = 1,
                        softWrap = false
                    )
                }
            }
        }
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            modifier = Modifier.size(dimensionResource(R.dimen.ds_nav_icon))
        )
    }
}

@Composable
private fun NavigationItemLabel(label: String) {
    Text(
        text = label,
        style = StoreType.navLabel,
        maxLines = 1,
        softWrap = false,
        overflow = TextOverflow.Ellipsis
    )
}

@Composable
private fun AdaptiveNavigationPreviewContent() {
    val items = listOf(
        AdaptiveNavigationItem(
            id = "catalog",
            label = "Каталог",
            icon = Icons.Outlined.Storefront
        ),
        AdaptiveNavigationItem(
            id = "cart",
            label = "Корзина",
            icon = Icons.Outlined.ShoppingCart,
            badgeCount = 3
        ),
        AdaptiveNavigationItem(
            id = "orders",
            label = "Заказы",
            icon = Icons.AutoMirrored.Outlined.ReceiptLong,
            badgeDot = true
        )
    )
    Surface(color = MaterialTheme.colorScheme.background) {
        AdaptiveNavigationScaffold(
            items = items,
            selectedId = "catalog",
            onSelect = {}
        ) {
            Box(
                modifier = Modifier.fillMaxSize().padding(dimensionResource(R.dimen.ds_radius)),
                contentAlignment = Alignment.Center
            ) {
                Panel {
                    GroupTitle(text = "Каталог")
                    Hint(text = "Единый слот контента для компактной и широкой раскладки")
                }
            }
        }
    }
}

@Preview(name = "AdaptiveNavigation Compact Light", widthDp = 599, heightDp = 420)
@Composable
private fun AdaptiveNavigationCompactLightPreview() {
    OneKlassTheme(dark = false) {
        AdaptiveNavigationPreviewContent()
    }
}

@Preview(
    name = "AdaptiveNavigation Compact Dark",
    widthDp = 599,
    heightDp = 420,
    uiMode = Configuration.UI_MODE_NIGHT_YES
)
@Composable
private fun AdaptiveNavigationCompactDarkPreview() {
    OneKlassTheme(dark = true) {
        AdaptiveNavigationPreviewContent()
    }
}

@Preview(name = "AdaptiveNavigation Wide Light", widthDp = 600, heightDp = 420)
@Composable
private fun AdaptiveNavigationWideLightPreview() {
    OneKlassTheme(dark = false) {
        AdaptiveNavigationPreviewContent()
    }
}

@Preview(
    name = "AdaptiveNavigation Wide Dark",
    widthDp = 600,
    heightDp = 420,
    uiMode = Configuration.UI_MODE_NIGHT_YES
)
@Composable
private fun AdaptiveNavigationWideDarkPreview() {
    OneKlassTheme(dark = true) {
        AdaptiveNavigationPreviewContent()
    }
}
