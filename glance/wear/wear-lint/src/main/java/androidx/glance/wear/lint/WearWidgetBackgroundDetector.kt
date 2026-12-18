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

package androidx.glance.wear.lint

import com.android.tools.lint.client.api.UElementHandler
import com.android.tools.lint.detector.api.Category
import com.android.tools.lint.detector.api.Detector
import com.android.tools.lint.detector.api.Implementation
import com.android.tools.lint.detector.api.Issue
import com.android.tools.lint.detector.api.JavaContext
import com.android.tools.lint.detector.api.Scope
import com.android.tools.lint.detector.api.Severity
import com.android.tools.lint.detector.api.isKotlin
import com.intellij.psi.PsiCompiledElement
import com.intellij.psi.PsiElement
import com.intellij.psi.PsiField
import com.intellij.psi.PsiMethod
import com.intellij.psi.PsiModifier
import org.jetbrains.kotlin.analysis.api.analyze
import org.jetbrains.kotlin.analysis.api.base.KaConstantValue
import org.jetbrains.kotlin.analysis.api.resolution.singleFunctionCallOrNull
import org.jetbrains.kotlin.analysis.api.symbols.KaClassKind
import org.jetbrains.kotlin.analysis.api.symbols.KaClassSymbol
import org.jetbrains.kotlin.analysis.api.symbols.KaSymbolModality
import org.jetbrains.kotlin.psi.KtAnnotatedExpression
import org.jetbrains.kotlin.psi.KtCallExpression
import org.jetbrains.kotlin.psi.KtDeclaration
import org.jetbrains.kotlin.psi.KtExpression
import org.jetbrains.kotlin.psi.KtNamedFunction
import org.jetbrains.kotlin.psi.KtProperty
import org.jetbrains.uast.UBlockExpression
import org.jetbrains.uast.UCallExpression
import org.jetbrains.uast.UCallableReferenceExpression
import org.jetbrains.uast.UElement
import org.jetbrains.uast.UExpression
import org.jetbrains.uast.UField
import org.jetbrains.uast.ULambdaExpression
import org.jetbrains.uast.ULiteralExpression
import org.jetbrains.uast.ULocalVariable
import org.jetbrains.uast.UMethod
import org.jetbrains.uast.UPolyadicExpression
import org.jetbrains.uast.UPrefixExpression
import org.jetbrains.uast.UQualifiedReferenceExpression
import org.jetbrains.uast.UReferenceExpression
import org.jetbrains.uast.UReturnExpression
import org.jetbrains.uast.UastBinaryOperator
import org.jetbrains.uast.UastCallKind
import org.jetbrains.uast.UastEmptyExpression
import org.jetbrains.uast.UastPrefixOperator
import org.jetbrains.uast.getContainingUClass
import org.jetbrains.uast.isNullLiteral
import org.jetbrains.uast.skipParenthesizedExprDown
import org.jetbrains.uast.toUElement
import org.jetbrains.uast.toUElementOfType

/**
 * A [Detector] that warns when [WearWidgetDocument] specifies an empty or missing composable
 * `background` while `edgeToEdge` is not enabled.
 */
class WearWidgetBackgroundDetector : Detector(), Detector.UastScanner {

    // Use the Kotlin Analysis API to resolve constructor calls: in compiled artifacts, the Compose
    // compiler rewrites `@Composable () -> Unit` parameters to `Function2<Composer, Int, Unit>`,
    // which breaks UAST's PSI-based resolution against prebuilt dependencies.
    override fun getApplicableUastTypes(): List<Class<out UElement>> =
        listOf(UCallExpression::class.java)

    override fun createUastHandler(context: JavaContext): UElementHandler {
        val language = context.psiFile?.language ?: return UElementHandler.NONE
        if (!isKotlin(language)) return UElementHandler.NONE
        return object : UElementHandler() {
            override fun visitCallExpression(node: UCallExpression) {
                checkWearWidgetDocumentCall(context, node)
            }
        }
    }

