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

package androidx.window.testing.area

import android.view.View
import androidx.window.area.WindowArea
import androidx.window.area.WindowAreaCapability
import androidx.window.area.WindowAreaController
import androidx.window.area.WindowAreaControllerDecorator
import androidx.window.area.WindowAreaToken
import org.junit.rules.TestRule
import org.junit.runner.Description
import org.junit.runners.model.Statement

/**
 * Overrides [WindowAreaController.getOrCreate] with a test controller during unit tests.
 *
 * Simulates [WindowArea] availability, device transfer via
 * [WindowAreaController.transferToWindowArea], and presentation sessions via
 * [WindowAreaController.presentContentOnWindowArea]. Resets [WindowAreaController] when the test
 * finishes.
 *
 * ```kotlin
 * @get:Rule
 * val windowAreaRule = WindowAreaControllerRule()
 * ```
 *
 * @param initialWindowAreas initial [WindowArea] instances reported to
 *   [WindowAreaController.addWindowAreasListener]; each must have a unique [WindowArea.token]
 * @throws IllegalArgumentException if [initialWindowAreas] contains duplicate tokens, or if any
 *   [WindowArea] in [initialWindowAreas] sets
 *   [WindowAreaCapability.Operation.OPERATION_PRESENT_ON_AREA] to
 *   [WindowAreaCapability.Status.WINDOW_AREA_STATUS_ACTIVE]
 */
public class WindowAreaControllerRule
@JvmOverloads
public constructor(initialWindowAreas: List<WindowArea> = emptyList()) : TestRule {

    private val controller = TestWindowAreaController(initialWindowAreas)

    /**
     * Current [WindowArea] instances reported by the test [WindowAreaController].
     *
     * Use [setWindowAreas] to update this list and notify listeners registered via
     * [WindowAreaController.addWindowAreasListener].
     */
    public val windowAreas: List<WindowArea>
        get() = controller.windowAreas

    override fun apply(
        @Suppress("InvalidNullabilityOverride") // JUnit missing annotations
        base: Statement,
        @Suppress("InvalidNullabilityOverride") // JUnit missing annotations
        description: Description,
    ): Statement {
        return object : Statement() {
            override fun evaluate() {
                WindowAreaController.overrideDecorator(
                    object : WindowAreaControllerDecorator {
                        override fun decorate(
                            controller: WindowAreaController
                        ): WindowAreaController = this@WindowAreaControllerRule.controller
                    }
                )
                try {
                    base.evaluate()
                } finally {
                    WindowAreaController.reset()
                }
            }
        }
    }

    /**
     * Replaces the [WindowArea] instances reported by the test [WindowAreaController].
     *
     * Ends any active presentation sessions from the previous [WindowArea] list whose [WindowArea]
     * is removed or no longer has [WindowAreaCapability.Status.WINDOW_AREA_STATUS_ACTIVE] for
     * [WindowAreaCapability.Operation.OPERATION_PRESENT_ON_AREA], and notifies listeners registered
     * via [WindowAreaController.addWindowAreasListener]. Each [WindowArea] must have a unique
     * [WindowArea.token].
     *
     * @param windowAreas new [WindowArea] instances to report
     * @throws IllegalArgumentException if [windowAreas] contains duplicate tokens, or if any
     *   [WindowArea] sets [WindowAreaCapability.Operation.OPERATION_PRESENT_ON_AREA] to
     *   [WindowAreaCapability.Status.WINDOW_AREA_STATUS_ACTIVE] without an active presentation
     *   session
     */
    public fun setWindowAreas(windowAreas: List<WindowArea>) {
        controller.setWindowAreas(windowAreas)
    }

    /**
     * Updates [operation] to [status] on the [WindowArea] for [windowAreaToken].
     *
     * Notifies listeners registered via [WindowAreaController.addWindowAreasListener]. Ends any
     * active presentation session on [windowAreaToken] when [operation] is
     * [WindowAreaCapability.Operation.OPERATION_PRESENT_ON_AREA] and [status] is not
     * [WindowAreaCapability.Status.WINDOW_AREA_STATUS_ACTIVE].
     *
     * @param windowAreaToken token identifying the [WindowArea] to update
     * @param operation [WindowAreaCapability.Operation] to update
     * @param status new [WindowAreaCapability.Status] for [operation]
     * @throws IllegalArgumentException if no [WindowArea] with [windowAreaToken] exists, or if
     *   [operation] is [WindowAreaCapability.Operation.OPERATION_PRESENT_ON_AREA] and [status] is
     *   [WindowAreaCapability.Status.WINDOW_AREA_STATUS_ACTIVE] without an active presentation
     *   session
     */
    public fun updateWindowAreaCapabilityStatus(
        windowAreaToken: WindowAreaToken,
        operation: WindowAreaCapability.Operation,
        status: WindowAreaCapability.Status,
    ) {
        controller.updateWindowAreaCapabilityStatus(windowAreaToken, operation, status)
    }

    /**
     * Returns the [View] currently presented on [windowAreaToken], or `null` if none is set.
     *
     * Reflects the latest [View] passed to
     * [androidx.window.area.WindowAreaSessionPresenter.setContentView] while the presentation
     * session on [windowAreaToken] remains active.
     *
     * @param windowAreaToken token identifying the [WindowArea] to query
     * @return the currently presented [View], or `null` if no session is active or no view was set
     */
    public fun getPresentedContentView(windowAreaToken: WindowAreaToken): View? {
        return controller.getPresentedContentView(windowAreaToken)
    }
}
