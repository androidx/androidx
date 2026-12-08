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

package androidx.compose.ui.tooling

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Canvas
import android.graphics.DashPathEffect
import android.graphics.Paint
import android.os.Bundle
import android.util.AttributeSet
import android.util.Log
import android.widget.FrameLayout
import androidx.activity.OnBackPressedDispatcher
import androidx.activity.OnBackPressedDispatcherOwner
import androidx.activity.compose.LocalActivityResultRegistryOwner
import androidx.activity.compose.LocalOnBackPressedDispatcherOwner
import androidx.activity.result.ActivityResultRegistry
import androidx.activity.result.ActivityResultRegistryOwner
import androidx.activity.result.contract.ActivityResultContract
import androidx.annotation.VisibleForTesting
import androidx.compose.animation.LocalLookaheadAnimationVisualDebugConfig
import androidx.compose.animation.LookaheadAnimationVisualDebugConfig
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Composition
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.currentComposer
import androidx.compose.runtime.remember
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.runtime.tooling.CompositionGroup
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.ExperimentalMediaQueryApi
import androidx.compose.ui.LocalUiMediaScope
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.layout.LayoutInfo
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalFontFamilyResolver
import androidx.compose.ui.platform.LocalFontLoader
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.platform.ViewRootForTest
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.text.font.createFontFamilyResolver
import androidx.compose.ui.tooling.animation.AnimationSearch
import androidx.compose.ui.tooling.animation.PreviewAnimationClock
import androidx.compose.ui.tooling.data.Group
import androidx.compose.ui.tooling.data.NodeGroup
import androidx.compose.ui.tooling.data.SourceContext
import androidx.compose.ui.tooling.data.SourceLocation
import androidx.compose.ui.tooling.data.UiToolingDataApi
import androidx.compose.ui.tooling.data.asTree
import androidx.compose.ui.tooling.data.makeTree
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.tooling.preview.PreviewParameterProvider
import androidx.compose.ui.tooling.preview.PreviewWrapperProvider
import androidx.compose.ui.unit.IntRect
import androidx.compose.ui.unit.dp
import androidx.core.app.ActivityOptionsCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleRegistry
import androidx.lifecycle.ViewModelStore
import androidx.lifecycle.ViewModelStoreOwner
import androidx.lifecycle.setViewTreeLifecycleOwner
import androidx.lifecycle.setViewTreeViewModelStoreOwner
import androidx.navigationevent.DirectNavigationEventInput
import androidx.navigationevent.NavigationEvent
import androidx.navigationevent.NavigationEvent.Companion.EDGE_LEFT
import androidx.navigationevent.NavigationEvent.Companion.EDGE_NONE
import androidx.navigationevent.NavigationEvent.Companion.EDGE_RIGHT
import androidx.navigationevent.NavigationEventDispatcher
import androidx.navigationevent.NavigationEventDispatcherOwner
import androidx.navigationevent.compose.LocalNavigationEventDispatcherOwner
import androidx.savedstate.SavedStateRegistry
import androidx.savedstate.SavedStateRegistryController
import androidx.savedstate.SavedStateRegistryOwner
import androidx.savedstate.setViewTreeSavedStateRegistryOwner
import java.lang.reflect.Method
import org.jetbrains.annotations.TestOnly

private const val TOOLS_NS_URI = "http://schemas.android.com/tools"
private const val DESIGN_INFO_METHOD = "getDesignInfo"

private const val REMEMBER = "remember"

private val emptyContent: @Composable () -> Unit = @Composable {}

/**
 * Class containing the minimum information needed by the Preview to map components to the source
 * code and render boundaries.
 */
@OptIn(UiToolingDataApi::class)
internal data class ViewInfo(
    val fileName: String,
    val lineNumber: Int,
    val bounds: IntRect,
    val location: SourceLocation?,
    val children: List<ViewInfo>,
    val layoutInfo: Any?,
    val name: String?,
) {
    fun hasBounds(): Boolean = bounds.bottom != 0 && bounds.right != 0

    fun allChildren(): List<ViewInfo> = children + children.flatMap { it.allChildren() }

    override fun toString(): String =
        """($fileName:$lineNumber,
            |bounds=(top=${bounds.top}, left=${bounds.left},
            |location=${location?.let { "(${it.offset}L${it.length}" } ?: "<none>"}
            |bottom=${bounds.bottom}, right=${bounds.right}),
            |childrenCount=${children.size})"""
            .trimMargin()
}

/**
 * View adapter that renders a `@Composable`. The `@Composable` is found by reading the
 * `tools:composableName` attribute that contains the FQN. Additional attributes can be used to
 * customize the behaviour of this view:
 * - `tools:parameterProviderClass`: FQN of the [PreviewParameterProvider] to be instantiated by the
 *   [ComposeViewAdapter] that will be used as source for the `@Composable` parameters.
 * - `tools:parameterProviderIndex`: The index within the [PreviewParameterProvider] of the value to
 *   be used in this particular instance.
 * - `tools:paintBounds`: If true, the component boundaries will be painted. This is only meant for
 *   debugging purposes.
 * - `tools:printViewInfos`: If true, the [ComposeViewAdapter] will log the tree of [ViewInfo] to
 *   logcat for debugging.
 * - `tools:animationClockStartTime`: When set, a [PreviewAnimationClock] will control the
 *   animations in the [ComposeViewAdapter] context.
 * - `tools:device`: The device spec of the preview (e.g. `spec:width=411dp,height=891dp`). Besides
 *   the media query values, it can ask the adapter to expand: with `expand=vertical`, when the
 *   adapter is measured with an unbounded height, it grows vertically so that vertically scrollable
 *   containers display all their content, up to `maxHeight` (e.g. `maxHeight=1200dp`, defaults to
 *   [DEFAULT_EXPAND_MAX_SIZE_PX] pixels). Likewise, with `expand=horizontal`, when measured with an
 *   unbounded width, it grows horizontally up to `maxWidth`. See [parsePreviewExpandSettings]. With
 *   `scrollTo=end` (ignored with `expand=vertical`), the preview is rendered at its normal size
 *   with all its vertically scrollable containers scrolled to their end: after measuring (and
 *   marking any Wear `ScalingLazyListState` initialized so its scroll semantics are exposed before
 *   post-layout callbacks), each container with a [SemanticsProperties.VerticalScrollAxisRange] is
 *   stepped synchronously towards its end via [SemanticsActions.ScrollByOffset] in
 *   [immediateScrollContext], re-measuring and laying out after each step so lazy lists compose
 *   newly visible items. See [parsePreviewScrollTarget].
 */
