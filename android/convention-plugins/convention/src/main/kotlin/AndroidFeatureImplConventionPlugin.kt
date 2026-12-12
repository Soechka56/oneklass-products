import com.android.build.api.dsl.LibraryExtension
import org.gradle.api.Plugin
import org.gradle.api.Project
import org.gradle.kotlin.dsl.apply
import org.gradle.kotlin.dsl.configure
import org.gradle.kotlin.dsl.dependencies
import ru.oneklass.products.plugin.ext.libs

class AndroidFeatureImplConventionPlugin : Plugin<Project> {

    override fun apply(target: Project) {
        with(target) {
            apply(plugin = libs.findPlugin("app-android-library").get().get().pluginId)
            apply(plugin = libs.findPlugin("app-compose-screen").get().get().pluginId)
            apply(plugin = libs.findPlugin("app-koin").get().get().pluginId)

            extensions.configure<LibraryExtension> {
                testOptions.animationsDisabled = true
            }

            dependencies {
                rootProject.findProject(":core:model")?.let { "implementation"(it) }
                rootProject.findProject(":core:common")?.let { "implementation"(it) }
                rootProject.findProject(":core:designsystem")?.let { "implementation"(it) }

                "implementation"(libs.findLibrary("androidx-lifecycle-viewmodel-ktx").get())
                "implementation"(libs.findBundle("navigation3").get())
            }
        }
    }
}
