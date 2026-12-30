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

package androidx.glance.adaptive.appwidget.components.searchbar

import android.content.Context
import android.net.Uri
import android.text.TextUtils
import android.view.Gravity
import android.view.View
import android.view.View.MeasureSpec
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import androidx.compose.ui.unit.dp
import androidx.glance.adaptive.appwidget.R
import androidx.glance.adaptive.appwidget.components.RemoteViewsActions
import androidx.glance.adaptive.appwidget.components.TestNoOpActionCallback
import androidx.glance.adaptive.appwidget.components.density
import androidx.glance.adaptive.appwidget.components.toPx
import androidx.glance.adaptive.core.action.GlanceAdaptiveAction
import androidx.test.core.app.ApplicationProvider
import com.google.common.truth.Truth.assertThat
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

@Config(sdk = [Config.TARGET_SDK])
@RunWith(RobolectricTestRunner::class)
class RemoteViewsSearchBarTest {

    private val context: Context = ApplicationProvider.getApplicationContext()
    private val taps = RemoteViewsActions(context, widgetName = "test_search_bar_widget")

    @Test
    fun fullSearchBar_renders40dpPillIn48dpTargetWithGlyphHintAndClick() {
        val root = inflate(hint = "Search devices", action = ACTION, showHint = true, widthDp = 320)
        val pill = pillView(root)
        val glyph = glyphView(root)
        val hintView = hintView(root)
        val density = context.density
        val onPrimaryContainer =
            context.getColor(R.color.glance_adaptive_appwidget_remoteviews_on_primary_container)

        assertThat(root.height).isEqualTo(SearchBarDefaults.TouchHeight.toPx(density))
        assertThat(root.paddingTop).isEqualTo(SearchBarDefaults.VerticalInset.toPx(density))
        assertThat(root.paddingBottom).isEqualTo(SearchBarDefaults.VerticalInset.toPx(density))
        assertThat(pill.height).isEqualTo(SearchBarDefaults.VisualHeight.toPx(density))
        assertThat(pill.paddingLeft).isEqualTo(SearchBarDefaults.HorizontalPadding.toPx(density))
        assertThat(pill.paddingRight).isEqualTo(SearchBarDefaults.HorizontalPadding.toPx(density))
        assertThat(shadowOf(pill.background).createdFromResId)
            .isEqualTo(R.drawable.glance_adaptive_appwidget_remoteviews_search_bar_background)
        assertThat(pill.gravity).isEqualTo(Gravity.CENTER_VERTICAL or Gravity.START)

        assertThat(glyph.width).isEqualTo(SearchBarDefaults.GlyphSize.toPx(density))
        assertThat(glyph.height).isEqualTo(SearchBarDefaults.GlyphSize.toPx(density))
        assertThat(glyph.imageTintList?.defaultColor).isEqualTo(onPrimaryContainer)

        assertThat(hintView.visibility).isEqualTo(View.VISIBLE)
        assertThat(hintView.text.toString()).isEqualTo("Search devices")
        assertThat(hintView.currentTextColor).isEqualTo(onPrimaryContainer)
        assertThat(hintView.maxLines).isEqualTo(1)
        assertThat(hintView.ellipsize).isEqualTo(TextUtils.TruncateAt.END)
        assertThat(hintView.left - glyph.right)
            .isEqualTo(SearchBarDefaults.GlyphToHintGap.toPx(density))

        assertThat(root.contentDescription.toString()).isEqualTo("Search devices")
        assertThat(root.hasOnClickListeners()).isTrue()
    }

    @Test
    fun iconOnlySearchBar_centersGlyphHidesHintAndKeepsAccessibilityDescription() {
        val root = inflate(hint = "Search", action = ACTION, showHint = false, widthDp = 72)
        val pill = pillView(root)
        val glyph = glyphView(root)
        val hintView = hintView(root)

        assertThat(pill.gravity).isEqualTo(Gravity.CENTER)
        assertThat(hintView.visibility).isEqualTo(View.GONE)
        assertThat(root.contentDescription.toString()).isEqualTo("Search")
        assertThat(root.hasOnClickListeners()).isTrue()

        val centerX = (glyph.left + glyph.right) / 2f
        val centerY = (glyph.top + glyph.bottom) / 2f
        assertThat(centerX).isWithin(1.5f).of(pill.width / 2f)
        assertThat(centerY).isWithin(1.5f).of(pill.height / 2f)
    }

