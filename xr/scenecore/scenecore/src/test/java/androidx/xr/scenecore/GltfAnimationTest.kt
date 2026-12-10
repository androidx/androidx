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

package androidx.xr.scenecore

import android.os.Build
import androidx.activity.ComponentActivity
import androidx.annotation.RequiresApi
import androidx.lifecycle.LifecycleOwner
import androidx.xr.runtime.Session
import androidx.xr.runtime.SessionCreateSuccess
import androidx.xr.scenecore.testing.GltfModelEntityTester
import androidx.xr.scenecore.testing.MemoryUtils
import androidx.xr.scenecore.testing.SceneCoreTestRule
import androidx.xr.scenecore.testing.TestGltfAnimation
import com.google.common.truth.Truth.assertThat
import java.lang.ref.WeakReference
import java.nio.file.Paths
import java.util.concurrent.Executor
import java.util.function.Consumer
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.android.controller.ActivityController
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [Config.TARGET_SDK])
class GltfAnimationTest {
    @Rule @JvmField val testRule = SceneCoreTestRule()

    private val testDispatcher = StandardTestDispatcher()

    private lateinit var activityController: ActivityController<ComponentActivity>
    private lateinit var activity: ComponentActivity
    private lateinit var session: Session
    private lateinit var gltfModel: GltfModel

    @OptIn(ExperimentalCoroutinesApi::class)
    @RequiresApi(Build.VERSION_CODES.O)
    @Before
    fun setUp(): Unit = runBlocking {
        Dispatchers.setMain(testDispatcher)
        activityController = Robolectric.buildActivity(ComponentActivity::class.java)
        activity = activityController.create().start().get()
        val result =
            Session.create(
                context = activity,
                coroutineContext = testDispatcher,
                lifecycleOwner = activity as LifecycleOwner,
            )
        assertThat(result).isInstanceOf(SessionCreateSuccess::class.java)
        session = (result as SessionCreateSuccess).session
        gltfModel = GltfModel.create(session, Paths.get("test.glb"))
    }

    @OptIn(ExperimentalCoroutinesApi::class)
    @After
    fun tearDown() {
        try {
            if (::activityController.isInitialized) {
                activityController.destroy()
            }
        } finally {
            Dispatchers.resetMain()
        }
    }

    @Test
    fun gltfAnimationState_toString() {
        assertThat(GltfAnimation.AnimationState.PLAYING.toString()).isEqualTo("PLAYING")
        assertThat(GltfAnimation.AnimationState.STOPPED.toString()).isEqualTo("STOPPED")
        assertThat(GltfAnimation.AnimationState.PAUSED.toString()).isEqualTo("PAUSED")
    }

    @Test
    fun addMultipleListeners_deliversUpdatesUntilAllRemoved() {
        val gltfModelEntity = GltfModelEntity.create(session, gltfModel, parent = null)
        val tester = testRule.createTester<GltfModelEntityTester>(gltfModelEntity)
        tester.addAnimation(TestGltfAnimation.Builder().setAnimationName("walk").build())
        val gltfAnimation = gltfModelEntity.getAnimations()[0]

        val states1 = mutableListOf<GltfAnimation.AnimationState>()
        val states2 = mutableListOf<GltfAnimation.AnimationState>()
        val listener1 = Consumer<GltfAnimation.AnimationState> { states1.add(it) }
        val listener2 = Consumer<GltfAnimation.AnimationState> { states2.add(it) }

        gltfAnimation.addAnimationStateListener(listener1)
        gltfAnimation.addAnimationStateListener(listener2)

        gltfAnimation.start()
        testDispatcher.scheduler.advanceUntilIdle()
        assertThat(states1).containsExactly(GltfAnimation.AnimationState.PLAYING)
        assertThat(states2).containsExactly(GltfAnimation.AnimationState.PLAYING)

        gltfAnimation.removeAnimationStateListener(listener1)
        gltfAnimation.pause()
        testDispatcher.scheduler.advanceUntilIdle()
        assertThat(states1).containsExactly(GltfAnimation.AnimationState.PLAYING)
        assertThat(states2)
            .containsExactly(
                GltfAnimation.AnimationState.PLAYING,
                GltfAnimation.AnimationState.PAUSED,
            )
            .inOrder()

        gltfAnimation.removeAnimationStateListener(listener2)
        gltfAnimation.stop()
        testDispatcher.scheduler.advanceUntilIdle()
        assertThat(states2)
            .containsExactly(
                GltfAnimation.AnimationState.PLAYING,
                GltfAnimation.AnimationState.PAUSED,
            )
            .inOrder()
    }

    @Test
    fun addRemoveReaddAnimationStateListener_deliversSingleCallbackWithoutDuplicates() {
        val gltfModelEntity = GltfModelEntity.create(session, gltfModel, parent = null)
        val tester = testRule.createTester<GltfModelEntityTester>(gltfModelEntity)
        tester.addAnimation(TestGltfAnimation.Builder().setAnimationName("walk").build())
        val gltfAnimation = gltfModelEntity.getAnimations()[0]

        var staleCount = 0
        repeat(3) {
            val staleListener = Consumer<GltfAnimation.AnimationState> { staleCount++ }
            gltfAnimation.addAnimationStateListener(staleListener)
            gltfAnimation.removeAnimationStateListener(staleListener)
        }

        var invocationCount = 0
        val finalListener = Consumer<GltfAnimation.AnimationState> { invocationCount++ }
        gltfAnimation.addAnimationStateListener(Executor(Runnable::run), finalListener)

        gltfAnimation.start()
        testDispatcher.scheduler.advanceUntilIdle()
        assertThat(staleCount).isEqualTo(0)
        assertThat(invocationCount).isEqualTo(1)

        gltfAnimation.removeAnimationStateListener(finalListener)
        gltfAnimation.stop()
        testDispatcher.scheduler.advanceUntilIdle()
        assertThat(invocationCount).isEqualTo(1)
    }

    @Test
    fun addAndRemoveAnimationStateListener_doesNotLeakGltfAnimation() {
        val testAnimation = TestGltfAnimation.Builder().setAnimationName("walk").build()

        fun createAnimationAndToggleListener(): WeakReference<GltfAnimation> {
            val gltfModelEntity = GltfModelEntity.create(session, gltfModel, parent = null)
            val tester = testRule.createTester<GltfModelEntityTester>(gltfModelEntity)
            tester.addAnimation(testAnimation)
            val gltfAnimation = gltfModelEntity.getAnimations()[0]

            var receivedState: GltfAnimation.AnimationState? = null
            val listener = Consumer<GltfAnimation.AnimationState> { receivedState = it }
            gltfAnimation.addAnimationStateListener(Executor(Runnable::run), listener)
            gltfAnimation.start()
            testDispatcher.scheduler.advanceUntilIdle()
            assertThat(receivedState).isEqualTo(GltfAnimation.AnimationState.PLAYING)

            gltfAnimation.removeAnimationStateListener(listener)
            return WeakReference(gltfAnimation)
        }

        val animationRef = createAnimationAndToggleListener()

        MemoryUtils.assertGarbageCollected(animationRef)
        assertThat(testAnimation.speed).isEqualTo(1.0f)
    }
}
