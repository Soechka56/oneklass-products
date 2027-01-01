plugins {
    alias(libs.plugins.app.android.feature.impl)
    alias(libs.plugins.kotlin.serialization)
}

android {
    namespace = "ru.oneklass.products.feature.catalog.impl"
}

dependencies {
    api(projects.feature.catalog.api)
    implementation(projects.core.network)
    implementation(projects.core.database)
}
