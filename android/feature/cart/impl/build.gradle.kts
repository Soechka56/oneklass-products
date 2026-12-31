plugins {
    alias(libs.plugins.app.android.feature.impl)
}

android {
    namespace = "ru.oneklass.products.feature.cart.impl"
}

dependencies {
    api(projects.feature.cart.api)
}
