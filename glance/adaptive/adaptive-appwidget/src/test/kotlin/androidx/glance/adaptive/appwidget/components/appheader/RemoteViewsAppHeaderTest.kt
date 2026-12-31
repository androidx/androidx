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

package androidx.glance.adaptive.appwidget.components.appheader

import android.annotation.TargetApi
import android.content.Context
import android.content.ContextWrapper
import android.content.pm.ApplicationInfo
import android.content.pm.PackageManager
import android.content.res.Configuration
import android.content.res.Resources
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ColorFilter
import android.graphics.Paint
import android.graphics.PixelFormat
import android.graphics.Rect
import android.graphics.drawable.AdaptiveIconDrawable
import android.graphics.drawable.BitmapDrawable
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.Drawable
import android.net.Uri
import android.os.Build
import android.text.TextUtils
import android.view.View
import android.view.View.MeasureSpec
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.TextView
import androidx.compose.ui.unit.dp
import androidx.glance.adaptive.appwidget.R
import androidx.glance.adaptive.appwidget.components.RemoteViewsActions
import androidx.glance.adaptive.appwidget.components.TestNoOpActionCallback
import androidx.glance.adaptive.appwidget.components.density
import androidx.glance.adaptive.appwidget.components.toPx
import androidx.glance.adaptive.core.action.GlanceAdaptiveAction
import androidx.glance.adaptive.core.slots.IconButton
import androidx.test.core.app.ApplicationProvider
import com.google.common.truth.Truth.assertThat
import java.util.Locale
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.mockito.kotlin.any
import org.mockito.kotlin.doThrow
import org.mockito.kotlin.mock
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@Config(sdk = [Config.TARGET_SDK])
@RunWith(RobolectricTestRunner::class)
class RemoteViewsAppHeaderTest {

    private val context: Context = ApplicationProvider.getApplicationContext()
    private val taps = RemoteViewsActions(context, widgetName = "test_app_header_widget")

    @Before
    fun setUp() {
        AppHeaderDefaults.clearAppIconCache()
    }

