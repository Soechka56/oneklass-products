plugins {
    alias(libs.plugins.app.android.library)
}

android {
    namespace = "ru.oneklass.products.core.common"
}

dependencies {
    api(libs.androidx.lifecycle.viewmodel.ktx)
    api(libs.kotlinx.coroutines.core)
    implementation(projects.core.model)
}
