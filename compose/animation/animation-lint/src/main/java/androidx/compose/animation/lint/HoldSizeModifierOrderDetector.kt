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

@file:Suppress("UnstableApiUsage")

package androidx.compose.animation.lint

import androidx.compose.lint.Name
import androidx.compose.lint.Names
import androidx.compose.lint.Package
import androidx.compose.lint.inheritsFrom
import androidx.compose.lint.isInPackageName
import com.android.tools.lint.detector.api.Category
import com.android.tools.lint.detector.api.Detector
import com.android.tools.lint.detector.api.Implementation
import com.android.tools.lint.detector.api.Issue
import com.android.tools.lint.detector.api.JavaContext
import com.android.tools.lint.detector.api.LintFix
import com.android.tools.lint.detector.api.Location
import com.android.tools.lint.detector.api.Scope
import com.android.tools.lint.detector.api.Severity
import com.android.tools.lint.detector.api.SourceCodeScanner
import com.intellij.psi.PsiMethod
import java.util.EnumSet
import org.jetbrains.kotlin.psi.KtDotQualifiedExpression
import org.jetbrains.uast.UBinaryExpression
import org.jetbrains.uast.UCallExpression
import org.jetbrains.uast.UExpression
import org.jetbrains.uast.UQualifiedReferenceExpression
import org.jetbrains.uast.skipParenthesizedExprDown
import org.jetbrains.uast.skipParenthesizedExprUp

/**
 * [Detector] that warns when `Modifier.holdSize` is applied before a layout-animating modifier such
 * as `sharedElement`, `sharedBounds`, `sharedElementWithCallerManagedVisibility`, `animateBounds`,
 * or `animateContentSize` in the same modifier chain.
 *
 * Placing `holdSize` before these modifiers wraps their layout or approach pass and clamps animated
 * bounds or sizes to the held size.
 */
class HoldSizeModifierOrderDetector : Detector(), SourceCodeScanner {
    override fun getApplicableMethodNames(): List<String> = listOf(HoldSize.shortName)

    override fun visitMethodCall(context: JavaContext, node: UCallExpression, method: PsiMethod) {
        if (!method.isInPackageName(FoundationLayoutPackageName)) return

        var current: UExpression = node
        var lastAnimatingCall: UCallExpression? = null
        var lastAnimatingQualExpr: UQualifiedReferenceExpression? = null
        var canQuickFix = true

        while (true) {
            val parent = skipParenthesizedExprUp(current.uastParent)
            when {
                parent is UQualifiedReferenceExpression &&
                    parent.selector.skipParenthesizedExprDown() == current -> {
                    if (parent.sourcePsi !is KtDotQualifiedExpression) {
                        canQuickFix = false
                    }
                    current = parent
                }
                parent is UQualifiedReferenceExpression &&
                    parent.receiver.skipParenthesizedExprDown() == current -> {
                    if (parent.sourcePsi !is KtDotQualifiedExpression) {
                        canQuickFix = false
                    }
                    val nextCall =
                        parent.selector.skipParenthesizedExprDown() as? UCallExpression ?: break
                    if (nextCall.isLayoutAnimatingModifier()) {
                        lastAnimatingCall = nextCall
                        lastAnimatingQualExpr = if (canQuickFix) parent else null
                    } else if (nextCall.isModifierThenCall()) {
                        val animatingInThen =
                            nextCall.valueArguments
                                .firstOrNull()
                                ?.findLastLayoutAnimatingModifierInChain()
                        if (animatingInThen != null) {
                            lastAnimatingCall = animatingInThen
                            lastAnimatingQualExpr = null
                        }
                    } else if (nextCall.isReceiverPreservingScopeFunction()) {
                        canQuickFix = false
                    } else if (!nextCall.isModifierFunction()) {
                        break
                    }
                    current = parent
                }
                parent is UCallExpression &&
                    parent.isModifierThenCall() &&
                    parent.valueArguments.firstOrNull()?.skipParenthesizedExprDown() == current -> {
                    canQuickFix = false
                    current = parent
                }
                parent is UBinaryExpression && parent.isModifierThenBinaryExpr() -> {
                    canQuickFix = false
                    if (parent.leftOperand.skipParenthesizedExprDown() == current) {
                        val animatingInThen =
                            parent.rightOperand.findLastLayoutAnimatingModifierInChain()
                        if (animatingInThen != null) {
                            lastAnimatingCall = animatingInThen
                            lastAnimatingQualExpr = null
                        }
                        current = parent
                    } else if (parent.rightOperand.skipParenthesizedExprDown() == current) {
                        current = parent
                    } else {
                        break
                    }
                }
                else -> break
            }
        }

        val targetCall = lastAnimatingCall ?: return
        val targetName = targetCall.methodName ?: return
        val quickFix = lastAnimatingQualExpr?.let { targetQualExpr ->
            buildMoveAfterQuickFix(
                context = context,
                holdSizeCall = node,
                targetQualExpr = targetQualExpr,
                targetName = targetName,
            )
        }

        val clampedSubject = if (targetName == "animateContentSize") "sizes" else "bounds"
        context.report(
            issue = HoldSizeModifierOrder,
            scope = node,
            location =
                context.getCallLocation(node, includeReceiver = false, includeArguments = true),
            message =
                "`Modifier.holdSize` should be placed after `$targetName` so animated " +
                    "$clampedSubject are not clamped.",
            quickfixData = quickFix,
        )
    }

