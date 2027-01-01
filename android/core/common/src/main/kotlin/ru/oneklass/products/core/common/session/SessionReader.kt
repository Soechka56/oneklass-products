package ru.oneklass.products.core.common.session

import kotlinx.coroutines.flow.StateFlow
import ru.oneklass.products.core.model.AccessScope

/** Открывает только область доступа. Учётные данные остаются внутри реализации хранилища сессии. */
interface SessionReader {
    /** После выхода содержит null. При повторном входе меняется поколение сессии. */
    val access: StateFlow<AccessScope?>

    /** Проверяет актуальность ответа, отправленного в области [origin]. */
    fun isCurrent(origin: AccessScope): Boolean = !origin.isStaleFor(access.value)
}
