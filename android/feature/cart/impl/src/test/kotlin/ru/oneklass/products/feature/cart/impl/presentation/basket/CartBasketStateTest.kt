package ru.oneklass.products.feature.cart.impl.presentation.basket

import java.io.File
import javax.xml.parsers.DocumentBuilderFactory
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.w3c.dom.Element
import ru.oneklass.products.core.designsystem.format.MoneyFormatter
import ru.oneklass.products.core.model.CurrencyCode
import ru.oneklass.products.core.model.FulfillmentType
import ru.oneklass.products.core.model.Money

class CartBasketStateTest {
    private val usd = CurrencyCode("USD")

    private fun line(
        lineId: String = "line-1",
        variantId: String = "var-1",
        name: String = "Молоко 3,2%",
        variantTitle: String? = "1 л",
        quantity: Int = 1,
        unit: Money = Money.ofMinor(199L, usd),
        total: Money = Money.ofMinor(199L * quantity, usd),
        availability: CartLineAvailability = CartLineAvailability.InStock,
        isUpdating: Boolean = false,
        saveError: String? = null,
        retryQuantity: Int? = null,
        canEdit: Boolean = true
    ): CartLineUiModel = CartLineUiModel(
        lineId = lineId,
        variantId = variantId,
        productName = name,
        variantTitle = variantTitle,
        unitPrice = unit,
        confirmedQuantity = quantity,
        lineTotal = total,
        availability = availability,
        isUpdating = isUpdating,
        saveErrorMessage = saveError,
        retryQuantity = retryQuantity,
        canEdit = canEdit
    )

    private fun cartState(
        lines: List<CartLineUiModel>,
        fulfillment: FulfillmentType = FulfillmentType.PICKUP,
        storeName: String? = "Магазин на Баумана",
        deliveryFee: Money? = null,
        capabilities: CartCapabilities = CartCapabilities(),
        changesSheet: CartChangesUiState? = null,
        isClearingCart: Boolean = false,
        isCheckoutEnabledByOwner: Boolean = true
    ): CartUiState = CartUiState(
        lines = lines,
        fulfillment = CartFulfillmentUiState(selected = fulfillment, storeName = storeName),
        summary = CartSummaryUiModel(
            itemCount = lines.sumOf { it.confirmedQuantity },
            goodsSubtotal = lines.takeIf { it.isNotEmpty() }?.let { Money.ofMinor(199L, usd) },
            deliveryFee = deliveryFee,
            total = lines.takeIf { it.isNotEmpty() }?.let { Money.ofMinor(199L, usd) }
        ),
        capabilities = capabilities,
        changesSheet = changesSheet,
        isClearingCart = isClearingCart,
        isCheckoutEnabledByOwner = isCheckoutEnabledByOwner
    )

    @Test
    fun `when evaluating quantity controls then normal boundary and locked states match rules`() {
        val cases = listOf(
            Triple(line(quantity = 0), true, QuantityControlState(0, false, true, false)),
            Triple(
                line(quantity = 0, availability = CartLineAvailability.Unavailable),
                true,
                QuantityControlState(0, false, false, false)
            ),
            Triple(
                line(quantity = 2, availability = CartLineAvailability.Unavailable),
                true,
                QuantityControlState(2, true, false, false)
            ),
            Triple(
                line(quantity = 2, availability = CartLineAvailability.LowStock(availableQuantity = 2)),
                true,
                QuantityControlState(2, true, false, false)
            ),
            Triple(
                line(quantity = 1, availability = CartLineAvailability.LowStock(availableQuantity = 2)),
                true,
                QuantityControlState(1, true, true, false)
            ),
            Triple(
                line(quantity = 2, availability = CartLineAvailability.LowStock(availableQuantity = null)),
                true,
                QuantityControlState(2, true, false, false)
            ),
            Triple(
                line(quantity = 2, isUpdating = true),
                true,
                QuantityControlState(2, false, false, true)
            ),
            Triple(
                line(quantity = 2, canEdit = false),
                true,
                QuantityControlState(2, false, false, true)
            ),
            Triple(
                line(quantity = 2),
                false,
                QuantityControlState(2, false, false, true)
            )
        )

        cases.forEach { (model, canEditLines, expected) ->
            assertEquals(expected, resolveQuantityControlState(model, canEditLines))
        }
    }

