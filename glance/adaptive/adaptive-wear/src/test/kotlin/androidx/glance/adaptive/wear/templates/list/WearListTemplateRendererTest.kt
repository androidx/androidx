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

package androidx.glance.adaptive.wear.templates.list

import android.app.Activity
import android.content.Context
import android.graphics.Color as AndroidColor
import android.os.Bundle
import androidx.collection.intListOf
import androidx.compose.remote.core.CoreDocument
import androidx.compose.remote.core.Operation
import androidx.compose.remote.core.RemoteComposeBuffer
import androidx.compose.remote.core.operations.ColorConstant
import androidx.compose.remote.core.operations.ColorTheme
import androidx.compose.remote.core.operations.layout.CanvasOperations
import androidx.compose.remote.core.operations.layout.ClickHandler
import androidx.compose.remote.core.operations.layout.Component
import androidx.compose.remote.core.operations.layout.Container
import androidx.compose.remote.core.operations.layout.managers.CoreText
import androidx.compose.remote.core.operations.layout.managers.TextLayout
import androidx.compose.remote.core.operations.layout.modifiers.BorderModifierOperation
import androidx.compose.remote.core.operations.layout.modifiers.ComponentModifiers
import androidx.compose.remote.core.operations.layout.modifiers.PaddingModifierOperation
import androidx.compose.remote.core.semantics.AccessibleComponent.Mode
import androidx.compose.remote.core.semantics.AccessibleComponent.Role
import androidx.compose.remote.core.semantics.CoreSemantics
import androidx.compose.remote.creation.compose.capture.RemoteCapturedDocument
import androidx.compose.remote.creation.compose.capture.captureSingleRemoteDocument
import androidx.compose.remote.creation.compose.capture.toCoreProfile
import androidx.compose.runtime.CompositionLocalProvider
import androidx.glance.adaptive.core.action.GlanceAdaptiveAction
import androidx.glance.adaptive.core.action.GlanceAdaptiveActionCallback
import androidx.glance.adaptive.core.renderer.templateRenderer
import androidx.glance.adaptive.core.selection.GlanceSurfaceSize
import androidx.glance.adaptive.core.slots.Badge
import androidx.glance.adaptive.core.slots.Icon
import androidx.glance.adaptive.core.slots.ListItem
import androidx.glance.adaptive.core.slots.TemplateText
import androidx.glance.adaptive.core.templates.TemplateIcon
import androidx.glance.adaptive.core.templates.list.ListItemStyle
import androidx.glance.adaptive.core.templates.list.ListTemplate
import androidx.glance.adaptive.core.templates.list.listTemplate
import androidx.glance.adaptive.wear.action.LocalWearWidgetActionContext
import androidx.glance.adaptive.wear.action.WearWidgetActionContext
import androidx.glance.adaptive.wear.renderer.WearWidgetRenderOutput
import androidx.glance.adaptive.wear.selection.WearWidgetSurface
import androidx.glance.wear.GlanceWearProfiles
import androidx.test.core.app.ApplicationProvider
import com.google.common.truth.Truth.assertThat
import java.io.ByteArrayInputStream
import kotlinx.coroutines.test.runTest
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

@Config(sdk = [Config.TARGET_SDK])
@RunWith(RobolectricTestRunner::class)
@Suppress("RestrictedApi", "RestrictedApiAndroidX")
class WearListTemplateRendererTest {

    private val context: Context = ApplicationProvider.getApplicationContext()

    private val templateRenderer = templateRenderer(WearListSizeSelector, WearListTemplateRenderer)

    @Test
    fun render_returnsWearWidgetRenderOutputWithoutComposing() {
        val template = buildCalendarTemplate()
        val surface = WearWidgetSurface.LARGE.withDimensions(GlanceSurfaceSize(212, 124))
        val output =
            WearListTemplateRenderer.render(
                template,
                WearListSizeSelector.select(template, surface),
                surface,
            )

        assertThat(output).isInstanceOf(WearWidgetRenderOutput::class.java)
        assertThat(output.background).isNull()
    }