    private fun buildMoveAfterQuickFix(
        context: JavaContext,
        holdSizeCall: UCallExpression,
        targetQualExpr: UQualifiedReferenceExpression,
        targetName: String,
    ): LintFix? {
        val holdQualExpr = holdSizeCall.uastParent as? UQualifiedReferenceExpression ?: return null
        if (holdQualExpr.selector.skipParenthesizedExprDown() != holdSizeCall) return null

        val contents = context.getContents() ?: return null
        val holdQualPsi = holdQualExpr.sourcePsi as? KtDotQualifiedExpression ?: return null
        val targetQualPsi = targetQualExpr.sourcePsi as? KtDotQualifiedExpression ?: return null

        val holdStart = holdQualPsi.receiverExpression.textRange.endOffset
        val holdEnd = holdQualPsi.textRange.endOffset
        val targetEnd = targetQualPsi.textRange.endOffset
        if (holdStart >= holdEnd || holdEnd > targetEnd || targetEnd > contents.length) {
            return null
        }

        val holdSegment = contents.subSequence(holdStart, holdEnd).toString()
        val deleteLocation = Location.create(context.file, contents, holdStart, holdEnd)
        val insertLocation = Location.create(context.file, contents, targetEnd, targetEnd)

        val deleteFix =
            LintFix.create().replace().range(deleteLocation).all().with("").reformat(true).build()
        val insertFix =
            LintFix.create()
                .replace()
                .range(insertLocation)
                .beginning()
                .with(holdSegment)
                .reformat(true)
                .build()

        return LintFix.create()
            .name("Move `holdSize` after `$targetName`")
            .composite(deleteFix, insertFix)
    }

    private fun UCallExpression.isLayoutAnimatingModifier(): Boolean {
        val name = methodName ?: return false
        if (name !in LayoutAnimatingModifierNames) return false
        val resolved = resolve() ?: return false
        return resolved.isInPackageName(Names.Animation.PackageName)
    }

    private fun UCallExpression.isModifierThenCall(): Boolean {
        if (methodName != "then") return false
        val resolved = resolve() ?: return false
        return resolved.isInPackageName(Names.Ui.PackageName)
    }

    private fun UBinaryExpression.isModifierThenBinaryExpr(): Boolean {
        if (operatorIdentifier?.name != "then") return false
        val resolved = resolveOperator() ?: return false
        return resolved.isInPackageName(Names.Ui.PackageName)
    }

