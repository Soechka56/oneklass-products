package ru.oneklass.products.core.network.model

import java.util.Collections
import java.util.LinkedHashSet
import java.util.Objects
import ru.oneklass.products.core.model.UserId
import ru.oneklass.products.core.model.UserRole

private const val REDACTED_TOKEN_PLACEHOLDER: String = "[REDACTED]"

/** Набор токенов сессии Saleor; строковое представление скрывает секретные значения. */
data class SaleorAuthTokens(val accessToken: String, val refreshToken: String? = null, val csrfToken: String? = null) {
    init {
        require(accessToken.isNotBlank()) { "accessToken must not be blank." }
        require(refreshToken == null || refreshToken.isNotBlank()) { "refreshToken must not be blank." }
        require(csrfToken == null || csrfToken.isNotBlank()) { "csrfToken must not be blank." }
    }

    override fun toString(): String = "SaleorAuthTokens(" +
        "accessToken=$REDACTED_TOKEN_PLACEHOLDER, " +
        "hasRefreshToken=${refreshToken != null}, " +
        "hasCsrfToken=${csrfToken != null}" +
        ")"
}

/** Канал Saleor, доступный пользователю по серверной настройке прав. */
data class SaleorAccessibleChannel(val slug: String, val name: String, val currencyCode: String) {
    init {
        require(slug.isNotBlank()) { "channel slug must not be blank." }
        require(currencyCode.isNotBlank()) { "currencyCode must not be blank." }
    }
}

/**
 * Подтверждённый сервером профиль пользователя Saleor, его права и доступные каналы.
 * Поле [accessibleChannels] отражает границу по каналу Saleor (`Channel`), а не по физическому складу (`Warehouse`).
 */
class SaleorServerUser(
    val userId: UserId,
    val isStaff: Boolean,
    val isActive: Boolean,
    permissions: Set<String> = emptySet(),
    accessibleChannels: List<SaleorAccessibleChannel> = emptyList(),
    permissionGroups: Set<String> = emptySet()
) {
    /** Неизменяемый набор кодов прав пользователя, выданных сервером. */
    val permissions: Set<String> = Collections.unmodifiableSet(LinkedHashSet(permissions))

    /** Неизменяемый список каналов Saleor, доступных сотруднику согласно серверным группам прав. */
    val accessibleChannels: List<SaleorAccessibleChannel> = Collections.unmodifiableList(ArrayList(accessibleChannels))

    /** Неизменяемый набор имён групп прав, назначенных пользователю на сервере. */
    val permissionGroups: Set<String> = Collections.unmodifiableSet(LinkedHashSet(permissionGroups))

    /** Возвращает `true`, если активный сотрудник обладает серверным правом `MANAGE_ORDERS`. */
    val canManageOrders: Boolean
        get() = isStaff && isActive && hasPermission(PERMISSION_MANAGE_ORDERS)

    /** Набор slug-идентификаторов доступных каналов (не эквивалентен списку физических складов). */
    val accessibleChannelSlugs: Set<String>
        get() = accessibleChannels.mapTo(linkedSetOf()) { it.slug }

    /** Определяет роль приложения по серверным флагам: [UserRole.EMPLOYEE] только при `isStaff && isActive`. */
    fun resolvedRole(): UserRole = if (isStaff && isActive) UserRole.EMPLOYEE else UserRole.CUSTOMER

    /** Проверяет наличие серверного права [permissionCode] у активного пользователя. */
    fun hasPermission(permissionCode: String): Boolean {
        if (!isActive || permissionCode.isBlank()) return false
        return permissions.any { it.equals(permissionCode, ignoreCase = true) }
    }

    /** Проверяет, доступен ли активному сотруднику указанный канал [channelSlug] (без проверки склада). */
    fun canAccessChannel(channelSlug: String): Boolean =
        isStaff && isActive && accessibleChannels.any { it.slug == channelSlug }

    /**
     * Проверяет право активного сотрудника управлять заказами в канале [channelSlug].
     * Не гарантирует изоляцию между несколькими складами (`Warehouse`) внутри одного канала.
     */
    fun canManageOrdersInChannel(channelSlug: String): Boolean = canManageOrders && canAccessChannel(channelSlug)

    /** Возвращает копию серверного профиля с защитным копированием коллекций. */
    fun copy(
        userId: UserId = this.userId,
        isStaff: Boolean = this.isStaff,
        isActive: Boolean = this.isActive,
        permissions: Set<String> = this.permissions,
        accessibleChannels: List<SaleorAccessibleChannel> = this.accessibleChannels,
        permissionGroups: Set<String> = this.permissionGroups
    ): SaleorServerUser = SaleorServerUser(
        userId = userId,
        isStaff = isStaff,
        isActive = isActive,
        permissions = permissions,
        accessibleChannels = accessibleChannels,
        permissionGroups = permissionGroups
    )

    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is SaleorServerUser) return false
        return userId == other.userId &&
            isStaff == other.isStaff &&
            isActive == other.isActive &&
            permissions == other.permissions &&
            accessibleChannels == other.accessibleChannels &&
            permissionGroups == other.permissionGroups
    }

    override fun hashCode(): Int = Objects.hash(
        userId,
        isStaff,
        isActive,
        permissions,
        accessibleChannels,
        permissionGroups
    )

    override fun toString(): String = "SaleorServerUser(" +
        "userId=$userId, " +
        "isStaff=$isStaff, " +
        "isActive=$isActive, " +
        "permissions=$permissions, " +
        "accessibleChannels=$accessibleChannels, " +
        "permissionGroups=$permissionGroups" +
        ")"

    companion object {
        const val PERMISSION_MANAGE_ORDERS: String = "MANAGE_ORDERS"
        const val PERMISSION_MANAGE_PRODUCTS: String = "MANAGE_PRODUCTS"
        const val PERMISSION_MANAGE_SHIPPING: String = "MANAGE_SHIPPING"
    }
}

/** Результат успешного входа пользователя в Saleor. */
data class SaleorLoginResult(val tokens: SaleorAuthTokens, val user: SaleorServerUser)

/** Результат обновления токена доступа Saleor; строковое представление скрывает токен. */
data class SaleorRefreshResult(val accessToken: String, val user: SaleorServerUser? = null) {
    init {
        require(accessToken.isNotBlank()) { "accessToken must not be blank." }
    }

    override fun toString(): String = "SaleorRefreshResult(" +
        "accessToken=$REDACTED_TOKEN_PLACEHOLDER, " +
        "user=$user" +
        ")"
}

/** Результат серверной проверки токена доступа Saleor. */
data class SaleorVerifyResult(val isValid: Boolean, val user: SaleorServerUser? = null)