    @Test
    fun render_smallSurface_hidesHeaderPrefixesCompactTitleAndSkipsDividers() = runTest {
        val template = buildCalendarTemplate()
        val surface = WearWidgetSurface.SMALL.withDimensions(GlanceSurfaceSize(212, 64))

        val captured = captureWearDocument(template, surface)
        val document = captured.toCoreDocument()

        assertThat(document.mTextData.values).doesNotContain("Oct 6, TUE")
        assertThat(document.mTextData.values).contains("10/6 \u00B7 Widget Weekly Sync")
        assertThat(document.mTextData.values).contains("10:30 - 11:30")
        assertThat(document.mTextData.values).contains("Now")
        assertThat(document.mTextData.values).doesNotContain("Design Review")
        assertThat(captured.launchedLabels()).containsExactly("open_sync")
    }

    @Test
    fun render_largeSurfaceWithHeader_emitsHeaderPrimaryActionAndFirstContentItem() = runTest {
        val template = buildCalendarTemplate()
        val surface = WearWidgetSurface.LARGE.withDimensions(GlanceSurfaceSize(212, 124))

        val captured = captureWearDocument(template, surface)
        val document = captured.toCoreDocument()

        assertThat(document.mTextData.values).contains("Oct 6, TUE")
        assertThat(document.mTextData.values).contains("Widget Weekly Sync")
        assertThat(document.mTextData.values).contains("10:30 - 11:30")
        assertThat(document.mTextData.values).contains("Now")
        assertThat(document.mTextData.values).doesNotContain("Design Review")
        assertThat(captured.launchedLabels()).containsExactly("create_event", "open_sync").inOrder()
    }

    @Test
    fun render_largeSurfaceWithAdaptiveActions_placesFirstActionInHeader() = runTest {
        val template = listTemplate {
            title { text("Tasks") }
            actions {
                action(TemplateIcon.fromResource(TEST_GLYPH), "Add task") {
                    onClick(launchAction("add_task"))
                }
                action(TemplateIcon.fromResource(TEST_GLYPH), "Voice note") {
                    onClick(launchAction("voice_note"))
                }
            }
            items {
                checkboxItem("Buy milk", isChecked = false) { onClick(launchAction("toggle_milk")) }
                checkboxItem("Ship CL", isChecked = true) { onClick(launchAction("toggle_cl")) }
            }
        }
        val surface = WearWidgetSurface.LARGE.withDimensions(GlanceSurfaceSize(212, 124))

        val captured = captureWearDocument(template, surface)
        val document = captured.toCoreDocument()

        assertThat(document.mTextData.values).contains("Tasks")
        assertThat(document.mTextData.values).contains("Buy milk")
        assertThat(document.mTextData.values).doesNotContain("Ship CL")
        assertThat(captured.launchedLabels()).containsExactly("add_task", "toggle_milk").inOrder()
    }

    @Test
    fun render_largeSurfaceWithoutHeader_rendersUpToTwoCheckboxAndCompactRows() = runTest {
        val template = listTemplate {
            items {
                checkboxItem("Buy milk", isChecked = true) { onClick(launchAction("toggle_milk")) }
                item("Call dentist") {
                    subtitle("2:00 PM")
                    style(ListItemStyle.Outlined)
                    leadingIcon(TemplateIcon.fromResource(TEST_GLYPH))
                    trailingIcon(TemplateIcon.fromResource(TEST_GLYPH))
                    onClick(launchAction("open_dentist"))
                }
                item("Hidden third item") { onClick(launchAction("hidden")) }
            }
        }
        val surface = WearWidgetSurface.LARGE.withDimensions(GlanceSurfaceSize(212, 124))

        val captured = captureWearDocument(template, surface)
        val document = captured.toCoreDocument()

        assertThat(document.mTextData.values).contains("Buy milk")
        assertThat(document.mTextData.values).contains("Call dentist")
        assertThat(document.mTextData.values).contains("2:00 PM")
        assertThat(document.mTextData.values).doesNotContain("Hidden third item")
        assertThat(captured.launchedLabels())
            .containsExactly("toggle_milk", "open_dentist")
            .inOrder()
    }