@Suppress("unused")
@OptIn(UiToolingDataApi::class)
internal class ComposeViewAdapter : FrameLayout {
    private val TAG = "ComposeViewAdapter"

    /** [ComposeView] that will contain the [Composable] to preview. */
    private val composeView = ComposeView(context)

    /**
     * When enabled, generate and cache [ViewInfo] tree that can be inspected by the Preview to map
     * components to source code.
     */
    private var debugViewInfos = false

    /** When enabled, paint the boundaries generated by layout nodes. */
    private var debugPaintBounds = false
    internal var viewInfos: List<ViewInfo> = emptyList()
    internal var designInfoList: List<String> = emptyList()
    private val slotTableRecord = CompositionDataRecord.create()

    /** Simple function name of the Composable being previewed. */
    private var composableName = ""

    /** Whether the current Composable has animations. */
    private var hasAnimations = false

    /**
     * Saved exception from the last composition. Since we can not handle the exception during the
     * composition, we save it and throw it during onLayout, this allows Studio to catch it and
     * display it to the user.
     */
    private val delayedException = ThreadSafeException()

    /**
     * The [Composable] to be rendered in the preview. It is initialized when this adapter is
     * initialized.
     */
    private var previewComposition: @Composable () -> Unit = {}

    /**
     * When true, the adapter will try to look objects that support the call [DESIGN_INFO_METHOD]
     * within the slot table and populate [designInfoList]. Used to support rendering in Studio.
     */
    private var lookForDesignInfoProviders = false

    /**
     * An additional [String] argument that will be passed to objects that support the
     * [DESIGN_INFO_METHOD] call. Meant to be used by studio to as a way to request additional
     * information from the Preview.
     */
    private var designInfoProvidersArgument: String = ""

    /** Callback invoked when onDraw has been called. */
    private var onDraw = {}

    /** Boolean specifying whether to enable animation debugging. */
    private var lookaheadAnimationVisualDebuggingEnabled: Boolean = false

    /** Boolean specifying whether to print animated element keys */
    private var lookaheadAnimationVisualDebuggingKeyLabelEnabled: Boolean = false

    /**
     * Device specification string (e.g. "spec:width=411dp,...") used for media query values and
     * [expandSettings].
     */
    // Keep the list of supported `spec:` parameters in sync with
    // `PreviewDeviceSpec.SUPPORTED_PARAMETERS`.
    private var device: String? = null

    /**
     * Expansion settings read from [device]. When the adapter is measured with an unbounded size
     * along [PreviewExpandSettings.axis] (e.g. LayoutLib V_SCROLL rendering mode), it grows along
     * that axis so scrollable containers display all their content, up to
     * [PreviewExpandSettings.maxSizePx].
     */
    private var expandSettings: PreviewExpandSettings? = null

    /** Whether the device spec asks the adapter to expand vertically. */
    private val isVerticalExpansionEnabled: Boolean
        get() = expandSettings?.axis == PreviewExpandAxis.VERTICAL

    /**
     * Expanded size along [PreviewExpandSettings.axis], in pixels, computed when this adapter is
     * first measured with an [MeasureSpec.UNSPECIFIED] spec along that axis. Reused on subsequent
     * measurements with the same [expandedCrossAxisMeasureSpec] so LayoutLib's repeated
     * `RenderSession.render()` passes keep the same size instead of re-running the binary search or
     * adding the size delta again (Fast Preview re-inflates [ComposeViewAdapter] or calls [init],
     * which resets this to `-1`; in-place recompositions within the same `RenderSession` retain
     * this size). `-1` until the adapter has been expanded.
     */
    private var expandedSizePx: Int = -1

    /**
     * Measure spec along the non-expanded axis for which [expandedSizePx] was computed. If the
     * adapter is later measured with a different cross-axis spec, [expandedSizePx] is invalidated
     * so the expanded size is recomputed for the new cross-axis dimension.
     */
    private var expandedCrossAxisMeasureSpec: Int = 0

    /**
     * Whether the vertically scrollable containers of the preview are scrolled to their end before
     * it is rendered, as asked by `scrollTo=end` in [device]. Always false when expanding
     * vertically, since the containers then display all their content.
     */
    private var isScrollToEndEnabled = false

    /**
     * Adapter dimensions at which [scrollToEnd] last ran for the current composition, or `-1` if it
     * has not run yet. Skipping [scrollToEnd] on subsequent measurements at the same size avoids
     * re-scrolling on every frame in Interactive Preview (which would snap the user's scroll back
     * to the end) while still scrolling to the end if the preview is resized.
     */
    private var lastScrolledToEndWidth: Int = -1
    private var lastScrolledToEndHeight: Int = -1

    private val debugBoundsPaint =
        Paint().apply {
            pathEffect = DashPathEffect(floatArrayOf(5f, 10f, 15f, 20f), 0f)
            style = Paint.Style.STROKE
            color = Color.Red.toArgb()
        }

    private var composition: Composition? = null

    constructor(context: Context, attrs: AttributeSet) : super(context, attrs) {
        init(attrs)
    }

