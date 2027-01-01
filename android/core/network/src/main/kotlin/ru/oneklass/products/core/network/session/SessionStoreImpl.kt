package ru.oneklass.products.core.network.session

import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import ru.oneklass.products.core.common.session.SessionCleanup
import ru.oneklass.products.core.common.session.runAllSessionCleanups
import ru.oneklass.products.core.model.AccessScope
import ru.oneklass.products.core.model.SessionGeneration
import ru.oneklass.products.core.model.StoreId
import ru.oneklass.products.core.model.UserRole
import ru.oneklass.products.core.network.api.SaleorAuthApi
import ru.oneklass.products.core.network.exception.SaleorNetworkError
import ru.oneklass.products.core.network.exception.SaleorResult
import ru.oneklass.products.core.network.model.SaleorServerUser

/**
 * Потокобезопасная реализация [SessionStore].
 *
 * Гарантирует:
 * - единое атомарное состояние через [state] и [access];
 * - сериализацию refresh через [refreshMutex] с повторной проверкой актуальности токена и поколения;
 * - отбрасывание запоздавших сетевых ответов после logout, повторного входа или смены аккаунта;
 * - полную очистку токенов и зарегистрированных кэшей при выходе.
 */
class SessionStoreImpl(
    private val authApi: SaleorAuthApi,
    private val tokenHolder: SessionTokenHolder,
    private val tokenStorage: SessionTokenStorage = InMemorySessionTokenStorage(),
    private val allowedStoresResolver: EmployeeAllowedStoresResolver = DefaultEmployeeAllowedStoresResolver,
    private val cleanups: List<SessionCleanup> = emptyList()
) : SessionStore {

    private data class InternalSession(
        val authEpoch: Long = 0L,
        val generation: SessionGeneration = SessionGeneration.INITIAL,
        val latestAuthAttemptId: Long = 0L,
        val activeState: SessionState = SessionState.Unauthenticated,
        val tokens: StoredSessionTokens? = null
    )

    private val stateMutex = Mutex()
    private val refreshMutex = Mutex()
    private var internal = InternalSession()
    private val restoreCoordinator = SessionRestoreCoordinator(
        authApi = authApi,
        commitSession = ::commitAuthenticatedSession,
        clearStaleStorage = ::clearStorageIfAttemptCurrent
    )

    private val mutableState = MutableStateFlow<SessionState>(SessionState.Unauthenticated)
    private val mutableAccess = MutableStateFlow<AccessScope?>(null)

    override val state: StateFlow<SessionState> = mutableState.asStateFlow()
    override val access: StateFlow<AccessScope?> = mutableAccess.asStateFlow()
    override val isPersistentStorageEnabled: Boolean
        get() = tokenStorage.isPersistent

    override suspend fun login(
        email: String,
        password: String,
        preferredStoreId: StoreId?
    ): SessionResult<AccessScope> {
        currentCoroutineContext().ensureActive()
        val attemptId = stateMutex.withLock {
            val next = internal.latestAuthAttemptId + 1L
            internal = internal.copy(latestAuthAttemptId = next)
            next
        }

        return when (val result = authApi.login(email, password)) {
            is SaleorResult.Failure -> SessionResult.Failure(
                SessionScopeMapper.mapAuthError(result.error, treatMutationAsCredentials = true)
            )
            is SaleorResult.Success -> {
                val user = result.data.user
                if (!user.isActive) {
                    SessionResult.Failure(SessionError.InactiveAccount)
                } else {
                    val tokens = StoredSessionTokens(
                        accessToken = result.data.tokens.accessToken,
                        refreshToken = result.data.tokens.refreshToken,
                        csrfToken = result.data.tokens.csrfToken,
                        activeStoreId = preferredStoreId
                    )
                    commitAuthenticatedSession(attemptId, user, tokens, preferredStoreId)
                }
            }
        }
    }

    override suspend fun restoreSession(): SessionResult<AccessScope?> {
        currentCoroutineContext().ensureActive()
        val stored = tokenStorage.read() ?: return SessionResult.Success(null)
        val attemptId = stateMutex.withLock {
            val next = internal.latestAuthAttemptId + 1L
            internal = internal.copy(latestAuthAttemptId = next)
            next
        }
        return restoreCoordinator.restore(attemptId, stored)
    }

    override suspend fun refreshAccessToken(failedAccessToken: String?): SessionResult<String> {
        currentCoroutineContext().ensureActive()
        val beforeLock = stateMutex.withLock { internal }
        val beforeTokens = beforeLock.tokens
        if (beforeLock.activeState !is SessionState.Authenticated || beforeTokens == null) {
            return SessionResult.Failure(SessionError.NoActiveSession)
        }
        val expectedOldToken = failedAccessToken?.trim()?.takeIf { it.isNotEmpty() } ?: beforeTokens.accessToken
        val originAuthEpoch = beforeLock.authEpoch

        return refreshMutex.withLock {
            performLockedRefresh(originAuthEpoch = originAuthEpoch, expectedOldToken = expectedOldToken)
        }
    }

    override suspend fun switchStore(storeId: StoreId): SessionResult<AccessScope> {
        currentCoroutineContext().ensureActive()
        return stateMutex.withLock {
            val authenticated = internal.activeState as? SessionState.Authenticated
            val currentScope = authenticated?.scope
            when {
                authenticated == null || currentScope == null -> SessionResult.Failure(SessionError.NoActiveSession)
                currentScope.role == UserRole.EMPLOYEE && storeId !in currentScope.allowedStoreIds ->
                    SessionResult.Failure(SessionError.StoreNotAllowed(storeId))
                currentScope.activeStoreId == storeId -> SessionResult.Success(currentScope)
                else -> {
                    val nextGeneration = internal.generation.next()
                    val updatedScope = currentScope.switchStore(storeId).copy(generation = nextGeneration)
                    val updatedTokens = internal.tokens?.copy(activeStoreId = updatedScope.activeStoreId)
                    val updatedState = authenticated.copy(scope = updatedScope)
                    internal = internal.copy(
                        generation = nextGeneration,
                        activeState = updatedState,
                        tokens = updatedTokens
                    )
                    updatedTokens?.let { tokenStorage.write(it) }
                    mutableState.value = updatedState
                    mutableAccess.value = updatedState.scope
                    SessionResult.Success(updatedScope)
                }
            }
        }
    }

    override suspend fun logout(revokeServerSessions: Boolean): SessionResult<Unit> {
        currentCoroutineContext().ensureActive()
        val (previousScope, previousToken) = stateMutex.withLock {
            val scope = (internal.activeState as? SessionState.Authenticated)?.scope
            val token = internal.tokens?.accessToken
            internal = internal.copy(
                authEpoch = internal.authEpoch + 1L,
                generation = internal.generation.next(),
                latestAuthAttemptId = internal.latestAuthAttemptId + 1L,
                activeState = SessionState.Unauthenticated,
                tokens = null
            )
            tokenStorage.clear()
            if (!revokeServerSessions || token == null) {
                tokenHolder.clear()
            }
            mutableState.value = SessionState.Unauthenticated
            mutableAccess.value = null
            scope to token
        }

        var revokeFailure: SessionError? = null
        try {
            if (revokeServerSessions && previousToken != null) {
                val revokeResult = authApi.logoutAllSessions()
                if (revokeResult is SaleorResult.Failure) {
                    revokeFailure = SessionScopeMapper.mapAuthError(
                        revokeResult.error,
                        treatMutationAsCredentials = false
                    )
                }
            }
        } finally {
            stateMutex.withLock {
                if (internal.activeState is SessionState.Unauthenticated) {
                    tokenHolder.clear()
                }
            }
            runAllSessionCleanups(cleanups, previousScope)
        }

        return revokeFailure?.let { SessionResult.Failure(it) } ?: SessionResult.Success(Unit)
    }

    override suspend fun <T> executeWithTokenRefresh(operation: suspend () -> SaleorResult<T>): SaleorResult<T> {
        currentCoroutineContext().ensureActive()
        val tokenBefore = tokenHolder.snapshot()
        val initialResult = operation()
        val unauthorized = (initialResult as? SaleorResult.Failure)?.error as? SaleorNetworkError.Unauthorized
        return if (unauthorized == null || tokenBefore == null) {
            initialResult
        } else {
            when (val refreshed = refreshAccessToken(failedAccessToken = tokenBefore)) {
                is SessionResult.Success -> {
                    currentCoroutineContext().ensureActive()
                    operation()
                }
                is SessionResult.Failure -> SessionScopeMapper.mapRefreshFailureToNetwork(refreshed.error, unauthorized)
            }
        }
    }

    private suspend fun performLockedRefresh(originAuthEpoch: Long, expectedOldToken: String): SessionResult<String> {
        currentCoroutineContext().ensureActive()
        val snapshot = stateMutex.withLock { internal }
        val activeTokens = snapshot.tokens
        val isStale = snapshot.authEpoch != originAuthEpoch ||
            snapshot.activeState !is SessionState.Authenticated ||
            activeTokens == null

        return when {
            isStale -> SessionResult.Failure(SessionError.SessionChanged)
            activeTokens.accessToken != expectedOldToken -> {
                // Другой конкурирующий вызов уже обновил токен; повторный сетевой запрос не требуется.
                SessionResult.Success(activeTokens.accessToken)
            }
            activeTokens.refreshToken == null -> SessionResult.Failure(SessionError.NoRefreshToken)
            else -> when (val refreshed = authApi.refreshToken(activeTokens.refreshToken)) {
                is SaleorResult.Success -> applyRefreshedToken(
                    originAuthEpoch = originAuthEpoch,
                    newAccessToken = refreshed.data.accessToken,
                    refreshedUser = refreshed.data.user
                )
                is SaleorResult.Failure -> handleRefreshFailure(originAuthEpoch, refreshed.error)
            }
        }
    }

    private suspend fun applyRefreshedToken(
        originAuthEpoch: Long,
        newAccessToken: String,
        refreshedUser: SaleorServerUser?
    ): SessionResult<String> {
        var cleanupScope: AccessScope? = null
        val outcome: SessionResult<String> = stateMutex.withLock {
            val currentAuth = internal.activeState as? SessionState.Authenticated
            val currentTokens = internal.tokens
            val resolvedUser = refreshedUser ?: currentAuth?.serverUser
            when {
                internal.authEpoch != originAuthEpoch || currentAuth == null || currentTokens == null ->
                    SessionResult.Failure(SessionError.SessionChanged)
                resolvedUser == null || !resolvedUser.isActive -> {
                    cleanupScope = clearAuthenticatedLocked()
                    SessionResult.Failure(SessionError.InactiveAccount)
                }
                else -> {
                    val updatedScope = SessionScopeMapper.reconcileRefreshedScope(
                        currentScope = currentAuth.scope,
                        currentGeneration = internal.generation,
                        serverUser = resolvedUser,
                        allowedStoresResolver = allowedStoresResolver
                    )
                    val updatedTokens = currentTokens.copy(
                        accessToken = newAccessToken,
                        activeStoreId = updatedScope.activeStoreId
                    )
                    val updatedState = SessionState.Authenticated(scope = updatedScope, serverUser = resolvedUser)
                    internal = internal.copy(
                        generation = updatedScope.generation,
                        activeState = updatedState,
                        tokens = updatedTokens
                    )
                    tokenStorage.write(updatedTokens)
                    tokenHolder.update(newAccessToken)
                    mutableState.value = updatedState
                    mutableAccess.value = updatedState.scope
                    SessionResult.Success(newAccessToken)
                }
            }
        }

        cleanupScope?.let { runAllSessionCleanups(cleanups, it) }
        return outcome
    }

    private suspend fun handleRefreshFailure(originAuthEpoch: Long, error: SaleorNetworkError): SessionResult<String> {
        val mapped = SessionScopeMapper.mapAuthError(error, treatMutationAsCredentials = false)
        val shouldClear = SessionScopeMapper.isPermanentTokenRejection(error)
        var cleanupScope: AccessScope? = null
        val stale = stateMutex.withLock {
            if (internal.authEpoch != originAuthEpoch) {
                true
            } else {
                if (shouldClear) {
                    cleanupScope = clearAuthenticatedLocked()
                }
                false
            }
        }
        cleanupScope?.let { runAllSessionCleanups(cleanups, it) }
        return if (stale) SessionResult.Failure(SessionError.SessionChanged) else SessionResult.Failure(mapped)
    }

    private suspend fun commitAuthenticatedSession(
        expectedAttemptId: Long,
        serverUser: SaleorServerUser,
        tokens: StoredSessionTokens,
        preferredStoreId: StoreId?
    ): SessionResult<AccessScope> {
        var previousScopeToClean: AccessScope? = null
        val result: SessionResult<AccessScope> = stateMutex.withLock {
            if (internal.latestAuthAttemptId != expectedAttemptId) {
                SessionResult.Failure(SessionError.SessionChanged)
            } else {
                previousScopeToClean = (internal.activeState as? SessionState.Authenticated)?.scope
                val nextGeneration = internal.generation.next()
                val scope = SessionScopeMapper.buildScope(
                    serverUser = serverUser,
                    preferredStoreId = preferredStoreId,
                    generation = nextGeneration,
                    allowedStoresResolver = allowedStoresResolver
                )
                val normalizedTokens = tokens.copy(activeStoreId = scope.activeStoreId)
                val newState = SessionState.Authenticated(scope = scope, serverUser = serverUser)
                internal = internal.copy(
                    authEpoch = internal.authEpoch + 1L,
                    generation = nextGeneration,
                    activeState = newState,
                    tokens = normalizedTokens
                )
                tokenStorage.write(normalizedTokens)
                tokenHolder.update(normalizedTokens.accessToken)
                mutableState.value = newState
                mutableAccess.value = newState.scope
                SessionResult.Success(scope)
            }
        }

        if (result is SessionResult.Success && previousScopeToClean != null) {
            runAllSessionCleanups(cleanups, previousScopeToClean)
        }
        return result
    }

    private suspend fun clearAuthenticatedLocked(): AccessScope? {
        val previousScope = (internal.activeState as? SessionState.Authenticated)?.scope
        internal = internal.copy(
            authEpoch = internal.authEpoch + 1L,
            generation = internal.generation.next(),
            latestAuthAttemptId = internal.latestAuthAttemptId + 1L,
            activeState = SessionState.Unauthenticated,
            tokens = null
        )
        tokenStorage.clear()
        tokenHolder.clear()
        mutableState.value = SessionState.Unauthenticated
        mutableAccess.value = null
        return previousScope
    }

    private suspend fun clearStorageIfAttemptCurrent(expectedAttemptId: Long) {
        stateMutex.withLock {
            if (internal.latestAuthAttemptId == expectedAttemptId &&
                internal.activeState is SessionState.Unauthenticated
            ) {
                tokenStorage.clear()
                tokenHolder.clear()
            }
        }
    }
}