    @Test
    fun render_detailCardBodyAndChecklist_capturesCleanlyAcrossStyles() = runTest {
        val bodyTemplate = listTemplate {
            title { text("Notes") }
            items {
                detailCard("Packing list") {
                    body("Passport, charger, watch band")
                    style(ListItemStyle.Neutral)
                    onClick(launchAction("open_packing"))
                }
            }
        }
        val checklistTemplate = listTemplate {
            title { text("Groceries") }
            items {
                detailCard("Market run") {
                    style(ListItemStyle.Uncontained)
                    checklist {
                        item("Apples", isChecked = true)
                        item("Bread", isChecked = false)
                        item("Coffee", isChecked = false)
                    }
                    onClick(launchAction("open_market"))
                }
            }
        }
        val large = WearWidgetSurface.LARGE.withDimensions(GlanceSurfaceSize(212, 124))

        val bodyDoc = captureWearDocument(bodyTemplate, large).toCoreDocument()
        assertThat(bodyDoc.mTextData.values).contains("Packing list")
        assertThat(bodyDoc.mTextData.values).contains("Passport, charger, watch band")

        val checklistDoc = captureWearDocument(checklistTemplate, large).toCoreDocument()
        assertThat(checklistDoc.mTextData.values).contains("Market run")
        assertThat(checklistDoc.mTextData.values).contains("Apples")
        assertThat(checklistDoc.mTextData.values).contains("Bread")
        assertThat(checklistDoc.mTextData.values).doesNotContain("Coffee")
        val inlineChecklistTexts =
            checklistDoc
                .collectSemantics()
                .filter { it.mMode == Mode.CLEAR_AND_SET }
                .map { checklistDoc.mTextData[it.mTextId] }
        assertThat(inlineChecklistTexts).containsExactly("Apples, Checked", "Bread, Not checked")
    }

    @Test
    fun render_checkboxItems_exposeStateDescriptionAndGateRoleOnTappability() = runTest {
        val surface = WearWidgetSurface.LARGE.withDimensions(GlanceSurfaceSize(212, 124))
        val tappableTemplate = listTemplate {
            items {
                checkboxItem("Buy milk", isChecked = true) { onClick(launchAction("toggle_milk")) }
                checkboxItem("Ship CL", isChecked = false) { onClick(launchAction("toggle_cl")) }
            }
        }
        val tappableDoc = captureWearDocument(tappableTemplate, surface).toCoreDocument()
        val tappableSemantics =
            tappableDoc.collectSemantics().filter { it.mStateDescriptionId != 0 }
        assertThat(
                tappableSemantics.map { it.mRole to tappableDoc.mTextData[it.mStateDescriptionId] }
            )
            .containsExactly(Role.CHECKBOX to "Checked", Role.CHECKBOX to "Not checked")
            .inOrder()

        val staticTemplate = listTemplate {
            items {
                checkboxItem("Read-only done", isChecked = true)
                checkboxItem("Unbound callback", isChecked = false) {
                    onClick(GlanceAdaptiveAction.CallbackAction<TestCallback>())
                }
            }
        }
        val staticDoc =
            captureWearDocument(staticTemplate, surface, actionContext = null).toCoreDocument()
        val staticSemantics = staticDoc.collectSemantics().filter { it.mStateDescriptionId != 0 }
        assertThat(staticSemantics.map { it.mRole to staticDoc.mTextData[it.mStateDescriptionId] })
            .containsExactly(Role.UNKNOWN to "Checked", Role.UNKNOWN to "Not checked")
            .inOrder()
    }

