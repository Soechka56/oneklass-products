import org.gradle.api.Plugin
import org.gradle.api.Project
import org.gradle.kotlin.dsl.apply
import ru.oneklass.products.plugin.ext.commonExtension
import ru.oneklass.products.plugin.ext.configureAndroidCompose
import ru.oneklass.products.plugin.ext.libs

class ComposeConventionPlugin : Plugin<Project> {

    override fun apply(target: Project) {
        with(target) {
            apply(plugin = libs.findPlugin("kotlin-compose").get().get().pluginId)
            configureAndroidCompose(commonExtension)
        }
    }
}
