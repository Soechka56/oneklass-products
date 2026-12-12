package ru.oneklass.products.plugin.ext

import com.android.build.api.dsl.CommonExtension
import org.gradle.api.JavaVersion
import org.gradle.api.Project
import org.gradle.api.plugins.JavaPluginExtension
import org.gradle.kotlin.dsl.configure
import org.gradle.kotlin.dsl.withType
import org.jetbrains.kotlin.gradle.dsl.JvmTarget
import org.jetbrains.kotlin.gradle.tasks.KotlinCompile

internal fun Project.configureKotlinAndroid(commonExtension: CommonExtension<*, *, *, *, *, *>) {
    commonExtension.apply {
        compileSdk = libs.findVersion("compileSdk").get().toString().toInt()

        defaultConfig {
            minSdk = libs.findVersion("minSdk").get().toString().toInt()
        }

        val javaVersion = JavaVersion.toVersion(libs.findVersion("java").get().toString())
        compileOptions {
            sourceCompatibility = javaVersion
            targetCompatibility = javaVersion
        }
    }

    configureKotlinCompilerOptions()
}

internal fun Project.configureKotlinJvm() {
    val javaVersion = JavaVersion.toVersion(libs.findVersion("java").get().toString())
    extensions.configure<JavaPluginExtension> {
        sourceCompatibility = javaVersion
        targetCompatibility = javaVersion
    }

    configureKotlinCompilerOptions()
}

private fun Project.configureKotlinCompilerOptions() {
    val jvmTargetVersion = JvmTarget.fromTarget(libs.findVersion("java").get().toString())
    tasks.withType<KotlinCompile>().configureEach {
        compilerOptions {
            jvmTarget.set(jvmTargetVersion)
        }
    }
}
