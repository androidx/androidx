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

package androidx.glance.adaptive.appwidget.components.actionrail

import android.app.Activity
import android.content.Context
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.ListView
import androidx.compose.ui.unit.dp
import androidx.glance.adaptive.appwidget.R
import androidx.glance.adaptive.appwidget.components.RemoteViewsActions
import androidx.glance.adaptive.appwidget.components.density
import androidx.glance.adaptive.appwidget.components.toPx
import androidx.glance.adaptive.appwidget.matrix.CardQuickActions
import androidx.glance.adaptive.appwidget.matrix.MatrixCardContent
import androidx.glance.adaptive.appwidget.matrix.remoteviews.RemoteViewsMatrixRenderer
import androidx.glance.adaptive.appwidget.selection.AppWidgetSurface
import androidx.glance.adaptive.core.action.GlanceAdaptiveAction
import androidx.glance.adaptive.core.selection.GlanceSurfaceSize
import androidx.glance.adaptive.core.selection.HeightTier
import androidx.glance.adaptive.core.selection.SizeTiers
import androidx.glance.adaptive.core.selection.WidthTier
import androidx.glance.adaptive.core.slots.IconButton
import androidx.glance.adaptive.core.slots.ItemList
import androidx.glance.adaptive.core.slots.ListItem
import androidx.glance.adaptive.core.slots.TemplateText
import androidx.glance.adaptive.core.templates.list.ListTemplate
import androidx.test.core.app.ApplicationProvider
import com.google.common.truth.Truth.assertThat
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

@Config(sdk = [Config.TARGET_SDK])
@RunWith(RobolectricTestRunner::class)
class RemoteViewsActionRailTest {