    constructor(
        context: Context,
        attrs: AttributeSet,
        defStyleAttr: Int,
    ) : super(context, attrs, defStyleAttr) {
        init(attrs)
    }

    private val Group.fileName: String
        get() = location?.sourceFile ?: ""

    private val Group.lineNumber: Int
        get() = location?.lineNumber ?: -1

    /** Returns true if this [Group] has no source position information */
    private fun Group.hasNullSourcePosition(): Boolean = fileName.isEmpty() && lineNumber == -1

    /** Returns true if this [Group] has no source position information and no children */
    private fun Group.isNullGroup(): Boolean =
        hasNullSourcePosition() &&
            children.isEmpty() &&
            ((this as? NodeGroup)?.node as? LayoutInfo) == null

    private fun Group.toViewInfo(): ViewInfo {
        val layoutInfo = ((this as? NodeGroup)?.node as? LayoutInfo)

        if (children.size == 1 && hasNullSourcePosition() && layoutInfo == null) {
            // There is no useful information in this intermediate node, remove.
            return children.single().toViewInfo()
        }

        val childrenViewInfo = children.filter { !it.isNullGroup() }.map { it.toViewInfo() }

        // TODO: Use group names instead of indexing once it's supported
        return ViewInfo(
            location?.sourceFile ?: "",
            location?.lineNumber ?: -1,
            box,
            location,
            childrenViewInfo,
            layoutInfo,
            name,
        )
    }

    /** This function is called recursively from [TreeBuilder.mapTree] in Post-Order (LRN). */
    private fun toViewInfoFactory(
        group: CompositionGroup,
        context: SourceContext,
        children: List<ViewInfo>,
        childrenToStitch: List<ViewInfo>?,
    ): ViewInfo {
        var allChildren = children
        if (childrenToStitch != null) {
            allChildren = children + childrenToStitch!!
        }
        return ViewInfo(
            context.location?.sourceFile ?: "",
            context.location?.lineNumber ?: -1,
            context.bounds,
            context.location,
            allChildren,
            group.node as? LayoutInfo,
            context.name,
        )
    }

    /** Processes the recorded slot table and re-generates the [viewInfos] attribute. */
    private fun processViewInfos() {
        viewInfos =
            slotTableRecord.store.makeTree(
                prepareResult = {},
                createNode = ::toViewInfoFactory,
                createResult = { _, out, _ -> out },
            )

        if (debugViewInfos) {
            val debugString = viewInfos.toDebugString()
            Log.d(TAG, debugString)
        }
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        // Only expand when the device spec asks for it and the parent lets us pick our own size
        // along the expanded axis (e.g. LayoutLib V_SCROLL or H_SCROLL rendering modes).
        // EXACTLY/AT_MOST specs are always honored when the adapter has not been expanded.
        val settings = expandSettings
        val axisMeasureSpec =
            when (settings?.axis) {
                PreviewExpandAxis.VERTICAL -> heightMeasureSpec
                PreviewExpandAxis.HORIZONTAL -> widthMeasureSpec
                null -> null
            }
        if (settings == null || axisMeasureSpec == null) {
            super.onMeasure(widthMeasureSpec, heightMeasureSpec)
            scrollToEndIfNeeded { super.onMeasure(widthMeasureSpec, heightMeasureSpec) }
            return
        }
        val axis = settings.axis
        val crossAxisMeasureSpec =
            when (axis) {
                PreviewExpandAxis.VERTICAL -> widthMeasureSpec
                PreviewExpandAxis.HORIZONTAL -> heightMeasureSpec
            }
        // Only invalidate when the expanded axis is measured with UNSPECIFIED (ready to re-expand)
        // or EXACTLY (explicitly constrained). Transient AT_MOST passes — such as LayoutLib's
        // root probe or ViewRootImpl.measureHierarchy() inset by a display cutout prior to relayout
        // — cannot re-expand and must not discard expandedSizePx or recreate the composition.
        if (
            MeasureSpec.getMode(axisMeasureSpec) != MeasureSpec.AT_MOST &&
                expandedCrossAxisMeasureSpec != 0 &&
                crossAxisMeasureSpec != expandedCrossAxisMeasureSpec
        ) {
            expandedSizePx = -1
            expandedCrossAxisMeasureSpec = 0
            recreateComposition()
        }

        // Measures the adapter with the given spec along the expanded axis, and the spec of the
        // parent along the other axis.
        val measureAlongAxis = { spec: Int ->
            when (axis) {
                PreviewExpandAxis.VERTICAL -> super.onMeasure(widthMeasureSpec, spec)
                PreviewExpandAxis.HORIZONTAL -> super.onMeasure(spec, heightMeasureSpec)
            }
        }
        val measureExactly = { size: Int ->
            measureAlongAxis(MeasureSpec.makeMeasureSpec(size, MeasureSpec.EXACTLY))
        }

        if (expandedSizePx < 0 && MeasureSpec.getMode(axisMeasureSpec) == MeasureSpec.UNSPECIFIED) {
            // Pass 1: measure with a finite AT_MOST bound. Passing UNSPECIFIED down to Compose
            // would translate into infinite Constraints which crash scrollable containers (and
            // overflow the Constraints bitfield in Scaffold-like layouts).
            measureAlongAxis(MeasureSpec.makeMeasureSpec(settings.maxSizePx, MeasureSpec.AT_MOST))
            val boundedSize = measuredSize(axis)

            // Pass 2: find the smallest size at which all the scrollable content is visible,
            // leaving the preview freshly composed, measured at that exact size (so root containers
            // using fillMaxSize() do not leave trailing space) and laid out.
            val viewportSize = MeasureSpec.getSize(axisMeasureSpec).coerceIn(0, boundedSize)
            val targetSize =
                findExpandedSize(
                    composeView = composeView,
                    slotTableRecord = slotTableRecord,
                    axis = axis,
                    minSize = viewportSize,
                    maxSize = boundedSize,
                    measureExactly = measureExactly,
                    recreateComposition = ::recreateComposition,
                )
            // Only reachable when expanding horizontally: scrollTo is ignored when expanding
            // vertically.
            scrollToEndIfNeeded { measureExactly(targetSize) }
            expandedSizePx = targetSize
            expandedCrossAxisMeasureSpec = crossAxisMeasureSpec
        } else if (expandedSizePx >= 0) {
            // Once expanded, keep measuring at expandedSizePx even when LayoutLib's
            // RenderSessionImpl.measureLayout probes the root view with EXACTLY before measuring
            // the content root with UNSPECIFIED: returning the same size on both passes prevents
            // calcSize from adding (childSize - rootSize) to the measured screen dimension on
            // every render() call and avoids re-running the binary search.
            measureExactly(expandedSizePx)
            layoutComposeView(composeView)
        } else {
            super.onMeasure(widthMeasureSpec, heightMeasureSpec)
            scrollToEndIfNeeded { super.onMeasure(widthMeasureSpec, heightMeasureSpec) }
            return
        }

        if (expandedSizePx > 0) {
            updateWindowConfigurationBounds(this, measuredWidth, measuredHeight)
            if (MeasureSpec.getMode(axisMeasureSpec) == MeasureSpec.UNSPECIFIED) {
                forceAncestorLayouts(this)
            }
        }
    }

