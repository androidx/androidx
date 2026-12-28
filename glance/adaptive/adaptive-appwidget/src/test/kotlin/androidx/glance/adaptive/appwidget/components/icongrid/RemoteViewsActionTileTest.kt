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

package androidx.glance.adaptive.appwidget.components.icongrid

import android.content.Context
import android.net.Uri
import android.text.Spanned
import android.text.style.StrikethroughSpan
import android.view.Gravity
import android.view.View
import android.view.View.MeasureSpec
import android.view.ViewGroup
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import androidx.compose.ui.unit.dp
import androidx.glance.adaptive.appwidget.R
import androidx.glance.adaptive.appwidget.components.RemoteViewsActions
import androidx.glance.adaptive.appwidget.components.density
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
class RemoteViewsActionTileTest {

    private val context: Context = ApplicationProvider.getApplicationContext()
    private val taps = RemoteViewsActions(context, widgetName = "test_action_tile_widget")

    @Test
    fun activeTile_usesPrimaryContainerAndOnPrimaryContainerAtFullOpacity() {
        val tile =
            IconTile(
                icon = GLYPH,
                label = "Garage Door",
                action = ACTION,
                subtitle = TemplateText("Open"),
                isActive = true,
            )

        val cell = inflateInRow(tile, textLines = 3, isLast = false)
        val container = tileContainer(cell)
        val glyph = glyphView(cell)
        val label = labelView(cell)
        val caption = captionView(cell)
        val onPrimaryContainer =
            context.getColor(R.color.glance_adaptive_appwidget_remoteviews_on_primary_container)
        val density = context.density

        assertThat(container.visibility).isEqualTo(View.VISIBLE)
        assertThat(shadowOf(container.background).createdFromResId)
            .isEqualTo(R.drawable.glance_adaptive_appwidget_remoteviews_tile_background)
        assertThat(container.gravity).isEqualTo(Gravity.TOP or Gravity.START)
        assertThat(container.paddingLeft).isEqualTo(ActionTileDefaults.Padding.toPx(density))
        assertThat(container.paddingTop).isEqualTo(ActionTileDefaults.Padding.toPx(density))
        assertThat(container.paddingRight).isEqualTo(ActionTileDefaults.Padding.toPx(density))
        assertThat(container.paddingBottom).isEqualTo(ActionTileDefaults.Padding.toPx(density))

        assertThat(glyph.maxWidth).isEqualTo(ActionTileDefaults.GlyphSize.toPx(density))
        assertThat(glyph.maxHeight).isEqualTo(ActionTileDefaults.GlyphSize.toPx(density))
        assertThat(glyph.imageTintList?.defaultColor).isEqualTo(onPrimaryContainer)

        assertThat(label.visibility).isEqualTo(View.VISIBLE)
        assertThat(label.text.toString()).isEqualTo("Garage Door")
        assertThat(label.maxLines).isEqualTo(2)
        assertThat(label.currentTextColor).isEqualTo(onPrimaryContainer)

        assertThat(caption.visibility).isEqualTo(View.VISIBLE)
        assertThat(caption.text.toString()).isEqualTo("Open")
        assertThat(caption.currentTextColor).isEqualTo(onPrimaryContainer)
        assertThat(caption.alpha).isEqualTo(1f)
        assertThat(container.contentDescription.toString()).isEqualTo("Garage Door, Open")
        assertThat(container.hasOnClickListeners()).isTrue()
    }

    @Test
    fun inactiveTile_usesSurfaceContainerHighestOnSurfaceAndOnSurfaceVariant() {
        val tile =
            IconTile(
                icon = GLYPH,
                label = "Bedroom",
                action = ACTION,
                subtitle = TemplateText("Off"),
                isActive = false,
            )

        val cell = inflateInRow(tile, textLines = 3, isLast = true)
        val container = tileContainer(cell)
        val glyph = glyphView(cell)
        val label = labelView(cell)
        val caption = captionView(cell)

        assertThat(shadowOf(container.background).createdFromResId)
            .isEqualTo(R.drawable.glance_adaptive_appwidget_remoteviews_tile_inactive_background)
        assertThat(glyph.imageTintList?.defaultColor)
            .isEqualTo(
                context.getColor(R.color.glance_adaptive_appwidget_remoteviews_on_surface_variant)
            )
        assertThat(label.currentTextColor)
            .isEqualTo(context.getColor(R.color.glance_adaptive_appwidget_remoteviews_on_surface))
        assertThat(caption.currentTextColor)
            .isEqualTo(
                context.getColor(R.color.glance_adaptive_appwidget_remoteviews_on_surface_variant)
            )
        assertThat(caption.alpha).isEqualTo(1f)
    }

