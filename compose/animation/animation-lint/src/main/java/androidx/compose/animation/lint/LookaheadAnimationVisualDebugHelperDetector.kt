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

@file:Suppress("UnstableApiUsage")

package androidx.compose.animation.lint

import androidx.compose.lint.Names
import androidx.compose.lint.isInPackageName
import com.android.tools.lint.client.api.UElementHandler
import com.android.tools.lint.detector.api.Category
import com.android.tools.lint.detector.api.Detector
import com.android.tools.lint.detector.api.Implementation
import com.android.tools.lint.detector.api.Issue
import com.android.tools.lint.detector.api.JavaContext
import com.android.tools.lint.detector.api.Scope
import com.android.tools.lint.detector.api.Severity
import com.android.tools.lint.detector.api.SourceCodeScanner
import com.intellij.psi.PsiClassOwner
import com.intellij.psi.PsiNamedElement
import org.jetbrains.kotlin.psi.KtBlockExpression
import org.jetbrains.kotlin.psi.KtImportDirective
import org.jetbrains.kotlin.psi.KtLambdaExpression
import org.jetbrains.uast.UBinaryExpression
import org.jetbrains.uast.UCallExpression
import org.jetbrains.uast.UElement
import org.jetbrains.uast.UExpression
import org.jetbrains.uast.UExpressionList
import org.jetbrains.uast.UImportStatement
import org.jetbrains.uast.ULambdaExpression
import org.jetbrains.uast.UQualifiedReferenceExpression
import org.jetbrains.uast.USimpleNameReferenceExpression
import org.jetbrains.uast.getParentOfType
import org.jetbrains.uast.isUastChildOf
import org.jetbrains.uast.skipParenthesizedExprDown
import org.jetbrains.uast.tryResolve

/**
 * A Lint check that flags usages of `LocalLookaheadAnimationVisualDebugConfig`.
 *
 * `LocalLookaheadAnimationVisualDebugConfig` is a debugging tool and should not be present in
 * production code as it can have performance implications and is not intended for release builds.
 */
class LookaheadAnimationVisualDebuggingDetector : Detector(), SourceCodeScanner {
    companion object {
        private const val LOCAL_CONFIG_NAME = "LocalLookaheadAnimationVisualDebugConfig"
        private const val LOCAL_CONFIG_GETTER_NAME = "getLocalLookaheadAnimationVisualDebugConfig"
        private const val LOCAL_CONFIG_FQN = "androidx.compose.animation.$LOCAL_CONFIG_NAME"
        private const val COMPOSITION_LOCAL_PROVIDER_NAME = "CompositionLocalProvider"
        private val PROVIDES_FUNCTION_NAMES =
            setOf("provides", "providesDefault", "providesComputed")
        private const val MESSAGE =
            "LocalLookaheadAnimationVisualDebugConfig is disallowed in production code."

        val DisallowLookaheadAnimationVisualDebug =
            Issue.create(
                id = "DisallowLookaheadAnimationVisualDebug",
                briefDescription = MESSAGE,
                explanation =
                    """
                    Remove LocalLookaheadAnimationVisualDebugConfig. It is a debugging tool
                    for shared element and animated bounds animations that can introduce
                    performance overhead. It is not intended for use in release builds.
                    """,
                category = Category.CORRECTNESS,
                priority = 10,
                severity = Severity.FATAL,
                implementation =
                    Implementation(
                        LookaheadAnimationVisualDebuggingDetector::class.java,
                        Scope.JAVA_FILE_SCOPE,
                    ),
            )
    }

    override fun getApplicableUastTypes(): List<Class<out UElement>> =
        listOf(USimpleNameReferenceExpression::class.java)

    override fun createUastHandler(context: JavaContext): UElementHandler =
        object : UElementHandler() {
            private val reportedProviderCalls = mutableSetOf<UCallExpression>()
            private val candidateNames = buildSet {
                add(LOCAL_CONFIG_NAME)
                context.uastFile?.imports?.forEach { importStmt ->
                    val ktImport = importStmt.sourcePsi as? KtImportDirective
                    if (ktImport?.importedFqName?.asString() == LOCAL_CONFIG_FQN) {
                        ktImport.aliasName?.let { add(it) }
                    }
                }
            }

            override fun visitSimpleNameReferenceExpression(node: USimpleNameReferenceExpression) {
                if (node.identifier !in candidateNames) return
                if (node.getParentOfType(UImportStatement::class.java) != null) return
                if (!node.isLocalLookaheadAnimationVisualDebugConfig()) return

                val providerCall = findEnclosingCompositionLocalProviderCall(node)
                if (providerCall != null) {
                    if (!reportedProviderCalls.add(providerCall)) {
                        return
                    }
                    reportProviderCall(context, providerCall, node)
                    return
                }

                context.report(
                    DisallowLookaheadAnimationVisualDebug,
                    node,
                    context.getLocation(node),
                    MESSAGE,
                )
            }
        }

