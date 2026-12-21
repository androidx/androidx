/*
 * Copyright (C) 2026 The Android Open Source Project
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

package androidx.ink.authoring.internal

import android.os.Build
import android.view.SurfaceView
import android.widget.FrameLayout
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.filters.SdkSuppress
import com.google.common.truth.Truth.assertThat
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RuntimeEnvironment
import org.robolectric.shadows.ShadowLooper

@RunWith(AndroidJUnit4::class)
@SdkSuppress(minSdkVersion = Build.VERSION_CODES.TIRAMISU)
class FrontBufferToHwuiHandoffV29Test {

    private val mainView = FrameLayout(RuntimeEnvironment.getApplication())
    private val surfaceView = SurfaceView(RuntimeEnvironment.getApplication())

    private val handoffCallbackWasRun = AtomicBoolean(false)
    private val handoffCompletedCallbackCount = AtomicInteger(0)
    private val postedForOnAnimation = mutableListOf<Runnable>()

    private val frontBufferToHwuiHandoff =
        FrontBufferToHwuiHandoffV29<Unit>(
            mainView,
            surfaceView,
            { handoffCallbackWasRun.set(true) },
            { handoffCompletedCallbackCount.incrementAndGet() },
            { postedForOnAnimation.add(it) },
        )

    @Test
    fun requestCohortHandoff_shouldHandoffAndTranslate() {
        assertThat(surfaceView.translationX).isEqualTo(0)
        assertThat(surfaceView.translationY).isEqualTo(0)

        frontBufferToHwuiHandoff.requestCohortHandoff(emptyList())

        assertThat(handoffCallbackWasRun.get()).isTrue()
        assertThat(surfaceView.translationX).isGreaterThan(0)
        assertThat(surfaceView.translationY).isGreaterThan(0)

        // The commit doesn't run immediately, but rather after a delay.
        ShadowLooper.runUiThreadTasks()

        assertThat(handoffCompletedCallbackCount.get()).isEqualTo(0)
        assertThat(surfaceView.translationX).isGreaterThan(0)
        assertThat(surfaceView.translationY).isGreaterThan(0)

        // Wait for N onAnimation callbacks
        while (postedForOnAnimation.isNotEmpty()) postedForOnAnimation.removeAt(0).run()

        assertThat(handoffCompletedCallbackCount.get()).isEqualTo(1)
        assertThat(surfaceView.translationX).isEqualTo(0)
        assertThat(surfaceView.translationY).isEqualTo(0)
    }

    @Test
    fun cleanup_duringActiveHandoff_resetsTranslationCompletesOnceAndIgnoresStaleCallback() {
        frontBufferToHwuiHandoff.requestCohortHandoff(emptyList())
        assertThat(surfaceView.translationX).isGreaterThan(0)
        assertThat(surfaceView.translationY).isGreaterThan(0)
        assertThat(postedForOnAnimation).hasSize(1)

        // Advance partway through the handoff wait.
        repeat(2) { postedForOnAnimation.removeAt(0).run() }
        assertThat(handoffCompletedCallbackCount.get()).isEqualTo(0)
        assertThat(postedForOnAnimation).hasSize(1)

        frontBufferToHwuiHandoff.cleanup()

        assertThat(surfaceView.translationX).isEqualTo(0f)
        assertThat(surfaceView.translationY).isEqualTo(0f)
        assertThat(handoffCompletedCallbackCount.get()).isEqualTo(1)

        // Running any already-queued animation callback after cleanup must be a no-op.
        while (postedForOnAnimation.isNotEmpty()) postedForOnAnimation.removeAt(0).run()
        assertThat(handoffCompletedCallbackCount.get()).isEqualTo(1)
    }

    @Test
    fun cleanup_whenIdle_doesNothing() {
        frontBufferToHwuiHandoff.cleanup()

        assertThat(handoffCompletedCallbackCount.get()).isEqualTo(0)
        assertThat(surfaceView.translationX).isEqualTo(0f)
        assertThat(surfaceView.translationY).isEqualTo(0f)
    }

    @Test
    fun requestCohortHandoff_afterCleanup_completesNormally() {
        frontBufferToHwuiHandoff.requestCohortHandoff(emptyList())
        frontBufferToHwuiHandoff.cleanup()
        // Clear any stale callback queued in the test's fake postOnAnimation list.
        postedForOnAnimation.clear()
        assertThat(handoffCompletedCallbackCount.get()).isEqualTo(1)

        frontBufferToHwuiHandoff.requestCohortHandoff(emptyList())
        assertThat(surfaceView.translationX).isGreaterThan(0)
        assertThat(surfaceView.translationY).isGreaterThan(0)
        while (postedForOnAnimation.isNotEmpty()) postedForOnAnimation.removeAt(0).run()

        assertThat(handoffCompletedCallbackCount.get()).isEqualTo(2)
        assertThat(surfaceView.translationX).isEqualTo(0f)
        assertThat(surfaceView.translationY).isEqualTo(0f)
    }

    @Test
    fun cleanup_withDefaultPostOnAnimation_cancelsPendingViewCallback() {
        var completedCount = 0
        val defaultHandoff =
            FrontBufferToHwuiHandoffV29<Unit>(
                mainView,
                surfaceView,
                onCohortHandoff = {},
                onCohortHandoffComplete = { completedCount++ },
            )

        defaultHandoff.requestCohortHandoff(emptyList())
        defaultHandoff.cleanup()
        ShadowLooper.runUiThreadTasksIncludingDelayedTasks()

        assertThat(completedCount).isEqualTo(1)
        assertThat(surfaceView.translationX).isEqualTo(0f)
        assertThat(surfaceView.translationY).isEqualTo(0f)
    }
}