    @Test
    fun render_statusBadgeWithOutlineColor_keepsDefaultLabelColor() = runTest {
        val customOutline = 0xFF123456.toInt()
        val surface = WearWidgetSurface.SMALL.withDimensions(GlanceSurfaceSize(212, 64))
        val defaultTemplate =
            ListTemplate(
                items =
                    listOf(
                        ListItem.Compact(
                            title = TemplateText("Sync"),
                            trailingChip = Badge(label = "Now", outlineColor = null),
                        )
                    )
            )
        val customTemplate =
            ListTemplate(
                items =
                    listOf(
                        ListItem.Compact(
                            title = TemplateText("Sync"),
                            trailingChip =
                                Badge(
                                    label = "Now",
                                    outlineColor = customOutline,
                                    dotColors = intListOf(0xFFFF0000.toInt(), 0xFF00FF00.toInt()),
                                ),
                        )
                    )
            )

        val defaultDoc = captureWearDocument(defaultTemplate, surface).toCoreDocument()
        val customDoc = captureWearDocument(customTemplate, surface).toCoreDocument()

        val customBorder =
            customDoc.collectOperations().filterIsInstance<BorderModifierOperation>().single()
        val resolvedBorderArgb =
            if (customBorder.useColorId) {
                customDoc.resolveColor(customBorder.colorId)
            } else {
                AndroidColor.argb(customBorder.a, customBorder.r, customBorder.g, customBorder.b)
            }
        assertThat(resolvedBorderArgb).isEqualTo(customOutline)
        val defaultLabelColor = defaultDoc.resolvedTextColor("Now")
        val customLabelColor = customDoc.resolvedTextColor("Now")
        assertThat(defaultLabelColor).isNotEqualTo(0)
        assertThat(customLabelColor).isEqualTo(defaultLabelColor)
        assertThat(customLabelColor).isNotEqualTo(customOutline)
    }

    @Test
    fun render_compactItemIconsWithContentDescription_mergeAsSemanticTextWithoutShadowingRow() =
        runTest {
            val surface = WearWidgetSurface.LARGE.withDimensions(GlanceSurfaceSize(212, 124))
            val template =
                ListTemplate(
                    items =
                        listOf(
                            ListItem.Compact(
                                title = TemplateText("Standup"),
                                subtitle = TemplateText("10:00 AM"),
                                leadingIcon =
                                    Icon(icon = TEST_GLYPH, contentDescription = "Calendar"),
                                trailingIcon =
                                    Icon(
                                        icon = TEST_GLYPH,
                                        contentDescription = "Reminder",
                                        contained = true,
                                    ),
                                action = launchAction("open_standup"),
                            ),
                            ListItem.Compact(
                                title = TemplateText("Design Sync"),
                                leadingIcon = Icon(icon = TEST_GLYPH, contentDescription = "Phone"),
                                trailingIcon =
                                    Icon(
                                        icon = TEST_GLYPH,
                                        contentDescription = "Video call",
                                        contained = false,
                                    ),
                                action = launchAction("open_sync"),
                            ),
                        )
                )

            val document = captureWearDocument(template, surface).toCoreDocument()
            val semantics = document.collectSemantics()

            val contentDescriptions =
                semantics
                    .filter { it.mContentDescriptionId != 0 }
                    .map { document.mTextData[it.mContentDescriptionId] }
            assertThat(contentDescriptions).isEmpty()

            val semanticTexts =
                semantics.filter { it.mTextId != 0 }.map { document.mTextData[it.mTextId] }
            assertThat(semanticTexts).containsAtLeast("Calendar", "Reminder", "Phone", "Video call")
        }

