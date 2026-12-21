// SPDX-License-Identifier: GPL-3.0-or-later
// Spotify detection, target resolution, interception policy and volume logic.
// Pure Kotlin, no Android dependency.
plugins {
    alias(libs.plugins.kotlin.jvm)
}

kotlin {
    jvmToolchain(libs.versions.jvmTarget.get().toInt())
}

dependencies {
    api(project(":heos"))
    testImplementation(libs.junit)
    testImplementation(libs.kotlinx.coroutines.test)
}
