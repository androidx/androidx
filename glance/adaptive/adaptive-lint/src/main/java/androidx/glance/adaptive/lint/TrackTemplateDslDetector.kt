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

package androidx.glance.adaptive.lint

import com.android.tools.lint.detector.api.Category
import com.android.tools.lint.detector.api.Detector
import com.android.tools.lint.detector.api.Implementation
import com.android.tools.lint.detector.api.Issue
import com.android.tools.lint.detector.api.JavaContext
import com.android.tools.lint.detector.api.Scope
import com.android.tools.lint.detector.api.Severity
import com.android.tools.lint.detector.api.SourceCodeScanner
import com.intellij.psi.PsiMethod
import org.jetbrains.uast.UBlockExpression
import org.jetbrains.uast.UCallExpression
import org.jetbrains.uast.UCallableReferenceExpression
import org.jetbrains.uast.ULambdaExpression
import org.jetbrains.uast.UReturnExpression
import org.jetbrains.uast.UThisExpression
import org.jetbrains.uast.UastCallKind
import org.jetbrains.uast.skipParenthesizedExprDown
import org.jetbrains.uast.visitor.AbstractUastVisitor

/**
 * Reports obvious mistakes in `trackTemplate { ... }` blocks that would fail runtime validation.
 *
 * There is deliberately no control-flow analysis: a slot counts as missing only if the block never
 * mentions it, and only calls that are direct statements of the block count as duplicates or excess
 * items. Conditional cases are left to the runtime checks.
 */
class TrackTemplateDslDetector : Detector(), SourceCodeScanner {

    override fun getApplicableMethodNames(): List<String> = listOf("trackTemplate")

    override fun visitMethodCall(context: JavaContext, node: UCallExpression, method: PsiMethod) {
        if (!context.evaluator.isMemberInClass(method, TRACK_TEMPLATE_KT)) return
        val block = node.trailingLambda() ?: return

        val missing = findMissingSlots(context, block)
        if (missing.isNotEmpty()) {
            val slots = missing.joinToString(" and ") { "`$it`" }
            context.report(
                MISSING_SLOT,
                node,
                context.getCallLocation(node, includeReceiver = false, includeArguments = false),
                "`trackTemplate` must set $slots",
            )
        }

        val slotCalls = block.topLevelCalls(context, TRACK_TEMPLATE_SCOPE)
        for ((slot, calls) in slotCalls.groupBy { it.resolve()?.name }) {
            for (duplicate in calls.drop(1)) {
                context.report(
                    DUPLICATE_SLOT,
                    duplicate,
                    context.getNameLocation(duplicate),
                    "`$slot` can only be set once per `trackTemplate`",
                )
            }
            if (slot != "supporting") continue
            for (call in calls) {
                val items = call.trailingLambda()?.topLevelCalls(context, SUPPORTING_SCOPE)
                val excess = items?.getOrNull(MAX_SUPPORTING_ITEMS) ?: continue
                context.report(
                    TOO_MANY_SUPPORTING_ITEMS,
                    excess,
                    context.getNameLocation(excess),
                    "`supporting` accepts at most $MAX_SUPPORTING_ITEMS items",
                )
            }
        }
    }

