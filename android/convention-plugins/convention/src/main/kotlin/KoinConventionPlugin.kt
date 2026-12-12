import org.gradle.api.Plugin
import org.gradle.api.Project
import org.gradle.kotlin.dsl.dependencies
import ru.oneklass.products.plugin.ext.libs

class KoinConventionPlugin : Plugin<Project> {

    override fun apply(target: Project) {
        with(target) {
            val isAndroidModule = pluginManager.hasPlugin("com.android.application") ||
                pluginManager.hasPlugin("com.android.library")

            dependencies {
                val bom = libs.findLibrary("koin-bom").get()
                "implementation"(platform(bom))
                "implementation"(libs.findLibrary("koin-core").get())
                if (isAndroidModule) {
                    "implementation"(libs.findLibrary("koin-android").get())
                    "implementation"(libs.findLibrary("koin-androidx-compose").get())
                }
            }
        }
    }
}
