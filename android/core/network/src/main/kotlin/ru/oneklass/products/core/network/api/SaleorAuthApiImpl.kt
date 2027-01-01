package ru.oneklass.products.core.network.api

import java.util.Locale
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import ru.oneklass.products.core.network.client.PartialDataPolicy
import ru.oneklass.products.core.network.client.SaleorGraphQlClient
import ru.oneklass.products.core.network.client.SaleorOperation
import ru.oneklass.products.core.network.dto.AuthCurrentUserResponseDto
import ru.oneklass.products.core.network.dto.AuthMutationErrorDto
import ru.oneklass.products.core.network.dto.AuthServerUserDto
import ru.oneklass.products.core.network.dto.AuthTokenCreatePayloadDto
import ru.oneklass.products.core.network.dto.AuthTokenCreateResponseDto
import ru.oneklass.products.core.network.dto.AuthTokenRefreshPayloadDto
import ru.oneklass.products.core.network.dto.AuthTokenRefreshResponseDto
import ru.oneklass.products.core.network.dto.AuthTokenVerifyPayloadDto
import ru.oneklass.products.core.network.dto.AuthTokenVerifyResponseDto
import ru.oneklass.products.core.network.dto.AuthTokensDeactivateAllResponseDto
import ru.oneklass.products.core.network.dto.toDomainOrNull
import ru.oneklass.products.core.network.dto.toMutationError
import ru.oneklass.products.core.network.exception.SaleorMutationError
import ru.oneklass.products.core.network.exception.SaleorNetworkError
import ru.oneklass.products.core.network.exception.SaleorResult
import ru.oneklass.products.core.network.model.SaleorAuthTokens
import ru.oneklass.products.core.network.model.SaleorLoginResult
import ru.oneklass.products.core.network.model.SaleorRefreshResult
import ru.oneklass.products.core.network.model.SaleorServerUser
import ru.oneklass.products.core.network.model.SaleorVerifyResult

internal class SaleorAuthApiImpl(private val client: SaleorGraphQlClient) : SaleorAuthApi {

    override suspend fun login(email: String, password: String): SaleorResult<SaleorLoginResult> {
        currentCoroutineContext().ensureActive()

        val normalizedEmail = email.trim()
        val validationErrors = validateCredentials(normalizedEmail, password)
        if (validationErrors.isNotEmpty()) {
            return SaleorResult.Failure(SaleorNetworkError.MutationErrors(validationErrors))
        }

        val operation = SaleorOperation(
            operationName = OP_TOKEN_CREATE,
            query = MUTATION_TOKEN_CREATE,
            variables = buildJsonObject {
                put("email", normalizedEmail)
                put("password", password)
            },
            isMutation = true,
            requiresAuth = false,
            partialDataPolicy = PartialDataPolicy.REJECT,
            dataDeserializer = AuthTokenCreateResponseDto.serializer(),
            extractMutationErrors = { dto ->
                dto.tokenCreate?.errors.orEmpty().map(AuthMutationErrorDto::toMutationError)
            }
        )

        return when (val result = client.execute(operation)) {
            is SaleorResult.Failure -> result
            is SaleorResult.Success -> mapLoginSuccess(result.data.tokenCreate)
        }
    }

    override suspend fun currentUser(): SaleorResult<SaleorServerUser> {
        currentCoroutineContext().ensureActive()

        val operation = SaleorOperation(
            operationName = OP_CURRENT_USER,
            query = QUERY_CURRENT_USER,
            isMutation = false,
            requiresAuth = true,
            partialDataPolicy = PartialDataPolicy.REJECT,
            dataDeserializer = AuthCurrentUserResponseDto.serializer()
        )

        return when (val result = client.execute(operation)) {
            is SaleorResult.Failure -> result
            is SaleorResult.Success -> mapCurrentUserSuccess(result.data.me)
        }
    }

    override suspend fun verifyToken(token: String): SaleorResult<SaleorVerifyResult> {
        currentCoroutineContext().ensureActive()

        val normalizedToken = token.trim()
        if (normalizedToken.isEmpty()) {
            return SaleorResult.Failure(SaleorNetworkError.Unauthorized(code = CODE_JWT_MISSING_TOKEN))
        }

        val operation = SaleorOperation(
            operationName = OP_TOKEN_VERIFY,
            query = MUTATION_TOKEN_VERIFY,
            variables = buildJsonObject { put("token", normalizedToken) },
            isMutation = true,
            requiresAuth = false,
            partialDataPolicy = PartialDataPolicy.REJECT,
            dataDeserializer = AuthTokenVerifyResponseDto.serializer(),
            extractMutationErrors = { dto ->
                dto.tokenVerify?.errors.orEmpty().map(AuthMutationErrorDto::toMutationError)
            }
        )

        return when (val result = client.execute(operation)) {
            is SaleorResult.Failure -> mapJwtMutationFailure(result)
            is SaleorResult.Success -> mapVerifySuccess(result.data.tokenVerify)
        }
    }

