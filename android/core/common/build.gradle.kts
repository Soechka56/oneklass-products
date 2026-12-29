plugins {
    alias(libs.plugins.app.android.library)
}

android {
    namespace = "ru.oneklass.products.core.common"
}

dependencies {
    implementation(projects.core.model)
}