    @Test
    fun narrowWidth_constrainsLongHintWithinPillBounds() {
        val root =
            inflate(
                hint = "Search all connected smart home devices and scenes",
                action = ACTION,
                showHint = true,
                widthDp = 153,
            )
        val pill = pillView(root)
        val hintView = hintView(root)

        assertThat(hintView.visibility).isEqualTo(View.VISIBLE)
        assertThat(hintView.maxLines).isEqualTo(1)
        assertThat(hintView.ellipsize).isEqualTo(TextUtils.TruncateAt.END)
        assertThat(hintView.right).isAtMost(pill.width - pill.paddingRight)
    }

    @Test
    fun inertAndCallbackActions_wireClickOnlyWhenDeliverable() {
        val inert = inflate(hint = "Search", action = null, showHint = true, widthDp = 240)
        assertThat(inert.hasOnClickListeners()).isFalse()
        assertThat(inert.contentDescription.toString()).isEqualTo("Search")

        val callback = GlanceAdaptiveAction.CallbackAction<TestNoOpActionCallback>()
        val unnamedTaps = RemoteViewsActions(context, widgetName = null)
        val unnamed =
            buildSearchBarRemoteViews(unnamedTaps, hint = "Search", action = callback)
                .apply(context, FrameLayout(context))
        assertThat(unnamed.hasOnClickListeners()).isFalse()

        val named = inflate(hint = "Search", action = callback, showHint = true, widthDp = 240)
        assertThat(named.hasOnClickListeners()).isTrue()
    }

    @Test
    fun reapply_switchesBetweenFullAndIconOnlyModesCleanly() {
        val parent = FrameLayout(context)
        val view =
            buildSearchBarRemoteViews(taps, hint = "Search", action = ACTION, showHint = true)
                .apply(context, parent)

        assertThat(pillView(view).gravity).isEqualTo(Gravity.CENTER_VERTICAL or Gravity.START)
        assertThat(hintView(view).visibility).isEqualTo(View.VISIBLE)

        buildSearchBarRemoteViews(taps, hint = "Search", action = ACTION, showHint = false)
            .reapply(context, view)
        assertThat(pillView(view).gravity).isEqualTo(Gravity.CENTER)
        assertThat(hintView(view).visibility).isEqualTo(View.GONE)

        buildSearchBarRemoteViews(taps, hint = "Search devices", action = ACTION, showHint = true)
            .reapply(context, view)
        assertThat(pillView(view).gravity).isEqualTo(Gravity.CENTER_VERTICAL or Gravity.START)
        assertThat(hintView(view).visibility).isEqualTo(View.VISIBLE)
        assertThat(hintView(view).text.toString()).isEqualTo("Search devices")
        assertThat(view.contentDescription.toString()).isEqualTo("Search devices")
    }

    @Test
    @Config(sdk = [30])
    fun preApi31_preservesDynamicXmlTintWithoutStaticColorFilter() {
        val root = inflate(hint = "Search", action = ACTION, showHint = true, widthDp = 240)

        assertThat(glyphView(root).colorFilter).isNull()
    }

    private fun inflate(
        hint: String,
        action: GlanceAdaptiveAction?,
        showHint: Boolean,
        widthDp: Int,
    ): View {
        val parent = FrameLayout(context)
        val view =
            buildSearchBarRemoteViews(taps, hint = hint, action = action, showHint = showHint)
                .apply(context, parent)
        parent.addView(view)
        val density = context.density
        parent.measure(
            MeasureSpec.makeMeasureSpec(widthDp.dp.toPx(density), MeasureSpec.EXACTLY),
            MeasureSpec.makeMeasureSpec(
                SearchBarDefaults.TouchHeight.toPx(density),
                MeasureSpec.EXACTLY,
            ),
        )
        parent.layout(0, 0, parent.measuredWidth, parent.measuredHeight)
        return view
    }

    private fun pillView(root: View): LinearLayout =
        root.findViewById(R.id.glance_adaptive_appwidget_remoteviews_search_bar_pill)

    private fun glyphView(root: View): ImageView =
        root.findViewById(R.id.glance_adaptive_appwidget_remoteviews_search_bar_glyph)

    private fun hintView(root: View): TextView =
        root.findViewById(R.id.glance_adaptive_appwidget_remoteviews_search_bar_hint)

    companion object {
        private val ACTION = GlanceAdaptiveAction.DeeplinkAction(Uri.parse("app://search"))
    }
}
