import java.io.File

plugins {
    alias(libs.plugins.app.android.application)
    alias(libs.plugins.app.android.application.compose)
    alias(libs.plugins.app.koin)
    alias(libs.plugins.kotlin.serialization)
}

android {
    namespace = "ru.oneklass.products"

    defaultConfig {
        applicationId = "ru.oneklass.products"
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
        versionCode = 1
        versionName = "0.1.0"
    }

    buildTypes {
        release {
            isMinifyEnabled = false
        }
    }
}

dependencies {
    implementation(projects.core.common)
    implementation(projects.core.designsystem)
    implementation(projects.core.model)
    implementation(projects.core.database)
    implementation(projects.core.network)
    implementation(projects.feature.catalog.api)
    implementation(projects.feature.catalog.impl)
    implementation(projects.feature.cart.api)
    implementation(projects.feature.cart.impl)
    implementation(projects.feature.orders.api)
    implementation(projects.feature.picking.api)
    implementation(projects.feature.stock.api)
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.lifecycle.runtime.ktx)
    implementation(libs.androidx.lifecycle.runtime.compose)
    implementation(libs.bundles.compose.adaptive)
    implementation(libs.bundles.navigation3)
    implementation(libs.androidx.lifecycle.viewmodel.navigation3)
    implementation(libs.kotlinx.serialization.json)

    testImplementation(projects.feature.orders.impl)
    testImplementation(projects.feature.picking.impl)
    testImplementation(projects.feature.stock.impl)

    androidTestImplementation(platform(libs.androidx.compose.bom))
    androidTestImplementation(libs.androidx.compose.ui.test.junit4)
    androidTestImplementation(libs.androidx.test.espresso.core)

    if (File(projectDir, "google-services.json").exists()) {
        implementation(platform(libs.firebase.bom))
        implementation(libs.bundles.firebase)
    }
}
