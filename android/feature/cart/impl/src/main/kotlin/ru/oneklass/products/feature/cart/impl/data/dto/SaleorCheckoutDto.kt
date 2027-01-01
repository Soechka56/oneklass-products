package ru.oneklass.products.feature.cart.impl.data.dto

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonElement
import ru.oneklass.products.core.network.exception.SaleorMutationError

@Serializable
internal data class SaleorMoneyDto(val amount: JsonElement? = null, val currency: String? = null)

@Serializable
internal data class SaleorTaxedMoneyDto(val gross: SaleorMoneyDto? = null)

@Serializable
internal data class SaleorCheckoutChannelDto(val slug: String? = null)

@Serializable
internal data class SaleorCheckoutThumbnailDto(val url: String? = null)

@Serializable
internal data class SaleorCheckoutProductDto(
    val id: String? = null,
    val name: String? = null,
    val thumbnail: SaleorCheckoutThumbnailDto? = null
)

@Serializable
internal data class SaleorCheckoutVariantDto(
    val id: String? = null,
    val name: String? = null,
    val quantityAvailable: Int? = null,
    val product: SaleorCheckoutProductDto? = null
)

@Serializable
internal data class SaleorCheckoutLineProblemDto(
    @SerialName("__typename")
    val typeName: String? = null,
    val availableQuantity: Int? = null
)

@Serializable
internal data class SaleorCheckoutLineDto(
    val id: String? = null,
    val quantity: Int? = null,
    val unitPrice: SaleorTaxedMoneyDto? = null,
    val priorUnitPrice: SaleorMoneyDto? = null,
    val totalPrice: SaleorTaxedMoneyDto? = null,
    val priorTotalPrice: SaleorMoneyDto? = null,
    val problems: List<SaleorCheckoutLineProblemDto?>? = null,
    val variant: SaleorCheckoutVariantDto? = null
)

@Serializable
internal data class SaleorCheckoutDto(
    val id: String? = null,
    val channel: SaleorCheckoutChannelDto? = null,
    val quantity: Int? = null,
    val updatedAt: String? = null,
    val subtotalPrice: SaleorTaxedMoneyDto? = null,
    val shippingPrice: SaleorTaxedMoneyDto? = null,
    val totalPrice: SaleorTaxedMoneyDto? = null,
    val lines: List<SaleorCheckoutLineDto?>? = null
)

@Serializable
internal data class SaleorCheckoutErrorDto(
    val field: String? = null,
    val code: String? = null,
    val message: String? = null
) {
    fun toMutationError(): SaleorMutationError = SaleorMutationError(
        field = field?.trim()?.takeIf { it.isNotEmpty() },
        code = code?.trim()?.takeIf { it.isNotEmpty() },
        safeMessage = message.orEmpty()
    )
}

@Serializable
internal data class SaleorCheckoutMutationPayloadDto(
    val checkout: SaleorCheckoutDto? = null,
    val errors: List<SaleorCheckoutErrorDto> = emptyList()
)

@Serializable
internal data class SaleorGetCheckoutResponseDto(val checkout: SaleorCheckoutDto? = null)

@Serializable
internal data class SaleorCheckoutEdgeDto(val node: SaleorCheckoutDto? = null)

@Serializable
internal data class SaleorCheckoutConnectionDto(val edges: List<SaleorCheckoutEdgeDto?>? = null)

@Serializable
internal data class SaleorCurrentUserCheckoutsDto(
    val id: String? = null,
    val checkouts: SaleorCheckoutConnectionDto? = null
)

@Serializable
internal data class SaleorGetCurrentUserCheckoutsResponseDto(val me: SaleorCurrentUserCheckoutsDto? = null)

@Serializable
internal data class SaleorCheckoutCreateResponseDto(val checkoutCreate: SaleorCheckoutMutationPayloadDto? = null)

@Serializable
internal data class SaleorCheckoutLinesAddResponseDto(val checkoutLinesAdd: SaleorCheckoutMutationPayloadDto? = null)

@Serializable
internal data class SaleorCheckoutLinesUpdateResponseDto(
    val checkoutLinesUpdate: SaleorCheckoutMutationPayloadDto? = null
)

@Serializable
internal data class SaleorCheckoutLinesDeleteResponseDto(
    val checkoutLinesDelete: SaleorCheckoutMutationPayloadDto? = null
)
