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

package androidx.fragment.compose

import android.os.Bundle
import android.view.View
import android.widget.LinearLayout
import android.widget.TextView
import androidx.compose.material.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.core.os.bundleOf
import androidx.fragment.app.Fragment
import androidx.fragment.compose.test.EmptyTestActivity
import androidx.fragment.compose.test.R
import androidx.lifecycle.Lifecycle
import androidx.test.espresso.Espresso.onView
import androidx.test.espresso.assertion.ViewAssertions.matches
import androidx.test.espresso.matcher.ViewMatchers.isDisplayed
import androidx.test.espresso.matcher.ViewMatchers.withText
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.filters.LargeTest
import com.google.common.truth.Truth.assertThat
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@LargeTest
@RunWith(AndroidJUnit4::class)
class AndroidFragmentTest {
    @get:Rule val testRule = createAndroidComposeRule<EmptyTestActivity>()

    @Test
    fun showContent() {
        testRule.setContent { AndroidFragment<FragmentForCompose>() }

        testRule.waitForIdle()

        onView(withText("Show me on Screen")).check(matches(isDisplayed()))
    }

    @Test
    fun ensureArguments() {
        val name = "Molly"
        val bundle =
            @Suppress("DEPRECATION") // bundleOf is deprecated
            bundleOf("name" to name)
        testRule.setContent { AndroidFragment<FragmentForCompose>(arguments = bundle) }

        testRule.waitForIdle()

        onView(withText("My name is $name")).check(matches(isDisplayed()))
    }

    @Test
    fun restoreState() {
        val name = "Molly"
        val bundle =
            @Suppress("DEPRECATION") // bundleOf is deprecated
            bundleOf("name" to name)
        var stateChanger by mutableStateOf(0)
        testRule.setContent {
            if (stateChanger % 2 == 0) {
                AndroidFragment<FragmentForCompose>(arguments = bundle)
            } else {
                Text("No Fragment here")
            }
        }

        testRule.waitForIdle()

        onView(withText("My name is $name")).check(matches(isDisplayed()))

        testRule.runOnIdle { stateChanger = 1 }

        testRule.waitForIdle()
        testRule.onNodeWithText("No Fragment here").assertIsDisplayed()

        testRule.runOnIdle { stateChanger = 2 }

        testRule.waitForIdle()

        onView(withText("My name is $name")).check(matches(isDisplayed()))
    }

    @Test
    fun addAfterStateSaved() {
        lateinit var number: MutableState<Int>
        testRule.setContent {
            number = remember { mutableStateOf(0) }
            if (number.value > 0) {
                AndroidFragment<FragmentForCompose>()
            }
        }

        testRule.activityRule.scenario.moveToState(Lifecycle.State.CREATED)

        testRule.runOnIdle { number.value = 1 }

        testRule.waitForIdle()

        testRule.activityRule.scenario.moveToState(Lifecycle.State.RESUMED)

        onView(withText("Show me on Screen")).check(matches(isDisplayed()))

        testRule.runOnIdle { number.value = 0 }

        testRule.waitForIdle()

        // Validate that the fragment was removed
        val fragment =
            testRule.activity.supportFragmentManager.fragments.firstOrNull {
                it is FragmentForCompose
            }
        assertThat(fragment).isNull()
    }

    @Test
    fun addAndRemoveAfterStateSaved() {
        lateinit var number: MutableState<Int>
        testRule.setContent {
            number = remember { mutableStateOf(0) }
            if (number.value > 0) {
                AndroidFragment<FragmentForCompose>()
            }
        }

        testRule.activityRule.scenario.moveToState(Lifecycle.State.CREATED)

        testRule.runOnIdle { number.value = 1 }

        testRule.waitForIdle()

        testRule.runOnIdle { number.value = 0 }

        testRule.waitForIdle()

        testRule.activityRule.scenario.moveToState(Lifecycle.State.RESUMED)

        // Validate that the fragment was removed
        val fragment =
            testRule.activity.supportFragmentManager.fragments.firstOrNull {
                it is FragmentForCompose
            }
        assertThat(fragment).isNull()
    }

    @Test
    fun recomposeInsideKey() {

        lateinit var number: MutableState<Int>
        testRule.setContent {
            number = remember { mutableStateOf(0) }
            key(number.value) { AndroidFragment<FragmentForCompose>() }
        }

        testRule.waitForIdle()

        onView(withText("Show me on Screen")).check(matches(isDisplayed()))

        testRule.runOnIdle { number.value++ }

        testRule.waitForIdle()

        onView(withText("Show me on Screen")).check(matches(isDisplayed()))
    }

