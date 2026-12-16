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

package androidx.a2ui.engine.processor

import androidx.a2ui.engine.catalog.toInlineCatalog
import androidx.a2ui.engine.platform.A2uiCoreComponentRegistry
import androidx.a2ui.engine.platform.A2uiCoreDataModel
import androidx.a2ui.model.catalog.A2uiCatalogDefinition
import androidx.a2ui.model.catalog.A2uiComponentDefinition
import androidx.a2ui.model.catalog.A2uiComponentDefinitionCollection
import androidx.a2ui.model.catalog.A2uiFunctionCollection
import androidx.a2ui.model.processor.A2uiActionInterceptor
import androidx.a2ui.model.processor.A2uiSurfaceModel
import androidx.a2ui.model.protocol.A2uiComponentPayload
import androidx.a2ui.model.protocol.A2uiCreateSurfaceMessage
import androidx.a2ui.model.protocol.A2uiDataPath
import androidx.a2ui.model.protocol.A2uiDeleteSurfaceMessage
import androidx.a2ui.model.protocol.A2uiEventAction
import androidx.a2ui.model.protocol.A2uiException
import androidx.a2ui.model.protocol.A2uiRendererErrorMessage
import androidx.a2ui.model.protocol.A2uiRendererEventMessage
import androidx.a2ui.model.protocol.A2uiRendererToAgentMessage
import androidx.a2ui.model.protocol.A2uiUpdateComponentsMessage
import androidx.a2ui.model.schema.A2uiObjectSchema
import androidx.a2ui.model.schema.A2uiSchema
import com.google.common.truth.Truth.assertThat
import kotlin.test.assertFailsWith
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import org.junit.Test
import org.junit.runner.RunWith
import org.junit.runners.JUnit4

@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(JUnit4::class)
class A2uiCoreMessageProcessorTest {

    private companion object {
        const val CATALOG_ID = "test-catalog"
        const val CATALOG_ID_2 = "test-catalog-2"
        const val SURFACE_A = "surface-A"
        const val SURFACE_B = "surface-B"
    }

    private val catalogs = listOf(TestCatalog(CATALOG_ID), TestCatalog(CATALOG_ID_2))
    private val actionInterceptors = mutableListOf<A2uiActionInterceptor>()
    private val registriesCreated = mutableListOf<TestComponentRegistry>()

    @Test
    fun rendererCapabilities_resolvesCatalogIdsCorrectly() {
        val processor = createProcessor()
        val capabilities = processor.rendererCapabilities
        assertThat(capabilities.supportedCatalogIds)
            .containsExactly(CATALOG_ID, CATALOG_ID_2)
            .inOrder()
    }

    @Test
    fun rendererCapabilities_withInlineCatalogs_includesSerializedSchemasCorrectly() {
        val inlineTestCatalog = TestCatalog(CATALOG_ID_2, isInline = true)
        val catalogsWithInline =
            listOf(TestCatalog(CATALOG_ID, isInline = false), inlineTestCatalog)
        val processor =
            A2uiCoreMessageProcessor(
                catalogs = catalogsWithInline,
                dataModelFactory = { TestDataModel() },
                componentRegistryFactory = { TestComponentRegistry() },
            )

        val capabilities = processor.rendererCapabilities

        assertThat(capabilities.supportedCatalogIds).containsExactly(CATALOG_ID)
        assertThat(capabilities.inlineCatalogs).containsExactly(inlineTestCatalog.toInlineCatalog())
    }

    @Test
    fun processError_forNonExistentSurface_emitsDirectlyToOutboundEvents() = runTest {
        val processor = createProcessor()
        val collectedOutbound = mutableListOf<A2uiRendererToAgentMessage>()
        val outboundJob = launch { processor.outboundEvents.toList(collectedOutbound) }
        advanceUntilIdle()

        val testError =
            A2uiRendererErrorMessage(
                "VALIDATION_FAILED",
                "non_existent_surface",
                "Malformed JSON",
                mapOf("path" to "/"),
            )
        processor.processError(testError)
        advanceUntilIdle()

        assertThat(collectedOutbound).containsExactly(testError)

        outboundJob.cancel()
    }

