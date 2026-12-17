/*
 * Copyright 2025 The Android Open Source Project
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

package androidx.appfunctions

import android.app.AppInteractionSession
import android.app.Application
import android.content.Context
import android.content.pm.PackageInfo
import android.os.Build
import android.os.Process
import android.os.UserManager
import androidx.appfunctions.internal.AppSearchAppFunctionReader
import androidx.appfunctions.internal.PlatformAppFunctionReader
import androidx.appfunctions.metadata.AppFunctionComponentsMetadata
import androidx.appfunctions.metadata.AppFunctionMetadata
import androidx.appfunctions.metadata.AppFunctionPackageMetadata
import androidx.appfunctions.metadata.AppFunctionResponseMetadata
import androidx.appfunctions.metadata.AppFunctionSchemaMetadata
import androidx.appfunctions.metadata.AppFunctionUnitTypeMetadata
import androidx.appfunctions.testing.FakeAppFunctionManagerApi
import androidx.appfunctions.testing.FakeAppFunctionReader
import androidx.test.core.app.ApplicationProvider
import com.google.common.truth.Truth.assertThat
import kotlin.test.assertIs
import kotlinx.coroutines.test.runTest
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.mockito.Mockito.mock
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowProcess
import org.robolectric.shadows.ShadowUserManager

@RunWith(RobolectricTestRunner::class)
@Config(minSdk = 33)
class AppFunctionManagerUnitTest {
    private val context = ApplicationProvider.getApplicationContext<Context>()
    private val fakeAppFunctionReader = FakeAppFunctionReader()
    private val fakeAppFunctionApi = FakeAppFunctionManagerApi()
    private lateinit var mAppFunctionManager: AppFunctionManager

    @Before
    fun setup() {
        mAppFunctionManager =
            AppFunctionManager(
                context,
                fakeAppFunctionReader,
                fakeAppFunctionApi,
            )
    }

    @Test
    fun executeAppFunction_functionNotExist_shouldThrow() = runTest {
        fakeAppFunctionApi.executeAppFunctionResponse =
            ExecuteAppFunctionResponse.Success(AppFunctionData.EMPTY)

        val response =
            mAppFunctionManager.executeAppFunction(
                request = ExecuteAppFunctionRequest("x", "y", AppFunctionData.EMPTY)
            )

        val errorResponse = assertIs<ExecuteAppFunctionResponse.Error>(response)
        assertThat(errorResponse.error)
            .isInstanceOf(AppFunctionFunctionNotFoundException::class.java)
    }

    @Test
    fun executeAppFunction_success() = runTest {
        val functionId = "functionId"
        val packageName = "com.pkg"
        fakeAppFunctionReader.addAppFunctionMetadata(
            AppFunctionMetadata(
                name = AppFunctionName(packageName = packageName, functionIdentifier = functionId),
                packageMetadata =
                    AppFunctionPackageMetadata(
                        packageName = packageName,
                        components = AppFunctionComponentsMetadata(),
                    ),
                schema =
                    AppFunctionSchemaMetadata(category = "notes", name = "createNote", version = 1),
                parameters = emptyList(),
                response =
                    AppFunctionResponseMetadata(AppFunctionUnitTypeMetadata(isNullable = false)),
                scope = AppFunctionMetadata.SCOPE_GLOBAL,
            )
        )
        fakeAppFunctionApi.executeAppFunctionResponse =
            ExecuteAppFunctionResponse.Success(AppFunctionData.EMPTY)

        val response =
            mAppFunctionManager.executeAppFunction(
                request = ExecuteAppFunctionRequest(packageName, functionId, AppFunctionData.EMPTY)
            )
        assertThat(response).isInstanceOf(ExecuteAppFunctionResponse.Success::class.java)
    }

    @Test
    @Config(minSdk = Build.VERSION_CODES_FULL.CINNAMON_BUN_2)
    fun executeAppFunctionWithSession_functionNotExist_shouldThrow() = runTest {
        val session = mock(AppInteractionSession::class.java)
        fakeAppFunctionApi.executeAppFunctionResponse =
            ExecuteAppFunctionResponse.Success(AppFunctionData.EMPTY)

        val response =
            mAppFunctionManager.executeAppFunction(
                appInteractionSession = session,
                request = ExecuteAppFunctionRequest("x", "y", AppFunctionData.EMPTY),
            )

        val errorResponse = assertIs<ExecuteAppFunctionResponse.Error>(response)
        assertThat(errorResponse.error)
            .isInstanceOf(AppFunctionFunctionNotFoundException::class.java)
    }

    @Test
    @Config(minSdk = Build.VERSION_CODES_FULL.CINNAMON_BUN_2)
    fun executeAppFunctionWithSession_success() = runTest {
        val session = mock(AppInteractionSession::class.java)
        val functionId = "functionId"
        val packageName = "com.pkg"
        fakeAppFunctionReader.addAppFunctionMetadata(
            AppFunctionMetadata(
                name = AppFunctionName(packageName = packageName, functionIdentifier = functionId),
                packageMetadata =
                    AppFunctionPackageMetadata(
                        packageName = packageName,
                        components = AppFunctionComponentsMetadata(),
                    ),
                schema =
                    AppFunctionSchemaMetadata(category = "notes", name = "createNote", version = 1),
                parameters = emptyList(),
                response =
                    AppFunctionResponseMetadata(AppFunctionUnitTypeMetadata(isNullable = false)),
                scope = AppFunctionMetadata.SCOPE_GLOBAL,
            )
        )
        fakeAppFunctionApi.executeAppFunctionResponse =
            ExecuteAppFunctionResponse.Success(AppFunctionData.EMPTY)

        val response =
            mAppFunctionManager.executeAppFunction(
                appInteractionSession = session,
                request = ExecuteAppFunctionRequest(packageName, functionId, AppFunctionData.EMPTY),
            )
        assertThat(response).isInstanceOf(ExecuteAppFunctionResponse.Success::class.java)
        assertThat(fakeAppFunctionApi.lastAppInteractionSession).isSameInstanceAs(session)
    }

    @Test
    fun getInstance_whenProfileUser_returnsNull() {
        Shadows.shadowOf(context.getSystemService(UserManager::class.java)!!)
            .addProfile(1, 0, "Profile", ShadowUserManager.FLAG_PROFILE)

        val instance = AppFunctionManager.getInstance(context)

        assertThat(instance).isNull()
    }

    @Test
    @Config(minSdk = Build.VERSION_CODES.CINNAMON_BUN)
    fun getInstance_nonPccWithReadGlobalAppSearch_usesPlatformReader() {
        ShadowProcess.setUid(Process.FIRST_APPLICATION_UID)
        grantPermissions(READ_GLOBAL_APP_SEARCH_DATA)

        val instance = AppFunctionManager.getInstance(context)!!

        assertThat(instance.appFunctionReader).isInstanceOf(PlatformAppFunctionReader::class.java)
    }

    @Test
    @Config(minSdk = Build.VERSION_CODES.CINNAMON_BUN)
    fun getInstance_pccWithoutDiscoveryWithReadGlobalAppSearch_usesAppSearchReader() {
        ShadowProcess.setUid(FIRST_PCC_UID)
        grantPermissions(READ_GLOBAL_APP_SEARCH_DATA)

        val instance = AppFunctionManager.getInstance(context)!!

        assertThat(instance.appFunctionReader).isInstanceOf(AppSearchAppFunctionReader::class.java)
    }

    @Test
    @Config(minSdk = Build.VERSION_CODES.CINNAMON_BUN)
    fun getInstance_pccWithoutReadGlobalAppSearch_usesPlatformReader() {
        ShadowProcess.setUid(FIRST_PCC_UID)

        val instance = AppFunctionManager.getInstance(context)!!

        assertThat(instance.appFunctionReader).isInstanceOf(PlatformAppFunctionReader::class.java)
    }

    @Test
    @Config(minSdk = Build.VERSION_CODES.CINNAMON_BUN)
    fun getInstance_pccWithDiscoverPermission_usesPlatformReader() {
        ShadowProcess.setUid(FIRST_PCC_UID)
        grantPermissions(DISCOVER_APP_FUNCTIONS, READ_GLOBAL_APP_SEARCH_DATA)

        val instance = AppFunctionManager.getInstance(context)!!

        assertThat(instance.appFunctionReader).isInstanceOf(PlatformAppFunctionReader::class.java)
    }

    private fun grantPermissions(vararg permissions: String) {
        Shadows.shadowOf(context as Application).grantPermissions(*permissions)
        val packageInfo =
            Shadows.shadowOf(context.packageManager)
                .getInternalMutablePackageInfo(context.packageName)
        packageInfo.requestedPermissions = permissions.copyOf()
        packageInfo.requestedPermissionsFlags =
            IntArray(permissions.size) { PackageInfo.REQUESTED_PERMISSION_GRANTED }
    }

    private companion object {
        private const val FIRST_PCC_UID = 30000
        private const val DISCOVER_APP_FUNCTIONS = "android.permission.DISCOVER_APP_FUNCTIONS"
        private const val READ_GLOBAL_APP_SEARCH_DATA =
            "android.permission.READ_GLOBAL_APP_SEARCH_DATA"
    }
}
