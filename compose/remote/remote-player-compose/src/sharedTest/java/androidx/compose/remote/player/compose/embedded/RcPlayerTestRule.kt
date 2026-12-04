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

package androidx.compose.remote.player.compose.embedded

import android.content.Context
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.remote.core.CoreDocument
import androidx.compose.remote.creation.compose.capture.RemoteCreationDisplayInfo
import androidx.compose.remote.creation.compose.capture.createRemoteCreationDisplayInfo
import androidx.compose.remote.creation.compose.capture.heightDp
import androidx.compose.remote.creation.compose.capture.widthDp
import androidx.compose.remote.creation.compose.layout.RemoteComposable
import androidx.compose.remote.creation.profile.Profile
import androidx.compose.remote.creation.profile.RcPlatformProfiles
import androidx.compose.remote.player.compose.ExperimentalRemotePlayerApi
import androidx.compose.remote.player.compose.RemoteComposePlayerFlags
import androidx.compose.remote.player.core.state.StateUpdater
import androidx.compose.remote.testing.RecordedDocument
import androidx.compose.remote.testing.RemoteBaseContentTestRule
import androidx.compose.remote.testing.RemoteBaseContentTester
import androidx.compose.remote.testing.rememberRecordedDocument
import androidx.compose.runtime.Composable
import androidx.compose.runtime.MutableState
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.test.junit4.ComposeContentTestRule
import androidx.test.core.app.ApplicationProvider
import org.junit.rules.TestRule
import org.junit.runner.Description
import org.junit.runners.model.Statement

/**
 * A [TestRule] for testing the embedded player (`RcPlayer`).
 *
 * Uses [RemoteBaseContentTestRule] to set Remote Compose content and renders it via [RcPlayer].
 */
@OptIn(ExperimentalRemotePlayerApi::class)
class RcPlayerTestRule(val baseRule: RemoteBaseContentTestRule = RemoteBaseContentTestRule()) :
    TestRule by baseRule, ComposeContentTestRule by baseRule {

    val composeRule: ComposeContentTestRule
        get() = baseRule.composeTestRule

    /**
     * Picks the [RcPlayer] features for a captured document. When null, the player uses the library
     * features for the document's profile, as the [RcPlayer] overloads without features do.
     */
    @ExperimentalRemotePlayerApi var features: ((CoreDocument) -> RcPlayerFeatureSet)? = null

    override fun apply(base: Statement, description: Description): Statement =
        baseRule.apply(
            object : Statement() {
                override fun evaluate() {
                    val previous = RemoteComposePlayerFlags.isEmbeddedPlayerEnabled
                    try {
                        RemoteComposePlayerFlags.isEmbeddedPlayerEnabled = true
                        base.evaluate()
                    } finally {
                        RemoteComposePlayerFlags.isEmbeddedPlayerEnabled = previous
                    }
                }
            },
            description,
        )

    /**
     * Captures a remote document from [content] and sets it on [RcPlayer].
     *
     * @return The captured [CoreDocument].
     */
    fun setRemoteContent(
        customPlugins: CustomPluginRegistry? = null,
        typefaceResolver: RcTypefaceResolver? = null,
        documentResolver: RcDocumentResolver? = null,
        profile: Profile = RcPlatformProfiles.ANDROIDX,
        onNamedAction: (name: String, value: Any?, stateUpdater: StateUpdater) -> Unit =
            { _, _, _ ->
            },
        onAction: (actionId: Int, value: String?) -> Unit = { _, _ -> },
        remoteCreationDisplayInfo: RemoteCreationDisplayInfo =
            createRemoteCreationDisplayInfo(
                context = ApplicationProvider.getApplicationContext(),
                size =
                    run {
                        val context = ApplicationProvider.getApplicationContext<Context>()
                        val density = context.resources.displayMetrics.density
                        Size(100f * density, 100f * density)
                    },
            ),
        modifier: Modifier =
            Modifier.size(
                remoteCreationDisplayInfo.widthDp,
                remoteCreationDisplayInfo.heightDp,
            ),
        playComposableWrapper: @Composable (composable: @Composable () -> Unit) -> Unit =
            { content ->
                Box(modifier = modifier) { content() }
            },
        content: @Composable @RemoteComposable () -> Unit,
    ): CoreDocument {
        var createdDocument: CoreDocument? = null

        baseRule.setContent(
            creation =
                object : RemoteBaseContentTester.Creation {
                    @Composable
                    override fun rememberRemoteDocument(
                        composable: @RemoteComposable @Composable () -> Unit
                    ): MutableState<RecordedDocument?> {
                        return rememberRecordedDocument(
                            creationDisplayInfo = remoteCreationDisplayInfo,
                            profile = profile,
                            content = composable,
                        )
                    }
                },
            player =
                object : RemoteBaseContentTester.Player {
                    @Composable
                    override fun Play(document: RecordedDocument, size: Size) {
                        val coreDocument = document.coreDocument
                        RcPlayer(
                            document = coreDocument,
                            features =
                                features?.invoke(coreDocument)
                                    ?: RcPlayerFeatures.forProfiles(coreDocument.profileMask),
                            customPlugins = customPlugins,
                            typefaceResolver = typefaceResolver,
                            documentResolver = documentResolver,
                            onNamedAction = onNamedAction,
                            onAction = onAction,
                        )
                    }
                },
            size =
                Size(
                    remoteCreationDisplayInfo.widthDp.value,
                    remoteCreationDisplayInfo.heightDp.value,
                ),
            playComposableWrapper = playComposableWrapper,
            onCoreDocumentCreated = { doc -> createdDocument = doc },
            composable = content,
        )

        while (createdDocument == null) {
            waitForIdle()
            mainClock.advanceTimeByFrame()
        }
        waitForIdle()
        return createdDocument!!
    }
}
