package ru.oneklass.products.feature.picking.impl.di

import org.koin.dsl.module
import ru.oneklass.products.feature.picking.api.domain.usecase.ApprovePickingFulfillmentUseCase
import ru.oneklass.products.feature.picking.api.domain.usecase.CancelPickingFulfillmentUseCase
import ru.oneklass.products.feature.picking.api.domain.usecase.FulfillPickingOrderUseCase
import ru.oneklass.products.feature.picking.api.domain.usecase.GetPickingQueueUseCase
import ru.oneklass.products.feature.picking.api.domain.usecase.GetPickingTaskDetailsUseCase
import ru.oneklass.products.feature.picking.api.domain.usecase.UpdatePickingTrackingUseCase
import ru.oneklass.products.feature.picking.impl.domain.usecase.ApprovePickingFulfillmentUseCaseImpl
import ru.oneklass.products.feature.picking.impl.domain.usecase.CancelPickingFulfillmentUseCaseImpl
import ru.oneklass.products.feature.picking.impl.domain.usecase.FulfillPickingOrderUseCaseImpl
import ru.oneklass.products.feature.picking.impl.domain.usecase.GetPickingQueueUseCaseImpl
import ru.oneklass.products.feature.picking.impl.domain.usecase.GetPickingTaskDetailsUseCaseImpl
import ru.oneklass.products.feature.picking.impl.domain.usecase.UpdatePickingTrackingUseCaseImpl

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
    factory<FulfillPickingOrderUseCase> {
        FulfillPickingOrderUseCaseImpl(
            session = get(),
            repository = get()
        )
    }
    factory<ApprovePickingFulfillmentUseCase> {
        ApprovePickingFulfillmentUseCaseImpl(
            session = get(),
            repository = get()
        )
    }
    factory<CancelPickingFulfillmentUseCase> {
        CancelPickingFulfillmentUseCaseImpl(
            session = get(),
            repository = get()
        )
    }
    factory<UpdatePickingTrackingUseCase> {
        UpdatePickingTrackingUseCaseImpl(
            session = get(),
            repository = get()
        )
    }
}
