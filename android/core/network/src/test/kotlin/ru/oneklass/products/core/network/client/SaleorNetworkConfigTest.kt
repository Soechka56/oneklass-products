package ru.oneklass.products.core.network.client

import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class SaleorNetworkConfigTest {

    @Test
    fun `when endpoint url uses https or http without credentials then config is accepted`() {
        val httpsConfig = SaleorNetworkConfig(endpointUrl = TEST_ENDPOINT_URL)
        val httpConfig = SaleorNetworkConfig(
            endpointUrl = "http://localhost:8000/graphql/",
            connectTimeoutMs = 5_000L,
            requestTimeoutMs = 15_000L,
            socketTimeoutMs = 15_000L,
            enableLogging = true
        )

        assertEquals(TEST_ENDPOINT_URL, httpsConfig.endpointUrl)
        assertEquals("http://localhost:8000/graphql/", httpConfig.endpointUrl)
        assertTrue(httpConfig.enableLogging)
    }

    @Test
    fun `when endpoint url is blank or has invalid scheme or host then config is rejected`() {
        val invalidUrls = listOf(
            "",
            "   ",
            " https://store.example/graphql/ ",
            "ftp://store.example/graphql/",
            "file:///tmp/graphql",
            "https:///graphql/",
            "not a uri"
        )

        invalidUrls.forEach { url ->
            assertThrows(IllegalArgumentException::class.java) {
                SaleorNetworkConfig(endpointUrl = url)
            }
        }
    }

    @Test
    fun `when endpoint url contains embedded credentials then config is rejected without leaking them`() {
        val secret = "SuperSecretCred99"
        val errorWithUserPass = assertThrows(IllegalArgumentException::class.java) {
            SaleorNetworkConfig(endpointUrl = "https://buyer:$secret@store.example/graphql/")
        }
        val errorWithTokenUser = assertThrows(IllegalArgumentException::class.java) {
            SaleorNetworkConfig(endpointUrl = "https://$secret@store.example/graphql/")
        }

        assertFalse(errorWithUserPass.message.orEmpty().contains(secret))
        assertFalse(errorWithTokenUser.message.orEmpty().contains(secret))
    }

    @Test
    fun `when any timeout is non positive then config is rejected`() {
        assertThrows(IllegalArgumentException::class.java) {
            SaleorNetworkConfig(endpointUrl = TEST_ENDPOINT_URL, connectTimeoutMs = 0L)
        }
        assertThrows(IllegalArgumentException::class.java) {
            SaleorNetworkConfig(endpointUrl = TEST_ENDPOINT_URL, requestTimeoutMs = -1L)
        }
        assertThrows(IllegalArgumentException::class.java) {
            SaleorNetworkConfig(endpointUrl = TEST_ENDPOINT_URL, socketTimeoutMs = 0L)
        }
    }

    @Test
    fun `when mutation allows partial data or fields are blank then operation fails and toString hides secrets`() {
        assertThrows(IllegalArgumentException::class.java) {
            SaleorOperation(
                operationName = "UpdateCart",
                query = "mutation UpdateCart { ok }",
                isMutation = true,
                partialDataPolicy = PartialDataPolicy.ALLOW_PARTIAL,
                dataDeserializer = ShopResponseData.serializer()
            )
        }
        assertThrows(IllegalArgumentException::class.java) {
            SaleorOperation(
                operationName = " ",
                query = "query Shop { shop { name } }",
                dataDeserializer = ShopResponseData.serializer()
            )
        }
        assertThrows(IllegalArgumentException::class.java) {
            SaleorOperation(
                operationName = "Shop",
                query = "",
                dataDeserializer = ShopResponseData.serializer()
            )
        }

        val secretPassword = "HiddenPassword!777"
        val operation = SaleorOperation(
            operationName = "TokenCreate",
            query = "mutation TokenCreate { tokenCreate { token } }",
            variables = buildJsonObject {
                put("email", "buyer@example.com")
                put("password", secretPassword)
            },
            isMutation = true,
            dataDeserializer = TokenCreateData.serializer()
        )

        val rendered = operation.toString()
        assertTrue(rendered.contains("TokenCreate"))
        assertFalse(rendered.contains(secretPassword))
        assertFalse(rendered.contains("buyer@example.com"))
    }
}
