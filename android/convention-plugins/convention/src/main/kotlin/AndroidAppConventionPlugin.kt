import com.android.build.api.dsl.ApplicationExtension
import java.io.File
import org.gradle.api.Plugin
import org.gradle.api.Project
import org.gradle.kotlin.dsl.apply
import org.gradle.kotlin.dsl.configure
import org.gradle.kotlin.dsl.dependencies
import ru.oneklass.products.plugin.ext.configureKotlinAndroid
import ru.oneklass.products.plugin.ext.configureSpotlessForAndroid
import ru.oneklass.products.plugin.ext.libs

class AndroidAppConventionPlugin : Plugin<Project> {

    override fun apply(target: Project) {
        with(target) {
            apply(plugin = libs.findPlugin("android-application").get().get().pluginId)
            apply(plugin = libs.findPlugin("kotlin-android").get().get().pluginId)
            apply(plugin = libs.findPlugin("app-android-lint").get().get().pluginId)

            if (File(projectDir, "google-services.json").exists()) {
                apply(plugin = libs.findPlugin("google-services").get().get().pluginId)
                apply(plugin = libs.findPlugin("firebase-crashlytics").get().get().pluginId)
                apply(plugin = libs.findPlugin("firebase-perf").get().get().pluginId)
            }

            extensions.configure<ApplicationExtension> {
                configureKotlinAndroid(this)
                defaultConfig.targetSdk = libs.findVersion("targetSdk").get().toString().toInt()
            }

            configureSpotlessForAndroid()

            dependencies {
                "testImplementation"(libs.findBundle("unit-testing").get())
            }
        }
    }
}
