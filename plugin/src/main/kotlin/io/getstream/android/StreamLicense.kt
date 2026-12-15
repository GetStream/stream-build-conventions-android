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

/** The license a Stream project is published under. */
enum class StreamLicense(
    internal val pomName: String,
    internal val kotlinHeaderTemplate: String,
    internal val xmlHeaderTemplate: String,
) {
    /** The Stream License, in the repository's LICENSE file. */
    Stream(
        pomName = "Stream License",
        kotlinHeaderTemplate = "license-header.txt",
        xmlHeaderTemplate = "license-header.xml",
    ),

    /** The Apache License, Version 2.0. */
    Apache2(
        pomName = "The Apache License, Version 2.0",
        kotlinHeaderTemplate = "license-header-apache2.txt",
        xmlHeaderTemplate = "license-header-apache2.xml",
    );

    internal fun pomUrl(repositoryName: String): String =
        when (this) {
            Stream -> "https://github.com/GetStream/$repositoryName/blob/main/LICENSE"
            Apache2 -> "https://www.apache.org/licenses/LICENSE-2.0.txt"
        }
}
