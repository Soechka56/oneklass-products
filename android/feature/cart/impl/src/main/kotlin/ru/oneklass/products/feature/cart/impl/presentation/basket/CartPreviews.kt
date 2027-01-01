package ru.oneklass.products.feature.cart.impl.presentation.basket

import android.content.res.Configuration
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.dimensionResource
import androidx.compose.ui.tooling.preview.Preview
import ru.oneklass.products.core.designsystem.R as DesignR
import ru.oneklass.products.core.designsystem.components.Panel
import ru.oneklass.products.core.designsystem.theme.OneKlassTheme
import ru.oneklass.products.core.model.CurrencyCode
import ru.oneklass.products.core.model.FulfillmentType
import ru.oneklass.products.core.model.Money

private const val PREVIEW_TWELVE_COUNT = 12
private const val PREVIEW_ADULT_INDEX = 4
private const val PREVIEW_BASE_PRICE_MINOR = 9_900L
private const val PREVIEW_PRICE_STEP_MINOR = 100L
private val usd = CurrencyCode("USD")

private fun rub(minor: Long): Money = Money.ofMinor(minorUnits = minor, currency = CurrencyCode.RUB)

private fun usdMoney(minor: Long): Money = Money.ofMinor(minorUnits = minor, currency = usd)

private fun previewMilkLine(
    lineId: String = "line-milk-1l",
    variantId: String = "var-milk-1l",
    variantTitle: String = "1 л, ПЭТ-бутылка",
    quantity: Int = 2,
    unitMinor: Long = 2_539L,
    previousUnitMinor: Long? = null,
    availability: CartLineAvailability = CartLineAvailability.InStock,
    isUpdating: Boolean = false,
    saveError: String? = null,
    retryQty: Int? = null
): CartLineUiModel = CartLineUiModel(
    lineId = lineId,
    variantId = variantId,
    productName = "Молоко пастеризованное 3,2%",
    variantTitle = variantTitle,
    unitLabel = "1 л",
    unitPrice = rub(minor = unitMinor),
    previousUnitPrice = previousUnitMinor?.let { rub(minor = it) },
    confirmedQuantity = quantity,
    lineTotal = rub(minor = unitMinor * quantity),
    previousLineTotal = previousUnitMinor?.let { rub(minor = it * quantity) },
    availability = availability,
    isFinalPrice = true,
    isUpdating = isUpdating,
    saveErrorMessage = saveError,
    retryQuantity = retryQty
)

private fun previewBreadLine(): CartLineUiModel = CartLineUiModel(
    lineId = "line-bread",
    variantId = "var-bread-380",
    productName = "Батон нарезной",
    variantTitle = "380 г",
    unitLabel = "380 г",
    unitPrice = rub(minor = 1_227L),
    confirmedQuantity = 1,
    lineTotal = rub(minor = 1_227L)
)

private fun previewPickupState(): CartUiState = CartUiState(
    lines = listOf(previewMilkLine(), previewBreadLine()),
    fulfillment = CartFulfillmentUiState(
        selected = FulfillmentType.PICKUP,
        storeName = "Магазин на Баумана",
        storeAddress = "ул. Баумана, 12"
    ),
    summary = CartSummaryUiModel(
        itemCount = 3,
        goodsSubtotal = rub(minor = 6_305L),
        total = rub(minor = 6_305L)
    )
)

private fun previewDeliveryUnknownFeeState(): CartUiState = CartUiState(
    lines = listOf(
        previewMilkLine(
            previousUnitMinor = 2_390L,
            availability = CartLineAvailability.LowStock(availableQuantity = 2)
        ),
        previewBreadLine()
    ),
    fulfillment = CartFulfillmentUiState(
        selected = FulfillmentType.DELIVERY,
        storeName = "Магазин на Баумана",
        deliveryAddress = "ул. Кремлёвская, 35, кв. 14"
    ),
    summary = CartSummaryUiModel(
        itemCount = 3,
        goodsSubtotal = rub(minor = 6_305L),
        deliveryFee = null,
        total = rub(minor = 6_305L)
    )
)

