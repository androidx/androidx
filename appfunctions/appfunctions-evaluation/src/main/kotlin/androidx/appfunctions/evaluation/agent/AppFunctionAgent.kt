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

import androidx.annotation.IntRange
import androidx.appfunctions.AppFunctionManager
import androidx.appfunctions.AppFunctionName
import androidx.appfunctions.AppFunctionSearchSpec
import androidx.appfunctions.ExecuteAppFunctionRequest
import androidx.appfunctions.ExecuteAppFunctionResponse
import androidx.appfunctions.evaluation.model.LlmErrorType
import androidx.appfunctions.evaluation.model.LlmGenerationConfig
import androidx.appfunctions.evaluation.model.LlmModel
import androidx.appfunctions.evaluation.model.LlmPart
import androidx.appfunctions.evaluation.model.LlmResponse
import androidx.appfunctions.evaluation.model.LlmSession
import androidx.appfunctions.evaluation.model.LlmTurn
import androidx.appfunctions.metadata.AppFunctionMetadata
import kotlin.time.TimeSource

/**
 * A test harness that simulates how an AI agent interacts with an app's AppFunctions.
 *
 * `AppFunctionAgent` connects an [LlmModel] to an [AppFunctionManager] so tests can run prompts via
 * [interact] and inspect or evaluate the resulting AppFunction calls, e.g. with evaluation metrics.
 *
 * This harness is a simplified proxy for real-world agents: it discovers all enabled AppFunctions
 * matching [appFunctionSearchSpec], provides their full declarations up front to [model] in a flat
 * list, and only executes calls to functions in that set. Production agents may use different
 * prompting, tool-discovery strategies (such as progressive disclosure), or error handling, so
 * behavior observed here is not guaranteed to match every real agent.
 *
 * ### Setup
 *
 * 1. Follow [androidx.appfunctions.testing.AppFunctionTestRule] to get an [AppFunctionManager] in a
 *    Robolectric test.
 * 2. Create an [LlmModel], e.g. `GeminiLlmModel` from `appfunctions-evaluation-gemini`, or an
 *    implementation for another provider.
 * 3. Build the agent with [Builder], and call [interact] to retrieve an [AgentInteractionResult].
 * 4. Evaluate the [AgentInteractionResult], e.g. with `AppFunctionUseMetric`.
 *
 * ### Example
 *
 * ```kotlin
 * @RunWith(RobolectricTestRunner::class)
 * @Config(minSdk = Build.VERSION_CODES.BAKLAVA)
 * class NotesEvaluationTest {
 *     private val context = InstrumentationRegistry.getInstrumentation().targetContext
 *
 *     @get:Rule val appFunctionTestRule = AppFunctionTestRule(context)
 *
 *     @Test
 *     fun createNote() = runBlocking {
 *         val model = GeminiLlmModel.Builder(modelName, url, apiKey).build()
 *         val agent = AppFunctionAgent.Builder(model, appFunctionTestRule.getAppFunctionManager())
 *             .build()
 *
 *         val result = agent.interact("Create a note titled Groceries")
 *
 *         // Check result, e.g. with AppFunctionUseMetric.
 *     }
 * }
 * ```
 *
 * @property model [LlmModel] that receives the prompt and the results of its AppFunction calls
 * @property appFunctionManager [AppFunctionManager] that discovers and executes the AppFunctions of
 *   the app under test
 * @property appFunctionSearchSpec [AppFunctionSearchSpec] that selects the AppFunctions offered to
 *   [model]
 * @property maxSteps maximum number of steps per [interact] call, where a step is one request to
 *   [model] and the execution of the AppFunction calls in its reply. If the reply in the last step
 *   still requests calls, they're executed, but their results aren't sent to [model]
 */
