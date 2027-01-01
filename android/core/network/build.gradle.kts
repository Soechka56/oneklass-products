plugins {
    alias(libs.plugins.app.android.library)
    alias(libs.plugins.app.ktor)
    alias(libs.plugins.app.koin)
}

android {
    namespace = "ru.oneklass.products.core.network"
}

dependencies {
    api(libs.kotlinx.serialization.json)
    api(projects.core.model)
    implementation(projects.core.common)
}
