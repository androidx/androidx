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

package androidx.compose.remote.testing

import androidx.annotation.RestrictTo
import androidx.compose.remote.core.CoreDocument
import androidx.compose.remote.creation.compose.layout.RemoteComposable
import androidx.compose.runtime.Composable
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.junit4.ComposeContentTestRule

/**
 * Tests Remote Compose content creation and custom playback in [ComposeContentTestRule] or
 * [ComposeUiTest].
 *
 * Instead of calling [ComposeContentTestRule.setContent] or [ComposeUiTest.setContent] directly,
 * call [setContent] on this tester.
 */
@RestrictTo(RestrictTo.Scope.LIBRARY_GROUP)
public class RemoteBaseContentTester
private constructor(
    private val setHostContent: (@Composable () -> Unit) -> Unit,
    internal val captureRootNode: () -> ImageBitmap,
) {

    @RestrictTo(RestrictTo.Scope.LIBRARY_GROUP)
    public constructor(
        composeTestRule: ComposeContentTestRule
    ) : this(
        setHostContent = composeTestRule::setContent,
        captureRootNode = composeTestRule::captureRootNodeToImage,
    )

    public constructor(
        composeTest: ComposeUiTest
    ) : this(
        setHostContent = composeTest::setContent,
        captureRootNode = composeTest::captureRootNodeToImage,
    )

    /** Captures [composable] via [creation] and renders the resulting document via [player]. */
    public fun setContent(
        creation: Creation,
        creationComposableWrapper: (@Composable (composable: @Composable () -> Unit) -> Unit) = {
            it()
        },
        onCoreDocumentCreated: ((CoreDocument) -> Unit)? = null,
        player: Player,
        size: Size,
        playComposableWrapper: (@Composable (composable: @Composable () -> Unit) -> Unit) = {
            it()
        },
        composable: @RemoteComposable @Composable () -> Unit,
    ) {
        setHostContent {
            val documentState = remember { mutableStateOf<RecordedDocument?>(null) }
            val creationContent: @Composable () -> Unit = {
                val docState = creation.rememberRemoteDocument(composable = composable)
                documentState.value = docState.value
            }
            creationComposableWrapper(creationContent)

            documentState.value?.let {
                onCoreDocumentCreated?.invoke(it.coreDocument)

                val playContent: @Composable () -> Unit = {
                    player.Play(document = it, size = size)
                }
                playComposableWrapper { playContent() }
            }
        }
    }

    public interface Creation {
        @Composable
        public fun rememberRemoteDocument(
            composable: @RemoteComposable @Composable () -> Unit
        ): MutableState<RecordedDocument?>
    }

    public interface Player {
        @Composable public fun Play(document: RecordedDocument, size: Size)
    }
}

/**
 * Captures the visual content of the root Compose node as an [ImageBitmap].
 *
 * @return captured hierarchy rendering as an image
 */
@RestrictTo(RestrictTo.Scope.LIBRARY_GROUP)
public fun RemoteBaseContentTester.captureRootToImage(): ImageBitmap = captureRootNode()