    override suspend fun refreshToken(refreshToken: String): SaleorResult<SaleorRefreshResult> {
        currentCoroutineContext().ensureActive()

        val normalizedRefreshToken = refreshToken.trim()
        if (normalizedRefreshToken.isEmpty()) {
            return SaleorResult.Failure(SaleorNetworkError.Unauthorized(code = CODE_JWT_MISSING_TOKEN))
        }

        val operation = SaleorOperation(
            operationName = OP_TOKEN_REFRESH,
            query = MUTATION_TOKEN_REFRESH,
            variables = buildJsonObject { put("refreshToken", normalizedRefreshToken) },
            isMutation = true,
            requiresAuth = false,
            partialDataPolicy = PartialDataPolicy.REJECT,
            dataDeserializer = AuthTokenRefreshResponseDto.serializer(),
            extractMutationErrors = { dto ->
                dto.tokenRefresh?.errors.orEmpty().map(AuthMutationErrorDto::toMutationError)
            }
        )

        return when (val result = client.execute(operation)) {
            is SaleorResult.Failure -> mapJwtMutationFailure(result)
            is SaleorResult.Success -> mapRefreshSuccess(result.data.tokenRefresh)
        }
    }

    override suspend fun logoutAllSessions(): SaleorResult<Unit> {
        currentCoroutineContext().ensureActive()

        val operation = SaleorOperation(
            operationName = OP_TOKENS_DEACTIVATE_ALL,
            query = MUTATION_TOKENS_DEACTIVATE_ALL,
            isMutation = true,
            requiresAuth = true,
            partialDataPolicy = PartialDataPolicy.REJECT,
            dataDeserializer = AuthTokensDeactivateAllResponseDto.serializer(),
            extractMutationErrors = { dto ->
                dto.tokensDeactivateAll?.errors.orEmpty().map(AuthMutationErrorDto::toMutationError)
            }
        )

        return when (val result = client.execute(operation)) {
            is SaleorResult.Failure -> mapJwtMutationFailure(result)
            is SaleorResult.Success -> {
                if (result.data.tokensDeactivateAll == null) {
                    SaleorResult.Failure(SaleorNetworkError.InvalidJson)
                } else {
                    SaleorResult.Success(Unit)
                }
            }
        }
    }

    private fun validateCredentials(normalizedEmail: String, password: String): List<SaleorMutationError> = buildList {
        if (normalizedEmail.isEmpty()) {
            add(
                SaleorMutationError(
                    field = "email",
                    code = CODE_REQUIRED,
                    safeMessage = "Email must not be blank"
                )
            )
        }
        if (password.isBlank()) {
            add(
                SaleorMutationError(
                    field = "password",
                    code = CODE_REQUIRED,
                    safeMessage = "Password must not be blank"
                )
            )
        }
    }

    private fun mapLoginSuccess(payload: AuthTokenCreatePayloadDto?): SaleorResult<SaleorLoginResult> {
        val accessToken = payload?.token?.trim()?.takeIf { it.isNotEmpty() }
        val user = payload?.user?.toDomainOrNull()
        return if (accessToken == null || user == null) {
            SaleorResult.Failure(SaleorNetworkError.InvalidJson)
        } else {
            val tokens = SaleorAuthTokens(
                accessToken = accessToken,
                refreshToken = payload.refreshToken?.trim()?.takeIf { it.isNotEmpty() },
                csrfToken = payload.csrfToken?.trim()?.takeIf { it.isNotEmpty() }
            )
            SaleorResult.Success(SaleorLoginResult(tokens = tokens, user = user))
        }
    }

    private fun mapCurrentUserSuccess(me: AuthServerUserDto?): SaleorResult<SaleorServerUser> = when {
        me == null -> SaleorResult.Failure(SaleorNetworkError.Unauthorized())
        else -> {
            val user = me.toDomainOrNull()
            if (user == null) {
                SaleorResult.Failure(SaleorNetworkError.InvalidJson)
            } else {
                SaleorResult.Success(user)
            }
        }
    }