    private fun checkWearWidgetDocumentCall(context: JavaContext, node: UCallExpression) {
        val ktCall = node.sourcePsi as? KtCallExpression ?: return
        if (node.kind != UastCallKind.CONSTRUCTOR_CALL) return
        if (node.getExpressionType()?.canonicalText != WEAR_WIDGET_DOCUMENT) return
        // Ignore any `WearWidgetDocument` calls inside `WearWidgetDocument` itself.
        if (node.getContainingUClass()?.qualifiedName == WEAR_WIDGET_DOCUMENT) {
            return
        }

        val callArgs = resolveDocumentCallArgs(ktCall) ?: return

        // When `edgeToEdge` is enabled (or dynamically provided and not statically known to be
        // false), an empty background is allowed.
        if (callArgs.hasEdgeToEdgeArg && callArgs.edgeToEdgeArg?.evaluatesToFalse() != true) {
            return
        }

        val backgroundArg = callArgs.backgroundArg
        if (backgroundArg == null) {
            // Skip if an explicit background argument failed UAST conversion, or during live
            // editing when required content is not yet provided.
            if (callArgs.hasBackgroundArg || !callArgs.hasContentArg) return
            context.report(
                EMPTY_BACKGROUND_ISSUE,
                node,
                context.getCallLocation(node, includeReceiver = false, includeArguments = false),
                MISSING_BACKGROUND_MESSAGE,
            )
            return
        }

        val message =
            when (backgroundArg.evaluateBackgroundKind()) {
                BackgroundKind.NULL -> NULL_BACKGROUND_MESSAGE
                BackgroundKind.EMPTY_COMPOSABLE -> EMPTY_COMPOSABLE_BACKGROUND_MESSAGE
                BackgroundKind.NON_EMPTY_OR_UNKNOWN -> return
            }
        context.report(
            EMPTY_BACKGROUND_ISSUE,
            backgroundArg,
            context.getLocation(backgroundArg),
            message,
        )
    }

    companion object {
        private const val WEAR_WIDGET_DOCUMENT = "androidx.glance.wear.WearWidgetDocument"
        private const val EDGE_TO_EDGE_PARAM = "edgeToEdge"
        private const val BACKGROUND_PARAM = "background"
        private const val CONTENT_PARAM = "content"

        /**
         * The maximum depth to unwrap expressions and trace immutable variable initializers. Acts
         * as a safeguard against cyclic references or deeply nested expressions.
         */
        private const val MAX_UNWRAP_DEPTH = 5

        private const val MISSING_BACKGROUND_MESSAGE =
            "WearWidgetDocument should specify a non-empty background"
        private const val NULL_BACKGROUND_MESSAGE =
            "WearWidgetDocument background should not be null"
        private const val EMPTY_COMPOSABLE_BACKGROUND_MESSAGE =
            "WearWidgetDocument background composable should not be empty"

        @JvmField
        val EMPTY_BACKGROUND_ISSUE: Issue =
            Issue.create(
                id = "WearWidgetEmptyBackground",
                briefDescription = "Wear Widgets should specify a non-empty background",
                explanation =
                    """
                    Wear Widgets should explicitly specify a non-empty `background` composable within `WearWidgetDocument(...)` when `edgeToEdge` is not enabled.
                    If `background` is omitted or `null`, a default surface color will be applied. If an empty lambda `{}` is provided, no background will be drawn.
                    """,
                category = Category.CORRECTNESS,
                priority = 5,
                severity = Severity.WARNING,
                implementation =
                    Implementation(WearWidgetBackgroundDetector::class.java, Scope.JAVA_FILE_SCOPE),
            )
    }

    private enum class BackgroundKind {
        NULL,
        EMPTY_COMPOSABLE,
        NON_EMPTY_OR_UNKNOWN,
    }

    private data class DocumentCallArgs(
        val edgeToEdgeArg: UExpression?,
        val hasEdgeToEdgeArg: Boolean,
        val backgroundArg: UExpression?,
        val hasBackgroundArg: Boolean,
        val hasContentArg: Boolean,
    )

