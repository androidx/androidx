/*
 * Copyright 2021 The Android Open Source Project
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

package androidx.build.lint

import androidx.build.lint.SampledAnnotationDetector.Companion.COMPOSABLE_ANNOTATION_FQN
import androidx.build.lint.SampledAnnotationDetector.Companion.EXPECT_ACTUAL_SAMPLE
import androidx.build.lint.SampledAnnotationDetector.Companion.FORM_FACTOR_PACKAGE_PREFIXES
import androidx.build.lint.SampledAnnotationDetector.Companion.INVALID_PREVIEW_SAMPLE
import androidx.build.lint.SampledAnnotationDetector.Companion.INVALID_SAMPLES_LOCATION
import androidx.build.lint.SampledAnnotationDetector.Companion.MISSING_PREVIEW_DEVICE
import androidx.build.lint.SampledAnnotationDetector.Companion.MISSING_SAMPLE_PREVIEW
import androidx.build.lint.SampledAnnotationDetector.Companion.MULTIPLE_FUNCTIONS_FOUND
import androidx.build.lint.SampledAnnotationDetector.Companion.OBSOLETE_SAMPLED_ANNOTATION
import androidx.build.lint.SampledAnnotationDetector.Companion.PREVIEW_ANNOTATION_FQN
import androidx.build.lint.SampledAnnotationDetector.Companion.PREVIEW_CONTAINER_FQN
import androidx.build.lint.SampledAnnotationDetector.Companion.PREVIEW_PARAMETER_ANNOTATION_FQN
import androidx.build.lint.SampledAnnotationDetector.Companion.REDUNDANT_UNPREVIEWABLE_SAMPLE
import androidx.build.lint.SampledAnnotationDetector.Companion.SAMPLED_ANNOTATION
import androidx.build.lint.SampledAnnotationDetector.Companion.SAMPLED_ANNOTATION_FQN
import androidx.build.lint.SampledAnnotationDetector.Companion.SAMPLED_FUNCTION_MAP
import androidx.build.lint.SampledAnnotationDetector.Companion.SAMPLES_DIRECTORY
import androidx.build.lint.SampledAnnotationDetector.Companion.SAMPLE_KDOC_ANNOTATION
import androidx.build.lint.SampledAnnotationDetector.Companion.SAMPLE_LINK_MAP
import androidx.build.lint.SampledAnnotationDetector.Companion.UNPREVIEWABLE_ANNOTATION
import androidx.build.lint.SampledAnnotationDetector.Companion.UNPREVIEWABLE_ANNOTATION_FQN
import androidx.build.lint.SampledAnnotationDetector.Companion.UNRESOLVED_SAMPLE_LINK
import com.android.tools.lint.client.api.UElementHandler
import com.android.tools.lint.detector.api.Category
import com.android.tools.lint.detector.api.ConstantEvaluator
import com.android.tools.lint.detector.api.Context
import com.android.tools.lint.detector.api.Detector
import com.android.tools.lint.detector.api.Implementation
import com.android.tools.lint.detector.api.Incident
import com.android.tools.lint.detector.api.Issue
import com.android.tools.lint.detector.api.JavaContext
import com.android.tools.lint.detector.api.LintFix
import com.android.tools.lint.detector.api.LintMap
import com.android.tools.lint.detector.api.Location
import com.android.tools.lint.detector.api.PartialResult
import com.android.tools.lint.detector.api.Scope
import com.android.tools.lint.detector.api.Severity
import com.android.tools.lint.detector.api.SourceCodeScanner
import com.intellij.psi.PsiAnnotation
import com.intellij.psi.PsiArrayInitializerMemberValue
import com.intellij.psi.PsiClass
import com.intellij.psi.PsiTypes
import org.jetbrains.kotlin.kdoc.psi.api.KDoc
import org.jetbrains.kotlin.kdoc.psi.impl.KDocSection
import org.jetbrains.kotlin.lexer.KtTokens
import org.jetbrains.kotlin.psi.KtFile
import org.jetbrains.kotlin.psi.KtFunction
import org.jetbrains.kotlin.psi.psiUtil.forEachDescendantOfType
import org.jetbrains.kotlin.psi.psiUtil.hasActualModifier
import org.jetbrains.kotlin.psi.psiUtil.hasExpectModifier
import org.jetbrains.uast.UAnnotation
import org.jetbrains.uast.UFile
import org.jetbrains.uast.UMethod
import org.jetbrains.uast.toUElementOfType

/**
 * Detector responsible for enforcing @Sampled annotation usage
 *
 * This detector enforces that:
 * - Functions referenced with @sample are annotated with @Sampled - [UNRESOLVED_SAMPLE_LINK]
 * - Functions annotated with @Sampled are referenced with @sample - [OBSOLETE_SAMPLED_ANNOTATION]
 * - Functions annotated with @Sampled are inside a valid samples directory, matching module /
 *   directory structure guidelines - [INVALID_SAMPLES_LOCATION]
 * - There are never multiple functions with the same fully qualified name that could be resolved by
 *   an @sample link - [MULTIPLE_FUNCTIONS_FOUND]
 * - Functions annotated with @Sampled are not expect/actual.
 */
