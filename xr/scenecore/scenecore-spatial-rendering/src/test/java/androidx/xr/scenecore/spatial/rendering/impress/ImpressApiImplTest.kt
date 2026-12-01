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

package androidx.xr.scenecore.spatial.rendering.impress

import android.os.Handler
import android.os.Looper
import com.google.common.truth.Truth.assertThat
import java.io.IOException
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import kotlin.test.assertFailsWith
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.suspendCancellableCoroutine
import org.junit.After
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [Config.TARGET_SDK])
class ImpressApiImplTest {

    private lateinit var impressApiImpl: ImpressApiImpl
    private val resourceManagersToCleanUp = mutableListOf<BindingsResourceManager>()

    @Before
    fun setUp() {
        impressApiImpl = ImpressApiImpl()
        impressApiImpl.setup(view = null)
        resourceManagersToCleanUp += impressApiImpl.getBindingsResourceManager()
    }

    @After
    fun tearDown() {
        resourceManagersToCleanUp.forEach { it.disable() }
    }

    @Test
    fun loadTexture_withPathAfterDisposal_throwsIllegalStateException() {
        impressApiImpl.getBindingsResourceManager().disable()

        assertFailsWith<IllegalStateException> {
            runBlocking { impressApiImpl.loadTexture("textures/pattern.png") }
        }
    }

    @Test
    fun loadTexture_withByteArrayAfterDisposal_throwsIllegalStateException() {
        impressApiImpl.getBindingsResourceManager().disable()

        assertFailsWith<IllegalStateException> {
            runBlocking { impressApiImpl.loadTexture(byteArrayOf(1, 2, 3), "jxr-bytes:1") }
        }
    }

    @Test
    fun createTextureAssetLoader_cancelledOnMainThread_destroysTexture() {
        val activeResourceManager = impressApiImpl.getBindingsResourceManager()
        val recorder = DestroyRecordingImpressApi(activeResourceManager)
        val loader = createCancelledTextureAssetLoader(activeResourceManager, recorder)

        loader.onSuccess(42L)

        assertThat(recorder.destroyedHandles).containsExactly(42L)
    }

    @Test
    fun createTextureAssetLoader_cancelledOnMainThreadAfterDisposal_doesNotDestroyTexture() {
        val activeResourceManager = impressApiImpl.getBindingsResourceManager()
        val recorder = DestroyRecordingImpressApi(activeResourceManager)
        val loader = createCancelledTextureAssetLoader(activeResourceManager, recorder)

        activeResourceManager.disable()
        loader.onSuccess(42L)

        assertThat(recorder.destroyedHandles).isEmpty()
    }

    @Test
    fun createTextureAssetLoader_cancelledOffMainThread_postsDestroyToMainThread() {
        val activeResourceManager = impressApiImpl.getBindingsResourceManager()
        val recorder = DestroyRecordingImpressApi(activeResourceManager)
        val loader = createCancelledTextureAssetLoader(activeResourceManager, recorder)

        runOnBackgroundThread { loader.onSuccess(99L) }

        assertThat(recorder.destroyedHandles).isEmpty()
        shadowOf(Looper.getMainLooper()).idle()
        assertThat(recorder.destroyedHandles).containsExactly(99L)
    }

    @Test
    fun createTextureAssetLoader_cancelledOffMainThreadAndDisposedBeforeRun_doesNotDestroyTexture() {
        val activeResourceManager = impressApiImpl.getBindingsResourceManager()
        val recorder = DestroyRecordingImpressApi(activeResourceManager)
        val loader = createCancelledTextureAssetLoader(activeResourceManager, recorder)

        runOnBackgroundThread { loader.onSuccess(99L) }
        activeResourceManager.disable()
        shadowOf(Looper.getMainLooper()).idle()

        assertThat(recorder.destroyedHandles).isEmpty()
    }

    @Test
    fun createTextureAssetLoader_cancelledOffMainThreadAcrossReSetup_doesNotDestroyTexture() {
        val staleResourceManager = impressApiImpl.getBindingsResourceManager()
        val recorder = DestroyRecordingImpressApi(staleResourceManager)
        val loader = createCancelledTextureAssetLoader(staleResourceManager, recorder)

        runOnBackgroundThread { loader.onSuccess(99L) }
        impressApiImpl.setup(view = null)
        val newResourceManager = impressApiImpl.getBindingsResourceManager()
        resourceManagersToCleanUp += newResourceManager
        recorder.resourceManager = newResourceManager
        shadowOf(Looper.getMainLooper()).idle()

        assertThat(staleResourceManager.isDisabled).isTrue()
        assertThat(recorder.destroyedHandles).isEmpty()
    }

    @Test
    fun createTextureAssetLoader_cancelledWhenManagerSupersededWithoutDisable_doesNotDestroy() {
        val staleResourceManager = impressApiImpl.getBindingsResourceManager()
        val recorder = DestroyRecordingImpressApi(staleResourceManager)
        val loader = createCancelledTextureAssetLoader(staleResourceManager, recorder)

        runOnBackgroundThread { loader.onSuccess(99L) }
        val replacementManager = BindingsResourceManager(Handler(Looper.getMainLooper()))
        resourceManagersToCleanUp += replacementManager
        recorder.resourceManager = replacementManager
        shadowOf(Looper.getMainLooper()).idle()

        assertThat(staleResourceManager.isDisabled).isFalse()
        assertThat(recorder.destroyedHandles).isEmpty()
    }

