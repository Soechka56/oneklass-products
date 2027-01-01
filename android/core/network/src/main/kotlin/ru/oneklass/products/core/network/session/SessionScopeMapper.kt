package ru.oneklass.products.core.network.session

import ru.oneklass.products.core.model.AccessScope
import ru.oneklass.products.core.model.SessionGeneration
import ru.oneklass.products.core.model.StoreId
import ru.oneklass.products.core.model.UserRole
import ru.oneklass.products.core.network.exception.SaleorNetworkError
import ru.oneklass.products.core.network.exception.SaleorResult
import ru.oneklass.products.core.network.model.SaleorServerUser

internal object SessionScopeMapper {

    fun buildScope(
        serverUser: SaleorServerUser,
        preferredStoreId: StoreId?,
        generation: SessionGeneration,
        allowedStoresResolver: EmployeeAllowedStoresResolver
    ): AccessScope {
        val role = serverUser.resolvedRole()
        val allowedStores = when (role) {
            UserRole.EMPLOYEE -> allowedStoresResolver.resolve(serverUser)
            UserRole.CUSTOMER -> preferredStoreId?.let(::setOf).orEmpty()
        }
        val activeStore = when (role) {
            UserRole.EMPLOYEE -> resolveEmployeeActiveStore(preferredStoreId, allowedStores)
            UserRole.CUSTOMER -> preferredStoreId
        }
        return AccessScope(
            userId = serverUser.userId,
            role = role,
            activeStoreId = activeStore,
            allowedStoreIds = allowedStores,
            generation = generation
        )
    }

    fun reconcileRefreshedScope(
        currentScope: AccessScope,
        currentGeneration: SessionGeneration,
        serverUser: SaleorServerUser,
        allowedStoresResolver: EmployeeAllowedStoresResolver
    ): AccessScope {
        val candidate = buildScope(
            serverUser = serverUser,
            preferredStoreId = currentScope.activeStoreId,
            generation = currentScope.generation,
            allowedStoresResolver = allowedStoresResolver
        )
        val scopeChanged = candidate.userId != currentScope.userId ||
            candidate.role != currentScope.role ||
            candidate.activeStoreId != currentScope.activeStoreId ||
            candidate.allowedStoreIds != currentScope.allowedStoreIds
        return if (scopeChanged) {
            candidate.copy(generation = currentGeneration.next())
        } else {
            currentScope
        }
    }

    fun mapAuthError(error: SaleorNetworkError, treatMutationAsCredentials: Boolean): SessionError = when (error) {
        is SaleorNetworkError.MutationErrors -> if (treatMutationAsCredentials) {
            SessionError.InvalidCredentials(error.errors)
        } else {
            SessionError.Network(error)
        }
        is SaleorNetworkError.Unauthorized -> SessionError.Unauthorized(error.code)
        is SaleorNetworkError.Forbidden -> SessionError.Forbidden(error.code)
        SaleorNetworkError.Timeout,
        SaleorNetworkError.NetworkUnavailable,
        is SaleorNetworkError.RateLimited,
        is SaleorNetworkError.ServerError,
        is SaleorNetworkError.HttpClientError,
        SaleorNetworkError.InvalidJson,
        is SaleorNetworkError.GraphQlErrors,
        SaleorNetworkError.EmptyData -> SessionError.Network(error)
    }

    fun mapRefreshFailureToNetwork(
        refreshError: SessionError,
        originalError: SaleorNetworkError.Unauthorized
    ): SaleorResult.Failure = when (refreshError) {
        is SessionError.Network -> SaleorResult.Failure(refreshError.cause)
        is SessionError.Unauthorized -> SaleorResult.Failure(SaleorNetworkError.Unauthorized(refreshError.code))
        is SessionError.Forbidden -> SaleorResult.Failure(SaleorNetworkError.Forbidden(refreshError.code))
        else -> SaleorResult.Failure(originalError)
    }

    fun isPermanentTokenRejection(error: SaleorNetworkError): Boolean =
        error is SaleorNetworkError.Unauthorized || error is SaleorNetworkError.MutationErrors

    private fun resolveEmployeeActiveStore(preferredStoreId: StoreId?, allowedStores: Set<StoreId>): StoreId? = when {
        preferredStoreId != null && preferredStoreId in allowedStores -> preferredStoreId
        allowedStores.size == 1 -> allowedStores.single()
        else -> null
    }
}
