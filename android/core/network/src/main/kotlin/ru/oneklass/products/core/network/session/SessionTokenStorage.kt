package ru.oneklass.products.core.network.session

import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/**
 * Контракт безопасного хранения токенов сессии.
 * Реализация отвечает за конфиденциальность токенов и безопасную очистку при выходе.
 */
interface SessionTokenStorage {
    /** Показывает, сохраняются ли токены между перезапусками процесса приложения. */
    val isPersistent: Boolean

    /** Читает сохранённые токены сессии либо `null`, если хранилище пусто. */
    suspend fun read(): StoredSessionTokens?

    /** Сохраняет актуальный снимок токенов сессии. */
    suspend fun write(tokens: StoredSessionTokens)

    /** Полностью удаляет сохранённые токены. */
    suspend fun clear()
}

/**
 * Временное хранилище токенов в оперативной памяти процесса.
 *
 * Ограничение: постоянное зашифрованное хранилище (Keystore + шифрованный DataStore) ещё не утверждено
 * в архитектурном аудите, поэтому сессия не восстанавливается после холодного перезапуска процесса
 * до подключения постоянной реализации [SessionTokenStorage].
 */
class InMemorySessionTokenStorage : SessionTokenStorage {
    private val mutex = Mutex()
    private var stored: StoredSessionTokens? = null

    override val isPersistent: Boolean = false

    override suspend fun read(): StoredSessionTokens? = mutex.withLock { stored }

    override suspend fun write(tokens: StoredSessionTokens) {
        mutex.withLock {
            stored = tokens
        }
    }

    override suspend fun clear() {
        mutex.withLock {
            stored = null
        }
    }
}
