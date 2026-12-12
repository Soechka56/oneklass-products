package ru.oneklass.products.plugin.ext

import io.gitlab.arturbosch.detekt.Detekt
import io.gitlab.arturbosch.detekt.extensions.DetektExtension
import org.gradle.api.Project
import org.gradle.kotlin.dsl.apply
import org.gradle.kotlin.dsl.configure
import org.gradle.kotlin.dsl.withType

internal fun Project.configureRootDetekt() {
    apply(plugin = libs.findPlugin("detekt").get().get().pluginId)

    extensions.configure<DetektExtension> {
        buildUponDefaultConfig = true
        allRules = false
        parallel = true
        config.setFrom(files("$rootDir/config/detekt/detekt.yml"))
        source.setFrom(
            provider {
                val moduleSources = subprojects.flatMap { subproject ->
                    listOf(
                        subproject.file("src/main/kotlin"),
                        subproject.file("src/main/java"),
                        subproject.file("src/test/kotlin")
                    )
                }
                val pluginSources = listOf(
                    file("convention-plugins/convention/src/main/kotlin")
                )
                (moduleSources + pluginSources).filter { it.exists() }
            }
        )
    }

    val javaTarget = libs.findVersion("java").get().toString()
    tasks.withType<Detekt>().configureEach {
        jvmTarget = javaTarget
        reports {
            html.required.set(true)
            xml.required.set(true)
            txt.required.set(false)
            sarif.required.set(false)
        }
    }
}