    @Test
    fun render_clickableListItems_applyClickAndSemanticsBeforeContentPadding() = runTest {
        val surface = WearWidgetSurface.LARGE.withDimensions(GlanceSurfaceSize(212, 124))
        val compactAndCheckboxTemplate = listTemplate {
            items {
                item("Standup") {
                    style(ListItemStyle.Focused)
                    onClick(launchAction("open_standup"))
                }
                checkboxItem("Buy milk", isChecked = false) { onClick(launchAction("toggle_milk")) }
            }
        }
        val detailCardTemplate = listTemplate {
            items {
                detailCard("Packing list") {
                    body("Passport, charger")
                    style(ListItemStyle.Neutral)
                    onClick(launchAction("open_packing"))
                }
            }
        }

        val compactAndCheckboxDoc =
            captureWearDocument(compactAndCheckboxTemplate, surface).toCoreDocument()
        assertClickAndSemanticsPrecedePadding(compactAndCheckboxDoc, expectedClickableItems = 2)

        val detailCardDoc = captureWearDocument(detailCardTemplate, surface).toCoreDocument()
        assertClickAndSemanticsPrecedePadding(detailCardDoc, expectedClickableItems = 1)
    }

    @Test
    fun render_callbackActionWithoutWidgetName_skipsPendingIntent() = runTest {
        val template = listTemplate {
            items {
                checkboxItem("Sync watch") {
                    onClick(GlanceAdaptiveAction.CallbackAction<TestCallback>())
                }
            }
        }
        val surface = WearWidgetSurface.SMALL.withDimensions(GlanceSurfaceSize(212, 64))

        val withoutName = captureWearDocument(template, surface, actionContext = null)
        val withName =
            captureWearDocument(
                template,
                surface,
                actionContext = WearWidgetActionContext(widgetName = "list_test"),
            )

        assertThat(withoutName.pendingIntents.size).isEqualTo(0)
        assertThat(withName.pendingIntents.size).isEqualTo(1)
    }

    @Test
    fun visibleListItems_skipsDividersAndCapsAtMaxItems() {
        val items =
            listOf(
                ListItem.Divider(TemplateText("Morning")),
                ListItem.Compact(TemplateText("Standup")),
                ListItem.Divider(TemplateText("Afternoon")),
                ListItem.Compact(TemplateText("1:1")),
                ListItem.Compact(TemplateText("Demo")),
            )

        assertThat(visibleListItems(items, maxItems = 2).map { it.title.value })
            .containsExactly("Standup", "1:1")
            .inOrder()
        assertThat(visibleListItems(items, maxItems = 1).map { it.title.value })
            .containsExactly("Standup")
        assertThat(visibleListItems(items, maxItems = 0)).isEmpty()
    }

    private fun buildCalendarTemplate(): ListTemplate = listTemplate {
        leading { icon(TemplateIcon.fromResource(TEST_GLYPH)) }
        title { text("Oct 6, TUE") }
        compactTitle("10/6")
        trailing {
            iconButton(TemplateIcon.fromResource(TEST_GLYPH), "Create event") {
                onClick(launchAction("create_event"))
            }
        }
        items {
            divider("Today")
            item("Widget Weekly Sync") {
                subtitle("10:30 - 11:30")
                trailingChip("Now")
                style(ListItemStyle.Focused)
                onClick(launchAction("open_sync"))
            }
            item("Design Review") {
                subtitle("1:00 - 2:00")
                onClick(launchAction("open_design"))
            }
        }
    }

    private fun launchAction(label: String): GlanceAdaptiveAction =
        GlanceAdaptiveAction.LaunchAction<TestTargetActivity>(
            Bundle().apply { putString(EXTRA_LABEL, label) }
        )

    private suspend fun captureWearDocument(
        template: ListTemplate,
        surface: WearWidgetSurface,
        actionContext: WearWidgetActionContext? =
            WearWidgetActionContext(widgetName = "calendar_list_widget", widgetId = "instance_1"),
    ): RemoteCapturedDocument {
        val output = templateRenderer(template, surface)
        val wearProfile = GlanceWearProfiles.wearWidgets
        val captured =
            captureSingleRemoteDocument(context = context, profile = wearProfile) {
                if (actionContext != null) {
                    CompositionLocalProvider(LocalWearWidgetActionContext provides actionContext) {
                        output.content()
                    }
                } else {
                    output.content()
                }
            }
        assertThat(captured.bytes).isNotEmpty()
        return captured
    }

