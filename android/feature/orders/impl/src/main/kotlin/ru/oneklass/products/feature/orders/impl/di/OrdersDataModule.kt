package ru.oneklass.products.feature.orders.impl.di

import org.koin.dsl.binds
import org.koin.dsl.module
import ru.oneklass.products.feature.orders.api.domain.repository.OrderReader
import ru.oneklass.products.feature.orders.api.domain.repository.OrderRepository
import ru.oneklass.products.feature.orders.impl.data.repository.OrderRepositoryImpl

/**
 * Регистрирует чтение реальных заказов покупателя из Saleor GraphQL
 * с привязкой к [OrderRepository] и существующему [OrderReader].
 */
val ordersDataModule = module {
    single {
        OrderRepositoryImpl(
            session = get(),
            client = get()
        )
    } binds arrayOf(OrderRepository::class, OrderReader::class)
}
