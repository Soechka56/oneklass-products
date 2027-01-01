plugins {
    alias(libs.plugins.app.android.library)
    alias(libs.plugins.app.android.room)
}

android {
    namespace = "ru.oneklass.products.core.database"
}

dependencies {
    api(projects.core.model)
    implementation(projects.core.common)
    testImplementation(libs.kotlinx.serialization.json)
}