    private fun resolveDocumentCallArgs(ktCall: KtCallExpression): DocumentCallArgs? {
        var edgeToEdgeKtExpr: KtExpression? = null
        var backgroundKtExpr: KtExpression? = null
        var hasContentArg = false

        val resolved =
            analyze(ktCall) {
                val functionCall =
                    ktCall.resolveToCall()?.singleFunctionCallOrNull() ?: return@analyze false
                for ((argExpr, paramSig) in functionCall.valueArgumentMapping) {
                    when (paramSig.name.asString()) {
                        EDGE_TO_EDGE_PARAM -> edgeToEdgeKtExpr = argExpr
                        BACKGROUND_PARAM -> backgroundKtExpr = argExpr
                        CONTENT_PARAM -> hasContentArg = true
                    }
                }
                true
            }

        if (!resolved) return null

        return DocumentCallArgs(
            edgeToEdgeArg = edgeToEdgeKtExpr?.toUElementOfType<UExpression>(),
            hasEdgeToEdgeArg = edgeToEdgeKtExpr != null,
            backgroundArg = backgroundKtExpr?.toUElementOfType<UExpression>(),
            hasBackgroundArg = backgroundKtExpr != null,
            hasContentArg = hasContentArg,
        )
    }

    private fun UExpression.evaluatesToFalse(): Boolean =
        evaluateStaticBoolean(visited = emptySet(), depth = 0) == false

    private fun UExpression.evaluateStaticBoolean(
        visited: Set<PsiElement>,
        depth: Int,
    ): Boolean? {
        if (depth >= MAX_UNWRAP_DEPTH) return null
        val pathVisited = visited.toMutableSet()
        val unwrapped = resolveImmutableInitializer(pathVisited, depth)
        return when (unwrapped) {
            is ULiteralExpression -> unwrapped.value as? Boolean
            is UPrefixExpression ->
                if (unwrapped.operator == UastPrefixOperator.LOGICAL_NOT) {
                    unwrapped.operand.evaluateStaticBoolean(pathVisited, depth + 1)?.not()
                } else {
                    null
                }
            is UPolyadicExpression ->
                evaluateStaticBooleanPolyadic(unwrapped, pathVisited, depth + 1)
                    ?: unwrapped.evaluateCompileTimeBooleanConstant()
            else -> unwrapped.evaluateCompileTimeBooleanConstant()
        }
    }

    private fun evaluateStaticBooleanPolyadic(
        expression: UPolyadicExpression,
        visited: Set<PsiElement>,
        depth: Int,
    ): Boolean? {
        return when (expression.operator) {
            UastBinaryOperator.LOGICAL_AND -> {
                var allTrue = true
                for (operand in expression.operands) {
                    when (operand.evaluateStaticBoolean(visited, depth)) {
                        false -> return false
                        true -> Unit
                        null -> allTrue = false
                    }
                }
                if (allTrue) true else null
            }
            UastBinaryOperator.LOGICAL_OR -> {
                var allFalse = true
                for (operand in expression.operands) {
                    when (operand.evaluateStaticBoolean(visited, depth)) {
                        true -> return true
                        false -> Unit
                        null -> allFalse = false
                    }
                }
                if (allFalse) false else null
            }
            else -> null
        }
    }

    private fun UExpression.evaluateCompileTimeBooleanConstant(): Boolean? {
        val reference = extractReferenceExpression()
        if (reference != null) {
            val field = reference.resolve() as? PsiField ?: return null
            if (
                !field.hasModifierProperty(PsiModifier.STATIC) ||
                    !field.hasModifierProperty(PsiModifier.FINAL)
            ) {
                return null
            }
            // Skip source Kotlin properties already rejected by resolveImmutableInitializer().
            if (field !is PsiCompiledElement && field.navigationElement is KtProperty) return null
            return field.computeConstantValue() as? Boolean
        }
        val ktExpr = sourcePsi as? KtExpression ?: return null
        return analyze(ktExpr) { (ktExpr.evaluate() as? KaConstantValue.BooleanValue)?.value }
    }

    private fun UExpression.evaluateBackgroundKind(): BackgroundKind {
        val unwrapped = resolveImmutableInitializer()
        if (unwrapped.isNullLiteral()) {
            return BackgroundKind.NULL
        }
        if (unwrapped is ULambdaExpression) {
            return if (unwrapped.body.isEmptyBody()) {
                BackgroundKind.EMPTY_COMPOSABLE
            } else {
                BackgroundKind.NON_EMPTY_OR_UNKNOWN
            }
        }
        if (unwrapped is UCallableReferenceExpression) {
            return if (unwrapped.resolvesToEmptyFunction()) {
                BackgroundKind.EMPTY_COMPOSABLE
            } else {
                BackgroundKind.NON_EMPTY_OR_UNKNOWN
            }
        }
        return BackgroundKind.NON_EMPTY_OR_UNKNOWN
    }

