package ru.oneklass.products.feature.catalog.impl.data

import kotlin.system.exitProcess
import kotlinx.coroutines.runBlocking
import ru.oneklass.products.core.model.CurrencyCode
import ru.oneklass.products.core.model.Money
import ru.oneklass.products.core.network.client.SaleorNetworkConfig
import ru.oneklass.products.core.network.client.createSaleorGraphQlClient
import ru.oneklass.products.feature.catalog.api.domain.model.CatalogAvailability
import ru.oneklass.products.feature.catalog.api.domain.model.CatalogPageRequest
import ru.oneklass.products.feature.catalog.api.domain.model.CatalogProduct
import ru.oneklass.products.feature.catalog.api.domain.model.CatalogStockState
import ru.oneklass.products.feature.catalog.api.domain.model.CatalogVariantSelection
import ru.oneklass.products.feature.catalog.impl.data.repository.CatalogRepositoryImpl

internal object CatalogSaleorLiveCheck {
    private const val DEFAULT_ENDPOINT_URL = "https://store-bmtvxslx.eu.saleor.cloud/graphql/"
    private const val PRIMARY_CHANNEL = "default-channel"
    private const val SECONDARY_CHANNEL = "channel-pln"
    private const val TARGET_PRODUCT_ID = "UHJvZHVjdDoxNTI="
    private const val TARGET_VARIANT_ID = "UHJvZHVjdFZhcmlhbnQ6Mzg0"
    private const val TARGET_PRODUCT_NAME = "Apple Juice"
    private const val EXPECTED_USD_MINOR = 199L
    private const val EXPECTED_PLN_MINOR = 599L
    private const val EXPECTED_STOCK_QUANTITY = 50
    private const val MAX_PAGES = 10

    @JvmStatic
    fun main(args: Array<String>) {
        val endpointUrl = args.getOrNull(0)?.takeIf { it.isNotBlank() } ?: DEFAULT_ENDPOINT_URL
        val cacheStore = InMemoryCatalogCacheStore()

        val outcome = runCatching {
            runBlocking {
                createSaleorGraphQlClient(config = SaleorNetworkConfig(endpointUrl = endpointUrl)).use { client ->
                    val repository = CatalogRepositoryImpl(client = client, cacheStore = cacheStore)
                    val usdMatch = verifyChannel(
                        repository = repository,
                        channelSlug = PRIMARY_CHANNEL,
                        expectedPrice = Money.ofMinor(EXPECTED_USD_MINOR, CurrencyCode("USD"))
                    )
                    val plnMatch = verifyChannel(
                        repository = repository,
                        channelSlug = SECONDARY_CHANNEL,
                        expectedPrice = Money.ofMinor(EXPECTED_PLN_MINOR, CurrencyCode("PLN"))
                    )
                    val searchMatch = verifySearch(repository = repository, channelSlug = PRIMARY_CHANNEL)
                    listOf(usdMatch, plnMatch, searchMatch)
                }
            }
        }

        outcome.onSuccess { lines ->
            lines.forEach(::println)
            println("LIVE_CATALOG_CHECK_OK channels=2 baseline=A1")
        }.onFailure { error ->
            System.err.println("LIVE_CATALOG_CHECK_FAILED message=${error.message}")
            error.printStackTrace(System.err)
            exitProcess(1)
        }
    }

    private suspend fun verifyChannel(
        repository: CatalogRepositoryImpl,
        channelSlug: String,
        expectedPrice: Money
    ): String {
        val product = findTargetProduct(repository, channelSlug)
        check(product.name == TARGET_PRODUCT_NAME) {
            "[$channelSlug] Unexpected product name: expected '$TARGET_PRODUCT_NAME', got '${product.name}'"
        }
        check(product.availability == CatalogAvailability.AVAILABLE) {
            "[$channelSlug] Expected AVAILABLE, got ${product.availability}"
        }
        val selection = product.variantSelection
        val variant = when (selection) {
            is CatalogVariantSelection.Single -> selection.variant
            is CatalogVariantSelection.RequiresExplicitChoice -> {
                selection.variants.firstOrNull { it.variantId == TARGET_VARIANT_ID }
            }
            CatalogVariantSelection.Unavailable -> null
        } ?: error("[$channelSlug] Variant $TARGET_VARIANT_ID not found in product ${product.productId}")

        check(variant.variantId == TARGET_VARIANT_ID) {
            "[$channelSlug] Expected variantId=$TARGET_VARIANT_ID, got ${variant.variantId}"
        }
        check(variant.price == expectedPrice) {
            "[$channelSlug] Price mismatch: expected $expectedPrice, got ${variant.price}"
        }
        check(variant.stockState == CatalogStockState.InStock(EXPECTED_STOCK_QUANTITY)) {
            "[$channelSlug] Stock mismatch: expected InStock($EXPECTED_STOCK_QUANTITY), got ${variant.stockState}"
        }
        check(variant.canOrder && product.canOrder) {
            "[$channelSlug] Expected orderable fresh variant"
        }
        return "CHANNEL_OK channel=$channelSlug productId=${product.productId} name=\"${product.name}\" " +
            "variantId=${variant.variantId} price=${variant.price?.toBigDecimal()} ${variant.price?.currency?.code} " +
            "minorUnits=${variant.price?.minorUnits} availability=${product.availability} " +
            "stock=${variant.stockState}"
    }

    private suspend fun findTargetProduct(repository: CatalogRepositoryImpl, channelSlug: String): CatalogProduct {
        var pageIndex = 0
        var afterCursor: String? = null
        while (pageIndex < MAX_PAGES) {
            val page = repository.getPage(
                accessScope = null,
                request = CatalogPageRequest(
                    channelSlug = channelSlug,
                    pageIndex = pageIndex,
                    afterCursor = afterCursor
                )
            ).getOrThrow()
            check(!page.isStale && page.allowsOrdering) {
                "[$channelSlug] Expected fresh page with allowsOrdering=true"
            }
            val match = page.products.firstOrNull { it.productId == TARGET_PRODUCT_ID }
            if (match != null) return match
            if (!page.hasNextPage) break
            afterCursor = page.nextCursor
            pageIndex++
        }
        error("[$channelSlug] Target product $TARGET_PRODUCT_ID not found within $MAX_PAGES pages")
    }

    private suspend fun verifySearch(repository: CatalogRepositoryImpl, channelSlug: String): String {
        val page = repository.getPage(
            accessScope = null,
            request = CatalogPageRequest(channelSlug = channelSlug, query = TARGET_PRODUCT_NAME)
        ).getOrThrow()
        val match = page.products.firstOrNull { it.productId == TARGET_PRODUCT_ID }
            ?: error("[$channelSlug] Search query '$TARGET_PRODUCT_NAME' did not return $TARGET_PRODUCT_ID")
        return "SEARCH_OK channel=$channelSlug query=\"$TARGET_PRODUCT_NAME\" " +
            "matchedProductId=${match.productId} returnedCount=${page.products.size}"
    }
}
