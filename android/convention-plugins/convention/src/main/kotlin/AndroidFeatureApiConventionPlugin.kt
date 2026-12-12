import org.gradle.api.Plugin
import org.gradle.api.Project
import org.gradle.kotlin.dsl.apply
import org.gradle.kotlin.dsl.dependencies
import ru.oneklass.products.plugin.ext.libs

class AndroidFeatureApiConventionPlugin : Plugin<Project> {

    override fun apply(target: Project) {
        with(target) {
            apply(plugin = libs.findPlugin("app-android-library").get().get().pluginId)
            apply(plugin = libs.findPlugin("kotlin-serialization").get().get().pluginId)

            dependencies {
                rootProject.findProject(":core:model")?.let { "api"(it) }
                "api"(libs.findLibrary("androidx-navigation3-runtime").get())
                "api"(libs.findLibrary("kotlinx-serialization-json").get())
            }
        }
    }
}
