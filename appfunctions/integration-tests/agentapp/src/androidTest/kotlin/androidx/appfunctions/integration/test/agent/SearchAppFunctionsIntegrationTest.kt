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
@file:OptIn(ExperimentalAppFunctionsApi::class)

package androidx.appfunctions.integration.test.agent

import android.Manifest
import android.os.Build
import androidx.appfunctions.AppFunctionManager
import androidx.appfunctions.AppFunctionName
import androidx.appfunctions.AppFunctionSearchSpec
import androidx.appfunctions.ExperimentalAppFunctionsApi
import androidx.appfunctions.integration.test.agent.AppFunctionMetadataHelper.FunctionIds.ACTIVITY_SCOPE_DYNAMIC_FUNCTION_ID
import androidx.appfunctions.integration.test.agent.AppFunctionMetadataHelper.FunctionIds.ADD_FUNCTION_ID
import androidx.appfunctions.integration.test.agent.AppFunctionMetadataHelper.FunctionIds.BEHAVIOR_HINTS_FUNCTION_ID
import androidx.appfunctions.integration.test.agent.AppFunctionMetadataHelper.FunctionIds.CREATE_NOTE_DISABLED_BY_DEFAULT_FUNCTION_ID
import androidx.appfunctions.integration.test.agent.AppFunctionMetadataHelper.FunctionIds.CREATE_NOTE_FUNCTION_ID
import androidx.appfunctions.integration.test.agent.AppFunctionMetadataHelper.FunctionIds.DEPRECATED_FUNCTION_ID
import androidx.appfunctions.integration.test.agent.AppFunctionMetadataHelper.FunctionIds.DISABLED_BY_DEFAULT_FUNCTION_ID
import androidx.appfunctions.integration.test.agent.AppFunctionMetadataHelper.FunctionIds.DYNAMIC_BEHAVIOR_HINTS_FUNCTION_ID
import androidx.appfunctions.integration.test.agent.AppFunctionMetadataHelper.FunctionIds.ENABLED_BY_DEFAULT_FUNCTION_ID
import androidx.appfunctions.integration.test.agent.AppFunctionMetadataHelper.FunctionIds.GLOBAL_SCOPE_DYNAMIC_FUNCTION_ID
import androidx.appfunctions.integration.test.agent.AppFunctionMetadataHelper.FunctionIds.SELF_ACCESS_DISABLED_COMPAT_FUNCTION_ID
import androidx.appfunctions.integration.test.agent.AppFunctionMetadataHelper.FunctionIds.SELF_ACCESS_FUNCTION_ID
import androidx.appfunctions.integration.test.agent.AppFunctionMetadataHelper.FunctionIds.SENTINEL_FUNCTION_ID
import androidx.appfunctions.integration.test.agent.AppFunctionMetadataHelper.FunctionIds.SYSTEM_ACCESS_FUNCTION_ID
import androidx.appfunctions.integration.test.agent.AppFunctionMetadataHelper.TARGET_APP_PACKAGE
import androidx.appfunctions.integration.test.agent.AppSearchMetadataHelper.isDynamicIndexerAvailable
import androidx.appfunctions.integration.test.agent.TestUtil.awaitAppFunctionsIndexed
import androidx.appfunctions.integration.test.agent.TestUtil.doBlocking
import androidx.appfunctions.integration.test.agent.TestUtil.grantAppFunctionAccess
import androidx.appfunctions.integration.test.agent.TestUtil.revokeAppFunctionAccess
import androidx.appfunctions.integration.test.agent.TestUtil.setAppFunctionStateRemoteAsync
import androidx.appfunctions.metadata.AppFunctionBehaviorHintsMetadata
import androidx.appfunctions.metadata.AppFunctionMetadata
import androidx.appfunctions.metadata.AppFunctionMetadata.Companion.SCOPE_ACTIVITY
import androidx.appfunctions.metadata.AppFunctionMetadata.Companion.SCOPE_GLOBAL
import androidx.test.filters.LargeTest
import androidx.test.filters.SdkSuppress
import androidx.test.platform.app.InstrumentationRegistry
import com.google.common.truth.Truth.assertThat
import org.junit.After
import org.junit.Assume.assumeFalse
import org.junit.Assume.assumeTrue
import org.junit.Before
import org.junit.Test

