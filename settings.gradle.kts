pluginManagement {
    repositories {
        gradlePluginPortal()
        mavenCentral()
    }
}

plugins {
    // Downloads JDK 25 when the machine does not have one.
    id("org.gradle.toolchains.foojay-resolver-convention") version "1.0.0"
}

dependencyResolutionManagement {
    repositoriesMode = RepositoriesMode.FAIL_ON_PROJECT_REPOS
    repositories { mavenCentral() }
}

rootProject.name = "invoice-intake"

include(
    ":contract",
    ":backend:domain",
    ":backend:application",
    ":backend:adapters:web",
    ":backend:adapters:persistence-postgres",
    ":backend:adapters:persistence-mongo",
    ":backend:adapters:storage-fs",
    ":backend:adapters:extraction",
    ":backend:app",
)
