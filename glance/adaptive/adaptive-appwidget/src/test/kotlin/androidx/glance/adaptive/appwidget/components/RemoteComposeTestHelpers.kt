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

package androidx.glance.adaptive.appwidget.components

import android.app.PendingIntent
import android.content.Context
import android.content.res.Configuration
import android.graphics.Bitmap
import android.graphics.Canvas
import android.os.Bundle
import android.view.MotionEvent
import android.view.View.MeasureSpec
import androidx.compose.remote.core.CoreDocument
import androidx.compose.remote.core.Operation
import androidx.compose.remote.core.RemoteClock
import androidx.compose.remote.core.operations.layout.CanvasOperations
import androidx.compose.remote.core.operations.layout.Component
import androidx.compose.remote.core.operations.layout.Container
import androidx.compose.remote.core.operations.layout.LayoutComponent
import androidx.compose.remote.core.operations.layout.RootLayoutComponent
import androidx.compose.remote.core.operations.layout.managers.CoreText
import androidx.compose.remote.core.semantics.AccessibleComponent
import androidx.compose.remote.core.semantics.AccessibleComponent.Mode
import androidx.compose.remote.core.semantics.CoreSemantics
import androidx.compose.remote.core.semantics.ScrollableComponent
import androidx.compose.remote.creation.compose.ExperimentalRemoteCreationComposeApi
import androidx.compose.remote.creation.compose.capture.RemoteCapturedDocument
import androidx.compose.remote.creation.compose.capture.RemoteCreationDisplayInfo
import androidx.compose.remote.creation.compose.capture.RemoteDensity
import androidx.compose.remote.creation.compose.capture.captureSingleRemoteDocument
import androidx.compose.remote.creation.compose.layout.RemoteComposable
import androidx.compose.remote.player.core.RemoteDocument
import androidx.compose.remote.player.core.platform.AndroidRemoteContext
import androidx.compose.remote.player.view.RemoteComposePlayer
import androidx.compose.remote.player.view.accessibility.BaseSemanticNodeApplier
import androidx.compose.remote.player.view.accessibility.CoreDocumentAccessibility
import androidx.compose.remote.player.view.accessibility.RemoteComposeDocumentAccessibility
import androidx.compose.runtime.Composable
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntSize
import androidx.glance.adaptive.appwidget.renderer.GlanceAppWidgetProfiles
import androidx.glance.adaptive.core.action.GlanceAdaptiveActionCallback
import com.google.common.truth.Truth.assertThat
import java.io.ByteArrayInputStream
import kotlin.math.roundToInt

/** A public framework `<vector>` drawable standing in for an app-provided vector glyph in tests. */
internal const val TEST_VECTOR_GLYPH: Int = android.R.drawable.ic_lock_power_off

/**
 * Captures [content] with the public `remote-creation-compose` API and plays the serialized wire
 * bytes back at `[widthDp] x [heightDp]` in Robolectric.
 *
 * Production code in `src/main/` relies exclusively on public `remote-creation-compose` APIs (zero
 * restricted `compose.remote` imports). On-device playback happens inside the Android 17+ launcher
 * framework (`RemoteViews(DrawInstructions)`), which does not exist in JVM Robolectric tests, and
 * `compose.remote`'s JVM player/test modules (`remote-player-*`, `remote-core`, `remote-testing`)
 * are all `@RestrictTo(LIBRARY_GROUP)` — so those player/inspection types are confined strictly to
 * `src/test/` here.
 */