private fun previewTwelveLinesState(): CartUiState {
    val lines = List(PREVIEW_TWELVE_COUNT) { index ->
        when (index) {
            0 -> previewMilkLine(
                lineId = "line-0",
                variantId = "var-milk-1l",
                variantTitle = "1 л, бутылка",
                isUpdating = true
            )
            1 -> previewMilkLine(
                lineId = "line-1",
                variantId = "var-milk-900ml",
                variantTitle = "900 мл, пакет",
                availability = CartLineAvailability.Unavailable,
                quantity = 2
            )
            2 -> CartLineUiModel(
                lineId = "line-2",
                variantId = "var-usd-item",
                productName = "Кофе молотый (импорт)",
                variantTitle = "250 г",
                unitPrice = usdMoney(minor = 398L),
                previousUnitPrice = usdMoney(minor = 199L),
                confirmedQuantity = 1,
                lineTotal = usdMoney(minor = 398L),
                previousLineTotal = usdMoney(minor = 199L)
            )
            3 -> previewMilkLine(
                lineId = "line-3",
                variantId = "var-zero",
                variantTitle = "0,5 л",
                quantity = 0,
                saveError = "Нет связи с магазином. Повторите сохранение.",
                retryQty = 1
            )
            else -> CartLineUiModel(
                lineId = "line-$index",
                variantId = "var-$index",
                productName = "Продукт с длинным наименованием для проверки переноса №${index + 1}",
                variantTitle = "Упаковка ${index + 1} шт.",
                unitPrice = rub(minor = PREVIEW_BASE_PRICE_MINOR + index * PREVIEW_PRICE_STEP_MINOR),
                confirmedQuantity = 1,
                lineTotal = rub(minor = PREVIEW_BASE_PRICE_MINOR + index * PREVIEW_PRICE_STEP_MINOR),
                isAdultOnly = index == PREVIEW_ADULT_INDEX
            )
        }
    }
    return CartUiState(
        lines = lines,
        fulfillment = CartFulfillmentUiState(
            selected = FulfillmentType.DELIVERY,
            storeName = "Учебная точка «Центральный гастроном на Профсоюзной улице»"
        ),
        summary = CartSummaryUiModel(
            itemCount = lines.sumOf { it.confirmedQuantity },
            goodsSubtotal = rub(minor = 123_456L),
            deliveryFee = null,
            total = rub(minor = 123_456L)
        )
    )
}

private fun previewChangesState(consentedRevision: String? = null, errorMessage: String? = null): CartChangesUiState =
    CartChangesUiState(
        revision = "rev-2",
        items = listOf(
            CartChangeLineUiModel(
                lineId = "line-milk-1l",
                variantId = "var-milk-1l",
                productName = "Молоко пастеризованное 3,2%",
                variantTitle = "1 л, ПЭТ-бутылка",
                previousUnitPrice = usdMoney(minor = 199L),
                updatedUnitPrice = usdMoney(minor = 398L),
                previousQuantity = 2,
                updatedQuantity = 1,
                previousLineTotal = usdMoney(minor = 398L),
                updatedLineTotal = usdMoney(minor = 398L),
                reason = "Обновилась цена и доступный остаток на точке"
            ),
            CartChangeLineUiModel(
                lineId = "line-bread",
                variantId = "var-bread-380",
                productName = "Батон нарезной с очень длинным названием для проверки переноса",
                previousQuantity = 1,
                updatedQuantity = 0,
                isRemoved = true,
                reason = "Снят с продажи"
            )
        ),
        previousTotal = usdMoney(minor = 699L),
        updatedTotal = usdMoney(minor = 398L),
        previousDeliveryFee = null,
        updatedDeliveryFee = null,
        consentedRevision = consentedRevision,
        errorMessage = errorMessage
    )

@Preview(name = "Cart Empty Light", widthDp = 390, heightDp = 760)
@Composable
private fun CartEmptyLightPreview() {
    OneKlassTheme(dark = false) {
        CartScreen(state = CartUiState(), onIntent = {})
    }
}

@Preview(name = "Cart Empty Dark", widthDp = 390, heightDp = 760, uiMode = Configuration.UI_MODE_NIGHT_YES)
@Composable
private fun CartEmptyDarkPreview() {
    OneKlassTheme(dark = true) {
        CartScreen(state = CartUiState(), onIntent = {})
    }
}

@Preview(name = "Cart Empty Long Text", widthDp = 320, heightDp = 700, fontScale = 1.5f)
@Composable
private fun CartEmptyLongTextPreview() {
    OneKlassTheme(dark = false) {
        CartScreen(
            state = CartUiState(
                screenErrorMessage = "Не удалось обновить корзину из-за временного сбоя сети."
            ),
            onIntent = {}
        )
    }
}

@Preview(name = "Cart Pickup Light 390", widthDp = 390, heightDp = 780)
@Composable
private fun CartPickupLightPreview() {
    OneKlassTheme(dark = false) {
        CartScreen(state = previewPickupState(), onIntent = {})
    }
}

@Preview(name = "Cart Pickup Dark 390", widthDp = 390, heightDp = 780, uiMode = Configuration.UI_MODE_NIGHT_YES)
@Composable
private fun CartPickupDarkPreview() {
    OneKlassTheme(dark = true) {
        CartScreen(state = previewPickupState(), onIntent = {})
    }
}

@Preview(name = "Cart Delivery 320 Font 1.5x", widthDp = 320, heightDp = 820, fontScale = 1.5f)
@Composable
private fun CartDeliveryNarrowLongTextPreview() {
    OneKlassTheme(dark = false) {
        CartScreen(state = previewDeliveryUnknownFeeState(), onIntent = {})
    }
}

@Preview(name = "Cart Breakpoint 599", widthDp = 599, heightDp = 800)
@Composable
private fun CartBreakpoint599Preview() {
    OneKlassTheme(dark = false) {
        CartScreen(state = previewDeliveryUnknownFeeState(), onIntent = {})
    }
}