    @Test
    fun `when two variants share product name then line identity and confirmed total stay isolated`() {
        val first = line(lineId = "line-a", variantId = "var-1l", variantTitle = "1 л", quantity = 1)
        val second = line(lineId = "line-b", variantId = "var-500ml", variantTitle = "0,5 л", quantity = 1)
        val initial = cartState(lines = listOf(first, second))

        assertEquals("Молоко 3,2%, 1 л", resolveLineAccessibilityTitle(initial.lines[0]))
        assertEquals("Молоко 3,2%, 0,5 л", resolveLineAccessibilityTitle(initial.lines[1]))
        assertEquals("1,99\u00A0USD", MoneyFormatter.formatPlain(initial.lines[0].lineTotal))

        val confirmedUpdate = initial.copy(
            lines = listOf(
                first.copy(confirmedQuantity = 2, lineTotal = Money.ofMinor(398L, usd)),
                second
            )
        )
        assertEquals("3,98\u00A0USD", MoneyFormatter.formatPlain(confirmedUpdate.lines[0].lineTotal))
        assertEquals("1,99\u00A0USD", MoneyFormatter.formatPlain(confirmedUpdate.lines[1].lineTotal))
    }

    @Test
    fun `when checking empty one twelve zero and updating lines then checkout block reasons match`() {
        val twelveLines = List(12) { idx -> line(lineId = "l-$idx", variantId = "v-$idx") }

        assertEquals(CartCheckoutBlockReason.EMPTY, resolveCheckoutBlockReason(cartState(emptyList())))
        assertNull(resolveCheckoutBlockReason(cartState(listOf(line()))))
        assertNull(resolveCheckoutBlockReason(cartState(twelveLines)))
        assertNull(resolveCheckoutBlockReason(cartState(listOf(line(quantity = 0)))))
        assertEquals(
            CartCheckoutBlockReason.UPDATING,
            resolveCheckoutBlockReason(
                cartState(
                    twelveLines.mapIndexed { i, item ->
                        if (i == 3) item.copy(isUpdating = true) else item
                    }
                )
            )
        )
        assertTrue(resolveQuantityControlState(twelveLines[0], true).canIncrease)
        assertFalse(resolveQuantityControlState(twelveLines[3].copy(isUpdating = true), true).canDecrease)
    }

    @Test
    fun `when delivery fee is unknown then it stays null and does not become zero`() {
        val state = cartState(
            lines = listOf(line()),
            fulfillment = FulfillmentType.DELIVERY,
            deliveryFee = null
        )

        assertNull(state.summary.deliveryFee)
        assertFalse(isZeroAmount(state.summary.deliveryFee))
        assertTrue(isZeroAmount(Money.zero(CurrencyCode.RUB)))
        assertNull(resolveCheckoutBlockReason(state))
    }

    @Test
    fun `when line is unavailable over stock or capabilities disabled then checkout is blocked`() {
        assertEquals(
            CartCheckoutBlockReason.LINE_ISSUES,
            resolveCheckoutBlockReason(
                cartState(listOf(line(quantity = 1, availability = CartLineAvailability.Unavailable)))
            )
        )
        assertNull(
            resolveCheckoutBlockReason(
                cartState(listOf(line(quantity = 0, availability = CartLineAvailability.Unavailable)))
            )
        )
        assertEquals(
            CartCheckoutBlockReason.LINE_ISSUES,
            resolveCheckoutBlockReason(
                cartState(listOf(line(quantity = 3, availability = CartLineAvailability.LowStock(2))))
            )
        )
        assertNull(
            resolveCheckoutBlockReason(
                cartState(listOf(line(quantity = 2, availability = CartLineAvailability.LowStock(2))))
            )
        )
        assertEquals(
            CartCheckoutBlockReason.STORE_MISSING,
            resolveCheckoutBlockReason(cartState(listOf(line()), storeName = null))
        )
        assertEquals(
            CartCheckoutBlockReason.CAPABILITY_DISABLED,
            resolveCheckoutBlockReason(
                cartState(listOf(line()), capabilities = CartCapabilities(canCheckout = false))
            )
        )
        assertEquals(
            CartCheckoutBlockReason.OWNER_DISABLED,
            resolveCheckoutBlockReason(cartState(listOf(line()), isCheckoutEnabledByOwner = false))
        )
        assertFalse(canClearCart(cartState(listOf(line()), capabilities = CartCapabilities(canClearCart = false))))
        assertFalse(canClearCart(cartState(listOf(line(isUpdating = true)))))
        assertFalse(canClearCart(cartState(listOf(line()), isClearingCart = true)))
    }

