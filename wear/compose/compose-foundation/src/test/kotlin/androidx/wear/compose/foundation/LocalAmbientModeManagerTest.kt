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

package androidx.wear.compose.foundation

import android.app.Activity
import android.app.Application
import android.content.Context
import android.os.Build
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.test.filters.SdkSuppress
import com.google.common.truth.Truth.assertThat
import com.google.wear.Sdk
import com.google.wear.services.ambient.AmbientComponentState
import com.google.wear.services.ambient.AmbientManager
import com.google.wear.services.ambient.AmbientOptions
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.Implementation
import org.robolectric.annotation.Implements
import org.robolectric.shadow.api.Shadow

@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(
    sdk = [Build.VERSION_CODES.TIRAMISU],
    application = LocalAmbientModeManagerTest.CountingApplication::class,
    shadows =
        [
            LocalAmbientModeManagerTest.ShadowWearSdk::class,
            LocalAmbientModeManagerTest.ShadowAmbientComponentState::class,
            LocalAmbientModeManagerTest.ShadowActivityStateRegistry::class,
            LocalAmbientModeManagerTest.ShadowAmbientOptions::class,
            LocalAmbientModeManagerTest.ShadowAmbientManager::class,
            LocalAmbientModeManagerTest.ShadowAmbientController::class,
        ],
    instrumentedPackages = ["com.google.wear"],
)
class LocalAmbientModeManagerTest {

    @get:Rule val rule = createComposeRule()

    @Before
    fun setUp() {
        // Reset before each test as well because createComposeRule disposes the previous test's
        // composition and activity after @After runs, which can invoke shadow methods.
        resetShadows()
    }

    @After
    fun tearDown() {
        resetShadows()
    }

    private fun resetShadows() {
        ShadowWearSdk.reset()
        ShadowAmbientComponentState.reset()
        ShadowActivityStateRegistry.reset()
        ShadowAmbientOptions.reset()
        ShadowAmbientManager.reset()
        ShadowAmbientController.reset()
    }

    @Test
    @Config(sdk = [Build.VERSION_CODES.R])
    fun rememberAmbientModeManager_api30WithoutWearSdk_returnsInteractiveNoOp() = runTest {
        var manager: AmbientModeManager? = null

        rule.setContent { manager = rememberAmbientModeManager() }

        assertThat(manager).isSameInstanceAs(NoOpAmbientModeManager)
        assertThat(manager!!.currentAmbientMode).isEqualTo(AmbientMode.Interactive)
        assertWithAmbientTickSuspendsUntilCancelled(manager!!)
    }

    @Test
    @Config(sdk = [Build.VERSION_CODES.R])
    fun rememberAmbientModeManager_api30EvenWithWearSdkListed_returnsNoOp() {
        installWearSdkSharedLibrary()
        var manager: AmbientModeManager? = null

        rule.setContent { manager = rememberAmbientModeManager() }

        assertThat(manager).isSameInstanceAs(NoOpAmbientModeManager)
    }

    @Test
    fun rememberAmbientModeManager_api33WithoutWearSdk_returnsInteractiveNoOp() = runTest {
        var manager: AmbientModeManager? = null

        rule.setContent { manager = rememberAmbientModeManager() }

        assertThat(manager).isSameInstanceAs(NoOpAmbientModeManager)
        assertThat(manager!!.currentAmbientMode).isEqualTo(AmbientMode.Interactive)
        assertWithAmbientTickSuspendsUntilCancelled(manager!!)
    }

    @Test
    fun rememberAmbientModeManager_api33MissingTwoArgGetWearManager_staysInteractive() = runTest {
        installWearSdkSharedLibrary()
        ShadowWearSdk.onGetWearManager = {
            throw NoSuchMethodError("getWearManager(Context, Class) added in Wear SDK 33.3")
        }
        val app = countingApplication()
        var show by mutableStateOf(true)
        var manager: AmbientModeManager? = null

        rule.setContent {
            if (show) {
                manager = rememberAmbientModeManager()
            }
        }

        assertThat(manager).isNotNull()
        assertThat(manager!!.currentAmbientMode).isEqualTo(AmbientMode.Interactive)
        assertThat(ShadowAmbientComponentState.makeCount).isEqualTo(0)
        assertThat(ShadowActivityStateRegistry.resumeCount).isEqualTo(0)
        assertThat(app.registerCount).isEqualTo(0)
        assertWithAmbientTickSuspendsUntilCancelled(manager!!)

        show = false
        rule.waitForIdle()

        assertThat(app.unregisterCount).isEqualTo(0)
    }

