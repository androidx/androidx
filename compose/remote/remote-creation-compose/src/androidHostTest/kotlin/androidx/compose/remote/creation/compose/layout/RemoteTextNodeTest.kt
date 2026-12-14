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
import androidx.compose.remote.core.CoreDocument
import androidx.compose.remote.core.Operation
import androidx.compose.remote.core.operations.layout.Component
import androidx.compose.remote.core.operations.layout.managers.CoreText
import androidx.compose.remote.creation.compose.state.rs
import androidx.compose.remote.creation.compose.text.RemoteTextAlign
import androidx.compose.remote.creation.compose.text.RemoteTextStyle
import androidx.compose.remote.testing.RemoteCaptureTestRule
import androidx.test.core.app.ApplicationProvider
import com.google.common.truth.Truth.assertThat
import kotlinx.coroutines.test.runTest
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [Config.TARGET_SDK])
class RemoteTextNodeTest {
    @get:Rule val captureRule = RemoteCaptureTestRule()

    private val context: Context = ApplicationProvider.getApplicationContext()

    @Test
    fun textAlignJustify_setsInterWordJustificationMode() = runTest {
        val coreText =
            captureRule
                .captureDocument(context = context) {
                    RemoteText(
                        text = "Justified text".rs,
                        textAlign = RemoteTextAlign.Justify,
                    )
                }
                .findCoreText()

        assertThat(coreText.textAlignValue).isEqualTo(CoreText.TEXT_ALIGN_JUSTIFY)
        assertThat(coreText.justificationMode).isEqualTo(CoreText.JUSTIFICATION_MODE_INTER_WORD)
    }

    @Test
    fun textAlignStart_setsNoneJustificationMode() = runTest {
        val coreText =
            captureRule
                .captureDocument(context = context) {
                    RemoteText(
                        text = "Start text".rs,
                        textAlign = RemoteTextAlign.Start,
                    )
                }
                .findCoreText()

        assertThat(coreText.textAlignValue).isEqualTo(CoreText.TEXT_ALIGN_START)
        assertThat(coreText.justificationMode).isEqualTo(CoreText.JUSTIFICATION_MODE_NONE)
    }

    @Test
    fun styleTextAlignJustify_setsInterWordJustificationMode() = runTest {
        val coreText =
            captureRule
                .captureDocument(context = context) {
                    RemoteText(
                        text = "Justified styled text".rs,
                        style = RemoteTextStyle(textAlign = RemoteTextAlign.Justify),
                    )
                }
                .findCoreText()

        assertThat(coreText.textAlignValue).isEqualTo(CoreText.TEXT_ALIGN_JUSTIFY)
        assertThat(coreText.justificationMode).isEqualTo(CoreText.JUSTIFICATION_MODE_INTER_WORD)
    }

    private fun CoreDocument.findCoreText(): CoreText =
        checkNotNull(operations.firstCoreText()) { "No CoreText in document" }

    private fun List<Operation>.firstCoreText(): CoreText? {
        for (op in this) {
            if (op is CoreText) return op
            if (op is Component) {
                op.list.firstCoreText()?.let {
                    return it
                }
            }
        }
        return null
    }
}
