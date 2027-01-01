package ru.oneklass.products.core.network.client

import kotlinx.serialization.DeserializationStrategy
import kotlinx.serialization.json.JsonObject
import ru.oneklass.products.core.network.exception.SaleorMutationError

/** Описание GraphQL-операции Saleor: текст запроса, переменные, политика авторизации и разбор ответа. */
class SaleorOperation<T>(
    val operationName: String,
    val query: String,
    val variables: JsonObject = JsonObject(emptyMap()),
    val isMutation: Boolean = false,
    val requiresAuth: Boolean = false,
    val partialDataPolicy: PartialDataPolicy = PartialDataPolicy.REJECT,
    val dataDeserializer: DeserializationStrategy<T>,
    val extractMutationErrors: (T) -> List<SaleorMutationError> = { emptyList() }
) {
    init {
        require(operationName.isNotBlank()) { "operationName must not be blank." }
        require(query.isNotBlank()) { "query must not be blank." }
        require(!isMutation || partialDataPolicy == PartialDataPolicy.REJECT) {
            "Mutations must reject partial data and cannot ignore GraphQL errors."
        }
    }

    override fun toString(): String = "SaleorOperation(" +
        "operationName=$operationName, " +
        "isMutation=$isMutation, " +
        "requiresAuth=$requiresAuth, " +
        "partialDataPolicy=$partialDataPolicy" +
        ")"
}