    @Test
    @GraphicsMode(GraphicsMode.Mode.NATIVE)
    fun fullHeader_rendersCircularAppIconTitleAnd52x48ActionPill() {
        val squareIcon = ColorDrawable(Color.BLUE).apply { setBounds(1, 2, 3, 4) }
        val refresh = IconButton(GLYPH, "Refresh", ACTION)
        val root =
            inflate(
                title = "Smart Home",
                action = refresh,
                showTitle = true,
                showAction = true,
                widthDp = 320,
                appIconOverride = squareIcon,
            )
        val density = context.density
        val gapPx = AppHeaderDefaults.SlotGap.toPx(density)
        val iconView = iconView(root)
        val titleGap = titleGap(root)
        val titleView = titleView(root)
        val spacer = spacer(root)
        val actionGap = actionGap(root)
        val actionSlot = actionSlot(root)
        val actionButton = actionButton(root)!!
        val actionPill = actionPill(root)!!
        val actionGlyph = actionGlyph(root)!!

        // Source drawable bounds are restored after circular rasterization.
        assertThat(squareIcon.bounds).isEqualTo(Rect(1, 2, 3, 4))

        // App icon is 24x24 dp circular bitmap (transparent corner, opaque blue center).
        assertThat(iconView.visibility).isEqualTo(View.VISIBLE)
        assertThat(iconView.width).isEqualTo(AppHeaderDefaults.AppIconSize.toPx(density))
        assertThat(iconView.height).isEqualTo(AppHeaderDefaults.AppIconSize.toPx(density))
        assertThat(iconView.contentDescription).isNull()
        val renderedBitmap = (iconView.drawable as BitmapDrawable).bitmap
        assertThat(Color.alpha(renderedBitmap.getPixel(0, 0))).isEqualTo(0)
        assertThat(renderedBitmap.getPixel(renderedBitmap.width / 2, renderedBitmap.height / 2))
            .isEqualTo(Color.BLUE)

        // Title is 16 sp SemiBold onSurface, single line with end ellipsis and 4 dp leading gap.
        assertThat(titleGap.visibility).isEqualTo(View.VISIBLE)
        assertThat(titleGap.width).isEqualTo(gapPx)
        assertThat(titleView.visibility).isEqualTo(View.VISIBLE)
        assertThat(titleView.text.toString()).isEqualTo("Smart Home")
        assertThat(titleView.currentTextColor)
            .isEqualTo(context.getColor(R.color.glance_adaptive_appwidget_remoteviews_on_surface))
        assertThat(titleView.left).isEqualTo(iconView.right + gapPx)
        assertThat(titleView.paddingLeft).isEqualTo(0)
        assertThat(titleView.paddingRight).isEqualTo(0)
        assertThat(titleView.paddingTop)
            .isEqualTo(AppHeaderDefaults.TitleVerticalPadding.toPx(density))
        assertThat(titleView.paddingBottom)
            .isEqualTo(AppHeaderDefaults.TitleVerticalPadding.toPx(density))
        assertThat(titleView.maxLines).isEqualTo(1)
        assertThat(titleView.ellipsize).isEqualTo(TextUtils.TruncateAt.END)
        assertThat(spacer.visibility).isEqualTo(View.GONE)

        // Action is 52x48 dp touch target with centered 52x32 dp primaryContainer pill.
        assertThat(actionGap.visibility).isEqualTo(View.VISIBLE)
        assertThat(actionGap.width).isEqualTo(gapPx)
        assertThat(actionSlot.visibility).isEqualTo(View.VISIBLE)
        assertThat(actionSlot.left).isEqualTo(titleView.right + gapPx)
        assertThat(actionSlot.right).isEqualTo(root.width)
        assertThat(actionButton.width).isEqualTo(AppHeaderDefaults.ActionTouchWidth.toPx(density))
        assertThat(actionButton.height).isEqualTo(AppHeaderDefaults.ActionTouchHeight.toPx(density))
        assertThat(actionPill.height).isEqualTo(AppHeaderDefaults.ActionVisualHeight.toPx(density))
        assertThat(shadowOf(actionPill.background).createdFromResId)
            .isEqualTo(
                R.drawable.glance_adaptive_appwidget_remoteviews_app_header_action_background
            )
        assertThat(actionGlyph.width).isEqualTo(AppHeaderDefaults.ActionGlyphSize.toPx(density))
        assertThat(actionGlyph.height).isEqualTo(AppHeaderDefaults.ActionGlyphSize.toPx(density))
        assertThat(actionGlyph.imageTintList?.defaultColor)
            .isEqualTo(
                context.getColor(R.color.glance_adaptive_appwidget_remoteviews_on_primary_container)
            )
        assertThat(actionButton.contentDescription.toString()).isEqualTo("Refresh")
        assertThat(actionButton.hasOnClickListeners()).isTrue()
    }

    @Test
    fun fullHeader_rtl_mirrorsOrderWithEqualGaps() {
        val root =
            inflate(
                title = "Smart Home",
                action = IconButton(GLYPH, "Refresh", ACTION),
                showTitle = true,
                showAction = true,
                widthDp = 320,
                appIconOverride = ColorDrawable(Color.BLUE),
                layoutDirection = View.LAYOUT_DIRECTION_RTL,
            )
        val gapPx = AppHeaderDefaults.SlotGap.toPx(context.density)
        val iconView = iconView(root)
        val titleView = titleView(root)
        val actionSlot = actionSlot(root)

        assertThat(root.layoutDirection).isEqualTo(View.LAYOUT_DIRECTION_RTL)
        assertThat(actionSlot.left).isEqualTo(0)
        assertThat(titleView.left).isEqualTo(actionSlot.right + gapPx)
        assertThat(iconView.left).isEqualTo(titleView.right + gapPx)
        assertThat(iconView.right).isEqualTo(root.width)
        assertThat(titleView.paddingLeft).isEqualTo(0)
        assertThat(titleView.paddingRight).isEqualTo(0)
    }

