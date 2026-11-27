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

package androidx.appfunctions.evaluation.agent

import android.os.Build
import androidx.appfunctions.AppFunctionAppUnknownException
import androidx.appfunctions.AppFunctionData
import androidx.appfunctions.AppFunctionManager
import androidx.appfunctions.AppFunctionName
import androidx.appfunctions.AppFunctionSearchSpec
import androidx.appfunctions.ExecuteAppFunctionRequest
import androidx.appfunctions.ExecuteAppFunctionResponse
import androidx.appfunctions.ExecuteAppFunctionResponse.Success.Companion.PROPERTY_RETURN_VALUE
import androidx.appfunctions.evaluation.BaseEvaluationTestAppFunctionService.Companion.ADD_NUMBERS_ID
import androidx.appfunctions.evaluation.BaseEvaluationTestAppFunctionService.Companion.CREATED_NOTE_ID
import androidx.appfunctions.evaluation.BaseEvaluationTestAppFunctionService.Companion.CREATE_NOTE_ID
import androidx.appfunctions.evaluation.BaseEvaluationTestAppFunctionService.Companion.DELETE_ALL_NOTES_FAILURE
import androidx.appfunctions.evaluation.BaseEvaluationTestAppFunctionService.Companion.DELETE_ALL_NOTES_ID
import androidx.appfunctions.evaluation.ScriptedLlmModel
import androidx.appfunctions.evaluation.TestAppFunctionRequests
import androidx.appfunctions.evaluation.callsReply
import androidx.appfunctions.evaluation.model.LlmErrorType
import androidx.appfunctions.evaluation.model.LlmModel
import androidx.appfunctions.evaluation.model.LlmPart
import androidx.appfunctions.evaluation.model.LlmResponse
import androidx.appfunctions.evaluation.model.LlmTurn
import androidx.appfunctions.evaluation.textReply
import androidx.appfunctions.metadata.AppFunctionMetadata
import androidx.appfunctions.testing.AppFunctionTestRule
import androidx.test.platform.app.InstrumentationRegistry
import com.google.common.truth.Truth.assertThat
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.TestTimeSource
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertThrows
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * Tests [AppFunctionAgent] with the AppFunctions of the app under test, which it executes for real.
 * Only the LLM is scripted.
 */
@RunWith(RobolectricTestRunner::class)
@Config(minSdk = Build.VERSION_CODES.BAKLAVA)
class AppFunctionAgentTest {

    private val context = InstrumentationRegistry.getInstrumentation().targetContext

    @get:Rule val appFunctionTestRule = AppFunctionTestRule(context)

    private val appFunctionManager = appFunctionTestRule.getAppFunctionManager()
    private val requests = TestAppFunctionRequests(appFunctionManager, context.packageName)

    // Builder

    @Test
    fun builder_givenValues_areExposedAsProperties() {
        val model = ScriptedLlmModel()
        val searchSpec = AppFunctionSearchSpec(packageNames = setOf(context.packageName))

        val agent =
            AppFunctionAgent.Builder(model, appFunctionManager)
                .setAppFunctionSearchSpec(searchSpec)
                .setMaxSteps(3)
                .build()

        assertThat(agent.model).isSameInstanceAs(model)
        assertThat(agent.appFunctionManager).isSameInstanceAs(appFunctionManager)
        assertThat(agent.appFunctionSearchSpec).isSameInstanceAs(searchSpec)
        assertThat(agent.maxSteps).isEqualTo(3)
    }

    @Test
    fun builder_modelAndAppFunctionManagerOnly_hasDefaults() {
        val agent = AppFunctionAgent.Builder(ScriptedLlmModel(), appFunctionManager).build()

        assertThat(agent.maxSteps).isEqualTo(10)
        assertThat(agent.appFunctionSearchSpec.packageNames).isNull()
        assertThat(agent.appFunctionSearchSpec.functionNames).isNull()
        assertThat(agent.appFunctionSearchSpec.schemaName).isNull()
    }

    @Test
    fun builder_maxStepsLessThanOne_throws() {
        val exception =
            assertThrows(IllegalArgumentException::class.java) {
                AppFunctionAgent.Builder(ScriptedLlmModel(), appFunctionManager).setMaxSteps(0)
            }

        assertThat(exception).hasMessageThat().isEqualTo("maxSteps must be >= 1, got 0")
    }

    // What interact needs before it asks the model

    @Test
    fun interact_blankPrompt_throwsWithoutStartingASession() {
        val model = ScriptedLlmModel()
        val agent = agent(model)

        val exception =
            assertThrows(IllegalArgumentException::class.java) {
                runBlocking { agent.interact("  ") }
            }

        assertThat(exception).hasMessageThat().isEqualTo("prompt must not be blank")
        assertThat(model.sessions).isEmpty()
    }

