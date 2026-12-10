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

package androidx.camera.integration.core

import android.content.Context
import android.content.Intent
import androidx.camera.camera2.Camera2Config
import androidx.camera.core.CameraSelector
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.testing.impl.CameraUtil
import androidx.camera.testing.impl.CoreAppTestUtil
import androidx.camera.testing.impl.RequireForegroundRule
import androidx.concurrent.futures.await
import androidx.test.core.app.ActivityScenario
import androidx.test.core.app.ApplicationProvider
import androidx.test.filters.LargeTest
import androidx.test.rule.GrantPermissionRule
import androidx.testutils.LocaleTestUtils
import androidx.testutils.withActivity
import com.google.common.truth.Truth.assertThat
import java.util.concurrent.TimeUnit
import org.junit.After
import org.junit.AfterClass
import org.junit.Assume
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.junit.runners.Parameterized

@LargeTest
@RunWith(Parameterized::class)
class InitializationTest(private val config: TestConfig) {

    @get:Rule(order = 0)
    val postTestCameraAvailability =
        CameraUtil.PostTestCameraAvailability(
            listOf(CameraSelector.LENS_FACING_BACK, CameraSelector.LENS_FACING_FRONT)
        )

    @get:Rule(order = 1)
    val requireForegroundRule = RequireForegroundRule {
        Assume.assumeTrue(CameraUtil.deviceHasCamera())
        CoreAppTestUtil.assumeCompatibleDevice()
    }

    @get:Rule(order = 2)
    val useCamera =
        CameraUtil.grantCameraPermissionAndPreTestAndPostTest(
            CameraUtil.PreTestCamera(),
            CameraUtil.PreTestCameraIdList(Camera2Config.defaultConfig()),
            /* postTestCameraAvailability= */ null,
        )
    @get:Rule(order = 3)
    val storagePermissionRule: GrantPermissionRule =
        GrantPermissionRule.grant(android.Manifest.permission.WRITE_EXTERNAL_STORAGE)
    @get:Rule(order = 4)
    val recordAudioRule: GrantPermissionRule =
        GrantPermissionRule.grant(android.Manifest.permission.RECORD_AUDIO)

    data class TestConfig(val locale: String)

    companion object {
        // See https://developer.android.com/guide/topics/resources/pseudolocales for more
        // information on pseudolocales.
        private const val PSEUDOLOCALE_LTR = "en_XA"
        private const val PSEUDOLOCALE_RTL = "ar_XB"

        @JvmStatic
        @Parameterized.Parameters(name = "{0}")
        fun spec(): List<TestConfig> {
            return listOf(LocaleTestUtils.DEFAULT_TEST_LANGUAGE, PSEUDOLOCALE_LTR, PSEUDOLOCALE_RTL)
                .map { orientation -> TestConfig(orientation) }
        }

        @AfterClass
        @JvmStatic
        fun shutdownCameraX() {
            val context = ApplicationProvider.getApplicationContext<Context>()
            val cameraProvider = ProcessCameraProvider.getInstance(context)[10, TimeUnit.SECONDS]
            cameraProvider.shutdownAsync()[10, TimeUnit.SECONDS]
        }
    }

    private var providerResult: CameraXViewModel.CameraProviderResult? = null
    private val localeUtil = LocaleTestUtils(ApplicationProvider.getApplicationContext() as Context)

    @Before
    fun setUp() {
        localeUtil.setLocale(config.locale)

        requireForegroundRule.deferCleanup {
            if (providerResult?.hasProvider() == true) {
                providerResult!!.provider!!.shutdownAsync().await()
                providerResult = null
            }
        }
    }

    @After
    fun tearDown() {
        localeUtil.resetLocale()
    }

    // Use auto-initialization in various locales to ensure the CameraXConfig.Provider which is
    // provided by meta-data is not translated.
    @Test
    fun canAutoInitialize() {
        val intent =
            Intent(ApplicationProvider.getApplicationContext(), CameraXActivity::class.java)
        with(ActivityScenario.launch<CameraXActivity>(intent)) {
            use {
                val initIdlingResource = withActivity { initializationIdlingLatch }

                initIdlingResource.await(60, TimeUnit.SECONDS)

                providerResult = withActivity { cameraProviderResult!! }
                assertThat(providerResult?.error).isNull()
            }
        }
    }
}