    @Test
    fun processError_forExistingSurface_routesSequentiallyThroughSurfaceActor() = runTest {
        val processor = createProcessor()
        val collectedOutbound = mutableListOf<A2uiRendererToAgentMessage>()
        val outboundJob = launch { processor.outboundEvents.toList(collectedOutbound) }
        val collectJob = launch { processor.collectMessages() }

        processor.processMessage(A2uiCreateSurfaceMessage(SURFACE_A, CATALOG_ID))
        advanceUntilIdle()

        val action1 =
            A2uiEventAction(
                surfaceId = SURFACE_A,
                componentId = "btn-1",
                timestamp = 100L,
                eventName = "click",
                context = emptyMap(),
            )
        val testError = A2uiRendererErrorMessage("RUNTIME_ERROR", SURFACE_A, "Surface failure")
        val action2 =
            A2uiEventAction(
                surfaceId = SURFACE_A,
                componentId = "btn-2",
                timestamp = 200L,
                eventName = "click",
                context = emptyMap(),
            )

        processor.processInternalMessage(A2uiEngineActionMessage(SURFACE_A, action1))
        processor.processError(testError)
        processor.processInternalMessage(A2uiEngineActionMessage(SURFACE_A, action2))
        advanceUntilIdle()

        assertThat(collectedOutbound).hasSize(3)
        assertThat((collectedOutbound[0] as A2uiRendererEventMessage).componentId)
            .isEqualTo("btn-1")
        assertThat(collectedOutbound[1]).isEqualTo(testError)
        assertThat((collectedOutbound[2] as A2uiRendererEventMessage).componentId)
            .isEqualTo("btn-2")

        outboundJob.cancel()
        collectJob.cancel()
    }

    @Test
    fun outboundEvent_whenSendDataModelIsDisabled_hasNullRendererDataModel() = runTest {
        val processor = createProcessor()
        val collectedOutbound = mutableListOf<A2uiRendererToAgentMessage>()
        val outboundJob = launch { processor.outboundEvents.toList(collectedOutbound) }
        val collectJob = launch { processor.collectMessages() }

        processor.processMessage(
            A2uiCreateSurfaceMessage(SURFACE_A, CATALOG_ID, shouldSendDataModel = false)
        )
        advanceUntilIdle()

        processor.processInternalMessage(
            A2uiEngineActionMessage(
                surfaceId = SURFACE_A,
                action =
                    A2uiEventAction(
                        surfaceId = SURFACE_A,
                        componentId = "btn-A",
                        timestamp = 123L,
                        eventName = "click",
                        context = emptyMap(),
                    ),
            )
        )
        advanceUntilIdle()

        assertThat(collectedOutbound).hasSize(1)
        val eventMessage = collectedOutbound[0] as A2uiRendererEventMessage
        assertThat(eventMessage.rendererDataModel).isNull()

        outboundJob.cancel()
        collectJob.cancel()
    }

    @Test
    fun outboundEvent_whenSendDataModelIsEnabled_attachesAggregatedRendererDataModel() = runTest {
        val processor = createProcessor()
        val collectedOutbound = mutableListOf<A2uiRendererToAgentMessage>()
        val outboundJob = launch { processor.outboundEvents.toList(collectedOutbound) }
        val collectJob = launch { processor.collectMessages() }

        processor.processMessage(
            A2uiCreateSurfaceMessage(SURFACE_A, CATALOG_ID, shouldSendDataModel = true)
        )
        processor.processMessage(
            A2uiCreateSurfaceMessage(SURFACE_B, CATALOG_ID, shouldSendDataModel = false)
        )
        advanceUntilIdle()

        processor.processInternalMessage(
            A2uiEngineActionMessage(
                surfaceId = SURFACE_A,
                action =
                    A2uiEventAction(
                        surfaceId = SURFACE_A,
                        componentId = "btn-A",
                        timestamp = 123L,
                        eventName = "click",
                        context = emptyMap(),
                    ),
            )
        )
        advanceUntilIdle()

        assertThat(collectedOutbound).hasSize(1)
        val eventMessage = collectedOutbound[0] as A2uiRendererEventMessage
        val dataModel = eventMessage.rendererDataModel
        assertThat(dataModel).isNotNull()
        assertThat(dataModel!!.surfaces).containsKey(SURFACE_A)
        assertThat(dataModel.surfaces).doesNotContainKey(SURFACE_B)

        outboundJob.cancel()
        collectJob.cancel()
    }

    @Test
    fun processMessage_whenSurfaceIsNew_createsNewActor() = runTest {
        val processor = createProcessor()
        val collectJob = launch { processor.collectMessages() }

        processor.processMessage(A2uiCreateSurfaceMessage(SURFACE_A, CATALOG_ID))
        advanceUntilIdle()

        assertThat(registriesCreated).hasSize(1)

        collectJob.cancel()
    }

    @Test
    fun processMessage_whenSurfaceIsActive_routesToExistingActor() = runTest {
        val processor = createProcessor()
        val collectJob = launch { processor.collectMessages() }
        processor.processMessage(A2uiCreateSurfaceMessage(SURFACE_A, CATALOG_ID))
        advanceUntilIdle()
        val payload = A2uiComponentPayload("btn1", "button", emptyMap())

        processor.processMessage(A2uiUpdateComponentsMessage(SURFACE_A, listOf(payload)))
        advanceUntilIdle()

        val registry = registriesCreated.first()
        assertThat(registriesCreated).hasSize(1)
        assertThat(registry.updates).containsExactly(payload)

        collectJob.cancel()
    }