/** Integration tests for searchAppFunctions API. */
@SdkSuppress(minSdkVersion = Build.VERSION_CODES.BAKLAVA)
@LargeTest
class SearchAppFunctionsIntegrationTest {
    private val targetContext = InstrumentationRegistry.getInstrumentation().targetContext
    private lateinit var appFunctionManager: AppFunctionManager
    private val uiAutomation = InstrumentationRegistry.getInstrumentation().uiAutomation

    private val targetAppApkFile =
        InstrumentationRegistry.getArguments().getString("TARGET_APP_APK")
            ?: throw IllegalStateException("TARGET_APP_APK argument not found")

    private val functionsUnderTest =
        setOf(
            CREATE_NOTE_FUNCTION_ID,
            CREATE_NOTE_DISABLED_BY_DEFAULT_FUNCTION_ID,
            ADD_FUNCTION_ID,
            DEPRECATED_FUNCTION_ID,
            SENTINEL_FUNCTION_ID,
            DISABLED_BY_DEFAULT_FUNCTION_ID,
            ENABLED_BY_DEFAULT_FUNCTION_ID,
        )

    @Before
    fun setup() = doBlocking {
        uiAutomation.grantAppFunctionAccess(targetContext, TARGET_APP_PACKAGE)

        appFunctionManager = checkNotNull(AppFunctionManager.getInstance(targetContext))

        uiAutomation.apply {
            adoptShellPermissionIdentity(
                Manifest.permission.INSTALL_PACKAGES,
                Manifest.permission.EXECUTE_APP_FUNCTIONS,
            )
        }
        InstallHelper.install(targetAppApkFile)
        targetContext.awaitAppFunctionsIndexed(TARGET_APP_PACKAGE)

        for (functionId in functionsUnderTest) {
            setAppFunctionStateRemoteAsync(
                AppFunctionName(TARGET_APP_PACKAGE, functionId),
                AppFunctionManager.APP_FUNCTION_STATE_DEFAULT,
            )
        }
    }

    @After
    fun tearDown() {
        uiAutomation.revokeAppFunctionAccess()
        InstallHelper.uninstall(TARGET_APP_PACKAGE)
        uiAutomation.dropShellPermissionIdentity()
    }

    @Test
    fun searchAppFunctions_returnsAllAppFunction_withDynamicIndexer() = doBlocking {
        assumeTrue(isDynamicIndexerAvailable(targetContext))
        val searchFunctionSpec = AppFunctionSearchSpec(packageNames = setOf(TARGET_APP_PACKAGE))

        val appFunctions: List<AppFunctionMetadata> =
            appFunctionManager.searchAppFunctions(searchFunctionSpec)

        assertThat(appFunctions.size).isEqualTo(getTotalFunctionCountInPackage())
    }

    @Test
    fun searchAppFunctions_returnsCorrectMetadata_withDynamicIndexer() = doBlocking {
        assumeTrue(isDynamicIndexerAvailable(targetContext))
        val searchFunctionSpec = AppFunctionSearchSpec(packageNames = setOf(TARGET_APP_PACKAGE))

        val appFunctions: List<AppFunctionMetadata> =
            appFunctionManager.searchAppFunctions(searchFunctionSpec)

        // Validate schemaless AppFunctionMetadata.
        val addMetadata = appFunctions.single { it.id == ADD_FUNCTION_ID }
        assertThat(addMetadata).isEqualTo(AppFunctionMetadataHelper.FunctionMetadata.ADD)

        // Validate schema AppFunctionMetadata.
        val createNoteMetadata = appFunctions.single { it.id == CREATE_NOTE_FUNCTION_ID }
        assertThat(createNoteMetadata)
            .isEqualTo(AppFunctionMetadataHelper.FunctionMetadata.CREATE_NOTE)
    }

    @Test
    fun searchAppFunctions_returnsAllSchemaAppFunction_withLegacyIndexer() = doBlocking {
        assumeFalse(isDynamicIndexerAvailable(targetContext))
        val searchFunctionSpec = AppFunctionSearchSpec(packageNames = setOf(TARGET_APP_PACKAGE))

        val appFunctions: List<AppFunctionMetadata> =
            appFunctionManager.searchAppFunctions(searchFunctionSpec)

        assertThat(appFunctions.size).isEqualTo(getTotalFunctionCountInPackage())
    }