    private lateinit var context: Context
    private lateinit var taps: RemoteViewsActions

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        taps = RemoteViewsActions(context, widgetName = "test_action_rail_widget")
    }

    @Test
    fun actionRail_capsButtonsByTierAndAvailableHeightWith48dpTargets() {
        val fiveActions = sampleActions(5)
        val density = context.density
        val expectedSlotPx = ActionRailDefaults.SlotSize.toPx(density)
        val expectedPrimaryInsetPx = 5.dp.toPx(density)

        val h4FullButtons =
            collectRailButtons(
                inflate(
                    buildActionRailRemoteViews(
                        fiveActions,
                        taps,
                        SizeTiers(WidthTier.W3, HeightTier.H4),
                        availableHeight = 240.dp,
                    )!!
                )
            )
        assertThat(h4FullButtons).hasSize(5)
        assertThat(h4FullButtons.map { it.contentDescription.toString() })
            .containsExactly("Action 0", "Action 1", "Action 2", "Action 3", "Action 4")
            .inOrder()
        assertThat(h4FullButtons[0].hasOnClickListeners()).isTrue()

        // Primary slot is 48x48dp with 5dp padding around the 38x38dp r=12dp rounded square.
        val primary = h4FullButtons[0] as ViewGroup
        assertThat(primary.layoutParams.width).isEqualTo(expectedSlotPx)
        assertThat(primary.layoutParams.height).isEqualTo(expectedSlotPx)
        assertThat(primary.paddingLeft).isEqualTo(expectedPrimaryInsetPx)
        assertThat(primary.paddingTop).isEqualTo(expectedPrimaryInsetPx)
        assertThat(shadowOf(primary.getChildAt(0).background).createdFromResId)
            .isEqualTo(
                R.drawable.glance_adaptive_appwidget_remoteviews_action_rail_primary_background
            )
        assertThat(buttonGlyph(primary).imageTintList?.defaultColor)
            .isEqualTo(context.getColor(R.color.glance_adaptive_appwidget_remoteviews_on_primary))

        // Secondary slot is 48x48dp uncontained with on_secondary_container glyph tint.
        val secondary = h4FullButtons[1]
        assertThat(secondary.layoutParams.width).isEqualTo(expectedSlotPx)
        assertThat(secondary.layoutParams.height).isEqualTo(expectedSlotPx)
        assertThat(secondary.background).isNull()
        assertThat(buttonGlyph(secondary).imageTintList?.defaultColor)
            .isEqualTo(
                context.getColor(
                    R.color.glance_adaptive_appwidget_remoteviews_on_secondary_container
                )
            )

        // Empty action list returns null rather than an empty container.
        assertThat(
                buildActionRailRemoteViews(
                    emptyList(),
                    taps,
                    SizeTiers(WidthTier.W3, HeightTier.H4),
                    availableHeight = 240.dp,
                )
            )
            .isNull()

        // Tight H4 height (192dp) drops the 5th icon cleanly rather than crushing 48dp targets.
        val h4TightButtons =
            collectRailButtons(
                inflate(
                    buildActionRailRemoteViews(
                        fiveActions,
                        taps,
                        SizeTiers(WidthTier.W3, HeightTier.H4),
                        availableHeight = 192.dp,
                    )!!
                )
            )
        assertThat(h4TightButtons).hasSize(4)

        // H3 caps at 3 actions at 152dp, and drops to 2 on tighter heights (100dp).
        val h3FullButtons =
            collectRailButtons(
                inflate(
                    buildActionRailRemoteViews(
                        fiveActions,
                        taps,
                        SizeTiers(WidthTier.W3, HeightTier.H3),
                        availableHeight = 152.dp,
                    )!!
                )
            )
        assertThat(h3FullButtons).hasSize(3)

        val h3TightButtons =
            collectRailButtons(
                inflate(
                    buildActionRailRemoteViews(
                        fiveActions,
                        taps,
                        SizeTiers(WidthTier.W3, HeightTier.H3),
                        availableHeight = 100.dp,
                    )!!
                )
            )
        assertThat(h3TightButtons).hasSize(2)
    }

    @Test
    fun matrixCard_adaptiveRailRendersWithStaticAndScrollableHeroAndRespectsHideHeader() {
        val actions = sampleActions(4)
        val staticItem = ListItem.DetailCard(TemplateText("Material Next"), TemplateText("Audit"))
        val staticContent =
            MatrixCardContent(
                primary = TemplateText("Keep"),
                hero = ItemList(listOf(staticItem), isScrollable = false),
                quickActions = CardQuickActions.AdaptiveRail(actions, hideHeader = true),
                padding = 12.dp,
            )
        val surface =
            AppWidgetSurface.MOBILE_HOME_SCREEN.withDimensions(GlanceSurfaceSize(264, 264))
        val template = ListTemplate(items = listOf(staticItem), actions = actions)

        val staticRoot =
            inflate(
                RemoteViewsMatrixRenderer.renderRemoteViews(
                    context,
                    template,
                    staticContent,
                    surface,
                )
            )
        assertThat(
                staticRoot
                    .findViewById<View>(R.id.glance_adaptive_appwidget_remoteviews_slot_action_rail)
                    .visibility
            )
            .isEqualTo(View.VISIBLE)
        assertThat(
                staticRoot
                    .findViewById<View>(R.id.glance_adaptive_appwidget_remoteviews_slot_header)
                    .visibility
            )
            .isEqualTo(View.GONE)
        assertThat(
                staticRoot.findViewById<View>(
                    R.id.glance_adaptive_appwidget_remoteviews_slot_hero_list
                )
            )
            .isNull()
        assertThat(collectRailButtons(staticRoot)).hasSize(4)

        // When hideHeader = false, the header remains visible beside the rail.
        val visibleHeaderRoot =
            inflate(
                RemoteViewsMatrixRenderer.renderRemoteViews(
                    context,
                    template,
                    MatrixCardContent(
                        primary = TemplateText("Keep"),
                        hero = ItemList(listOf(staticItem), isScrollable = false),
                        quickActions = CardQuickActions.AdaptiveRail(actions, hideHeader = false),
                        padding = 12.dp,
                    ),
                    surface,
                )
            )
        assertThat(
                visibleHeaderRoot
                    .findViewById<View>(R.id.glance_adaptive_appwidget_remoteviews_slot_header)
                    .visibility
            )
            .isEqualTo(View.VISIBLE)

        // Scrollable action card binds ListView without inflating the static hero slot.
        val scrollableContent =
            MatrixCardContent(
                hero = ItemList(listOf(staticItem), isScrollable = true),
                quickActions = CardQuickActions.AdaptiveRail(actions),
                padding = 12.dp,
            )
        val scrollableRoot =
            inflate(
                RemoteViewsMatrixRenderer.renderRemoteViews(
                    context,
                    template,
                    scrollableContent,
                    surface,
                )
            )
        val listView =
            scrollableRoot.findViewById<ListView>(
                R.id.glance_adaptive_appwidget_remoteviews_slot_hero_list
            )
        assertThat(listView).isNotNull()
        assertThat(listView.dividerHeight).isEqualTo(5.dp.toPx(context.density))
        assertThat(
                scrollableRoot.findViewById<View>(
                    R.id.glance_adaptive_appwidget_remoteviews_slot_hero
                )
            )
            .isNull()
        assertThat(collectRailButtons(scrollableRoot)).hasSize(4)
    }

    @Test
    fun matrixCard_reapplyTappabilityChangeReplacesChildInsteadOfLeakingOldClickListener() {
        val surface =
            AppWidgetSurface.MOBILE_HOME_SCREEN.withDimensions(GlanceSurfaceSize(264, 264))
        val item = ListItem.DetailCard(TemplateText("Note"))
        val tappableAction =
            IconButton(
                icon = R.drawable.glance_adaptive_appwidget_ic_checkbox_checked,
                contentDescription = "New note",
                action = LAUNCH_ACTION,
            )
        val inertAction =
            IconButton(
                icon = R.drawable.glance_adaptive_appwidget_ic_checkbox_checked,
                contentDescription = "New note",
                action = null,
            )
        val template = ListTemplate(items = listOf(item))

        val root =
            inflate(
                RemoteViewsMatrixRenderer.renderRemoteViews(
                    context,
                    template,
                    MatrixCardContent(
                        hero = ItemList(listOf(item)),
                        quickActions = CardQuickActions.AdaptiveRail(listOf(tappableAction)),
                        padding = 12.dp,
                    ),
                    surface,
                )
            )
        assertThat(collectRailButtons(root).single().hasOnClickListeners()).isTrue()

        RemoteViewsMatrixRenderer.renderRemoteViews(
                context,
                template,
                MatrixCardContent(
                    hero = ItemList(listOf(item)),
                    quickActions = CardQuickActions.AdaptiveRail(listOf(inertAction)),
                    padding = 12.dp,
                ),
                surface,
            )
            .reapply(context, root)
        assertThat(collectRailButtons(root).single().hasOnClickListeners()).isFalse()
    }

    @Test
    @Config(sdk = [30])
    fun preApi31_actionRailPreservesDynamicXmlTintsWithoutStaticColorFilters() {
        val buttons =
            collectRailButtons(
                inflate(
                    buildActionRailRemoteViews(
                        sampleActions(2),
                        taps,
                        SizeTiers(WidthTier.W3, HeightTier.H4),
                        availableHeight = 240.dp,
                    )!!
                )
            )
        assertThat(buttons).hasSize(2)
        // Both primary and secondary layouts use XML android:tint so Light <-> Dark transitions
        // stay dynamic on API 24-30 rather than baking static ColorFilters.
        assertThat(buttonGlyph(buttons[0]).colorFilter).isNull()
        assertThat(buttonGlyph(buttons[1]).colorFilter).isNull()
    }

    private fun sampleActions(count: Int): List<IconButton> =
        List(count) { i ->
            IconButton(
                icon = R.drawable.glance_adaptive_appwidget_ic_checkbox_checked,
                contentDescription = "Action $i",
                action = LAUNCH_ACTION,
                contained = i == 0,
            )
        }

    private fun inflate(rv: android.widget.RemoteViews): View =
        rv.apply(context, FrameLayout(context))

    private fun collectRailButtons(root: View): List<View> {
        val rail =
            root.findViewById<ViewGroup>(R.id.glance_adaptive_appwidget_remoteviews_action_rail)
                ?: return emptyList()
        val result = ArrayList<View>(rail.childCount)
        for (i in 0 until rail.childCount) {
            val child = rail.getChildAt(i)
            if (child.id == R.id.glance_adaptive_appwidget_remoteviews_icon_button) {
                result.add(child)
            }
        }
        return result
    }

    private fun buttonGlyph(button: View): ImageView =
        button.findViewById(R.id.glance_adaptive_appwidget_remoteviews_icon_button_glyph)

    private companion object {
        val LAUNCH_ACTION = GlanceAdaptiveAction.LaunchAction<Activity>()
    }
}