    /** Returns the measured size of the adapter along [axis]. */
    private fun measuredSize(axis: PreviewExpandAxis): Int =
        when (axis) {
            PreviewExpandAxis.VERTICAL -> measuredHeight
            PreviewExpandAxis.HORIZONTAL -> measuredWidth
        }

    /** Disposes the current preview composition and composes it again from scratch. */
    private fun recreateComposition() {
        composeView.disposeComposition()
        if (::clock.isInitialized) {
            clock.dispose()
        }
        (slotTableRecord.store as? MutableSet<*>)?.clear()
        lastScrolledToEndWidth = -1
        lastScrolledToEndHeight = -1
        composeView.setContent(previewComposition)
    }

    /**
     * Runs [scrollToEnd] when [isScrollToEndEnabled] is true and the adapter's measured dimensions
     * have changed since the last scroll-to-end pass for the current composition. See
     * [ComposeViewAdapter].
     */
    private inline fun scrollToEndIfNeeded(crossinline measure: () -> Unit) {
        if (!isScrollToEndEnabled) return
        if (measuredWidth == lastScrolledToEndWidth && measuredHeight == lastScrolledToEndHeight) {
            return
        }
        scrollToEnd(composeView, slotTableRecord, TAG) { measure() }
        lastScrolledToEndWidth = measuredWidth
        lastScrolledToEndHeight = measuredHeight
    }

    override fun onLayout(changed: Boolean, left: Int, top: Int, right: Int, bottom: Int) {
        super.onLayout(changed, left, top, right, bottom)

        // If there was a pending exception then throw it here since Studio will catch it and show
        // it to the user.
        delayedException.throwIfPresent()

        processViewInfos()
        if (composableName.isNotEmpty()) {
            val slotTrees = findAndTrackAnimations()
            if (lookForDesignInfoProviders) {
                findDesignInfoProviders(slotTrees ?: slotTableRecord.store.map { it.asTree() })
            }
        }
    }

    override fun onAttachedToWindow() {
        composeView.rootView.setViewTreeLifecycleOwner(FakeSavedStateRegistryOwner)
        super.onAttachedToWindow()
    }

    /**
     * Finds all animations defined in the Compose tree where the root is the `@Composable` being
     * previewed. Returns the materialized slot trees if animations were attached to [clock], or
     * `null` if no slot trees needed to be built.
     */
    private fun findAndTrackAnimations(): List<Group>? {
        hasAnimations = AnimationSearch.hasAnimations(slotTableRecord.store)
        if (::clock.isInitialized && hasAnimations) {
            val slotTrees = slotTableRecord.store.map { it.asTree() }
            AnimationSearch(::clock).attachAllAnimations(slotTrees)
            return slotTrees
        }
        return null
    }

    /**
     * Find all data objects within the slotTree that can invoke '[DESIGN_INFO_METHOD]', and store
     * their result in [designInfoList].
     */
    private fun findDesignInfoProviders(slotTrees: List<Group>) {
        designInfoList = slotTrees.flatMap { rootGroup ->
            rootGroup
                .findAll { group ->
                    (group.name != REMEMBER && group.hasDesignInfo()) ||
                        group.children.any { child ->
                            child.name == REMEMBER && child.hasDesignInfo()
                        }
                }
                .mapNotNull { group ->
                    // Get the DesignInfoProviders from the group or one of its children
                    group.getDesignInfoOrNull(group.box)
                        ?: group.children.firstNotNullOfOrNull {
                            it.getDesignInfoOrNull(group.box)
                        }
                }
        }
    }

    private fun Group.hasDesignInfo(): Boolean = data.any {
        it?.getDesignInfoMethodOrNull() != null
    }

    private fun Group.getDesignInfoOrNull(box: IntRect): String? = data.firstNotNullOfOrNull {
        it?.invokeGetDesignInfo(box.left, box.top)
    }

    /**
     * Check if the object supports the method call for [DESIGN_INFO_METHOD], which is expected to
     * take two Integer arguments for coordinates and a String for additional encoded arguments that
     * may be provided from Studio.
     */
    private fun Any.getDesignInfoMethodOrNull(): Method? {
        return try {
            javaClass.getDeclaredMethod(
                DESIGN_INFO_METHOD,
                Integer.TYPE,
                Integer.TYPE,
                String::class.java,
            )
        } catch (e: NoSuchMethodException) {
            null
        }
    }