    @Test
    fun searchAppFunctions_returnsCorrectMetadata_withLegacyIndexer() = doBlocking {
        assumeFalse(isDynamicIndexerAvailable(targetContext))
        val searchFunctionSpec = AppFunctionSearchSpec(packageNames = setOf(TARGET_APP_PACKAGE))

        val appFunctions: List<AppFunctionMetadata> =
            appFunctionManager.searchAppFunctions(searchFunctionSpec)

        // Validate schema AppFunctionMetadata.
        val createNoteMetadata = appFunctions.single { it.id == CREATE_NOTE_FUNCTION_ID }
        assertThat(createNoteMetadata)
            .isEqualTo(AppFunctionMetadataHelper.FunctionMetadata.CREATE_NOTE_LEGACY_INDEXER)
    }

    @SdkSuppress(minSdkVersion = Build.VERSION_CODES.CINNAMON_BUN)
    @Test
    fun searchAppFunctions_byActivityScope_returnsCorrectMetadata() = doBlocking {
        val searchFunctionSpec =
            AppFunctionSearchSpec(
                packageNames = setOf(TARGET_APP_PACKAGE),
                scopes = setOf(SCOPE_ACTIVITY),
            )

        val appFunctions: List<AppFunctionMetadata> =
            appFunctionManager.searchAppFunctions(searchFunctionSpec)

        assertThat(appFunctions.size).isEqualTo(1)

        val metadata = appFunctions.single { it.id == ACTIVITY_SCOPE_DYNAMIC_FUNCTION_ID }
        assertThat(metadata)
            .isEqualTo(AppFunctionMetadataHelper.FunctionMetadata.ACTIVITY_SCOPE_DYNAMIC_FUNCTION)
    }

    @SdkSuppress(minSdkVersion = Build.VERSION_CODES.CINNAMON_BUN)
    @Test
    fun searchAppFunctions_byGlobalScope_returnsCorrectMetadata() = doBlocking {
        val searchFunctionSpec =
            AppFunctionSearchSpec(
                packageNames = setOf(TARGET_APP_PACKAGE),
                scopes = setOf(SCOPE_GLOBAL),
            )

        val appFunctions: List<AppFunctionMetadata> =
            appFunctionManager.searchAppFunctions(searchFunctionSpec)

        // Expect to return all functions excluding one activity-scoped functions.
        val expectedTotalFunctions = getTotalFunctionCountInPackage() - 1

        assertThat(appFunctions.size).isEqualTo(expectedTotalFunctions)

        val metadata = appFunctions.single { it.id == GLOBAL_SCOPE_DYNAMIC_FUNCTION_ID }
        assertThat(metadata)
            .isEqualTo(AppFunctionMetadataHelper.FunctionMetadata.GLOBAL_SCOPE_DYNAMIC_FUNCTION)
    }

    @Test
    fun searchAppFunctions_selfAccess_visibleForForeignApp() = doBlocking {
        assumeTrue(isDynamicIndexerAvailable(targetContext))
        val searchFunctionSpec = AppFunctionSearchSpec(packageNames = setOf(TARGET_APP_PACKAGE))

        val appFunctions = appFunctionManager.searchAppFunctions(searchFunctionSpec)

        val selfMetadata = appFunctions.find { it.id == SELF_ACCESS_FUNCTION_ID }
        assertThat(selfMetadata).isNotNull()
        assertThat(selfMetadata!!.accessLevel).isEqualTo(AppFunctionMetadata.ACCESS_LEVEL_SELF)

        val disabledCompatMetadata = appFunctions.find {
            it.id == SELF_ACCESS_DISABLED_COMPAT_FUNCTION_ID
        }
        assertThat(disabledCompatMetadata).isNotNull()
        assertThat(disabledCompatMetadata!!.accessLevel)
            .isEqualTo(AppFunctionMetadata.ACCESS_LEVEL_SELF)
    }

