/*
 * Copyright 2022 The Android Open Source Project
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

package androidx.emoji2.emojipicker

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.content.res.Resources
import android.graphics.Rect
import android.graphics.Typeface
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.util.SparseArray
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.Window
import android.widget.ImageView
import android.widget.PopupWindow
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.isVisible
import androidx.emoji2.emojipicker.R as EmojiPickerViewR
import androidx.emoji2.emojipicker.test.R
import androidx.emoji2.text.EmojiCompat
import androidx.emoji2.text.MetadataRepo
import androidx.recyclerview.widget.GridLayoutManager
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import androidx.test.core.app.ApplicationProvider
import androidx.test.espresso.Espresso.onView
import androidx.test.espresso.PerformException
import androidx.test.espresso.UiController
import androidx.test.espresso.ViewAction
import androidx.test.espresso.action.ViewActions.click
import androidx.test.espresso.action.ViewActions.longClick
import androidx.test.espresso.assertion.ViewAssertions.doesNotExist
import androidx.test.espresso.assertion.ViewAssertions.matches
import androidx.test.espresso.contrib.RecyclerViewActions
import androidx.test.espresso.matcher.BoundedMatcher
import androidx.test.espresso.matcher.RootMatchers.hasWindowLayoutParams
import androidx.test.espresso.matcher.ViewMatchers.isAssignableFrom
import androidx.test.espresso.matcher.ViewMatchers.isDescendantOfA
import androidx.test.espresso.matcher.ViewMatchers.isDisplayed
import androidx.test.espresso.matcher.ViewMatchers.withId
import androidx.test.espresso.util.HumanReadables
import androidx.test.ext.junit.rules.ActivityScenarioRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.filters.LargeTest
import androidx.test.filters.SdkSuppress
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import kotlin.math.abs
import org.hamcrest.CoreMatchers.allOf
import org.hamcrest.CoreMatchers.sameInstance
import org.hamcrest.Description
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.ExternalResource
import org.junit.runner.RunWith

class EmojiPickerViewTestActivity : Activity() {
    lateinit var emojiPickerView: EmojiPickerView

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        requestWindowFeature(Window.FEATURE_NO_TITLE)
        setContentView(R.layout.inflation_test)

        emojiPickerView = findViewById(R.id.emojiPickerTest)
        ViewCompat.setOnApplyWindowInsetsListener(emojiPickerView.parent as View) { v, windowInsets
            ->
            val insets = windowInsets.getInsets(WindowInsetsCompat.Type.systemBars())
            v.setPadding(insets.left, insets.top, insets.right, insets.bottom)
            WindowInsetsCompat.CONSUMED
        }
    }
}

@LargeTest
@RunWith(AndroidJUnit4::class)
class EmojiPickerViewTest {
    private lateinit var context: Context

    /**
     * Clears the recent emojis and sticky variants saved by earlier tests, and waits for
     * [EmojiCompat] to finish loading. Runs before the activity is launched, because the picker
     * reads these preferences when it's created, and otherwise [EmojiCompat] finishes loading
     * ~500ms after the first activity resumes and calls `notifyDataSetChanged()` mid-test (which
     * inserts compat-rendered emojis on older API levels and shifts adapter positions during
     * scrolling).
     */
    @get:Rule(order = 0)
    val resetPickerStateRule =
        object : ExternalResource() {
            override fun before() {
                ApplicationProvider.getApplicationContext<Context>()
                    .getSharedPreferences(
                        StickyVariantProvider.PREFERENCES_FILE_NAME,
                        Context.MODE_PRIVATE,
                    )
                    .edit()
                    .clear()
                    .commit()
                EmojiFontRevisionUtil.setEmoji3dFontRevisionForTesting(null)
                if (EmojiCompat.isConfigured()) {
                    val emojiCompat = EmojiCompat.get()
                    val loaded = CountDownLatch(1)
                    emojiCompat.registerInitCallback(
                        object : EmojiCompat.InitCallback() {
                            override fun onInitialized() {
                                loaded.countDown()
                            }

                            override fun onFailed(throwable: Throwable?) {
                                loaded.countDown()
                            }
                        }
                    )
                    if (emojiCompat.loadState == EmojiCompat.LOAD_STATE_DEFAULT) {
                        emojiCompat.load()
                    }
                    assertTrue(loaded.await(10, TimeUnit.SECONDS))
                }
            }
        }

    @get:Rule(order = 1)
    val activityTestRule = ActivityScenarioRule(EmojiPickerViewTestActivity::class.java)

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        // EmojiPickerView loads the bundled emoji list on a background coroutine before inflating
        // its header and body RecyclerViews on the main thread. Wait until inflation completes.
        awaitInflated { it.emojiPickerView }
    }

    @Test
    fun testCustomEmojiPickerView_rendered() {
        activityTestRule.scenario.onActivity {
            val mEmojiPickerView = it.findViewById<EmojiPickerView>(R.id.emojiPickerTest)
            assertTrue(mEmojiPickerView.isVisible)
            assertEquals(10, mEmojiPickerView.emojiGridColumns)
        }
    }

    @Test
    fun testEmojiPickerView_preWarmsFontRevisionBeforeAnyPopup() {
        // resetPickerStateRule cleared the cache before EmojiPickerViewTestActivity launched, and
        // setUp() waited for EmojiPickerView to finish inflating. No popup has been opened; wait
        // for the concurrent pre-warm coroutine to populate the cache.
        val deadline = SystemClock.uptimeMillis() + PRE_WARM_TIMEOUT_MS
        while (
            EmojiFontRevisionUtil.getCachedFontRevisionForTesting() == null &&
                SystemClock.uptimeMillis() < deadline
        ) {
            SystemClock.sleep(PRE_WARM_POLL_INTERVAL_MS)
        }
        assertNotNull(
            "EmojiPickerView did not pre-warm the emoji font revision",
            EmojiFontRevisionUtil.getCachedFontRevisionForTesting(),
        )
    }

    @Test
    fun testCustomEmojiPickerView_noVariant() {
        onView(createEmojiViewMatcher(GRINNING_FACE)).check { targetView, noViewFoundException ->
            targetView ?: throw noViewFoundException
            assertFalse(targetView.isLongClickable)
        }
    }

    @Test
    @SdkSuppress(minSdkVersion = 24)
    fun testCustomEmojiPickerView_hasVariant() {
        scrollToEmoji(NOSE_EMOJI)
        // Look the view up through Espresso, which reads the hierarchy on the main thread once the
        // scroll's layout pass is done. Walking the hierarchy from the test thread right after the
        // scroll can miss the newly laid out view.
        onView(createEmojiViewMatcher(NOSE_EMOJI)).check { targetView, noViewFoundException ->
            targetView ?: throw noViewFoundException
            assertTrue(targetView.isLongClickable)
        }
    }

    @Test
    @SdkSuppress(minSdkVersion = 24)
    fun testStickyVariant_displayAndSaved() {
        // Scroll to the nose emoji, long click then select nose in dark skin tone
        scrollToEmoji(NOSE_EMOJI)
        onView(createEmojiViewMatcher(NOSE_EMOJI)).perform(longClick())
        onView(createEmojiViewMatcher(NOSE_EMOJI_DARK))
            .inRoot(hasWindowLayoutParams())
            .perform(click())
        onView(createEmojiViewMatcher(NOSE_EMOJI_DARK)).check(matches(isDisplayed()))
        // Switch back to clear saved preference
        onView(createEmojiViewMatcher(NOSE_EMOJI_DARK)).perform(longClick())
        onView(createEmojiViewMatcher(NOSE_EMOJI)).inRoot(hasWindowLayoutParams()).perform(click())
        onView(createEmojiViewMatcher(NOSE_EMOJI)).check(matches(isDisplayed()))
    }

    @Test
    @SdkSuppress(minSdkVersion = 26)
    fun testStickyVariant_pickerInsidePopupWindow() {
        val host = showEmojiPickerInPopupWindow()
        try {
            val noseBounds = longClickEmojiIn(host, NOSE_EMOJI)
            // The variants are in a window of their own, right above the long clicked emoji. The
            // tolerance is less than the height of the emoji, so that a popup covering it fails.
            onView(createEmojiViewMatcher(NOSE_EMOJI_DARK))
                .inRoot(hasWindowLayoutParams())
                .check { view, noViewFoundException ->
                    view ?: throw noViewFoundException
                    val popupBounds = view.rootView.screenBounds()
                    assertTrue(
                        "Variant popup $popupBounds is not above the emoji $noseBounds",
                        noseBounds.centerX() in popupBounds.left..popupBounds.right &&
                            abs(popupBounds.bottom - noseBounds.top) < noseBounds.height() / 2,
                    )
                }
                .perform(click())
            onView(allOf(createEmojiViewMatcher(NOSE_EMOJI_DARK), isInside(host)))
                .check(matches(isDisplayed()))
        } finally {
            activityTestRule.scenario.onActivity { host.window.dismiss() }
        }
    }

    @Test
    @SdkSuppress(minSdkVersion = 26)
    fun testVariantPopup_dismissedWithHostPopupWindow() {
        val host = showEmojiPickerInPopupWindow()
        try {
            longClickEmojiIn(host, NOSE_EMOJI)
            onView(createEmojiViewMatcher(NOSE_EMOJI_DARK))
                .inRoot(hasWindowLayoutParams())
                .check(matches(isDisplayed()))
        } finally {
            activityTestRule.scenario.onActivity { host.window.dismiss() }
        }
        onView(createEmojiViewMatcher(NOSE_EMOJI_DARK))
            .inRoot(hasWindowLayoutParams())
            .check(doesNotExist())
    }

    @Test
    @SdkSuppress(minSdkVersion = 24)
    fun testStickyVariant_staleMappingFallsBackToBaseEmoji() {
        val categorizedEmojiData = BundledEmojiListLoader.getCategorizedEmojiData()
        val stickyVariantProvider = StickyVariantProvider(context)
        fun currentEmojis(): List<String> =
            EmojiPickerView.buildCategoryItemGroups(categorizedEmojiData, stickyVariantProvider)
                .flatMap { it.getAll() }
                .filterIsInstance<EmojiViewData>()
                .map { it.emoji }
        try {
            // Persist a stale mapping where the saved variant is not in NOSE_EMOJI's variants
            stickyVariantProvider.update(NOSE_EMOJI, BAT)
            val staleItems = currentEmojis()
            assertTrue(NOSE_EMOJI in staleItems)
            assertEquals(1, staleItems.count { it == BAT })

            // Valid variant mapping should still be honored
            stickyVariantProvider.update(NOSE_EMOJI, NOSE_EMOJI_DARK)
            val validItems = currentEmojis()
            assertTrue(NOSE_EMOJI_DARK in validItems)
            assertFalse(NOSE_EMOJI in validItems)
        } finally {
            stickyVariantProvider.update(NOSE_EMOJI, NOSE_EMOJI)
        }
    }

    @Test
    fun testHeader_highlightCurrentCategory() {
        disableRecent()
        assertSelectedHeaderIndex(0)
        scrollEmojiRowToTop(NOSE_EMOJI)
        assertSelectedHeaderIndex(1)
        scrollEmojiRowToTop(BAT)
        assertSelectedHeaderIndex(3)
        scrollEmojiRowToTop(KEY)
        assertSelectedHeaderIndex(7)
    }

    @SdkSuppress(maxSdkVersion = 34) // b/427259390
    @Test
    fun testHeader_clickingIconWillScrollToCategory() {
        onView(createEmojiViewMatcher(STRAWBERRY)).check { view, _ -> assertNull(view) }

        onView(withId(EmojiPickerViewR.id.emoji_picker_header))
            .perform(
                RecyclerViewActions.actionOnItemAtPosition<RecyclerView.ViewHolder>(4, click())
            )

        onView(createEmojiViewMatcher(STRAWBERRY)).check { view, _ -> assertNotNull(view) }
        assertSelectedHeaderIndex(4)
    }

    @Test(expected = UnsupportedOperationException::class)
    fun testAddView_throwsException() {
        activityTestRule.scenario.onActivity { it.emojiPickerView.addView(View(context)) }
    }

    @Test
    fun testSetGridAttributes_laidOutBeforeEmojiListLoaded_appliedOnceLoaded() {
        val loadGate = CountDownLatch(1)
        val laidOut = CountDownLatch(1)
        lateinit var emojiPickerView: EmojiPickerView
        try {
            activityTestRule.scenario.onActivity {
                // Put the loader back in its cold start state and hold the load, so that the view
                // is laid out while the first EmojiPickerView of the process is still loading.
                BundledEmojiListLoader.resetForTesting()
                emojiPickerView = EmojiPickerView(LoadBlockingContext(it, loadGate))
                emojiPickerView.addOnLayoutChangeListener { _, _, _, _, _, _, _, _, _ ->
                    laidOut.countDown()
                }
                it.setContentView(emojiPickerView)
            }
            assertTrue(laidOut.await(10, TimeUnit.SECONDS))
            activityTestRule.scenario.onActivity {
                assertTrue(emojiPickerView.isLaidOut)
                assertThrows(IllegalStateException::class.java) {
                    BundledEmojiListLoader.getCategorizedEmojiData()
                }

                // Must not try to show the emoji list that is not loaded yet (b/543076361).
                emojiPickerView.emojiGridColumns = 5
                emojiPickerView.emojiGridRows = 3f
            }
        } finally {
            loadGate.countDown()
        }

        awaitInflated { emojiPickerView }
        activityTestRule.scenario.onActivity {
            assertEquals(5, emojiPickerView.bodySpanCount())
            assertEquals(3f, emojiPickerView.emojiGridRows)
        }
    }

    @Test
    fun testSetEmojiGridColumns_shownBeforeLaidOut_applied() {
        lateinit var emojiPickerView: EmojiPickerView
        activityTestRule.scenario.onActivity { emojiPickerView = EmojiPickerView(it) }
        // The view is never attached to a window, so it shows the emoji list without being laid
        // out.
        awaitInflated { emojiPickerView }

        activityTestRule.scenario.onActivity {
            assertFalse(emojiPickerView.isLaidOut)
            emojiPickerView.emojiGridColumns = 5
            assertEquals(5, emojiPickerView.bodySpanCount())
        }
    }

    @Test
    fun testEmojiCompatInitialized_beforeEmojiListShown_refreshesOnceShown() {
        val loadGate = CountDownLatch(1)
        val refreshed = CountDownLatch(1)
        val metadataRepoLoader = HoldingMetadataRepoLoader()
        val originalEmojiCompatLoaded = EmojiPickerView.emojiCompatLoaded
        var originalEmojiCompat: EmojiCompat? = null
        lateinit var emojiPickerView: EmojiPickerView
        try {
            try {
                activityTestRule.scenario.onActivity {
                    originalEmojiCompat =
                        if (EmojiCompat.isConfigured()) EmojiCompat.get() else null
                    // Put the process back in its cold start state: EmojiCompat is still loading
                    // and the emoji list is not loaded. Hold the load, so that EmojiCompat
                    // finishes loading before the view shows the emoji list.
                    EmojiPickerView.emojiCompatLoaded = false
                    EmojiCompat.reset(
                            object : EmojiCompat.Config(metadataRepoLoader) {}
                                // By default EmojiCompat does not load on API 35 and above.
                                .setUseAfterUpdatableSystemFonts(true)
                                // EmojiCompatInitializer calls load() on the current instance
                                // shortly after the first activity of the process resumes, which
                                // is only allowed with this strategy.
                                .setMetadataLoadStrategy(EmojiCompat.LOAD_STRATEGY_MANUAL)
                        )
                        .load()
                    BundledEmojiListLoader.resetForTesting()
                    emojiPickerView = EmojiPickerView(LoadBlockingContext(it, loadGate))
                    emojiPickerView.setOnHierarchyChangeListener(
                        object : ViewGroup.OnHierarchyChangeListener {
                            override fun onChildViewAdded(parent: View?, child: View?) {
                                // The view is showing the emoji list and sets the body adapter
                                // right after this. Observe that adapter as soon as the view is
                                // done, which is before the reload for EmojiCompat can refresh it.
                                Handler(Looper.getMainLooper()).post {
                                    emojiPickerView
                                        .bodyAdapter()
                                        .registerAdapterDataObserver(
                                            object : RecyclerView.AdapterDataObserver() {
                                                override fun onChanged() {
                                                    refreshed.countDown()
                                                }
                                            }
                                        )
                                }
                            }

                            override fun onChildViewRemoved(parent: View?, child: View?) {}
                        }
                    )
                }
                metadataRepoLoader.finishLoading()
                // EmojiCompat notifies the view on the main thread, ahead of this block.
                activityTestRule.scenario.onActivity {
                    assertTrue(EmojiPickerView.emojiCompatLoaded)
                    assertEquals(0, emojiPickerView.childCount)
                }
            } finally {
                loadGate.countDown()
            }

            // Must reload the emoji list with EmojiCompat and refresh the view once it is shown,
            // rather than refresh a view that is not shown yet or skip the refresh.
            assertTrue(refreshed.await(10, TimeUnit.SECONDS))
        } finally {
            activityTestRule.scenario.onActivity {
                EmojiCompat.reset(originalEmojiCompat)
                EmojiPickerView.emojiCompatLoaded = originalEmojiCompatLoaded
            }
        }
    }

    /** Waits until the [EmojiPickerView] returned by [emojiPickerView] has inflated its content. */
    private fun awaitInflated(emojiPickerView: (EmojiPickerViewTestActivity) -> EmojiPickerView) {
        val inflated = CountDownLatch(1)
        activityTestRule.scenario.onActivity {
            val view = emojiPickerView(it)
            if (view.childCount > 0) {
                inflated.countDown()
            } else {
                view.setOnHierarchyChangeListener(
                    object : ViewGroup.OnHierarchyChangeListener {
                        override fun onChildViewAdded(parent: View?, child: View?) {
                            inflated.countDown()
                        }

                        override fun onChildViewRemoved(parent: View?, child: View?) {}
                    }
                )
            }
        }
        assertTrue(inflated.await(10, TimeUnit.SECONDS))
    }

    private fun EmojiPickerView.bodySpanCount(): Int =
        (findViewById<RecyclerView>(EmojiPickerViewR.id.emoji_picker_body).layoutManager
                as GridLayoutManager)
            .spanCount

    private fun EmojiPickerView.bodyAdapter(): RecyclerView.Adapter<*> =
        findViewById<RecyclerView>(EmojiPickerViewR.id.emoji_picker_body).adapter!!

    /**
     * An [EmojiCompat.MetadataRepoLoader] that keeps [EmojiCompat] loading until [finishLoading] is
     * called, and then loads empty metadata.
     */
    private class HoldingMetadataRepoLoader : EmojiCompat.MetadataRepoLoader {
        @Volatile private var loaderCallback: EmojiCompat.MetadataRepoLoaderCallback? = null

        override fun load(loaderCallback: EmojiCompat.MetadataRepoLoaderCallback) {
            this.loaderCallback = loaderCallback
        }

        fun finishLoading() {
            loaderCallback!!.onLoaded(MetadataRepo.create(Typeface.DEFAULT))
        }
    }

    /**
     * A [Context] whose [getResources] blocks off the main thread until [gate] opens.
     * [BundledEmojiListLoader.load] starts by reading resources on a background thread, so this
     * holds the load of an [EmojiPickerView] created with this context, while the view itself keeps
     * working on the main thread.
     */
    private class LoadBlockingContext(base: Context, private val gate: CountDownLatch) :
        ContextWrapper(base) {
        override fun getResources(): Resources {
            if (Looper.myLooper() != Looper.getMainLooper()) {
                gate.await()
            }
            return super.getResources()
        }
    }

    private class HostPopup(val window: PopupWindow, val emojiPickerView: EmojiPickerView)

    /**
     * Shows a second [EmojiPickerView] in a [PopupWindow] over the middle of the activity, away
     * from the system bars, and waits for it to inflate.
     */
    private fun showEmojiPickerInPopupWindow(): HostPopup {
        lateinit var host: HostPopup
        activityTestRule.scenario.onActivity {
            val decorView = it.window.decorView
            val emojiPickerView = EmojiPickerView(it)
            val window =
                PopupWindow(
                    emojiPickerView,
                    decorView.width * 3 / 4,
                    decorView.height / 2,
                    /* focusable= */ true,
                )
            window.showAtLocation(decorView, Gravity.CENTER, 0, 0)
            host = HostPopup(window, emojiPickerView)
        }
        awaitInflated { host.emojiPickerView }
        return host
    }

    /**
     * Matches the views of the picker inside [host] only, so that an interaction can't silently
     * fall back to the activity's own picker.
     */
    private fun isInside(host: HostPopup) =
        isDescendantOfA(sameInstance<View>(host.emojiPickerView))

    /**
     * Scrolls the picker inside [host] to [emoji] and long clicks it.
     *
     * @return the bounds of the long clicked emoji on screen
     */
    private fun longClickEmojiIn(host: HostPopup, emoji: String): Rect {
        onView(allOf(withId(EmojiPickerViewR.id.emoji_picker_body), isInside(host)))
            .perform(RecyclerViewActions.scrollToHolder(createEmojiViewHolderMatcher(emoji)))
        val bounds = Rect()
        onView(allOf(createEmojiViewMatcher(emoji), isInside(host)))
            .check { view, noViewFoundException ->
                view ?: throw noViewFoundException
                bounds.set(view.screenBounds())
            }
            .perform(longClick())
        return bounds
    }

    private fun View.screenBounds(): Rect {
        val location = IntArray(2)
        getLocationOnScreen(location)
        return Rect(location[0], location[1], location[0] + width, location[1] + height)
    }

    private fun createEmojiViewHolderMatcher(emoji: String) =
        object :
            BoundedMatcher<RecyclerView.ViewHolder, EmojiViewHolder>(EmojiViewHolder::class.java) {
            override fun describeTo(description: Description) {}

            override fun matchesSafely(item: EmojiViewHolder) =
                (item.itemView as EmojiView).emoji == emoji
        }

    private fun createEmojiViewMatcher(emoji: String) =
        object : BoundedMatcher<View, EmojiView>(EmojiView::class.java) {
            override fun describeTo(description: Description) {}

            override fun matchesSafely(item: EmojiView) = item.emoji == emoji
        }

    private fun assertSelectedHeaderIndex(expected: Int) {
        onView(withId(EmojiPickerViewR.id.emoji_picker_header)).check { view, noViewFoundException
            ->
            view ?: throw noViewFoundException
            val rv = view as RecyclerView
            // Query via findViewHolderForAdapterPosition rather than rv.children so we read the
            // current ViewHolder for each tab and ignore any pre-change ViewHolder that
            // DefaultItemAnimator is still cross-fading out.
            val selectedIndex =
                (0 until rv.adapter!!.itemCount).single { index ->
                    rv.findViewHolderForAdapterPosition(index)!!
                        .itemView
                        .findViewById<ImageView>(EmojiPickerViewR.id.emoji_picker_header_icon)
                        .isSelected
                }
            assertEquals(expected, selectedIndex)
        }
    }

    private fun scrollToEmoji(emoji: String) =
        onView(withId(EmojiPickerViewR.id.emoji_picker_body))
            .perform(RecyclerViewActions.scrollToHolder(createEmojiViewHolderMatcher(emoji)))

    /**
     * Scrolls the body so the row containing [emoji] is as close to the top as the list allows (the
     * first row, unless the list end is reached). The header highlights the category of the first
     * completely visible item, and [scrollToEmoji] alone leaves the emoji at the bottom of the
     * screen, below the end of the previous category.
     */
    private fun scrollEmojiRowToTop(emoji: String) =
        onView(withId(EmojiPickerViewR.id.emoji_picker_body))
            .perform(scrollEmojiRowToTopAction(emoji))

    /**
     * A [ViewAction] that resolves the adapter position of [emoji] by binding view holders, reusing
     * one holder per view type the same way [RecyclerViewActions.scrollToHolder] does, rather than
     * by reading the currently attached children. It then jumps there with a zero offset in a
     * single layout pass.
     */
    private fun scrollEmojiRowToTopAction(emoji: String) =
        object : ViewAction {
            override fun getConstraints() =
                allOf(isAssignableFrom(RecyclerView::class.java), isDisplayed())

            override fun getDescription() = "scroll row containing $emoji to top"

            override fun perform(uiController: UiController, view: View) {
                val recyclerView = view as RecyclerView
                val adapter = recyclerView.adapter!!
                val holdersByViewType = SparseArray<RecyclerView.ViewHolder>()
                val position =
                    (0 until adapter.itemCount).firstOrNull { pos ->
                        val viewType = adapter.getItemViewType(pos)
                        val holder =
                            holdersByViewType[viewType]
                                ?: adapter.createViewHolder(recyclerView, viewType).also {
                                    holdersByViewType.put(viewType, it)
                                }
                        adapter.bindViewHolder(holder, pos)
                        (holder.itemView as? EmojiView)?.emoji == emoji
                    }
                        ?: throw PerformException.Builder()
                            .withActionDescription(description)
                            .withViewDescription(HumanReadables.describe(view))
                            .withCause(
                                IllegalStateException(
                                    "No item with emoji $emoji among ${adapter.itemCount} items"
                                )
                            )
                            .build()
                (recyclerView.layoutManager as LinearLayoutManager).scrollToPositionWithOffset(
                    position,
                    0,
                )
                uiController.loopMainThreadUntilIdle()
            }
        }

    private fun disableRecent() {
        activityTestRule.scenario.onActivity {
            it.emojiPickerView.setRecentEmojiProvider(
                object : RecentEmojiProvider {
                    override fun recordSelection(emoji: String) {}

                    override suspend fun getRecentEmojiList(): List<String> = listOf()
                }
            )
        }
    }

    companion object {
        private const val PRE_WARM_TIMEOUT_MS = 10_000L
        private const val PRE_WARM_POLL_INTERVAL_MS = 20L
        const val GRINNING_FACE = "\uD83D\uDE00"
        const val NOSE_EMOJI = "\uD83D\uDC43"
        const val NOSE_EMOJI_DARK = "\uD83D\uDC43\uD83C\uDFFF"
        const val BAT = "\uD83E\uDD87"
        const val KEY = "\uD83D\uDD11"
        const val STRAWBERRY = "\uD83C\uDF53"
    }
}
