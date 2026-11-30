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

package androidx.compose.remote.creation.compose.layout

import android.content.Context
import androidx.compose.remote.creation.compose.state.rb
import androidx.compose.remote.testing.RemoteCaptureTestRule
import androidx.test.core.app.ApplicationProvider
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertThrows
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [Config.TARGET_SDK])
class RemoteAllStatesLayoutTest {

    @get:Rule val captureRule = RemoteCaptureTestRule()

    private val context: Context = ApplicationProvider.getApplicationContext()

    @Test
    fun booleanState_oneChildPerState_succeeds() = runTest {
        captureRule.captureDocument(context) {
            RemoteAllStatesLayout(currentState = true.rb) { RemoteBox() }
        }
    }

    @Test
    fun booleanState_zeroChildrenForAState_throws() {
        assertThrows(IllegalStateException::class.java) {
            runTest {
                captureRule.captureDocument(context) {
                    RemoteAllStatesLayout(currentState = true.rb) { state ->
                        if (state) {
                            RemoteBox()
                        }
                    }
                }
            }
        }
    }

    @Test
    fun booleanState_multipleChildrenForAState_throws() {
        assertThrows(IllegalStateException::class.java) {
            runTest {
                captureRule.captureDocument(context) {
                    RemoteAllStatesLayout(currentState = true.rb) {
                        RemoteBox()
                        RemoteBox()
                    }
                }
            }
        }
    }
}
