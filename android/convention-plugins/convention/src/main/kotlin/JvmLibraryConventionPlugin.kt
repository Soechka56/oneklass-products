import org.gradle.api.Plugin
import org.gradle.api.Project
import org.gradle.kotlin.dsl.apply
import org.gradle.kotlin.dsl.dependencies
import ru.oneklass.products.plugin.ext.configureKotlinJvm
import ru.oneklass.products.plugin.ext.configureSpotlessForJvm
import ru.oneklass.products.plugin.ext.libs

class JvmLibraryConventionPlugin : Plugin<Project> {

    override fun apply(target: Project) {
        with(target) {
            apply(plugin = libs.findPlugin("kotlin-jvm").get().get().pluginId)
            apply(plugin = libs.findPlugin("app-android-lint").get().get().pluginId)

            configureKotlinJvm()
            configureSpotlessForJvm()

            dependencies {
                "implementation"(libs.findLibrary("kotlinx-coroutines-core").get())
                "testImplementation"(libs.findBundle("unit-testing").get())
            }
        }
    }
}