public class AppFunctionAgent
private constructor(
    public val model: LlmModel,
    public val appFunctionManager: AppFunctionManager,
    public val appFunctionSearchSpec: AppFunctionSearchSpec,
    @get:IntRange(from = 1) public val maxSteps: Int,
    /** Clock of [AgentInteractionResult.durationMillis]. */
    private val timeSource: TimeSource,
) {

    /**
     * Builds an [AppFunctionAgent].
     *
     * @param model [LlmModel] that receives the prompt and the results of its AppFunction calls
     * @param appFunctionManager [AppFunctionManager] that discovers and executes the AppFunctions
     *   of the app under test
     */
    public class Builder(
        private val model: LlmModel,
        private val appFunctionManager: AppFunctionManager,
    ) {
        private var appFunctionSearchSpec: AppFunctionSearchSpec = AppFunctionSearchSpec()
        private var maxSteps: Int = DEFAULT_MAX_STEPS
        private var timeSource: TimeSource = TimeSource.Monotonic

        /**
         * Sets [AppFunctionAgent.appFunctionSearchSpec].
         *
         * @param appFunctionSearchSpec [AppFunctionSearchSpec] that selects the AppFunctions
         *   offered to the model; of these, only the enabled ones are offered. The default,
         *   `AppFunctionSearchSpec()`, selects every AppFunction that's visible to the app
         * @return this builder
         */
        public fun setAppFunctionSearchSpec(appFunctionSearchSpec: AppFunctionSearchSpec): Builder =
            apply {
                this.appFunctionSearchSpec = appFunctionSearchSpec
            }

        /**
         * Sets [AppFunctionAgent.maxSteps].
         *
         * @param maxSteps maximum number of steps per [AppFunctionAgent.interact] call, where a
         *   step is one request to the model and the execution of the AppFunction calls in its
         *   reply; 10 by default.
         * @return this builder
         * @throws IllegalArgumentException if [maxSteps] is less than 1
         */
        public fun setMaxSteps(@IntRange(from = 1) maxSteps: Int): Builder = apply {
            require(maxSteps >= 1) { "maxSteps must be >= 1, got $maxSteps" }
            this.maxSteps = maxSteps
        }

        /** Sets the clock of [AgentInteractionResult.durationMillis], so tests can fix it. */
        internal fun setTimeSource(timeSource: TimeSource): Builder = apply {
            this.timeSource = timeSource
        }

        /** Builds the [AppFunctionAgent]. */
        public fun build(): AppFunctionAgent =
            AppFunctionAgent(
                model = model,
                appFunctionManager = appFunctionManager,
                appFunctionSearchSpec = appFunctionSearchSpec,
                maxSteps = maxSteps,
                timeSource = timeSource,
            )
    }

    /**
     * Runs an interaction for [prompt] in a new [LlmSession], without sharing history across calls.
     *
     * Any AppFunction calls requested by [model] are executed through [appFunctionManager], and
     * each [ExecuteAppFunctionResponse] (including [ExecuteAppFunctionResponse.Error]) is sent back
     * until [model] replies without requesting further calls or [maxSteps] is reached.
     *
     * Model-caused failures (such as an invalid AppFunction call) are returned as an
     * [AgentInteractionResult.Failed], whereas setup or backend failures throw so they fail the
     * test directly.
     *
     * @param prompt user prompt sent to the model
     * @return an [AgentInteractionResult] containing the recorded conversation and outcome
     * @throws IllegalArgumentException if [prompt] is blank
     * @throws IllegalStateException if [appFunctionSearchSpec] selects no enabled AppFunction, or
     *   if [model] fails to reply, e.g. because of a network error
     */
    public suspend fun interact(prompt: String): AgentInteractionResult {
        require(prompt.isNotBlank()) { "prompt must not be blank" }
        val offeredFunctions = findEnabledAppFunctions()
        val offeredNames = offeredFunctions.mapTo(HashSet()) { it.name }
        val session: LlmSession =
            model.startSession(LlmGenerationConfig(availableAppFunctions = offeredFunctions))
        val startMark = timeSource.markNow()

        var message: List<LlmPart> = listOf(LlmPart.TextPart(prompt))
        val turns = mutableListOf<LlmTurn>(LlmTurn.UserTurn(message))
        // Token counts of the replies so far. A sum is -1 once any reply doesn't report its count.
        // After an LlmResponse.Error, the sums cover the replies before it, e.g. 0 if the first
        // reply fails. A reply that calls an AppFunction that wasn't offered is counted, though
        // it isn't added to turns.
        var inputTokens = 0
        var outputTokens = 0
        // Why the interaction ended as Failed, if it did.
        var failureMessage: String? = null
        // Whether a reply of the model made no call, which ends the interaction.
        var hasFinalReply = false
        // Runs up to maxSteps steps, executing the calls of each reply and sending their results in
        // the next message, until a reply makes no call.
        for (step in 1..maxSteps) {
            val reply =
                when (val response = session.sendMessage(message)) {
                    is LlmResponse.Success -> response
                    is LlmResponse.Error -> {
                        // Only an invalid AppFunction request is the model's doing and can be
                        // evaluated; any other error means the interaction couldn't run.
                        check(response.errorType == LlmErrorType.InvalidAppFunctionRequest) {
                            "The model returned an error (${response.errorType}): " +
                                response.errorMessage
                        }
                        failureMessage = response.errorMessage
                        break
                    }
                    else -> throw IllegalStateException("Unsupported LlmResponse: $response")
                }
            inputTokens = addTokens(inputTokens, reply.inputTokens)
            outputTokens = addTokens(outputTokens, reply.outputTokens)
            val calls = reply.parts.filterIsInstance<LlmPart.AppFunctionRequestPart>()
            // A call to an AppFunction that wasn't offered is an invalid request, like an
            // InvalidAppFunctionRequest, so none of the reply's calls are executed.
            val notOffered = calls.firstOrNull { it.request.functionName() !in offeredNames }
            if (notOffered != null) {
                failureMessage =
                    "AppFunction '${notOffered.request.functionIdentifier}' of package " +
                        "'${notOffered.request.targetPackageName}' isn't one of the offered " +
                        "AppFunctions."
                break
            }
            turns.add(LlmTurn.ModelTurn(reply.parts))
            if (calls.isEmpty()) {
                hasFinalReply = true
                break
            }

            // In the last step, the calls are still executed, and the model isn't asked to reply to
            // their results.
            message = calls.map { call -> execute(call.request) }
            turns.add(LlmTurn.UserTurn(message))
        }

        val durationMillis = startMark.elapsedNow().inWholeMilliseconds
        return when {
            failureMessage != null ->
                AgentInteractionResult.Failed(
                    errorMessage = failureMessage,
                    turns = turns.toList(),
                    durationMillis = durationMillis,
                    inputTokens = inputTokens,
                    outputTokens = outputTokens,
                )
            hasFinalReply ->
                AgentInteractionResult.Completed(
                    turns.toList(),
                    durationMillis,
                    inputTokens,
                    outputTokens,
                )
            // The loop ended at maxSteps, after executing the calls of the last reply.
            else ->
                AgentInteractionResult.MaxStepsReached(
                    turns.toList(),
                    durationMillis,
                    inputTokens,
                    outputTokens,
                )
        }
    }

    /**
     * Returns the enabled AppFunctions that [appFunctionSearchSpec] selects.
     *
     * @throws IllegalStateException if there is none
     */
    private suspend fun findEnabledAppFunctions(): List<AppFunctionMetadata> {
        val allFunctions = appFunctionManager.searchAppFunctions(appFunctionSearchSpec)
        val enabledNames =
            appFunctionManager
                .getAppFunctionStates(allFunctions.map { it.name })
                .filter { it.isEnabled }
                .mapTo(HashSet()) { it.functionName }
        val functions = allFunctions.filter { it.name in enabledNames }
        check(functions.isNotEmpty()) {
            "No enabled AppFunctions found. Follow the setup of AppFunctionTestRule, pass its " +
                "AppFunctionManager to AppFunctionAgent, and check that the AppFunctionSearchSpec " +
                "selects enabled AppFunctions."
        }
        return functions
    }

    /** Executes [request] and returns the part that holds its result. */
    private suspend fun execute(
        request: ExecuteAppFunctionRequest
    ): LlmPart.AppFunctionResponsePart =
        LlmPart.AppFunctionResponsePart(
            functionName = request.functionName(),
            response = appFunctionManager.executeAppFunction(request),
        )

    private companion object {
        /** Default of [maxSteps], which stops a model that keeps requesting AppFunction calls. */
        private const val DEFAULT_MAX_STEPS = 10

        /** Token count of an [LlmResponse.Success] that doesn't report it. */
        private const val UNKNOWN_TOKEN_COUNT = -1

        /**
         * Returns [total] plus the [count] of one more reply, or [UNKNOWN_TOKEN_COUNT] once a reply
         * doesn't report its count.
         */
        private fun addTokens(total: Int, count: Int): Int =
            if (total == UNKNOWN_TOKEN_COUNT || count == UNKNOWN_TOKEN_COUNT) {
                UNKNOWN_TOKEN_COUNT
            } else {
                total + count
            }
    }
}

/** Returns the [AppFunctionName] of the AppFunction that this request calls. */
private fun ExecuteAppFunctionRequest.functionName(): AppFunctionName =
    AppFunctionName(targetPackageName, functionIdentifier)
