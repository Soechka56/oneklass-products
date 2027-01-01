package ru.oneklass.products.core.network.session

import ru.oneklass.products.core.model.AccessScope
import ru.oneklass.products.core.model.StoreId
import ru.oneklass.products.core.network.exception.SaleorMutationError
import ru.oneklass.products.core.network.exception.SaleorNetworkError
import ru.oneklass.products.core.network.model.SaleorServerUser

private const val REDACTED_SECRET: String = "[REDACTED]"

/** Единое наблюдаемое состояние сессии без раскрытия токенов доступа. */
sealed interface SessionState {
    /** Пользователь не авторизован (гость или выполнен выход). */
    data object Unauthenticated : SessionState

    /** Подтверждённая сервером активная сессия с вычисленной областью доступа [scope] и профилем [serverUser]. */
    data class Authenticated(val scope: AccessScope, val serverUser: SaleorServerUser) : SessionState
}

/** Классифицированная ошибка операций управления сессией. */
sealed interface SessionError {
    /** Сервер отклонил учётные данные или форму входа бизнес-ошибками мутации. */
    data class InvalidCredentials(val mutationErrors: List<SaleorMutationError>) : SessionError

    /** Учётная запись неактивна (`isActive == false`) и не допускается к работе. */
    data object InactiveAccount : SessionError

    /** Токен отсутствует, истёк или отозван сервером. */
    data class Unauthorized(val code: String? = null) : SessionError

    /** Операция запрещена серверными правами. */
    data class Forbidden(val code: String? = null) : SessionError

    /** Выбранная точка недоступна сотруднику согласно подтверждённым серверным правам. */
    data class StoreNotAllowed(val storeId: StoreId) : SessionError

    /** Операция требует активной авторизованной сессии. */
    data object NoActiveSession : SessionError

    /** В текущей сессии отсутствует refresh-токен для обновления доступа. */
    data object NoRefreshToken : SessionError

    /** Ответ отброшен, так как во время сетевого запроса сессия была сброшена или переключена. */
    data object SessionChanged : SessionError

    /** Сетевая, транспортная или протокольная ошибка уровня Saleor GraphQL. */
    data class Network(val cause: SaleorNetworkError) : SessionError
}

/** Результат операции [SessionStore] без выброса бизнес- и сетевых исключений. */
sealed interface SessionResult<out T> {
    data class Success<out T>(val value: T) : SessionResult<T>

    data class Failure(val error: SessionError) : SessionResult<Nothing>

    fun getOrNull(): T? = (this as? Success)?.value

    fun errorOrNull(): SessionError? = (this as? Failure)?.error
}

/**
 * Приватная запись токенов сессии и последней активной точки.
 * Строковое представление никогда не содержит секретных значений.
 */
data class StoredSessionTokens(
    val accessToken: String,
    val refreshToken: String? = null,
    val csrfToken: String? = null,
    val activeStoreId: StoreId? = null
) {
    init {
        require(accessToken.isNotBlank()) { "accessToken must not be blank." }
        require(refreshToken == null || refreshToken.isNotBlank()) { "refreshToken must not be blank." }
        require(csrfToken == null || csrfToken.isNotBlank()) { "csrfToken must not be blank." }
    }

    override fun toString(): String = "StoredSessionTokens(" +
        "accessToken=$REDACTED_SECRET, " +
        "hasRefreshToken=${refreshToken != null}, " +
        "hasCsrfToken=${csrfToken != null}, " +
        "activeStoreId=$activeStoreId" +
        ")"
}

/** Определяет разрешённые сотруднику точки строго на основании подтверждённых серверных данных. */
fun interface EmployeeAllowedStoresResolver {
    fun resolve(serverUser: SaleorServerUser): Set<StoreId>
}

/**
 * Базовое сопоставление доступных точек сотрудника из подтверждённых серверных каналов `accessibleChannels`.
 * Не добавляет и не подделывает права доступа вне ответа сервера.
 */
object DefaultEmployeeAllowedStoresResolver : EmployeeAllowedStoresResolver {
    override fun resolve(serverUser: SaleorServerUser): Set<StoreId> = if (serverUser.isStaff && serverUser.isActive) {
        serverUser.accessibleChannels.mapTo(linkedSetOf()) { StoreId(it.slug) }
    } else {
        emptySet()
    }
}