    @Test
    fun nullAndBlankTitle_fallBackToManifestAppLabelAndPackageManagerIcon() {
        val appLabel = context.applicationInfo.loadLabel(context.packageManager).toString()
        val nullTitleRoot =
            inflate(
                title = null,
                action = null,
                showTitle = true,
                showAction = true,
                widthDp = 240,
            )
        assertThat(iconView(nullTitleRoot).visibility).isEqualTo(View.VISIBLE)
        assertThat(titleView(nullTitleRoot).visibility).isEqualTo(View.VISIBLE)
        assertThat(titleView(nullTitleRoot).text.toString()).isEqualTo(appLabel)
        assertThat(actionSlot(nullTitleRoot).visibility).isEqualTo(View.GONE)

        val blankTitleRoot =
            inflate(
                title = "   ",
                action = null,
                showTitle = true,
                showAction = true,
                widthDp = 240,
            )
        assertThat(titleView(blankTitleRoot).visibility).isEqualTo(View.VISIBLE)
        assertThat(titleView(blankTitleRoot).text.toString()).isEqualTo(appLabel)
    }

    @Test
    fun responsiveModes_hideActionAtW2ShowLogoOnlyAtW1AndPushActionWhenTitleHidden() {
        val refresh = IconButton(GLYPH, "Refresh", ACTION)
        val icon = ColorDrawable(Color.GREEN)
        val gapPx = AppHeaderDefaults.SlotGap.toPx(context.density)

        val w2 =
            inflate(
                title = "Smart Home Automation Hub",
                action = refresh,
                showTitle = true,
                showAction = false,
                widthDp = 153,
                appIconOverride = icon,
            )
        assertThat(iconView(w2).visibility).isEqualTo(View.VISIBLE)
        assertThat(titleGap(w2).visibility).isEqualTo(View.VISIBLE)
        assertThat(titleView(w2).visibility).isEqualTo(View.VISIBLE)
        assertThat(titleView(w2).right).isEqualTo(w2.width)
        assertThat(spacer(w2).visibility).isEqualTo(View.GONE)
        assertThat(actionGap(w2).visibility).isEqualTo(View.GONE)
        assertThat(actionSlot(w2).visibility).isEqualTo(View.GONE)

        val w1 =
            inflate(
                title = "Smart Home",
                action = refresh,
                showTitle = false,
                showAction = false,
                widthDp = 72,
                appIconOverride = icon,
            )
        assertThat(iconView(w1).visibility).isEqualTo(View.VISIBLE)
        assertThat(iconView(w1).left).isEqualTo(0)
        assertThat(iconView(w1).contentDescription.toString()).isEqualTo("Smart Home")
        assertThat(titleGap(w1).visibility).isEqualTo(View.GONE)
        assertThat(titleView(w1).visibility).isEqualTo(View.GONE)
        assertThat(spacer(w1).visibility).isEqualTo(View.GONE)
        assertThat(actionGap(w1).visibility).isEqualTo(View.GONE)
        assertThat(actionSlot(w1).visibility).isEqualTo(View.GONE)

        val iconAndAction =
            inflate(
                title = "Smart Home",
                action = refresh,
                showTitle = false,
                showAction = true,
                widthDp = 240,
                appIconOverride = icon,
            )
        assertThat(iconView(iconAndAction).visibility).isEqualTo(View.VISIBLE)
        assertThat(iconView(iconAndAction).left).isEqualTo(0)
        assertThat(iconView(iconAndAction).contentDescription.toString()).isEqualTo("Smart Home")
        assertThat(titleGap(iconAndAction).visibility).isEqualTo(View.GONE)
        assertThat(titleView(iconAndAction).visibility).isEqualTo(View.GONE)
        assertThat(spacer(iconAndAction).visibility).isEqualTo(View.VISIBLE)
        assertThat(spacer(iconAndAction).width).isGreaterThan(0)
        assertThat(actionGap(iconAndAction).visibility).isEqualTo(View.VISIBLE)
        assertThat(actionSlot(iconAndAction).visibility).isEqualTo(View.VISIBLE)
        assertThat(actionSlot(iconAndAction).left).isEqualTo(spacer(iconAndAction).right + gapPx)
        assertThat(actionSlot(iconAndAction).right).isEqualTo(iconAndAction.width)
    }

