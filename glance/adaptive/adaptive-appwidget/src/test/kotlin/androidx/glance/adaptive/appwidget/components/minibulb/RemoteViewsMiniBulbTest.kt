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

package androidx.glance.adaptive.appwidget.components.minibulb

import android.content.Context
import android.net.Uri
import android.view.View
import android.view.View.MeasureSpec
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.RemoteViews
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.glance.adaptive.appwidget.R
import androidx.glance.adaptive.appwidget.components.RemoteViewsActions
import androidx.glance.adaptive.appwidget.components.TestNoOpActionCallback
import androidx.glance.adaptive.appwidget.components.density
import androidx.glance.adaptive.appwidget.components.setSlot
import androidx.glance.adaptive.appwidget.components.toPx
import androidx.glance.adaptive.core.action.GlanceAdaptiveAction
import androidx.glance.adaptive.core.slots.IconTile
import androidx.glance.adaptive.core.slots.TemplateText
import androidx.test.core.app.ApplicationProvider
import com.google.common.truth.Truth.assertThat
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

@Config(sdk = [Config.TARGET_SDK])
@RunWith(RobolectricTestRunner::class)
class RemoteViewsMiniBulbTest {

    private val context: Context = ApplicationProvider.getApplicationContext()
    private val taps = RemoteViewsActions(context, widgetName = "test_mini_bulb_widget")

    @Test
    fun activeBulb_56dp_usesPrimaryContainerAnd26dpOnPrimaryContainerGlyph() {
        val tile =
            IconTile(
                icon = GLYPH,
                label = "Living Room",
                action = ACTION,
                subtitle = TemplateText("On"),
                isActive = true,
            )

        val root = inflateInBulbHost(tile, containerSize = MiniBulbDefaults.DesignSize)
        val bulb = bulbView(root)
        val glyph = glyphView(root)
        val density = context.density

        assertThat(shadowOf(bulb.background).createdFromResId)
            .isEqualTo(R.drawable.glance_adaptive_appwidget_remoteviews_mini_bulb_active_background)
        assertThat(bulb.width).isEqualTo(56.dp.toPx(density))
        assertThat(bulb.height).isEqualTo(56.dp.toPx(density))
        assertThat(glyph.width).isEqualTo(26.dp.toPx(density))
        assertThat(glyph.height).isEqualTo(26.dp.toPx(density))
        assertThat(glyph.imageTintList?.defaultColor)
            .isEqualTo(
                context.getColor(R.color.glance_adaptive_appwidget_remoteviews_on_primary_container)
            )
        assertThat(bulb.contentDescription.toString()).isEqualTo("Living Room, On")
        assertThat(bulb.hasOnClickListeners()).isTrue()
    }

    @Test
    fun inactiveBulb_56dp_usesSurfaceContainerHighestAndOnSurfaceVariantGlyph() {
        val tile =
            IconTile(
                icon = GLYPH,
                label = "Bedroom",
                action = ACTION,
                isActive = false,
            )

        val root = inflateInBulbHost(tile, containerSize = MiniBulbDefaults.DesignSize)
        val bulb = bulbView(root)
        val glyph = glyphView(root)
        val density = context.density

        assertThat(shadowOf(bulb.background).createdFromResId)
            .isEqualTo(
                R.drawable.glance_adaptive_appwidget_remoteviews_mini_bulb_inactive_background
            )
        assertThat(bulb.width).isEqualTo(56.dp.toPx(density))
        assertThat(bulb.height).isEqualTo(56.dp.toPx(density))
        assertThat(glyph.width).isEqualTo(26.dp.toPx(density))
        assertThat(glyph.height).isEqualTo(26.dp.toPx(density))
        assertThat(glyph.imageTintList?.defaultColor)
            .isEqualTo(
                context.getColor(R.color.glance_adaptive_appwidget_remoteviews_on_surface_variant)
            )
        assertThat(bulb.contentDescription.toString()).isEqualTo("Bedroom")
        assertThat(bulb.hasOnClickListeners()).isTrue()
    }

    @Test
    fun largeBulb_90dp_scalesContainerAndUses44dpGlyph() {
        val tile =
            IconTile(
                icon = GLYPH,
                label = "Garage Door",
                action = ACTION,
                isActive = true,
            )

        val root = inflateInBulbHost(tile, containerSize = MiniBulbDefaults.LargeSize)
        val bulb = bulbView(root)
        val glyph = glyphView(root)
        val density = context.density

        assertThat(bulb.width).isEqualTo(90.dp.toPx(density))
        assertThat(bulb.height).isEqualTo(90.dp.toPx(density))
        assertThat(glyph.width).isEqualTo(44.dp.toPx(density))
        assertThat(glyph.height).isEqualTo(44.dp.toPx(density))
    }

