import com.android.build.api.dsl.LibraryExtension
import com.android.build.api.variant.LibraryAndroidComponentsExtension
import org.gradle.api.Plugin
import org.gradle.api.Project
import org.gradle.kotlin.dsl.apply
import org.gradle.kotlin.dsl.configure
import org.gradle.kotlin.dsl.dependencies
import org.gradle.kotlin.dsl.getByType
import ru.oneklass.products.plugin.ext.configureKotlinAndroid
import ru.oneklass.products.plugin.ext.configureSpotlessForAndroid
import ru.oneklass.products.plugin.ext.disableUnnecessaryAndroidTests
import ru.oneklass.products.plugin.ext.libs

class AndroidLibraryConventionPlugin : Plugin<Project> {

    override fun apply(target: Project) {
        with(target) {
            apply(plugin = libs.findPlugin("android-library").get().get().pluginId)
            apply(plugin = libs.findPlugin("kotlin-android").get().get().pluginId)
            apply(plugin = libs.findPlugin("app-android-lint").get().get().pluginId)

            extensions.configure<LibraryExtension> {
                configureKotlinAndroid(this)

                defaultConfig {
                    testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
                    if (file("consumer-rules.pro").exists()) {
                        consumerProguardFiles("consumer-rules.pro")
                    }
                }

                buildTypes {
                    release {
                        isMinifyEnabled = false
                    }
                }
            }

            extensions.getByType<LibraryAndroidComponentsExtension>()
                .disableUnnecessaryAndroidTests(target)

            configureSpotlessForAndroid()

            dependencies {
                "implementation"(libs.findLibrary("kotlinx-coroutines-core").get())
                "testImplementation"(libs.findBundle("unit-testing").get())
            }
        }
    }
}