class SampledAnnotationDetector : Detector(), SourceCodeScanner {

    override fun getApplicableUastTypes() = listOf(UFile::class.java)

    override fun createUastHandler(context: JavaContext) =
        object : UElementHandler() {
            /**
             * UAST tree omits `expect` functions (see b/496863565, b/246340708). If we rely solely
             * on UAST's visitDeclaration, we will miss @sample and @Sampled tags in commonMain. By
             * scanning the raw KtFile PSI directly, we guarantee all KDocs and @Sampled functions
             * are evaluated.
             */
            override fun visitFile(node: UFile) {
                val psiFile = node.sourcePsi as? KtFile ?: return
                psiFile.forEachDescendantOfType<KDoc> { kdoc ->
                    KDocSampleLinkHandler(context).handleSampleLink(kdoc)
                }
                psiFile.forEachDescendantOfType<KtFunction> { ktFunction ->
                    SampledAnnotationHandler(context).visitKtFunction(ktFunction)
                }
            }
        }

    override fun checkPartialResults(context: Context, partialResults: PartialResult) {
        val sampleLinks = mutableMapOf<String, MutableList<Location>>()
        val sampledFunctions = mutableMapOf<String, MutableList<Location>>()
        partialResults.maps().forEach { map ->
            map.getMap(SAMPLE_LINK_MAP)?.run {
                iterator().forEach { key ->
                    sampleLinks.getOrPut(key) { mutableListOf() }.add(getLocation(key)!!)
                }
            }

            map.getMap(SAMPLED_FUNCTION_MAP)?.run {
                iterator().forEach { key ->
                    sampledFunctions.getOrPut(key) { mutableListOf() }.add(getLocation(key)!!)
                }
            }
        }

        // Only report errors on the sample module
        // b/559621195: skip jvm variant because partial results from dependencies are missing
        if (context.project.name != "samples" || context.project.buildVariant?.name == "jvm") return

        /**
         * Returns whether this [Location] represents a file that we want to report errors for. We
         * only want to report an error for files in the parent module of this samples module, to
         * avoid reporting the same errors multiple times if multiple sample modules depend on a
         * library that has @sample links.
         */
        fun Location.shouldReport(): Boolean {
            // Path of the parent module that the sample module has samples for
            val sampleParentPath = context.project.dir.parentFile.toPath().toRealPath()
            val locationPath = file.toPath().toRealPath()
            return locationPath.startsWith(sampleParentPath)
        }

        sampleLinks.forEach { (link, locations) ->
            val functionLocations = sampledFunctions[link]
            when {
                functionLocations == null -> {
                    locations.forEach { location ->
                        if (location.shouldReport()) {
                            val incident =
                                Incident(context)
                                    .issue(UNRESOLVED_SAMPLE_LINK)
                                    .location(location)
                                    .message(
                                        "Couldn't find a valid @Sampled function matching $link"
                                    )
                            context.report(incident)
                        }
                    }
                }
                // This probably should never happen, but theoretically there could be multiple
                // samples with the same FQN across separate sample projects, so check here as well.
                functionLocations.size > 1 -> {
                    locations.forEach { location ->
                        if (location.shouldReport()) {
                            val incident =
                                Incident(context)
                                    .issue(MULTIPLE_FUNCTIONS_FOUND)
                                    .location(location)
                                    .message("Found multiple functions matching $link")
                            context.report(incident)
                        }
                    }
                }
            }
        }

        sampledFunctions.forEach { (link, locations) ->
            if (sampleLinks[link] == null) {
                locations.forEach { location ->
                    if (location.shouldReport()) {
                        val incident =
                            Incident(context)
                                .issue(OBSOLETE_SAMPLED_ANNOTATION)
                                .location(location)
                                .message(
                                    "$link is annotated with @$SAMPLED_ANNOTATION, but is not " +
                                        "linked to from a @$SAMPLE_KDOC_ANNOTATION tag."
                                )
                        context.report(incident)
                    }
                }
            }
        }
    }

