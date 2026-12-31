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

import javax.inject.Inject
import org.gradle.api.model.ObjectFactory
import org.gradle.api.provider.Property
import org.gradle.kotlin.dsl.property

/** The oldest build setup that apps using the published libraries can have. */
abstract class ConsumerCompatibilityOptions @Inject constructor(objects: ObjectFactory) {
    /**
     * Lowest `compileSdk` an app needs. Written to the published AARs, and no dependency can
     * require a higher one. Required with AGP 9, which otherwise uses the library's own
     * `compileSdk`.
     */
    val minCompileSdk: Property<Int> = objects.property()

    /**
     * Lowest Android Gradle Plugin version an app needs, as `major.minor.patch`. Written to the
     * published AARs, and no dependency can require a higher one. Not enforced when unset.
     */
    val minAgpVersion: Property<String> = objects.property()

    /**
     * Kotlin version the published libraries are built for, as `major.minor.patch`. Sets their
     * language, API and standard library versions, and no dependency can bring a standard library
     * from a newer `major.minor`. Apps can use a Kotlin compiler up to one minor version older.
     * Defaults to the version of the Kotlin Gradle plugin, without a check on dependencies.
     */
    val kotlinVersion: Property<String> = objects.property()
}
