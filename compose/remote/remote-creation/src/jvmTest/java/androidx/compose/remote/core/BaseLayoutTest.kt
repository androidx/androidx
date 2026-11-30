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

package androidx.compose.remote.core

import androidx.compose.remote.core.layout.LayoutTestPlayer
import androidx.compose.remote.core.layout.TestOperation
import androidx.compose.remote.core.layout.TestParameters
import androidx.compose.remote.core.operations.layout.Component
import androidx.compose.remote.creation.RemoteComposeContext
import androidx.compose.remote.creation.RemoteComposeWriter
import androidx.compose.remote.creation.dsl.RcProfile
import androidx.compose.remote.creation.dsl.RcScope
import androidx.compose.remote.creation.dsl.createRcBuffer
import androidx.compose.remote.creation.profile.Profile
import java.time.Clock
import java.time.Instant
import java.time.ZoneId
import org.junit.Rule
import org.junit.rules.TestName

open class BaseLayoutTest : LayoutTestPlayer() {
    var GENERATE_GOLD_FILES: Boolean = false
    var platform: RcPlatformServices = RcPlatformServices.None

    @Rule @JvmField var name = TestName()

    fun checkLayout(
        w: Int,
        h: Int,
        apiLevel: Int,
        profile: Int,
        description: String,
        ops: ArrayList<TestOperation>,
        testClock: RemoteClock = TestClock(1234),
    ) {
        checkLayout(w, h, apiLevel, profile, description, ops, testClock, false)
    }

    fun checkLayout(
        w: Int,
        h: Int,
        apiLevel: Int,
        profile: Int,
        description: String,
        ops: ArrayList<TestOperation>,
        testClock: RemoteClock = TestClock(1234),
        overridePlayerSize: Boolean = false,
    ) {
        if (ops.size == 0) {
            return
        }
        if (ops[0] !is TestLayout) {
            return
        }
        val function = (ops[0] as TestLayout).layout
        val testParameters = TestParameters(name.getMethodName(), GENERATE_GOLD_FILES, testClock)
        val writer =
            RemoteComposeContext(
                    w,
                    h,
                    description,
                    apiLevel,
                    profile,
                    platform,
                    { root { function.invoke(this) } },
                )
                .writer
        if (overridePlayerSize) {
            play(writer, ops as ArrayList<TestOperation>, testParameters, w, h, true)
        } else {
            play(writer, ops as ArrayList<TestOperation>, testParameters)
        }
    }

    data class TestLayout(var layout: RemoteComposeContext.() -> Unit) : TestOperation() {
        override fun apply(
            context: RemoteContext,
            document: CoreDocument,
            testParameters: TestParameters,
            commands: MutableList<Map<String, Any>>?,
        ): Boolean {
            // Nothing here
            return false
        }
    }

    class ValidateX(val expectedX: Float) : TestOperation() {
        override fun apply(
            context: RemoteContext,
            document: CoreDocument,
            testParameters: TestParameters,
            commands: MutableList<Map<String, Any>>?,
        ): Boolean {
            val root = document.rootLayoutComponent
            if (root!!.getX() != expectedX) {
                throw AssertionError("Expected X: $expectedX, actual X: ${root.getX()}")
            }
            return false
        }
    }

    class ValidateY(val expectedY: Float) : TestOperation() {
        override fun apply(
            context: RemoteContext,
            document: CoreDocument,
            testParameters: TestParameters,
            commands: MutableList<Map<String, Any>>?,
        ): Boolean {
            val root = document.rootLayoutComponent
            if (root!!.getY() != expectedY) {
                throw AssertionError("Expected Y: $expectedY, actual Y: ${root.getY()}")
            }
            return false
        }
    }

    class ValidatePosition(val expectedX: Float, val expectedY: Float) : TestOperation() {
        override fun apply(
            context: RemoteContext,
            document: CoreDocument,
            testParameters: TestParameters,
            commands: MutableList<Map<String, Any>>?,
        ): Boolean {
            val root = document.rootLayoutComponent
            if (root!!.getX() != expectedX || root.getY() != expectedY) {
                throw AssertionError(
                    "Expected ($expectedX, $expectedY), actual (${root.getX()}, ${root.getY()})"
                )
            }
            return false
        }
    }

    class ValidateBounds(
        val id: Int,
        val expectedX: Float,
        val expectedY: Float,
        val expectedW: Float,
        val expectedH: Float,
    ) : TestOperation() {
        override fun apply(
            context: RemoteContext,
            document: CoreDocument,
            testParameters: TestParameters,
            commands: MutableList<Map<String, Any>>?,
        ): Boolean {
            val component =
                document.getComponent(id) ?: throw AssertionError("Component with id $id not found")
            if (
                component.getX() != expectedX ||
                    component.getY() != expectedY ||
                    component.getWidth() != expectedW ||
                    component.getHeight() != expectedH
            ) {
                throw AssertionError(
                    "Component $id: Expected bounds ($expectedX, $expectedY, $expectedW, $expectedH), " +
                        "actual (${component.getX()}, ${component.getY()}, ${component.getWidth()}, ${component.getHeight()})"
                )
            }
            return false
        }
    }

