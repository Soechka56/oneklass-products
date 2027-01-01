plugins {
    alias(libs.plugins.app.android.feature.api)
}

android {
    namespace = "ru.oneklass.products.feature.cart.api"
}

dependencies {
    api(libs.kotlinx.coroutines.core)
}
