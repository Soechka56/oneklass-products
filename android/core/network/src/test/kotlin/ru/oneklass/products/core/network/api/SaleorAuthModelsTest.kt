package ru.oneklass.products.core.network.api

import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.http.HttpStatusCode
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import ru.oneklass.products.core.model.UserId
import ru.oneklass.products.core.model.UserRole
import ru.oneklass.products.core.network.client.SaleorNetworkConfig
import ru.oneklass.products.core.network.client.TEST_ENDPOINT_URL
import ru.oneklass.products.core.network.client.createSaleorGraphQlClient
import ru.oneklass.products.core.network.client.jsonHeaders
import ru.oneklass.products.core.network.exception.SaleorResult
import ru.oneklass.products.core.network.model.SaleorAccessibleChannel
import ru.oneklass.products.core.network.model.SaleorAuthTokens
import ru.oneklass.products.core.network.model.SaleorLoginResult
import ru.oneklass.products.core.network.model.SaleorRefreshResult
import ru.oneklass.products.core.network.model.SaleorServerUser

class SaleorAuthModelsTest {

    @Test
    fun `when tokens and refresh result are formatted as string then secrets never appear`() {
        val accessToken = "eyJhbGciOiJIUzI1NiJ9.eyJzdWIiOiJidXllciJ9.accessSecret999"
        val refreshToken = "eyJhbGciOiJIUzI1NiJ9.eyJzdWIiOiJyZWZyZXNoIn0.refreshSecret888"
        val csrfToken = "csrf-secret-value-777"
        val user = SaleorServerUser(
            userId = UserId("VXNlcjox"),
            isStaff = false,
            isActive = true
        )

        val tokens = SaleorAuthTokens(
            accessToken = accessToken,
            refreshToken = refreshToken,
            csrfToken = csrfToken
        )
        val loginResult = SaleorLoginResult(tokens = tokens, user = user)
        val refreshResult = SaleorRefreshResult(accessToken = accessToken, user = user)

        val rendered = listOf(tokens.toString(), loginResult.toString(), refreshResult.toString())
        rendered.forEach { text ->
            assertFalse("accessToken leaked: $text", text.contains(accessToken))
            assertFalse("refreshToken leaked: $text", text.contains(refreshToken))
            assertFalse("csrfToken leaked: $text", text.contains(csrfToken))
            assertTrue("Expected redaction placeholder in: $text", text.contains("[REDACTED]"))
        }
        assertTrue(tokens.toString().contains("hasRefreshToken=true"))
        assertTrue(tokens.toString().contains("hasCsrfToken=true"))
    }

    @Test
    fun `when tokens or channels receive blank required values then construction fails`() {
        assertThrowsIllegalArgument { SaleorAuthTokens(accessToken = "   ") }
        assertThrowsIllegalArgument { SaleorAuthTokens(accessToken = "valid", refreshToken = "  ") }
        assertThrowsIllegalArgument { SaleorAuthTokens(accessToken = "valid", csrfToken = "") }
        assertThrowsIllegalArgument { SaleorRefreshResult(accessToken = "") }
        assertThrowsIllegalArgument { SaleorAccessibleChannel(slug = " ", name = "Default", currencyCode = "USD") }
        assertThrowsIllegalArgument {
            SaleorAccessibleChannel(slug = "default-channel", name = "Default", currencyCode = "")
        }
    }

    @Test
    fun `when server user is buyer then role is customer and order management is denied`() {
        val buyer = SaleorServerUser(
            userId = UserId("VXNlcjoxMDE="),
            isStaff = false,
            isActive = true,
            permissions = emptySet(),
            accessibleChannels = emptyList(),
            permissionGroups = emptySet()
        )

        assertEquals(UserRole.CUSTOMER, buyer.resolvedRole())
        assertFalse(buyer.canManageOrders)
        assertFalse(buyer.canAccessChannel("default-channel"))
        assertFalse(buyer.canManageOrdersInChannel("default-channel"))
        assertTrue(buyer.accessibleChannelSlugs.isEmpty())
    }

    @Test
    fun `when server user is active staff with manage orders and channel then only that channel is allowed`() {
        val employee = SaleorServerUser(
            userId = UserId("VXNlcjoyMDI="),
            isStaff = true,
            isActive = true,
            permissions = setOf(SaleorServerUser.PERMISSION_MANAGE_ORDERS),
            accessibleChannels = listOf(
                SaleorAccessibleChannel(slug = "default-channel", name = "Default Channel", currencyCode = "USD")
            ),
            permissionGroups = setOf("OneKlass Picker")
        )

        assertEquals(UserRole.EMPLOYEE, employee.resolvedRole())
        assertTrue(employee.canManageOrders)
        assertTrue(employee.canAccessChannel("default-channel"))
        assertTrue(employee.canManageOrdersInChannel("default-channel"))
        assertFalse(employee.canAccessChannel("channel-pln"))
        assertFalse(employee.canManageOrdersInChannel("channel-pln"))
        assertEquals(setOf("default-channel"), employee.accessibleChannelSlugs)
    }