    @Test
    fun `when changes revision updates or network fails then old consent stops unlocking confirm`() {
        val base = CartChangesUiState(
            revision = "rev-1",
            items = emptyList(),
            previousTotal = Money.ofMinor(199L, usd),
            updatedTotal = Money.ofMinor(398L, usd),
            consentedRevision = "rev-1"
        )
        assertTrue(base.isConsentCurrent)
        assertFalse(base.isConsentInvalidated)
        assertTrue(base.canConfirm)
        assertEquals(
            CartCheckoutBlockReason.REVIEW_OPEN,
            resolveCheckoutBlockReason(cartState(listOf(line()), changesSheet = base))
        )

        val newRevision = base.copy(revision = "rev-2")
        assertFalse(newRevision.isConsentCurrent)
        assertTrue(newRevision.isConsentInvalidated)
        assertFalse(newRevision.canConfirm)

        val failedSubmit = base.copy(errorMessage = "Сбой сети", isSubmitting = false)
        assertEquals("Сбой сети", failedSubmit.errorMessage)
        assertTrue(failedSubmit.canConfirm)

        val submitting = base.copy(isSubmitting = true)
        assertFalse(submitting.canConfirm)
        assertFalse(canInvokeChangesConsent(submitting))

        val blocked = base.copy(hasBlockingChanges = true)
        assertFalse(blocked.canConfirm)
        assertFalse(canInvokeChangesConsent(blocked))

        assertEquals(
            CartIntent.SetChangesConsent(revision = "rev-2", consented = true),
            formatChangesConsentToggle(newRevision, true)
        )
    }

    @Test
    fun `when checking remove and retry permissions then updating locks both actions`() {
        val failedLine = line(saveError = "Ошибка сети", retryQuantity = 2)
        val updatingLine = failedLine.copy(isUpdating = true)

        assertTrue(canRemoveLine(failedLine, canEditLines = true, isClearingCart = false))
        assertTrue(canRetryLineSave(failedLine, canEditLines = true, isClearingCart = false))
        assertFalse(canRemoveLine(updatingLine, canEditLines = true, isClearingCart = false))
        assertFalse(canRetryLineSave(updatingLine, canEditLines = true, isClearingCart = false))
        assertFalse(canRetryLineSave(line(saveError = "Ошибка", retryQuantity = null), true, false))
    }

    @Test
    fun `when inspecting basket resources and sources then conventions and boundaries hold`() {
        val strings = readResources("src/main/res/values/basket_strings.xml", "string")
        val dimens = readResources("src/main/res/values/basket_dimens.xml", "dimen")

        assertTrue(strings.isNotEmpty())
        assertTrue(strings.keys.all { it.startsWith("basket_") })
        assertTrue(strings.values.all { it.isNotBlank() })
        assertTrue(dimens.isNotEmpty())
        assertTrue(dimens.keys.all { it.startsWith("basket_") })
        assertTrue(File("src/main/res/drawable/basket_empty_cart.png").exists())

        val sourceDir = File("src/main/kotlin/ru/oneklass/products/feature/cart/impl/presentation/basket")
        val files = sourceDir.listFiles().orEmpty().filter { it.extension == "kt" }
        assertTrue(files.isNotEmpty())
        files.forEach { file ->
            val content = file.readText()
            assertFalse("${file.name} must not hardcode Color(0x...)", content.contains("Color(0x"))
            if (file.name != "CartViewModel.kt") {
                assertFalse(
                    "${file.name} must not use SetCartQuantityUseCase",
                    content.contains("SetCartQuantityUseCase")
                )
                assertFalse(
                    "${file.name} must not use ClearCartUseCase",
                    content.contains("ClearCartUseCase")
                )
            }
            assertFalse("${file.name} must not reference Saleor", content.contains("Saleor", ignoreCase = true))
            assertFalse("${file.name} must not import ktor", content.contains("import io.ktor"))
        }
    }

    private fun readResources(path: String, tag: String): Map<String, String> {
        val document = DocumentBuilderFactory.newInstance().newDocumentBuilder().parse(File(path))
        val nodes = document.getElementsByTagName(tag)
        return buildMap {
            for (index in 0 until nodes.length) {
                val element = nodes.item(index) as Element
                put(element.getAttribute("name"), element.textContent.trim())
            }
        }
    }
}