    private fun USimpleNameReferenceExpression.isLocalLookaheadAnimationVisualDebugConfig():
        Boolean {
        val resolved = tryResolve() as? PsiNamedElement ?: return false
        val name = resolved.name ?: return false
        if (name != LOCAL_CONFIG_NAME && name != LOCAL_CONFIG_GETTER_NAME) {
            return false
        }
        val packageName = (resolved.containingFile as? PsiClassOwner)?.packageName ?: return false
        return packageName == Names.Animation.PackageName.javaPackageName
    }

    private fun findEnclosingCompositionLocalProviderCall(
        node: USimpleNameReferenceExpression
    ): UCallExpression? {
        var current: UElement? = node.uastParent
        while (current != null) {
            if (current is UCallExpression && current.isCompositionLocalProvider()) {
                val contentArg = current.getArgumentForParameter(1)
                if (contentArg != null && node.isUastChildOf(contentArg, strict = false)) {
                    return null
                }
                return current
            }
            current = current.uastParent
        }
        return null
    }

    private fun UCallExpression.isCompositionLocalProvider(): Boolean {
        val method = resolve() ?: return false
        return method.name == COMPOSITION_LOCAL_PROVIDER_NAME &&
            method.isInPackageName(Names.Runtime.PackageName)
    }

    private fun UCallExpression.isSingleProvidedValue(): Boolean {
        val method = resolve() ?: return false
        val firstParamName = method.parameterList.parameters.firstOrNull()?.name
        if (firstParamName != "value" && firstParamName != "values") return false
        if (valueArgumentCount != 2) return false
        val providedArg = getArgumentForParameter(0) ?: return false
        if (providedArg is UExpressionList) {
            return providedArg.expressions.size == 1 && !providedArg.expressions[0].isSpread()
        }
        return !providedArg.isSpread()
    }

    /**
     * Returns true if the single provided value of this `CompositionLocalProvider` call is
     * `LocalLookaheadAnimationVisualDebugConfig provides/providesDefault/providesComputed ...`, as
     * opposed to some other CompositionLocal whose value merely references the debug config.
     */
    private fun UCallExpression.providesDebugConfigOnly(): Boolean {
        var provided = getArgumentForParameter(0) ?: return false
        if (provided is UExpressionList)
            provided = provided.expressions.singleOrNull() ?: return false
        val receiver =
            when (val expr = provided.skipParenthesizedExprDown()) {
                // Infix form: `Local provides value`
                is UBinaryExpression ->
                    if (expr.operatorIdentifier?.name in PROVIDES_FUNCTION_NAMES) expr.leftOperand
                    else null
                // Dot form: `Local.provides(value)`
                is UQualifiedReferenceExpression ->
                    if ((expr.selector as? UCallExpression)?.methodName in PROVIDES_FUNCTION_NAMES)
                        expr.receiver
                    else null
                else -> null
            } ?: return false
        val receiverRef =
            when (val r = receiver.skipParenthesizedExprDown()) {
                is USimpleNameReferenceExpression -> r
                // Fully qualified:
                // `androidx.compose.animation.LocalLookaheadAnimationVisualDebugConfig`
                is UQualifiedReferenceExpression -> r.selector as? USimpleNameReferenceExpression
                else -> null
            } ?: return false
        return receiverRef.isLocalLookaheadAnimationVisualDebugConfig()
    }

    private fun UExpression.isSpread(): Boolean =
        sourcePsi?.text?.trimStart()?.startsWith("*") == true

    private fun reportProviderCall(
        context: JavaContext,
        providerCall: UCallExpression,
        referenceNode: USimpleNameReferenceExpression,
    ) {
        if (!providerCall.isSingleProvidedValue() || !providerCall.providesDebugConfigOnly()) {
            context.report(
                DisallowLookaheadAnimationVisualDebug,
                referenceNode,
                context.getLocation(referenceNode),
                MESSAGE,
            )
            return
        }

        val contentLambda =
            providerCall.getArgumentForParameter(1)?.skipParenthesizedExprDown()
                as? ULambdaExpression
        val lambdaBody = contentLambda?.body?.sourcePsi?.text
        val lambdaStatementCount =
            (contentLambda?.sourcePsi as? KtLambdaExpression)?.bodyExpression?.statements?.size
        // Unwrapping is only safe when the provider call is a statement in a block (so any number
        // of statements can replace it), or when the content lambda has exactly one statement (so
        // it can replace an expression, e.g. an expression-bodied function or an if-branch).
        val isStatementInBlock = providerCall.sourcePsi?.parent is KtBlockExpression
        val canUnwrap = isStatementInBlock || lambdaStatementCount == 1

        val fix =
            if (lambdaBody != null && canUnwrap) {
                // The lambda body from sourcePsi includes the outer braces, so we trim them.
                val content = lambdaBody.trim().removeSurrounding("{", "}")
                fix()
                    .replace()
                    .range(context.getLocation(providerCall))
                    .with(content.trim())
                    .name("Remove LocalLookaheadAnimationVisualDebugConfig provider")
                    .build()
            } else {
                null
            }

        context.report(
            DisallowLookaheadAnimationVisualDebug,
            providerCall,
            context.getLocation(providerCall),
            MESSAGE,
            fix,
        )
    }
}