    private fun mapVerifySuccess(payload: AuthTokenVerifyPayloadDto?): SaleorResult<SaleorVerifyResult> {
        val mappedUser = payload?.user?.toDomainOrNull()
        val hasInvalidUser = payload?.user != null && mappedUser == null
        return when {
            payload == null || hasInvalidUser -> SaleorResult.Failure(SaleorNetworkError.InvalidJson)
            else -> SaleorResult.Success(SaleorVerifyResult(isValid = payload.isValid, user = mappedUser))
        }
    }

    private fun mapRefreshSuccess(payload: AuthTokenRefreshPayloadDto?): SaleorResult<SaleorRefreshResult> {
        val accessToken = payload?.token?.trim()?.takeIf { it.isNotEmpty() }
        val mappedUser = payload?.user?.toDomainOrNull()
        val hasInvalidUser = payload?.user != null && mappedUser == null
        return when {
            accessToken == null || hasInvalidUser -> SaleorResult.Failure(SaleorNetworkError.InvalidJson)
            else -> SaleorResult.Success(SaleorRefreshResult(accessToken = accessToken, user = mappedUser))
        }
    }

    // Коды JWT в мутациях проверки, обновления и отзыва приводим к Unauthorized для единой обработки.
    private fun mapJwtMutationFailure(failure: SaleorResult.Failure): SaleorResult.Failure {
        val mutationErrors = (failure.error as? SaleorNetworkError.MutationErrors)?.errors
        val jwtError = mutationErrors?.firstOrNull { error ->
            error.code?.uppercase(Locale.ROOT) in JWT_MUTATION_ERROR_CODES
        }
        return if (jwtError != null) {
            SaleorResult.Failure(SaleorNetworkError.Unauthorized(code = jwtError.code))
        } else {
            failure
        }
    }

    private companion object {
        const val OP_TOKEN_CREATE: String = "SaleorTokenCreate"
        const val OP_CURRENT_USER: String = "SaleorCurrentUser"
        const val OP_TOKEN_VERIFY: String = "SaleorTokenVerify"
        const val OP_TOKEN_REFRESH: String = "SaleorTokenRefresh"
        const val OP_TOKENS_DEACTIVATE_ALL: String = "SaleorTokensDeactivateAll"

        const val CODE_REQUIRED: String = "REQUIRED"
        const val CODE_JWT_MISSING_TOKEN: String = "JWT_MISSING_TOKEN"

        val JWT_MUTATION_ERROR_CODES: Set<String> = setOf(
            "JWT_INVALID_TOKEN",
            "JWT_SIGNATURE_EXPIRED",
            "JWT_DECODE_ERROR",
            "JWT_MISSING_TOKEN",
            "JWT_INVALID_CSRF_TOKEN"
        )

        const val USER_SELECTION: String = """
            id
            isStaff
            isActive
            userPermissions {
                code
                name
            }
            accessibleChannels {
                slug
                name
                currencyCode
            }
            permissionGroups {
                name
            }
        """

        val MUTATION_TOKEN_CREATE: String = """
            mutation SaleorTokenCreate(${'$'}email: String!, ${'$'}password: String!) {
                tokenCreate(email: ${'$'}email, password: ${'$'}password) {
                    token
                    refreshToken
                    csrfToken
                    errors {
                        field
                        code
                        message
                    }
                    user {
                        $USER_SELECTION
                    }
                }
            }
        """.trimIndent()

        val QUERY_CURRENT_USER: String = """
            query SaleorCurrentUser {
                me {
                    $USER_SELECTION
                }
            }
        """.trimIndent()

        val MUTATION_TOKEN_VERIFY: String = """
            mutation SaleorTokenVerify(${'$'}token: String!) {
                tokenVerify(token: ${'$'}token) {
                    isValid
                    user {
                        $USER_SELECTION
                    }
                    errors {
                        field
                        code
                        message
                    }
                }
            }
        """.trimIndent()

        val MUTATION_TOKEN_REFRESH: String = """
            mutation SaleorTokenRefresh(${'$'}refreshToken: String!) {
                tokenRefresh(refreshToken: ${'$'}refreshToken) {
                    token
                    user {
                        $USER_SELECTION
                    }
                    errors {
                        field
                        code
                        message
                    }
                }
            }
        """.trimIndent()

        val MUTATION_TOKENS_DEACTIVATE_ALL: String = """
            mutation SaleorTokensDeactivateAll {
                tokensDeactivateAll {
                    errors {
                        field
                        code
                        message
                    }
                }
            }
        """.trimIndent()
    }
}
