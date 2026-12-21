// SPDX-License-Identifier: GPL-3.0-or-later
// Developer tool for manually sending HEOS CLI commands from a desktop machine
// in the same LAN. Not part of the Android app.
plugins {
    alias(libs.plugins.kotlin.jvm)
    application
}

kotlin {
    jvmToolchain(libs.versions.jvmTarget.get().toInt())
}

application {
    mainClass.set("io.github.foxfart.fivola.tools.HeosCliKt")
}

tasks.named<JavaExec>("run") {
    standardInput = System.`in`
}

dependencies {
    implementation(project(":heos"))
}
