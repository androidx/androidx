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

package androidx.core.hardware.display

import android.content.Context
import android.hardware.display.DisplayManager
import android.os.Build
import android.view.Display
import androidx.core.hardware.display.DisplayManagerCompat.DISPLAY_CATEGORY_ALL
import androidx.core.hardware.display.DisplayManagerCompat.DISPLAY_CATEGORY_BUILT_IN_DISPLAYS
import androidx.core.hardware.display.DisplayManagerCompat.DISPLAY_CATEGORY_PRESENTATION
import androidx.core.hardware.display.DisplayManagerCompat.DISPLAY_TYPE_INTERNAL
import androidx.test.core.app.ApplicationProvider
import com.google.common.truth.Truth.assertThat
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.Implementation
import org.robolectric.annotation.Implements
import org.robolectric.annotation.RealObject
import org.robolectric.annotation.internal.DoNotInstrument
import org.robolectric.shadow.api.Shadow
import org.robolectric.shadows.ShadowDisplayManager
import org.robolectric.util.ReflectionHelpers
import org.robolectric.util.reflector.Direct
import org.robolectric.util.reflector.ForType
import org.robolectric.util.reflector.Reflector.reflector

@RunWith(RobolectricTestRunner::class)
@DoNotInstrument
@Config(sdk = [Config.TARGET_SDK], shadows = [RecordingShadowDisplayManager::class])
class DisplayManagerCompatTest {