    @Suppress("BanUncheckedReflection")
    private fun Any.invokeGetDesignInfo(x: Int, y: Int): String? {
        return this.getDesignInfoMethodOrNull()?.let { designInfoMethod ->
            try {
                // Workaround for unchecked Method.invoke
                val result = designInfoMethod.invoke(this, x, y, designInfoProvidersArgument)
                (result as String).ifEmpty { null }
            } catch (e: Exception) {
                null
            }
        }
    }

    override fun dispatchDraw(canvas: Canvas) {
        super.dispatchDraw(canvas)

        onDraw()
        if (!debugPaintBounds) {
            return
        }

        viewInfos
            .flatMap { listOf(it) + it.allChildren() }
            .forEach {
                if (it.hasBounds()) {
                    canvas.apply {
                        val pxBounds =
                            android.graphics.Rect(
                                it.bounds.left,
                                it.bounds.top,
                                it.bounds.right,
                                it.bounds.bottom,
                            )
                        drawRect(pxBounds, debugBoundsPaint)
                    }
                }
            }
    }

    /** Clock that controls the animations defined in the context of this [ComposeViewAdapter]. */
    @VisibleForTesting internal lateinit var clock: PreviewAnimationClock

    @get:TestOnly
    internal val clockInitialized: Boolean
        get() = this::clock.isInitialized

    /** Wraps a given [Preview] method and does any necessary setup. */
    @SuppressLint("ConfigurationScreenWidthHeight")
    @OptIn(ExperimentalMediaQueryApi::class)
    @Composable
    private fun WrapPreview(content: @Composable () -> Unit) {
        val windowInfo = LocalWindowInfo.current
        // When expanding, the window is as large as the content along the expanded axis. Media
        // queries see the size of the device screen (or the explicit size in the device spec)
        // instead.
        val configuration = LocalConfiguration.current
        val expandAxis = expandSettings?.axis
        val fallbackWidth =
            configuration.screenWidthDp.takeIf { it > 0 }?.dp ?: DEFAULT_PREVIEW_WIDTH
        val fallbackHeight =
            configuration.screenHeightDp.takeIf { it > 0 }?.dp ?: DEFAULT_PREVIEW_HEIGHT
        val reportDeviceWidth = expandAxis == PreviewExpandAxis.HORIZONTAL
        val reportDeviceHeight = expandAxis == PreviewExpandAxis.VERTICAL
        val previewUiMediaScope =
            remember(
                windowInfo,
                device,
                fallbackWidth,
                fallbackHeight,
                reportDeviceWidth,
                reportDeviceHeight,
            ) {
                createPreviewUiMediaScope(
                    windowInfo,
                    device,
                    fallbackWidth = fallbackWidth,
                    fallbackHeight = fallbackHeight,
                    reportDeviceWidth = reportDeviceWidth,
                    reportDeviceHeight = reportDeviceHeight,
                )
            }
        // When expanding vertically, Wear lists (ScalingLazyColumn, TransformingLazyColumn) would
        // scale and fade the items close to the edges of the now very tall viewport. Wear's
        // LocalReduceMotion disables those transformations so all items render at their natural
        // size. It is not provided with scrollTo=end, which renders the lists at the device size
        // and must show their items transformed at the edges, as on a device.
        val wearReduceMotion = if (isVerticalExpansionEnabled) wearLocalReduceMotion else null
        val previewContent =
            if (wearReduceMotion == null) content
            else
                remember(wearReduceMotion, content) {
                    @Composable {
                        CompositionLocalProvider(wearReduceMotion provides true, content = content)
                    }
                }
        // We need to replace the FontResourceLoader to avoid using ResourcesCompat.
        // ResourcesCompat can not load fonts within Layoutlib and, since Layoutlib always runs
        // the latest version, we do not need it.
        @Suppress("DEPRECATION", "DisallowLookaheadAnimationVisualDebug")
        CompositionLocalProvider(
            LocalFontLoader provides LayoutlibFontResourceLoader(context),
            LocalFontFamilyResolver provides createFontFamilyResolver(context),
            LocalOnBackPressedDispatcherOwner provides FakeOnBackPressedDispatcherOwner,
            LocalNavigationEventDispatcherOwner provides FakeOnBackPressedDispatcherOwner,
            LocalActivityResultRegistryOwner provides FakeActivityResultRegistryOwner,
            LocalUiMediaScope provides previewUiMediaScope,
            LocalLookaheadAnimationVisualDebugConfig provides
                if (lookaheadAnimationVisualDebuggingEnabled) {
                    LookaheadAnimationVisualDebugConfig(
                        showKeyLabels = lookaheadAnimationVisualDebuggingKeyLabelEnabled
                    )
                } else {
                    LocalLookaheadAnimationVisualDebugConfig.current
                },
        ) {
            Inspectable(slotTableRecord, previewContent)
        }
    }

    @SuppressLint("VisibleForTests")
    @Suppress("DEPRECATION")
    @OptIn(ExperimentalComposeUiApi::class)
    @Composable
    private fun InvokeComposableViaReflection(
        className: String,
        methodName: String,
        parameterProvider: Class<out PreviewParameterProvider<*>>?,
        parameterProviderIndex: Int,
        animationClockStartTime: Long,
    ) {
        val composer = currentComposer
        // We need to delay the reflection instantiation of the class until we are in
        // the composable to ensure all the right initialization has happened and the
        // Composable class loads correctly.
        val innerComposable =
            @Composable {
                try {
                    ComposableInvoker.invokeComposable(
                        className,
                        methodName,
                        composer,
                        *getPreviewProviderParameters(parameterProvider, parameterProviderIndex),
                    )
                } catch (t: Throwable) {
                    // If there is an exception, store it for later but do not catch it
                    // so compose can handle it and dispose correctly.
                    var exception: Throwable = t
                    // Find the root cause and use that for the delayedException.
                    while (exception is ReflectiveOperationException) {
                        exception = exception.cause ?: break
                    }
                    delayedException.set(exception)
                    throw t
                }
            }
        if (animationClockStartTime >= 0) {
            // When animation inspection is enabled, i.e. when a valid (non-negative)
            // `animationClockStartTime` is passed, set the Preview Animation Clock.
            // This clock will control the animations defined in this
            // `ComposeViewAdapter` from Android Studio.
            clock =
                PreviewAnimationClock(requestLayout = ::requestLayout) {
                    // Invalidate the descendants of this ComposeViewAdapter's only
                    // grandchild (an AndroidOwner) when setting the clock time to make
                    // sure the Compose Preview will animate when the states are read
                    // inside the draw scope.
                    val composeView = getChildAt(0) as ComposeView
                    (composeView.getChildAt(0) as? ViewRootForTest)?.invalidateDescendants()
                    // Send pending apply notifications to ensure the animation duration
                    // will be read in the correct frame.
                    Snapshot.sendApplyNotifications()
                }
        }

        innerComposable()
    }

