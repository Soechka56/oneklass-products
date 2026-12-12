package ru.oneklass.products.plugin.ext

import com.diffplug.gradle.spotless.SpotlessExtension
import org.gradle.api.Project
import org.gradle.kotlin.dsl.apply
import org.gradle.kotlin.dsl.configure

private val ktlintOverrides = mapOf(
    "android" to "true",
    "max_line_length" to "120",
    "ktlint_function_naming_ignore_when_annotated_with" to "Composable,Preview",
    "ktlint_standard_no-wildcard-imports" to "enabled",
    "ktlint_standard_trailing-comma-on-call-site" to "enabled",
    "ktlint_standard_trailing-comma-on-declaration-site" to "enabled"
)

internal fun Project.configureSpotlessForAndroid() {
    configureSpotlessCommon()
    extensions.configure<SpotlessExtension> {
        format("xml") {
            target("src/**/*.xml")
            trimTrailingWhitespace()
            endWithNewline()
        }
    }
}

internal fun Project.configureSpotlessForJvm() {
    configureSpotlessCommon()
}

internal fun Project.configureSpotlessForRootProject() {
    apply(plugin = "com.diffplug.spotless")
    val ktlintVersion = libs.findVersion("ktlint").get().requiredVersion
    extensions.configure<SpotlessExtension> {
        kotlin {
            target("convention-plugins/convention/src/**/*.kt")
            ktlint(ktlintVersion).editorConfigOverride(ktlintOverrides)
            trimTrailingWhitespace()
            endWithNewline()
        }
        format("kts") {
            target("*.kts")
            target("convention-plugins/*.kts")
            target("convention-plugins/convention/*.kts")
            trimTrailingWhitespace()
            endWithNewline()
        }
    }
}

private fun Project.configureSpotlessCommon() {
    apply(plugin = "com.diffplug.spotless")
    val ktlintVersion = libs.findVersion("ktlint").get().requiredVersion
    extensions.configure<SpotlessExtension> {
        kotlin {
            target("src/**/*.kt")
            ktlint(ktlintVersion).editorConfigOverride(ktlintOverrides)
            trimTrailingWhitespace()
            endWithNewline()
        }
        format("kts") {
            target("*.kts")
            trimTrailingWhitespace()
            endWithNewline()
        }
    }
}