    @Test
    fun createTextureAssetLoader_onSuccessAfterDisposal_cancelsContinuationWithoutDestroying() {
        val activeResourceManager = impressApiImpl.getBindingsResourceManager()
        val recorder = DestroyRecordingImpressApi(activeResourceManager)

        assertFailsWith<CancellationException> {
            runBlocking {
                suspendCancellableCoroutine<Texture> { continuation ->
                    val loader =
                        impressApiImpl.createTextureAssetLoader(
                            continuation,
                            activeResourceManager,
                            recorder,
                        )
                    activeResourceManager.disable()
                    loader.onSuccess(42L)
                }
            }
        }
        assertThat(recorder.destroyedHandles).isEmpty()
    }

    @Test
    fun createTextureAssetLoader_onSuccessAfterReSetup_cancelsContinuationWithoutDestroying() {
        val staleResourceManager = impressApiImpl.getBindingsResourceManager()

        assertFailsWith<CancellationException> {
            runBlocking {
                suspendCancellableCoroutine<Texture> { continuation ->
                    val loader =
                        impressApiImpl.createTextureAssetLoader(
                            continuation,
                            staleResourceManager,
                            impressApiImpl,
                        )
                    impressApiImpl.setup(view = null)
                    resourceManagersToCleanUp += impressApiImpl.getBindingsResourceManager()
                    loader.onSuccess(42L)
                }
            }
        }
    }

    @Test
    fun createTextureAssetLoader_onSuccessOffMainThreadDisposedBeforeMainRuns_cancelsContinuation() {
        val activeResourceManager = impressApiImpl.getBindingsResourceManager()
        val recorder = DestroyRecordingImpressApi(activeResourceManager)

        var loader: AssetLoader? = null
        var cancelled = false
        runBlocking {
            val job =
                launch(start = CoroutineStart.UNDISPATCHED) {
                    try {
                        suspendCancellableCoroutine<Texture> { continuation ->
                            loader =
                                impressApiImpl.createTextureAssetLoader(
                                    continuation,
                                    activeResourceManager,
                                    recorder,
                                )
                        }
                    } catch (_: CancellationException) {
                        cancelled = true
                    }
                }
            runOnBackgroundThread { checkNotNull(loader).onSuccess(99L) }
            activeResourceManager.disable()
            shadowOf(Looper.getMainLooper()).idle()
            job.join()
        }

        assertThat(cancelled).isTrue()
        assertThat(recorder.destroyedHandles).isEmpty()
    }

    @Test
    fun createTextureAssetLoader_onFailureWithCancelledPrefix_cancelsContinuation() {
        val activeResourceManager = impressApiImpl.getBindingsResourceManager()
        val recorder = DestroyRecordingImpressApi(activeResourceManager)

        assertFailsWith<CancellationException> {
            runBlocking {
                suspendCancellableCoroutine<Texture> { continuation ->
                    impressApiImpl
                        .createTextureAssetLoader(continuation, activeResourceManager, recorder)
                        .onFailure("Failed to load texture: CANCELLED: operation cancelled.")
                }
            }
        }
    }

    @Test
    fun createTextureAssetLoader_onFailureWithCancelledInPathWithoutColon_resumesWithIOException() {
        val activeResourceManager = impressApiImpl.getBindingsResourceManager()
        val recorder = DestroyRecordingImpressApi(activeResourceManager)

        val exception =
            assertFailsWith<IOException> {
                runBlocking {
                    suspendCancellableCoroutine<Texture> { continuation ->
                        impressApiImpl
                            .createTextureAssetLoader(continuation, activeResourceManager, recorder)
                            .onFailure(
                                "Failed to load texture: NOT_FOUND: textures/CANCELLED_icon.png."
                            )
                    }
                }
            }

        assertThat(exception).hasMessageThat().contains("CANCELLED_icon.png")
    }

    private fun createCancelledTextureAssetLoader(
        activeResourceManager: BindingsResourceManager,
        impressApi: ImpressApi,
    ): AssetLoader {
        var loader: AssetLoader? = null
        runBlocking {
            val job =
                launch(start = CoroutineStart.UNDISPATCHED) {
                    suspendCancellableCoroutine<Texture> { continuation ->
                        loader =
                            impressApiImpl.createTextureAssetLoader(
                                continuation,
                                activeResourceManager,
                                impressApi,
                            )
                    }
                }
            job.cancel()
            job.join()
        }
        return checkNotNull(loader)
    }

    private fun runOnBackgroundThread(block: () -> Unit) {
        val latch = CountDownLatch(1)
        var failure: Throwable? = null
        val thread = Thread {
            try {
                block()
            } catch (t: Throwable) {
                failure = t
            } finally {
                latch.countDown()
            }
        }
        thread.start()
        assertThat(latch.await(5, TimeUnit.SECONDS)).isTrue()
        failure?.let { throw it }
    }

    private class DestroyRecordingImpressApi(
        var resourceManager: BindingsResourceManager,
        delegate: ImpressApi = FakeImpressApiImpl(),
    ) : ImpressApi by delegate {
        val destroyedHandles = mutableListOf<Long>()

        override fun getBindingsResourceManager(): BindingsResourceManager = resourceManager

        override fun destroyNativeObject(nativeHandle: Long) {
            destroyedHandles += nativeHandle
        }
    }
}
