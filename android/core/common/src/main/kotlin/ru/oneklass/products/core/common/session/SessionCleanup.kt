package ru.oneklass.products.core.common.session

import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import ru.oneklass.products.core.model.AccessScope

/**
 * Контракт очистки приватного локального состояния и кэшей при выходе из сессии или смене аккаунта.
 * Реализации регистрируются в DI без создания зависимостей от сетевого слоя на фичи или БД.
 */
fun interface SessionCleanup {
    /** Вызывается после сброса сессии; [previousScope] содержит предыдущую область доступа, если она была. */
    suspend fun onSessionCleared(previousScope: AccessScope?)
}

/** Выполняет зарегистрированные обработчики очистки последовательно с проверкой отмены корутины. */
suspend fun runAllSessionCleanups(cleaners: List<SessionCleanup>, previousScope: AccessScope?) {
    for (cleaner in cleaners) {
        currentCoroutineContext().ensureActive()
        cleaner.onSessionCleared(previousScope)
    }
}