    @Test
    fun recomposeWhenSwapFragmentClass() {

        lateinit var clazz: MutableState<Class<out Fragment>>
        testRule.setContent {
            clazz = remember { mutableStateOf(FragmentForCompose::class.java) }
            AndroidFragment(
                clazz = clazz.value,
                arguments =
                    @Suppress("DEPRECATION") // bundleOf is deprecated
                    bundleOf("name" to clazz.value.simpleName),
            )
        }

        testRule.waitForIdle()

        onView(withText("My name is ${FragmentForCompose::class.simpleName}"))
            .check(matches(isDisplayed()))

        testRule.runOnIdle { clazz.value = FragmentForCompose2::class.java }

        testRule.waitForIdle()

        onView(withText("My name is ${FragmentForCompose2::class.simpleName}"))
            .check(matches(isDisplayed()))
    }

    @Test
    fun maxLifecycleLimitsFragmentLifecycle() {
        testRule.setContent {
            AndroidFragment<FragmentForCompose>(maxLifecycle = Lifecycle.State.STARTED)
        }

        testRule.waitForIdle()

        val fragment =
            testRule.activity.supportFragmentManager.fragments
                .filterIsInstance<FragmentForCompose>()
                .first()

        // Even though the Activity is RESUMED, the Fragment should be capped at STARTED
        assertThat(fragment.lifecycle.currentState).isEqualTo(Lifecycle.State.STARTED)
    }

    @Test
    fun updateMaxLifecycleRecomposes() {
        var maxState by mutableStateOf(Lifecycle.State.STARTED)

        testRule.setContent { AndroidFragment<FragmentForCompose>(maxLifecycle = maxState) }

        testRule.waitForIdle()

        val fragment =
            testRule.activity.supportFragmentManager.fragments
                .filterIsInstance<FragmentForCompose>()
                .first()

        assertThat(fragment.lifecycle.currentState).isEqualTo(Lifecycle.State.STARTED)

        // Update the maxLifecycle state
        testRule.runOnIdle { maxState = Lifecycle.State.RESUMED }
        testRule.waitForIdle()

        // Fragment should now be allowed to reach RESUMED
        assertThat(fragment.lifecycle.currentState).isEqualTo(Lifecycle.State.RESUMED)
    }

    @Test
    fun multipleComposeViewsWithSameContentDoNotCollide() {
        val fragments = mutableListOf<FragmentForCompose>()
        val content: @Composable () -> Unit = {
            AndroidFragment<FragmentForCompose> { fragments.add(it) }
        }

        // Two separate ComposeViews in the same Activity sharing the same content lambda
        // (e.g., RecyclerView items or sibling ComposeViews using a shared Composable) produce
        // the same currentCompositeKeyHash, so AndroidFragment must generate distinct dynamic
        // View IDs (0x00000001..0x00ffffff) instead of reusing currentCompositeKeyHash.
        val activity = testRule.activity
        lateinit var root: LinearLayout
        lateinit var composeView1: ComposeView
        lateinit var composeView2: ComposeView
        testRule.runOnUiThread {
            root = LinearLayout(activity).apply { orientation = LinearLayout.VERTICAL }
            composeView1 = ComposeView(activity).apply { setContent(content) }
            composeView2 = ComposeView(activity).apply { setContent(content) }
            root.addView(composeView1)
            root.addView(composeView2)
            activity.setContentView(root)
        }

        testRule.waitForIdle()

        assertThat(fragments).hasSize(2)
        assertThat(fragments[0]).isNotSameInstanceAs(fragments[1])
        val container1 = fragments[0].requireView().parent as View
        val container2 = fragments[1].requireView().parent as View
        assertThat(container1.id).isNotEqualTo(container2.id)
        // Verify both IDs are valid dynamic View IDs without a resource package byte.
        assertThat(container1.id).isGreaterThan(0)
        assertThat(container2.id).isGreaterThan(0)
        assertThat(container1.id ushr 24).isEqualTo(0)
        assertThat(container2.id ushr 24).isEqualTo(0)

        // Detach both ComposeViews and ensure disposal succeeds without IllegalStateException
        testRule.runOnUiThread {
            root.removeView(composeView1)
            root.removeView(composeView2)
        }
        testRule.waitForIdle()

        assertThat(activity.supportFragmentManager.fragments).isEmpty()
    }
}

class FragmentForCompose : Fragment(R.layout.content) {
    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        val name = arguments?.getString("name")
        if (name != null) {
            val textView = view.findViewById<TextView>(R.id.text)
            textView.text = "My name is $name"
        }
    }
}

class FragmentForCompose2 : Fragment(R.layout.content) {
    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        val name = arguments?.getString("name")
        if (name != null) {
            val textView = view.findViewById<TextView>(R.id.text)
            textView.text = "My name is $name"
        }
    }
}