    @Test
    fun interact_noEnabledAppFunction_throwsWithoutStartingASession() {
        runBlocking { appFunctions().forEach { disable(it.id) } }
        val model = ScriptedLlmModel()
        val agent = agent(model)

        val exception =
            assertThrows(IllegalStateException::class.java) {
                runBlocking { agent.interact("Do it") }
            }

        assertThat(exception).hasMessageThat().startsWith("No enabled AppFunctions found.")
        assertThat(model.sessions).isEmpty()
    }

    @Test
    fun interact_appFunctionManagerOfARuleThatIsNotApplied_throws() {
        val unappliedRule = AppFunctionTestRule(context)
        val agent =
            AppFunctionAgent.Builder(ScriptedLlmModel(), unappliedRule.getAppFunctionManager())
                .build()

        val exception =
            assertThrows(IllegalStateException::class.java) {
                runBlocking { agent.interact("Do it") }
            }

        assertThat(exception).hasMessageThat().contains("Follow the setup of AppFunctionTestRule")
    }

    // The session that interact starts

    @Test
    fun interact_offersTheAppFunctionsOfTheAppToTheModel(): Unit = runBlocking {
        val model = ScriptedLlmModel(textReply("Hi"))

        agent(model).interact("Do it")

        val offered = model.sessions.single().config.availableAppFunctions
        assertThat(offered.map { it.id })
            .containsAtLeast(ADD_NUMBERS_ID, CREATE_NOTE_ID, DELETE_ALL_NOTES_ID)
        assertThat(offered).containsExactlyElementsIn(appFunctions())
    }

    @Test
    fun interact_disabledAppFunction_isNotOffered(): Unit = runBlocking {
        disable(DELETE_ALL_NOTES_ID)
        val model = ScriptedLlmModel(textReply("Hi"))

        agent(model).interact("Do it")

        val offeredIds = model.sessions.single().config.availableAppFunctions.map { it.id }
        assertThat(offeredIds).containsAtLeast(ADD_NUMBERS_ID, CREATE_NOTE_ID)
        assertThat(offeredIds).doesNotContain(DELETE_ALL_NOTES_ID)
    }

    @Test
    fun interact_searchSpec_offersOnlyTheAppFunctionsItSelects(): Unit = runBlocking {
        val model = ScriptedLlmModel(textReply("Hi"))
        val agent =
            AppFunctionAgent.Builder(model, appFunctionManager)
                .setAppFunctionSearchSpec(searchSpecOf(CREATE_NOTE_ID, ADD_NUMBERS_ID))
                .build()

        agent.interact("Do it")

        assertThat(model.sessions.single().config.availableAppFunctions)
            .containsExactlyElementsIn(appFunctionsOf(CREATE_NOTE_ID, ADD_NUMBERS_ID))
    }

    @Test
    fun interact_searchSpecSelectingADisabledAppFunction_doesNotOfferIt(): Unit = runBlocking {
        disable(DELETE_ALL_NOTES_ID)
        val model = ScriptedLlmModel(textReply("Hi"))
        val agent =
            AppFunctionAgent.Builder(model, appFunctionManager)
                .setAppFunctionSearchSpec(searchSpecOf(ADD_NUMBERS_ID, DELETE_ALL_NOTES_ID))
                .build()

        agent.interact("Do it")

        assertThat(model.sessions.single().config.availableAppFunctions)
            .containsExactlyElementsIn(appFunctionsOf(ADD_NUMBERS_ID))
    }

    @Test
    fun interact_searchSpecSelectingNoEnabledAppFunction_throwsWithoutStartingASession() {
        runBlocking { disable(DELETE_ALL_NOTES_ID) }
        val model = ScriptedLlmModel()
        val agent =
            AppFunctionAgent.Builder(model, appFunctionManager)
                .setAppFunctionSearchSpec(searchSpecOf(DELETE_ALL_NOTES_ID))
                .build()

        val exception =
            assertThrows(IllegalStateException::class.java) {
                runBlocking { agent.interact("Do it") }
            }

        assertThat(exception).hasMessageThat().startsWith("No enabled AppFunctions found.")
        assertThat(model.sessions).isEmpty()
    }

    @Test
    fun interact_searchSpec_executesACallToOneOfTheOfferedAppFunctions(): Unit = runBlocking {
        val model =
            ScriptedLlmModel(
                callsReply(requests.addNumbers(a = 5, b = 7)),
                textReply("5 plus 7 is 12."),
            )
        val agent =
            AppFunctionAgent.Builder(model, appFunctionManager)
                .setAppFunctionSearchSpec(searchSpecOf(ADD_NUMBERS_ID))
                .build()

        val result = agent.interact("Add 5 and 7")

        assertThat(result).isInstanceOf(AgentInteractionResult.Completed::class.java)
        val functionResult = result.turns[2].parts.single() as LlmPart.AppFunctionResponsePart
        assertThat(functionResult.returnValue().getInt(PROPERTY_RETURN_VALUE)).isEqualTo(12)
    }