@Suppress("RestrictedApiAndroidX")
@OptIn(ExperimentalRemoteCreationComposeApi::class)
internal suspend fun captureAndRender(
    context: Context,
    widthDp: Int,
    heightDp: Int,
    captureContext: Context = context,
    content: @RemoteComposable @Composable () -> Unit,
): RenderedDocument {
    val widthPx = widthDp.dpToPxInt(context)
    val heightPx = heightDp.dpToPxInt(context)
    val captured =
        captureSingleRemoteDocument(
            context = captureContext,
            creationDisplayInfo =
                RemoteCreationDisplayInfo(
                    context = captureContext,
                    size =
                        IntSize(
                            width = widthDp.dpToPxInt(captureContext),
                            height = heightDp.dpToPxInt(captureContext),
                        ),
                ),
            density = RemoteDensity.Host,
            profile = GlanceAppWidgetProfiles.widgetsV7,
            content = content,
        )

    val clock = TestRemoteClock()
    val firedPendingIntents = mutableListOf<PendingIntent>()
    val player =
        RemoteComposePlayer(context).apply {
            setDocument(RemoteDocument(ByteArrayInputStream(captured.bytes), clock))
            setUseChoreographer(false)
            addIdActionListener { id, _ ->
                val index = id - FIRST_PENDING_INTENT_ACTION_ID
                captured.pendingIntents[index]?.let(firedPendingIntents::add)
            }
        }
    player.measure(
        MeasureSpec.makeMeasureSpec(widthPx, MeasureSpec.EXACTLY),
        MeasureSpec.makeMeasureSpec(heightPx, MeasureSpec.EXACTLY),
    )
    player.layout(0, 0, widthPx, heightPx)
    val bitmap = Bitmap.createBitmap(widthPx, heightPx, Bitmap.Config.ARGB_8888)
    player.draw(Canvas(bitmap))

    val coreDocument = player.document.document
    val textContext =
        AndroidRemoteContext().apply {
            useCanvas(Canvas(Bitmap.createBitmap(1, 1, Bitmap.Config.ARGB_8888)))
        }
    RemoteDocument(captured.bytes).document.initializeContext(textContext)

    return RenderedDocument(
        player = player,
        playbackContext = context,
        clock = clock,
        captured = captured,
        document = coreDocument,
        root = checkNotNull(coreDocument.rootLayoutComponent),
        textContext = textContext,
        bitmap = bitmap,
        firedPendingIntents = firedPendingIntents,
    )
}

private const val FIRST_PENDING_INTENT_ACTION_ID: Int = 0x7E000000

internal fun Int.dpToPx(context: Context): Float = this * context.resources.displayMetrics.density

internal fun Int.dpToPxInt(context: Context): Int = dpToPx(context).roundToInt()

internal fun Dp.toPx(context: Context): Float = value * context.resources.displayMetrics.density

internal fun Context.withFontScale(fontScale: Float): Context =
    createConfigurationContext(
        Configuration(resources.configuration).apply { this.fontScale = fontScale }
    )

internal fun Context.withDensityDpi(densityDpi: Int): Context =
    createConfigurationContext(
        Configuration(resources.configuration).apply { this.densityDpi = densityDpi }
    )

/**
 * Controllable [RemoteClock] for Robolectric playback so live-resize tests can advance past
 * `COMPOSITIONAL_MEASURE` visibility/bounds exit animations deterministically.
 */
@Suppress("RestrictedApiAndroidX")
internal class TestRemoteClock(private var currentMillis: Long = 1_000L) :
    RemoteClock by RemoteClock.SYSTEM {
    fun advanceByMillis(deltaMillis: Long) {
        currentMillis += deltaMillis
    }

    override fun millis(): Long = currentMillis

    override fun nanoTime(): Long = currentMillis * 1_000_000L

    override fun snapshot(millis: Long?): RemoteClock.TimeSnapshot =
        RemoteClock.SYSTEM.snapshot(millis ?: currentMillis)
}

