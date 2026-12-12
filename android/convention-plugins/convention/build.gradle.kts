import org.jetbrains.kotlin.gradle.dsl.JvmTarget

plugins {
    `kotlin-dsl`
}

group = "ru.oneklass.products.plugin"

java {
    sourceCompatibility = JavaVersion.VERSION_17
    targetCompatibility = JavaVersion.VERSION_17
}

kotlin {
    compilerOptions {
        jvmTarget = JvmTarget.JVM_17
    }
}

dependencies {
    compileOnly(libs.android.gradlePlugin)
    compileOnly(libs.kotlin.gradlePlugin)
    compileOnly(libs.compose.gradlePlugin)
    compileOnly(libs.spotless.gradlePlugin)
    compileOnly(libs.detekt.gradlePlugin)
    implementation(libs.ksp.gradlePlugin)
    implementation(libs.room.gradlePlugin)
}

tasks {
    validatePlugins {
        enableStricterValidation = true
        failOnWarning = true
    }
}

gradlePlugin {
    val libs = extensions.getByType<VersionCatalogsExtension>().named("libs")
    plugins {
        register("root") {
            id = libs.findPlugin("app-root").get().get().pluginId
            implementationClass = "RootPlugin"
        }
        register("androidLint") {
            id = libs.findPlugin("app-android-lint").get().get().pluginId
            implementationClass = "AndroidLintConventionPlugin"
        }
        register("androidApplication") {
            id = libs.findPlugin("app-android-application").get().get().pluginId
            implementationClass = "AndroidAppConventionPlugin"
        }
        register("androidApplicationCompose") {
            id = libs.findPlugin("app-android-application-compose").get().get().pluginId
            implementationClass = "AndroidApplicationComposeConventionPlugin"
        }
        register("androidLibrary") {
            id = libs.findPlugin("app-android-library").get().get().pluginId
            implementationClass = "AndroidLibraryConventionPlugin"
        }
        register("androidLibraryCompose") {
            id = libs.findPlugin("app-android-library-compose").get().get().pluginId
            implementationClass = "AndroidLibraryComposeConventionPlugin"
        }
        register("composeBase") {
            id = libs.findPlugin("app-compose-base").get().get().pluginId
            implementationClass = "ComposeConventionPlugin"
        }
        register("composeScreen") {
            id = libs.findPlugin("app-compose-screen").get().get().pluginId
            implementationClass = "ComposeScreenConventionPlugin"
        }
        register("androidFeatureApi") {
            id = libs.findPlugin("app-android-feature-api").get().get().pluginId
            implementationClass = "AndroidFeatureApiConventionPlugin"
        }
        register("androidFeatureImpl") {
            id = libs.findPlugin("app-android-feature-impl").get().get().pluginId
            implementationClass = "AndroidFeatureImplConventionPlugin"
        }
        register("koin") {
            id = libs.findPlugin("app-koin").get().get().pluginId
            implementationClass = "KoinConventionPlugin"
        }
        register("androidRoom") {
            id = libs.findPlugin("app-android-room").get().get().pluginId
            implementationClass = "AndroidRoomConventionPlugin"
        }
        register("ktor") {
            id = libs.findPlugin("app-ktor").get().get().pluginId
            implementationClass = "KtorConventionPlugin"
        }
        register("jvmLibrary") {
            id = libs.findPlugin("app-jvm-library").get().get().pluginId
            implementationClass = "JvmLibraryConventionPlugin"
        }
    }
}
