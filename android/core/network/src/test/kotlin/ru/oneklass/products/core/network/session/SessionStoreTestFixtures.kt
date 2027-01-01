package ru.oneklass.products.core.network.session

import ru.oneklass.products.core.network.api.SaleorAuthApi
import ru.oneklass.products.core.network.exception.SaleorResult
import ru.oneklass.products.core.network.model.SaleorLoginResult
import ru.oneklass.products.core.network.model.SaleorRefreshResult
import ru.oneklass.products.core.network.model.SaleorServerUser
import ru.oneklass.products.core.network.model.SaleorVerifyResult

internal fun buyerTokenCreateJson(): String = """
    {
      "data": {
        "tokenCreate": {
          "token": "access-buyer-1",
          "refreshToken": "refresh-buyer-1",
          "csrfToken": "csrf-buyer-1",
          "errors": [],
          "user": {
            "id": "VXNlcjox",
            "isStaff": false,
            "isActive": true,
            "userPermissions": [],
            "accessibleChannels": [],
            "permissionGroups": []
          }
        }
      }
    }
""".trimIndent()

internal fun buyerCurrentUserJson(): String = """
    {
      "data": {
        "me": {
          "id": "VXNlcjox",
          "isStaff": false,
          "isActive": true,
          "userPermissions": [],
          "accessibleChannels": [],
          "permissionGroups": []
        }
      }
    }
""".trimIndent()

internal class StubSaleorAuthApi(
    private val onLogin: suspend (String, String) -> SaleorResult<SaleorLoginResult> = { _, _ ->
        error("Unexpected login")
    },
    private val onCurrentUser: suspend () -> SaleorResult<SaleorServerUser> = { error("Unexpected currentUser") },
    private val onVerify: suspend (String) -> SaleorResult<SaleorVerifyResult> = { error("Unexpected verify") },
    private val onRefresh: suspend (String) -> SaleorResult<SaleorRefreshResult> = { error("Unexpected refresh") },
    private val onLogoutAll: suspend () -> SaleorResult<Unit> = { SaleorResult.Success(Unit) }
) : SaleorAuthApi {
    override suspend fun login(email: String, password: String): SaleorResult<SaleorLoginResult> =
        onLogin(email, password)

    override suspend fun currentUser(): SaleorResult<SaleorServerUser> = onCurrentUser()

    override suspend fun verifyToken(token: String): SaleorResult<SaleorVerifyResult> = onVerify(token)

    override suspend fun refreshToken(refreshToken: String): SaleorResult<SaleorRefreshResult> = onRefresh(refreshToken)

    override suspend fun logoutAllSessions(): SaleorResult<Unit> = onLogoutAll()
}

internal class FakePersistentTokenStorage(initial: StoredSessionTokens? = null) : SessionTokenStorage {
    private var value: StoredSessionTokens? = initial

    override val isPersistent: Boolean = true

    override suspend fun read(): StoredSessionTokens? = value

    override suspend fun write(tokens: StoredSessionTokens) {
        value = tokens
    }

    override suspend fun clear() {
        value = null
    }
}
