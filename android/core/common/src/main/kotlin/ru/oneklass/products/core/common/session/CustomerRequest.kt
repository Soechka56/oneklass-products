package ru.oneklass.products.core.common.session

import java.util.concurrent.CancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import ru.oneklass.products.core.model.AccessScope
import ru.oneklass.products.core.model.UserRole

/**
 * Проверяет сессию в момент выполнения действия и отбрасывает запоздалый результат.
 * [origin] — снимок при выборе действия. Привязка записи к аккаунту остаётся за реализацией API.
 */
suspend fun <T> SessionReader.runForCustomer(origin: AccessScope, request: suspend () -> Result<T>): Result<T> {
    currentCoroutineContext().ensureActive()
    if (origin.role != UserRole.CUSTOMER || !isCurrent(origin)) {
        return Result.failure(SecurityException("Customer session required"))
    }

    val result = request()
    currentCoroutineContext().ensureActive()
    val error = result.exceptionOrNull()
    if (error is CancellationException) throw error
    if (!isCurrent(origin)) throw CancellationException("Customer session changed")
    return result
}