    private fun UCallExpression.isModifierFunction(): Boolean {
        val resolved = resolve() ?: return false
        val hasModifierReceiver =
            resolved.containingClass?.inheritsFrom(Names.Ui.Modifier) == true ||
                resolved.parameterList.parameters
                    .firstOrNull()
                    ?.type
                    ?.inheritsFrom(Names.Ui.Modifier) == true
        return hasModifierReceiver && resolved.returnType?.inheritsFrom(Names.Ui.Modifier) == true
    }

    private fun UCallExpression.isReceiverPreservingScopeFunction(): Boolean {
        val name = methodName ?: return false
        if (name !in ReceiverPreservingScopeFunctionNames) return false
        val resolved = resolve() ?: return false
        return resolved.isInPackageName(KotlinPackageName)
    }

    private fun UExpression.findLastLayoutAnimatingModifierInChain(): UCallExpression? {
        var current: UExpression? = this.skipParenthesizedExprDown()
        while (current != null) {
            when (current) {
                is UBinaryExpression -> {
                    if (!current.isModifierThenBinaryExpr()) return null
                    val inRight = current.rightOperand.findLastLayoutAnimatingModifierInChain()
                    if (inRight != null) return inRight
                    current = current.leftOperand.skipParenthesizedExprDown()
                }
                is UQualifiedReferenceExpression,
                is UCallExpression -> {
                    val call: UCallExpression?
                    val next: UExpression?
                    if (current is UQualifiedReferenceExpression) {
                        call = current.selector.skipParenthesizedExprDown() as? UCallExpression
                        next = current.receiver.skipParenthesizedExprDown()
                    } else {
                        val callExpr = current as UCallExpression
                        call = callExpr
                        next = callExpr.receiver?.skipParenthesizedExprDown()
                    }
                    if (call == null) return null
                    if (call.isLayoutAnimatingModifier()) return call
                    if (call.isModifierThenCall()) {
                        val inThen =
                            call.valueArguments
                                .firstOrNull()
                                ?.findLastLayoutAnimatingModifierInChain()
                        if (inThen != null) return inThen
                    } else if (
                        !call.isModifierFunction() && !call.isReceiverPreservingScopeFunction()
                    ) {
                        return null
                    }
                    current = next
                }
                else -> return null
            }
        }
        return null
    }

    companion object {
        val HoldSizeModifierOrder =
            Issue.create(
                id = "HoldSizeModifierOrder",
                briefDescription =
                    "`Modifier.holdSize` should be placed after layout-animating modifiers",
                explanation =
                    "When combining `Modifier.holdSize` with layout-animating modifiers such as " +
                        "`sharedElement`, `sharedBounds`, " +
                        "`sharedElementWithCallerManagedVisibility`, `animateBounds`, or " +
                        "`animateContentSize`, place `holdSize` after them in the modifier " +
                        "chain. Placing `holdSize` before them wraps their layout or approach " +
                        "pass and clamps animated bounds or sizes to the held size.",
                category = Category.CORRECTNESS,
                priority = 5,
                severity = Severity.WARNING,
                implementation =
                    Implementation(
                        HoldSizeModifierOrderDetector::class.java,
                        EnumSet.of(Scope.JAVA_FILE, Scope.TEST_SOURCES),
                    ),
            )
    }
}

private val FoundationLayoutPackageName = Package("androidx.compose.foundation.layout")
private val KotlinPackageName = Package("kotlin")
private val HoldSize = Name(FoundationLayoutPackageName, "holdSize")

private val LayoutAnimatingModifierNames =
    setOf(
        "sharedElement",
        "sharedBounds",
        "sharedElementWithCallerManagedVisibility",
        "animateBounds",
        "animateContentSize",
    )

private val ReceiverPreservingScopeFunctionNames = setOf("also", "apply", "takeIf", "takeUnless")
