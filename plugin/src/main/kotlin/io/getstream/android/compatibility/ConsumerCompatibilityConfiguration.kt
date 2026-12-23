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

import com.android.build.api.variant.LibraryAndroidComponentsExtension
import io.getstream.android.requireStreamProjectExtension
import io.getstream.android.withKotlin
import org.gradle.api.Project
import org.gradle.api.artifacts.Configuration
import org.gradle.api.artifacts.ExternalModuleDependency
import org.gradle.api.artifacts.component.ModuleComponentIdentifier
import org.gradle.api.artifacts.component.ModuleComponentSelector
import org.gradle.api.artifacts.result.ResolvedArtifactResult
import org.gradle.api.artifacts.result.ResolvedComponentResult
import org.gradle.api.artifacts.result.ResolvedDependencyResult
import org.gradle.api.artifacts.type.ArtifactTypeDefinition.ARTIFACT_TYPE_ATTRIBUTE
import org.gradle.api.tasks.TaskProvider
import org.gradle.kotlin.dsl.getByType
import org.gradle.kotlin.dsl.register
import org.gradle.kotlin.dsl.withType
import org.jetbrains.kotlin.gradle.dsl.KotlinProjectExtension
import org.jetbrains.kotlin.gradle.dsl.KotlinVersion
import org.jetbrains.kotlin.gradle.tasks.KotlinCompile

private const val TASK_NAME = "checkConsumerCompatibility"
private const val PUBLISHED_VARIANT = "release"
private const val AAR_METADATA_TYPE = "android-aar-metadata"
private const val FIRST_AGP_DEFAULTING_TO_COMPILE_SDK = 9
private const val KOTLIN_GROUP = "org.jetbrains.kotlin"
private const val KOTLIN_STDLIB = "kotlin-stdlib"
private const val PARCELIZE_RUNTIME = "kotlin-parcelize-runtime"

internal fun Project.configureAndroidConsumerCompatibility() {
    val options = publishedConsumerCompatibility() ?: return
    val androidComponents = extensions.getByType<LibraryAndroidComponentsExtension>()

    require(
        options.minCompileSdk.isPresent ||
            androidComponents.pluginVersion.major < FIRST_AGP_DEFAULTING_TO_COMPILE_SDK
    ) {
        "streamProject.consumerCompatibility.minCompileSdk must be configured in the root " +
            "project: without it, AGP 9 makes apps compile with at least the library's compileSdk"
    }

    if (!options.hasLimits()) return

    configureKotlinVersion(options)
    val checkTask = registerCheckTask(options)

    // Every variant, because app modules in the same project build against the debug one too
    androidComponents.onVariants { variant ->
        options.minCompileSdk.orNull?.let(variant.aarMetadata.minCompileSdk::set)
        options.minAgpVersion.orNull?.let(variant.aarMetadata.minAgpVersion::set)
    }

    androidComponents.onVariants(androidComponents.selector().withName(PUBLISHED_VARIANT)) { variant
        ->
        checkTask.checkAarMetadata(variant.runtimeConfiguration)
        checkTask.checkKotlinStdlib(variant.runtimeConfiguration)
    }
}

internal fun Project.configureJavaConsumerCompatibility() {
    val options = publishedConsumerCompatibility() ?: return

    if (!options.hasLimits()) return

    configureKotlinVersion(options)
    registerCheckTask(options).checkKotlinStdlib(configurations.getByName("runtimeClasspath"))
}

private fun Project.publishedConsumerCompatibility(): ConsumerCompatibilityOptions? {
    val projectExtension = requireStreamProjectExtension()
    return projectExtension.consumerCompatibility.takeIf {
        name !in projectExtension.publishing.ignoredModules.get()
    }
}

private fun ConsumerCompatibilityOptions.hasLimits(): Boolean =
    minCompileSdk.isPresent || minAgpVersion.isPresent || kotlinVersion.isPresent

private fun Project.configureKotlinVersion(options: ConsumerCompatibilityOptions) {
    val stdlibVersion = options.kotlinVersion.orNull ?: return
    val languageVersion = KotlinVersion.fromVersion(majorMinor(stdlibVersion))

    withKotlin {
        extensions.getByType<KotlinProjectExtension>().coreLibrariesVersion = stdlibVersion
        tasks.withType<KotlinCompile>().configureEach {
            compilerOptions.languageVersion.set(languageVersion)
            compilerOptions.apiVersion.set(languageVersion)
        }
    }

    // The Parcelize plugin publishes its runtime with the compiler's version, and that version
    // brings the same version of the standard library
    configurations.configureEach {
        dependencies
            .withType<ExternalModuleDependency>()
            .matching { it.group == KOTLIN_GROUP && it.name == PARCELIZE_RUNTIME }
            .configureEach { version { require(stdlibVersion) } }
    }
}

private fun Project.registerCheckTask(
    options: ConsumerCompatibilityOptions
): TaskProvider<CheckConsumerCompatibilityTask> {
    val checkTask =
        tasks.register<CheckConsumerCompatibilityTask>(TASK_NAME) {
            group = "verification"
            description = "Checks that no dependency raises the build setup that apps need"
            minCompileSdk.set(options.minCompileSdk)
            minAgpVersion.set(options.minAgpVersion)
            kotlinVersion.set(options.kotlinVersion)
            report.set(layout.buildDirectory.file("reports/consumer-compatibility.txt"))
        }

    // CI runs lint and not check
    tasks
        .matching { it.name == "check" || it.name == "lint" }
        .configureEach { dependsOn(checkTask) }

    return checkTask
}

private fun TaskProvider<CheckConsumerCompatibilityTask>.checkAarMetadata(
    classpath: Configuration
) = configure {
    val artifacts =
        classpath.incoming
            .artifactView {
                attributes.attribute(ARTIFACT_TYPE_ATTRIBUTE, AAR_METADATA_TYPE)
                // Sibling modules run their own check
                componentFilter { it is ModuleComponentIdentifier }
            }
            .artifacts
            .resolvedArtifacts

    dependencyNames.set(
        artifacts.map { results -> results.map { it.id.componentIdentifier.displayName } }
    )
    metadataFiles.from(artifacts.map { it.map(ResolvedArtifactResult::getFile) })
}

private fun TaskProvider<CheckConsumerCompatibilityTask>.checkKotlinStdlib(
    classpath: Configuration
) = configure {
    stdlibRequests.set(classpath.incoming.resolutionResult.rootComponent.map(::findStdlibRequests))
}

/**
 * Maps each component that depends on the Kotlin standard library to the highest version it asks
 * for.
 */
private fun findStdlibRequests(root: ResolvedComponentResult): Map<String, String> {
    val requests = sortedMapOf<String, String>()
    val visited = mutableSetOf(root)
    val queue = ArrayDeque(visited)

    while (queue.isNotEmpty()) {
        val component = queue.removeFirst()
        component.dependencies.filterIsInstance<ResolvedDependencyResult>().forEach { dependency ->
            val requested = dependency.requested as? ModuleComponentSelector
            if (
                requested?.group == KOTLIN_GROUP &&
                    requested.module == KOTLIN_STDLIB &&
                    requested.version.isNotEmpty()
            ) {
                // A component can have both a dependency and a constraint on it
                requests.merge(component.id.displayName, requested.version) { first, second ->
                    maxOf(first, second, ::compareVersions)
                }
            }
            if (visited.add(dependency.selected)) {
                queue.add(dependency.selected)
            }
        }
    }

    return requests
}
