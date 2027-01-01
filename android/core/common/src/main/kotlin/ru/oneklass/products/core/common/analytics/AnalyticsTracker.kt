package ru.oneklass.products.core.common.analytics

/** Статическое имя экрана в формате lowercase ASCII `snake_case` без динамических данных. */
@JvmInline
value class AnalyticsScreen(val value: String) {
    init {
        require(value.length in 1..MAX_LENGTH) {
            "AnalyticsScreen length must be in 1..$MAX_LENGTH, got ${value.length}."
        }
        require(SCREEN_NAME_PATTERN.matches(value)) {
            "AnalyticsScreen must match lowercase ASCII snake_case without digits or dynamic segments."
        }
    }

    companion object {
        /** Максимальная допустимая длина имени экрана. */
        const val MAX_LENGTH: Int = 40

        private val SCREEN_NAME_PATTERN: Regex = Regex("^[a-z]+(_[a-z]+)*$")
    }
}

/** Контракт фиксации событий открытия экранов приложения. */
fun interface AnalyticsTracker {
    /** Фиксирует открытие экрана [screen] без параметров и пользовательских данных. */
    fun opened(screen: AnalyticsScreen)
}