    @Test
    fun inertCallbackAndReapply_updateClickListenersAndIconAccessibilityDescription() {
        val icon = ColorDrawable(Color.CYAN)
        val tappable = IconButton(GLYPH, "Refresh", ACTION)
        val inert = IconButton(GLYPH, "Refresh", action = null)
        val parent = FrameLayout(context)

        val view =
            buildAppHeaderRemoteViews(
                    taps,
                    title = "Home",
                    action = tappable,
                    showTitle = false,
                    appIconOverride = icon,
                )
                .apply(context, parent)
        assertThat(actionButton(view)!!.hasOnClickListeners()).isTrue()
        assertThat(iconView(view).contentDescription.toString()).isEqualTo("Home")

        buildAppHeaderRemoteViews(
                taps,
                title = "Home",
                action = inert,
                showTitle = true,
                appIconOverride = icon,
            )
            .reapply(context, view)
        assertThat(actionButton(view)!!.hasOnClickListeners()).isFalse()
        assertThat(iconView(view).contentDescription).isNull()

        // CallbackAction is inert when widgetName is null and tappable when named.
        val callbackAction =
            IconButton(
                GLYPH,
                "Sync",
                GlanceAdaptiveAction.CallbackAction<TestNoOpActionCallback>(),
            )
        val unnamed =
            buildAppHeaderRemoteViews(
                    RemoteViewsActions(context, widgetName = null),
                    title = "Home",
                    action = callbackAction,
                    appIconOverride = icon,
                )
                .apply(context, FrameLayout(context))
        assertThat(actionButton(unnamed)!!.hasOnClickListeners()).isFalse()

        val named =
            buildAppHeaderRemoteViews(
                    taps,
                    title = "Home",
                    action = callbackAction,
                    appIconOverride = icon,
                )
                .apply(context, FrameLayout(context))
        assertThat(actionButton(named)!!.hasOnClickListeners()).isTrue()
    }

    @Test
    fun narrowW3LongTitleWithAction_keepsActionPinnedToTrailingEdge() {
        val gapPx = AppHeaderDefaults.SlotGap.toPx(context.density)
        val root =
            inflate(
                title = "Smart Home Automation Hub Control Center",
                action = IconButton(GLYPH, "Refresh", ACTION),
                showTitle = true,
                showAction = true,
                widthDp = 200,
                appIconOverride = ColorDrawable(Color.BLUE),
            )
        val titleView = titleView(root)
        val actionSlot = actionSlot(root)

        assertThat(actionSlot.visibility).isEqualTo(View.VISIBLE)
        assertThat(actionSlot.right).isEqualTo(root.width)
        assertThat(titleView.right + gapPx).isEqualTo(actionSlot.left)
        assertThat(titleView.width).isGreaterThan(0)
    }

    @Test
    fun missingAppIcon_hidesIconAndCollapsesLeadingGaps() {
        val failingPm =
            mock<PackageManager> {
                on { getDrawable(any(), any(), any()) } doThrow Resources.NotFoundException()
                on { getDefaultActivityIcon() } doThrow Resources.NotFoundException()
            }
        val missingIconContext =
            object : ContextWrapper(context) {
                override fun getPackageManager(): PackageManager = failingPm
            }
        val missingIconTaps = RemoteViewsActions(missingIconContext, widgetName = "missing_icon")
        val refresh = IconButton(GLYPH, "Refresh", ACTION)

        val titleAndAction =
            inflateWithTaps(
                taps = missingIconTaps,
                title = "Smart Home",
                action = refresh,
                showTitle = true,
                showAction = true,
                widthDp = 240,
            )
        assertThat(iconView(titleAndAction).visibility).isEqualTo(View.GONE)
        assertThat(titleGap(titleAndAction).visibility).isEqualTo(View.GONE)
        assertThat(titleView(titleAndAction).left).isEqualTo(0)
        assertThat(actionGap(titleAndAction).visibility).isEqualTo(View.VISIBLE)
        assertThat(actionSlot(titleAndAction).right).isEqualTo(titleAndAction.width)

        val actionOnly =
            inflateWithTaps(
                taps = missingIconTaps,
                title = "Smart Home",
                action = refresh,
                showTitle = false,
                showAction = true,
                widthDp = 240,
            )
        assertThat(iconView(actionOnly).visibility).isEqualTo(View.GONE)
        assertThat(titleGap(actionOnly).visibility).isEqualTo(View.GONE)
        assertThat(titleView(actionOnly).visibility).isEqualTo(View.GONE)
        assertThat(spacer(actionOnly).visibility).isEqualTo(View.VISIBLE)
        assertThat(actionGap(actionOnly).visibility).isEqualTo(View.GONE)
        assertThat(actionSlot(actionOnly).right).isEqualTo(actionOnly.width)
    }

