package ru.oneklass.products.feature.orders.impl.presentation.customerorders

import androidx.lifecycle.Lifecycle

/**
 * Пропускает первичный [Lifecycle.Event.ON_RESUME] при первом открытии экрана, чтобы не дублировать
 * стартовую загрузку из ViewModel.init, и возвращает `true` на каждом последующем возврате на экран.
 */
internal class ResumeRefreshGate {
    var hasCompletedInitialResume: Boolean = false
        private set

    fun onLifecycleEvent(event: Lifecycle.Event): Boolean {
        if (event != Lifecycle.Event.ON_RESUME) return false
        return if (!hasCompletedInitialResume) {
            hasCompletedInitialResume = true
            false
        } else {
            true
        }
    }
}
