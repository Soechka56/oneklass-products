package ru.oneklass.products.feature.picking.impl.di

import org.koin.dsl.module
import ru.oneklass.products.feature.picking.api.domain.usecase.GetPickingQueueUseCase
import ru.oneklass.products.feature.picking.api.domain.usecase.GetPickingTaskDetailsUseCase
import ru.oneklass.products.feature.picking.impl.domain.usecase.GetPickingQueueUseCaseImpl
import ru.oneklass.products.feature.picking.impl.domain.usecase.GetPickingTaskDetailsUseCaseImpl

val pickingDomainModule = module {
    factory<GetPickingQueueUseCase> {
        GetPickingQueueUseCaseImpl(
            session = get(),
            repository = get()
        )
    }
    factory<GetPickingTaskDetailsUseCase> {
        GetPickingTaskDetailsUseCaseImpl(
            session = get(),
            repository = get()
        )
    }
}
