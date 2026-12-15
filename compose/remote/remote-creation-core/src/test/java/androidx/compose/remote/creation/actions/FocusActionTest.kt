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

package androidx.compose.remote.creation.actions

import androidx.compose.remote.core.CoreDocument
import androidx.compose.remote.core.RcPlatformServices
import androidx.compose.remote.core.RcProfiles
import androidx.compose.remote.core.RemoteComposeBuffer
import androidx.compose.remote.core.operations.Header
import androidx.compose.remote.core.operations.layout.ClickModifierOperation
import androidx.compose.remote.core.operations.layout.Container
import androidx.compose.remote.core.operations.layout.managers.BoxLayout
import androidx.compose.remote.core.operations.layout.modifiers.FocusActionOperation
import androidx.compose.remote.core.operations.layout.modifiers.FocusActionOperation.FocusDirection
import androidx.compose.remote.creation.RemoteComposeWriter
import androidx.compose.remote.creation.modifiers.RecordingModifier
import com.google.common.truth.Truth.assertThat
import java.io.ByteArrayInputStream
import org.junit.Test
import org.junit.runner.RunWith
import org.junit.runners.JUnit4

@RunWith(JUnit4::class)
class FocusActionTest {

    @Test
    fun factories_constructExpectedTypesAndParameters() {
        val reqDefault = FocusAction.requestFocus(42)
        assertThat(reqDefault.type).isEqualTo(FocusActionOperation.REQUEST_ENTER)
        assertThat(reqDefault.targetComponentId).isEqualTo(42)

        val reqWithDir = FocusAction.requestFocus(99, FocusDirection.RIGHT)
        assertThat(reqWithDir.type).isEqualTo(FocusActionOperation.REQUEST_RIGHT)
        assertThat(reqWithDir.targetComponentId).isEqualTo(99)

        val move = FocusAction.moveFocus(FocusDirection.PREVIOUS)
        assertThat(move.type).isEqualTo(FocusActionOperation.MOVE_PREVIOUS)
        assertThat(move.targetComponentId).isEqualTo(FocusActionOperation.NO_TARGET_COMPONENT_ID)

        val clearDefault = FocusAction.clearFocus()
        assertThat(clearDefault.type).isEqualTo(FocusActionOperation.CLEAR)
        assertThat(clearDefault.targetComponentId)
            .isEqualTo(FocusActionOperation.NO_TARGET_COMPONENT_ID)

        val clearForced = FocusAction.clearFocus(true)
        assertThat(clearForced.type).isEqualTo(FocusActionOperation.CLEAR_FORCE)

        val clearUnforced = FocusAction.clearFocus(false)
        assertThat(clearUnforced.type).isEqualTo(FocusActionOperation.CLEAR)
    }

    @Test
    fun constructors_validateTypeAndTargetComponentIdRequirement() {
        assertThat(
                runCatching { FocusAction(FocusActionOperation.REQUEST_ENTER) }.exceptionOrNull()
            )
            .isInstanceOf(IllegalArgumentException::class.java)
        assertThat(runCatching { FocusAction((-1).toShort()) }.exceptionOrNull())
            .isInstanceOf(IllegalArgumentException::class.java)
        assertThat(runCatching { FocusAction(8.toShort(), 10) }.exceptionOrNull())
            .isInstanceOf(IllegalArgumentException::class.java)
        assertThat(runCatching { FocusAction(108.toShort()) }.exceptionOrNull())
            .isInstanceOf(IllegalArgumentException::class.java)
        assertThat(runCatching { FocusAction(202.toShort()) }.exceptionOrNull())
            .isInstanceOf(IllegalArgumentException::class.java)
        assertThat(runCatching { FocusAction.requestFocus(10, 99) }.exceptionOrNull())
            .isInstanceOf(IllegalArgumentException::class.java)
        assertThat(runCatching { FocusAction.moveFocus(-1) }.exceptionOrNull())
            .isInstanceOf(IllegalArgumentException::class.java)

        val moveNormalized = FocusAction(FocusActionOperation.MOVE_DOWN, 123)
        assertThat(moveNormalized.targetComponentId)
            .isEqualTo(FocusActionOperation.NO_TARGET_COMPONENT_ID)
    }

    @Test
    fun write_emitsFocusActionOperationsInsideClickModifier() {
        val profileMask = RcProfiles.PROFILE_ANDROIDX or RcProfiles.PROFILE_EXPERIMENTAL
        val writer =
            RemoteComposeWriter(
                RcPlatformServices.None,
                CoreDocument.DOCUMENT_API_LEVEL,
                RemoteComposeWriter.hTag(Header.DOC_WIDTH, 200),
                RemoteComposeWriter.hTag(Header.DOC_HEIGHT, 200),
                RemoteComposeWriter.hTag(Header.DOC_PROFILES, profileMask),
            )
        writer.root {
            writer.box(
                RecordingModifier()
                    .size(100, 100)
                    .onClick(
                        FocusAction.requestFocus(10, FocusDirection.DOWN),
                        FocusAction.moveFocus(FocusDirection.NEXT),
                        FocusAction.clearFocus(true),
                        FocusAction.clearFocus(false),
                    ),
                BoxLayout.START,
                BoxLayout.TOP,
            ) {}
        }

        val doc =
            CoreDocument().apply {
                mProfileMask = profileMask
                initFromBuffer(
                    RemoteComposeBuffer.fromInputStream(
                        ByteArrayInputStream(writer.encodeToByteArray())
                    )
                )
            }

        val actions = ArrayList<FocusActionOperation>()
        fun collect(container: Container) {
            for (op in container.list) {
                if (op is ClickModifierOperation) {
                    for (action in op.list) {
                        if (action is FocusActionOperation) {
                            actions.add(action)
                        }
                    }
                }
                if (op is BoxLayout) {
                    for (mod in op.componentModifiers.modifiersList) {
                        if (mod is ClickModifierOperation) {
                            for (action in mod.list) {
                                if (action is FocusActionOperation) {
                                    actions.add(action)
                                }
                            }
                        }
                    }
                }
                if (op is Container) {
                    collect(op)
                }
            }
        }
        collect(doc.rootLayoutComponent!!)

        assertThat(actions).hasSize(4)

        assertThat(actions[0].type).isEqualTo(FocusActionOperation.REQUEST_DOWN)
        assertThat(actions[0].targetComponentId).isEqualTo(10)

        assertThat(actions[1].type).isEqualTo(FocusActionOperation.MOVE_NEXT)
        assertThat(actions[1].targetComponentId)
            .isEqualTo(FocusActionOperation.NO_TARGET_COMPONENT_ID)

        assertThat(actions[2].type).isEqualTo(FocusActionOperation.CLEAR_FORCE)

        assertThat(actions[3].type).isEqualTo(FocusActionOperation.CLEAR)
    }
}