    @Test
    fun rememberAmbientModeManager_nullAmbientManager_staysInteractive() = runTest {
        installWearSdkSharedLibrary()
        ShadowWearSdk.onGetWearManager = { null }
        val app = countingApplication()
        var show by mutableStateOf(true)
        var manager: AmbientModeManager? = null

        rule.setContent {
            if (show) {
                manager = rememberAmbientModeManager()
            }
        }

        assertThat(manager).isNotNull()
        assertThat(manager!!.currentAmbientMode).isEqualTo(AmbientMode.Interactive)
        assertThat(ShadowAmbientComponentState.makeCount).isEqualTo(0)
        assertThat(ShadowActivityStateRegistry.resumeCount).isEqualTo(0)
        assertThat(app.registerCount).isEqualTo(0)
        assertWithAmbientTickSuspendsUntilCancelled(manager!!)

        show = false
        rule.waitForIdle()

        assertThat(app.unregisterCount).isEqualTo(0)
    }

    @Test
    fun rememberAmbientModeManager_nullController_staysInteractive() {
        installWearSdkSharedLibrary()
        ShadowWearSdk.onGetWearManager = { Shadow.newInstanceOf(AmbientManager::class.java) }
        ShadowAmbientManager.onCreateController = { null }
        val app = countingApplication()
        var show by mutableStateOf(true)
        var manager: AmbientModeManager? = null

        rule.setContent {
            if (show) {
                manager = rememberAmbientModeManager()
            }
        }

        assertThat(manager).isNotNull()
        assertThat(manager!!.currentAmbientMode).isEqualTo(AmbientMode.Interactive)
        assertThat(ShadowActivityStateRegistry.resumeCount).isEqualTo(0)
        assertThat(app.registerCount).isEqualTo(0)

        show = false
        rule.waitForIdle()

        assertThat(app.unregisterCount).isEqualTo(0)
        assertThat(ShadowAmbientController.destroyCount).isEqualTo(0)
    }

    @Test
    fun rememberAmbientModeManager_wearSdkClassMissingAtRuntime_staysInteractive() {
        installWearSdkSharedLibrary()
        ShadowWearSdk.onGetWearManager = { throw NoClassDefFoundError("com.google.wear.Sdk") }
        val app = countingApplication()
        var show by mutableStateOf(true)
        var manager: AmbientModeManager? = null

        rule.setContent {
            if (show) {
                manager = rememberAmbientModeManager()
            }
        }

        assertThat(manager).isNotNull()
        assertThat(manager!!.currentAmbientMode).isEqualTo(AmbientMode.Interactive)
        assertThat(app.registerCount).isEqualTo(0)

        show = false
        rule.waitForIdle()

        assertThat(app.unregisterCount).isEqualTo(0)
    }

    @Test
    fun rememberAmbientModeManager_onResumeLinkageError_rollsBackAndStaysInteractive() {
        installWearSdkSharedLibrary()
        ShadowWearSdk.onGetWearManager = { Shadow.newInstanceOf(AmbientManager::class.java) }
        ShadowActivityStateRegistry.onResumeError = NoSuchMethodError("onResume")
        val app = countingApplication()
        var show by mutableStateOf(true)
        var manager: AmbientModeManager? = null

        rule.setContent {
            if (show) {
                manager = rememberAmbientModeManager()
            }
        }

        assertThat(manager).isNotNull()
        assertThat(manager!!.currentAmbientMode).isEqualTo(AmbientMode.Interactive)
        assertThat(app.registerCount).isEqualTo(1)
        assertThat(app.unregisterCount).isEqualTo(1)
        assertThat(ShadowAmbientController.destroyCount).isEqualTo(1)

        show = false
        rule.waitForIdle()

        assertThat(app.unregisterCount).isEqualTo(1)
        assertThat(ShadowAmbientController.destroyCount).isEqualTo(1)
    }

