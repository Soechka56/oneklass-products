plugins {
    alias(libs.plugins.app.android.library)
    alias(libs.plugins.app.compose.base)
    alias(libs.plugins.compose.screenshot)
}

android {
    experimentalProperties["android.experimental.enableScreenshotTest"] = true
    namespace = "ru.oneklass.products.core.designsystem"
}

dependencies {
    screenshotTestImplementation(platform(libs.androidx.compose.bom))
    screenshotTestImplementation(libs.screenshot.validation.api)
    screenshotTestImplementation(libs.androidx.compose.ui.tooling)
}
