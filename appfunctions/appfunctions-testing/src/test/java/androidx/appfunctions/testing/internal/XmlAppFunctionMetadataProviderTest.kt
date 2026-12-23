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

package androidx.appfunctions.testing.internal

import android.os.Build
import androidx.appfunctions.AppFunctionService
import androidx.test.filters.SdkSuppress
import androidx.test.platform.app.InstrumentationRegistry
import com.google.common.truth.Truth.assertThat
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(minSdk = Build.VERSION_CODES.BAKLAVA)
@SdkSuppress(minSdkVersion = Build.VERSION_CODES.BAKLAVA)
class XmlAppFunctionMetadataProviderTest {
    private val targetContext = InstrumentationRegistry.getInstrumentation().targetContext

    @Test
    fun getServiceClassForFunction_returnsAppFunctionServiceClass_whenValidFunctionIdentifier() {
        val provider = XmlAppFunctionMetadataProvider(targetContext)
        provider.reload()

        val serviceClass =
            provider.getServiceClassForFunction(
                "androidx.appfunctions.testing.BaseTestAppFunctionService#createNote"
            )

        val expectedServiceClass =
            Class.forName("androidx.appfunctions.testing.TestAppFunctionService")
        assertThat(AppFunctionService::class.java.isAssignableFrom(serviceClass!!)).isTrue()
        assertThat(serviceClass).isEqualTo(expectedServiceClass)
    }

    @Test
    fun getServiceClassForFunction_returnsNull_whenFunctionIdentifierNotFound() {
        val provider = XmlAppFunctionMetadataProvider(targetContext)
        provider.reload()

        val serviceClass = provider.getServiceClassForFunction("invalid#function")

        assertThat(serviceClass).isNull()
    }

    @Test
    fun reload_populatesDescriptionsFromXml() {
        val provider = XmlAppFunctionMetadataProvider(targetContext)
        provider.reload()

        val addMetadata =
            provider.snapshot.functionIdToMetadataMap[
                    "androidx.appfunctions.testing.BaseTestAppFunctionService#add"]

        assertThat(addMetadata).isNotNull()
        assertThat(addMetadata!!.description).isEqualTo("Adds two numbers together.")
        assertThat(addMetadata.parameters.single { it.name == "num1" }.description)
            .isEqualTo("The first number.")
        assertThat(addMetadata.parameters.single { it.name == "num2" }.description)
            .isEqualTo("The second number.")
        assertThat(addMetadata.response.description).isEqualTo("The sum of the two numbers.")
    }

    @Test
    fun reload_populatesComponentsMetadataFromXml() {
        val provider = XmlAppFunctionMetadataProvider(targetContext)
        provider.reload()

        assertThat(provider.snapshot.componentsMetadata.dataTypes.keys)
            .containsAtLeast(
                "androidx.appfunctions.testing.DateTime",
                "androidx.appfunctions.testing.MyNote",
                "androidx.appfunctions.testing.CreateNoteParameters",
                "androidx.appfunctions.testing.CreateNoteResponse",
            )
    }
}