    private lateinit var context: Context
    private lateinit var displayManager: DisplayManager
    private lateinit var shadowDisplayManager: RecordingShadowDisplayManager
    private lateinit var displayManagerCompat: DisplayManagerCompat

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        displayManager = context.getSystemService(Context.DISPLAY_SERVICE) as DisplayManager
        shadowDisplayManager = Shadow.extract(displayManager)
        displayManagerCompat = DisplayManagerCompat.getInstance(context)
    }

    @Test
    @Config(sdk = [Build.VERSION_CODES.CINNAMON_BUN])
    fun builtInCategoryConstant_matchesPlatformConstant() {
        assertThat(DISPLAY_CATEGORY_BUILT_IN_DISPLAYS)
            .isEqualTo(DisplayManager.DISPLAY_CATEGORY_BUILT_IN_DISPLAYS)
    }

    @Test
    @Config(sdk = [Build.VERSION_CODES.CINNAMON_BUN])
    fun getDisplays_builtInCategory_delegatesToPlatformOnApi37() {
        val internalDisplayId =
            ShadowDisplayManager.addDisplay("w100dp-h200dp", DISPLAY_TYPE_INTERNAL)
        val expectedDisplays = arrayOf(displayManager.getDisplay(internalDisplayId))
        shadowDisplayManager.stubDisplaysByCategory =
            mapOf(DisplayManager.DISPLAY_CATEGORY_BUILT_IN_DISPLAYS to expectedDisplays)

        val result = displayManagerCompat.getDisplays(DISPLAY_CATEGORY_BUILT_IN_DISPLAYS)

        assertThat(result).isSameInstanceAs(expectedDisplays)
        assertThat(shadowDisplayManager.requestedCategories)
            .containsExactly(DisplayManager.DISPLAY_CATEGORY_BUILT_IN_DISPLAYS)
        assertThat(shadowDisplayManager.getDisplaysNoArgCallCount).isEqualTo(0)
    }

    @Test
    @Config(sdk = [Build.VERSION_CODES.BAKLAVA])
    fun getDisplays_builtInCategory_delegatesToPlatformOnApi36Minor1() {
        val internalDisplayId =
            ShadowDisplayManager.addDisplay("w100dp-h200dp", DISPLAY_TYPE_INTERNAL)
        val expectedDisplays = arrayOf(displayManager.getDisplay(internalDisplayId))
        shadowDisplayManager.stubDisplaysByCategory =
            mapOf(DisplayManager.DISPLAY_CATEGORY_BUILT_IN_DISPLAYS to expectedDisplays)

        val originalSdkIntFull = Build.VERSION.SDK_INT_FULL
        try {
            ReflectionHelpers.setStaticField(
                Build.VERSION::class.java,
                "SDK_INT_FULL",
                Build.VERSION_CODES_FULL.BAKLAVA_1,
            )

            val result = displayManagerCompat.getDisplays(DISPLAY_CATEGORY_BUILT_IN_DISPLAYS)

            assertThat(result).isSameInstanceAs(expectedDisplays)
            assertThat(shadowDisplayManager.requestedCategories)
                .containsExactly(DisplayManager.DISPLAY_CATEGORY_BUILT_IN_DISPLAYS)
            assertThat(shadowDisplayManager.getDisplaysNoArgCallCount).isEqualTo(0)
        } finally {
            ReflectionHelpers.setStaticField(
                Build.VERSION::class.java,
                "SDK_INT_FULL",
                originalSdkIntFull,
            )
        }
    }

    @Test
    @Config(
        sdk =
            [
                Build.VERSION_CODES.TIRAMISU,
                Build.VERSION_CODES.VANILLA_ICE_CREAM,
                Build.VERSION_CODES.BAKLAVA,
            ]
    )
    fun getDisplays_builtInCategory_usesFallbackOnApi33To36Minor0() {
        val internalDisplayId =
            ShadowDisplayManager.addDisplay("w100dp-h200dp", DISPLAY_TYPE_INTERNAL)
        ShadowDisplayManager.addDisplay("w300dp-h400dp", DISPLAY_TYPE_EXTERNAL)
        val expectedInternalDisplay = displayManager.getDisplay(internalDisplayId)

        val result = displayManagerCompat.getDisplays(DISPLAY_CATEGORY_BUILT_IN_DISPLAYS)

        assertThat(shadowDisplayManager.requestedCategories).containsExactly(DISPLAY_CATEGORY_ALL)
        assertThat(shadowDisplayManager.getDisplaysNoArgCallCount).isEqualTo(0)
        assertThat(result.map { it.displayId }).containsExactly(expectedInternalDisplay.displayId)
    }

    @Test
    @Config(sdk = [Build.VERSION_CODES.S_V2])
    fun getDisplays_builtInCategory_usesFallbackOnPreTiramisu() {
        val internalDisplayId =
            ShadowDisplayManager.addDisplay("w100dp-h200dp", DISPLAY_TYPE_INTERNAL)
        ShadowDisplayManager.addDisplay("w300dp-h400dp", DISPLAY_TYPE_EXTERNAL)
        val expectedInternalDisplay = displayManager.getDisplay(internalDisplayId)

        val result = displayManagerCompat.getDisplays(DISPLAY_CATEGORY_BUILT_IN_DISPLAYS)

        // DisplayManager.getDisplays() delegates internally to getDisplays(null).
        assertThat(shadowDisplayManager.requestedCategories).containsExactly(null)
        assertThat(shadowDisplayManager.getDisplaysNoArgCallCount).isEqualTo(1)
        assertThat(result.map { it.displayId }).containsExactly(expectedInternalDisplay.displayId)
    }

    @Test
    @Config(
        sdk =
            [
                Build.VERSION_CODES.S_V2,
                Build.VERSION_CODES.BAKLAVA,
                Build.VERSION_CODES.CINNAMON_BUN,
            ]
    )
    fun getDisplays_otherCategories_delegatesToPlatform() {
        displayManagerCompat.getDisplays(null)
        displayManagerCompat.getDisplays(DISPLAY_CATEGORY_PRESENTATION)

        assertThat(shadowDisplayManager.requestedCategories)
            .containsExactly(null, DISPLAY_CATEGORY_PRESENTATION)
            .inOrder()
        assertThat(shadowDisplayManager.getDisplaysNoArgCallCount).isEqualTo(0)
    }

    private companion object {
        const val DISPLAY_TYPE_EXTERNAL = 2
    }
}

@Implements(DisplayManager::class)
class RecordingShadowDisplayManager : ShadowDisplayManager() {
    @RealObject private lateinit var realDisplayManager: DisplayManager

    val requestedCategories: MutableList<String?> = mutableListOf()
    var getDisplaysNoArgCallCount: Int = 0
    var stubDisplaysByCategory: Map<String?, Array<Display>>? = null

    @Implementation
    protected fun getDisplays(): Array<Display> {
        getDisplaysNoArgCallCount++
        return reflector(DisplayManagerReflector::class.java, realDisplayManager).getDisplays()
    }

    @Implementation
    protected fun getDisplays(category: String?): Array<Display> {
        requestedCategories.add(category)
        stubDisplaysByCategory?.let { stubs ->
            if (stubs.containsKey(category)) {
                return stubs[category]!!
            }
        }
        return reflector(DisplayManagerReflector::class.java, realDisplayManager)
            .getDisplays(category)
    }

    @ForType(DisplayManager::class)
    interface DisplayManagerReflector {
        @Direct fun getDisplays(): Array<Display>

        @Direct fun getDisplays(category: String?): Array<Display>
    }
}
