/*
 * Copyright (c) 2014-2026 Stream.io Inc. All rights reserved.
 *
 * Licensed under the Stream License;
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *    https://github.com/GetStream/stream-build-conventions-android/blob/main/LICENSE
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */
package io.getstream.android

import com.android.build.api.dsl.CommonExtension
import org.gradle.api.JavaVersion
import org.gradle.api.Project
import org.gradle.api.plugins.AppliedPlugin
import org.gradle.api.tasks.compile.JavaCompile
import org.gradle.api.tasks.testing.Test
import org.gradle.api.tasks.testing.logging.TestExceptionFormat
import org.gradle.kotlin.dsl.getByType
import org.gradle.kotlin.dsl.withType
import org.jetbrains.kotlin.gradle.dsl.JvmTarget
import org.jetbrains.kotlin.gradle.tasks.KotlinCompile

private val javaVersion = JavaVersion.VERSION_11
private val jvmTargetVersion = JvmTarget.JVM_11

internal inline fun <reified Ext : CommonExtension> Project.configureAndroid() {
    val commonExtension = extensions.getByType<Ext>()

    commonExtension.compileOptions.apply {
        sourceCompatibility = javaVersion
        targetCompatibility = javaVersion
    }

    commonExtension.testOptions.unitTests.apply {
        isIncludeAndroidResources = true
        isReturnDefaultValues = true
        all(Test::configureTestLogging)
    }

    // Add Kotlin source directories to Android source sets. Useful, for example, for letting
    // them being picked up in Sonar analyses.
    commonExtension.sourceSets.all { java.srcDir("src/$name/kotlin") }

    tasks.withType<JavaCompile>().configureEach {
        sourceCompatibility = javaVersion.toString()
        targetCompatibility = javaVersion.toString()
    }
}

internal fun Project.configureJava() {
    tasks.withType<JavaCompile>().configureEach {
        sourceCompatibility = javaVersion.toString()
        targetCompatibility = javaVersion.toString()
    }

    tasks.withType<Test>().configureEach(Test::configureTestLogging)
}

private fun Test.configureTestLogging() = testLogging {
    events("failed")
    showExceptions = true
    showCauses = true
    showStackTraces = true
    exceptionFormat = TestExceptionFormat.FULL
}

internal fun Project.configureKotlin() = withKotlin {
    tasks.withType<KotlinCompile>().configureEach {
        compilerOptions { jvmTarget.set(jvmTargetVersion) }
    }
}

/** Runs [action] once the module supports Kotlin, or never if it doesn't. */
internal fun Project.withKotlin(action: () -> Unit) {
    val configure = { _: AppliedPlugin -> action() }
    pluginManager.withPlugin("org.jetbrains.kotlin.android", configure)
    pluginManager.withPlugin("org.jetbrains.kotlin.jvm", configure)

    if (usesBuiltInKotlin()) {
        action()
    }
}

/**
 * Whether AGP compiles the module's Kotlin code itself, which it can do since version 9. It then
 * adds the Kotlin extension without applying a Kotlin plugin.
 */
internal fun Project.usesBuiltInKotlin(): Boolean =
    !pluginManager.hasPlugin("org.jetbrains.kotlin.android") &&
        !pluginManager.hasPlugin("org.jetbrains.kotlin.jvm") &&
        extensions.findByName("kotlin") != null
