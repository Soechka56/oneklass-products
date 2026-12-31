plugins {
    alias(libs.plugins.app.android.feature.impl)
}

android {
    namespace = "ru.oneklass.products.feature.stock.impl"
}

dependencies {
    api(projects.feature.stock.api)
}
