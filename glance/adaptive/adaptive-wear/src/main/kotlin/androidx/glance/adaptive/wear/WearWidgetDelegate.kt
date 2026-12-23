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

package androidx.glance.adaptive.wear

import android.annotation.SuppressLint
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.pm.ResolveInfo
import android.os.Build
import android.util.Log
import androidx.annotation.VisibleForTesting
import androidx.collection.MutableObjectIntMap
import androidx.glance.adaptive.core.GlanceAdaptiveUpdateException
import androidx.glance.adaptive.core.GlanceAdaptiveWidgetDelegate
import androidx.glance.adaptive.core.WidgetInstanceInfo
import androidx.glance.adaptive.core.renderer.TemplateRenderer
import androidx.glance.adaptive.core.selection.GlanceSurface
import androidx.glance.adaptive.core.templates.GlanceAdaptiveTemplate
import androidx.glance.adaptive.wear.renderer.WearTemplateRegistry
import androidx.glance.adaptive.wear.renderer.WearWidgetRenderResult
import androidx.glance.adaptive.wear.selection.WearWidgetSurface
import androidx.glance.wear.AssociateWithGlanceWearWidget
import androidx.glance.wear.GlanceWearWidget
import androidx.glance.wear.GlanceWearWidgetManager
import androidx.glance.wear.GlanceWearWidgetService
import androidx.glance.wear.core.ActiveWearWidgetHandle
import androidx.glance.wear.core.WidgetInstanceId
import java.lang.reflect.InvocationTargetException
import kotlin.coroutines.CoroutineContext
import kotlin.reflect.KClass
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext

/**
 * Wear OS implementation of [GlanceAdaptiveWidgetDelegate].
 *
 * Caches pushed [GlanceAdaptiveTemplate] payloads in [WearAdaptiveStore] and dispatches updates
 * through [GlanceWearWidget.triggerUpdate] and [GlanceWearWidget.triggerUpdateAll].
 */
