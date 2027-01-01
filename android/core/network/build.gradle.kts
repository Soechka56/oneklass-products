plugins {
    alias(libs.plugins.app.android.library)
    alias(libs.plugins.app.ktor)
}

android {
    namespace = "ru.oneklass.products.core.network"
}

dependencies {
    api(libs.kotlinx.serialization.json)
    implementation(projects.core.model)
    implementation(projects.core.common)
}
