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

package androidx.compose.remote.core.operations

import androidx.compose.remote.core.CoreDocument
import androidx.compose.remote.core.Operations
import androidx.compose.remote.core.RcPlatformServices
import androidx.compose.remote.core.RcProfiles
import androidx.compose.remote.core.RemoteComposeBuffer
import androidx.compose.remote.core.operations.layout.RootLayoutComponent
import androidx.compose.remote.core.testing.HeadlessRemoteContext
import androidx.compose.remote.core.testing.SoftwareRasterPaintContext
import androidx.compose.remote.creation.RemoteComposeWriter
import androidx.compose.remote.creation.modifiers.RecordingModifier
import com.google.common.truth.Truth.assertThat
import java.io.ByteArrayInputStream
import org.junit.Test
import org.junit.runner.RunWith
import org.junit.runners.JUnit4

@RunWith(JUnit4::class)
class PathDataTest {

    @Test
    fun apply_reinitializesPathDataAfterContextReset() {
        val pathFloats =
            floatArrayOf(
                PathData.MOVE_NAN,
                START_X,
                START_Y,
                PathData.LINE_NAN,
                END_X,
                END_Y,
                PathData.CLOSE_NAN,
            )
        val pathData = PathData(PATH_ID, pathFloats, WINDING_EVEN_ODD)
        val doc =
            CoreDocument().apply {
                operations.add(RootLayoutComponent(ROOT_COMPONENT_ID))
                operations.add(pathData)
            }
        val context =
            object : HeadlessRemoteContext() {
                override fun loadPathData(instanceId: Int, winding: Int, floatPath: FloatArray) {
                    mRemoteComposeState.putPathData(instanceId, floatPath)
                    mRemoteComposeState.putPathWinding(instanceId, winding)
                }

                override fun getPathData(instanceId: Int): FloatArray? {
                    return mRemoteComposeState.getPathData(instanceId)
                }
            }

        doc.initializeContext(context)
        val firstPassPath = context.getPathData(PATH_ID)
        doc.initializeContext(context)
        val secondPassPath = context.getPathData(PATH_ID)

        assertThat(firstPassPath).isNotNull()
        assertThat(secondPassPath).isSameInstanceAs(firstPassPath)
        assertThat(secondPassPath).isEqualTo(pathFloats)
        assertThat(doc.remoteComposeState.getPathWinding(PATH_ID)).isEqualTo(WINDING_EVEN_ODD)
    }

    @Test
    fun apply_skipsReloadWhenPathUnchangedAndAlreadyInContext() {
        val pathFloats =
            floatArrayOf(
                PathData.MOVE_NAN,
                START_X,
                START_Y,
                PathData.LINE_NAN,
                END_X,
                END_Y,
                PathData.CLOSE_NAN,
            )
        val pathData = PathData(PATH_ID, pathFloats, WINDING_NON_ZERO)
        var loadCount = 0
        val context =
            object : HeadlessRemoteContext() {
                override fun loadPathData(instanceId: Int, winding: Int, floatPath: FloatArray) {
                    loadCount++
                    mRemoteComposeState.putPathData(instanceId, floatPath)
                }

                override fun getPathData(instanceId: Int): FloatArray? {
                    return mRemoteComposeState.getPathData(instanceId)
                }
            }

        pathData.apply(context)
        pathData.apply(context)

        assertThat(loadCount).isEqualTo(EXPECTED_SINGLE_LOAD_COUNT)
        assertThat(PathData.id()).isEqualTo(Operations.DATA_PATH)
    }

    @Test
    fun pathData_insideLayoutComponent_isRetainedAndUpdatedOnPaint() {
        var pathId = -1
        var dynamicX = 0f
        val writer =
            RemoteComposeWriter(
                RcPlatformServices.None,
                RemoteComposeWriter.hTag(Header.DOC_WIDTH, 200),
                RemoteComposeWriter.hTag(Header.DOC_HEIGHT, 200),
                RemoteComposeWriter.hTag(Header.DOC_PROFILES, RcProfiles.PROFILE_ANDROIDX),
            )
        dynamicX = writer.addFloatConstant(10f)
        writer.root {
            writer.startColumn(RecordingModifier().size(200, 200), 0, 0)
            pathId =
                writer.addPathData(
                    floatArrayOf(
                        PathData.MOVE_NAN,
                        0f,
                        0f,
                        PathData.LINE_NAN,
                        0f,
                        0f,
                        dynamicX,
                        50f,
                        PathData.CLOSE_NAN,
                    )
                )
            writer.startBox(RecordingModifier().size(100, 100))
            writer.endBox()
            writer.endColumn()
        }

        val doc =
            CoreDocument().apply {
                initFromBuffer(
                    RemoteComposeBuffer.fromInputStream(
                        ByteArrayInputStream(writer.encodeToByteArray())
                    )
                )
            }
        var loadCount = 0
        val context =
            object : HeadlessRemoteContext() {
                override fun loadPathData(instanceId: Int, winding: Int, floatPath: FloatArray) {
                    if (instanceId == pathId) loadCount++
                    mRemoteComposeState.putPathData(instanceId, floatPath)
                    mRemoteComposeState.putPathWinding(instanceId, winding)
                }

                override fun getPathData(instanceId: Int): FloatArray? {
                    return mRemoteComposeState.getPathData(instanceId)
                }
            }
        context.setDocument(doc)
        context.paintContext = SoftwareRasterPaintContext(context, 200, 200)
        context.mWidth = 200f
        context.mHeight = 200f
        doc.initializeContext(context)
        doc.paint(context, Theme.UNSPECIFIED)

        assertThat(context.getPathData(pathId)).isNotNull()
        assertThat(context.getPathData(pathId)!![6]).isEqualTo(10f)

        val loadsBeforeUpdate = loadCount
        context.loadFloat(Utils.idFromNan(dynamicX), 75f)
        doc.paint(context, Theme.UNSPECIFIED)

        assertThat(loadCount).isGreaterThan(loadsBeforeUpdate)
        assertThat(context.getPathData(pathId)!![6]).isEqualTo(75f)
    }

    companion object {
        private const val ROOT_COMPONENT_ID = 1
        private const val PATH_ID = 42
        private const val WINDING_NON_ZERO = 0
        private const val WINDING_EVEN_ODD = 1
        private const val START_X = 0f
        private const val START_Y = 0f
        private const val END_X = 10f
        private const val END_Y = 20f
        private const val EXPECTED_SINGLE_LOAD_COUNT = 1
    }
}