@Suppress("RestrictedApiAndroidX")
internal class RenderedDocument(
    private val player: RemoteComposePlayer,
    private val playbackContext: Context,
    private val clock: TestRemoteClock,
    val captured: RemoteCapturedDocument,
    val document: CoreDocument,
    val root: RootLayoutComponent,
    val textContext: AndroidRemoteContext,
    var bitmap: Bitmap,
    private val firedPendingIntents: MutableList<PendingIntent>,
) {
    /**
     * Dispatches a tap (`ACTION_DOWN` followed by `ACTION_UP`) at `[xPx, yPx]` on the underlying
     * [RemoteComposePlayer] and returns the [PendingIntent]s triggered by that tap.
     */
    fun clickAt(xPx: Float, yPx: Float): List<PendingIntent> {
        firedPendingIntents.clear()
        val downTime = clock.millis()
        val down = MotionEvent.obtain(downTime, downTime, MotionEvent.ACTION_DOWN, xPx, yPx, 0)
        val up = MotionEvent.obtain(downTime, downTime + 10L, MotionEvent.ACTION_UP, xPx, yPx, 0)
        try {
            player.dispatchTouchEvent(down)
            player.dispatchTouchEvent(up)
        } finally {
            down.recycle()
            up.recycle()
        }
        return firedPendingIntents.toList()
    }

    /**
     * Measures, lays out, and draws the existing [RemoteComposePlayer] at `[widthDp] x [heightDp]`
     * without re-capturing or re-setting the document, advancing the test clock until compositional
     * resize/visibility animations settle.
     */
    fun resize(widthDp: Int, heightDp: Int): Bitmap {
        val widthPx = widthDp.dpToPxInt(playbackContext)
        val heightPx = heightDp.dpToPxInt(playbackContext)
        val widthSpec = MeasureSpec.makeMeasureSpec(widthPx, MeasureSpec.EXACTLY)
        val heightSpec = MeasureSpec.makeMeasureSpec(heightPx, MeasureSpec.EXACTLY)
        lateinit var resizedBitmap: Bitmap
        // Drive the measure -> layout -> draw loop matching what RemoteComposeView executes across
        // relayout and Choreographer repaint frames (e.g., when ComponentData updates a visibility
        // variable on pass 1 and compositional exit animations settle once the clock advances).
        var passes = 0
        do {
            player.measure(widthSpec, heightSpec)
            player.layout(0, 0, widthPx, heightPx)
            resizedBitmap = Bitmap.createBitmap(widthPx, heightPx, Bitmap.Config.ARGB_8888)
            player.draw(Canvas(resizedBitmap))
            passes++
            val needsMorePasses =
                player.isLayoutRequested || document.needsMeasure() || document.needsRepaint() > 0
            if (needsMorePasses && document.needsRepaint() > 0) {
                clock.advanceByMillis(1_000L)
            }
        } while (needsMorePasses && passes < 6)
        bitmap = resizedBitmap
        return resizedBitmap
    }

    fun firstLayoutChild(): LayoutComponent = root.layoutChildren().first()

    fun texts(): List<String> {
        val result = mutableListOf<String>()
        fun collect(ops: List<Operation>) {
            for (op in ops) {
                if (op is CoreText && !op.isGone) {
                    op.textId?.let { id -> textContext.getText(id)?.let(result::add) }
                }
                if (op is Component && !op.isGone) {
                    collect(op.list)
                }
            }
        }
        collect(root.list)
        return result
    }

    fun allOperations(): List<Operation> {
        val result = mutableListOf<Operation>()
        fun collect(ops: List<Operation>) {
            for (op in ops) {
                if (op is Component && op.isGone) continue
                result.add(op)
                if (op is LayoutComponent) {
                    collect(op.componentModifiers.list)
                }
                if (op is Container) {
                    collect(op.list)
                } else if (op is Component) {
                    collect(op.list)
                } else if (op is CanvasOperations) {
                    collect(op.list)
                }
            }
        }
        collect(root.list)
        return result
    }

    inline fun <reified T : Operation> operationsOfType(): List<T> =
        allOperations().filterIsInstance<T>()

    /** All non-null semantics content descriptions resolved from visible [CoreSemantics] ops. */
    fun semanticsDescriptions(): List<String> =
        operationsOfType<CoreSemantics>().mapNotNull { sem ->
            sem.contentDescriptionId?.let { id -> textContext.getText(id) }
        }

    /** Returns the single visible [CoreText] operation whose resolved text equals [value]. */
    fun coreText(value: String): CoreText =
        operationsOfType<CoreText>().single { op -> op.textId?.let(textContext::getText) == value }

    /** Resolved strings of all visible [CoreText] operations painted with strikethrough. */
    fun struckThroughTexts(): List<String> =
        operationsOfType<CoreText>()
            .filter { it.strikethrough }
            .mapNotNull { op -> op.textId?.let(textContext::getText) }

    /**
     * Whether any visible [CoreSemantics] operation advertises [AccessibleComponent.Role.BUTTON].
     */
    fun hasButtonRole(): Boolean =
        operationsOfType<CoreSemantics>().any { it.role == AccessibleComponent.Role.BUTTON }

    /**
     * Returns the single resolved accessibility node whose [ResolvedA11yNode.text] contains [text].
     */
    fun accessibilityNodeContaining(text: String): ResolvedA11yNode =
        accessibilityNodes().single { it.text?.contains(text) == true }

    /** Whether any resolved accessibility node has [contentDescription] equal to [description]. */
    fun hasAccessibilityDescription(description: String): Boolean =
        accessibilityNodes().any { it.contentDescription?.toString() == description }

    /**
     * Resolves the player's accessibility tree using [CoreDocumentAccessibility] and
     * [BaseSemanticNodeApplier], mirroring `AndroidxRemoteComposeTouchHelper` descendant merging
     * and modifier-order role/text resolution.
     */
    fun accessibilityNodes(): List<ResolvedA11yNode> {
        val docA11y = CoreDocumentAccessibility(document, player)
        val applier = RecordingSemanticNodeApplier()
        val visited = LinkedHashSet<Int>()
        val result = mutableListOf<ResolvedA11yNode>()

        fun populate(id: Int, target: ResolvedA11yNode) {
            val component = docA11y.findComponentById(id) ?: return
            val mergeMode = docA11y.mergeMode(component)
            if (mergeMode == Mode.MERGE) {
                for (childId in docA11y.semanticallyRelevantChildComponents(component, true)) {
                    populate(childId, target)
                }
            }
            applier.applyComponent(
                docA11y,
                target,
                component,
                docA11y.semanticModifiersForComponent(component),
                null,
            )
        }

        fun walk(id: Int) {
            if (!visited.add(id)) return
            val component = docA11y.findComponentById(id) ?: return
            val node = ResolvedA11yNode()
            populate(id, node)
            result.add(node)
            if (docA11y.mergeMode(component) == Mode.SET) {
                for (childId in docA11y.semanticallyRelevantChildComponents(component, false)) {
                    walk(childId)
                }
            }
        }

        val rootComponent =
            docA11y.findComponentById(RemoteComposeDocumentAccessibility.RootId) ?: return result
        val topIds =
            if (docA11y.semanticModifiersForComponent(rootComponent).isNotEmpty()) {
                listOf(RemoteComposeDocumentAccessibility.RootId)
            } else {
                docA11y.semanticallyRelevantChildComponents(rootComponent, false)
            }
        for (id in topIds) {
            walk(id)
        }
        return result
    }
}

