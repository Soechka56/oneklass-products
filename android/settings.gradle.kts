pluginManagement {
    includeBuild("convention-plugins")

    repositories {
        google {
            content {
                includeGroupByRegex("com\\.android.*")
                includeGroupByRegex("com\\.google.*")
                includeGroupByRegex("androidx.*")
            }
        }
        mavenCentral()
        gradlePluginPortal()
    }
}

dependencyResolutionManagement {
    repositoriesMode.set(RepositoriesMode.FAIL_ON_PROJECT_REPOS)
    repositories {
        google()
        mavenCentral()
    }
}

enableFeaturePreview("TYPESAFE_PROJECT_ACCESSORS")

rootProject.name = "OneKlassProducts"

include(":app")
include(":core:designsystem")
include(":core:model")
include(":core:common")
include(":core:network")
include(":core:database")
include(":feature:catalog:api")
include(":feature:catalog:impl")
include(":feature:cart:api")
include(":feature:cart:impl")
include(":feature:orders:api")
include(":feature:orders:impl")
include(":feature:picking:api")
include(":feature:picking:impl")
include(":feature:stock:api")
include(":feature:stock:impl")