    @Test
    fun smallAndNonPositiveSizes_clampDiameterAndGlyph() {
        assertThat(MiniBulbDefaults.glyphSize((-5).dp)).isEqualTo(1.dp)
        assertThat(MiniBulbDefaults.glyphSize(0.dp)).isEqualTo(1.dp)
        assertThat(MiniBulbDefaults.glyphSize(20.dp)).isEqualTo(20.dp)
        assertThat(MiniBulbDefaults.glyphSize(56.dp)).isEqualTo(26.dp)
        assertThat(MiniBulbDefaults.glyphSize(72.dp)).isEqualTo(44.dp)
        assertThat(MiniBulbDefaults.glyphSize(90.dp)).isEqualTo(44.dp)

        val tile = IconTile(icon = GLYPH, label = "Lights", action = ACTION, isActive = true)
        val density = context.density
        val root = inflateInBulbHost(tile, containerSize = 0.dp, hostSize = 56.dp)
        assertThat(bulbView(root).width).isEqualTo(1.dp.toPx(density))
        assertThat(bulbView(root).height).isEqualTo(1.dp.toPx(density))
        assertThat(glyphView(root).width).isEqualTo(1.dp.toPx(density))
        assertThat(glyphView(root).height).isEqualTo(1.dp.toPx(density))
    }

    @Test
    fun inertCallbackAndReapply_handleSameLayoutRecyclingClickIsolationAndStateSwitch() {
        val activeTappableLarge =
            IconTile(icon = GLYPH, label = "Garage Door", action = ACTION, isActive = true)
        val activeTappableSmall =
            IconTile(
                icon = GLYPH,
                label = "Living Room",
                action = ACTION,
                subtitle = TemplateText("On"),
                isActive = true,
            )
        val activeInert =
            IconTile(icon = GLYPH, label = "Living Room", action = null, isActive = true)
        val inactiveInert =
            IconTile(icon = GLYPH, label = "Living Room", action = null, isActive = false)
        val density = context.density
        val parent = FrameLayout(context)

        val view =
            buildHostRemoteViews(taps, activeTappableLarge, containerSize = 90.dp)
                .apply(context, parent)
        parent.addView(view)
        measureAndLayout(parent, 90.dp)
        assertThat(bulbView(view).hasOnClickListeners()).isTrue()
        assertThat(bulbView(view).width).isEqualTo(90.dp.toPx(density))
        assertThat(glyphView(view).width).isEqualTo(44.dp.toPx(density))

        // Same layout + same stable ID: in-place reapply updates size, glyph, and a11y description.
        buildHostRemoteViews(taps, activeTappableSmall, containerSize = 56.dp)
            .reapply(context, view)
        measureAndLayout(parent, 56.dp)
        assertThat(bulbView(view).hasOnClickListeners()).isTrue()
        assertThat(bulbView(view).width).isEqualTo(56.dp.toPx(density))
        assertThat(glyphView(view).width).isEqualTo(26.dp.toPx(density))
        assertThat(bulbView(view).contentDescription.toString()).isEqualTo("Living Room, On")

        // Same active layout + different tappableStableId: drops stale click listener.
        buildHostRemoteViews(taps, activeInert, containerSize = 56.dp).reapply(context, view)
        assertThat(bulbView(view).hasOnClickListeners()).isFalse()
        assertThat(shadowOf(bulbView(view).background).createdFromResId)
            .isEqualTo(R.drawable.glance_adaptive_appwidget_remoteviews_mini_bulb_active_background)

        // State transition swaps to inactive layout and drawable.
        buildHostRemoteViews(taps, inactiveInert, containerSize = 56.dp).reapply(context, view)
        assertThat(bulbView(view).hasOnClickListeners()).isFalse()
        assertThat(shadowOf(bulbView(view).background).createdFromResId)
            .isEqualTo(
                R.drawable.glance_adaptive_appwidget_remoteviews_mini_bulb_inactive_background
            )

        // CallbackAction is inert when widgetName is null and tappable when named.
        val callbackTile =
            IconTile(
                icon = GLYPH,
                label = "Toggle",
                action = GlanceAdaptiveAction.CallbackAction<TestNoOpActionCallback>(),
                isActive = true,
            )
        val unnamed =
            buildHostRemoteViews(RemoteViewsActions(context, widgetName = null), callbackTile)
                .apply(context, FrameLayout(context))
        assertThat(bulbView(unnamed).hasOnClickListeners()).isFalse()

        val named = buildHostRemoteViews(taps, callbackTile).apply(context, FrameLayout(context))
        assertThat(bulbView(named).hasOnClickListeners()).isTrue()
    }

