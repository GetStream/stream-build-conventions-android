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
package io.getstream.android.compatibility

import java.util.Properties
import org.gradle.api.DefaultTask
import org.gradle.api.GradleException
import org.gradle.api.file.ConfigurableFileCollection
import org.gradle.api.file.RegularFileProperty
import org.gradle.api.provider.ListProperty
import org.gradle.api.provider.MapProperty
import org.gradle.api.provider.Property
import org.gradle.api.tasks.CacheableTask
import org.gradle.api.tasks.Input
import org.gradle.api.tasks.InputFiles
import org.gradle.api.tasks.Optional
import org.gradle.api.tasks.OutputFile
import org.gradle.api.tasks.PathSensitive
import org.gradle.api.tasks.PathSensitivity
import org.gradle.api.tasks.TaskAction

/** Fails when a dependency needs a newer build setup than apps are promised. */
@CacheableTask
abstract class CheckConsumerCompatibilityTask : DefaultTask() {
    @get:Input @get:Optional abstract val minCompileSdk: Property<Int>

    @get:Input @get:Optional abstract val minAgpVersion: Property<String>

    @get:Input @get:Optional abstract val kotlinVersion: Property<String>

    /** Names of the dependencies, in the same order as [metadataFiles]. */
    @get:Input abstract val dependencyNames: ListProperty<String>

    /** The `aar-metadata.properties` file of each dependency. */
    @get:InputFiles
    @get:PathSensitive(PathSensitivity.NONE)
    abstract val metadataFiles: ConfigurableFileCollection

    /** Highest Kotlin standard library version each dependency asks for, by dependency name. */
    @get:Input abstract val stdlibRequests: MapProperty<String, String>

    @get:OutputFile abstract val report: RegularFileProperty

    @TaskAction
    fun check() {
        val problems = findAarProblems() + findStdlibProblems()

        if (problems.isNotEmpty()) {
            throw GradleException(
                "Dependencies need more than streamProject.consumerCompatibility allows " +
                    "(${describeLimits()}):\n" +
                    problems.joinToString("\n") { "  - $it" } +
                    "\nUse older versions, or raise the limits if apps can be asked to upgrade."
            )
        }

        report.get().asFile.writeText("No dependency needs more than ${describeLimits()}\n")
    }

    private fun findAarProblems(): List<String> {
        val names = dependencyNames.get()
        val files = metadataFiles.files
        check(names.size == files.size) { "Got ${names.size} names for ${files.size} AARs" }

        return names.zip(files).flatMap { (name, file) ->
            val metadata = Properties().apply { file.inputStream().use(::load) }
            findAarProblems(metadata).map { "$name needs $it" }
        }
    }

    private fun findAarProblems(metadata: Properties): List<String> = buildList {
        val compileSdk = metadata.getInt("minCompileSdk")
        val minorSdk = metadata.getInt("minCompileMinorSdk")
        val sdkExtension = metadata.getInt("minCompileSdkExtension")
        val maxCompileSdk = minCompileSdk.orNull
        if (maxCompileSdk != null) {
            when {
                compileSdk > maxCompileSdk -> add("compileSdk $compileSdk")
                compileSdk < maxCompileSdk -> Unit
                minorSdk > 0 -> add("compileSdk $compileSdk.$minorSdk")
                sdkExtension > 0 -> add("compileSdk $compileSdk extension $sdkExtension")
            }
        }

        val agp = metadata.getProperty("minAndroidGradlePluginVersion")
        val maxAgp = minAgpVersion.orNull
        if (agp != null && maxAgp != null && compareVersions(agp, maxAgp) > 0) {
            add("AGP $agp")
        }
    }

    private fun Properties.getInt(key: String): Int = getProperty(key)?.toInt() ?: 0

    private fun findStdlibProblems(): List<String> {
        // Patch versions don't matter: compilers read any standard library of a supported minor
        val maxVersion = kotlinVersion.orNull?.let(::majorMinor) ?: return emptyList()
        return stdlibRequests
            .get()
            .filterValues { compareVersions(majorMinor(it), maxVersion) > 0 }
            .map { (name, version) -> "$name needs Kotlin standard library $version" }
    }

    private fun describeLimits(): String =
        listOfNotNull(
                minCompileSdk.orNull?.let { "compileSdk $it" },
                minAgpVersion.orNull?.let { "AGP $it" },
                kotlinVersion.orNull?.let { "Kotlin ${majorMinor(it)}" },
            )
            .joinToString()
}

private val numericVersion = Regex("""\d+(\.\d+)*""")

internal fun majorMinor(version: String): String = numbers(version).take(2).joinToString(".")

internal fun compareVersions(first: String, second: String): Int {
    val a = numbers(first)
    val b = numbers(second)
    return (0 until maxOf(a.size, b.size))
        .map { (a.getOrElse(it) { 0 }).compareTo(b.getOrElse(it) { 0 }) }
        .firstOrNull { it != 0 } ?: 0
}

// Ignores suffixes such as -alpha01, and uses the lower bound of a range such as [1.9,2.0)
private fun numbers(version: String): List<Int> =
    numericVersion.find(version)?.value.orEmpty().split('.').mapNotNull(String::toIntOrNull)
