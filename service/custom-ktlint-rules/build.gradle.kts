// SPDX-FileCopyrightText: 2017-2023 City of Espoo
//
// SPDX-License-Identifier: LGPL-2.1-or-later

plugins {
    id("org.jetbrains.kotlin.jvm")
    id("org.jlleitschuh.gradle.ktlint")
    id("com.ncorti.ktfmt.gradle")
}

dependencies {
    api(platform(project(":evaka-bom")))
    implementation(platform(project(":evaka-bom")))
    testImplementation(platform(project(":evaka-bom")))

    // Kotlin + core
    implementation(kotlin("stdlib"))
    testImplementation(kotlin("test"))
    testImplementation(kotlin("test-junit5"))

    implementation("io.github.ktlint.core:ktlint-cli-ruleset-core")
    implementation("io.github.ktlint.core:ktlint-rule-engine-core")
    testImplementation("org.slf4j:slf4j-simple")
    testImplementation("io.github.ktlint.core:ktlint-test")
}

ktfmt { kotlinLangStyle() }

ktlint { version.set(libs.versions.ktlint.asProvider().get()) }
