package ru.oneklass.products.feature.stock.impl.presentation.inventory

import android.content.res.Configuration
import androidx.compose.runtime.Composable
import androidx.compose.ui.tooling.preview.Preview
import ru.oneklass.products.core.designsystem.theme.OneKlassTheme
import ru.oneklass.products.core.model.StoreId

private const val PREVIEW_MILK_STOCK = 1250
private const val PREVIEW_BREAD_RESERVED = 3
private const val PREVIEW_BREAD_ON_HAND = 18
private const val PREVIEW_DETAILS_BATCH_COUNT = 20
private const val PREVIEW_DETAILS_ON_HAND = 1280
private const val PREVIEW_DETAILS_RESERVED = 30
private const val PREVIEW_DETAILS_AVAILABLE = 1250
private const val PREVIEW_CHANNEL_CAP = 50
private const val PREVIEW_BATCH_QTY = 12
private const val PREVIEW_EXPIRY_TODAY_MOD = 5
private const val PREVIEW_EXPIRY_EXPIRED_MOD = 7
private const val PREVIEW_EXPIRY_UNKNOWN_MOD = 9
private const val PREVIEW_MIN_DAY = 10

private fun previewStockState(longText: Boolean = false, stale: Boolean = false): StockUiState {
    val storeA = StoreId("store-central")
    val storeB = StoreId("store-north")
    val milk = StockPositionItem(
        variantId = "var-milk",
        productName = if (longText) {
            "Молоко пастеризованное фермерское отборное 3,2% в удобной бутылке"
        } else {
            "Молоко пастеризованное 3,2%"
        },
        variantName = "Бутылка 1 л",
        sku = if (longText) "SKU-DAIRY-FARM-2027-0001234567890-LONG-CODE" else "MLK-001",
        unit = "шт.",
        warehouseAvailable = StockQuantity.Exact(value = PREVIEW_MILK_STOCK),
        warehouseOnHand = StockQuantity.Exact(value = PREVIEW_MILK_STOCK),
        reserved = StockQuantity.Exact(value = 0)
    )
    val zeroBread = StockPositionItem(
        variantId = "var-bread",
        productName = "Батон нарезной",
        variantName = "400 г",
        sku = "BRD-002",
        unit = "шт.",
        warehouseAvailable = StockQuantity.Exact(value = 0),
        warehouseOnHand = StockQuantity.Exact(value = PREVIEW_BREAD_ON_HAND),
        reserved = StockQuantity.Exact(value = PREVIEW_BREAD_RESERVED)
    )
    val unknownCheese = StockPositionItem(
        variantId = "var-cheese",
        productName = "Сыр российский фасованный",
        variantName = null,
        sku = null,
        unit = null,
        warehouseAvailable = StockQuantity.Unknown,
        channelQuantityAvailable = StockQuantity.Exact(value = PREVIEW_BREAD_ON_HAND),
        isChannelQuantityCapped = false
    )
    val freshness = if (stale) {
        StockFreshness.Stale(updatedAtLabel = "01.01.2027 08:40")
    } else {
        StockFreshness.Fresh(updatedAtLabel = "01.01.2027 12:00")
    }
    val details = StockDetailsUiState(
        storeId = storeA,
        contentStoreId = storeA,
        storeStatus = StockStoreStatus.Available,
        loadState = StockLoadState.Ready,
        position = milk,
        batchTracking = BatchTrackingState.Unsupported(),
        freshness = freshness
    )
    return StockUiState(
        allowedStores = listOf(
            StockStoreOption(id = storeA, name = "1К · Центральный", address = "ул. Баумана, 12"),
            StockStoreOption(id = storeB, name = "1К · Северный", address = "пр. Ямашева, 45", isAvailable = false)
        ),
        activeStoreId = storeA,
        contentStoreId = storeA,
        storeStatus = StockStoreStatus.Available,
        availableFilters = listOf(
            StockFilterOption(id = "all", label = "Все", selected = true),
            StockFilterOption(id = "zero", label = "Нет на складе")
        ),
        loadState = StockLoadState.Ready,
        freshness = freshness,
        items = listOf(milk, zeroBread, unknownCheese),
        selectedVariantId = milk.variantId,
        selectedDetails = details
    )
}

