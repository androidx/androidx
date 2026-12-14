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

import android.os.Looper
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.google.common.truth.Truth.assertThat
import kotlin.test.assertFailsWith
import kotlinx.coroutines.runBlocking
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class LoadOnMainThreadTest {

    @Test
    fun loadOnMainThread_onMainThread_runsLoadDirectly() {
        val testThread = Thread.currentThread()

        val loadThread = runBlocking { loadOnMainThread { Thread.currentThread() } }

        assertThat(loadThread).isSameInstanceAs(testThread)
    }

    @Test
    fun loadOnMainThread_offMainThread_runsLoadOnMainThread() {
        val ranOnMainThread = callFromBackgroundThread {
            loadOnMainThread { Looper.getMainLooper().isCurrentThread }
        }

        assertThat(ranOnMainThread).isTrue()
    }

    @Test
    fun loadOnMainThread_offMainThread_resumesOnCallingThread() {
        val resumedOnMainThread = callFromBackgroundThread {
            loadOnMainThread {}
            Looper.getMainLooper().isCurrentThread
        }

        assertThat(resumedOnMainThread).isFalse()
    }

    @Test
    fun loadOnMainThread_offMainThread_propagatesException() {
        val exception =
            assertFailsWith<IllegalStateException> {
                callFromBackgroundThread {
                    loadOnMainThread { throw IllegalStateException("Load failed") }
                }
            }

        assertThat(exception).hasMessageThat().isEqualTo("Load failed")
    }
}
