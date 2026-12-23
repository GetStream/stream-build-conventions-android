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

import org.gradle.api.Project

private const val API_VALIDATOR_PLUGIN = "org.jetbrains.kotlinx.binary-compatibility-validator"
private const val API_CHECK_TASK = "apiCheck"

/**
 * Fails when the module has an API file that nothing checks. The API validator doesn't recognise
 * AGP's built-in Kotlin, and skips such modules without an error.
 */
internal fun Project.requireApiCheck() = afterEvaluate {
    val hasValidator =
        listOf(this, rootProject).any { it.pluginManager.hasPlugin(API_VALIDATOR_PLUGIN) }
    val hasApiFile = file("api").listFiles().orEmpty().any { it.extension == "api" }

    check(!hasValidator || !hasApiFile || !usesBuiltInKotlin() || API_CHECK_TASK in tasks.names) {
        "$path has an API file, but $API_CHECK_TASK doesn't support AGP's built-in Kotlin. Apply " +
            "the org.jetbrains.kotlin.android plugin, and set android.builtInKotlin=false and " +
            "android.newDsl=false in gradle.properties"
    }
}