private fun previewDetailsState(
    longText: Boolean = false,
    unsupported: Boolean = false,
    twentyBatches: Boolean = false
): StockDetailsUiState {
    val storeId = StoreId("store-central")
    val position = previewDetailsPosition(longText = longText, unsupported = unsupported)
    val tracking = previewDetailsTracking(unsupported = unsupported, twentyBatches = twentyBatches)
    return StockDetailsUiState(
        storeId = storeId,
        contentStoreId = storeId,
        storeStatus = StockStoreStatus.Available,
        loadState = StockLoadState.Ready,
        position = position,
        batchTracking = tracking,
        selectedBatchId = if (unsupported) null else "b1",
        freshness = position.freshness,
        showBackButton = true
    )
}

private fun previewDetailsPosition(longText: Boolean, unsupported: Boolean): StockPositionItem {
    val name = if (longText) {
        "Молоко пастеризованное фермерское отборное 3,2% в удобной бутылке"
    } else {
        "Молоко пастеризованное 3,2%"
    }
    val freshness = if (longText) {
        StockFreshness.Stale(updatedAtLabel = "01.01.2027 09:15")
    } else {
        StockFreshness.Fresh()
    }
    return StockPositionItem(
        variantId = "var-milk",
        productName = name,
        variantName = "Пластиковая бутылка 1 л",
        sku = if (longText) "SKU-DAIRY-FARM-2027-0001234567890-LONG-CODE" else "MLK-001",
        unit = "шт.",
        warehouseAvailable = if (unsupported) {
            StockQuantity.Unknown
        } else {
            StockQuantity.Exact(value = PREVIEW_DETAILS_AVAILABLE)
        },
        warehouseOnHand = if (unsupported) null else StockQuantity.Exact(value = PREVIEW_DETAILS_ON_HAND),
        reserved = if (unsupported) null else StockQuantity.Exact(value = PREVIEW_DETAILS_RESERVED),
        channelQuantityAvailable = StockQuantity.Exact(value = PREVIEW_CHANNEL_CAP),
        isChannelQuantityCapped = true,
        freshness = freshness
    )
}

private fun previewDetailsTracking(unsupported: Boolean, twentyBatches: Boolean): BatchTrackingState = when {
    unsupported -> BatchTrackingState.Unsupported()
    twentyBatches -> BatchTrackingState.Supported(batches = previewTwentyBatches(), canSelectBatch = true)
    else -> BatchTrackingState.Supported(batches = previewFourBatches(), canSelectBatch = true)
}

private fun previewTwentyBatches(): List<StockBatchItem> = List(PREVIEW_DETAILS_BATCH_COUNT) { index ->
    val status = when {
        index % PREVIEW_EXPIRY_UNKNOWN_MOD == 0 -> BatchExpiryStatus.UNKNOWN
        index % PREVIEW_EXPIRY_EXPIRED_MOD == 0 -> BatchExpiryStatus.EXPIRED
        index % PREVIEW_EXPIRY_TODAY_MOD == 0 -> BatchExpiryStatus.EXPIRES_TODAY
        else -> BatchExpiryStatus.VALID
    }
    val date = if (status == BatchExpiryStatus.UNKNOWN) {
        null
    } else {
        "${PREVIEW_MIN_DAY + (index % PREVIEW_DETAILS_BATCH_COUNT)}.01.2027"
    }
    StockBatchItem(
        batchId = "batch-$index",
        batchNumber = "MLK-${index + 1}",
        quantity = StockQuantity.Exact(value = index + PREVIEW_BATCH_QTY),
        unit = "шт.",
        expiryDateLabel = date,
        expiryStatus = status,
        isSelectable = status == BatchExpiryStatus.VALID || status == BatchExpiryStatus.EXPIRES_TODAY
    )
}