    /**
     * Initializes the adapter and populates it with the given [Preview] composable.
     *
     * @param className name of the class containing the preview function
     * @param methodName `@Preview` method name
     * @param parameterProvider [Class] for the [PreviewParameterProvider] to be used as parameter
     *   input for this call. If null, no parameters will be passed to the composable.
     * @param parameterProviderIndex when [parameterProvider] is not null, this index will reference
     *   the element in the [Sequence] to be used as parameter.
     * @param debugPaintBounds if true, the view will paint the boundaries around the layout
     *   elements.
     * @param debugViewInfos if true, it will generate the [ViewInfo] structures and will log it.
     * @param animationClockStartTime if positive, [clock] will be defined and will control the
     *   animations defined in the context of the `@Composable` being previewed.
     * @param lookaheadAnimationVisualDebuggingEnabled Boolean specifying whether to enable
     *   animation debugging.
     * @param lookaheadAnimationVisualDebuggingKeyLabelEnabled Boolean specifying whether to print
     *   animated element keys
     * @param lookForDesignInfoProviders if true, it will try to populate [designInfoList].
     * @param designInfoProvidersArgument String to use as an argument when populating
     *   [designInfoList].
     * @param device preview device specification string (e.g. "spec:width=411dp,..."). Also defines
     *   whether the adapter expands to display all the scrollable content, see
     *   [parsePreviewExpandSettings], and whether the scrollable content is scrolled to its end,
     *   see [parsePreviewScrollTarget].
     * @param onCommit callback invoked after every commit of the preview composable.
     * @param onDraw callback invoked after every draw of the adapter. Only for test use.
     */
    @Suppress("DEPRECATION")
    @OptIn(ExperimentalComposeUiApi::class)
    @VisibleForTesting
    internal fun init(
        className: String,
        methodName: String,
        previewWrapperProvider: Class<out PreviewWrapperProvider>? = null,
        parameterProvider: Class<out PreviewParameterProvider<*>>? = null,
        parameterProviderIndex: Int = 0,
        debugPaintBounds: Boolean = false,
        debugViewInfos: Boolean = false,
        animationClockStartTime: Long = -1,
        lookaheadAnimationVisualDebuggingEnabled: Boolean = false,
        lookaheadAnimationVisualDebuggingKeyLabelEnabled: Boolean = false,
        lookForDesignInfoProviders: Boolean = false,
        designInfoProvidersArgument: String? = null,
        device: String? = null,
        onCommit: () -> Unit = {},
        onDraw: () -> Unit = {},
    ) {
        this.debugPaintBounds = debugPaintBounds
        this.debugViewInfos = debugViewInfos
        this.composableName = methodName
        this.lookForDesignInfoProviders = lookForDesignInfoProviders
        this.designInfoProvidersArgument = designInfoProvidersArgument ?: ""
        this.lookaheadAnimationVisualDebuggingEnabled = lookaheadAnimationVisualDebuggingEnabled
        this.lookaheadAnimationVisualDebuggingKeyLabelEnabled =
            lookaheadAnimationVisualDebuggingKeyLabelEnabled
        this.device = device
        this.onDraw = onDraw
        this.expandSettings = parsePreviewExpandSettings(device, resources.displayMetrics.density)
        this.expandedSizePx = -1
        this.expandedCrossAxisMeasureSpec = 0
        this.lastScrolledToEndWidth = -1
        this.lastScrolledToEndHeight = -1
        // Scrolling would be a no-op when expanding vertically: all the content is visible.
        this.isScrollToEndEnabled =
            when (parsePreviewScrollTarget(device)) {
                PreviewScrollTarget.End -> !isVerticalExpansionEnabled
                null -> false
            }
        previewComposition =
            @Composable {
                SideEffect(onCommit)
                WrapPreview {
                    // The [PreviewWrapperProvider] allows for custom behavior logic to be
                    // applied to the preview content.
                    // If a wrapper class is specified, we instantiate it and call its [Wrap]
                    // function, passing the composable function as the content. This enables
                    // features like Remote Compose, custom theme injection, or specialized
                    // layout containers.
                    instantiatePreviewWrapperProvider(previewWrapperProvider)
                        .Wrap(
                            @Composable {
                                InvokeComposableViaReflection(
                                    className,
                                    methodName,
                                    parameterProvider,
                                    parameterProviderIndex,
                                    animationClockStartTime,
                                )
                            }
                        )
                }
            }
        composeView.setContent(previewComposition)
        invalidate()
    }

    /** Disposes the Compose elements allocated during [init] */
    internal fun dispose() {
        composeView.disposeComposition()
        if (::clock.isInitialized) {
            clock.dispose()
        }
        expandedSizePx = -1
        expandedCrossAxisMeasureSpec = 0
        lastScrolledToEndWidth = -1
        lastScrolledToEndHeight = -1
        FakeSavedStateRegistryOwner.lifecycleRegistry.currentState = Lifecycle.State.DESTROYED
        FakeViewModelStoreOwner.viewModelStore.clear()
    }