    @Test
    fun glyphOnlyTile_centersGlyphWithCompactPaddingAndHidesText() {
        val tile =
            IconTile(
                icon = GLYPH,
                label = "Garage Door",
                action = ACTION,
                subtitle = TemplateText("Open"),
                isActive = true,
            )

        val cell = inflateInRow(tile, textLines = 0, isLast = true, widthDp = 80, heightDp = 64)
        val container = tileContainer(cell)
        val glyph = glyphView(cell)
        val expectedPaddingPx = ActionTileDefaults.IconOnlyPadding.toPx(context.density)

        assertThat(container.gravity).isEqualTo(Gravity.CENTER)
        assertThat(container.paddingLeft).isEqualTo(expectedPaddingPx)
        assertThat(container.paddingTop).isEqualTo(expectedPaddingPx)
        assertThat(textGroup(cell).visibility).isEqualTo(View.GONE)
        assertThat(labelView(cell).visibility).isEqualTo(View.GONE)
        assertThat(captionView(cell).visibility).isEqualTo(View.GONE)
        assertThat(container.contentDescription.toString()).isEqualTo("Garage Door, Open")

        // Glyph sits centered inside the container bounds.
        val centerX = (glyph.left + glyph.right) / 2f
        val centerY = (glyph.top + glyph.bottom) / 2f
        assertThat(centerX).isWithin(1.5f).of(container.width / 2f)
        assertThat(centerY).isWithin(1.5f).of(container.height / 2f)
    }

    @Test
    fun textLineBudget_capsLabelAndCaptionByRowHeightAndFontScale() {
        // Unknown height defaults to MaxTextLines (3).
        assertThat(ActionTileDefaults.textLines(rowHeightDp = null, fontScale = 1f)).isEqualTo(3)
        // H2 row (132 - 24 = 108 dp) fits all 3 lines.
        assertThat(ActionTileDefaults.textLines(rowHeightDp = 108f, fontScale = 1f)).isEqualTo(3)
        // H4 two-row height under a search bar (~87 dp) fits 2 lines.
        assertThat(ActionTileDefaults.textLines(rowHeightDp = 87f, fontScale = 1f)).isEqualTo(2)
        // At fontScale 2x, 87 dp leaves 43 dp / 32 dp = 1 line.
        assertThat(ActionTileDefaults.textLines(rowHeightDp = 87f, fontScale = 2f)).isEqualTo(1)
        // Tight row (50 dp < 60 dp LabelledTileMinHeight) drops to glyph-only (0 lines).
        assertThat(ActionTileDefaults.textLines(rowHeightDp = 50f, fontScale = 1f)).isEqualTo(0)

        // Without caption: label uses up to 3 lines.
        val noCaptionThreeLines =
            inflateInRow(IconTile(GLYPH, "Main Garage Door Control"), textLines = 3, isLast = true)
        assertThat(labelView(noCaptionThreeLines).maxLines).isEqualTo(3)
        assertThat(captionView(noCaptionThreeLines).visibility).isEqualTo(View.GONE)

        // With caption in a 2-line row: 1 line label + 1 line caption.
        val twoLineWithCaption =
            inflateInRow(
                IconTile(GLYPH, "Bedroom", subtitle = TemplateText("Off")),
                textLines = 2,
                isLast = true,
            )
        assertThat(labelView(twoLineWithCaption).maxLines).isEqualTo(1)
        assertThat(captionView(twoLineWithCaption).visibility).isEqualTo(View.VISIBLE)

        // With caption in a 1-line row: caption drops so label keeps its line.
        val oneLineWithCaption =
            inflateInRow(
                IconTile(GLYPH, "Bedroom", subtitle = TemplateText("Off")),
                textLines = 1,
                isLast = true,
            )
        assertThat(labelView(oneLineWithCaption).maxLines).isEqualTo(1)
        assertThat(captionView(oneLineWithCaption).visibility).isEqualTo(View.GONE)
    }