    companion object {
        // The name of the @sample tag in KDoc
        const val SAMPLE_KDOC_ANNOTATION = "sample"
        // The name of the @Sampled annotation that samples must be annotated with
        const val SAMPLED_ANNOTATION = "Sampled"
        const val SAMPLED_ANNOTATION_FQN = "androidx.annotation.$SAMPLED_ANNOTATION"
        const val UNPREVIEWABLE_ANNOTATION = "Unpreviewable"
        const val UNPREVIEWABLE_ANNOTATION_FQN = "androidx.annotation.$UNPREVIEWABLE_ANNOTATION"
        const val COMPOSABLE_ANNOTATION_FQN = "androidx.compose.runtime.Composable"
        const val PREVIEW_PARAMETER_ANNOTATION_FQN =
            "androidx.compose.ui.tooling.preview.PreviewParameter"
        const val PREVIEW_ANNOTATION_FQN = "androidx.compose.ui.tooling.preview.Preview"
        const val PREVIEW_CONTAINER_FQN = "androidx.compose.ui.tooling.preview.Preview.Container"
        val FORM_FACTOR_PACKAGE_PREFIXES =
            listOf(
                "androidx.wear.compose.",
                "androidx.tv.",
                "androidx.compose.material3.adaptive.",
            )
        // The name of the samples directory inside a project
        const val SAMPLES_DIRECTORY = "samples"

        const val SAMPLE_LINK_MAP = "SampleLinkMap"
        const val SAMPLED_FUNCTION_MAP = "SampledFunctionMap"

        val OBSOLETE_SAMPLED_ANNOTATION =
            Issue.create(
                id = "ObsoleteSampledAnnotation",
                briefDescription = "Obsolete @$SAMPLED_ANNOTATION annotation",
                explanation =
                    "This function is annotated with @$SAMPLED_ANNOTATION, but is not " +
                        "linked to from a @$SAMPLE_KDOC_ANNOTATION tag. Either remove this annotation, " +
                        "or add a valid @$SAMPLE_KDOC_ANNOTATION tag linking to it.",
                category = Category.CORRECTNESS,
                priority = 5,
                severity = Severity.ERROR,
                implementation =
                    Implementation(SampledAnnotationDetector::class.java, Scope.JAVA_FILE_SCOPE),
            )

        val UNRESOLVED_SAMPLE_LINK =
            Issue.create(
                id = "UnresolvedSampleLink",
                briefDescription = "Unresolved @$SAMPLE_KDOC_ANNOTATION annotation",
                explanation =
                    "Couldn't find a valid @Sampled function matching the function " +
                        "specified in the $SAMPLE_KDOC_ANNOTATION link. If there is a function with the " +
                        "same fully qualified name, make sure it is annotated with @Sampled.",
                category = Category.CORRECTNESS,
                priority = 5,
                severity = Severity.ERROR,
                implementation =
                    Implementation(SampledAnnotationDetector::class.java, Scope.JAVA_FILE_SCOPE),
            )

        val MULTIPLE_FUNCTIONS_FOUND =
            Issue.create(
                id = "MultipleSampledFunctions",
                briefDescription = "Multiple matching functions found",
                explanation = "Found multiple functions matching the $SAMPLE_KDOC_ANNOTATION link.",
                category = Category.CORRECTNESS,
                priority = 5,
                severity = Severity.ERROR,
                implementation =
                    Implementation(SampledAnnotationDetector::class.java, Scope.JAVA_FILE_SCOPE),
            )

        val INVALID_SAMPLES_LOCATION =
            Issue.create(
                id = "InvalidSamplesLocation",
                briefDescription = "Invalid samples location",
                explanation =
                    "This function is annotated with @$SAMPLED_ANNOTATION, but is not " +
                        "inside a project/directory named $SAMPLES_DIRECTORY.",
                category = Category.CORRECTNESS,
                priority = 5,
                severity = Severity.ERROR,
                implementation =
                    Implementation(SampledAnnotationDetector::class.java, Scope.JAVA_FILE_SCOPE),
            )

        val EXPECT_ACTUAL_SAMPLE =
            Issue.create(
                id = "ExpectActualSample",
                briefDescription = "@Sampled function cannot be expect/actual",
                explanation =
                    "This @Sampled function is expect/actual, which will break resolution of " +
                        "samples within Dackka.",
                category = Category.CORRECTNESS,
                priority = 5,
                severity = Severity.ERROR,
                implementation =
                    Implementation(SampledAnnotationDetector::class.java, Scope.JAVA_FILE_SCOPE),
            )

        val MISSING_SAMPLE_PREVIEW =
            Issue.create(
                id = "MissingSamplePreview",
                briefDescription = "Previewable @Sampled @Composable is missing @Preview",
                explanation =
                    "This @Sampled @Composable function can be made previewable, so it should " +
                        "be annotated with @Preview (or a form-factor preview annotation) — " +
                        "adding default parameter values or @PreviewParameter if needed — so it " +
                        "can be rendered and visually verified, or annotated with " +
                        "@$UNPREVIEWABLE_ANNOTATION if previewing it does not make sense.",
                category = Category.CORRECTNESS,
                priority = 5,
                severity = Severity.ERROR,
                enabledByDefault = false,
                implementation =
                    Implementation(SampledAnnotationDetector::class.java, Scope.JAVA_FILE_SCOPE),
            )

        val INVALID_PREVIEW_SAMPLE =
            Issue.create(
                id = "InvalidPreviewSample",
                briefDescription = "@Sampled function annotated with @Preview is not previewable",
                explanation =
                    "This @Sampled function is annotated with @Preview, but its signature " +
                        "cannot be invoked as a standalone Compose preview (for example, it is " +
                        "not @Composable, has a receiver, required non-default parameters, " +
                        "generic type parameters, or a non-Unit return type). Remove @Preview " +
                        "or refactor the sample so it can be invoked standalone.",
                category = Category.CORRECTNESS,
                priority = 5,
                severity = Severity.ERROR,
                enabledByDefault = false,
                implementation =
                    Implementation(SampledAnnotationDetector::class.java, Scope.JAVA_FILE_SCOPE),
            )

        val REDUNDANT_UNPREVIEWABLE_SAMPLE =
            Issue.create(
                id = "RedundantUnpreviewableSample",
                briefDescription =
                    "Unnecessary or conflicting @$UNPREVIEWABLE_ANNOTATION annotation",
                explanation =
                    "@$UNPREVIEWABLE_ANNOTATION should only be used on @Sampled @Composable " +
                        "functions that are otherwise eligible for @Preview but would not make " +
                        "sense to preview. Remove @$UNPREVIEWABLE_ANNOTATION if the function is " +
                        "already annotated with @Preview or cannot be a standalone preview due " +
                        "to its structural signature (for example, non-@Composable, local, " +
                        "extension, generic, inline, suspend, or non-Unit return type).",
                category = Category.CORRECTNESS,
                priority = 5,
                severity = Severity.ERROR,
                enabledByDefault = false,
                implementation =
                    Implementation(SampledAnnotationDetector::class.java, Scope.JAVA_FILE_SCOPE),
            )

        val MISSING_PREVIEW_DEVICE =
            Issue.create(
                id = "MissingPreviewDevice",
                briefDescription = "Form-factor @Preview sample is missing a device parameter",
                explanation =
                    "Form-factor-specific @Sampled previews (such as Wear OS, TV, or Adaptive) " +
                        "should specify an explicit `device` parameter on @Preview or use a " +
                        "form-factor multipreview annotation (such as @WearPreviewSmallRound).",
                category = Category.CORRECTNESS,
                priority = 5,
                severity = Severity.ERROR,
                enabledByDefault = false,
                implementation =
                    Implementation(SampledAnnotationDetector::class.java, Scope.JAVA_FILE_SCOPE),
            )
    }
}