    @Test
    fun interact_callToAnAppFunctionThatIsNotOffered_returnsFailedWithoutExecutingIt(): Unit =
        runBlocking {
            val model = ScriptedLlmModel(callsReply(requests.createNote(title = "Groceries")))
            val agent =
                AppFunctionAgent.Builder(model, appFunctionManager)
                    .setAppFunctionSearchSpec(searchSpecOf(ADD_NUMBERS_ID))
                    .build()

            val result = agent.interact("Create a note called Groceries")

            assertThat(result).isInstanceOf(AgentInteractionResult.Failed::class.java)
            assertThat((result as AgentInteractionResult.Failed).errorMessage)
                .isEqualTo(
                    "AppFunction '$CREATE_NOTE_ID' of package '${context.packageName}' isn't " +
                        "one of the offered AppFunctions."
                )
            // The reply with the invalid call isn't recorded, and the model isn't asked again.
            assertThat(result.turns)
                .containsExactly(
                    LlmTurn.UserTurn(listOf(LlmPart.TextPart("Create a note called Groceries")))
                )
            assertThat(model.sessions.single().messages).hasSize(1)
        }

    @Test
    fun interact_callToADisabledAppFunction_returnsFailed(): Unit = runBlocking {
        disable(CREATE_NOTE_ID)
        val model = ScriptedLlmModel(callsReply(requests.createNote(title = "Groceries")))

        val result = agent(model).interact("Create a note called Groceries")

        assertThat(result).isInstanceOf(AgentInteractionResult.Failed::class.java)
        assertThat((result as AgentInteractionResult.Failed).errorMessage)
            .isEqualTo(
                "AppFunction '$CREATE_NOTE_ID' of package '${context.packageName}' isn't one of " +
                    "the offered AppFunctions."
            )
    }

    @Test
    fun interact_replyWithAnOfferedAndANotOfferedCall_executesNeither(): Unit = runBlocking {
        val model =
            ScriptedLlmModel(
                callsReply(requests.addNumbers(a = 5, b = 7), requests.createNote(title = "Sum"))
            )
        val agent =
            AppFunctionAgent.Builder(model, appFunctionManager)
                .setAppFunctionSearchSpec(searchSpecOf(ADD_NUMBERS_ID))
                .build()

        val result = agent.interact("Add 5 and 7, and note the sum")

        assertThat(result).isInstanceOf(AgentInteractionResult.Failed::class.java)
        assertThat(result.turns)
            .containsExactly(
                LlmTurn.UserTurn(listOf(LlmPart.TextPart("Add 5 and 7, and note the sum")))
            )
        assertThat(model.sessions.single().messages).hasSize(1)
    }

    @Test
    fun interact_passesNoSystemInstructionToTheSession(): Unit = runBlocking {
        val model = ScriptedLlmModel(textReply("Hi"))

        agent(model).interact("Do it")

        assertThat(model.sessions.single().config.systemInstruction).isNull()
    }

    @Test
    fun interact_calledAgain_startsANewSession(): Unit = runBlocking {
        val model = ScriptedLlmModel(textReply("Hi"), textReply("Hi again"))
        val agent = agent(model)

        agent.interact("First prompt")
        agent.interact("Second prompt")

        assertThat(model.sessions).hasSize(2)
        assertThat(model.sessions[0].messages)
            .containsExactly(listOf(LlmPart.TextPart("First prompt")))
        assertThat(model.sessions[1].messages)
            .containsExactly(listOf(LlmPart.TextPart("Second prompt")))
    }

    // The conversation

    @Test
    fun interact_modelCallsNoAppFunction_returnsThePromptAndTheReply(): Unit = runBlocking {
        val model = ScriptedLlmModel(textReply("Hello!"))

        val result = agent(model).interact("Say hello")

        assertThat(result).isInstanceOf(AgentInteractionResult.Completed::class.java)
        assertThat(result.turns)
            .containsExactly(
                LlmTurn.UserTurn(listOf(LlmPart.TextPart("Say hello"))),
                LlmTurn.ModelTurn(listOf(LlmPart.TextPart("Hello!"))),
            )
            .inOrder()
        assertThat(model.sessions.single().messages)
            .containsExactly(listOf(LlmPart.TextPart("Say hello")))
    }

