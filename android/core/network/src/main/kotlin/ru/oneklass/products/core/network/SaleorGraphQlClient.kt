package ru.oneklass.products.core.network

import io.ktor.client.engine.HttpClientEngine

/** Клиент выполнения GraphQL-операций Saleor без раскрытия HTTP-движка и учётных данных. */
interface SaleorGraphQlClient : AutoCloseable {
    /** Выполняет GraphQL-операцию ровно один раз без автоматических повторов. */
    suspend fun <T> execute(operation: SaleorOperation<T>): SaleorResult<T>
}

/** Создаёт клиент Saleor GraphQL поверх OkHttp с отключёнными редиректами и автоповторами. */
fun createSaleorGraphQlClient(
    config: SaleorNetworkConfig,
    tokenProvider: SaleorTokenProvider? = null,
    logSink: ((String) -> Unit)? = null
): SaleorGraphQlClient = KtorSaleorGraphQlClient(
    config = config,
    httpClient = createOkHttpSaleorClient(config, logSink),
    tokenProvider = tokenProvider
)

internal fun createSaleorGraphQlClient(
    config: SaleorNetworkConfig,
    engine: HttpClientEngine,
    tokenProvider: SaleorTokenProvider? = null,
    logSink: ((String) -> Unit)? = null
): SaleorGraphQlClient = KtorSaleorGraphQlClient(
    config = config,
    httpClient = createEngineSaleorClient(config, engine, logSink),
    tokenProvider = tokenProvider
)
