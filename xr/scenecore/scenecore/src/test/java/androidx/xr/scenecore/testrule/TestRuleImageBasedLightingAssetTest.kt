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

package androidx.xr.scenecore.testRule

import android.net.Uri
import androidx.activity.ComponentActivity
import androidx.lifecycle.LifecycleOwner
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.xr.runtime.Session
import androidx.xr.runtime.SessionCreateSuccess
import androidx.xr.scenecore.ImageBasedLightingAsset
import androidx.xr.scenecore.callFromBackgroundThread
import androidx.xr.scenecore.testing.SceneCoreTestRule
import com.google.common.truth.Truth.assertThat
import java.nio.file.Paths
import kotlin.test.assertFailsWith
import kotlin.test.assertIs
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.StandardTestDispatcher
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric

@RunWith(AndroidJUnit4::class)
class TestRuleImageBasedLightingAssetTest {
    @Rule @JvmField val sceneCoreTestRule = SceneCoreTestRule()

    private lateinit var session: Session

    private val activity =
        Robolectric.buildActivity(ComponentActivity::class.java).create().start().get()

    @Before
    fun setUp(): Unit = runBlocking {
        val testDispatcher = StandardTestDispatcher()
        val result =
            Session.create(
                context = activity,
                coroutineContext = testDispatcher,
                lifecycleOwner = activity as LifecycleOwner,
            )

        assertThat(result).isInstanceOf(SessionCreateSuccess::class.java)

        session = (result as SessionCreateSuccess).session
    }

    @Test
    fun imageBasedLightingAsset_createFromZip_failsForExrFile() {
        runBlocking {
            @Suppress("NewApi")
            val exception =
                assertFailsWith<IllegalArgumentException> {
                    ImageBasedLightingAsset.createFromZip(session, Paths.get("test.exr"))
                }

            assertThat(exception)
                .hasMessageThat()
                .contains("Only preprocessed skybox files with the .zip extension are supported.")
        }
    }

    @Test
    fun imageBasedLightingAsset_createFromZip_withZipExtension_passes() {
        runBlocking {
            @Suppress("NewApi")
            val iblAsset = ImageBasedLightingAsset.createFromZip(session, Paths.get("test.zip"))
            val imageBasedLightingAssetTester =
                requireNotNull(sceneCoreTestRule.createTester(iblAsset))

            assertIs<ImageBasedLightingAsset>(iblAsset)
            assertThat(imageBasedLightingAssetTester.assetPath).isEqualTo("test.zip")
        }
    }

    @Test
    fun imageBasedLightingAsset_createFromZip_withUriQueryParams_passes() {
        runBlocking {
            val uri = Uri.parse("https://example.com/skybox.zip?token=abc")
            val iblAsset = ImageBasedLightingAsset.createFromZip(session, uri)
            val imageBasedLightingAssetTester = sceneCoreTestRule.createTester(iblAsset)

            assertIs<ImageBasedLightingAsset>(iblAsset)
            assertThat(imageBasedLightingAssetTester.assetPath)
                .isEqualTo("https://example.com/skybox.zip?token=abc")
        }
    }

    @Test
    fun imageBasedLightingAsset_createFromZip_withNonZipUriPathAndZipQuery_fails() {
        runBlocking {
            val uri = Uri.parse("https://example.com/skybox.exr?file=skybox.zip")
            val exception =
                assertFailsWith<IllegalArgumentException> {
                    ImageBasedLightingAsset.createFromZip(session, uri)
                }

            assertThat(exception)
                .hasMessageThat()
                .contains("Only preprocessed skybox files with the .zip extension are supported.")
        }
    }

    @Test
    fun imageBasedLightingAsset_createFromZip_withPathFromBackgroundThread_switchesToMainThread() {
        @Suppress("NewApi")
        val iblAsset = callFromBackgroundThread {
            ImageBasedLightingAsset.createFromZip(session, Paths.get("test.zip"))
        }

        assertThat(sceneCoreTestRule.createTester(iblAsset).assetPath).isEqualTo("test.zip")
    }

    @Test
    fun imageBasedLightingAsset_createFromZip_withUriFromBackgroundThread_switchesToMainThread() {
        val iblAsset = callFromBackgroundThread {
            ImageBasedLightingAsset.createFromZip(session, Uri.parse("https://example.com/a.zip"))
        }

        assertThat(sceneCoreTestRule.createTester(iblAsset).assetPath)
            .isEqualTo("https://example.com/a.zip")
    }
}