    @Test
    fun interact_replyWithoutParts_returnsAnEmptyModelTurn(): Unit = runBlocking {
        val model = ScriptedLlmModel(LlmResponse.Success(emptyList()))

        val result = agent(model).interact("Say hello")

        assertThat(result).isInstanceOf(AgentInteractionResult.Completed::class.java)
        assertThat(result.turns.last()).isEqualTo(LlmTurn.ModelTurn(emptyList()))
    }

    @Test
    fun interact_modelCallsAnAppFunction_executesItAndRecordsTheResult(): Unit = runBlocking {
        val call = requests.addNumbers(a = 5, b = 7)
        val model = ScriptedLlmModel(callsReply(call), textReply("5 plus 7 is 12."))

        val result = agent(model).interact("Add 5 and 7")

        assertThat(result).isInstanceOf(AgentInteractionResult.Completed::class.java)
        assertThat(result.turns).hasSize(4)
        assertThat(result.turns[0])
            .isEqualTo(LlmTurn.UserTurn(listOf(LlmPart.TextPart("Add 5 and 7"))))
        assertThat(result.turns[1])
            .isEqualTo(LlmTurn.ModelTurn(listOf(LlmPart.AppFunctionRequestPart(call))))
        assertThat(result.turns[2]).isInstanceOf(LlmTurn.UserTurn::class.java)
        val functionResult = result.turns[2].parts.single() as LlmPart.AppFunctionResponsePart
        assertThat(functionResult.functionName).isEqualTo(nameOf(ADD_NUMBERS_ID))
        assertThat(functionResult.returnValue().getInt(PROPERTY_RETURN_VALUE)).isEqualTo(12)
        assertThat(result.turns[3])
            .isEqualTo(LlmTurn.ModelTurn(listOf(LlmPart.TextPart("5 plus 7 is 12."))))
    }

    @Test
    fun interact_modelCallsAnAppFunction_sendsTheResultAsTheNextMessage(): Unit = runBlocking {
        val model =
            ScriptedLlmModel(
                callsReply(requests.addNumbers(a = 5, b = 7)),
                textReply("5 plus 7 is 12."),
            )

        val result = agent(model).interact("Add 5 and 7")

        val messages = model.sessions.single().messages
        assertThat(messages).hasSize(2)
        assertThat(messages[0]).containsExactly(LlmPart.TextPart("Add 5 and 7"))
        // The message holds the very result that the turn records.
        assertThat(messages[1]).isEqualTo(result.turns[2].parts)
    }

    @Test
    fun interact_appFunctionReturnsAnObject_recordsItAsTheResult(): Unit = runBlocking {
        val model =
            ScriptedLlmModel(
                callsReply(requests.createNote(title = "Groceries")),
                textReply("Created the note."),
            )

        val result = agent(model).interact("Create a note called Groceries")

        val functionResult = result.turns[2].parts.single() as LlmPart.AppFunctionResponsePart
        assertThat(functionResult.functionName).isEqualTo(nameOf(CREATE_NOTE_ID))
        val note =
            checkNotNull(functionResult.returnValue().getAppFunctionData(PROPERTY_RETURN_VALUE))
        assertThat(note.getString("id")).isEqualTo(CREATED_NOTE_ID)
        assertThat(note.getString("title")).isEqualTo("Groceries")
    }

    @Test
    fun interact_severalCallsInOneReply_executesAllAndSendsTheResultsInOrder(): Unit = runBlocking {
        val addCall = requests.addNumbers(a = 1, b = 2)
        val noteCall = requests.createNote(title = "Sum")
        val model =
            ScriptedLlmModel(
                callsReply(addCall, noteCall),
                textReply("Added the numbers and created the note."),
            )

        val result = agent(model).interact("Add 1 and 2, and note the sum")

        assertThat(result.turns).hasSize(4)
        assertThat(result.turns[1].parts)
            .containsExactly(
                LlmPart.AppFunctionRequestPart(addCall),
                LlmPart.AppFunctionRequestPart(noteCall),
            )
            .inOrder()
        val results = result.turns[2].parts.map { it as LlmPart.AppFunctionResponsePart }
        assertThat(results.map { it.functionName })
            .containsExactly(nameOf(ADD_NUMBERS_ID), nameOf(CREATE_NOTE_ID))
            .inOrder()
        assertThat(results[0].returnValue().getInt(PROPERTY_RETURN_VALUE)).isEqualTo(3)
        assertThat(model.sessions.single().messages[1]).isEqualTo(results)
    }