    @Test
    fun searchAppFunctions_systemAccess_visibleWithoutSystemPermission() = doBlocking {
        // Platform searchAppFunctions does not filter app functions by access level even when
        // access enforcement is enabled; access restrictions are only enforced during execution
        // and in getAppFunctionStates. Therefore, this test is expected to pass regardless of the
        // state of access enforcement.
        assumeTrue(isDynamicIndexerAvailable(targetContext))
        val searchFunctionSpec = AppFunctionSearchSpec(packageNames = setOf(TARGET_APP_PACKAGE))

        val appFunctions = appFunctionManager.searchAppFunctions(searchFunctionSpec)

        val systemMetadata = appFunctions.find { it.id == SYSTEM_ACCESS_FUNCTION_ID }
        assertThat(systemMetadata).isNotNull()
        assertThat(systemMetadata!!.accessLevel).isEqualTo(AppFunctionMetadata.ACCESS_LEVEL_SYSTEM)
    }

    @Test
    fun searchAppFunctions_systemAccess_visibleWithAdoptedShellIdentity() = doBlocking {
        uiAutomation.dropShellPermissionIdentity()
        uiAutomation.adoptShellPermissionIdentity("android.permission.EXECUTE_APP_FUNCTIONS_SYSTEM")
        try {
            assumeTrue(isDynamicIndexerAvailable(targetContext))
            val searchFunctionSpec = AppFunctionSearchSpec(packageNames = setOf(TARGET_APP_PACKAGE))

            val appFunctions = appFunctionManager.searchAppFunctions(searchFunctionSpec)

            val systemMetadata = appFunctions.find { it.id == SYSTEM_ACCESS_FUNCTION_ID }
            assertThat(systemMetadata).isNotNull()
            assertThat(systemMetadata!!.accessLevel)
                .isEqualTo(AppFunctionMetadata.ACCESS_LEVEL_SYSTEM)
        } finally {
            uiAutomation.dropShellPermissionIdentity()
        }
    }

    @Test
    fun getAppFunctionStates_selfAccess_omitted() = doBlocking {
        assumeTrue(isDynamicIndexerAvailable(targetContext))

        val states =
            appFunctionManager.getAppFunctionStates(
                listOf(
                    AppFunctionName(TARGET_APP_PACKAGE, SELF_ACCESS_FUNCTION_ID),
                    AppFunctionName(TARGET_APP_PACKAGE, ENABLED_BY_DEFAULT_FUNCTION_ID),
                )
            )

        assertThat(states.none { it.functionName.functionIdentifier == SELF_ACCESS_FUNCTION_ID })
            .isTrue()
        assertThat(
                states.any { it.functionName.functionIdentifier == ENABLED_BY_DEFAULT_FUNCTION_ID }
            )
            .isTrue()
    }

    @Test
    fun getAppFunctionStates_selfAccess_disabledCompat_enforcedOnPlatform_omitted() = doBlocking {
        assumeTrue(isDynamicIndexerAvailable(targetContext))
        assumeTrue(isPlatformAccessEnforcementEnabled())

        val states =
            appFunctionManager.getAppFunctionStates(
                listOf(
                    AppFunctionName(TARGET_APP_PACKAGE, SELF_ACCESS_DISABLED_COMPAT_FUNCTION_ID),
                    AppFunctionName(TARGET_APP_PACKAGE, ENABLED_BY_DEFAULT_FUNCTION_ID),
                )
            )

        assertThat(
                states.none {
                    it.functionName.functionIdentifier == SELF_ACCESS_DISABLED_COMPAT_FUNCTION_ID
                }
            )
            .isTrue()
        assertThat(
                states.any { it.functionName.functionIdentifier == ENABLED_BY_DEFAULT_FUNCTION_ID }
            )
            .isTrue()
    }

    @Test
    fun getAppFunctionStates_selfAccess_disabledCompat_notEnforcedOnPlatform_included() =
        doBlocking {
            assumeTrue(isDynamicIndexerAvailable(targetContext))
            assumeFalse(isPlatformAccessEnforcementEnabled())

            val states =
                appFunctionManager.getAppFunctionStates(
                    listOf(
                        AppFunctionName(
                            TARGET_APP_PACKAGE,
                            SELF_ACCESS_DISABLED_COMPAT_FUNCTION_ID,
                        ),
                        AppFunctionName(TARGET_APP_PACKAGE, ENABLED_BY_DEFAULT_FUNCTION_ID),
                    )
                )

            assertThat(
                    states.any {
                        it.functionName.functionIdentifier ==
                            SELF_ACCESS_DISABLED_COMPAT_FUNCTION_ID
                    }
                )
                .isTrue()
            assertThat(
                    states.any {
                        it.functionName.functionIdentifier == ENABLED_BY_DEFAULT_FUNCTION_ID
                    }
                )
                .isTrue()
        }

