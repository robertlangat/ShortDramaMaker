pluginManagement {
    includeBuild("build-logic")
    repositories {
        google()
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
rootProject.name = "ShortDramaMaker"
enableFeaturePreview("TYPESAFE_PROJECT_ACCESSORS")

include(":app")
include(":core:common", ":core:model", ":core:network", ":core:database", ":core:data",
    ":core:domain", ":core:designsystem", ":core:media")
include(":feature:authentication", ":feature:home", ":feature:script", ":feature:characters",
    ":feature:storyboard", ":feature:generation", ":feature:editor", ":feature:templates",
    ":feature:projects", ":feature:series", ":feature:profile", ":feature:billing")
