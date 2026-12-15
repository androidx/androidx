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

package androidx.xr.compose.subspace

import android.view.View
import android.view.ViewGroup
import androidx.compose.material3.Text
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.rememberCompositionContext
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.xr.compose.R
import androidx.xr.compose.subspace.layout.CorePanelEntity
import androidx.xr.compose.subspace.node.Logger
import androidx.xr.compose.subspace.node.SubspaceLayoutNode
import androidx.xr.compose.subspace.node.SubspaceOwner
import androidx.xr.compose.testing.SubspaceTestingActivity
import androidx.xr.compose.testing.configureFakeSession
import androidx.xr.runtime.math.IntSize2d
import androidx.xr.scenecore.PanelEntity
import androidx.xr.scenecore.scene
import com.google.common.truth.Truth.assertThat
import kotlin.coroutines.CoroutineContext
import kotlin.coroutines.EmptyCoroutineContext
import kotlin.test.assertFailsWith
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/** Tests for [SpatialComposeView]. */
@RunWith(AndroidJUnit4::class)
class SpatialComposeViewTest {

    // Migrate to `androidx.compose.ui.test.junit4.v2.createAndroidComposeRule`,
    // available starting with v1.11.0.
    // See API docs for details.
    @Suppress("DEPRECATION")
    @get:Rule
    val composeTestRule = createAndroidComposeRule<SubspaceTestingActivity>()

    @Test
    fun clearContentAndDispose_clearsTagAndPreventsRequestMeasureOnRequestLayout() {
        val session = composeTestRule.configureFakeSession()
        val view = SpatialComposeView(composeTestRule.activity)
        val panelEntity =
            PanelEntity.create(
                session = session,
                view = view,
                pixelDimensions = IntSize2d(100, 100),
                name = "TestPanel",
                parent = null,
            )
        val corePanelEntity =
            CorePanelEntity(
                pixelDensity = session.scene.virtualPixelDensity,
                entity = panelEntity,
            )
        var requestMeasureCount = 0
        val fakeOwner =
            object : SubspaceOwner {
                override val root: SubspaceLayoutNode = SubspaceLayoutNode()
                override var logger: Logger? = null
                override val coroutineContext: CoroutineContext = EmptyCoroutineContext

                override fun onAttach(node: SubspaceLayoutNode) {}

                override fun onDetach(node: SubspaceLayoutNode) {}

                override fun onRecompositionComplete() {}

                override fun requestMeasure(node: SubspaceLayoutNode, forceRequest: Boolean) {
                    requestMeasureCount++
                }

                override fun requestLayout(node: SubspaceLayoutNode, forceRequest: Boolean) {}

                override fun requestEntityUpdate(node: SubspaceLayoutNode, forceRequest: Boolean) {}
            }
        val layoutNode = SubspaceLayoutNode()
        layoutNode.attach(fakeOwner)
        corePanelEntity.layout = layoutNode
        view.setTag(R.id.compose_xr_local_view_entity, corePanelEntity)

        requestMeasureCount = 0
        view.requestLayout()
        assertThat(requestMeasureCount).isEqualTo(1)

        view.clearContentAndDispose()

        assertThat(view.getTag(R.id.compose_xr_local_view_entity)).isNull()
        assertThat(view.visibility).isEqualTo(View.GONE)
        assertThat(requestMeasureCount).isEqualTo(1)

        view.requestLayout()
        assertThat(requestMeasureCount).isEqualTo(1)
    }

    @Test
    fun clearContentAndDispose_beforeAttach_doesNotCreateCompositionOnAttach() {
        var enterCount = 0
        var createdView: SpatialComposeView? = null

        composeTestRule.setContent {
            val parentView = LocalView.current
            val context = LocalContext.current
            val compositionContext = rememberCompositionContext()
            if (createdView == null) {
                val view =
                    spatialComposeView(
                        parentView = parentView,
                        context = context,
                        compositionContext = compositionContext,
                        localId = 1L,
                    )
                view.setContent {
                    DisposableEffect(Unit) {
                        enterCount++
                        onDispose {}
                    }
                    Text("Detached content")
                }
                view.clearContentAndDispose()
                createdView = view
            }
        }

        composeTestRule.waitForIdle()
        val view = checkNotNull(createdView)
        val decorView = composeTestRule.activity.window.decorView as ViewGroup

        try {
            composeTestRule.runOnUiThread { decorView.addView(view) }
            composeTestRule.waitForIdle()

            assertThat(view.isAttachedToWindow).isTrue()
            assertThat(view.hasComposition).isFalse()
            assertThat(view.visibility).isEqualTo(View.GONE)
            assertThat(enterCount).isEqualTo(0)
        } finally {
            composeTestRule.runOnUiThread { decorView.removeView(view) }
        }
    }

    @Test
    fun setContent_afterClearContentAndDispose_throwsIllegalStateException() {
        val view = SpatialComposeView(composeTestRule.activity)
        view.clearContentAndDispose()

        assertFailsWith<IllegalStateException> { view.setContent { Text("Should fail") } }
    }
}
