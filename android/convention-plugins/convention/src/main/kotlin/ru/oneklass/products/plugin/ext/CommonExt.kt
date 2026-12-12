package ru.oneklass.products.plugin.ext

import com.android.build.api.dsl.ApplicationExtension
import com.android.build.api.dsl.CommonExtension
import com.android.build.api.dsl.LibraryExtension
import org.gradle.api.Project
import org.gradle.api.artifacts.VersionCatalog
import org.gradle.api.artifacts.VersionCatalogsExtension
import org.gradle.api.plugins.PluginInstantiationException
import org.gradle.kotlin.dsl.findByType

internal val Project.commonExtension: CommonExtension<*, *, *, *, *, *>
    get() = applicationExtension
        ?: libraryExtension
        ?: throw PluginInstantiationException("Plugin can be applied only to Android Application or Library")

internal val Project.applicationExtension: ApplicationExtension?
    get() = extensions.findByType<ApplicationExtension>()

internal val Project.libraryExtension: LibraryExtension?
    get() = extensions.findByType<LibraryExtension>()

internal val Project.libs: VersionCatalog
    get() = extensions
        .findByType<VersionCatalogsExtension>()
        ?.named("libs")
        ?: throw PluginInstantiationException("Version catalog 'libs' not found")
