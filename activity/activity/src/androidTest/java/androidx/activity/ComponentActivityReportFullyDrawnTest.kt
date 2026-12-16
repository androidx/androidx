/*
 * Copyright 2020 The Android Open Source Project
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

package androidx.activity

import android.view.View
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.filters.LargeTest
import androidx.testutils.withActivity
import androidx.testutils.withUse
import com.google.common.truth.Truth.assertThat
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import leakcanary.DetectLeaksAfterTestSuccess
import org.junit.Assert.assertThrows
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@LargeTest
@RunWith(AndroidJUnit4::class)
class ComponentActivityReportFullyDrawnTest {

    @get:Rule val rule = DetectLeaksAfterTestSuccess()

    @Test
    fun testReportFullyDrawn() {
        withUse(ActivityScenario.launch(ReportFullyDrawnActivity::class.java)) {
            withActivity {
                // This test makes sure that this method does not throw an exception on devices
                // running API 19 (without UPDATE_DEVICE_STATS permission) and earlier
                // (regardless or permissions).
                reportFullyDrawn()
            }
        }
    }

    @Test
    fun testReportFullyDrawnIgnoresSecurityException() {
        withUse(ActivityScenario.launch(ReportFullyDrawnActivity::class.java)) {
            withActivity {
                var listenerCalled = false
                fullyDrawnReporter.addOnReportDrawnListener { listenerCalled = true }
                reportFullyDrawnException =
                    SecurityException(
                        "Permission Denial: broadcast from android asks to run as user -1"
                    )

                reportFullyDrawn()

                assertThat(fullyDrawnReporter.isFullyDrawnReported).isTrue()
                assertThat(listenerCalled).isTrue()
            }
        }
    }

    @Test
    fun testFullyDrawnReporterIgnoresSecurityException() {
        withUse(ActivityScenario.launch(ReportFullyDrawnActivity::class.java)) {
            val latch = CountDownLatch(1)
            withActivity {
                setContentView(View(this))
                reportFullyDrawnException =
                    SecurityException(
                        "Permission Denial: broadcast from android asks to run as user -1"
                    )
                fullyDrawnReporter.addOnReportDrawnListener { latch.countDown() }
                fullyDrawnReporter.addReporter()
                fullyDrawnReporter.removeReporter()
            }

            assertThat(latch.await(10, TimeUnit.SECONDS)).isTrue()
            withActivity { assertThat(fullyDrawnReporter.isFullyDrawnReported).isTrue() }
        }
    }

    @Test
    fun testReportFullyDrawnDoesNotCatchListenerSecurityException() {
        withUse(ActivityScenario.launch(ReportFullyDrawnActivity::class.java)) {
            withActivity {
                fullyDrawnReporter.addOnReportDrawnListener {
                    throw SecurityException("Listener error")
                }

                assertThrows(SecurityException::class.java) { reportFullyDrawn() }
            }
        }
    }

    @Test
    fun testReportFullyDrawnDoesNotCatchOtherExceptions() {
        withUse(ActivityScenario.launch(ReportFullyDrawnActivity::class.java)) {
            withActivity {
                reportFullyDrawnException = IllegalStateException("Unexpected error")

                assertThrows(IllegalStateException::class.java) { reportFullyDrawn() }
                assertThat(fullyDrawnReporter.isFullyDrawnReported).isFalse()
            }
        }
    }

    @Test
    fun testReportFullyDrawnRecreate() {
        val activity = ActivityScenario.launch(ReportFullyDrawnActivity::class.java)
        activity.withActivity { setContentView(View(this)) }
        activity.recreate().withActivity { setContentView(View(this)) }
    }
}

class ReportFullyDrawnActivity : ComponentActivity() {
    var reportFullyDrawnException: Throwable? = null

    override fun reportActivityFullyDrawn() {
        reportFullyDrawnException?.let { throw it }
        super.reportActivityFullyDrawn()
    }
}