    @Test
    fun getAppFunctionStates_systemAccess_withoutSystemPermission_omitted() = doBlocking {
        assumeTrue(isDynamicIndexerAvailable(targetContext))

        val states =
            appFunctionManager.getAppFunctionStates(
                listOf(
                    AppFunctionName(TARGET_APP_PACKAGE, SYSTEM_ACCESS_FUNCTION_ID),
                    AppFunctionName(TARGET_APP_PACKAGE, ENABLED_BY_DEFAULT_FUNCTION_ID),
                )
            )

        assertThat(states.none { it.functionName.functionIdentifier == SYSTEM_ACCESS_FUNCTION_ID })
            .isTrue()
        assertThat(
                states.any {
                    it.functionName.functionIdentifier == ENABLED_BY_DEFAULT_FUNCTION_ID
                }
            )
            .isTrue()
    }

    @Test
    fun getAppFunctionStates_systemAccess_withAdoptedShellIdentity_included() = doBlocking {
        assumeTrue(isDynamicIndexerAvailable(targetContext))
        uiAutomation.dropShellPermissionIdentity()
        uiAutomation.adoptShellPermissionIdentity("android.permission.EXECUTE_APP_FUNCTIONS_SYSTEM")
        try {
            val states =
                appFunctionManager.getAppFunctionStates(
                    listOf(AppFunctionName(TARGET_APP_PACKAGE, SYSTEM_ACCESS_FUNCTION_ID))
                )

            assertThat(
                    states.any { it.functionName.functionIdentifier == SYSTEM_ACCESS_FUNCTION_ID }
                )
                .isTrue()
        } finally {
            uiAutomation.dropShellPermissionIdentity()
        }
    }

    @Test
    fun searchAppFunctions_serviceFunctionWithBehaviorHints_returnsExpectedBehaviorHints() =
        doBlocking {
            assumeTrue(isDynamicIndexerAvailable(targetContext))
            val searchFunctionSpec = AppFunctionSearchSpec(packageNames = setOf(TARGET_APP_PACKAGE))

            val appFunctions = appFunctionManager.searchAppFunctions(searchFunctionSpec)

            val metadata = appFunctions.find { it.id == BEHAVIOR_HINTS_FUNCTION_ID }
            assertThat(metadata).isNotNull()
            assertThat(metadata!!.behaviorHints)
                .isEqualTo(
                    AppFunctionBehaviorHintsMetadata(
                        isReadOnly = true,
                        isDestructive = true,
                        isIdempotent = false,
                        isOpenWorld = true,
                        isSelfConfirming = false,
                    )
                )
        }

    @SdkSuppress(minSdkVersion = Build.VERSION_CODES.CINNAMON_BUN)
    @Test
    fun searchAppFunctions_signatureFunctionWithBehaviorHints_returnsExpectedBehaviorHints() =
        doBlocking {
            val searchFunctionSpec = AppFunctionSearchSpec(packageNames = setOf(TARGET_APP_PACKAGE))

            val appFunctions = appFunctionManager.searchAppFunctions(searchFunctionSpec)

            val metadata = appFunctions.find { it.id == DYNAMIC_BEHAVIOR_HINTS_FUNCTION_ID }
            assertThat(metadata).isNotNull()
            assertThat(metadata!!.behaviorHints)
                .isEqualTo(
                    AppFunctionBehaviorHintsMetadata(
                        isReadOnly = false,
                        isDestructive = true,
                        isIdempotent = true,
                        isOpenWorld = false,
                        isSelfConfirming = true,
                    )
                )
        }

    private suspend fun getTotalFunctionCountInPackage(): Int {
        return if (isDynamicIndexerAvailable(targetContext)) {
            val baseFunctionCount = 28
            val multiServiceFunctionCount = 6
            val dynamicFunctionsCount = 10
            if (Build.VERSION.SDK_INT >= 37) {
                baseFunctionCount + multiServiceFunctionCount + dynamicFunctionsCount
            } else {
                baseFunctionCount
            }
        } else {
            2
        }
    }

    private fun isPlatformAccessEnforcementEnabled(): Boolean {
        return Build.VERSION.SDK_INT_FULL >= 3700002
    }
}