    @Test
    fun interact_textAndCallInOneReply_recordsBothAndExecutesTheCall(): Unit = runBlocking {
        val call = requests.addNumbers(a = 5, b = 7)
        val model =
            ScriptedLlmModel(
                LlmResponse.Success(
                    listOf(
                        LlmPart.TextPart("Let me add them."),
                        LlmPart.AppFunctionRequestPart(call),
                    )
                ),
                textReply("5 plus 7 is 12."),
            )

        val result = agent(model).interact("Add 5 and 7")

        assertThat(result.turns[1].parts)
            .containsExactly(
                LlmPart.TextPart("Let me add them."),
                LlmPart.AppFunctionRequestPart(call),
            )
            .inOrder()
        val functionResult = result.turns[2].parts.single() as LlmPart.AppFunctionResponsePart
        assertThat(functionResult.returnValue().getInt(PROPERTY_RETURN_VALUE)).isEqualTo(12)
    }

    @Test
    fun interact_appFunctionThrows_recordsTheErrorAndSendsItToTheModel(): Unit = runBlocking {
        val model =
            ScriptedLlmModel(
                callsReply(requests.deleteAllNotes()),
                textReply("I could not delete the notes."),
            )

        val result = agent(model).interact("Delete my notes")

        assertThat(result).isInstanceOf(AgentInteractionResult.Completed::class.java)
        val functionResult = result.turns[2].parts.single() as LlmPart.AppFunctionResponsePart
        assertThat(functionResult.functionName).isEqualTo(nameOf(DELETE_ALL_NOTES_ID))
        val error = (functionResult.response as ExecuteAppFunctionResponse.Error).error
        assertThat(error).isInstanceOf(AppFunctionAppUnknownException::class.java)
        assertThat(error.errorMessage).isEqualTo(DELETE_ALL_NOTES_FAILURE)
        assertThat(model.sessions.single().messages[1]).containsExactly(functionResult)
        assertThat(result.turns.last())
            .isEqualTo(LlmTurn.ModelTurn(listOf(LlmPart.TextPart("I could not delete the notes."))))
    }

    @Test
    fun interact_callToAnAppFunctionTheAppDoesNotHave_returnsFailed(): Unit = runBlocking {
        val unknownCall =
            ExecuteAppFunctionRequest(
                targetPackageName = context.packageName,
                functionIdentifier = "com.example.PizzaFunctions#orderPizza",
                functionParameters = AppFunctionData.EMPTY,
            )
        val model = ScriptedLlmModel(callsReply(unknownCall))

        val result = agent(model).interact("Order a pizza")

        assertThat(result).isInstanceOf(AgentInteractionResult.Failed::class.java)
        assertThat((result as AgentInteractionResult.Failed).errorMessage)
            .isEqualTo(
                "AppFunction 'com.example.PizzaFunctions#orderPizza' of package " +
                    "'${context.packageName}' isn't one of the offered AppFunctions."
            )
        assertThat(model.sessions.single().messages).hasSize(1)
    }

    // maxSteps

    @Test
    fun interact_limitOfOne_executesTheCallsAndDoesNotAskTheModelAgain(): Unit = runBlocking {
        val model = ScriptedLlmModel(callsReply(requests.addNumbers(a = 5, b = 7)))

        val result = agent(model, maxSteps = 1).interact("Add 5 and 7")

        assertThat(result).isInstanceOf(AgentInteractionResult.MaxStepsReached::class.java)
        assertThat(model.sessions.single().messages).hasSize(1)
        assertThat(result.turns).hasSize(3)
        val functionResult = result.turns.last().parts.single() as LlmPart.AppFunctionResponsePart
        assertThat(functionResult.returnValue().getInt(PROPERTY_RETURN_VALUE)).isEqualTo(12)
    }

    @Test
    fun interact_limitOfOneAndNoCall_returnsCompleted(): Unit = runBlocking {
        val model = ScriptedLlmModel(textReply("Hello!"))

        val result = agent(model, maxSteps = 1).interact("Say hello")

        assertThat(result).isInstanceOf(AgentInteractionResult.Completed::class.java)
        assertThat(result.turns).hasSize(2)
    }

    @Test
    fun interact_byDefault_asksTheModelAtMostTenTimes(): Unit = runBlocking {
        val replies = List(10) { callsReply(requests.addNumbers(a = it, b = 1)) }
        val model = ScriptedLlmModel(*replies.toTypedArray())

        val result =
            AppFunctionAgent.Builder(model, appFunctionManager).build().interact("Keep adding")

        assertThat(result).isInstanceOf(AgentInteractionResult.MaxStepsReached::class.java)
        assertThat(model.sessions.single().messages).hasSize(10)
        // The prompt, then a model turn and a turn with its function results per message.
        assertThat(result.turns).hasSize(21)
        assertThat(result.turns.last().parts.single())
            .isInstanceOf(LlmPart.AppFunctionResponsePart::class.java)
    }