    @Test
    @TargetApi(Build.VERSION_CODES.O)
    @GraphicsMode(GraphicsMode.Mode.NATIVE)
    fun adaptiveIcon_rendersFullBleedCircleWithLayersAndRestoresChildBounds() {
        val background = ColorDrawable(Color.RED).apply { setBounds(1, 2, 3, 4) }
        val foreground = CenterDotDrawable(Color.GREEN).apply { setBounds(5, 6, 7, 8) }
        val adaptiveIcon = AdaptiveIconDrawable(background, foreground)

        val bitmap =
            AppHeaderDefaults.resolveAppIconBitmap(sizePx = 48, iconOverride = adaptiveIcon)

        assertThat(background.bounds).isEqualTo(Rect(1, 2, 3, 4))
        assertThat(foreground.bounds).isEqualTo(Rect(5, 6, 7, 8))
        // Corners outside the circular mask stay transparent.
        assertThat(Color.alpha(bitmap.getPixel(0, 0))).isEqualTo(0)
        // Outer circle ring shows the full-bleed background layer (no OEM squircle inset gap).
        assertThat(bitmap.getPixel(bitmap.width / 2, 2)).isEqualTo(Color.RED)
        // Center and an intermediate point at radius 10 px show the foreground layer (at edge = 48,
        // CenterDotDrawable's radius is 12 px with the 0.25 adaptive inset vs 8 px without it).
        assertThat(bitmap.getPixel(bitmap.width / 2, bitmap.height / 2)).isEqualTo(Color.GREEN)
        assertThat(bitmap.getPixel(bitmap.width / 2, bitmap.height / 2 - 10)).isEqualTo(Color.GREEN)
    }

    @Test
    @Config(sdk = [24])
    fun preApi26_inflatesHeaderCachesIconAndRestoresDrawableBounds() {
        val icon = ColorDrawable(Color.BLUE).apply { setBounds(2, 4, 6, 8) }
        val bitmap = AppHeaderDefaults.resolveAppIconBitmap(sizePx = 48, iconOverride = icon)

        assertThat(icon.bounds).isEqualTo(Rect(2, 4, 6, 8))
        assertThat(bitmap.width).isEqualTo(48)
        assertThat(bitmap.height).isEqualTo(48)

        val cached1 = AppHeaderDefaults.resolveAppIconBitmap(context, sizePx = 48)!!
        val cached2 = AppHeaderDefaults.resolveAppIconBitmap(context, sizePx = 48)!!
        assertThat(cached1).isSameInstanceAs(cached2)

        val root =
            inflate(
                title = "Home",
                action = IconButton(GLYPH, "Refresh", ACTION),
                showTitle = true,
                showAction = true,
                widthDp = 240,
            )
        assertThat(iconView(root).visibility).isEqualTo(View.VISIBLE)
        assertThat(titleView(root).text.toString()).isEqualTo("Home")
    }

