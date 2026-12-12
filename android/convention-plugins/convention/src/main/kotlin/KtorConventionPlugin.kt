import org.gradle.api.Plugin
import org.gradle.api.Project
import org.gradle.kotlin.dsl.apply
import org.gradle.kotlin.dsl.dependencies
import ru.oneklass.products.plugin.ext.libs

class KtorConventionPlugin : Plugin<Project> {

    override fun apply(target: Project) {
        with(target) {
            apply(plugin = libs.findPlugin("kotlin-serialization").get().get().pluginId)

            dependencies {
                "implementation"(libs.findBundle("ktor").get())
                "implementation"(libs.findLibrary("kotlinx-serialization-json").get())
                "testImplementation"(libs.findLibrary("ktor-client-mock").get())
            }
        }
    }
}
