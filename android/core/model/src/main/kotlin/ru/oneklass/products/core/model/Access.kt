package ru.oneklass.products.core.model

/** Идентификатор пользователя (покупателя или сотрудника) в системе. */
@JvmInline
value class UserId(val value: String) {
    init {
        require(value.isNotBlank()) { "UserId must not be blank" }
    }
}

/** Идентификатор магазина (точки выдачи и сборки заказов). */
@JvmInline
value class StoreId(val value: String) {
    init {
        require(value.isNotBlank()) { "StoreId must not be blank" }
    }
}

/** Монотонный счётчик поколения активной сессии для отсечения устаревших ответов. */
@JvmInline
value class SessionGeneration(val value: Long) : Comparable<SessionGeneration> {
    init {
        require(value >= 0L) { "SessionGeneration must be non-negative: $value" }
    }

    override fun compareTo(other: SessionGeneration): Int = value.compareTo(other.value)

    /** Возвращает следующее поколение сессии с защитой от переполнения [Long.MAX_VALUE]. */
    fun next(): SessionGeneration {
        check(value < Long.MAX_VALUE) { "SessionGeneration overflow" }
        return SessionGeneration(value + 1L)
    }

    companion object {
        val INITIAL = SessionGeneration(0L)
    }
}

/** Роль пользователя в приложении «1К: Продукты». */
enum class UserRole {
    CUSTOMER,
    EMPLOYEE
}

/**
 * Неизменяемый снимок области доступа текущей сессии пользователя.
 * Хранит роль, активную точку, доступные сотруднику точки и поколение сессии.
 */
data class AccessScope(
    val userId: UserId,
    val role: UserRole,
    val activeStoreId: StoreId?,
    val allowedStoreIds: Set<StoreId> = activeStoreId?.let(::setOf).orEmpty(),
    val generation: SessionGeneration
) {
    init {
        if (role == UserRole.EMPLOYEE && activeStoreId != null) {
            require(activeStoreId in allowedStoreIds) {
                "Active store ${activeStoreId.value} is not in allowed stores for employee ${userId.value}"
            }
        }
    }

    /** Проверяет, имеет ли пользователь права сотрудника на управление указанной точкой. */
    fun canManageStore(storeId: StoreId): Boolean = role == UserRole.EMPLOYEE && storeId in allowedStoreIds

    /** Проверяет, принадлежат ли пользовательские данные владельцу текущей сессии. */
    fun ownsUserData(ownerId: UserId): Boolean = userId == ownerId

    /**
     * Переключает активную точку с увеличением поколения сессии.
     * Для покупателя обновляет [allowedStoreIds] до новой точки, для сотрудника проверяет доступ.
     */
    fun switchStore(storeId: StoreId): AccessScope {
        if (storeId == activeStoreId) return this
        val updatedAllowedStoreIds = when (role) {
            UserRole.EMPLOYEE -> {
                require(storeId in allowedStoreIds) {
                    "Store ${storeId.value} is not allowed for employee ${userId.value}"
                }
                allowedStoreIds
            }
            UserRole.CUSTOMER -> setOf(storeId)
        }
        return copy(
            activeStoreId = storeId,
            allowedStoreIds = updatedAllowedStoreIds,
            generation = generation.next()
        )
    }

    /** Создаёт снимок доступа для другого аккаунта или повторного входа с новым поколением сессии. */
    fun switchAccount(
        userId: UserId,
        role: UserRole,
        activeStoreId: StoreId?,
        allowedStoreIds: Set<StoreId> = activeStoreId?.let(::setOf).orEmpty()
    ): AccessScope = AccessScope(
        userId = userId,
        role = role,
        activeStoreId = activeStoreId,
        allowedStoreIds = allowedStoreIds,
        generation = generation.next()
    )

    /** Возвращает `true`, если результат операции из [origin] актуален для текущего снимка доступа. */
    fun acceptsResultFrom(origin: AccessScope): Boolean = generation == origin.generation &&
        userId == origin.userId &&
        role == origin.role &&
        activeStoreId == origin.activeStoreId

    /** Возвращает `true`, если снимок устарел относительно [current] (включая выход из аккаунта `null`). */
    fun isStaleFor(current: AccessScope?): Boolean = current == null || !current.acceptsResultFrom(this)
}
