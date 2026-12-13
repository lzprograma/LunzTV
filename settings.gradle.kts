pluginManagement {
    repositories {
        // Kotlin/Compose and community plugin marker artifacts are published here.
        gradlePluginPortal()
        google {
            content {
                includeGroupByRegex("com\\.android.*")
                includeGroupByRegex("com\\.google.*")
                includeGroupByRegex("androidx.*")
            }
        }
        mavenCentral()
    }
}
dependencyResolutionManagement {
    repositoriesMode.set(RepositoriesMode.FAIL_ON_PROJECT_REPOS)
    repositories {
        google()
        mavenCentral()
        mavenLocal()
        maven { url = java.net.URI("https://jitpack.io") }
    }
}

rootProject.name = "OpenStream"
include(":app")
