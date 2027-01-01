package ru.oneklass.products.core.network.session

import kotlinx.coroutines.flow.StateFlow
import ru.oneklass.products.core.common.session.SessionReader
import ru.oneklass.products.core.model.AccessScope
import ru.oneklass.products.core.model.StoreId
import ru.oneklass.products.core.network.exception.SaleorResult

/**
 * Единый владелец состояния авторизации и жизненного цикла сессии приложения.
 * Расширяет [SessionReader], скрывая учётные данные и токены от UI-слоя.
 */
interface SessionStore : SessionReader {
    /** Наблюдаемое состояние сессии: гость либо подтверждённый пользователь с областью доступа. */
    val state: StateFlow<SessionState>

    /** Показывает, подключено ли постоянное безопасное хранилище токенов между перезапусками. */
    val isPersistentStorageEnabled: Boolean

    /** Выполняет вход через Saleor API, подтверждает роль и обновляет поколение сессии. */
    suspend fun login(email: String, password: String, preferredStoreId: StoreId? = null): SessionResult<AccessScope>

    /**
     * Восстанавливает сессию из безопасного хранилища токенов с серверной проверкой (`tokenVerify`)
     * и обновлением по `refreshToken` при истечении access-токена.
     */
    suspend fun restoreSession(): SessionResult<AccessScope?>

    /**
     * Обновляет access-токен через [kotlinx.coroutines.sync.Mutex] с повторной проверкой актуальности.
     * Конкурирующие вызовы для одного устаревшего токена разделяют результат одного сетевого запроса.
     */
    suspend fun refreshAccessToken(failedAccessToken: String? = null): SessionResult<String>

    /**
     * Переключает активную точку с проверкой серверных прав сотрудника
     * и увеличением [ru.oneklass.products.core.model.SessionGeneration].
     */
    suspend fun switchStore(storeId: StoreId): SessionResult<AccessScope>

    /**
     * Очищает локальную сессию, приватные токены и зарегистрированные кэши.
     * [revokeServerSessions] по умолчанию выключен, чтобы не отзывать все серверные сессии без запроса.
     */
    suspend fun logout(revokeServerSessions: Boolean = false): SessionResult<Unit>

    /**
     * Выполняет авторизованную операцию с однократным автоматическим обновлением токена
     * при получении [ru.oneklass.products.core.network.exception.SaleorNetworkError.Unauthorized].
     */
    suspend fun <T> executeWithTokenRefresh(operation: suspend () -> SaleorResult<T>): SaleorResult<T>
}