/**
 * Handles KDoc with @sample links
 *
 * Checks KDoc in all applicable UDeclarations - this includes classes, functions, fields...
 */
private class KDocSampleLinkHandler(private val context: JavaContext) {
    fun handleSampleLink(kdoc: KDoc) {
        val sections: List<KDocSection> = kdoc.children.mapNotNull { it as? KDocSection }

        // map of a KDocTag (which contains the location used when reporting issues) to the
        // method link specified in @sample
        val sampleTags =
            sections
                .flatMap { section ->
                    section.findTagsByName(SAMPLE_KDOC_ANNOTATION).mapNotNull { sampleTag ->
                        val linkText = sampleTag.getSubjectLink()?.getLinkText()
                        if (linkText == null) {
                            null
                        } else {
                            sampleTag to linkText
                        }
                    }
                }
                .distinct()

        sampleTags.forEach { (docTag, link) ->
            // TODO: handle suppressions (if needed) with LintDriver.isSuppressed
            val mainLintMap = context.getPartialResults(UNRESOLVED_SAMPLE_LINK).map()

            val sampleLinkLintMap =
                mainLintMap.getMap(SAMPLE_LINK_MAP)
                    ?: LintMap().also { mainLintMap.put(SAMPLE_LINK_MAP, it) }

            // This overrides any identical links in the same project - no need to report the
            // same error multiple times in different places, and it is tricky to do so in any case.
            sampleLinkLintMap.put(link, context.getNameLocation(docTag))
        }
    }
}