    @Test
    fun processMessage_whenSurfaceIdsDiffer_routesToDifferentActors() = runTest {
        val processor = createProcessor()
        val collectJob = launch { processor.collectMessages() }

        processor.processMessage(A2uiCreateSurfaceMessage(SURFACE_A, CATALOG_ID))
        processor.processMessage(A2uiCreateSurfaceMessage(SURFACE_B, CATALOG_ID_2))
        advanceUntilIdle()

        assertThat(registriesCreated).hasSize(2)

        collectJob.cancel()
    }

    @Test
    fun activeSurfaces_initially_emitsEmptyList() = runTest {
        val processor = createProcessor()
        val collectJob = launch { processor.collectMessages() }
        val activeSurfacesList = mutableListOf<List<A2uiSurfaceModel>>()
        val surfacesJob = launch { processor.activeSurfaces.toList(activeSurfacesList) }

        advanceUntilIdle()

        assertThat(activeSurfacesList.last()).isEmpty()

        collectJob.cancel()
        surfacesJob.cancel()
    }

    @Test
    fun activeSurfaces_whenSurfaceCreated_emitsNewSurface() = runTest {
        val processor = createProcessor()
        val collectJob = launch { processor.collectMessages() }
        val activeSurfacesList = mutableListOf<List<A2uiSurfaceModel>>()
        val surfacesJob = launch { processor.activeSurfaces.toList(activeSurfacesList) }

        processor.processMessage(A2uiCreateSurfaceMessage(SURFACE_A, CATALOG_ID))
        advanceUntilIdle()

        assertThat(activeSurfacesList.last().map { it.id }).containsExactly(SURFACE_A)

        collectJob.cancel()
        surfacesJob.cancel()
    }

    @Test
    fun activeSurfaces_whenSurfaceDeleted_removesSurface() = runTest {
        val processor = createProcessor()
        val collectJob = launch { processor.collectMessages() }
        val activeSurfacesList = mutableListOf<List<A2uiSurfaceModel>>()
        val surfacesJob = launch { processor.activeSurfaces.toList(activeSurfacesList) }
        processor.processMessage(A2uiCreateSurfaceMessage(SURFACE_A, CATALOG_ID))
        processor.processMessage(A2uiCreateSurfaceMessage(SURFACE_B, CATALOG_ID_2))
        advanceUntilIdle()

        processor.processMessage(A2uiDeleteSurfaceMessage(SURFACE_A))
        advanceUntilIdle()

        assertThat(activeSurfacesList.last().map { it.id }).containsExactly(SURFACE_B)

        collectJob.cancel()
        surfacesJob.cancel()
    }

    @Test
    fun processMessage_withActionInterceptors_injectedCorrectly() = runTest {
        var intercepted = false
        actionInterceptors.add(
            A2uiActionInterceptor { _ ->
                intercepted = true
                null
            }
        )
        val processor = createProcessor()
        val collectJob = launch { processor.collectMessages() }
        val collectedOutbound = mutableListOf<A2uiRendererToAgentMessage>()
        val outboundJob = launch { processor.outboundEvents.toList(collectedOutbound) }
        processor.processMessage(A2uiCreateSurfaceMessage(SURFACE_A, CATALOG_ID))

        processor.processInternalMessage(
            A2uiEngineActionMessage(
                surfaceId = SURFACE_A,
                action =
                    A2uiEventAction(
                        surfaceId = SURFACE_A,
                        componentId = "btn-A",
                        timestamp = 123L,
                        eventName = "click",
                        context = emptyMap(),
                    ),
            )
        )
        advanceUntilIdle()

        assertThat(intercepted).isTrue()
        assertThat(collectedOutbound).isEmpty()

        outboundJob.cancel()
        collectJob.cancel()
    }

    @Test
    fun processMessage_whenSurfaceIsDeletedAndRecreated_revivesActor() = runTest {
        val processor = createProcessor()
        val collectJob = launch { processor.collectMessages() }
        processor.processMessage(A2uiCreateSurfaceMessage(SURFACE_A, CATALOG_ID))
        advanceUntilIdle()

        processor.processMessage(A2uiDeleteSurfaceMessage(SURFACE_A))
        advanceUntilIdle()
        processor.processMessage(A2uiCreateSurfaceMessage(SURFACE_A, CATALOG_ID))
        advanceUntilIdle()

        assertThat(registriesCreated).hasSize(2)

        collectJob.cancel()
    }