@Preview(name = "Cart Breakpoint 600", widthDp = 600, heightDp = 800)
@Composable
private fun CartBreakpoint600Preview() {
    OneKlassTheme(dark = false) {
        CartScreen(state = previewDeliveryUnknownFeeState(), onIntent = {})
    }
}

@Preview(name = "Cart 12 Lines States", widthDp = 390, heightDp = 900)
@Composable
private fun CartTwelveLinesPreview() {
    OneKlassTheme(dark = false) {
        CartScreen(state = previewTwelveLinesState(), onIntent = {})
    }
}

@Preview(name = "CartLineRow States Light", widthDp = 390, heightDp = 900)
@Composable
private fun CartLineRowLightPreview() {
    OneKlassTheme(dark = false) {
        Surface {
            Column(
                modifier = Modifier
                    .verticalScroll(rememberScrollState())
                    .padding(dimensionResource(DesignR.dimen.ds_screen_padding)),
                verticalArrangement = Arrangement.spacedBy(dimensionResource(DesignR.dimen.ds_item_gap))
            ) {
                Panel {
                    CartLineRow(
                        line = previewMilkLine(
                            lineId = "a",
                            variantId = "v1",
                            variantTitle = "1 л, бутылка",
                            previousUnitMinor = 2_390L
                        ),
                        onIntent = {}
                    )
                }
                Panel {
                    CartLineRow(
                        line = previewMilkLine(
                            lineId = "b",
                            variantId = "v2",
                            variantTitle = "900 мл, пакет",
                            availability = CartLineAvailability.Unavailable,
                            quantity = 2
                        ),
                        onIntent = {}
                    )
                }
                Panel {
                    CartLineRow(
                        line = previewMilkLine(
                            lineId = "c",
                            variantId = "v3",
                            isUpdating = true
                        ),
                        onIntent = {}
                    )
                }
                Panel {
                    CartLineRow(
                        line = previewMilkLine(
                            lineId = "d",
                            variantId = "v4",
                            saveError = "Ошибка сохранения. Проверьте подключение.",
                            retryQty = 3
                        ),
                        onIntent = {}
                    )
                }
            }
        }
    }
}

@Preview(
    name = "CartLineRow States Dark",
    widthDp = 390,
    heightDp = 900,
    uiMode = Configuration.UI_MODE_NIGHT_YES
)
@Composable
private fun CartLineRowDarkPreview() {
    OneKlassTheme(dark = true) {
        Surface {
            Column(
                modifier = Modifier
                    .verticalScroll(rememberScrollState())
                    .padding(dimensionResource(DesignR.dimen.ds_screen_padding)),
                verticalArrangement = Arrangement.spacedBy(dimensionResource(DesignR.dimen.ds_item_gap))
            ) {
                Panel {
                    CartLineRow(
                        line = previewMilkLine(
                            availability = CartLineAvailability.LowStock(availableQuantity = 2)
                        ),
                        onIntent = {}
                    )
                }
                Panel {
                    CartLineRow(
                        line = previewMilkLine(
                            lineId = "zero",
                            variantId = "var-zero",
                            quantity = 0
                        ),
                        onIntent = {}
                    )
                }
            }
        }
    }
}

@Preview(name = "CartLineRow Long Text 320", widthDp = 320, fontScale = 1.5f)
@Composable
private fun CartLineRowLongTextPreview() {
    OneKlassTheme(dark = false) {
        Surface {
            Panel(modifier = Modifier.padding(dimensionResource(DesignR.dimen.ds_screen_padding))) {
                CartLineRow(
                    line = previewMilkLine(
                        variantTitle = "Фермерское ультрапастеризованное 1000 мл в картонной упаковке",
                        previousUnitMinor = 1_990L,
                        saveError = "Не удалось сохранить новое количество из-за таймаута.",
                        retryQty = 3
                    ),
                    onIntent = {}
                )
            }
        }
    }
}

@Preview(name = "CartChangesSheet Light", widthDp = 390, heightDp = 760)
@Composable
private fun CartChangesSheetLightPreview() {
    OneKlassTheme(dark = false) {
        CartChangesSheet(
            state = previewChangesState(consentedRevision = "rev-1"),
            onIntent = {}
        )
    }
}

@Preview(
    name = "CartChangesSheet Dark",
    widthDp = 390,
    heightDp = 760,
    uiMode = Configuration.UI_MODE_NIGHT_YES
)
@Composable
private fun CartChangesSheetDarkPreview() {
    OneKlassTheme(dark = true) {
        CartChangesSheet(
            state = previewChangesState(
                consentedRevision = "rev-2",
                errorMessage = "Не удалось связаться с магазином. Повторите попытку."
            ),
            onIntent = {}
        )
    }
}

@Preview(name = "CartChangesSheet Long Text 320", widthDp = 320, heightDp = 780, fontScale = 1.5f)
@Composable
private fun CartChangesSheetLongTextPreview() {
    OneKlassTheme(dark = false) {
        CartChangesSheet(
            state = previewChangesState(consentedRevision = "rev-1"),
            onIntent = {}
        )
    }
}