    class ValidateChildCount(val id: Int, val expectedCount: Int) : TestOperation() {
        override fun apply(
            context: RemoteContext,
            document: CoreDocument,
            testParameters: TestParameters,
            commands: MutableList<Map<String, Any>>?,
        ): Boolean {
            val component =
                document.getComponent(id) ?: throw AssertionError("Component with id $id not found")
            val children = ArrayList<Component>()
            component.getComponents(children)
            val visibleCount = children.count { it.isVisible }
            if (visibleCount != expectedCount) {
                throw AssertionError(
                    "Component $id: Expected $expectedCount visible children, " +
                        "actual $visibleCount"
                )
            }
            return false
        }
    }

    class ValidateSize(val id: Int, val expectedW: Float, val expectedH: Float) : TestOperation() {
        override fun apply(
            context: RemoteContext,
            document: CoreDocument,
            testParameters: TestParameters,
            commands: MutableList<Map<String, Any>>?,
        ): Boolean {
            val component =
                document.getComponent(id) ?: throw AssertionError("Component with id $id not found")
            if (component.getWidth() != expectedW || component.getHeight() != expectedH) {
                throw AssertionError(
                    "Component $id: Expected size ($expectedW, $expectedH), " +
                        "actual (${component.getWidth()}, ${component.getHeight()})"
                )
            }
            return false
        }
    }

    fun validateX(expectedX: Float): TestOperation = ValidateX(expectedX)

    fun validateY(expectedY: Float): TestOperation = ValidateY(expectedY)

    fun validatePosition(expectedX: Float, expectedY: Float): TestOperation =
        ValidatePosition(expectedX, expectedY)

    fun validateBounds(id: Int, x: Float, y: Float, w: Float, h: Float): TestOperation =
        ValidateBounds(id, x, y, w, h)

    fun validateSize(id: Int, w: Float, h: Float): TestOperation = ValidateSize(id, w, h)

    class ValidateBackgroundFrame(
        val id: Int,
        val expectedX: Float,
        val expectedY: Float,
        val expectedW: Float,
        val expectedH: Float,
    ) : TestOperation() {
        override fun apply(
            context: RemoteContext,
            document: CoreDocument,
            testParameters: TestParameters,
            commands: MutableList<Map<String, Any>>?,
        ): Boolean {
            val component =
                document.getComponent(id)
                    as? androidx.compose.remote.core.operations.layout.LayoutComponent
                    ?: throw AssertionError("LayoutComponent with id $id not found")
            val mods = component.componentModifiers
            val list = mods.modifiersList
            val bgIndex = list.indexOfFirst {
                it is
                    androidx.compose.remote.core.operations.layout.modifiers.BackgroundModifierOperation
            }
            if (bgIndex < 0) {
                throw AssertionError("Component $id has no BackgroundModifierOperation")
            }
            val frame = FloatArray(4)
            mods.getLayoutFrame(bgIndex, frame)
            if (
                frame[0] != expectedX ||
                    frame[1] != expectedY ||
                    frame[2] != expectedW ||
                    frame[3] != expectedH
            ) {
                throw AssertionError(
                    "Component $id background frame: Expected ($expectedX, $expectedY, $expectedW, $expectedH), " +
                        "actual (${frame[0]}, ${frame[1]}, ${frame[2]}, ${frame[3]})"
                )
            }
            return false
        }
    }

    fun validateBackgroundFrame(
        id: Int,
        x: Float,
        y: Float,
        w: Float,
        h: Float,
    ): TestOperation = ValidateBackgroundFrame(id, x, y, w, h)

    fun validateChildCount(id: Int, expectedCount: Int): TestOperation =
        ValidateChildCount(id, expectedCount)

    class ValidateNoAnimation() : TestOperation() {
        override fun apply(
            context: RemoteContext,
            document: CoreDocument,
            testParameters: TestParameters,
            commands: MutableList<Map<String, Any>>?,
        ): Boolean {
            val root = document.rootLayoutComponent
            if (root!!.mAnimateMeasure != null || root.mComponentAnimation != null) {
                throw AssertionError("Expected no animation, but root animation is active")
            }
            return false
        }
    }

    fun validateNoAnimation(): TestOperation = ValidateNoAnimation()

    internal fun TestClock(time: Int): RemoteClock {
        return SystemClock(Clock.fixed(Instant.ofEpochMilli(time.toLong()), ZoneId.of("UTC")))
    }

    fun checkDslLayout(
        w: Int,
        h: Int,
        ops: ArrayList<TestOperation> = arrayListOf(),
        testClock: RemoteClock = TestClock(1234),
        overridePlayerSize: Boolean = true,
        content: RcScope.() -> Unit,
    ) {
        val testParameters = TestParameters(name.getMethodName(), GENERATE_GOLD_FILES, testClock)
        val profile =
            RcProfile(
                Profile(
                    CoreDocument.DOCUMENT_API_LEVEL,
                    RcProfiles.PROFILE_ANDROIDX,
                    RcPlatformServices.None,
                ) { _, p, _ ->
                    RemoteComposeWriter(p)
                },
                isExperimental = true,
            )
        val tags =
            arrayOf(
                androidx.compose.remote.creation.dsl.RcHeaderTag.docWidth(w),
                androidx.compose.remote.creation.dsl.RcHeaderTag.docHeight(h),
            )
        val byteBuffer = createRcBuffer(profile, *tags, content = content)
        if (overridePlayerSize) {
            play(byteBuffer, byteBuffer.size, ops, testParameters, w, h, true)
        } else {
            play(byteBuffer, byteBuffer.size, ops, testParameters)
        }
    }
}
