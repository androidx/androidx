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

package androidx.work.impl.utils

import android.app.ActivityManager
import android.app.ActivityManager.RunningAppProcessInfo
import android.content.Context
import android.content.ContextWrapper
import android.os.Process
import androidx.test.core.app.ApplicationProvider
import com.google.common.truth.Truth.assertThat
import org.junit.After
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowApplication

@RunWith(RobolectricTestRunner::class)
@Config(manifest = Config.NONE, sdk = [24])
class ProcessUtilsTest {

    private lateinit var context: Context
    private lateinit var activityManager: ActivityManager
    private var originalProcessName: String? = null

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        activityManager = context.getSystemService(Context.ACTIVITY_SERVICE) as ActivityManager
        originalProcessName = getProcessName(context)
        // Clear the shadowed process name so pre-API-28 tests fall through ActivityThread
        // reflection to ActivityManager (and API 28+ tests see null unless overridden).
        ShadowApplication.setProcessName(null)
    }

    @After
    fun tearDown() {
        shadowOf(activityManager).setProcesses(emptyList())
        originalProcessName?.let { ShadowApplication.setProcessName(it) }
    }

    @Test
    fun getProcessName_preApi28WithNullActivityService_returnsNull() {
        val nullServiceContext =
            object : ContextWrapper(context) {
                override fun getSystemService(name: String): Any? =
                    if (name == Context.ACTIVITY_SERVICE) null else super.getSystemService(name)
            }
        assertThat(getProcessName(nullServiceContext)).isNull()
    }

    @Test
    fun getProcessName_preApi28WithNonActivityManagerService_returnsNull() {
        val wrongTypeServiceContext =
            object : ContextWrapper(context) {
                override fun getSystemService(name: String): Any? =
                    if (name == Context.ACTIVITY_SERVICE) {
                        "not_an_activity_manager"
                    } else {
                        super.getSystemService(name)
                    }
            }
        assertThat(getProcessName(wrongTypeServiceContext)).isNull()
    }

    @Test
    fun getProcessName_preApi28WithNoMatchingPid_returnsNull() {
        shadowOf(activityManager)
            .setProcesses(
                listOf(
                    RunningAppProcessInfo(
                        "${context.packageName}:other_pid",
                        Process.myPid() + 1,
                        arrayOf(context.packageName),
                    )
                )
            )
        assertThat(getProcessName(context)).isNull()
    }

    @Test
    fun getProcessName_preApi28WithMatchingPid_returnsProcessNameFromActivityManager() {
        shadowOf(activityManager)
            .setProcesses(
                listOf(
                    RunningAppProcessInfo(
                        "${context.packageName}:am_fallback",
                        Process.myPid(),
                        arrayOf(context.packageName),
                    )
                )
            )
        assertThat(getProcessName(context)).isEqualTo("${context.packageName}:am_fallback")
    }

    @Test
    @Config(sdk = [28, Config.TARGET_SDK])
    fun getProcessName_api28PlusWithNullApplicationProcessName_returnsNull() {
        ShadowApplication.setProcessName(null)
        assertThat(getProcessName(context)).isNull()
    }
}