    /** Returns required slots [block] never mentions, or none if other code may be setting them. */
    private fun findMissingSlots(context: JavaContext, block: ULambdaExpression): List<String> {
        val missing = REQUIRED_SLOTS.toMutableList()

        fun visitReference(method: PsiMethod?) {
            when {
                // Unresolved calls, function values, and helpers taking the scope (as a parameter
                // or extension receiver) may set any slot.
                method == null ||
                    method.name == "invoke" ||
                    method.parameterList.parameters.any {
                        context.evaluator.typeMatches(it.type, TRACK_TEMPLATE_SCOPE)
                    } -> missing.clear()
                context.evaluator.isMemberInClass(method, TRACK_TEMPLATE_SCOPE) ->
                    missing.remove(method.name)
            }
        }

        block.body.accept(
            object : AbstractUastVisitor() {
                override fun visitCallExpression(node: UCallExpression): Boolean {
                    if (node.kind == UastCallKind.METHOD_CALL) visitReference(node.resolve())
                    // Function values taking the scope, such as `block` in `apply(block)`.
                    if (
                        node.valueArguments.any {
                            it !is ULambdaExpression &&
                                it.getExpressionType()
                                    ?.canonicalText
                                    ?.contains(TRACK_TEMPLATE_SCOPE) == true
                        }
                    ) {
                        missing.clear()
                    }
                    return false
                }

                override fun visitCallableReferenceExpression(
                    node: UCallableReferenceExpression
                ): Boolean {
                    visitReference(node.resolve() as? PsiMethod)
                    return false
                }

                override fun visitThisExpression(node: UThisExpression): Boolean {
                    if (
                        context.evaluator.typeMatches(
                            node.getExpressionType(),
                            TRACK_TEMPLATE_SCOPE,
                        )
                    ) {
                        missing.clear()
                    }
                    return false
                }
            }
        )
        return missing
    }

    private fun UCallExpression.trailingLambda(): ULambdaExpression? =
        valueArguments.lastOrNull()?.skipParenthesizedExprDown() as? ULambdaExpression

    /** Calls to members of [scope] that are themselves statements of this lambda. */
    private fun ULambdaExpression.topLevelCalls(
        context: JavaContext,
        scope: String,
    ): List<UCallExpression> =
        ((body as? UBlockExpression)?.expressions ?: listOf(body))
            // UAST wraps the last statement of a lambda in an implicit return.
            .map { (it as? UReturnExpression)?.returnExpression ?: it }
            .mapNotNull { it.skipParenthesizedExprDown() as? UCallExpression }
            .filter { context.evaluator.isMemberInClass(it.resolve(), scope) }

    companion object {
        private const val TRACK_TEMPLATE_KT =
            "androidx.glance.adaptive.core.templates.track.TrackTemplateKt"
        private const val TRACK_TEMPLATE_SCOPE =
            "androidx.glance.adaptive.core.templates.track.TrackTemplateScope"
        private const val SUPPORTING_SCOPE =
            "androidx.glance.adaptive.core.templates.SupportingScope"
        private const val MAX_SUPPORTING_ITEMS = 3
        private val REQUIRED_SLOTS = listOf("primary", "smallVisual")

        val MISSING_SLOT =
            createIssue(
                id = "MissingTrackTemplateSlot",
                briefDescription = "Missing required slot in `trackTemplate`",
                explanation =
                    "Every `trackTemplate` block must set both `primary` and `smallVisual`; " +
                        "omitting either throws `IllegalArgumentException` at runtime.",
            )

        val DUPLICATE_SLOT =
            createIssue(
                id = "DuplicateTrackTemplateSlot",
                briefDescription = "Duplicate slot in `trackTemplate`",
                explanation =
                    "Each slot can be set at most once in a `trackTemplate` block; setting it " +
                        "again throws `IllegalStateException` at runtime.",
            )

        val TOO_MANY_SUPPORTING_ITEMS =
            createIssue(
                id = "TooManyTrackTemplateSupportingItems",
                briefDescription = "Too many supporting items in `trackTemplate`",
                explanation =
                    "The `supporting` slot of a `trackTemplate` block accepts at most " +
                        "$MAX_SUPPORTING_ITEMS items; adding more throws " +
                        "`IllegalArgumentException` at runtime.",
            )

        private fun createIssue(id: String, briefDescription: String, explanation: String): Issue =
            Issue.create(
                id = id,
                briefDescription = briefDescription,
                explanation = explanation,
                category = Category.CORRECTNESS,
                priority = 8,
                severity = Severity.ERROR,
                implementation =
                    Implementation(TrackTemplateDslDetector::class.java, Scope.JAVA_FILE_SCOPE),
            )
    }
}
