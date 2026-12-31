plugins {
    alias(libs.plugins.app.android.feature.impl)
}

android {
    namespace = "ru.oneklass.products.feature.orders.impl"
}

dependencies {
    api(projects.feature.orders.api)
}