/** Handles sample functions annotated with @Sampled */
private class SampledAnnotationHandler(private val context: JavaContext) {

    fun visitKtFunction(node: KtFunction) {
        if (
            node.annotationEntries.any {
                it.toUElementOfType<UAnnotation>()?.qualifiedName == SAMPLED_ANNOTATION_FQN
            }
        ) {
            handleSampleCode(node)
        }
    }

    private fun handleSampleCode(node: KtFunction) {
        val currentPath = context.psiFile!!.virtualFile.path

        if (SAMPLES_DIRECTORY !in currentPath) {
            val incident =
                Incident(context)
                    .issue(INVALID_SAMPLES_LOCATION)
                    .location(context.getNameLocation(node))
                    .message(
                        "${node.name} is annotated with @$SAMPLED_ANNOTATION" +
                            ", but is not inside a project/directory named $SAMPLES_DIRECTORY."
                    )
                    .scope(node)
            context.report(incident)
            return
        }

        // The package name of the file we are in
        val parentFqName = (node.containingFile as KtFile).packageFqName.asString()
        // The full name of the current function that will be referenced in a @sample tag
        val fullFqName = "$parentFqName.${node.name}"

        val mainLintMap = context.getPartialResults(UNRESOLVED_SAMPLE_LINK).map()

        val sampledFunctionLintMap =
            mainLintMap.getMap(SAMPLED_FUNCTION_MAP)
                ?: LintMap().also { mainLintMap.put(SAMPLED_FUNCTION_MAP, it) }

        val location = context.getNameLocation(node)

        if (sampledFunctionLintMap.getLocation(fullFqName) != null) {
            val incident =
                Incident(context)
                    .issue(MULTIPLE_FUNCTIONS_FOUND)
                    .location(location)
                    .message("Found multiple functions matching $fullFqName")
            context.report(incident)
        }

        sampledFunctionLintMap.put(fullFqName, location)

        if (node.hasActualModifier() || node.hasExpectModifier()) {
            val incident =
                Incident(context)
                    .issue(EXPECT_ACTUAL_SAMPLE)
                    .location(location)
                    .message("${node.name} cannot be expect/actual @Sampled function")
            context.report(incident)
        }

        checkComposePreviewAnnotations(node, parentFqName, location)
    }