    @Test
    fun interact_modelStillCallingAtTheLimit_returnsMaxStepsReached(): Unit = runBlocking {
        val replies = List(3) { callsReply(requests.addNumbers(a = it, b = 1)) }
        val model = ScriptedLlmModel(*replies.toTypedArray())

        val result = agent(model, maxSteps = 3).interact("Keep adding")

        assertThat(result).isInstanceOf(AgentInteractionResult.MaxStepsReached::class.java)
        assertThat(model.sessions.single().messages).hasSize(3)
        assertThat(result.turns).hasSize(7)
        assertThat(result.turns.last()).isInstanceOf(LlmTurn.UserTurn::class.java)
        val lastResult = result.turns.last().parts.single() as LlmPart.AppFunctionResponsePart
        // The calls of the last turn are executed: 2 plus 1.
        assertThat(lastResult.returnValue().getInt(PROPERTY_RETURN_VALUE)).isEqualTo(3)
    }

    @Test
    fun interact_modelStopsCallingOnTheLastTurn_returnsCompleted(): Unit = runBlocking {
        val model =
            ScriptedLlmModel(
                callsReply(requests.addNumbers(a = 5, b = 7)),
                textReply("5 plus 7 is 12."),
            )

        val result = agent(model, maxSteps = 2).interact("Add 5 and 7")

        assertThat(result).isInstanceOf(AgentInteractionResult.Completed::class.java)
        assertThat(result.turns).hasSize(4)
    }

    @Test
    fun interact_modelStopsCallingBeforeTheLimit_doesNotAskItAgain(): Unit = runBlocking {
        val model =
            ScriptedLlmModel(
                callsReply(requests.addNumbers(a = 5, b = 7)),
                textReply("5 plus 7 is 12."),
            )

        val result = agent(model, maxSteps = 5).interact("Add 5 and 7")

        assertThat(model.sessions.single().messages).hasSize(2)
        assertThat(result.turns).hasSize(4)
    }

    // Invalid AppFunction request (AgentInteractionResult.Failed)

    @Test
    fun interact_invalidRequestOnTheFirstMessage_returnsFailedThatEndsWithThePrompt(): Unit =
        runBlocking {
            val model = ScriptedLlmModel(invalidRequestError())

            val result = agent(model).interact("Add 5 and 7")

            assertThat(result).isInstanceOf(AgentInteractionResult.Failed::class.java)
            assertThat((result as AgentInteractionResult.Failed).errorMessage)
                .isEqualTo(INVALID_REQUEST_MESSAGE)
            assertThat(result.turns)
                .containsExactly(LlmTurn.UserTurn(listOf(LlmPart.TextPart("Add 5 and 7"))))
            // No reply reported tokens.
            assertThat(result.inputTokens).isEqualTo(0)
            assertThat(result.outputTokens).isEqualTo(0)
        }

    @Test
    fun interact_invalidRequestOnALaterMessage_returnsFailedThatEndsWithTheMessageThatWasSent():
        Unit = runBlocking {
        val call = requests.addNumbers(a = 5, b = 7)
        val model = ScriptedLlmModel(callsReply(call), invalidRequestError())

        val result = agent(model).interact("Add 5 and 7")

        assertThat(result).isInstanceOf(AgentInteractionResult.Failed::class.java)
        assertThat((result as AgentInteractionResult.Failed).errorMessage)
            .isEqualTo(INVALID_REQUEST_MESSAGE)
        assertThat(result.turns).hasSize(3)
        assertThat(result.turns[1])
            .isEqualTo(LlmTurn.ModelTurn(listOf(LlmPart.AppFunctionRequestPart(call))))
        val functionResult = result.turns[2].parts.single() as LlmPart.AppFunctionResponsePart
        assertThat(functionResult.returnValue().getInt(PROPERTY_RETURN_VALUE)).isEqualTo(12)
        assertThat(model.sessions.single().messages.last()).containsExactly(functionResult)
    }

    @Test
    fun interact_invalidRequest_doesNotAskTheModelAgain(): Unit = runBlocking {
        val model = ScriptedLlmModel(invalidRequestError())

        agent(model, maxSteps = 5).interact("Add 5 and 7")

        assertThat(model.sessions.single().messages).hasSize(1)
    }

    @Test
    fun interact_invalidRequestOnTheLastTurn_returnsFailed(): Unit = runBlocking {
        val model =
            ScriptedLlmModel(
                callsReply(requests.addNumbers(a = 5, b = 7)),
                invalidRequestError(),
            )

        val result = agent(model, maxSteps = 2).interact("Add 5 and 7")

        assertThat(result).isInstanceOf(AgentInteractionResult.Failed::class.java)
        assertThat(result.turns).hasSize(3)
    }

    // Other LlmResponse.Error

