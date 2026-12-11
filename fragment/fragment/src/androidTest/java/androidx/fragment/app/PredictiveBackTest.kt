/*
 * Copyright 2023 The Android Open Source Project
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

package androidx.fragment.app

import android.os.Build
import android.transition.Fade
import android.transition.Transition
import android.view.ViewGroup
import android.window.BackEvent
import androidx.activity.BackEventCompat
import androidx.fragment.test.R
import androidx.lifecycle.Lifecycle
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.filters.LargeTest
import androidx.test.filters.SdkSuppress
import androidx.testutils.waitForExecution
import androidx.testutils.withActivity
import androidx.testutils.withUse
import com.google.common.truth.Truth.assertThat
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import org.junit.Test
import org.junit.runner.RunWith

@LargeTest
@SdkSuppress(minSdkVersion = Build.VERSION_CODES.UPSIDE_DOWN_CAKE)
@RunWith(AndroidJUnit4::class)
class PredictiveBackTest {

    @Test
    fun backOnLastRecordTest() {
        withUse(ActivityScenario.launch(SimpleContainerActivity::class.java)) {
            val fm = withActivity { supportFragmentManager }

            val fragment1 = StrictViewFragment()

            fm.beginTransaction()
                .replace(R.id.fragmentContainer, fragment1, "1")
                .setReorderingAllowed(true)
                .commit()
            executePendingTransactions()

            val fragment2 = StrictViewFragment()
            fm.beginTransaction()
                .replace(R.id.fragmentContainer, fragment2, "2")
                .setReorderingAllowed(true)
                .addToBackStack(null)
                .commit()
            executePendingTransactions()

            assertThat(fm.backStackEntryCount).isEqualTo(1)

            val dispatcher = withActivity { onBackPressedDispatcher }
            dispatcher.dispatchOnBackStarted(BackEventCompat(0.1F, 0.1F, 0.1F, BackEvent.EDGE_LEFT))
            executePendingTransactions()

            // In the broken case, the Activity will end here before we get to call onBackPressed
            // and trigger a cancellation.

            assertThat(fm.backStackEntryCount).isEqualTo(1)

            withActivity { dispatcher.onBackPressed() }
            executePendingTransactions()

            assertThat(fm.backStackEntryCount).isEqualTo(0)
        }
    }

    @Test
    fun backOnNoRecordDuringTransactionTest() {
        withUse(ActivityScenario.launch(SimpleContainerActivity::class.java)) {
            val fm = withActivity { supportFragmentManager }

            val fragment1 = StrictViewFragment()

            fm.beginTransaction()
                .replace(R.id.fragmentContainer, fragment1, "1")
                .setReorderingAllowed(true)
                .addToBackStack(null)
                .commit()
            executePendingTransactions()

            val fragment2 = StrictViewFragment()
            fm.beginTransaction()
                .replace(R.id.fragmentContainer, fragment2, "2")
                .setReorderingAllowed(true)
                .addToBackStack(null)
                .commit()
            executePendingTransactions()

            assertThat(fm.backStackEntryCount).isEqualTo(2)

            val dispatcher = withActivity { onBackPressedDispatcher }
            withActivity {
                dispatcher.dispatchOnBackStarted(
                    BackEventCompat(0.1F, 0.1F, 0.1F, BackEvent.EDGE_LEFT)
                )
                dispatcher.onBackPressed()
                dispatcher.dispatchOnBackStarted(
                    BackEventCompat(0.1F, 0.1F, 0.1F, BackEvent.EDGE_LEFT)
                )
                dispatcher.onBackPressed()
            }
            executePendingTransactions()

            assertThat(fm.backStackEntryCount).isEqualTo(0)
        }
    }

    @Test
    fun backOnNoRecordTest() {
        withUse(ActivityScenario.launch(SimpleContainerActivity::class.java)) {
            val fm = withActivity { supportFragmentManager }

            val fragment1 = StrictViewFragment()

            fm.beginTransaction()
                .replace(R.id.fragmentContainer, fragment1, "1")
                .setReorderingAllowed(true)
                .commit()
            executePendingTransactions()

            val dispatcher = withActivity { onBackPressedDispatcher }

            // We need a pending commit that doesn't include a fragment to mimic calling
            // system back while commit is pending.
            fm.beginTransaction().commit()

            dispatcher.dispatchOnBackStarted(BackEventCompat(0.1F, 0.1F, 0.1F, BackEvent.EDGE_LEFT))
            withActivity { dispatcher.onBackPressed() }

            assertThat(fm.backStackEntryCount).isEqualTo(0)
        }
    }

    @Test
    fun backSaveStateAfterInterruptedByExecutePendingTransactions() {
        withUse(ActivityScenario.launch(SimpleContainerActivity::class.java)) {
            val fm = withActivity { supportFragmentManager }

            val fragment1 = StrictViewFragment()

            fm.beginTransaction()
                .setReorderingAllowed(true)
                .replace(R.id.fragmentContainer, fragment1, "1")
                .setPrimaryNavigationFragment(fragment1)
                .commit()
            executePendingTransactions()

            val fragment2 = StrictViewFragment()
            fm.beginTransaction()
                .setReorderingAllowed(true)
                .replace(R.id.fragmentContainer, fragment2, "2")
                .setPrimaryNavigationFragment(fragment2)
                .addToBackStack("replacement")
                .commit()
            executePendingTransactions()

            assertThat(fm.backStackEntryCount).isEqualTo(1)

            val dispatcher = withActivity { onBackPressedDispatcher }
            withActivity {
                dispatcher.dispatchOnBackStarted(
                    BackEventCompat(0.1F, 0.1F, 0.1F, BackEvent.EDGE_LEFT)
                )
            }
            // Interrupt the back event by forcing all pending transactions to be executed
            executePendingTransactions()

            assertThat(fm.backStackEntryCount).isEqualTo(1)

            // Now save the FragmentTransaction that was interrupted
            fm.saveBackStack("replacement")
            executePendingTransactions()

            assertThat(fm.backStackEntryCount).isEqualTo(0)
        }
    }

    @Test
    fun backSaveStateAfterInterruptedByCommitNow() {
        withUse(ActivityScenario.launch(SimpleContainerActivity::class.java)) {
            val fm = withActivity { supportFragmentManager }

            val fragment1 = StrictViewFragment()

            fm.beginTransaction()
                .setReorderingAllowed(true)
                .replace(R.id.fragmentContainer, fragment1, "1")
                .setPrimaryNavigationFragment(fragment1)
                .commit()
            executePendingTransactions()

            val fragment2 = StrictViewFragment()
            fm.beginTransaction()
                .setReorderingAllowed(true)
                .replace(R.id.fragmentContainer, fragment2, "2")
                .setPrimaryNavigationFragment(fragment2)
                .addToBackStack("replacement")
                .commit()
            executePendingTransactions()

            assertThat(fm.backStackEntryCount).isEqualTo(1)

            val dispatcher = withActivity { onBackPressedDispatcher }
            withActivity {
                dispatcher.dispatchOnBackStarted(
                    BackEventCompat(0.1F, 0.1F, 0.1F, BackEvent.EDGE_LEFT)
                )
            }
            // Interrupt the back event by committing a single action
            withActivity {
                fm.beginTransaction()
                    .setReorderingAllowed(true)
                    .setMaxLifecycle(fragment1, Lifecycle.State.RESUMED)
                    .commitNow()
            }

            assertThat(fm.backStackEntryCount).isEqualTo(1)

            // Now save the FragmentTransaction that was interrupted
            fm.saveBackStack("replacement")
            executePendingTransactions()

            assertThat(fm.backStackEntryCount).isEqualTo(0)
        }
    }

    @Test
    fun backSaveStateAfterCancelled() {
        withUse(ActivityScenario.launch(SimpleContainerActivity::class.java)) {
            val fm = withActivity { supportFragmentManager }

            val fragment1 = StrictViewFragment()

            fm.beginTransaction()
                .setReorderingAllowed(true)
                .replace(R.id.fragmentContainer, fragment1, "1")
                .setPrimaryNavigationFragment(fragment1)
                .commit()
            executePendingTransactions()

            val fragment2 = StrictViewFragment()
            fm.beginTransaction()
                .setReorderingAllowed(true)
                .replace(R.id.fragmentContainer, fragment2, "2")
                .setPrimaryNavigationFragment(fragment2)
                .addToBackStack("replacement")
                .commit()
            executePendingTransactions()

            assertThat(fm.backStackEntryCount).isEqualTo(1)

            val dispatcher = withActivity { onBackPressedDispatcher }
            withActivity {
                dispatcher.dispatchOnBackStarted(
                    BackEventCompat(0.1F, 0.1F, 0.1F, BackEvent.EDGE_LEFT)
                )
            }

            // Cancel the back operation via the dispatcher
            withActivity { dispatcher.dispatchOnBackCancelled() }
            executePendingTransactions()

            assertThat(fm.backStackEntryCount).isEqualTo(1)

            // Now save the FragmentTransaction that was cancelled
            fm.saveBackStack("replacement")
            executePendingTransactions()

            assertThat(fm.backStackEntryCount).isEqualTo(0)
        }
    }

    @Test
    fun backCancelAfterSavedState() {
        withUse(ActivityScenario.launch(SimpleContainerActivity::class.java)) {
            val fm = withActivity { supportFragmentManager }

            val fragment1 = StrictViewFragment()

            fm.beginTransaction()
                .setReorderingAllowed(true)
                .replace(R.id.fragmentContainer, fragment1, "1")
                .setPrimaryNavigationFragment(fragment1)
                .commit()
            executePendingTransactions()

            val fragment2 = StrictViewFragment()
            fm.beginTransaction()
                .setReorderingAllowed(true)
                .replace(R.id.fragmentContainer, fragment2, "2")
                .setPrimaryNavigationFragment(fragment2)
                .addToBackStack("replacement")
                .commit()
            executePendingTransactions()

            assertThat(fm.backStackEntryCount).isEqualTo(1)

            val dispatcher = withActivity { onBackPressedDispatcher }
            withActivity {
                dispatcher.dispatchOnBackStarted(
                    BackEventCompat(0.1F, 0.1F, 0.1F, BackEvent.EDGE_LEFT)
                )
            }

            // Move the activity to CREATED (Stopped) state so that state is saved
            moveToState(Lifecycle.State.CREATED)

            // Cancel the back operation via the dispatcher after state has been saved
            withActivity { dispatcher.dispatchOnBackCancelled() }
            executePendingTransactions()

            assertThat(fm.backStackEntryCount).isEqualTo(1)
        }
    }

    @Test
    fun backCancelWithNonSeekableFrameworkTransition() {
        withUse(ActivityScenario.launch(SimpleContainerActivity::class.java)) {
            val fm = withActivity { supportFragmentManager }

            val exitEndLatch = CountDownLatch(1)
            val fragment1 = StrictViewFragment(R.layout.scene1)
            fragment1.exitTransition =
                Fade().apply {
                    duration = 50
                    addListener(
                        object : Transition.TransitionListener {
                            override fun onTransitionStart(transition: Transition) {}

                            override fun onTransitionEnd(transition: Transition) {
                                exitEndLatch.countDown()
                            }

                            override fun onTransitionCancel(transition: Transition) {}

                            override fun onTransitionPause(transition: Transition) {}

                            override fun onTransitionResume(transition: Transition) {}
                        }
                    )
                }
            fragment1.reenterTransition = Fade().apply { duration = 50 }

            fm.beginTransaction()
                .setReorderingAllowed(true)
                .replace(R.id.fragmentContainer, fragment1, "1")
                .commit()
            executePendingTransactions()

            val fragment2 = StrictViewFragment()
            fm.beginTransaction()
                .setReorderingAllowed(true)
                .replace(R.id.fragmentContainer, fragment2, "2")
                .addToBackStack(null)
                .commit()
            executePendingTransactions()

            assertThat(exitEndLatch.await(1000, TimeUnit.MILLISECONDS)).isTrue()

            val dispatcher = withActivity { onBackPressedDispatcher }
            withActivity {
                dispatcher.dispatchOnBackStarted(
                    BackEventCompat(0.1F, 0.1F, 0.1F, BackEvent.EDGE_LEFT)
                )
            }

            withActivity { dispatcher.dispatchOnBackCancelled() }
            executePendingTransactions()

            assertThat(fragment1.isAdded).isFalse()
            assertThat(fragment1.view).isNull()
            assertThat(fragment1.mTransitioning).isFalse()
            assertThat(fragment2.isAdded).isTrue()
            assertThat(fragment2.isResumed).isTrue()
            assertThat(fragment2.requireView().parent).isNotNull()

            val container = withActivity { findViewById<ViewGroup>(R.id.fragmentContainer) }
            assertThat(container.childCount).isEqualTo(1)
        }
    }

    @Test
    fun backInterruptedWithNonSeekableFrameworkTransition() {
        withUse(ActivityScenario.launch(SimpleContainerActivity::class.java)) {
            val fm = withActivity { supportFragmentManager }

            val exitEndLatch = CountDownLatch(1)
            val fragment1 = StrictViewFragment(R.layout.scene1)
            fragment1.exitTransition =
                Fade().apply {
                    duration = 50
                    addListener(
                        object : Transition.TransitionListener {
                            override fun onTransitionStart(transition: Transition) {}

                            override fun onTransitionEnd(transition: Transition) {
                                exitEndLatch.countDown()
                            }

                            override fun onTransitionCancel(transition: Transition) {}

                            override fun onTransitionPause(transition: Transition) {}

                            override fun onTransitionResume(transition: Transition) {}
                        }
                    )
                }
            fragment1.reenterTransition = Fade().apply { duration = 50 }

            fm.beginTransaction()
                .setReorderingAllowed(true)
                .replace(R.id.fragmentContainer, fragment1, "1")
                .commit()
            executePendingTransactions()

            val fragment2 = StrictViewFragment()
            fm.beginTransaction()
                .setReorderingAllowed(true)
                .replace(R.id.fragmentContainer, fragment2, "2")
                .addToBackStack(null)
                .commit()
            executePendingTransactions()

            assertThat(exitEndLatch.await(1000, TimeUnit.MILLISECONDS)).isTrue()

            val dispatcher = withActivity { onBackPressedDispatcher }
            withActivity {
                dispatcher.dispatchOnBackStarted(
                    BackEventCompat(0.1F, 0.1F, 0.1F, BackEvent.EDGE_LEFT)
                )
            }
            waitForExecution()

            val fragment3 = StrictViewFragment()
            fm.beginTransaction()
                .setReorderingAllowed(true)
                .replace(R.id.fragmentContainer, fragment3, "3")
                .addToBackStack(null)
                .commit()
            executePendingTransactions()

            assertThat(fragment1.isAdded).isFalse()
            assertThat(fragment1.view).isNull()
            assertThat(fragment1.mTransitioning).isFalse()
            assertThat(fragment2.isAdded).isFalse()
            assertThat(fragment2.view).isNull()
            assertThat(fragment3.isAdded).isTrue()
            assertThat(fragment3.isResumed).isTrue()

            val container = withActivity { findViewById<ViewGroup>(R.id.fragmentContainer) }
            assertThat(container.childCount).isEqualTo(1)
        }
    }

    @Test
    fun commitDuringPredictiveBackBeforeExecuteThenCancel() {
        withUse(ActivityScenario.launch(SimpleContainerActivity::class.java)) {
            val fm = withActivity { supportFragmentManager }

            val home = StrictViewFragment()
            fm.beginTransaction()
                .setReorderingAllowed(true)
                .replace(R.id.fragmentContainer, home, "home")
                .commit()
            executePendingTransactions()

            val screen1 = StrictViewFragment()
            fm.beginTransaction()
                .setReorderingAllowed(true)
                .replace(R.id.fragmentContainer, screen1, "screen1")
                .addToBackStack("screen1")
                .commit()
            executePendingTransactions()

            val screen2 = StrictViewFragment()
            val dispatcher = withActivity { onBackPressedDispatcher }
            // Start predictive back and commit a new transaction on the same UI turn before
            // PrepareBackStackTransitionState has executed.
            withActivity {
                dispatcher.dispatchOnBackStarted(
                    BackEventCompat(0.1F, 0.1F, 0.1F, BackEvent.EDGE_LEFT)
                )
                fm.beginTransaction()
                    .setReorderingAllowed(true)
                    .replace(R.id.fragmentContainer, screen2, "screen2")
                    .addToBackStack("screen2")
                    .commit()
                fm.executePendingTransactions()
            }

            withActivity { dispatcher.dispatchOnBackCancelled() }
            executePendingTransactions()

            assertThat(fm.backStackEntryCount).isEqualTo(2)
            assertThat(fm.getBackStackEntryAt(0).name).isEqualTo("screen1")
            assertThat(fm.getBackStackEntryAt(1).name).isEqualTo("screen2")
            assertThat(fm.findFragmentById(R.id.fragmentContainer)).isSameInstanceAs(screen2)
            assertThat(screen2.isResumed).isTrue()
            assertThat(screen1.isAdded).isFalse()
            assertThat(home.isAdded).isFalse()
        }
    }

    @Test
    fun cancelPredictiveBackBeforeExecute() {
        withUse(ActivityScenario.launch(SimpleContainerActivity::class.java)) {
            val fm = withActivity { supportFragmentManager }

            val home = StrictViewFragment()
            fm.beginTransaction()
                .setReorderingAllowed(true)
                .replace(R.id.fragmentContainer, home, "home")
                .commit()
            executePendingTransactions()

            val screen1 = StrictViewFragment()
            fm.beginTransaction()
                .setReorderingAllowed(true)
                .replace(R.id.fragmentContainer, screen1, "screen1")
                .addToBackStack("screen1")
                .commit()
            executePendingTransactions()

            val dispatcher = withActivity { onBackPressedDispatcher }
            withActivity {
                dispatcher.dispatchOnBackStarted(
                    BackEventCompat(0.1F, 0.1F, 0.1F, BackEvent.EDGE_LEFT)
                )
                dispatcher.dispatchOnBackCancelled()
            }

            withActivity {
                assertThat(fm.backStackEntryCount).isEqualTo(1)
                assertThat(fm.getBackStackEntryAt(0).name).isEqualTo("screen1")
                assertThat(fm.findFragmentById(R.id.fragmentContainer)).isSameInstanceAs(screen1)
                assertThat(screen1.isResumed).isTrue()
                assertThat(home.isAdded).isFalse()
            }
        }
    }

    @Test
    fun commitNowDuringPredictiveBackBeforeExecute() {
        withUse(ActivityScenario.launch(SimpleContainerActivity::class.java)) {
            val fm = withActivity { supportFragmentManager }

            val home = StrictViewFragment()
            fm.beginTransaction()
                .setReorderingAllowed(true)
                .replace(R.id.fragmentContainer, home, "home")
                .commit()
            executePendingTransactions()

            val screen1 = StrictViewFragment()
            fm.beginTransaction()
                .setReorderingAllowed(true)
                .replace(R.id.fragmentContainer, screen1, "screen1")
                .addToBackStack("screen1")
                .commit()
            executePendingTransactions()

            val dispatcher = withActivity { onBackPressedDispatcher }
            withActivity {
                dispatcher.dispatchOnBackStarted(
                    BackEventCompat(0.1F, 0.1F, 0.1F, BackEvent.EDGE_LEFT)
                )
                fm.beginTransaction()
                    .setReorderingAllowed(true)
                    .setMaxLifecycle(screen1, Lifecycle.State.STARTED)
                    .commitNow()
            }

            withActivity {
                assertThat(fm.backStackEntryCount).isEqualTo(1)
                assertThat(fm.findFragmentById(R.id.fragmentContainer)).isSameInstanceAs(screen1)
                assertThat(home.isAdded).isFalse()
            }
        }
    }
}
