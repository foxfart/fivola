// SPDX-License-Identifier: GPL-3.0-or-later
pluginManagement {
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

rootProject.name = "fivola"

// Android app shell: activity, navigation, AppGraph
include(":app")
// Theme, colours, typography and shared composables
include(":designsystem")
// Screens, one module per feature
include(":feature-onboarding")
include(":feature-status")
include(":feature-settings")
// Android services and the InterceptionEngine
include(":service")
// Pure Kotlin, no Android dependency
include(":core")
include(":heos")
// Desktop developer tool for HEOS experiments in the LAN, not part of the app
include(":tools:heos-cli")