    @Test
    fun rememberAmbientModeManager_api33WithWearSdk333_tracksAmbientModeAndDisposes() {
        installWearSdkSharedLibrary()
        ShadowWearSdk.onGetWearManager = { Shadow.newInstanceOf(AmbientManager::class.java) }
        val app = countingApplication()
        var show by mutableStateOf(true)
        var manager: AmbientModeManager? = null

        rule.setContent {
            if (show) {
                manager = rememberAmbientModeManager()
            }
        }
        rule.runOnIdle {
            ShadowAmbientOptions.capturedListener!!.onEnterAmbient(
                /* details = */ null,
                /* transitionComplete = */ true,
            )
        }

        assertThat(app.registerCount).isEqualTo(1)
        assertThat(ShadowActivityStateRegistry.resumeCount).isEqualTo(1)
        assertThat(manager).isNotNull()
        assertThat(manager!!.currentAmbientMode)
            .isEqualTo(
                AmbientMode.Ambient(
                    isBurnInProtectionRequired = false,
                    isLowBitAmbientSupported = false,
                )
            )

        rule.runOnIdle { ShadowAmbientOptions.capturedListener!!.onExitAmbient() }

        assertThat(manager!!.currentAmbientMode).isEqualTo(AmbientMode.Interactive)

        show = false
        rule.waitForIdle()

        assertThat(app.unregisterCount).isEqualTo(1)
        assertThat(ShadowAmbientController.destroyCount).isEqualTo(1)
    }

    @Test
    // Satisfies lint NewApi/UseSdkSuppress; RobolectricTestRunner uses @Config(sdk = ...).
    @SdkSuppress(minSdkVersion = Build.VERSION_CODES.TIRAMISU)
    fun ambientModeManagerImpl_forwardsPauseResumeAndStopsOnce() {
        ShadowWearSdk.onGetWearManager = { Shadow.newInstanceOf(AmbientManager::class.java) }
        val app = countingApplication()
        val activityController = Robolectric.buildActivity(Activity::class.java).setup()
        val otherActivityController = Robolectric.buildActivity(Activity::class.java).setup()
        val manager = AmbientModeManagerImpl(activityController.get())

        manager.startListening()
        otherActivityController.pause().resume().destroy()
        activityController.pause()
        activityController.resume()

        assertThat(app.registerCount).isEqualTo(1)
        assertThat(ShadowAmbientController.destroyCount).isEqualTo(0)
        assertThat(ShadowActivityStateRegistry.pauseCount).isEqualTo(1)
        assertThat(ShadowActivityStateRegistry.resumeCount).isEqualTo(2)

        // Destroying the activity triggers stopListening(); a second call is a no-op.
        activityController.destroy()
        manager.stopListening()

        assertThat(app.unregisterCount).isEqualTo(1)
        assertThat(ShadowAmbientController.destroyCount).isEqualTo(1)
    }

    @Test
    // Satisfies lint NewApi/UseSdkSuppress; RobolectricTestRunner uses @Config(sdk = ...).
    @SdkSuppress(minSdkVersion = Build.VERSION_CODES.TIRAMISU)
    fun ambientModeManagerImpl_destroyedActivity_doesNotStartOrStop() {
        val app = countingApplication()
        val destroyedActivity =
            Robolectric.buildActivity(Activity::class.java).setup().destroy().get()
        val manager = AmbientModeManagerImpl(destroyedActivity)

        // ShadowWearSdk throws if getWearManager is invoked without a configured handler.
        manager.startListening()
        manager.stopListening()

        assertThat(ShadowAmbientComponentState.makeCount).isEqualTo(0)
        assertThat(ShadowAmbientController.destroyCount).isEqualTo(0)
        assertThat(app.registerCount).isEqualTo(0)
        assertThat(app.unregisterCount).isEqualTo(0)
    }

    private suspend fun TestScope.assertWithAmbientTickSuspendsUntilCancelled(
        manager: AmbientModeManager
    ) {
        var tickInvoked = false
        val tickJob = launch { manager.withAmbientTick { tickInvoked = true } }
        runCurrent()
        assertThat(tickJob.isActive).isTrue()
        assertThat(tickInvoked).isFalse()
        tickJob.cancelAndJoin()
        assertThat(tickInvoked).isFalse()
    }

    private fun countingApplication(): CountingApplication =
        RuntimeEnvironment.getApplication() as CountingApplication