    private fun checkComposePreviewAnnotations(
        node: KtFunction,
        packageName: String,
        location: Location,
    ) {
        if (
            !context.isEnabled(MISSING_SAMPLE_PREVIEW) &&
                !context.isEnabled(INVALID_PREVIEW_SAMPLE) &&
                !context.isEnabled(REDUNDANT_UNPREVIEWABLE_SAMPLE) &&
                !context.isEnabled(MISSING_PREVIEW_DEVICE)
        ) {
            return
        }

        val annotations =
            node.annotationEntries.mapNotNull { entry ->
                entry.toUElementOfType<UAnnotation>()?.let { entry to it }
            }

        val isComposable = annotations.any { (_, u) ->
            u.qualifiedName == COMPOSABLE_ANNOTATION_FQN
        }
        val unpreviewableEntry = annotations.firstOrNull { (_, u) ->
            u.qualifiedName == UNPREVIEWABLE_ANNOTATION_FQN
        }
        val previewEntries = annotations.mapNotNull { (entry, u) ->
            inspectPreviewAnnotation(u)?.let { hasExplicitDevice -> entry to hasExplicitDevice }
        }

        val hasPreview = previewEntries.isNotEmpty()

        val structuralReasons = collectStructuralNonPreviewableReasons(node, isComposable)
        val paramReasons by
            lazy(LazyThreadSafetyMode.NONE) { collectParameterNonPreviewableReasons(node) }
        val requiresPreviewOrUnpreviewable = structuralReasons.isEmpty()

        if (hasPreview) {
            val allNonPreviewableReasons = structuralReasons + paramReasons
            val isValidPreviewSignature = allNonPreviewableReasons.isEmpty()
            if (!isValidPreviewSignature) {
                val reasonsText = allNonPreviewableReasons.joinToString(", ")
                val removePreviewFix =
                    if (previewEntries.size == 1) {
                        LintFix.create()
                            .name("Remove @Preview")
                            .replace()
                            .range(context.getLocation(previewEntries.single().first))
                            .with("")
                            .reformat(true)
                            .build()
                    } else {
                        LintFix.create()
                            .name("Remove @Preview annotations")
                            .composite(
                                *previewEntries
                                    .map { (entry, _) ->
                                        LintFix.create()
                                            .replace()
                                            .range(context.getLocation(entry))
                                            .with("")
                                            .reformat(true)
                                            .build()
                                    }
                                    .toTypedArray()
                            )
                    }
                context.report(
                    Incident(context)
                        .issue(INVALID_PREVIEW_SAMPLE)
                        .location(location)
                        .message(
                            "${node.name} is annotated with @Preview, but cannot be invoked as a " +
                                "standalone preview because it $reasonsText."
                        )
                        .fix(removePreviewFix)
                        .scope(node)
                )
            } else if (FORM_FACTOR_PACKAGE_PREFIXES.any { packageName.startsWith(it) }) {
                previewEntries
                    .filter { (_, hasExplicitDevice) -> !hasExplicitDevice }
                    .forEach { (entry, _) ->
                        context.report(
                            Incident(context)
                                .issue(MISSING_PREVIEW_DEVICE)
                                .location(context.getLocation(entry))
                                .message(
                                    "${node.name} is in $packageName and annotated with @Preview, " +
                                        "but does not specify a device parameter (or use a " +
                                        "form-factor preview annotation)."
                                )
                                .scope(entry)
                        )
                    }
            }
        }

        if (unpreviewableEntry != null) {
            val unpreviewableLocation = context.getLocation(unpreviewableEntry.first)
            val removeUnpreviewableFix =
                LintFix.create()
                    .name("Remove @$UNPREVIEWABLE_ANNOTATION")
                    .replace()
                    .range(unpreviewableLocation)
                    .with("")
                    .reformat(true)
                    .build()
            if (hasPreview) {
                context.report(
                    Incident(context)
                        .issue(REDUNDANT_UNPREVIEWABLE_SAMPLE)
                        .location(unpreviewableLocation)
                        .message(
                            "${node.name} is annotated with both @Preview and " +
                                "@$UNPREVIEWABLE_ANNOTATION."
                        )
                        .fix(removeUnpreviewableFix)
                        .scope(node)
                )
            } else if (!requiresPreviewOrUnpreviewable) {
                val reasonsText = structuralReasons.joinToString(", ")
                context.report(
                    Incident(context)
                        .issue(REDUNDANT_UNPREVIEWABLE_SAMPLE)
                        .location(unpreviewableLocation)
                        .message(
                            "${node.name} is annotated with @$UNPREVIEWABLE_ANNOTATION, which is " +
                                "unnecessary because it cannot be invoked as a standalone " +
                                "preview ($reasonsText)."
                        )
                        .fix(removeUnpreviewableFix)
                        .scope(node)
                )
            }
        }

        if (requiresPreviewOrUnpreviewable && !hasPreview && unpreviewableEntry == null) {
            val addUnpreviewableFix =
                LintFix.create()
                    .name("Annotate with @$UNPREVIEWABLE_ANNOTATION")
                    .annotate(UNPREVIEWABLE_ANNOTATION_FQN, context, node)
                    .build()
            val (message, fix) =
                if (paramReasons.isNotEmpty()) {
                    "${node.name} is a @Sampled @Composable function, but is missing @Preview " +
                        "(add default parameter values or @PreviewParameter to make it " +
                        "previewable, or annotate with @$UNPREVIEWABLE_ANNOTATION if previewing " +
                        "it does not make sense)." to addUnpreviewableFix
                } else {
                    val addPreviewFix =
                        LintFix.create()
                            .name("Annotate with @Preview")
                            .annotate(PREVIEW_ANNOTATION_FQN, context, node)
                            .build()
                    "${node.name} looks like a previewable @Sampled @Composable function, but " +
                        "is missing @Preview (or @$UNPREVIEWABLE_ANNOTATION if previewing it " +
                        "does not make sense)." to
                        LintFix.create().alternatives(addPreviewFix, addUnpreviewableFix)
                }
            context.report(
                Incident(context)
                    .issue(MISSING_SAMPLE_PREVIEW)
                    .location(location)
                    .message(message)
                    .fix(fix)
                    .scope(node)
            )
        }
    }