    @Test
    fun interact_requestFailedError_throwsWithItsMessage() {
        val model = ScriptedLlmModel(LlmResponse.Error("HTTP 503", LlmErrorType.RequestFailed))
        val agent = agent(model)

        val exception =
            assertThrows(IllegalStateException::class.java) {
                runBlocking { agent.interact("Add 5 and 7") }
            }

        assertThat(exception)
            .hasMessageThat()
            .isEqualTo("The model returned an error (RequestFailed): HTTP 503")
    }

    @Test
    fun interact_errorOfUnknownType_throwsWithItsMessage() {
        val model = ScriptedLlmModel(LlmResponse.Error("The model is unavailable."))
        val agent = agent(model)

        val exception =
            assertThrows(IllegalStateException::class.java) {
                runBlocking { agent.interact("Add 5 and 7") }
            }

        assertThat(exception)
            .hasMessageThat()
            .isEqualTo("The model returned an error (Unknown): The model is unavailable.")
    }

    // Token counts

    @Test
    fun interact_sumsTheTokenCountsOfTheReplies(): Unit = runBlocking {
        val model =
            ScriptedLlmModel(
                callsReply(requests.addNumbers(a = 5, b = 7), inputTokens = 40, outputTokens = 12),
                textReply("5 plus 7 is 12.", inputTokens = 60, outputTokens = 8),
            )

        val result = agent(model).interact("Add 5 and 7")

        assertThat(result.inputTokens).isEqualTo(100)
        assertThat(result.outputTokens).isEqualTo(20)
    }

    @Test
    fun interact_replyWithoutInputTokens_leavesOnlyTheInputTokensUnknown(): Unit = runBlocking {
        val model =
            ScriptedLlmModel(
                callsReply(requests.addNumbers(a = 5, b = 7), outputTokens = 12),
                textReply("5 plus 7 is 12.", inputTokens = 60, outputTokens = 8),
            )

        val result = agent(model).interact("Add 5 and 7")

        assertThat(result.inputTokens).isEqualTo(-1)
        assertThat(result.outputTokens).isEqualTo(20)
    }

    @Test
    fun interact_replyWithoutOutputTokens_leavesOnlyTheOutputTokensUnknown(): Unit = runBlocking {
        val model =
            ScriptedLlmModel(
                callsReply(requests.addNumbers(a = 5, b = 7), inputTokens = 40, outputTokens = 12),
                textReply("5 plus 7 is 12.", inputTokens = 60),
            )

        val result = agent(model).interact("Add 5 and 7")

        assertThat(result.inputTokens).isEqualTo(100)
        assertThat(result.outputTokens).isEqualTo(-1)
    }

    @Test
    fun interact_invalidRequestAfterAReply_hasTheTokenCountsOfTheRepliesBeforeIt(): Unit =
        runBlocking {
            val model =
                ScriptedLlmModel(
                    callsReply(
                        requests.addNumbers(a = 5, b = 7),
                        inputTokens = 40,
                        outputTokens = 12,
                    ),
                    invalidRequestError(),
                )

            val result = agent(model).interact("Add 5 and 7")

            assertThat(result).isInstanceOf(AgentInteractionResult.Failed::class.java)
            assertThat(result.inputTokens).isEqualTo(40)
            assertThat(result.outputTokens).isEqualTo(12)
        }

    @Test
    fun interact_invalidRequestAfterAReplyWithoutTokenCounts_hasUnknownTokenCounts(): Unit =
        runBlocking {
            val model =
                ScriptedLlmModel(
                    callsReply(requests.addNumbers(a = 5, b = 7)),
                    invalidRequestError(),
                )

            val result = agent(model).interact("Add 5 and 7")

            assertThat(result).isInstanceOf(AgentInteractionResult.Failed::class.java)
            assertThat(result.inputTokens).isEqualTo(-1)
            assertThat(result.outputTokens).isEqualTo(-1)
        }

    @Test
    fun interact_callToAnAppFunctionThatIsNotOffered_countsTheTokensOfItsReply(): Unit =
        runBlocking {
            val model =
                ScriptedLlmModel(
                    callsReply(
                        requests.createNote(title = "Groceries"),
                        inputTokens = 40,
                        outputTokens = 12,
                    )
                )
            val agent =
                AppFunctionAgent.Builder(model, appFunctionManager)
                    .setAppFunctionSearchSpec(searchSpecOf(ADD_NUMBERS_ID))
                    .build()

            val result = agent.interact("Create a note called Groceries")

            assertThat(result).isInstanceOf(AgentInteractionResult.Failed::class.java)
            assertThat(result.inputTokens).isEqualTo(40)
            assertThat(result.outputTokens).isEqualTo(12)
        }