    /**
     * Unwraps parentheses, annotations, and traces immutable `val` local variables and effectively
     * final properties back to their initializer expressions. Mutable `var`s, parameters (including
     * constructor properties with defaults), overridable properties, and custom getters are not
     * traced to avoid false positives.
     */
    private fun UExpression.resolveImmutableInitializer(
        visited: MutableSet<PsiElement> = mutableSetOf(),
        initialDepth: Int = 0,
    ): UExpression {
        var current = this
        var depth = initialDepth

        while (depth < MAX_UNWRAP_DEPTH) {
            depth++
            current = current.skipWrappers()
            val resolved = current.extractReferenceExpression()?.resolve() ?: break
            if (!visited.add(resolved)) break
            current = resolved.immutableInitializerExpression() ?: break
        }
        return current.skipWrappers()
    }

    private fun UExpression.skipWrappers(): UExpression {
        var current = this
        while (true) {
            val next = current.skipParenthesizedExprDown().unwrapAnnotatedExpression()
            if (next === current) return current
            current = next
        }
    }

    private fun UExpression.extractReferenceExpression(): UReferenceExpression? =
        when (this) {
            is UQualifiedReferenceExpression -> selector as? UReferenceExpression
            is UReferenceExpression -> this
            else -> null
        }

    private fun UExpression.unwrapAnnotatedExpression(): UExpression {
        val annotatedPsi = sourcePsi as? KtAnnotatedExpression ?: return this
        val baseExpression = annotatedPsi.baseExpression ?: return this
        return baseExpression.toUElementOfType<UExpression>() ?: this
    }

    private fun PsiElement.immutableInitializerExpression(): UExpression? {
        return when (val uElement = toUElement()) {
            is ULocalVariable -> {
                val ktProperty = uElement.sourcePsi as? KtProperty
                if (ktProperty != null && ktProperty.isVar) return null
                if (ktProperty == null && !uElement.isFinal) return null
                uElement.uastInitializer
            }
            is UField,
            is UMethod -> {
                val ktProperty = uElement.sourcePsi as? KtProperty ?: return null
                if (!ktProperty.isImmutableFinalProperty()) return null
                ktProperty.initializer?.toUElementOfType<UExpression>()
            }
            else -> null
        }
    }

    private fun KtProperty.isImmutableFinalProperty(): Boolean =
        !isVar && getter == null && initializer != null && isEffectivelyFinal()

    private fun KtDeclaration.isEffectivelyFinal(): Boolean =
        analyze(this) {
            val declSymbol = symbol
            if (declSymbol.modality == KaSymbolModality.FINAL) return@analyze true
            val containingClass = declSymbol.containingDeclaration as? KaClassSymbol
            containingClass != null &&
                containingClass.classKind != KaClassKind.INTERFACE &&
                containingClass.modality == KaSymbolModality.FINAL
        }

    private fun UCallableReferenceExpression.resolvesToEmptyFunction(): Boolean {
        val resolvedMethod = resolve() as? PsiMethod ?: return false
        if (resolvedMethod is PsiCompiledElement) return false
        val uMethod = resolvedMethod.toUElement() as? UMethod ?: return false
        val body = uMethod.uastBody ?: return false
        if (!body.isEmptyBody()) return false
        val ktFunction = uMethod.sourcePsi as? KtNamedFunction ?: return false
        return ktFunction.hasBody() && ktFunction.isEffectivelyFinal()
    }

    private fun UExpression.isEmptyBody(): Boolean =
        when (this) {
            is UastEmptyExpression -> true
            is UBlockExpression -> expressions.all { it.isEmptyStatement() }
            else -> false
        }

    private fun UExpression.isEmptyStatement(): Boolean =
        when (this) {
            is UastEmptyExpression -> true
            is UReturnExpression -> {
                val returned = returnExpression
                returned == null ||
                    returned is UastEmptyExpression ||
                    (sourcePsi == null && returned.sourcePsi == null)
            }
            else -> false
        }
}