    private fun RemoteCapturedDocument.toCoreDocument(): CoreDocument {
        val coreProfile = GlanceWearProfiles.wearWidgets.toCoreProfile()
        return CoreDocument().apply {
            val buffer = RemoteComposeBuffer.fromInputStream(ByteArrayInputStream(bytes))
            buffer.setVersion(
                coreProfile.apiLevel,
                coreProfile.operationsProfiles,
                coreProfile.supportedOperations,
            )
            initFromBuffer(buffer)
        }
    }

    private fun RemoteCapturedDocument.launchedLabels(): List<String?> =
        List(pendingIntents.size) { index ->
            shadowOf(pendingIntents[index]!!).savedIntent.getStringExtra(EXTRA_LABEL)
        }

    private fun CoreDocument.collectOperations(): List<Operation> {
        val root = checkNotNull(rootLayoutComponent)
        val result = mutableListOf<Operation>()
        fun collect(ops: List<Operation>) {
            for (op in ops) {
                result.add(op)
                when (op) {
                    is Container -> collect(op.list)
                    is Component -> collect(op.list)
                    is CanvasOperations -> collect(op.list)
                    is ComponentModifiers -> collect(op.modifiersList.filterIsInstance<Operation>())
                }
            }
        }
        collect(root.list)
        return result
    }

    private fun CoreDocument.collectSemantics(): List<CoreSemantics> =
        collectOperations().filterIsInstance<CoreSemantics>()

    private fun assertClickAndSemanticsPrecedePadding(
        document: CoreDocument,
        expectedClickableItems: Int,
    ) {
        val clickableModifiers =
            document.collectOperations().filterIsInstance<ComponentModifiers>().filter { mods ->
                mods.modifiersList.any { it is ClickHandler }
            }
        assertThat(clickableModifiers).hasSize(expectedClickableItems)
        for (mods in clickableModifiers) {
            val ops = mods.modifiersList
            val clickIndex = ops.indexOfFirst { it is ClickHandler }
            val semanticsIndex = ops.indexOfFirst { it is CoreSemantics && it.mMode == Mode.MERGE }
            val paddingIndex = ops.indexOfLast { it is PaddingModifierOperation }
            assertThat(clickIndex).isAtLeast(0)
            assertThat(semanticsIndex).isAtLeast(0)
            assertThat(paddingIndex).isAtLeast(0)
            assertThat(clickIndex).isLessThan(paddingIndex)
            assertThat(semanticsIndex).isLessThan(paddingIndex)
        }
    }

    private fun CoreDocument.resolvedTextColor(label: String): Int {
        for (op in collectOperations()) {
            when {
                op is CoreText && mTextData[op.textId] == label ->
                    return if (op.colorId != -1) resolveColor(op.colorId) else op.colorValue
                op is TextLayout && mTextData[op.textId] == label ->
                    return if (op.colorValue != -1) op.colorValue else op.color
            }
        }
        throw AssertionError("No text node found for \"$label\".")
    }

    private fun CoreDocument.resolveColor(colorId: Int): Int {
        val allOps = operations + collectOperations()
        for (op in allOps) {
            if (op is ColorConstant && op.mColorId == colorId) return op.mColor
            if (op is ColorTheme && op.mId == colorId) return op.mDarkModeFallback
        }
        for (theme in themedColors.orEmpty()) {
            if (theme.mId == colorId) return theme.mDarkModeFallback
        }
        throw AssertionError("No color definition found for id $colorId.")
    }

    private class TestTargetActivity : Activity()

    private class TestCallback : GlanceAdaptiveActionCallback {
        override suspend fun onAction(
            context: Context,
            widgetName: String,
            widgetId: String?,
            parameters: Bundle,
        ) {}
    }

    private companion object {
        const val TEST_GLYPH: Int = android.R.drawable.ic_lock_power_off
        const val EXTRA_LABEL: String = "extra_label"
    }
}
