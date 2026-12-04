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

package androidx.compose.integration.hero.socialfeed.implementation

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.staticCompositionLocalOf

/**
 * The root that large apps set up around each piece of their Compose content, before the design
 * system's theme: it provides app-wide services, such as the session, the analytics and logging
 * contexts and feature flags.
 *
 * In a RecyclerView of ComposeViews, each item sets it up when it is bound, while a LazyColumn sets
 * it up once.
 */
@Composable
internal fun AppRoot(services: AppServices, content: @Composable () -> Unit) {
    CompositionLocalProvider(
        LocalSession provides services.session,
        LocalLogger provides services.logger,
        LocalFeatureFlags provides services.featureFlags,
        // Built on every composition, like app roots do, but equal to the previous ones, so that
        // nothing that reads them recomposes.
        LocalAnalyticsContext provides
            AnalyticsContext(screen = "feed", isSponsoredEligible = true),
        LocalDesignSettings provides
            DesignSettings(
                isDark = isSystemInDarkTheme(),
                usesNewColors = services.featureFlags.isEnabled("new_colors"),
            ),
        content = content,
    )
}

/** The app-wide services, created once per feed. */
internal class AppServices {
    val session = Session(userId = 42L)
    val logger = Logger()
    val featureFlags = FeatureFlags(mapOf("new_colors" to false))
}

internal class Session(val userId: Long)

internal class Logger {
    fun log(event: String) = Unit
}

internal class FeatureFlags(private val flags: Map<String, Boolean>) {
    fun isEnabled(name: String) = flags[name] ?: false
}

@Immutable
internal data class AnalyticsContext(val screen: String, val isSponsoredEligible: Boolean)

@Immutable internal data class DesignSettings(val isDark: Boolean, val usesNewColors: Boolean)

internal val LocalSession = staticCompositionLocalOf<Session> { error("AppRoot provides it") }
internal val LocalLogger = staticCompositionLocalOf<Logger> { error("AppRoot provides it") }
internal val LocalFeatureFlags =
    staticCompositionLocalOf<FeatureFlags> { error("AppRoot provides it") }
internal val LocalAnalyticsContext =
    staticCompositionLocalOf<AnalyticsContext> { error("AppRoot provides it") }
internal val LocalDesignSettings =
    staticCompositionLocalOf<DesignSettings> { error("AppRoot provides it") }
