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

package androidx.compose.material3.catalog.library

import androidx.compose.material3.catalog.library.model.Components
import androidx.compose.material3.catalog.library.model.toRouteKey
import com.google.common.truth.Truth.assertThat
import com.google.common.truth.Truth.assertWithMessage
import org.junit.Test
import org.junit.runner.RunWith
import org.junit.runners.JUnit4

@RunWith(JUnit4::class)
class NavGraphTest {

    @Test
    fun componentRouteKeys_areUniqueAndUrlSafe() {
        val routeKeyPattern = Regex("^[a-z0-9]+(-[a-z0-9]+)*$")
        val seenKeys = mutableSetOf<String>()

        assertThat(Components).isNotEmpty()
        for (component in Components) {
            assertWithMessage("Component '${component.name}' routeKey '${component.routeKey}'")
                .that(component.routeKey)
                .matches(routeKeyPattern.toPattern())
            assertWithMessage(
                    "Duplicate routeKey '${component.routeKey}' for component '${component.name}'"
                )
                .that(seenKeys.add(component.routeKey))
                .isTrue()
        }
    }

    @Test
    fun exampleNames_areUniquePerComponentAndUrlSafe() {
        val unsafeUrlChars = Regex("[/?#%\\s]")

        for (component in Components) {
            val seenExamples = mutableSetOf<String>()
            for (example in component.examples) {
                assertWithMessage(
                        "Example '${example.name}' in '${component.name}' should not be empty"
                    )
                    .that(example.name)
                    .isNotEmpty()
                assertWithMessage(
                        "Example '${example.name}' in '${component.name}' contains URL-unsafe chars"
                    )
                    .that(unsafeUrlChars.containsMatchIn(example.name))
                    .isFalse()
                assertWithMessage(
                        "Duplicate example name '${example.name}' in component '${component.name}'"
                    )
                    .that(seenExamples.add(example.name))
                    .isTrue()
            }
        }
    }

    @Test
    fun resolveFavoriteRoute_home_roundTrips() {
        val resolved = resolveFavoriteRoute(HomeRoute)
        assertThat(resolved).isEqualTo(FavoriteDestination.Home)
        assertThat(resolved?.route()).isEqualTo(HomeRoute)
    }

    @Test
    fun resolveFavoriteRoute_allComponentsAndExamples_roundTrip() {
        for (component in Components) {
            val componentRoute = component.route()
            val resolvedComponent = resolveFavoriteRoute(componentRoute)
            assertWithMessage("Component route '$componentRoute'")
                .that(resolvedComponent)
                .isEqualTo(FavoriteDestination.ComponentDestination(component))
            assertThat(resolvedComponent?.route()).isEqualTo(componentRoute)

            for (example in component.examples) {
                val exampleRoute = example.route(component)
                val resolvedExample = resolveFavoriteRoute(exampleRoute)
                assertWithMessage("Example route '$exampleRoute'")
                    .that(resolvedExample)
                    .isEqualTo(FavoriteDestination.ExampleDestination(component, example))
                assertThat(resolvedExample?.route()).isEqualTo(exampleRoute)
            }
        }
    }

    @Test
    fun resolveFavoriteRoute_legacyNumericAndMalformedRoutes_returnNull() {
        val invalidRoutes =
            listOf(
                null,
                "",
                "   ",
                "unknown",
                "$HomeRoute/extra",
                // Legacy numeric routes from Catalog <= 2.6.0
                "$ComponentRoute/1",
                "$ComponentRoute/33",
                "$ExampleRoute/1/0",
                "$ExampleRoute/33/5",
                "$ExampleRoute/999/0",
                // Unknown component or example keys
                "$ComponentRoute/does-not-exist",
                "$ExampleRoute/does-not-exist/ButtonSample",
                "$ExampleRoute/snackbars/DoesNotExistSample",
                "$ExampleRoute/snackbars/5",
                // Malformed segment counts / extra slashes / query params
                ComponentRoute,
                "$ComponentRoute/",
                "$ComponentRoute/snackbars/extra",
                ExampleRoute,
                "$ExampleRoute/snackbars",
                "$ExampleRoute/snackbars/",
                "$ExampleRoute/snackbars/ScaffoldWithSimpleSnackbar/extra",
                "/$ComponentRoute/snackbars",
                "$ComponentRoute/snackbars?foo=bar",
            )

        for (route in invalidRoutes) {
            assertWithMessage("Expected null for invalid route '$route'")
                .that(resolveFavoriteRoute(route))
                .isNull()
        }
    }

    @Test
    fun toRouteKey_normalizesNames() {
        assertThat("Bottom App Bar".toRouteKey()).isEqualTo("bottom-app-bar")
        assertThat("Pull-to-Refresh Indicator".toRouteKey()).isEqualTo("pull-to-refresh-indicator")
        assertThat("ToggleButtons".toRouteKey()).isEqualTo("togglebuttons")
        assertThat("  Floating   action buttons! ".toRouteKey())
            .isEqualTo("floating-action-buttons")
    }
}