    private fun installWearSdkSharedLibrary() {
        val packageManager = RuntimeEnvironment.getApplication().packageManager
        shadowOf(packageManager).addSystemSharedLibraryName("wear-sdk")
    }

    class CountingApplication : Application() {
        var registerCount = 0
        var unregisterCount = 0

        override fun registerActivityLifecycleCallbacks(callback: ActivityLifecycleCallbacks) {
            if (isAmbientModeManagerCallback(callback)) {
                registerCount++
            }
            super.registerActivityLifecycleCallbacks(callback)
        }

        override fun unregisterActivityLifecycleCallbacks(callback: ActivityLifecycleCallbacks) {
            if (isAmbientModeManagerCallback(callback)) {
                unregisterCount++
            }
            super.unregisterActivityLifecycleCallbacks(callback)
        }

        // Match by string prefix so API < 33 tests do not reference/load AmbientModeManagerImpl.
        private fun isAmbientModeManagerCallback(callback: ActivityLifecycleCallbacks): Boolean =
            callback.javaClass.name.startsWith(
                "androidx.wear.compose.foundation.AmbientModeManagerImpl$"
            )
    }

    @Implements(Sdk::class)
    class ShadowWearSdk {
        companion object {
            var onGetWearManager: (() -> Any?)? = null

            fun reset() {
                onGetWearManager = null
            }

            @JvmStatic
            @Implementation
            @Suppress("UNCHECKED_CAST")
            fun <T> getWearManager(context: Context, managerClazz: Class<T>): T? {
                val handler =
                    checkNotNull(onGetWearManager) {
                        "Unexpected Sdk.getWearManager call; configure onGetWearManager"
                    }
                return handler() as T?
            }
        }
    }

    @Implements(AmbientComponentState::class)
    class ShadowAmbientComponentState {
        companion object {
            var makeCount = 0

            fun reset() {
                makeCount = 0
            }

            @JvmStatic
            @Implementation
            fun makeActivityStateRegistry(): AmbientComponentState.ActivityStateRegistry {
                makeCount++
                return Shadow.newInstanceOf(AmbientComponentState.ActivityStateRegistry::class.java)
            }
        }
    }

    @Implements(AmbientComponentState.ActivityStateRegistry::class)
    class ShadowActivityStateRegistry {
        @Implementation fun __constructor__() {}

        @Implementation
        fun onResume() {
            onResumeError?.let { throw it }
            resumeCount++
        }

        @Implementation
        fun onPause() {
            pauseCount++
        }

        companion object {
            var resumeCount = 0
            var pauseCount = 0
            var onResumeError: Throwable? = null

            fun reset() {
                resumeCount = 0
                pauseCount = 0
                onResumeError = null
            }
        }
    }

    @Implements(AmbientOptions::class)
    class ShadowAmbientOptions {
        @Implementation fun __constructor__() {}

        companion object {
            var capturedListener: AmbientManager.AmbientComponentListener? = null

            fun reset() {
                capturedListener = null
            }

            @JvmStatic
            @Implementation
            fun makeActivityOptions(
                activity: Activity,
                registry: AmbientComponentState.ActivityStateRegistry,
                listener: AmbientManager.AmbientComponentListener,
                transitionListener: AmbientManager.AmbientTransitionListener?,
            ): AmbientOptions {
                capturedListener = listener
                return Shadow.newInstanceOf(AmbientOptions::class.java)
            }
        }
    }

    @Implements(AmbientManager::class)
    class ShadowAmbientManager {
        @Implementation fun __constructor__() {}

        @Implementation
        fun createController(
            context: Context,
            options: AmbientOptions,
        ): AmbientManager.Controller? {
            val override = onCreateController
            return if (override != null) {
                override()
            } else {
                Shadow.newInstanceOf(AmbientManager.Controller::class.java)
            }
        }

        companion object {
            var onCreateController: (() -> AmbientManager.Controller?)? = null

            fun reset() {
                onCreateController = null
            }
        }
    }

    @Implements(AmbientManager.Controller::class)
    class ShadowAmbientController {
        @Implementation fun __constructor__() {}

        @Implementation
        fun destroy() {
            destroyCount++
        }

        companion object {
            var destroyCount = 0

            fun reset() {
                destroyCount = 0
            }
        }
    }
}