    @Test
    fun resolveAppIconBitmap_cachesEvictsLruSeparatesConfigAndReplacesRecycled() {
        val first48 = AppHeaderDefaults.resolveAppIconBitmap(context, sizePx = 48)!!
        val second48 = AppHeaderDefaults.resolveAppIconBitmap(context, sizePx = 48)!!
        val first72 = AppHeaderDefaults.resolveAppIconBitmap(context, sizePx = 72)!!
        val third48 = AppHeaderDefaults.resolveAppIconBitmap(context, sizePx = 48)!!
        val overridden48 =
            AppHeaderDefaults.resolveAppIconBitmap(
                sizePx = 48,
                iconOverride = ColorDrawable(Color.YELLOW),
            )

        assertThat(first48).isSameInstanceAs(second48)
        assertThat(first72).isNotSameInstanceAs(first48)
        assertThat(first72.width).isEqualTo(72)
        assertThat(third48).isSameInstanceAs(first48)
        assertThat(overridden48).isNotSameInstanceAs(first48)

        // Separate configuration dimensions produce distinct cache entries.
        val nightContext =
            context.createConfigurationContext(
                Configuration(context.resources.configuration).apply {
                    uiMode =
                        (uiMode and Configuration.UI_MODE_NIGHT_MASK.inv()) or
                            Configuration.UI_MODE_NIGHT_YES
                }
            )
        val night48 = AppHeaderDefaults.resolveAppIconBitmap(nightContext, sizePx = 48)!!
        assertThat(night48).isNotSameInstanceAs(first48)

        val rtlContext =
            context.createConfigurationContext(
                Configuration(context.resources.configuration).apply {
                    setLayoutDirection(Locale.forLanguageTag("ar"))
                }
            )
        val rtl48 = AppHeaderDefaults.resolveAppIconBitmap(rtlContext, sizePx = 48)!!
        assertThat(rtl48).isNotSameInstanceAs(first48)

        // Filling beyond MAX_CACHED_ICONS evicts LRU entries without recycling them.
        AppHeaderDefaults.clearAppIconCache()
        val cap = AppHeaderDefaults.MAX_CACHED_ICONS
        val sizes = List(cap) { index -> 24 + index * 8 }
        val cached = sizes.map { size -> AppHeaderDefaults.resolveAppIconBitmap(context, size)!! }
        // Recycling an existing key when full replaces that key without evicting eldest cached[0].
        cached.last().recycle()
        val lastReplaced = AppHeaderDefaults.resolveAppIconBitmap(context, sizes.last())!!
        assertThat(lastReplaced).isNotSameInstanceAs(cached.last())
        assertThat(lastReplaced.isRecycled).isFalse()
        assertThat(AppHeaderDefaults.resolveAppIconBitmap(context, sizes.first()))
            .isSameInstanceAs(cached.first())

        // Inserting one more distinct size now evicts eldest (cached[1], since cached[0] was
        // touched) unrecycled.
        val overflowSize = 24 + cap * 8
        AppHeaderDefaults.resolveAppIconBitmap(context, overflowSize)!!
        assertThat(cached[1].isRecycled).isFalse()
        assertThat(AppHeaderDefaults.resolveAppIconBitmap(context, sizes[1]))
            .isNotSameInstanceAs(cached[1])
        assertThat(cached[2].isRecycled).isFalse()
    }

    @Test
    fun resolveAppIconBitmap_clampsExtremeSizes() {
        val icon = ColorDrawable(Color.BLUE)

        val tiny = AppHeaderDefaults.resolveAppIconBitmap(sizePx = 0, iconOverride = icon)
        assertThat(tiny.width).isEqualTo(2)
        assertThat(tiny.height).isEqualTo(2)

        val oversized =
            AppHeaderDefaults.resolveAppIconBitmap(
                sizePx = AppHeaderDefaults.MAX_APP_ICON_SIZE_PX + 100,
                iconOverride = icon,
            )
        assertThat(oversized.width).isEqualTo(AppHeaderDefaults.MAX_APP_ICON_SIZE_PX)
        assertThat(oversized.height).isEqualTo(AppHeaderDefaults.MAX_APP_ICON_SIZE_PX)
    }

    @Test
    @Config(sdk = [30])
    fun preApi31_preservesDynamicXmlTintOnActionGlyph() {
        val root =
            inflate(
                title = "Home",
                action = IconButton(GLYPH, "Refresh", ACTION),
                showTitle = true,
                showAction = true,
                widthDp = 240,
                appIconOverride = ColorDrawable(Color.MAGENTA),
            )

        val glyph = actionGlyph(root)!!
        assertThat(glyph.colorFilter).isNull()
        assertThat(glyph.imageTintList?.defaultColor)
            .isEqualTo(
                context.getColor(R.color.glance_adaptive_appwidget_remoteviews_on_primary_container)
            )
    }

    private fun inflate(
        title: String?,
        action: IconButton?,
        showTitle: Boolean,
        showAction: Boolean,
        widthDp: Int,
        appIconOverride: Drawable? = null,
        layoutDirection: Int = View.LAYOUT_DIRECTION_LTR,
    ): View =
        inflateWithTaps(
            taps = taps,
            title = title,
            action = action,
            showTitle = showTitle,
            showAction = showAction,
            widthDp = widthDp,
            appIconOverride = appIconOverride,
            layoutDirection = layoutDirection,
        )

