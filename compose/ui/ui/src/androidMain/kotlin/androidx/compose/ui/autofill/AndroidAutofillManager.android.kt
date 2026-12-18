/*
 * Copyright 2024 The Android Open Source Project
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

package androidx.compose.ui.autofill

import android.graphics.Rect
import android.os.Build
import android.util.SparseArray
import android.view.View
import android.view.ViewStructure
import android.view.autofill.AutofillId
import android.view.autofill.AutofillValue
import androidx.annotation.RequiresApi
import androidx.collection.MutableIntSet
import androidx.collection.mutableObjectListOf
import androidx.compose.ui.focus.FocusListener
import androidx.compose.ui.focus.FocusTargetModifierNode
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.pointer.PositionCalculator
import androidx.compose.ui.internal.checkPreconditionNotNull
import androidx.compose.ui.isInUserInteractionDisabledSubtree
import androidx.compose.ui.isOccludedByInteractionBarrier
import androidx.compose.ui.node.LayoutNode
import androidx.compose.ui.node.requireSemanticsInfo
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsConfiguration
import androidx.compose.ui.semantics.SemanticsInfo
import androidx.compose.ui.semantics.SemanticsListener
import androidx.compose.ui.semantics.SemanticsOwner
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.SemanticsPropertiesAndroid
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.spatial.RectManager
import androidx.compose.ui.state.ToggleableState
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.util.fastForEach
import androidx.compose.ui.util.fastMaxOf
import androidx.compose.ui.util.fastMinOf
import androidx.compose.ui.util.fastRoundToInt
import androidx.core.util.size
import androidx.core.view.ViewCompat

/**
 * Semantic autofill implementation for Android.
 *
 * @param view The parent compose view.
 */