    private fun collectStructuralNonPreviewableReasons(
        node: KtFunction,
        isComposable: Boolean,
    ): List<String> {
        val reasons = mutableListOf<String>()
        if (!isComposable) {
            reasons += "is not @Composable"
        }
        if (node.isLocal) {
            reasons += "is a local function"
        }
        if (node.receiverTypeReference != null) {
            reasons += "has a receiver type"
        }
        if (node.typeParameters.isNotEmpty()) {
            reasons += "has generic type parameters"
        }
        if (node.hasModifier(KtTokens.INLINE_KEYWORD)) {
            reasons += "is inline"
        }
        if (node.hasModifier(KtTokens.SUSPEND_KEYWORD)) {
            reasons += "is suspend"
        }

        val uMethod = node.toUElementOfType<UMethod>()
        val returnType = uMethod?.returnType
        val hasNonUnitReturnType =
            if (returnType != null) {
                returnType != PsiTypes.voidType() &&
                    returnType.canonicalText != "kotlin.Unit" &&
                    returnType.canonicalText != "void"
            } else {
                val typeText = node.typeReference?.text?.trim()
                typeText != null && typeText != "Unit" && typeText != "kotlin.Unit"
            }
        if (hasNonUnitReturnType) {
            reasons += "has a non-Unit return type"
        }
        return reasons
    }

