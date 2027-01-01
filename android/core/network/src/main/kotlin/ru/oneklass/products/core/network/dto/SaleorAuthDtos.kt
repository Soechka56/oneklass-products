package ru.oneklass.products.core.network.dto

import kotlinx.serialization.Serializable
import ru.oneklass.products.core.model.UserId
import ru.oneklass.products.core.network.exception.SaleorMutationError
import ru.oneklass.products.core.network.model.SaleorAccessibleChannel
import ru.oneklass.products.core.network.model.SaleorServerUser

@Serializable
internal data class AuthMutationErrorDto(
    val field: String? = null,
    val code: String? = null,
    val message: String? = null
)

@Serializable
internal data class AuthUserPermissionDto(val code: String, val name: String? = null)

@Serializable
internal data class AuthAccessibleChannelDto(val slug: String, val name: String = "", val currencyCode: String)

@Serializable
internal data class AuthPermissionGroupDto(val name: String)

@Serializable
internal data class AuthServerUserDto(
    val id: String,
    val isStaff: Boolean,
    val isActive: Boolean,
    val userPermissions: List<AuthUserPermissionDto>? = null,
    val accessibleChannels: List<AuthAccessibleChannelDto>? = null,
    val permissionGroups: List<AuthPermissionGroupDto>? = null
)

@Serializable
internal data class AuthTokenCreatePayloadDto(
    val token: String? = null,
    val refreshToken: String? = null,
    val csrfToken: String? = null,
    val errors: List<AuthMutationErrorDto> = emptyList(),
    val user: AuthServerUserDto? = null
)

@Serializable
internal data class AuthTokenCreateResponseDto(val tokenCreate: AuthTokenCreatePayloadDto? = null)

@Serializable
internal data class AuthCurrentUserResponseDto(val me: AuthServerUserDto? = null)

@Serializable
internal data class AuthTokenVerifyPayloadDto(
    val isValid: Boolean,
    val user: AuthServerUserDto? = null,
    val errors: List<AuthMutationErrorDto> = emptyList()
)

@Serializable
internal data class AuthTokenVerifyResponseDto(val tokenVerify: AuthTokenVerifyPayloadDto? = null)

@Serializable
internal data class AuthTokenRefreshPayloadDto(
    val token: String? = null,
    val user: AuthServerUserDto? = null,
    val errors: List<AuthMutationErrorDto> = emptyList()
)

@Serializable
internal data class AuthTokenRefreshResponseDto(val tokenRefresh: AuthTokenRefreshPayloadDto? = null)

@Serializable
internal data class AuthTokensDeactivateAllPayloadDto(val errors: List<AuthMutationErrorDto> = emptyList())

@Serializable
internal data class AuthTokensDeactivateAllResponseDto(
    val tokensDeactivateAll: AuthTokensDeactivateAllPayloadDto? = null
)

internal fun AuthMutationErrorDto.toMutationError(): SaleorMutationError = SaleorMutationError(
    field = field?.trim()?.takeIf { it.isNotEmpty() },
    code = code?.trim()?.takeIf { it.isNotEmpty() },
    safeMessage = message.orEmpty()
)

internal fun AuthServerUserDto.toDomainOrNull(): SaleorServerUser? {
    val normalizedId = id.trim()
    val mappedChannels = accessibleChannels.orEmpty().map { channel -> channel.toDomainOrNull() }
    val hasInvalidChannel = mappedChannels.any { it == null }
    return if (normalizedId.isEmpty() || hasInvalidChannel) {
        null
    } else {
        val normalizedPermissions = userPermissions.orEmpty()
            .mapNotNull { permission -> permission.code.trim().takeIf { it.isNotEmpty() } }
            .toSet()
        val normalizedGroups = permissionGroups.orEmpty()
            .mapNotNull { group -> group.name.trim().takeIf { it.isNotEmpty() } }
            .toSet()
        SaleorServerUser(
            userId = UserId(normalizedId),
            isStaff = isStaff,
            isActive = isActive,
            permissions = normalizedPermissions,
            accessibleChannels = mappedChannels.filterNotNull(),
            permissionGroups = normalizedGroups
        )
    }
}

private fun AuthAccessibleChannelDto.toDomainOrNull(): SaleorAccessibleChannel? {
    val normalizedSlug = slug.trim()
    val normalizedCurrency = currencyCode.trim()
    return if (normalizedSlug.isEmpty() || normalizedCurrency.isEmpty()) {
        null
    } else {
        SaleorAccessibleChannel(
            slug = normalizedSlug,
            name = name.trim(),
            currencyCode = normalizedCurrency
        )
    }
}