    private fun inflateWithTaps(
        taps: RemoteViewsActions,
        title: String?,
        action: IconButton?,
        showTitle: Boolean,
        showAction: Boolean,
        widthDp: Int,
        appIconOverride: Drawable? = null,
        layoutDirection: Int = View.LAYOUT_DIRECTION_LTR,
    ): View {
        val targetContext = taps.context
        val previousFlags = targetContext.applicationInfo.flags
        if (layoutDirection == View.LAYOUT_DIRECTION_RTL) {
            targetContext.applicationInfo.flags = previousFlags or ApplicationInfo.FLAG_SUPPORTS_RTL
        }
        try {
            val parent = FrameLayout(targetContext).apply { this.layoutDirection = layoutDirection }
            val remoteViews =
                if (appIconOverride != null) {
                    buildAppHeaderRemoteViews(
                        taps = taps,
                        title = title,
                        action = action,
                        showTitle = showTitle,
                        showAction = showAction,
                        appIconOverride = appIconOverride,
                    )
                } else {
                    buildAppHeaderRemoteViews(
                        taps = taps,
                        title = title,
                        action = action,
                        showTitle = showTitle,
                        showAction = showAction,
                    )
                }
            val view =
                remoteViews.apply(targetContext, parent).apply {
                    this.layoutDirection = layoutDirection
                }
            parent.addView(view)
            val density = targetContext.density
            parent.measure(
                MeasureSpec.makeMeasureSpec(widthDp.dp.toPx(density), MeasureSpec.EXACTLY),
                MeasureSpec.makeMeasureSpec(0, MeasureSpec.UNSPECIFIED),
            )
            parent.layout(0, 0, parent.measuredWidth, parent.measuredHeight)
            return view
        } finally {
            targetContext.applicationInfo.flags = previousFlags
        }
    }

    private fun iconView(root: View): ImageView =
        root.findViewById(R.id.glance_adaptive_appwidget_remoteviews_app_header_icon)

    private fun titleGap(root: View): View =
        root.findViewById(R.id.glance_adaptive_appwidget_remoteviews_app_header_title_gap)

    private fun titleView(root: View): TextView =
        root.findViewById(R.id.glance_adaptive_appwidget_remoteviews_app_header_title)

    private fun spacer(root: View): View =
        root.findViewById(R.id.glance_adaptive_appwidget_remoteviews_app_header_spacer)

    private fun actionGap(root: View): View =
        root.findViewById(R.id.glance_adaptive_appwidget_remoteviews_app_header_action_gap)

    private fun actionSlot(root: View): ViewGroup =
        root.findViewById(R.id.glance_adaptive_appwidget_remoteviews_app_header_action_slot)

    private fun actionButton(root: View): View? =
        root.findViewById(R.id.glance_adaptive_appwidget_remoteviews_app_header_action)

    private fun actionPill(root: View): View? =
        root.findViewById(R.id.glance_adaptive_appwidget_remoteviews_app_header_action_pill)

    private fun actionGlyph(root: View): ImageView? =
        root.findViewById(R.id.glance_adaptive_appwidget_remoteviews_app_header_action_glyph)

    private class CenterDotDrawable(color: Int) : Drawable() {
        private val paint = Paint().apply { this.color = color }

        override fun draw(canvas: Canvas) {
            val b = bounds
            val cx = b.exactCenterX()
            val cy = b.exactCenterY()
            val radius = minOf(b.width(), b.height()) / 6f
            canvas.drawCircle(cx, cy, radius, paint)
        }

        override fun setAlpha(alpha: Int) {
            paint.alpha = alpha
        }

        override fun setColorFilter(colorFilter: ColorFilter?) {
            paint.colorFilter = colorFilter
        }

        @Deprecated("Deprecated in Java") override fun getOpacity(): Int = PixelFormat.TRANSLUCENT
    }

    companion object {
        private const val GLYPH = android.R.drawable.ic_menu_rotate
        private val ACTION = GlanceAdaptiveAction.DeeplinkAction(Uri.parse("app://refresh"))
    }
}