    private fun collectParameterNonPreviewableReasons(node: KtFunction): List<String> {
        val reasons = mutableListOf<String>()
        var previewParameterCount = 0
        var hasRequiredNonDefaultParam = false
        var hasVarargParam = false
        for (param in node.valueParameters) {
            val hasPreviewParam =
                param.annotationEntries.any {
                    it.toUElementOfType<UAnnotation>()?.qualifiedName ==
                        PREVIEW_PARAMETER_ANNOTATION_FQN
                }
            if (hasPreviewParam) {
                previewParameterCount++
            }
            if (param.isVarArg) {
                hasVarargParam = true
            } else if (!param.hasDefaultValue() && !hasPreviewParam) {
                hasRequiredNonDefaultParam = true
            }
        }
        if (hasRequiredNonDefaultParam) {
            reasons += "has required parameters without default values or @PreviewParameter"
        }
        if (hasVarargParam) {
            reasons += "has vararg parameters"
        }
        if (previewParameterCount > 1) {
            reasons += "has more than one @PreviewParameter"
        }
        return reasons
    }

    /**
     * Returns `null` if [annotation] is not a `@Preview` annotation (directly or via
     * meta-annotations), `true` if all resolved `@Preview` annotations specify a non-blank `device`
     * parameter, or `false` otherwise.
     */
    private fun inspectPreviewAnnotation(annotation: UAnnotation): Boolean? {
        val fqn = annotation.qualifiedName ?: return null
        if (fqn == PREVIEW_ANNOTATION_FQN) {
            val deviceAttr = annotation.findDeclaredAttributeValue("device")
            val deviceValue = deviceAttr?.let {
                ConstantEvaluator.evaluateString(context, it, false)
            }
            return !deviceValue.isNullOrBlank()
        }
        val annotationClass = annotation.resolve() ?: return null
        return inspectPreviewMetaAnnotations(annotationClass, mutableSetOf(fqn))
    }

    /**
     * Resolves multipreview and form-factor meta-annotations annotated with `@Preview` (such as
     * `@WearPreviewDevices`, `@WearPreviewSmallRound`, or `@PreviewScreenSizes`).
     */
    private fun inspectPreviewMetaAnnotations(
        annotationClass: PsiClass,
        visited: MutableSet<String>,
    ): Boolean? {
        var foundPreview = false
        var allHaveDevice = true

        fun inspectPsiAnnotation(psiAnnotation: PsiAnnotation) {
            val fqn = psiAnnotation.qualifiedName ?: return
            when {
                fqn == PREVIEW_ANNOTATION_FQN -> {
                    foundPreview = true
                    val deviceAttr = psiAnnotation.findDeclaredAttributeValue("device")
                    val deviceValue = deviceAttr?.let {
                        ConstantEvaluator.evaluateString(context, it, false)
                    }
                    if (deviceValue.isNullOrBlank()) {
                        allHaveDevice = false
                    }
                }
                fqn == PREVIEW_CONTAINER_FQN -> {
                    val value = psiAnnotation.findDeclaredAttributeValue("value")
                    if (value is PsiArrayInitializerMemberValue) {
                        value.initializers.filterIsInstance<PsiAnnotation>().forEach {
                            inspectPsiAnnotation(it)
                        }
                    } else if (value is PsiAnnotation) {
                        inspectPsiAnnotation(value)
                    }
                }
                visited.add(fqn) -> {
                    val metaClass = psiAnnotation.resolveAnnotationType() ?: return
                    val nestedHasDevice = inspectPreviewMetaAnnotations(metaClass, visited)
                    if (nestedHasDevice != null) {
                        foundPreview = true
                        if (!nestedHasDevice) {
                            allHaveDevice = false
                        }
                    }
                }
            }
        }

        annotationClass.annotations.forEach { inspectPsiAnnotation(it) }
        return if (foundPreview) allHaveDevice else null
    }
}