@RequiresApi(Build.VERSION_CODES.O)
internal class AndroidAutofillManager(
    var platformAutofillManager: PlatformAutofillManager,
    private val semanticsOwner: SemanticsOwner,
    private val view: View,
    private val rectManager: RectManager,
    private val positionCalculator: PositionCalculator,
    private val packageName: String,
) : AutofillManager(), SemanticsListener, FocusListener {
    private var reusableRect = Rect()
    private var rootAutofillId: AutofillId

    init {
        view.importantForAutofill = View.IMPORTANT_FOR_AUTOFILL_YES
        rootAutofillId = checkPreconditionNotNull(ViewCompat.getAutofillId(view)?.toAutofillId())
    }

    override fun commit() {
        platformAutofillManager.commit()
    }

    override fun cancel() {
        platformAutofillManager.cancel()
    }

    override fun onFocusChanged(
        previous: FocusTargetModifierNode?,
        current: FocusTargetModifierNode?,
    ) {
        previous?.requireSemanticsInfo()?.let {
            if (it.semanticsConfiguration?.isAutofillable() == true) {
                platformAutofillManager.notifyViewExited(view, it.semanticsId)
            }
        }
        current?.requireSemanticsInfo()?.let {
            if (it.semanticsConfiguration?.isAutofillable() == true) {
                val semanticsId = it.semanticsId
                rectManager.withRect(semanticsId) { l, t, r, b ->
                    val bounds = Rect()
                    setBoundsInScreen(l, t, r, b, bounds)
                    platformAutofillManager.notifyViewEntered(view, semanticsId, bounds)
                }
            }
        }
    }

    /** Send events to the autofill service in response to semantics changes. */
    override fun onSemanticsChanged(
        semanticsInfo: SemanticsInfo,
        previousSemanticsConfiguration: SemanticsConfiguration?,
    ) {
        val config = semanticsInfo.semanticsConfiguration
        val semanticsId = semanticsInfo.semanticsId

        notifyAutofillManager(config, previousSemanticsConfiguration, semanticsId)

        // Update currentlyDisplayedIDs if relevance to Autocommit has changed.
        val prevRelatedToAutoCommit =
            previousSemanticsConfiguration?.isRelatedToAutoCommit() == true
        val currRelatedToAutoCommit = config?.isRelatedToAutoCommit() == true
        if (prevRelatedToAutoCommit != currRelatedToAutoCommit) {
            if (currRelatedToAutoCommit) {
                currentlyDisplayedIDs.add(semanticsId)
            } else {
                currentlyDisplayedIDs.remove(semanticsId)
            }
        }
    }

    private fun notifyAutofillManager(
        config: SemanticsConfiguration?,
        prevConfig: SemanticsConfiguration?,
        semanticsId: Int,
    ) {
        val previousContentDataType = prevConfig?.getOrNull(SemanticsProperties.ContentDataType)
        val contentDataType = config?.getOrNull(SemanticsProperties.ContentDataType)

        if (contentDataType == ContentDataType.None) {
            if (previousContentDataType != ContentDataType.None) {
                platformAutofillManager.notifyViewVisibilityChanged(view, semanticsId, false)
            }
            // Ignore the rest of the changes, as it is not autofillable anymore.
            return
        }

        if (
            previousContentDataType == ContentDataType.None &&
                contentDataType != ContentDataType.None
        ) {
            platformAutofillManager.notifyViewVisibilityChanged(view, semanticsId, true)
        }

        // Check Input Text.
        val previousText = prevConfig?.getOrNull(SemanticsProperties.InputText)?.text
        val newText = config?.getOrNull(SemanticsProperties.InputText)?.text
        if (previousText !== newText) {
            when {
                previousText == null ->
                    platformAutofillManager.notifyViewVisibilityChanged(view, semanticsId, true)
                newText == null ->
                    platformAutofillManager.notifyViewVisibilityChanged(view, semanticsId, false)
                else -> {
                    if (contentDataType == ContentDataType.Text) {
                        platformAutofillManager.notifyValueChanged(
                            view,
                            semanticsId,
                            AutofillApi26Helper.getAutofillTextValue(newText),
                        )
                    }
                }
            }
        }

        // Check toggle value
        val previousToggleValue = prevConfig?.getOrNull(SemanticsProperties.ToggleableState)
        val newToggleValue = config?.getOrNull(SemanticsProperties.ToggleableState)
        if (previousToggleValue != newToggleValue) {
            when {
                previousToggleValue == null ->
                    platformAutofillManager.notifyViewVisibilityChanged(view, semanticsId, true)

                newToggleValue == null ->
                    platformAutofillManager.notifyViewVisibilityChanged(view, semanticsId, false)

                else -> {
                    if (contentDataType == ContentDataType.Toggle) {
                        val isToggled =
                            when (newToggleValue) {
                                ToggleableState.On -> true
                                ToggleableState.Off -> false
                                else -> null
                            }
                        if (isToggled != null) {
                            platformAutofillManager.notifyValueChanged(
                                view,
                                semanticsId,
                                AutofillApi26Helper.getAutofillToggleValue(isToggled),
                            )
                        }
                    }
                }
            }
        }

        // Check fillable data value
        val previousFillableData = prevConfig?.getOrNull(SemanticsProperties.FillableData)
        val newFillableData = config?.getOrNull(SemanticsProperties.FillableData)
        if (previousFillableData != newFillableData) {
            when {
                previousFillableData == null ->
                    platformAutofillManager.notifyViewVisibilityChanged(view, semanticsId, true)
                newFillableData == null ->
                    platformAutofillManager.notifyViewVisibilityChanged(view, semanticsId, false)
                else -> {
                    platformAutofillManager.notifyValueChanged(
                        view,
                        semanticsId,
                        (newFillableData as AndroidFillableData).autofillValue,
                    )
                }
            }
        }
    }

    /** Populate the structure of the entire view hierarchy when the framework requests it. */
    fun populateViewStructure(rootViewStructure: ViewStructure) {
        val autofillApi = AutofillApi26Helper
        val rootSemanticInfo = semanticsOwner.rootInfo

        // Populate view structure for the root.
        rootViewStructure.populate(rootSemanticInfo, rootAutofillId, packageName, rectManager)

        // We save the semanticInfo and viewStructure of the item in a list. These are always stored
        // as pairs, and we need to cast them back to the required types when we extract them.
        val populateChildren = mutableObjectListOf<Any>(rootSemanticInfo, rootViewStructure)

        @Suppress("Range") // isNotEmpty ensures removeAt is not called with -1.
        while (populateChildren.isNotEmpty()) {

            val parentStructure =
                populateChildren.removeAt(populateChildren.lastIndex) as ViewStructure
            val parentInfo = populateChildren.removeAt(populateChildren.lastIndex) as SemanticsInfo

            parentInfo.childrenInfo.fastForEach { childInfo ->
                if (childInfo.isDeactivated || !childInfo.isAttached || !childInfo.isPlaced) {
                    return@fastForEach
                }

                // TODO(b/378160001): For now we only populate nodes that are relevant for autofill.
                //  Populate the structure for all nodes in the future.
                val semanticsConfigurationChild = childInfo.semanticsConfiguration
                if (semanticsConfigurationChild?.isRelatedToAutofill() != true) {
                    populateChildren.add(childInfo)
                    populateChildren.add(parentStructure)
                    return@fastForEach
                }

                val childIndex = autofillApi.addChildCount(parentStructure, 1)
                val childStructure = autofillApi.newChild(parentStructure, childIndex)
                childStructure.populate(childInfo, rootAutofillId, packageName, rectManager)
                populateChildren.add(childInfo)
                populateChildren.add(childStructure)
            }
        }
    }

    /** When the autofill service provides data, perform autofill using semantic actions. */
    fun performAutofill(values: SparseArray<AutofillValue>) {
        for (index in 0 until values.size) {
            val itemId = values.keyAt(index)
            val value = values[itemId]
            val semanticsInfo = semanticsOwner.getSemanticsInfo(itemId) ?: continue
            val layoutNode = semanticsInfo as? LayoutNode
            if (
                layoutNode != null &&
                    (layoutNode.isInUserInteractionDisabledSubtree() ||
                        layoutNode.isOccludedByInteractionBarrier())
            ) {
                continue
            }
            semanticsInfo.semanticsConfiguration?.let { semanticsConfig ->
                // Try to use the old and deprecated `onAutofillText`
                @Suppress("DEPRECATION")
                val _ =
                    semanticsConfig
                        .getOrNull(SemanticsActions.OnAutofillText)
                        ?.action
                        ?.invoke(AnnotatedString(AutofillApi26Helper.textValue(value).toString()))
                // Try to use the `onFillData` action
                val _ =
                    semanticsConfig
                        .getOrNull(SemanticsActions.OnFillData)
                        ?.action
                        ?.invoke(AndroidFillableData(value))
            }
        }
    }

    // Consider moving the currently displayed IDs to a separate VisibilityManager class. This might
    // be needed by ContentCapture and Accessibility.
    private var currentlyDisplayedIDs = MutableIntSet()

    internal fun requestAutofill(semanticsInfo: SemanticsInfo) {
        rectManager.withRect(semanticsInfo.semanticsId) { left, top, right, bottom ->
            setBoundsInScreen(left, top, right, bottom, reusableRect)
            platformAutofillManager.requestAutofill(view, semanticsInfo.semanticsId, reusableRect)
        }
    }

    /**
     * Converts [RectManager]'s host-view-local bounds to absolute screen coordinates and writes
     * them into [out], as required by [android.view.autofill.AutofillManager.notifyViewEntered] and
     * [android.view.autofill.AutofillManager.requestAutofill].
     */
    private fun setBoundsInScreen(left: Int, top: Int, right: Int, bottom: Int, out: Rect) {
        val l = left.toFloat()
        val t = top.toFloat()
        val r = right.toFloat()
        val b = bottom.toFloat()
        // Map all four corners so scale, skew, and arbitrary rotation on the host view or its
        // ancestors produce the correct axis-aligned bounding box in screen coordinates.
        val topLeft = positionCalculator.localToScreen(Offset(l, t))
        val topRight = positionCalculator.localToScreen(Offset(r, t))
        val bottomLeft = positionCalculator.localToScreen(Offset(l, b))
        val bottomRight = positionCalculator.localToScreen(Offset(r, b))
        out.set(
            fastMinOf(topLeft.x, topRight.x, bottomLeft.x, bottomRight.x).fastRoundToInt(),
            fastMinOf(topLeft.y, topRight.y, bottomLeft.y, bottomRight.y).fastRoundToInt(),
            fastMaxOf(topLeft.x, topRight.x, bottomLeft.x, bottomRight.x).fastRoundToInt(),
            fastMaxOf(topLeft.y, topRight.y, bottomLeft.y, bottomRight.y).fastRoundToInt(),
        )
    }

    internal fun onPostAttach(semanticsInfo: SemanticsInfo) {
        if (semanticsInfo.semanticsConfiguration?.isRelatedToAutoCommit() == true) {
            currentlyDisplayedIDs.add(semanticsInfo.semanticsId)
            // `notifyVisibilityChanged` is called when nodes appear onscreen (and become visible).
            platformAutofillManager.notifyViewVisibilityChanged(
                view,
                semanticsInfo.semanticsId,
                true,
            )
        }
    }

    internal fun onPostLayoutNodeReused(semanticsInfo: SemanticsInfo, previousSemanticsId: Int) {
        if (currentlyDisplayedIDs.remove(previousSemanticsId)) {
            platformAutofillManager.notifyViewVisibilityChanged(view, previousSemanticsId, false)
        }
        if (semanticsInfo.semanticsConfiguration?.isRelatedToAutoCommit() == true) {
            currentlyDisplayedIDs.add(semanticsInfo.semanticsId)
            platformAutofillManager.notifyViewVisibilityChanged(
                view,
                semanticsInfo.semanticsId,
                true,
            )
        }
    }

    internal fun onLayoutNodeDeactivated(semanticsInfo: SemanticsInfo) {
        if (currentlyDisplayedIDs.remove(semanticsInfo.semanticsId)) {
            platformAutofillManager.notifyViewVisibilityChanged(
                view,
                semanticsInfo.semanticsId,
                false,
            )
        }
    }

    internal fun onDetach(semanticsInfo: SemanticsInfo) {
        if (currentlyDisplayedIDs.remove(semanticsInfo.semanticsId)) {
            // `notifyVisibilityChanged` is called when nodes go offscreen (and become invisible
            // to the user).
            platformAutofillManager.notifyViewVisibilityChanged(
                view,
                semanticsInfo.semanticsId,
                false,
            )
        }
    }

    private var pendingAutofillCommit = false

    internal fun onEndApplyChanges() {
        if (currentlyDisplayedIDs.isEmpty() && pendingAutofillCommit) {
            // We call AutofillManager.commit() when no more autofillable components are
            // onscreen.
            platformAutofillManager.commit()
            pendingAutofillCommit = false
        }
        if (currentlyDisplayedIDs.isNotEmpty()) {
            pendingAutofillCommit = true
        }
    }
}

private fun SemanticsConfiguration.isAutofillable(): Boolean {
    if (getOrNull(SemanticsProperties.ContentDataType) == ContentDataType.None) {
        return false
    }
    @Suppress("DEPRECATION")
    return props.contains(SemanticsActions.OnAutofillText) ||
        props.contains(SemanticsActions.OnFillData)
}

private fun SemanticsConfiguration.isRelatedToAutoCommit(): Boolean {
    return props.contains(SemanticsProperties.ContentType)
}

private fun SemanticsConfiguration.isRelatedToAutofill(): Boolean {
    @Suppress("DEPRECATION")
    return props.contains(SemanticsActions.OnAutofillText) ||
        props.contains(SemanticsActions.OnFillData) ||
        props.contains(SemanticsProperties.ContentType) ||
        props.contains(SemanticsProperties.ContentDataType) ||
        props.contains(SemanticsProperties.HintText) ||
        (Build.VERSION.SDK_INT >= 34 &&
            props.contains(SemanticsPropertiesAndroid.CredentialRequest))
}