    /**
     * Returns whether this `@Composable` has animations. This allows Android Studio to decide if
     * the Animation Inspector icon should be displayed for this preview. The reason for using a
     * method instead of the property directly is we use Java reflection to call it from Android
     * Studio, and to find the property we'd need to filter the method names using `contains`
     * instead of `equals`.
     */
    fun hasAnimations() = hasAnimations

    private fun init(attrs: AttributeSet) {
        // ComposeView and lifecycle initialization
        setViewTreeLifecycleOwner(FakeSavedStateRegistryOwner)
        setViewTreeSavedStateRegistryOwner(FakeSavedStateRegistryOwner)
        setViewTreeViewModelStoreOwner(FakeViewModelStoreOwner)
        addView(composeView)

        val composableName = attrs.getAttributeValue(TOOLS_NS_URI, "composableName") ?: return
        val className = composableName.substringBeforeLast('.')
        val methodName = composableName.substringAfterLast('.')

        val previewWrapperProviderClass =
            attrs
                .getAttributeValue(TOOLS_NS_URI, "previewWrapperProviderClass")
                ?.asPreviewWrapperProviderClass()

        val parameterProviderIndex =
            attrs.getAttributeIntValue(TOOLS_NS_URI, "parameterProviderIndex", 0)
        val parameterProviderClass =
            attrs
                .getAttributeValue(TOOLS_NS_URI, "parameterProviderClass")
                ?.asPreviewProviderClass()

        val animationClockStartTime =
            try {
                attrs.getAttributeValue(TOOLS_NS_URI, "animationClockStartTime").toLong()
            } catch (e: Exception) {
                -1L
            }

        val lookaheadAnimationVisualDebuggingEnabled =
            try {
                attrs
                    .getAttributeValue(TOOLS_NS_URI, "lookaheadAnimationVisualDebuggingEnabled")
                    .toBoolean()
            } catch (e: Exception) {
                false
            }

        val lookaheadAnimationVisualDebuggingKeyLabelEnabled =
            try {
                attrs
                    .getAttributeValue(
                        TOOLS_NS_URI,
                        "lookaheadAnimationVisualDebuggingKeyLabelEnabled",
                    )
                    .toBoolean()
            } catch (e: Exception) {
                false
            }

        init(
            className = className,
            methodName = methodName,
            previewWrapperProvider = previewWrapperProviderClass,
            parameterProvider = parameterProviderClass,
            parameterProviderIndex = parameterProviderIndex,
            debugPaintBounds =
                attrs.getAttributeBooleanValue(TOOLS_NS_URI, "paintBounds", debugPaintBounds),
            debugViewInfos =
                attrs.getAttributeBooleanValue(TOOLS_NS_URI, "printViewInfos", debugViewInfos),
            animationClockStartTime = animationClockStartTime,
            lookaheadAnimationVisualDebuggingEnabled = lookaheadAnimationVisualDebuggingEnabled,
            lookaheadAnimationVisualDebuggingKeyLabelEnabled =
                lookaheadAnimationVisualDebuggingKeyLabelEnabled,
            lookForDesignInfoProviders =
                attrs.getAttributeBooleanValue(
                    TOOLS_NS_URI,
                    "findDesignInfoProviders",
                    lookForDesignInfoProviders,
                ),
            designInfoProvidersArgument =
                attrs.getAttributeValue(TOOLS_NS_URI, "designInfoProvidersArgument"),
            device = attrs.getAttributeValue(TOOLS_NS_URI, "device"),
        )
    }

    @SuppressLint("VisibleForTests")
    private val FakeSavedStateRegistryOwner =
        object : SavedStateRegistryOwner {
            val lifecycleRegistry = LifecycleRegistry.createUnsafe(this)
            private val controller =
                SavedStateRegistryController.create(this).apply { performRestore(Bundle()) }

            init {
                lifecycleRegistry.currentState = Lifecycle.State.RESUMED
            }

            override val savedStateRegistry: SavedStateRegistry
                get() = controller.savedStateRegistry

            override val lifecycle: LifecycleRegistry
                get() = lifecycleRegistry
        }

    private val FakeViewModelStoreOwner =
        object : ViewModelStoreOwner {
            private val vmStore = ViewModelStore()

            override val viewModelStore = vmStore
        }

    private val FakeOnBackPressedDispatcherOwner =
        object : OnBackPressedDispatcherOwner, NavigationEventDispatcherOwner {

            override val onBackPressedDispatcher = OnBackPressedDispatcher()

            override val navigationEventDispatcher =
                NavigationEventDispatcher(
                    onBackCompletedFallback = { onBackPressedDispatcher.onBackPressed() }
                )

            private val directNavigationEventInput: DirectNavigationEventInput by lazy {
                DirectNavigationEventInput().also { input ->
                    navigationEventDispatcher.addInput(input)
                }
            }

            override val lifecycle: LifecycleRegistry
                get() = FakeSavedStateRegistryOwner.lifecycleRegistry

            /**
             * Checks if back navigation is possible.
             *
             * @return `true` if back navigation can be performed, `false` otherwise
             */
            fun canBackPress(): Boolean {
                val history = navigationEventDispatcher.history.value
                return history.currentIndex > 0
            }

            /**
             * Starts back navigation.
             *
             * @param edge string describing the edge used for back navigation:
             *     - `"EDGE_LEFT"`: indicates the navigation gesture originates from the left edge
             *       of the screen, see [EDGE_LEFT]
             *     - `"EDGE_RIGHT"`: indicates the navigation gesture originates from the right edge
             *       of the screen, see [EDGE_RIGHT]
             *     - any other value: indicates the navigation event was not caused by an edge
             *       swipe, such as a 3-button navigation press or a hardware back button event, see
             *       [EDGE_NONE]
             */
            fun onBackPressStarted(edge: String) {
                directNavigationEventInput.backStarted(
                    NavigationEvent(getNavigationEdgeFromString(edge))
                )
            }