    @Test
    fun `when staff user lacks permissions channels or is inactive then privileged access is denied`() {
        val defaultChannel = SaleorAccessibleChannel(
            slug = "default-channel",
            name = "Default Channel",
            currencyCode = "USD"
        )
        val staffWithoutPermissions = SaleorServerUser(
            userId = UserId("VXNlcjozMDE="),
            isStaff = true,
            isActive = true,
            permissions = emptySet(),
            accessibleChannels = listOf(defaultChannel)
        )
        val staffWithoutChannels = SaleorServerUser(
            userId = UserId("VXNlcjozMDI="),
            isStaff = true,
            isActive = true,
            permissions = setOf(SaleorServerUser.PERMISSION_MANAGE_ORDERS),
            accessibleChannels = emptyList()
        )
        val inactiveStaff = SaleorServerUser(
            userId = UserId("VXNlcjozMDM="),
            isStaff = true,
            isActive = false,
            permissions = setOf(SaleorServerUser.PERMISSION_MANAGE_ORDERS),
            accessibleChannels = listOf(defaultChannel)
        )

        assertEquals(UserRole.EMPLOYEE, staffWithoutPermissions.resolvedRole())
        assertFalse(staffWithoutPermissions.canManageOrders)
        assertTrue(staffWithoutPermissions.canAccessChannel("default-channel"))
        assertFalse(staffWithoutPermissions.canManageOrdersInChannel("default-channel"))

        assertEquals(UserRole.EMPLOYEE, staffWithoutChannels.resolvedRole())
        assertTrue(staffWithoutChannels.canManageOrders)
        assertFalse(staffWithoutChannels.canAccessChannel("default-channel"))
        assertFalse(staffWithoutChannels.canManageOrdersInChannel("default-channel"))

        assertEquals(UserRole.CUSTOMER, inactiveStaff.resolvedRole())
        assertFalse(inactiveStaff.hasPermission(SaleorServerUser.PERMISSION_MANAGE_ORDERS))
        assertFalse(inactiveStaff.canManageOrders)
        assertFalse(inactiveStaff.canAccessChannel("default-channel"))
        assertFalse(inactiveStaff.canManageOrdersInChannel("default-channel"))
    }

    @Test
    fun `when input collections mutate after construction then server user stays immutable`() {
        val mutablePerms = mutableSetOf("MANAGE_ORDERS")
        val mutableChannels = mutableListOf(
            SaleorAccessibleChannel(slug = "default-channel", name = "Default", currencyCode = "USD")
        )
        val mutableGroups = mutableSetOf("OneKlass Picker")

        val user = SaleorServerUser(
            userId = UserId("VXNlcjo0MDE="),
            isStaff = true,
            isActive = true,
            permissions = mutablePerms,
            accessibleChannels = mutableChannels,
            permissionGroups = mutableGroups
        )

        mutablePerms.clear()
        mutableChannels.clear()
        mutableGroups.clear()

        assertEquals(setOf("MANAGE_ORDERS"), user.permissions)
        assertEquals(listOf("default-channel"), user.accessibleChannels.map { it.slug })
        assertEquals(setOf("OneKlass Picker"), user.permissionGroups)
    }

    @Test
    fun `when employee logs in through auth api then permissions channels and groups are parsed accurately`() =
        runTest {
            val engine = MockEngine {
                respond(
                    content = """
                        {
                          "data": {
                            "tokenCreate": {
                              "token": "eyJhbGciOiJIUzI1NiJ9.eyJzdWIiOiJzdGFmZiJ9.staffToken01",
                              "refreshToken": "eyJhbGciOiJIUzI1NiJ9.eyJzdWIiOiJzdGFmZl9yIn0.staffRefresh01",
                              "csrfToken": "staff-csrf-01",
                              "errors": [],
                              "user": {
                                "id": "VXNlcjo5MDA=",
                                "isStaff": true,
                                "isActive": true,
                                "userPermissions": [
                                  { "code": "MANAGE_ORDERS", "name": "Manage orders." }
                                ],
                                "accessibleChannels": [
                                  { "slug": "default-channel", "name": "Default Channel", "currencyCode": "USD" }
                                ],
                                "permissionGroups": [
                                  { "name": "OneKlass Picker" }
                                ]
                              }
                            }
                          }
                        }
                    """.trimIndent(),
                    status = HttpStatusCode.OK,
                    headers = jsonHeaders()
                )
            }

            val result = createSaleorGraphQlClient(
                config = SaleorNetworkConfig(endpointUrl = TEST_ENDPOINT_URL),
                engine = engine
            ).use { client ->
                createSaleorAuthApi(client).login(
                    email = "picker.stub@example.test",
                    password = "PickerStubPassword!1"
                )
            }

            val login = (result as SaleorResult.Success).data
            assertEquals(UserId("VXNlcjo5MDA="), login.user.userId)
            assertEquals(UserRole.EMPLOYEE, login.user.resolvedRole())
            assertTrue(login.user.canManageOrders)
            assertTrue(login.user.canManageOrdersInChannel("default-channel"))
            assertFalse(login.user.canManageOrdersInChannel("channel-pln"))
            assertEquals(setOf("OneKlass Picker"), login.user.permissionGroups)
        }

    private fun assertThrowsIllegalArgument(block: () -> Unit) {
        val failed = try {
            block()
            false
        } catch (_: IllegalArgumentException) {
            true
        }
        assertTrue("Expected IllegalArgumentException", failed)
    }
}
