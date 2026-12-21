/*
 * Copyright 2021 The Android Open Source Project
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

import androidx.compose.material3.catalog.library.data.UserPreferencesRepository
import androidx.compose.material3.catalog.library.model.Component
import androidx.compose.material3.catalog.library.model.Components
import androidx.compose.material3.catalog.library.model.Example
import androidx.compose.material3.catalog.library.model.Theme
import androidx.compose.material3.catalog.library.ui.component.Component
import androidx.compose.material3.catalog.library.ui.example.Example
import androidx.compose.material3.catalog.library.ui.home.Home
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.navigation.NavHostController
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import kotlinx.coroutines.launch

@Composable
fun NavGraph(initialFavoriteRoute: String?, theme: Theme, onThemeChange: (theme: Theme) -> Unit) {
    val context = LocalContext.current
    val navController = rememberNavController()
    val coroutineScope = rememberCoroutineScope()
    val userPreferencesRepository = remember { UserPreferencesRepository(context) }
    val resolvedInitialFavorite =
        remember(initialFavoriteRoute) { resolveFavoriteRoute(initialFavoriteRoute) }
    var favoriteRoute by rememberSaveable { mutableStateOf(resolvedInitialFavorite?.route()) }

    LaunchedEffect(initialFavoriteRoute, resolvedInitialFavorite) {
        if (initialFavoriteRoute != null && resolvedInitialFavorite == null) {
            userPreferencesRepository.clearFavoriteRouteIfMatches(initialFavoriteRoute)
        }
    }

    NavHost(navController = navController, startDestination = HomeRoute) {
        composable(HomeRoute) {
            Home(
                components = Components,
                theme = theme,
                onThemeChange = onThemeChange,
                onComponentClick = { component -> navController.navigate(component.route()) },
                favorite = favoriteRoute == HomeRoute,
                onFavoriteClick = {
                    favoriteRoute = if (favoriteRoute == HomeRoute) null else HomeRoute
                    coroutineScope.launch {
                        userPreferencesRepository.saveFavoriteRoute(favoriteRoute)
                    }
                },
            )
        }
        composable(
            route = "$ComponentRoute/{$ComponentKeyArgName}",
            arguments = listOf(navArgument(ComponentKeyArgName) { type = NavType.StringType }),
        ) { navBackStackEntry ->
            val componentKey = navBackStackEntry.arguments?.getString(ComponentKeyArgName)
            val component = Components.firstOrNull { component ->
                component.routeKey == componentKey
            }
            if (component == null) {
                LaunchedEffect(componentKey) {
                    if (!navController.popBackStack(HomeRoute, inclusive = false)) {
                        navController.navigate(HomeRoute)
                    }
                }
                return@composable
            }
            val componentRoute = component.route()
            Component(
                component = component,
                theme = theme,
                onThemeChange = onThemeChange,
                onExampleClick = { example -> navController.navigate(example.route(component)) },
                onBackClick = { navController.popBackStack() },
                favorite = favoriteRoute == componentRoute,
                onFavoriteClick = {
                    favoriteRoute = if (favoriteRoute == componentRoute) null else componentRoute
                    coroutineScope.launch {
                        userPreferencesRepository.saveFavoriteRoute(favoriteRoute)
                    }
                },
            )
        }
        composable(
            route = "$ExampleRoute/{$ComponentKeyArgName}/{$ExampleNameArgName}",
            arguments =
                listOf(
                    navArgument(ComponentKeyArgName) { type = NavType.StringType },
                    navArgument(ExampleNameArgName) { type = NavType.StringType },
                ),
        ) { navBackStackEntry ->
            val componentKey = navBackStackEntry.arguments?.getString(ComponentKeyArgName)
            val exampleName = navBackStackEntry.arguments?.getString(ExampleNameArgName)
            val component = Components.firstOrNull { component ->
                component.routeKey == componentKey
            }
            val example =
                component?.examples?.firstOrNull { example -> example.name == exampleName }
            if (component == null || example == null) {
                LaunchedEffect(componentKey, exampleName) {
                    if (!navController.popBackStack(HomeRoute, inclusive = false)) {
                        navController.navigate(HomeRoute)
                    }
                }
                return@composable
            }
            val exampleRoute = example.route(component)
            Example(
                component = component,
                example = example,
                theme = theme,
                onThemeChange = onThemeChange,
                onBackClick = { navController.popBackStack() },
                favorite = favoriteRoute == exampleRoute,
                onFavoriteClick = {
                    favoriteRoute = if (favoriteRoute == exampleRoute) null else exampleRoute
                    coroutineScope.launch {
                        userPreferencesRepository.saveFavoriteRoute(favoriteRoute)
                    }
                },
            )
        }
    }

    var initialLaunch by rememberSaveable { mutableStateOf(true) }
    if (initialLaunch) {
        // Navigate to the favorite route only on initial launch, if there is a valid one saved.
        maybeNavigate(navController, resolvedInitialFavorite)
        initialLaunch = false
    }
}

internal sealed interface FavoriteDestination {
    data object Home : FavoriteDestination

    data class ComponentDestination(val component: Component) : FavoriteDestination

    data class ExampleDestination(val component: Component, val example: Example) :
        FavoriteDestination
}

internal fun FavoriteDestination.route(): String =
    when (this) {
        FavoriteDestination.Home -> HomeRoute
        is FavoriteDestination.ComponentDestination -> component.route()
        is FavoriteDestination.ExampleDestination -> example.route(component)
    }

internal fun resolveFavoriteRoute(
    route: String?,
    components: List<Component> = Components,
): FavoriteDestination? {
    if (route == null) {
        return null
    }
    if (route == HomeRoute) {
        return FavoriteDestination.Home
    }
    val segments = route.split("/")
    return when {
        segments.size == 2 && segments[0] == ComponentRoute -> {
            val componentKey = segments[1]
            components
                .firstOrNull { it.routeKey == componentKey }
                ?.let { FavoriteDestination.ComponentDestination(it) }
        }
        segments.size == 3 && segments[0] == ExampleRoute -> {
            val componentKey = segments[1]
            val exampleName = segments[2]
            val component = components.firstOrNull { it.routeKey == componentKey }
            val example = component?.examples?.firstOrNull { it.name == exampleName }
            if (component != null && example != null) {
                FavoriteDestination.ExampleDestination(component, example)
            } else {
                null
            }
        }
        else -> null
    }
}

private fun maybeNavigate(navController: NavHostController, destination: FavoriteDestination?) {
    when (destination) {
        null,
        FavoriteDestination.Home -> return
        is FavoriteDestination.ComponentDestination -> {
            navController.navigate(destination.component.route())
        }
        is FavoriteDestination.ExampleDestination -> {
            // Navigate to the Component screen first so it's in the back stack as expected.
            navController.navigate(destination.component.route())
            navController.navigate(destination.example.route(destination.component))
        }
    }
}

internal fun Component.route() = "$ComponentRoute/$routeKey"

internal fun Example.route(component: Component) = "$ExampleRoute/${component.routeKey}/$name"

const val Material3Route = "material3"
internal const val HomeRoute = "home"
internal const val ComponentRoute = "component"
internal const val ExampleRoute = "example"
private const val ComponentKeyArgName = "componentKey"
private const val ExampleNameArgName = "exampleName"