    @Test
    fun emptyCell_hidesTileAndKeepsHorizontalSpacing() {
        val spaced = inflateInRow(tile = null, textLines = 3, isLast = false)
        val last = inflateInRow(tile = null, textLines = 3, isLast = true)
        val expectedGapPx = ActionTileDefaults.GridSpacing.toPx(context.density)

        assertThat(tileContainer(spaced).visibility).isEqualTo(View.INVISIBLE)
        assertThat(tileContainer(last).visibility).isEqualTo(View.INVISIBLE)
        assertThat((spaced.layoutParams as ViewGroup.MarginLayoutParams).marginEnd)
            .isEqualTo(expectedGapPx)
        assertThat((last.layoutParams as ViewGroup.MarginLayoutParams).marginEnd).isEqualTo(0)
    }

    @Test
    fun inertTile_omitsClickAndAppliesCaptionStrikethrough() {
        val inert =
            IconTile(
                icon = GLYPH,
                label = "Front Lock",
                action = null,
                subtitle = TemplateText("Offline", isStruckThrough = true),
                isActive = false,
            )

        val cell = inflateInRow(inert, textLines = 3, isLast = true)
        val container = tileContainer(cell)
        val captionText = captionView(cell).text as Spanned

        assertThat(container.hasOnClickListeners()).isFalse()
        assertThat(container.contentDescription.toString()).isEqualTo("Front Lock, Offline")
        assertThat(captionText.getSpans(0, captionText.length, StrikethroughSpan::class.java))
            .isNotEmpty()
    }

    @Test
    fun reapply_switchesBetweenGlyphOnlyAndLabelledCleanly() {
        val tile = IconTile(GLYPH, "Camera", ACTION, subtitle = TemplateText("On"), isActive = true)
        val parent = LinearLayout(context).apply { orientation = LinearLayout.HORIZONTAL }
        val view =
            buildActionTileRemoteViews(taps, tile, textLines = 3, isLast = true)
                .apply(context, parent)

        assertThat(tileContainer(view).gravity).isEqualTo(Gravity.TOP or Gravity.START)
        assertThat(textGroup(view).visibility).isEqualTo(View.VISIBLE)

        buildActionTileRemoteViews(taps, tile, textLines = 0, isLast = true).reapply(context, view)
        assertThat(tileContainer(view).gravity).isEqualTo(Gravity.CENTER)
        assertThat(textGroup(view).visibility).isEqualTo(View.GONE)

        buildActionTileRemoteViews(taps, tile, textLines = 2, isLast = true).reapply(context, view)
        assertThat(tileContainer(view).gravity).isEqualTo(Gravity.TOP or Gravity.START)
        assertThat(textGroup(view).visibility).isEqualTo(View.VISIBLE)
        assertThat(labelView(view).maxLines).isEqualTo(1)
        assertThat(captionView(view).visibility).isEqualTo(View.VISIBLE)
    }

    private fun inflateInRow(
        tile: IconTile?,
        textLines: Int,
        isLast: Boolean,
        widthDp: Int = 80,
        heightDp: Int = 108,
    ): View {
        val row = LinearLayout(context).apply { orientation = LinearLayout.HORIZONTAL }
        val cell =
            buildActionTileRemoteViews(taps, tile, textLines = textLines, isLast = isLast)
                .apply(context, row)
        row.addView(cell)
        val density = context.density
        row.measure(
            MeasureSpec.makeMeasureSpec(widthDp.dp.toPx(density), MeasureSpec.EXACTLY),
            MeasureSpec.makeMeasureSpec(heightDp.dp.toPx(density), MeasureSpec.EXACTLY),
        )
        row.layout(0, 0, row.measuredWidth, row.measuredHeight)
        return cell
    }

    private fun tileContainer(cell: View): LinearLayout =
        cell.findViewById(R.id.glance_adaptive_appwidget_remoteviews_action_tile)

    private fun glyphView(cell: View): ImageView =
        cell.findViewById(R.id.glance_adaptive_appwidget_remoteviews_action_tile_glyph)

    private fun textGroup(cell: View): View =
        cell.findViewById(R.id.glance_adaptive_appwidget_remoteviews_action_tile_text)

    private fun labelView(cell: View): TextView =
        cell.findViewById(R.id.glance_adaptive_appwidget_remoteviews_action_tile_label)

    private fun captionView(cell: View): TextView =
        cell.findViewById(R.id.glance_adaptive_appwidget_remoteviews_action_tile_caption)

    companion object {
        private const val GLYPH = android.R.drawable.ic_menu_compass
        private val ACTION = GlanceAdaptiveAction.DeeplinkAction(Uri.parse("app://action-tile"))
    }
}
