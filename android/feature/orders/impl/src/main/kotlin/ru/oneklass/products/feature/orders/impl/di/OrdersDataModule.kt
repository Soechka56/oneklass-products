package ru.oneklass.products.feature.orders.impl.di

import org.koin.core.qualifier.named
import org.koin.dsl.binds
import org.koin.dsl.module
import ru.oneklass.products.core.common.session.SessionCleanup
import ru.oneklass.products.feature.orders.api.domain.repository.OrderReader
import ru.oneklass.products.feature.orders.api.domain.repository.OrderRepository
import ru.oneklass.products.feature.orders.impl.data.repository.OrderRepositoryImpl

private const val ORDERS_SESSION_CLEANUP_QUALIFIER: String = "orders_session_cleanup"

/**
 * Регистрирует чтение реальных заказов покупателя из Saleor GraphQL
 * с привязкой к [OrderRepository], [OrderReader] и очисткой кэша при сбросе сессии.
 */
val ordersDataModule = module {
    single {
        OrderRepositoryImpl(
            session = get(),
            client = get()
        )
    } binds arrayOf(OrderRepository::class, OrderReader::class)
    single<SessionCleanup>(named(ORDERS_SESSION_CLEANUP_QUALIFIER)) {
        // Репозиторий зависит от SessionReader; получаем его лениво при очистке, избегая цикла DI.
        SessionCleanup {
            get<OrderRepository>().clearCache()
        }
    }
}