            /**
             * Sets the progress of back navigation.
             *
             * @param progress progress of back navigation
             * @param edge string describing the edge used for back navigation:
             *     - `"EDGE_LEFT"`: indicates the navigation gesture originates from the left edge
             *       of the screen, see [EDGE_LEFT]
             *     - `"EDGE_RIGHT"`: indicates the navigation gesture originates from the right edge
             *       of the screen, see [EDGE_RIGHT]
             *     - any other value: indicates the navigation event was not caused by an edge
             *       swipe, such as a 3-button navigation press or a hardware back button event, see
             *       [EDGE_NONE]
             */
            fun onBackPressProgress(progress: Float, edge: String) {
                directNavigationEventInput.backProgressed(
                    NavigationEvent(getNavigationEdgeFromString(edge), progress)
                )
            }

            /** Performs back navigation. */
            fun onBackPressCompleted() {
                directNavigationEventInput.backCompleted()
            }

            /** Cancels back navigation progress. */
            fun onBackPressCancelled() {
                directNavigationEventInput.backCancelled()
            }

            /**
             * Checks if forward navigation is possible.
             *
             * @return `true` if forward navigation can be performed, `false` otherwise
             */
            fun canForwardPress(): Boolean {
                val history = navigationEventDispatcher.history.value
                return history.currentIndex >= 0 &&
                    history.currentIndex < history.mergedHistory.size - 1
            }

            /**
             * Starts forward navigation.
             *
             * @param edge string describing the edge used for forward navigation:
             *     - `"EDGE_LEFT"`: indicates the navigation gesture originates from the left edge
             *       of the screen, see [EDGE_LEFT]
             *     - `"EDGE_RIGHT"`: indicates the navigation gesture originates from the right edge
             *       of the screen, see [EDGE_RIGHT]
             *     - any other value: indicates the navigation event was not caused by an edge
             *       swipe, such as a 3-button navigation press or a hardware back button event, see
             *       [EDGE_NONE]
             */
            fun onForwardPressStarted(edge: String) {
                directNavigationEventInput.forwardStarted(
                    NavigationEvent(getNavigationEdgeFromString(edge))
                )
            }

            /**
             * Sets the progress of forward navigation.
             *
             * @param progress progress of forward navigation
             * @param edge string describing the edge used for forward navigation:
             *     - `"EDGE_LEFT"`: indicates the navigation gesture originates from the left edge
             *       of the screen, see [EDGE_LEFT]
             *     - `"EDGE_RIGHT"`: indicates the navigation gesture originates from the right edge
             *       of the screen, see [EDGE_RIGHT]
             *     - any other value: indicates the navigation event was not caused by an edge
             *       swipe, such as a 3-button navigation press or a hardware back button event, see
             *       [EDGE_NONE]
             */
            fun onForwardPressProgress(progress: Float, edge: String) {
                directNavigationEventInput.forwardProgressed(
                    NavigationEvent(getNavigationEdgeFromString(edge), progress)
                )
            }

            /** Performs forward navigation. */
            fun onForwardPressCompleted() {
                directNavigationEventInput.forwardCompleted()
            }

            /** Cancels forward navigation progress. */
            fun onForwardPressCancelled() {
                directNavigationEventInput.forwardCancelled()
            }

            fun getHistory(): List<Any> {
                return navigationEventDispatcher.history.value.mergedHistory
            }

            fun getCurrentIndex(): Int {
                return navigationEventDispatcher.history.value.currentIndex
            }

            /**
             * Pops the back stack until reaching the specified [navigationState] in history.
             *
             * @param navigationState the target state in history to navigate back to
             * @return `true` if navigation was performed to reach [navigationState], `false`
             *   otherwise
             */
            fun backToState(navigationState: Any): Boolean {
                val history = navigationEventDispatcher.history.value
                if (history.currentIndex <= 0) return false

                // mergedHistory contains past (0 until currentIndex), current (currentIndex), and
                // forward (currentIndex + 1 until size) states. We only search the back stack
                // (past states) to ensure we do not match the active state or future/forward
                // states.
                val backStack = history.mergedHistory.take(history.currentIndex)
                val targetIndex =
                    backStack.indexOfFirst { it === navigationState }.takeIf { it >= 0 }
                        ?: backStack.lastIndexOf(navigationState)

                if (targetIndex < 0) {
                    return false
                }

                val maxSteps = history.currentIndex - targetIndex
                repeat(maxSteps) {
                    // Stop if we have reached the root or back navigation is no longer possible
                    // to prevent popping past the root and triggering the fallback dispatcher.
                    if (!canBackPress()) {
                        return true
                    }
                    onBackPressCompleted()
                    // Stop early if a multi-pop back press already reached or passed the target
                    // index.
                    if (navigationEventDispatcher.history.value.currentIndex <= targetIndex) {
                        return true
                    }
                }
                return true
            }

            private fun getNavigationEdgeFromString(edge: String): Int =
                when (edge) {
                    "EDGE_LEFT" -> EDGE_LEFT
                    "EDGE_RIGHT" -> EDGE_RIGHT
                    else -> EDGE_NONE
                }
        }

    private val FakeActivityResultRegistryOwner =
        object : ActivityResultRegistryOwner {
            override val activityResultRegistry =
                object : ActivityResultRegistry() {
                    override fun <I : Any?, O : Any?> onLaunch(
                        requestCode: Int,
                        contract: ActivityResultContract<I, O>,
                        input: I,
                        options: ActivityOptionsCompat?,
                    ) {
                        throw IllegalStateException("Calling launch() is not supported in Preview")
                    }
                }
        }
}
