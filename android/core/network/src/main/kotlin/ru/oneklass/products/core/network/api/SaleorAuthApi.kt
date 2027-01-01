package ru.oneklass.products.core.network.api

import ru.oneklass.products.core.network.client.SaleorGraphQlClient
import ru.oneklass.products.core.network.exception.SaleorResult
import ru.oneklass.products.core.network.model.SaleorLoginResult
import ru.oneklass.products.core.network.model.SaleorRefreshResult
import ru.oneklass.products.core.network.model.SaleorServerUser
import ru.oneklass.products.core.network.model.SaleorVerifyResult

/** Контракт подтверждённых операций аутентификации и управления сессией Saleor. */
interface SaleorAuthApi {
    /** Выполняет вход по email и паролю через мутацию `tokenCreate` без отправки токена. */
    suspend fun login(email: String, password: String): SaleorResult<SaleorLoginResult>

    /** Загружает серверный профиль, права и доступные каналы текущей сессии (`me`). */
    suspend fun currentUser(): SaleorResult<SaleorServerUser>

    /** Проверяет действительность токена доступа через мутацию `tokenVerify`. */
    suspend fun verifyToken(token: String): SaleorResult<SaleorVerifyResult>

    /** Обновляет токен доступа по `refreshToken` через мутацию `tokenRefresh`. */
    suspend fun refreshToken(refreshToken: String): SaleorResult<SaleorRefreshResult>

    /** Отзывает все активные access- и refresh-токены текущей сессии (`tokensDeactivateAll`). */
    suspend fun logoutAllSessions(): SaleorResult<Unit>
}

/** Создаёт реализацию [SaleorAuthApi] поверх существующего GraphQL-клиента [client]. */
fun createSaleorAuthApi(client: SaleorGraphQlClient): SaleorAuthApi = SaleorAuthApiImpl(client)