    @Test
    @Config(sdk = [24, 30])
    fun preApi31_preservesDynamicXmlTintAndKeepsExactCircularSizeFor56And90Dp() {
        val active = IconTile(icon = GLYPH, label = "Lights", action = ACTION, isActive = true)
        val inactive = IconTile(icon = GLYPH, label = "Lights", action = ACTION, isActive = false)
        val density = context.density

        // Measure inside a larger host so the TextView sizer must hold exact diameter rather than
        // relying on the host bounds.
        val active56 =
            inflateInBulbHost(
                active,
                containerSize = MiniBulbDefaults.DesignSize,
                hostSize = 120.dp,
            )
        val bulb56 = bulbView(active56)
        val glyph56 = glyphView(active56)
        assertThat(bulb56.width).isEqualTo(56.dp.toPx(density))
        assertThat(bulb56.height).isEqualTo(56.dp.toPx(density))
        assertThat(glyph56.colorFilter).isNull()
        assertThat(glyph56.imageTintList?.defaultColor)
            .isEqualTo(
                context.getColor(R.color.glance_adaptive_appwidget_remoteviews_on_primary_container)
            )
        assertThat(glyph56.maxWidth).isEqualTo(26.dp.toPx(density))
        assertThat(glyph56.maxHeight).isEqualTo(26.dp.toPx(density))

        // Standard drawables smaller than 44 dp still produce an exact 90x90 dp circle below
        // API 31.
        val active90 =
            inflateInBulbHost(active, containerSize = MiniBulbDefaults.LargeSize, hostSize = 120.dp)
        val bulb90 = bulbView(active90)
        val glyph90 = glyphView(active90)
        assertThat(bulb90.width).isEqualTo(90.dp.toPx(density))
        assertThat(bulb90.height).isEqualTo(90.dp.toPx(density))
        assertThat(glyph90.maxWidth).isEqualTo(44.dp.toPx(density))
        assertThat(glyph90.maxHeight).isEqualTo(44.dp.toPx(density))

        val inactive56 = inflateInBulbHost(inactive, containerSize = MiniBulbDefaults.DesignSize)
        val inactiveGlyph = glyphView(inactive56)
        assertThat(inactiveGlyph.colorFilter).isNull()
        assertThat(inactiveGlyph.imageTintList?.defaultColor)
            .isEqualTo(
                context.getColor(R.color.glance_adaptive_appwidget_remoteviews_on_surface_variant)
            )
    }

    private fun buildHostRemoteViews(
        actions: RemoteViewsActions,
        tile: IconTile,
        containerSize: Dp = MiniBulbDefaults.DesignSize,
    ): RemoteViews {
        val host =
            RemoteViews(
                context.packageName,
                R.layout.glance_adaptive_appwidget_remoteviews_matrix_bulb,
            )
        host.setSlot(
            android.R.id.background,
            buildMiniBulbRemoteViews(actions, tile, containerSize),
            tappable = actions.isTappable(tile.action),
        )
        return host
    }

    private fun inflateInBulbHost(
        tile: IconTile,
        containerSize: Dp,
        hostSize: Dp = containerSize,
    ): View {
        val parent = FrameLayout(context)
        val view = buildHostRemoteViews(taps, tile, containerSize).apply(context, parent)
        parent.addView(view)
        measureAndLayout(parent, hostSize)
        return view
    }

    private fun measureAndLayout(parent: FrameLayout, hostSize: Dp) {
        val sizePx = hostSize.toPx(context.density)
        parent.measure(
            MeasureSpec.makeMeasureSpec(sizePx, MeasureSpec.EXACTLY),
            MeasureSpec.makeMeasureSpec(sizePx, MeasureSpec.EXACTLY),
        )
        parent.layout(0, 0, parent.measuredWidth, parent.measuredHeight)
    }

    private fun bulbView(root: View): View =
        root.findViewById(R.id.glance_adaptive_appwidget_remoteviews_mini_bulb)

    private fun glyphView(root: View): ImageView =
        root.findViewById(R.id.glance_adaptive_appwidget_remoteviews_mini_bulb_glyph)

    companion object {
        private const val GLYPH = android.R.drawable.ic_lock_power_off
        private val ACTION = GlanceAdaptiveAction.DeeplinkAction(Uri.parse("app://mini-bulb"))
    }
}