    @Test
    fun collectMessages_whenCancellation_tearsDownAllChildActors() = runTest {
        val processor = createProcessor()
        val collectJob = launch { processor.collectMessages() }
        processor.processMessage(A2uiCreateSurfaceMessage(SURFACE_A, CATALOG_ID))
        advanceUntilIdle()

        collectJob.cancel()
        advanceUntilIdle()
        processor.processMessage(A2uiCreateSurfaceMessage(SURFACE_B, CATALOG_ID_2))
        advanceUntilIdle()

        assertThat(registriesCreated).hasSize(1)
    }

    @Test
    fun collectMessages_whenUnhandledJvmExceptions_crashTheProcessorScope() = runTest {
        val badDataModelFactory = { throw RuntimeException("Simulated JVM crash in DataModel!") }

        val crashingProcessor =
            A2uiCoreMessageProcessor(
                catalogs = catalogs,
                dataModelFactory = badDataModelFactory,
                componentRegistryFactory = { TestComponentRegistry() },
            )

        val collectJob = launch {
            assertFailsWith<RuntimeException> { crashingProcessor.collectMessages() }
        }

        crashingProcessor.processMessage(A2uiCreateSurfaceMessage(SURFACE_A, CATALOG_ID))
        advanceUntilIdle()

        collectJob.cancel()
    }

    @Test
    fun outboundEvents_fromAllActors_routesToGlobalFlow() = runTest {
        val processor = createProcessor()
        val collectJob = launch { processor.collectMessages() }
        val collectedOutbound = mutableListOf<A2uiRendererToAgentMessage>()
        val outboundJob = launch { processor.outboundEvents.toList(collectedOutbound) }
        processor.processMessage(A2uiCreateSurfaceMessage(SURFACE_A, CATALOG_ID))
        processor.processMessage(A2uiCreateSurfaceMessage(SURFACE_B, CATALOG_ID_2))
        advanceUntilIdle()
        val testError = A2uiRendererErrorMessage("TEST", SURFACE_B, "msg")

        processor.processInternalMessage(
            A2uiEngineActionMessage(
                surfaceId = SURFACE_A,
                action =
                    A2uiEventAction(
                        surfaceId = SURFACE_A,
                        componentId = "btn-A",
                        timestamp = 123L,
                        eventName = "click",
                        context = emptyMap(),
                    ),
            )
        )
        processor.processInternalMessage(A2uiEngineErrorMessage(SURFACE_B, testError))
        advanceUntilIdle()

        assertThat(collectedOutbound).hasSize(2)
        val eventA = collectedOutbound[0] as A2uiRendererEventMessage
        assertThat(eventA.surfaceId).isEqualTo(SURFACE_A)
        assertThat(eventA.componentId).isEqualTo("btn-A")
        val eventB = collectedOutbound[1] as A2uiRendererErrorMessage
        assertThat(eventB.surfaceId).isEqualTo(SURFACE_B)

        outboundJob.cancel()
        collectJob.cancel()
    }

    private fun createProcessor(): A2uiCoreMessageProcessor {
        return A2uiCoreMessageProcessor(
            catalogs = catalogs,
            dataModelFactory = { TestDataModel() },
            componentRegistryFactory = {
                TestComponentRegistry().also { registriesCreated.add(it) }
            },
            actionInterceptors = actionInterceptors,
        )
    }

    private class TestCatalog(override val id: String, override val isInline: Boolean = false) :
        A2uiCatalogDefinition {
        override val componentDefinitions =
            A2uiComponentDefinitionCollection(
                listOf(
                    object : A2uiComponentDefinition {
                        override val name = "button"
                        override val description = "A test button"
                        override val propertySchema = A2uiObjectSchema()
                    }
                )
            )
        override val functions = A2uiFunctionCollection()
        override val themeSchema: A2uiSchema? = null

        override fun equals(other: Any?): Boolean {
            if (this === other) return true
            if (other !is TestCatalog) return false
            return id == other.id && isInline == other.isInline
        }

        override fun hashCode(): Int = id.hashCode()
    }

    private class TestDataModel : A2uiCoreDataModel {
        override fun update(path: A2uiDataPath, value: Any?) {}

        override fun get(path: A2uiDataPath): Any? = null

        override fun close() {}
    }

    private class TestComponentRegistry : A2uiCoreComponentRegistry {
        val updates = mutableListOf<A2uiComponentPayload>()

        override fun update(components: List<A2uiComponentPayload>) {
            updates.addAll(components)
        }

        override fun reportError(id: String, exception: A2uiException) {}

        override fun close() {}
    }
}