internal class WearWidgetDelegate
@VisibleForTesting
internal constructor(
    @get:VisibleForTesting internal val context: Context,
    private val fetchActiveWidgetsImpl:
        suspend (KClass<out GlanceWearWidget>) -> List<ActiveWearWidgetHandle>,
    private val triggerUpdateImpl: suspend (GlanceAdaptiveWearWidget, WidgetInstanceId) -> Unit,
    private val triggerUpdateAllImpl: suspend (GlanceAdaptiveWearWidget) -> Unit,
    // TODO(b/599334989): Expose backgroundCoroutineContext on GlanceAdaptiveWidgetManager and
    //  forward it to GlanceWearWidgetManager once aosp/4476275 lands.
    backgroundCoroutineContext: CoroutineContext = Dispatchers.IO,
) : GlanceAdaptiveWidgetDelegate {

    private val backgroundCoroutineContext: CoroutineContext =
        Dispatchers.IO + backgroundCoroutineContext.minusKey(Job)

    constructor(
        context: Context
    ) : this(
        appContext = context.applicationContext ?: context,
        manager = lazyWearWidgetManager(context.applicationContext ?: context),
    )

    private constructor(
        appContext: Context,
        manager: Lazy<GlanceWearWidgetManager>,
    ) : this(
        context = appContext,
        fetchActiveWidgetsImpl = { widgetClass -> manager.value.fetchActiveWidgets(widgetClass) },
        triggerUpdateImpl = { widget, instanceId -> widget.triggerUpdate(appContext, instanceId) },
        triggerUpdateAllImpl = { widget -> widget.triggerUpdateAll(appContext) },
    )

    /**
     * Pushes [currentData] to the [GlanceAdaptiveWearWidget] matching [widgetName].
     *
     * - When [widgetIds] is `null`, caches [currentData] for [widgetName] in [WearAdaptiveStore]
     *   (clearing any older per-instance templates for [widgetName]) and triggers an update across
     *   all active placements via [GlanceWearWidget.triggerUpdateAll].
     * - When [widgetIds] is non-null, resolves the active [WidgetInstanceId]s for [widgetName]
     *   whose [WidgetInstanceId.flattenToString] is in [widgetIds], caches [currentData] for each
     *   matching instance in [WearAdaptiveStore], and calls [GlanceWearWidget.triggerUpdate].
     *   Passing an empty set completes without updating any placements.
     *
     * @throws IllegalArgumentException if [widgetIds] contains a blank identifier, or if
     *   [widgetName] does not identify a single [GlanceAdaptiveWearWidget] in the calling package.
     * @throws IllegalStateException if a discovered [GlanceAdaptiveWearWidget] in the calling
     *   package cannot be instantiated or has an invalid or unreadable `widgetName`.
     * @throws GlanceAdaptiveUpdateException if triggering an update for one or more widget
     *   placements fails.
     */
    // TODO(b/567223794): Revisit push updates strategy.
    @SuppressLint("ListIterator") // Not running inside Compose code.
    override suspend fun pushUpdate(
        widgetName: String,
        currentData: GlanceAdaptiveTemplate,
        widgetIds: Set<String>?,
    ): Unit =
        withContext(backgroundCoroutineContext) {
            if (widgetIds != null) {
                for (widgetId in widgetIds) {
                    require(widgetId.isNotBlank()) {
                        "widgetIds must not contain a blank widgetId, which no widget can have"
                    }
                }
            }

            // Resolved before checking widgetIds.isEmpty() so unknown/duplicate widgetName fails
            // fast even when no instances are targeted.
            val widget = resolveAdaptiveWidget(widgetName)
            if (widgetIds != null && widgetIds.isEmpty()) {
                return@withContext
            }

            if (widgetIds == null) {
                // No target widgetIds specified; store template for widgetName and trigger update
                // for all active instances.
                Log.d(
                    TAG,
                    "No target widgetIds specified; triggering update for all instances of " +
                        widgetName,
                )
                val previousSnapshot =
                    WearAdaptiveStore.putWidgetNameTemplate(widgetName, currentData)
                try {
                    // TODO(b/567223794): Keep delegating to GlanceWearWidget.triggerUpdateAll so
                    // debuggable broadcasts and API <= 37 developer-mode pull updates keep working,
                    // and improve per-instance error isolation (timeouts, non-ContentTooLarge
                    // exceptions, and IAE active-instance checks) inside
                    // GlanceWearWidget.triggerUpdateAll in a follow-up.
                    triggerUpdateAllImpl(widget)
                } catch (e: TimeoutCancellationException) {
                    ensureActive()
                    WearAdaptiveStore.restoreWidgetNameTemplateIfMatches(
                        widgetName,
                        previousSnapshot,
                    )
                    throw broadcastUpdateException(widget, widgetName, e)
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    WearAdaptiveStore.restoreWidgetNameTemplateIfMatches(
                        widgetName,
                        previousSnapshot,
                    )
                    throw broadcastUpdateException(widget, widgetName, e)
                } finally {
                    withContext(NonCancellable) {
                        WearAdaptiveStore.completeWidgetNameBroadcast(widgetName, previousSnapshot)
                    }
                }
                return@withContext
            }

            val activeHandles = fetchActiveWidgetsImpl(widget::class)

            val targetInstanceIds =
                activeHandles
                    .map { it.instanceId }
                    .filterTo(linkedSetOf()) { it.flattenToString() in widgetIds }
            if (targetInstanceIds.isEmpty()) return@withContext

            val failuresByWidgetId = linkedMapOf<String, Throwable>()
            for (instanceId in targetInstanceIds) {
                val previousSnapshot =
                    WearAdaptiveStore.putInstanceTemplate(widgetName, instanceId, currentData)
                try {
                    triggerUpdateImpl(widget, instanceId)
                } catch (e: TimeoutCancellationException) {
                    ensureActive()
                    WearAdaptiveStore.restoreInstanceTemplateIfMatches(
                        widgetName,
                        instanceId,
                        previousSnapshot,
                    )
                    failuresByWidgetId[instanceId.flattenToString()] = e
                } catch (e: CancellationException) {
                    throw e
                } catch (e: IllegalArgumentException) {
                    val stillActive =
                        try {
                            fetchActiveWidgetsImpl(widget::class).any {
                                it.instanceId == instanceId
                            }
                        } catch (timeout: TimeoutCancellationException) {
                            ensureActive()
                            e.addSuppressed(timeout)
                            true
                        } catch (ce: CancellationException) {
                            throw ce
                        } catch (fetchError: Exception) {
                            e.addSuppressed(fetchError)
                            true
                        }
                    if (stillActive) {
                        WearAdaptiveStore.restoreInstanceTemplateIfMatches(
                            widgetName,
                            instanceId,
                            previousSnapshot,
                        )
                        failuresByWidgetId[instanceId.flattenToString()] = e
                    } else {
                        // The instance was removed between fetchActiveWidgetsImpl and
                        // triggerUpdateImpl; treat as unpinned rather than a failed update.
                        WearAdaptiveStore.removeInstance(widgetName, instanceId)
                        Log.i(
                            TAG,
                            "WidgetInstanceId is no longer active when triggering targeted " +
                                "update: $instanceId",
                            e,
                        )
                    }
                } catch (e: Exception) {
                    WearAdaptiveStore.restoreInstanceTemplateIfMatches(
                        widgetName,
                        instanceId,
                        previousSnapshot,
                    )
                    failuresByWidgetId[instanceId.flattenToString()] = e
                }
            }

            if (failuresByWidgetId.isNotEmpty()) {
                val causes = failuresByWidgetId.values.toList()
                val exception =
                    GlanceAdaptiveUpdateException(
                        message =
                            "Error triggering targeted update for instances " +
                                "${failuresByWidgetId.keys} on " +
                                "${widget::class.qualifiedName ?: widget.javaClass.name} " +
                                "(widgetName=$widgetName)",
                        failedWidgetIds = failuresByWidgetId.keys.toSet(),
                        allFailedWidgetIdsKnown = true,
                        cause = causes[0],
                    )
                for (i in 1 until causes.size) {
                    exception.addSuppressed(causes[i])
                }
                throw exception
            }
        }

    /**
     * Returns the active Glance Adaptive widget instances for [widgetName] currently placed on Wear
     * OS surfaces, keyed by [WidgetInstanceId.flattenToString].
     *
     * Multiple placements sharing the same `widgetId` are aggregated into a single
     * [WidgetInstanceInfo], with [WidgetInstanceInfo.placementsPerSurface] counting how many
     * placements exist on each [WearWidgetSurface].
     *
     * @throws IllegalArgumentException if [widgetName] does not identify a single
     *   [GlanceAdaptiveWearWidget] in the calling package.
     * @throws IllegalStateException if a discovered [GlanceAdaptiveWearWidget] in the calling
     *   package cannot be instantiated or has an invalid or unreadable `widgetName`.
     */
    @SuppressLint("ListIterator") // Not running inside Compose code.
    override suspend fun getActiveInstances(widgetName: String): List<WidgetInstanceInfo> =
        withContext(backgroundCoroutineContext) {
            val widget = resolveAdaptiveWidget(widgetName)
            val handles =
                fetchActiveWidgetsImpl(widget::class)
                    .distinct()
                    .sortedWith(compareBy({ it.instanceId.namespace }, { it.instanceId.id }))
            if (handles.isEmpty()) return@withContext emptyList()

            val placementsByWidgetId = LinkedHashMap<String, MutableObjectIntMap<GlanceSurface>>()
            for (handle in handles) {
                val widgetId = handle.instanceId.flattenToString()
                val surface = WearWidgetSurface.fromContainerType(handle.containerType)
                val placements = placementsByWidgetId.getOrPut(widgetId) { MutableObjectIntMap() }
                placements[surface] = placements.getOrDefault(surface, 0) + 1
            }

            placementsByWidgetId.map { (widgetId, placements) ->
                WidgetInstanceInfo(
                    widgetName = widgetName,
                    widgetId = widgetId,
                    placementsPerSurface = placements,
                )
            }
        }

    override fun <T : GlanceAdaptiveTemplate> registerRenderer(
        widgetName: String,
        surface: GlanceSurface,
        templateClass: Class<T>,
        renderer: TemplateRenderer<T>,
    ) {
        require(surface is WearWidgetSurface) {
            "registerRenderer on a Wear GlanceAdaptiveWidgetManager requires a " +
                "WearWidgetSurface, was ${surface.javaClass.name}"
        }
        WearTemplateRegistry.register(
            widgetName = widgetName,
            templateClass = templateClass,
            renderer = { template, wearSurface ->
                val result = renderer.render(template, wearSurface)
                require(result is WearWidgetRenderResult) {
                    "Renderer for $widgetName (${templateClass.name}) on $wearSurface must " +
                        "return a WearWidgetRenderResult, was ${result.javaClass.name}"
                }
                result
            },
            surface = surface,
        )
    }

    override fun <T : GlanceAdaptiveTemplate> unregisterRenderer(
        widgetName: String,
        surface: GlanceSurface,
        templateClass: Class<T>,
    ) {
        require(surface is WearWidgetSurface) {
            "unregisterRenderer on a Wear GlanceAdaptiveWidgetManager requires a " +
                "WearWidgetSurface, was ${surface.javaClass.name}"
        }
        WearTemplateRegistry.unregister(
            widgetName = widgetName,
            templateClass = templateClass,
            surface = surface,
        )
    }

    /**
     * Resolves the single [GlanceAdaptiveWearWidget] instance in the calling package whose
     * [GlanceAdaptiveWearWidget.widgetName] equals [targetWidgetName].
     *
     * @throws IllegalArgumentException if zero or more than one [GlanceAdaptiveWearWidget] class in
     *   the calling package declares [targetWidgetName].
     * @throws IllegalStateException if a discovered [GlanceAdaptiveWearWidget] in the calling
     *   package cannot be instantiated or has an invalid or unreadable `widgetName`.
     */
    @VisibleForTesting
    internal fun resolveAdaptiveWidget(targetWidgetName: String): GlanceAdaptiveWearWidget {
        val widgetsByName = discoverAdaptiveWidgetsByName()
        val matches = widgetsByName[targetWidgetName].orEmpty()
        require(matches.isNotEmpty()) {
            "No GlanceAdaptiveWearWidget in ${context.packageName} declares widgetName " +
                "$targetWidgetName. Check for a typo or a missing <service> declaration."
        }
        require(matches.size == 1) {
            buildString {
                append("widgetName $targetWidgetName must be unique per app, but is declared by ")
                for (i in matches.indices) {
                    if (i > 0) append(", ")
                    append(matches[i].javaClass.name)
                }
            }
        }
        return matches[0]
    }

    @SuppressLint("ListIterator") // Not running inside Compose code.
    private fun discoverAdaptiveWidgetsByName(): Map<String, List<GlanceAdaptiveWearWidget>> {
        val intent =
            Intent(GlanceWearWidgetService.ACTION_BIND_WIDGET_PROVIDER)
                .setPackage(context.packageName)
        val resolveInfos =
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                context.packageManager.queryIntentServices(
                    intent,
                    PackageManager.ResolveInfoFlags.of(0L),
                )
            } else {
                @Suppress("DEPRECATION") context.packageManager.queryIntentServices(intent, 0)
            }

        return resolveInfos
            .mapNotNull { it.resolveAdaptiveWidgetFromService() }
            .distinctBy { (_, widget) -> widget.javaClass.name }
            .groupBy(
                keySelector = { (widgetName, _) -> widgetName },
                valueTransform = { (_, widget) -> widget },
            )
    }

    /**
     * Resolves the `(widgetName, widget)` pair associated with this service [ResolveInfo].
     *
     * For services annotated with [AssociateWithGlanceWearWidget], checks whether the associated
     * class is a [GlanceAdaptiveWearWidget] and instantiates it via its no-argument constructor
     * without instantiating the `Service` subclass. For unannotated services, instantiates the
     * service via its no-argument constructor and reads `service.widget`.
     */
    private fun ResolveInfo.resolveAdaptiveWidgetFromService():
        Pair<String, GlanceAdaptiveWearWidget>? {
        val serviceName = serviceInfo?.name ?: return null
        when (val cached = synchronized(cacheLock) { serviceResolutionsByName[serviceName] }) {
            is CachedServiceResolution.Adaptive ->
                return readWidgetNameOrThrow(cached.widget, cached.widget.javaClass.name) to
                    cached.widget
            CachedServiceResolution.NotAdaptive -> return null
            null -> Unit
        }
        val serviceClass =
            try {
                Class.forName(
                    serviceName,
                    /* initialize = */ false,
                    // Use GlanceWearWidgetService's ClassLoader to load classes from the
                    // calling provider's package rather than Android's system ClassLoader.
                    GlanceWearWidgetService::class.java.classLoader,
                )
            } catch (_: ClassNotFoundException) {
                cacheNotAdaptive(serviceName)
                return null
            } catch (_: LinkageError) {
                cacheNotAdaptive(serviceName)
                return null
            }

        val association = serviceClass.getAnnotation(AssociateWithGlanceWearWidget::class.java)
        if (association != null) {
            val widgetClass = association.value.java
            if (!GlanceAdaptiveWearWidget::class.java.isAssignableFrom(widgetClass)) {
                cacheNotAdaptive(serviceName)
                return null
            }
            val widgetInstance = instantiateNoArgWidget(widgetClass, serviceName)
            val name = readWidgetNameOrThrow(widgetInstance, widgetClass.name)
            return name to cacheAdaptiveWidget(serviceName, widgetInstance)
        }

        val service = maybeGlanceWearWidgetService(serviceClass)
        if (service == null) {
            cacheNotAdaptive(serviceName)
            return null
        }
        val widget =
            try {
                service.widget
            } catch (e: UninitializedPropertyAccessException) {
                Log.w(TAG, "Widget property not initialized for service $serviceName", e)
                cacheNotAdaptive(serviceName)
                return null
            } catch (e: Exception) {
                Log.w(
                    TAG,
                    "Failed to find widget class for service $serviceName via fallback reflection",
                    e,
                )
                cacheNotAdaptive(serviceName)
                return null
            }
        if (widget !is GlanceAdaptiveWearWidget) {
            cacheNotAdaptive(serviceName)
            return null
        }

        val name = readWidgetNameOrThrow(widget, widget.javaClass.name)
        return name to cacheAdaptiveWidget(serviceName, widget)
    }

    companion object {
        private const val TAG = "WearWidgetDelegate"
        private val cacheLock = Any()

        private sealed interface CachedServiceResolution {
            class Adaptive(val widget: GlanceAdaptiveWearWidget) : CachedServiceResolution

            object NotAdaptive : CachedServiceResolution
        }

        /**
         * Cached service resolution results keyed by service class name (including negative entries
         * for non-adaptive services) so repeated lookups skip reflection while
         * [discoverAdaptiveWidgetsByName] builds the `widgetName -> widgets` map strictly from
         * currently enabled services.
         */
        private val serviceResolutionsByName = mutableMapOf<String, CachedServiceResolution>()

        @VisibleForTesting
        internal fun resetForTesting() {
            synchronized(cacheLock) { serviceResolutionsByName.clear() }
        }

        private fun cacheNotAdaptive(serviceName: String) {
            synchronized(cacheLock) {
                if (serviceName !in serviceResolutionsByName) {
                    serviceResolutionsByName[serviceName] = CachedServiceResolution.NotAdaptive
                }
            }
        }

        private fun cacheAdaptiveWidget(
            serviceName: String,
            widget: GlanceAdaptiveWearWidget,
        ): GlanceAdaptiveWearWidget =
            synchronized(cacheLock) {
                val existing = serviceResolutionsByName[serviceName]
                if (existing is CachedServiceResolution.Adaptive) {
                    existing.widget
                } else {
                    serviceResolutionsByName[serviceName] = CachedServiceResolution.Adaptive(widget)
                    widget
                }
            }

        private fun broadcastUpdateException(
            widget: GlanceAdaptiveWearWidget,
            widgetName: String,
            cause: Throwable,
        ): GlanceAdaptiveUpdateException =
            GlanceAdaptiveUpdateException(
                message =
                    "Error triggering update for all instances of " +
                        "${widget::class.qualifiedName ?: widget.javaClass.name} " +
                        "(widgetName=$widgetName)",
                failedWidgetIds = emptySet(),
                allFailedWidgetIdsKnown = false,
                cause = cause,
            )

        private fun lazyWearWidgetManager(context: Context): Lazy<GlanceWearWidgetManager> =
            lazy(LazyThreadSafetyMode.PUBLICATION) { GlanceWearWidgetManager(context) }

        private fun maybeGlanceWearWidgetService(serviceClass: Class<*>): GlanceWearWidgetService? {
            if (!GlanceWearWidgetService::class.java.isAssignableFrom(serviceClass)) return null
            return try {
                val constructor = serviceClass.getDeclaredConstructor()
                constructor.isAccessible = true
                constructor.newInstance() as GlanceWearWidgetService
            } catch (e: InvocationTargetException) {
                val cause = e.targetException ?: e
                if (cause is Error) throw cause
                null
            } catch (_: ReflectiveOperationException) {
                null
            }
        }

        private fun instantiateNoArgWidget(
            widgetClass: Class<*>,
            serviceName: String,
        ): GlanceAdaptiveWearWidget =
            try {
                val constructor = widgetClass.getDeclaredConstructor()
                constructor.isAccessible = true
                constructor.newInstance() as GlanceAdaptiveWearWidget
            } catch (e: InvocationTargetException) {
                val cause = e.targetException ?: e
                if (cause is Error) throw cause
                throw IllegalStateException(
                    cannotInstantiateWidgetMessage(widgetClass, serviceName),
                    cause,
                )
            } catch (e: ReflectiveOperationException) {
                throw IllegalStateException(
                    cannotInstantiateWidgetMessage(widgetClass, serviceName),
                    e,
                )
            }

        private fun cannotInstantiateWidgetMessage(
            widgetClass: Class<*>,
            serviceName: String,
        ): String =
            "Cannot instantiate GlanceAdaptiveWearWidget ${widgetClass.name} (associated with " +
                "service $serviceName). GlanceAdaptiveWearWidget subclasses require a " +
                "no-argument constructor, and their constructor, initializers, and widgetName " +
                "must not throw. Resolve dependencies inside provideTemplate(context, params) " +
                "using context instead of constructor parameters."

        private fun readWidgetNameOrThrow(
            widget: GlanceAdaptiveWearWidget,
            widgetClassName: String,
        ): String {
            val name =
                try {
                    widget.widgetName
                } catch (e: Exception) {
                    throw IllegalStateException(
                        "Failed to read widgetName from GlanceAdaptiveWearWidget $widgetClassName",
                        e,
                    )
                }
            check(name.isNotBlank()) {
                "GlanceAdaptiveWearWidget $widgetClassName must have a non-blank widgetName"
            }
            return name
        }
    }
}
