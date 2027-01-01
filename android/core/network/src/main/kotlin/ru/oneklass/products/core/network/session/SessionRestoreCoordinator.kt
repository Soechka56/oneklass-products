package ru.oneklass.products.core.network.session

import ru.oneklass.products.core.model.AccessScope
import ru.oneklass.products.core.model.StoreId
import ru.oneklass.products.core.network.api.SaleorAuthApi
import ru.oneklass.products.core.network.exception.SaleorNetworkError
import ru.oneklass.products.core.network.exception.SaleorResult
import ru.oneklass.products.core.network.model.SaleorServerUser

/**
 * Координирует восстановление сохранённой сессии через `tokenVerify` и запасной `tokenRefresh`.
 */
internal class SessionRestoreCoordinator(
    private val authApi: SaleorAuthApi,
    private val commitSession: suspend (Long, SaleorServerUser, StoredSessionTokens, StoreId?) ->
    SessionResult<AccessScope>,
    private val clearStaleStorage: suspend (Long) -> Unit
) {
    suspend fun restore(attemptId: Long, stored: StoredSessionTokens): SessionResult<AccessScope?> {
        val verifyResult = authApi.verifyToken(stored.accessToken)
        return when {
            verifyResult is SaleorResult.Success && verifyResult.data.isValid && verifyResult.data.user != null -> {
                val user = verifyResult.data.user!!
                if (!user.isActive) {
                    clearStaleStorage(attemptId)
                    SessionResult.Failure(SessionError.InactiveAccount)
                } else {
                    commitSession(attemptId, user, stored, stored.activeStoreId)
                }
            }
            verifyResult is SaleorResult.Failure &&
                !SessionScopeMapper.isPermanentTokenRejection(verifyResult.error) -> {
                SessionResult.Failure(
                    SessionScopeMapper.mapAuthError(verifyResult.error, treatMutationAsCredentials = false)
                )
            }
            else -> restoreViaRefreshToken(attemptId, stored)
        }
    }

    private suspend fun restoreViaRefreshToken(
        attemptId: Long,
        stored: StoredSessionTokens
    ): SessionResult<AccessScope?> {
        val refreshToken = stored.refreshToken
        return if (refreshToken == null) {
            clearStaleStorage(attemptId)
            SessionResult.Failure(SessionError.Unauthorized())
        } else {
            when (val refreshed = authApi.refreshToken(refreshToken)) {
                is SaleorResult.Failure -> {
                    if (SessionScopeMapper.isPermanentTokenRejection(refreshed.error)) {
                        clearStaleStorage(attemptId)
                    }
                    SessionResult.Failure(
                        SessionScopeMapper.mapAuthError(refreshed.error, treatMutationAsCredentials = false)
                    )
                }
                is SaleorResult.Success -> {
                    val user = refreshed.data.user
                    when {
                        user == null -> SessionResult.Failure(SessionError.Network(SaleorNetworkError.InvalidJson))
                        !user.isActive -> {
                            clearStaleStorage(attemptId)
                            SessionResult.Failure(SessionError.InactiveAccount)
                        }
                        else -> {
                            val updatedTokens = stored.copy(accessToken = refreshed.data.accessToken)
                            commitSession(attemptId, user, updatedTokens, stored.activeStoreId)
                        }
                    }
                }
            }
        }
    }
}
