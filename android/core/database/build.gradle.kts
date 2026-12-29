plugins {
    alias(libs.plugins.app.android.library)
    alias(libs.plugins.app.android.room)
}

android {
    namespace = "ru.oneklass.products.core.database"
}

dependencies {
    implementation(projects.core.model)
    implementation(projects.core.common)
}
