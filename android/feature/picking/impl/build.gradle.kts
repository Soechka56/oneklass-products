plugins {
    alias(libs.plugins.app.android.feature.impl)
}

android {
    namespace = "ru.oneklass.products.feature.picking.impl"
}

dependencies {
    api(projects.feature.picking.api)
}
