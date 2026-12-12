import org.gradle.api.Plugin
import org.gradle.api.Project
import org.gradle.kotlin.dsl.apply
import ru.oneklass.products.plugin.ext.libs

class AndroidLibraryComposeConventionPlugin : Plugin<Project> {

    override fun apply(target: Project) {
        with(target) {
            apply(plugin = libs.findPlugin("app-android-library").get().get().pluginId)
            apply(plugin = libs.findPlugin("app-compose-base").get().get().pluginId)
        }
    }
}