private fun previewFourBatches(): List<StockBatchItem> = listOf(
    StockBatchItem(
        batchId = "b1",
        batchNumber = "MLK-001-А",
        quantity = StockQuantity.Exact(value = PREVIEW_DETAILS_AVAILABLE),
        unit = "шт.",
        expiryDateLabel = "15.01.2027",
        expiryStatus = BatchExpiryStatus.VALID,
        isSelectable = true
    ),
    StockBatchItem(
        batchId = "b2",
        batchNumber = "MLK-001-Б",
        quantity = StockQuantity.Exact(value = PREVIEW_BATCH_QTY),
        unit = "шт.",
        expiryDateLabel = "01.01.2027",
        expiryStatus = BatchExpiryStatus.EXPIRES_TODAY,
        isSelectable = true
    ),
    StockBatchItem(
        batchId = "b3",
        batchNumber = "MLK-001-В",
        quantity = StockQuantity.Exact(value = 0),
        unit = "шт.",
        expiryDateLabel = "25.12.2026",
        expiryStatus = BatchExpiryStatus.EXPIRED,
        isSelectable = false
    ),
    StockBatchItem(
        batchId = "b4",
        batchNumber = null,
        quantity = StockQuantity.Unknown,
        unit = null,
        expiryDateLabel = null,
        expiryStatus = BatchExpiryStatus.UNKNOWN,
        isSelectable = false
    )
)

@Preview(name = "StockScreen 390dp Light", widthDp = 390, heightDp = 760)
@Composable
private fun StockScreenLightPreview() {
    OneKlassTheme(dark = false) {
        StockScreen(state = previewStockState(), onIntent = {})
    }
}

@Preview(name = "StockScreen 390dp Dark", widthDp = 390, heightDp = 760, uiMode = Configuration.UI_MODE_NIGHT_YES)
@Composable
private fun StockScreenDarkPreview() {
    OneKlassTheme(dark = true) {
        StockScreen(state = previewStockState(), onIntent = {})
    }
}

@Preview(name = "StockScreen 320dp Long Text 1.5x", widthDp = 320, heightDp = 760, fontScale = 1.5f)
@Composable
private fun StockScreenLongTextPreview() {
    OneKlassTheme(dark = false) {
        StockScreen(state = previewStockState(longText = true, stale = true), onIntent = {})
    }
}

@Preview(name = "StockScreen 599dp Compact", widthDp = 599, heightDp = 700)
@Composable
private fun StockScreenCompactBoundaryPreview() {
    OneKlassTheme(dark = false) {
        StockScreen(state = previewStockState(), onIntent = {})
    }
}

@Preview(name = "StockScreen 600dp Wide Light", widthDp = 600, heightDp = 700)
@Composable
private fun StockScreenWideLightPreview() {
    OneKlassTheme(dark = false) {
        StockScreen(state = previewStockState(), onIntent = {})
    }
}

@Preview(name = "StockScreen 600dp Wide Dark", widthDp = 600, heightDp = 700, uiMode = Configuration.UI_MODE_NIGHT_YES)
@Composable
private fun StockScreenWideDarkPreview() {
    OneKlassTheme(dark = true) {
        StockScreen(state = previewStockState(stale = true), onIntent = {})
    }
}

@Preview(name = "StockDetails Light", widthDp = 390, heightDp = 760)
@Composable
private fun StockDetailsLightPreview() {
    OneKlassTheme(dark = false) {
        StockDetailsScreen(state = previewDetailsState(), onIntent = {})
    }
}

@Preview(name = "StockDetails Dark", widthDp = 390, heightDp = 760, uiMode = Configuration.UI_MODE_NIGHT_YES)
@Composable
private fun StockDetailsDarkPreview() {
    OneKlassTheme(dark = true) {
        StockDetailsScreen(state = previewDetailsState(), onIntent = {})
    }
}

@Preview(name = "StockDetails Long Text", widthDp = 320, heightDp = 760, fontScale = 1.5f)
@Composable
private fun StockDetailsLongTextPreview() {
    OneKlassTheme(dark = false) {
        StockDetailsScreen(state = previewDetailsState(longText = true), onIntent = {})
    }
}

@Preview(name = "StockDetails Unsupported Batches Light", widthDp = 390, heightDp = 700)
@Composable
private fun StockDetailsUnsupportedBatchesLightPreview() {
    OneKlassTheme(dark = false) {
        StockDetailsScreen(state = previewDetailsState(unsupported = true), onIntent = {})
    }
}

@Preview(name = "StockDetails 20 Batches", widthDp = 390, heightDp = 900)
@Composable
private fun StockDetailsTwentyBatchesPreview() {
    OneKlassTheme(dark = false) {
        StockDetailsScreen(state = previewDetailsState(twentyBatches = true), onIntent = {})
    }
}