internal data class ResolvedA11yNode(
    var text: CharSequence? = null,
    var contentDescription: CharSequence? = null,
    var roleDescription: String? = null,
    var stateDescription: CharSequence? = null,
    var isClickable: Boolean = false,
    var isEnabled: Boolean = true,
)

@Suppress("RestrictedApiAndroidX")
private class RecordingSemanticNodeApplier : BaseSemanticNodeApplier<ResolvedA11yNode>() {
    override fun setBoundsInParentOrScreen(
        nodeInfo: ResolvedA11yNode,
        component: Component,
        parentId: Int?,
    ) = Unit

    override fun setClickable(nodeInfo: ResolvedA11yNode, b: Boolean) {
        nodeInfo.isClickable = b
    }

    override fun setEnabled(nodeInfo: ResolvedA11yNode, b: Boolean) {
        nodeInfo.isEnabled = b
    }

    override fun getStateDescription(nodeInfo: ResolvedA11yNode): CharSequence? =
        nodeInfo.stateDescription

    override fun setStateDescription(nodeInfo: ResolvedA11yNode, charSequence: CharSequence) {
        nodeInfo.stateDescription = charSequence
    }

    override fun setRoleDescription(nodeInfo: ResolvedA11yNode, description: String) {
        nodeInfo.roleDescription = description
    }

