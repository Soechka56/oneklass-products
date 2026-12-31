plugins {
    alias(libs.plugins.app.android.feature.impl)
}

android {
    namespace = "ru.oneklass.products.feature.catalog.impl"
}

dependencies {
    api(projects.feature.catalog.api)
}