    @Test
    fun interact_maxStepsReached_hasTheTokenCountsOfTheReplies(): Unit = runBlocking {
        val model =
            ScriptedLlmModel(
                callsReply(requests.addNumbers(a = 5, b = 7), inputTokens = 40, outputTokens = 12)
            )

        val result = agent(model, maxSteps = 1).interact("Add 5 and 7")

        assertThat(result).isInstanceOf(AgentInteractionResult.MaxStepsReached::class.java)
        assertThat(result.inputTokens).isEqualTo(40)
        assertThat(result.outputTokens).isEqualTo(12)
    }

    // Duration

    @Test
    fun interact_durationIsTheTimeFromThePromptToTheLastReply(): Unit = runBlocking {
        val clock = TestTimeSource()
        val model =
            ScriptedLlmModel(
                callsReply(requests.addNumbers(a = 5, b = 7)),
                textReply("5 plus 7 is 12."),
            )
        model.beforeReply = { clock += 250.milliseconds }
        val agent =
            AppFunctionAgent.Builder(model, appFunctionManager)
                .setMaxSteps(10)
                .setTimeSource(clock)
                .build()

        val result = agent.interact("Add 5 and 7")

        // The only time that passes on the clock of this test is the wait for the two replies.
        assertThat(result.durationMillis).isEqualTo(500L)
    }

    @Test
    fun interact_invalidRequest_alsoHasTheDuration(): Unit = runBlocking {
        val clock = TestTimeSource()
        val model = ScriptedLlmModel(invalidRequestError())
        model.beforeReply = { clock += 250.milliseconds }
        val agent =
            AppFunctionAgent.Builder(model, appFunctionManager)
                .setMaxSteps(10)
                .setTimeSource(clock)
                .build()

        val result = agent.interact("Add 5 and 7")

        assertThat(result).isInstanceOf(AgentInteractionResult.Failed::class.java)
        assertThat(result.durationMillis).isEqualTo(250L)
    }

    @Test
    fun interact_maxStepsReached_alsoHasTheDuration(): Unit = runBlocking {
        val clock = TestTimeSource()
        val model = ScriptedLlmModel(callsReply(requests.addNumbers(a = 5, b = 7)))
        model.beforeReply = { clock += 250.milliseconds }
        val agent =
            AppFunctionAgent.Builder(model, appFunctionManager)
                .setMaxSteps(1)
                .setTimeSource(clock)
                .build()

        val result = agent.interact("Add 5 and 7")

        assertThat(result).isInstanceOf(AgentInteractionResult.MaxStepsReached::class.java)
        assertThat(result.durationMillis).isEqualTo(250L)
    }

    @Test
    fun interact_withoutAClockOfTheTest_measuresTheDuration(): Unit = runBlocking {
        val model = ScriptedLlmModel(textReply("Hello!"))

        val result = agent(model).interact("Say hello")

        assertThat(result.durationMillis).isAtLeast(0L)
    }

    /** An agent that asks [model] about the AppFunctions of the app under test. */
    private fun agent(model: LlmModel, maxSteps: Int = 10): AppFunctionAgent =
        AppFunctionAgent.Builder(model, appFunctionManager).setMaxSteps(maxSteps).build()

    /** The AppFunctions of the app under test, enabled or not. */
    private suspend fun appFunctions(): List<AppFunctionMetadata> =
        appFunctionManager.searchAppFunctions(AppFunctionSearchSpec())

    /** The AppFunctions of the app under test that have [functionIds], in the order of the IDs. */
    private suspend fun appFunctionsOf(vararg functionIds: String): List<AppFunctionMetadata> {
        val functionsById = appFunctions().associateBy { it.id }
        return functionIds.map { functionsById.getValue(it) }
    }

    private suspend fun disable(functionId: String) {
        appFunctionManager.setAppFunctionEnabled(
            functionId,
            AppFunctionManager.APP_FUNCTION_STATE_DISABLED,
        )
    }

    /** A reply of the model whose AppFunction request couldn't be converted into a request. */
    private fun invalidRequestError(): LlmResponse.Error =
        LlmResponse.Error(INVALID_REQUEST_MESSAGE, LlmErrorType.InvalidAppFunctionRequest)

    /** An [AppFunctionSearchSpec] that selects the AppFunctions of the app with [functionIds]. */
    private fun searchSpecOf(vararg functionIds: String): AppFunctionSearchSpec =
        AppFunctionSearchSpec(functionNames = functionIds.mapTo(HashSet()) { nameOf(it) })

    /** The name of the AppFunction of the app under test with [functionId]. */
    private fun nameOf(functionId: String): AppFunctionName =
        AppFunctionName(context.packageName, functionId)

    /** The value that the AppFunction returned, wrapped as the platform returns it. */
    private fun LlmPart.AppFunctionResponsePart.returnValue(): AppFunctionData =
        (response as ExecuteAppFunctionResponse.Success).returnValue
}

private const val INVALID_REQUEST_MESSAGE = "Unknown AppFunction 'orderPizza'."
