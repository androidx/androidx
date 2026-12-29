/*
 * Copyright 2026 The Android Open Source Project
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *      http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */

package androidx.compose.material3.catalog.library.model

import androidx.compose.material3.catalog.library.util.AdaptiveGuidelinesUrl
import androidx.compose.material3.catalog.library.util.ComponentGuidelinesUrl
import androidx.compose.material3.catalog.library.util.DocsUrl
import androidx.compose.material3.catalog.library.util.GuidelinesUrl
import androidx.compose.material3.catalog.library.util.IssueUrl
import androidx.compose.material3.catalog.library.util.LicensesUrl
import androidx.compose.material3.catalog.library.util.PrivacyUrl
import androidx.compose.material3.catalog.library.util.ReleasesUrl
import androidx.compose.material3.catalog.library.util.SourceUrl
import androidx.compose.material3.catalog.library.util.StyleGuidelinesUrl
import androidx.compose.material3.catalog.library.util.TermsUrl
import com.google.common.truth.Truth.assertThat
import com.google.common.truth.Truth.assertWithMessage
import java.net.URI
import org.junit.Test
import org.junit.runner.RunWith
import org.junit.runners.JUnit4

/**
 * Guards the component, example, and catalog overflow menu links. A blank or malformed URL breaks
 * the "View ..." actions (and used to crash with ActivityNotFoundException), so every link must be
 * a well-formed https URL on its expected host.
 */
@RunWith(JUnit4::class)
class ComponentUrlsTest {

    @Test
    fun guidelinesUrls_pointToMaterial3Site() {
        assertThat(Components).isNotEmpty()
        Components.forEach { component ->
            assertHttpsUrl(
                "${component.name} guidelinesUrl",
                component.guidelinesUrl,
                GuidelinesHost,
            )
        }
    }

    @Test
    fun docsUrls_pointToReferencePages() {
        Components.forEach { component ->
            val url = component.docsUrl
            assertHttpsUrl("${component.name} docsUrl", url, DocsHost)
            assertWithMessage("${component.name}: docsUrl must be under $DocsPrefix: $url")
                .that(url)
                .startsWith(DocsPrefix)
            // package-summary#<lowercase> anchors no longer exist on the generated reference
            // pages; link to the composable/class or subpackage page instead.
            assertWithMessage("${component.name}: docsUrl must not use an anchor: $url")
                .that(url)
                .doesNotContain("#")
        }
    }

    @Test
    fun docsUrls_areUnique() {
        // Catches copy-paste errors, e.g. a component pointing at another component's docs.
        val duplicates =
            Components.groupBy { it.docsUrl }
                .filterValues { it.size > 1 }
                .mapValues { entry -> entry.value.map { it.name } }
        assertWithMessage("Components sharing a docsUrl").that(duplicates).isEmpty()
    }

    @Test
    fun sourceUrls_pointToKotlinFilesOnAndroidxMain() {
        Components.forEach { component ->
            assertSourceUrl("${component.name} sourceUrl", component.sourceUrl)
        }
    }

    @Test
    fun exampleSourceUrls_pointToKotlinFilesOnAndroidxMain() {
        Components.forEach { component ->
            component.examples.forEach { example ->
                assertSourceUrl("${component.name} / ${example.name}", example.sourceUrl)
            }
        }
    }

    @Test
    fun catalogUrlConstants_areValidHttpsUrls() {
        val constants =
            mapOf(
                "GuidelinesUrl" to GuidelinesUrl,
                "AdaptiveGuidelinesUrl" to AdaptiveGuidelinesUrl,
                "ComponentGuidelinesUrl" to ComponentGuidelinesUrl,
                "StyleGuidelinesUrl" to StyleGuidelinesUrl,
                "ReleasesUrl" to ReleasesUrl,
                "DocsUrl" to DocsUrl,
                "SourceUrl" to SourceUrl,
                "IssueUrl" to IssueUrl,
                "TermsUrl" to TermsUrl,
                "PrivacyUrl" to PrivacyUrl,
                "LicensesUrl" to LicensesUrl,
            )
        constants.forEach { (name, url) -> assertHttpsUrl(name, url) }
    }

    private fun assertSourceUrl(label: String, url: String) {
        assertHttpsUrl(label, url, SourceHost)
        assertWithMessage("$label: sourceUrl must be under $SourcePrefix: $url")
            .that(url)
            .startsWith(SourcePrefix)
        assertWithMessage("$label: sourceUrl must point to a .kt file: $url")
            .that(url)
            .endsWith(".kt")
        assertWithMessage("$label: sourceUrl has an empty path segment: $url")
            .that(url.removePrefix("https://"))
            .doesNotContain("//")
    }

    private fun assertHttpsUrl(label: String, url: String, expectedHost: String? = null) {
        assertWithMessage("$label: blank URL").that(url.isNotBlank()).isTrue()
        assertWithMessage("$label: URL contains whitespace: '$url'")
            .that(url.none { it.isWhitespace() })
            .isTrue()
        val uri = URI(url)
        assertWithMessage("$label: scheme of $url").that(uri.scheme).isEqualTo("https")
        if (expectedHost != null) {
            assertWithMessage("$label: host of $url").that(uri.host).isEqualTo(expectedHost)
        } else {
            assertWithMessage("$label: host of $url").that(uri.host).isNotEmpty()
        }
    }

    private companion object {
        const val GuidelinesHost = "m3.material.io"
        const val DocsHost = "developer.android.com"
        const val DocsPrefix =
            "https://developer.android.com/reference/kotlin/androidx/compose/material3/"
        const val SourceHost = "cs.android.com"
        const val SourcePrefix =
            "https://cs.android.com/androidx/platform/frameworks/support/+/" +
                "androidx-main:compose/material3/"
    }
}
