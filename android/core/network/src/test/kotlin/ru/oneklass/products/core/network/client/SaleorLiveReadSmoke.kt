package ru.oneklass.products.core.network.client

import kotlin.system.exitProcess
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import ru.oneklass.products.core.network.exception.SaleorResult

@Serializable
private data class LiveShopDto(val name: String)

@Serializable
private data class LiveProductNodeDto(val id: String, val name: String)

@Serializable
private data class LiveProductEdgeDto(val node: LiveProductNodeDto)

@Serializable
private data class LiveProductsConnectionDto(val totalCount: Int, val edges: List<LiveProductEdgeDto>)

@Serializable
private data class LiveReadSmokeData(val shop: LiveShopDto, val products: LiveProductsConnectionDto)

internal object SaleorLiveReadSmoke {
    private const val DEFAULT_ENDPOINT_URL = "https://store-bmtvxslx.eu.saleor.cloud/graphql/"
    private const val DEFAULT_CHANNEL = "default-channel"

    private const val LIVE_READ_QUERY = """
        query LiveReadSmoke(${'$'}channel: String!) {
            shop {
                name
            }
            products(channel: ${'$'}channel, first: 1) {
                totalCount
                edges {
                    node {
                        id
                        name
                    }
                }
            }
        }
    """

    @JvmStatic
    fun main(args: Array<String>) {
        val endpointUrl = args.getOrNull(0)?.takeIf { it.isNotBlank() } ?: DEFAULT_ENDPOINT_URL
        val channel = args.getOrNull(1)?.takeIf { it.isNotBlank() } ?: DEFAULT_CHANNEL

        val operation = SaleorOperation(
            operationName = "LiveReadSmoke",
            query = LIVE_READ_QUERY.trimIndent(),
            variables = buildJsonObject { put("channel", channel) },
            isMutation = false,
            requiresAuth = false,
            dataDeserializer = LiveReadSmokeData.serializer()
        )

        val result = runBlocking {
            createSaleorGraphQlClient(
                config = SaleorNetworkConfig(endpointUrl = endpointUrl)
            ).use { client ->
                client.execute(operation)
            }
        }

        when (result) {
            is SaleorResult.Success -> {
                val firstNode = result.data.products.edges.firstOrNull()?.node
                println(
                    "LIVE_READ_OK shop=${result.data.shop.name} " +
                        "totalCount=${result.data.products.totalCount} " +
                        "firstProductId=${firstNode?.id} firstProductName=${firstNode?.name}"
                )
            }
            is SaleorResult.Failure -> {
                System.err.println("LIVE_READ_FAILED error=${result.error}")
                exitProcess(1)
            }
        }
    }
}
