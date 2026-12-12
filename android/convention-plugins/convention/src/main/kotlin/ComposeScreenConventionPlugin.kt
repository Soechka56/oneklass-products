import org.gradle.api.Plugin
import org.gradle.api.Project
import org.gradle.kotlin.dsl.apply
import org.gradle.kotlin.dsl.dependencies
import ru.oneklass.products.plugin.ext.libs

class ComposeScreenConventionPlugin : Plugin<Project> {

    override fun apply(target: Project) {
        with(target) {
            apply(plugin = libs.findPlugin("app-compose-base").get().get().pluginId)

            dependencies {
                "implementation"(libs.findLibrary("androidx-lifecycle-viewmodel-compose").get())
                "implementation"(libs.findLibrary("androidx-lifecycle-runtime-compose").get())
                "implementation"(libs.findBundle("compose-adaptive").get())
                "implementation"(libs.findBundle("coil").get())
            }
        }
    }
}