    override fun getText(nodeInfo: ResolvedA11yNode): CharSequence? = nodeInfo.text

    override fun setText(nodeInfo: ResolvedA11yNode, charSequence: CharSequence) {
        nodeInfo.text = charSequence
    }

    override fun getContentDescription(nodeInfo: ResolvedA11yNode): CharSequence? =
        nodeInfo.contentDescription

    override fun setContentDescription(nodeInfo: ResolvedA11yNode, charSequence: CharSequence?) {
        nodeInfo.contentDescription = charSequence
    }

    override fun setUniqueId(nodeInfo: ResolvedA11yNode, s: String) = Unit

    override fun applyScrollable(
        nodeInfo: ResolvedA11yNode,
        scrollAxis: ScrollableComponent.ScrollAxisRange,
        scrollDirection: Int,
    ) = Unit

    override fun applyListItem(nodeInfo: ResolvedA11yNode, parentId: Int) = Unit

    override fun addChildren(nodeInfo: ResolvedA11yNode, childIds: MutableList<Int>) = Unit
}

@Suppress("RestrictedApiAndroidX")
internal fun Component.layoutChildren(): List<LayoutComponent> =
    list.filterIsInstance<LayoutComponent>().filter { !it.isGone }

/**
 * Resolved target width after live resize animations, falling back to current
 * [LayoutComponent.width].
 */
@Suppress("RestrictedApiAndroidX")
internal val LayoutComponent.resolvedWidth: Float
    get() = mAnimateMeasure?.target?.w ?: width

/**
 * Resolved target height after live resize animations, falling back to current
 * [LayoutComponent.height].
 */
@Suppress("RestrictedApiAndroidX")
internal val LayoutComponent.resolvedHeight: Float
    get() = mAnimateMeasure?.target?.h ?: height

/** No-op callback shared by RemoteCompose action and component tests. */
@Suppress("RestrictedApiAndroidX")
internal class TestNoOpActionCallback : GlanceAdaptiveActionCallback {
    override suspend fun onAction(
        context: Context,
        widgetName: String,
        widgetId: String?,
        parameters: Bundle,
    ) = Unit
}

private const val UNSET_A11Y_ASSERTION = "<unset>"

/**
 * Asserts the resolved TalkBack properties on a [ResolvedA11yNode]. Omit [state] or
 * [contentDescription] to skip checking that field, or pass `null` to assert it is explicitly null.
 */
internal fun ResolvedA11yNode.assertSemantics(
    clickable: Boolean,
    role: String?,
    state: String? = UNSET_A11Y_ASSERTION,
    contentDescription: String? = UNSET_A11Y_ASSERTION,
    exactText: String? = null,
) {
    assertThat(isClickable).isEqualTo(clickable)
    assertThat(roleDescription).isEqualTo(role)
    if (state !== UNSET_A11Y_ASSERTION) {
        assertThat(stateDescription?.toString()).isEqualTo(state)
    }
    if (contentDescription !== UNSET_A11Y_ASSERTION) {
        assertThat(this.contentDescription?.toString()).isEqualTo(contentDescription)
    }
    if (exactText != null) {
        assertThat(text?.toString()).isEqualTo(exactText)
    }
}
