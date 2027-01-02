package ru.oneklass.products.feature.picking.impl.di

import org.koin.dsl.module
import ru.oneklass.products.feature.picking.api.domain.repository.PickingRepository
import ru.oneklass.products.feature.picking.impl.data.repository.PickingRepositoryImpl

val pickingDataModule = module {
    single<PickingRepository> {
        PickingRepositoryImpl(
            session = get(),
            client = get()
        )
    }
}
