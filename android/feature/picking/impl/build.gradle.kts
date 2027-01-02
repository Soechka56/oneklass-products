plugins {
    alias(libs.plugins.app.android.feature.impl)
    alias(libs.plugins.kotlin.serialization)
}

android {
    namespace = "ru.oneklass.products.feature.picking.impl"
}

dependencies {
    api(projects.feature.picking.api)
    implementation(projects.core.network)

    testImplementation(libs.ktor.client.mock)
    testImplementation(libs.ktor.client.content.negotiation)
    testImplementation(libs.ktor.serialization.kotlinx.json)
}
