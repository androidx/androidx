package androidx.compose.foundation.text.modifiers

import android.content.Context
import android.os.Build
import androidx.annotation.RequiresApi
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.ComposeFoundationFlags
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.text.TEST_LOCALE_LIST
import androidx.compose.foundation.text.selection.SelectionRegistrarImpl
import androidx.compose.foundation.text.selection.fetchTextLayoutResult
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.movableContentOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Canvas as GraphicsCanvas
import androidx.compose.ui.graphics.ClipOp
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.ContentDrawScope
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.LookaheadScope
import androidx.compose.ui.layout.layout
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.Bullet
import androidx.compose.ui.text.DrawAnnotation
import androidx.compose.ui.text.Placeholder
import androidx.compose.ui.text.PlaceholderVerticalAlign
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.createFontFamilyResolver
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.sp
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.filters.MediumTest
import androidx.test.filters.SdkSuppress
import androidx.test.platform.app.InstrumentationRegistry
import com.google.common.truth.Truth
import java.util.concurrent.atomic.AtomicInteger
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotEquals
import kotlin.test.assertTrue
import kotlin.test.fail
import org.junit.After
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@OptIn(ExperimentalFoundationApi::class)
@MediumTest
@RunWith(AndroidJUnit4::class)
class TextAnnotatedStringNodeTest {
    @get:Rule val rule = createComposeRule()
    val context: Context = InstrumentationRegistry.getInstrumentation().context
    private var originalLookaheadFlag: Boolean = false

    @Before
    fun setUp() {
        originalLookaheadFlag = ComposeFoundationFlags.isTextLookaheadOptimizationEnabled
        ComposeFoundationFlags.isTextLookaheadOptimizationEnabled = true
    }

    @After
    fun tearDown() {
        ComposeFoundationFlags.isTextLookaheadOptimizationEnabled = originalLookaheadFlag
    }

    // TextAnnotatedStringNode.updateText ignores DrawAnnotation-only changes so animating or
    // toggling draw annotations only invalidates draw without re-measuring text. Verify that
    // filtering out DrawAnnotations when comparing annotations does not mask changes to other
    // layout-affecting annotations (such as Bullet) present on the same AnnotatedString.
    @Test
    fun updateText_whenBulletAnnotationChangesWithDrawAnnotationPresent_invalidatesLayout() {
        val noopDraw =
            object : DrawAnnotation() {
                override fun equals(other: Any?): Boolean = this === other

                override fun hashCode(): Int = 0
            }
        val first = buildAnnotatedString {
            append("Item")
            addBullet(Bullet.Default.copy(width = 4.sp), 0, length)
            addDrawAnnotation(noopDraw, 0, length)
        }
        val second = buildAnnotatedString {
            append("Item")
            addBullet(Bullet.Default.copy(width = 20.sp), 0, length)
            addDrawAnnotation(noopDraw, 0, length)
        }

        val subject =
            TextAnnotatedStringNode(
                first,
                TextStyle.Default,
                createFontFamilyResolver(context),
                TEST_LOCALE_LIST,
            )

        assertTrue(
            subject.updateText(second),
            "Filtering out DrawAnnotations in updateText must not ignore changes to layout-affecting Bullet annotations on the same AnnotatedString",
        )
    }

    @Test
    fun updateText_whenOnlyDrawAnnotationChanges_invalidatesDrawWithoutRemeasuring() {
        val drawACount = AtomicInteger(0)
        val drawBCount = AtomicInteger(0)
        val outerDrawCount = AtomicInteger(0)
        val textLayoutCount = AtomicInteger(0)
        val layoutPassCount = AtomicInteger(0)

        val drawA = DrawAnnotation(drawBehind = { drawACount.incrementAndGet() })
        val drawB = DrawAnnotation(drawBehind = { drawBCount.incrementAndGet() })

        val plain = AnnotatedString("Hello world")
        val withDrawA = buildAnnotatedString {
            append("Hello ")
            addDrawAnnotation(drawA, 6, 11)
            append("world")
        }
        val withDrawB = buildAnnotatedString {
            append("Hello ")
            addDrawAnnotation(drawB, 6, 11)
            append("world")
        }

        val node =
            TextAnnotatedStringNode(
                plain,
                TextStyle.Default,
                createFontFamilyResolver(context),
                TEST_LOCALE_LIST,
            )
        assertTrue(
            node.updateDraw(null, TextStyle.Default, withDrawA),
            "Adding a DrawAnnotation must report a draw-affecting change",
        )
        assertFalse(
            node.updateText(withDrawA),
            "Adding a DrawAnnotation as the sole annotation must not report a layout-affecting text change",
        )
        assertTrue(
            node.updateDraw(null, TextStyle.Default, withDrawB),
            "Replacing a DrawAnnotation must report a draw-affecting change",
        )
        assertFalse(
            node.updateText(withDrawB),
            "Replacing a DrawAnnotation must not report a layout-affecting text change",
        )
        assertFalse(
            node.updateDraw(null, TextStyle.Default, withDrawB),
            "Repeating the same DrawAnnotation must not report a draw-affecting change",
        )
        assertTrue(
            node.updateDraw(null, TextStyle.Default, plain),
            "Removing a DrawAnnotation must report a draw-affecting change",
        )
        assertFalse(
            node.updateText(plain),
            "Removing a DrawAnnotation must not report a layout-affecting text change",
        )

        var currentText by mutableStateOf(plain)
        rule.setContent {
            BasicText(
                text = currentText,
                onTextLayout = { textLayoutCount.incrementAndGet() },
                modifier =
                    Modifier.layout { measurable, constraints ->
                            layoutPassCount.incrementAndGet()
                            val placeable = measurable.measure(constraints)
                            layout(placeable.width, placeable.height) { placeable.place(0, 0) }
                        }
                        .drawBehind { outerDrawCount.incrementAndGet() },
            )
        }

        rule.runOnIdle {
            assertEquals(1, textLayoutCount.get())
            assertEquals(1, layoutPassCount.get())
            assertEquals(0, drawACount.get())
            assertEquals(0, drawBCount.get())
            currentText = withDrawA
        }

        var drawAAfterFirst = 0
        rule.runOnIdle {
            assertEquals(1, textLayoutCount.get())
            assertEquals(1, layoutPassCount.get())
            drawAAfterFirst = drawACount.get()
            Truth.assertThat(drawAAfterFirst).isGreaterThan(0)
            assertEquals(0, drawBCount.get())
            currentText = withDrawB
        }

        var drawBAfterSecond = 0
        var outerDrawBeforeRemoval = 0
        rule.runOnIdle {
            assertEquals(1, textLayoutCount.get())
            assertEquals(1, layoutPassCount.get())
            assertEquals(drawAAfterFirst, drawACount.get())
            drawBAfterSecond = drawBCount.get()
            Truth.assertThat(drawBAfterSecond).isGreaterThan(0)
            outerDrawBeforeRemoval = outerDrawCount.get()
            currentText = plain
        }

        rule.runOnIdle {
            assertEquals(1, textLayoutCount.get())
            assertEquals(1, layoutPassCount.get())
            assertEquals(drawAAfterFirst, drawACount.get())
            assertEquals(drawBAfterSecond, drawBCount.get())
            Truth.assertThat(outerDrawCount.get()).isGreaterThan(outerDrawBeforeRemoval)
        }
    }

    @Test
    fun draw_whenNotAttached_doesNotCrash() {
        val subject =
            TextAnnotatedStringNode(
                AnnotatedString("text"),
                TextStyle.Default,
                createFontFamilyResolver(context),
                TEST_LOCALE_LIST,
            )
        rule.setContent {
            Canvas(Modifier.fillMaxSize()) {
                val contentDrawScope =
                    object : ContentDrawScope, DrawScope by this {
                        override fun drawContent() {
                            fail("Not used")
                        }
                    }
                        as ContentDrawScope
                with(subject) { contentDrawScope.draw() }
            }
        }
        rule.waitForIdle()
    }

    @Test
    fun exceedsMaxConstraintSize_doesNotCrash() {
        rule.setContent {
            val state = rememberScrollState()
            Column(Modifier.verticalScroll(state)) {
                BasicText(
                    text = AnnotatedString("text\n".repeat(10_000)),
                    style = TextStyle(fontSize = 50.sp),
                )
            }
        }
    }

    @Test
    fun movableContent_updateOnDetach_textIsUpdated() {
        var flag by mutableStateOf(false)

        rule.setContent {
            val content = remember {
                movableContentOf {
                    BoxWithConstraints {
                        BasicText(
                            text = AnnotatedString(if (!flag) "" else "LOADED"),
                            modifier = Modifier.testTag("target"),
                        )
                    }
                }
            }

            key(flag) { content() }
        }

        val textLayout1 = rule.onNodeWithTag("target").fetchTextLayoutResult()
        assertEquals(0, textLayout1.size.width)

        flag = true

        val textLayout2 = rule.onNodeWithTag("target").fetchTextLayoutResult()
        assertNotEquals(0, textLayout2.size.width)
    }

    @Test
    fun setTextSubstitution_invalidatesDraw() {
        val drawCount = AtomicInteger(0)

        val subject =
            TextAnnotatedStringElement(
                AnnotatedString("til"),
                TextStyle.Default,
                createFontFamilyResolver(context),
                TEST_LOCALE_LIST,
            )

        val modifier =
            Modifier.fillMaxSize().drawBehind {
                drawRect(Color.Magenta, size = Size(100f, 100f))
                drawCount.incrementAndGet()
            } then subject

        rule.setContent { Box(modifier) }
        val initialCount = drawCount.get()
        rule.runOnIdle { Truth.assertThat(initialCount).isGreaterThan(0) }

        val node = rule.onNodeWithText("til").fetchSemanticsNode()
        rule.runOnIdle {
            val _ =
                node.config[SemanticsActions.SetTextSubstitution]
                    .action
                    ?.invoke(AnnotatedString("T"))
            node.config[SemanticsActions.ShowTextSubstitution].action?.invoke(true)
        }
        rule.runOnIdle { Truth.assertThat(drawCount.get()).isGreaterThan(initialCount) }
    }

    @Test
    fun setTextSubstitution_setsSemantics() {

        val subject =
            TextAnnotatedStringElement(
                AnnotatedString("til"),
                TextStyle.Default,
                createFontFamilyResolver(context),
                TEST_LOCALE_LIST,
            )

        rule.setContent { Box(Modifier.fillMaxSize() then subject) }

        val node = rule.onNodeWithText("til").fetchSemanticsNode()

        rule.runOnIdle {
            val _ =
                node.config[SemanticsActions.SetTextSubstitution]
                    .action
                    ?.invoke(AnnotatedString("T"))
            node.config[SemanticsActions.ShowTextSubstitution].action?.invoke(true)
        }
        val replacedNode = rule.onNodeWithText("til").fetchSemanticsNode()
        rule.runOnIdle {
            Truth.assertThat(replacedNode.config[SemanticsProperties.TextSubstitution].text)
                .isEqualTo("T")
        }
    }

    @Test
    fun getTextLayoutResult_whenShowingTextSubstitution_returnsSubstitutedTextLayout() {
        val originalText = "Bonjour"
        val substitutedText = "Hello World"
        val subject =
            TextAnnotatedStringElement(
                AnnotatedString(originalText),
                TextStyle.Default,
                createFontFamilyResolver(context),
                TEST_LOCALE_LIST,
            )

        rule.setContent { Box(Modifier.fillMaxSize().testTag("textNode") then subject) }

        val initialLayout = rule.onNodeWithTag("textNode").fetchTextLayoutResult()
        Truth.assertThat(initialLayout.layoutInput.text.text).isEqualTo(originalText)

        val node = rule.onNodeWithTag("textNode").fetchSemanticsNode()
        rule.runOnIdle {
            val _ =
                node.config[SemanticsActions.SetTextSubstitution]
                    .action
                    ?.invoke(AnnotatedString(substitutedText))
            node.config[SemanticsActions.ShowTextSubstitution].action?.invoke(true)
        }

        val substitutedLayout = rule.onNodeWithTag("textNode").fetchTextLayoutResult()
        Truth.assertThat(substitutedLayout.layoutInput.text.text).isEqualTo(substitutedText)

        rule.runOnIdle { node.config[SemanticsActions.ShowTextSubstitution].action?.invoke(false) }

        val restoredLayout = rule.onNodeWithTag("textNode").fetchTextLayoutResult()
        Truth.assertThat(restoredLayout.layoutInput.text.text).isEqualTo(originalText)
    }

    @Test
    fun measure_inLookaheadScope_avoidsTextRelayoutOnApproachFrames() {
        var onTextLayoutCount = 0
        var capturedLayoutResult: TextLayoutResult? = null
        val subject =
            TextAnnotatedStringElement(
                AnnotatedString("Lorem ipsum dolor sit amet, consectetur adipiscing elit."),
                TextStyle.Default.copy(fontSize = 20.sp),
                createFontFamilyResolver(context),
                TEST_LOCALE_LIST,
                onTextLayout = {
                    onTextLayoutCount++
                    capturedLayoutResult = it
                },
            )
        var approachWidth by mutableStateOf(100)

        rule.setContent {
            LookaheadScope {
                Box(
                    modifier =
                        Modifier.layout { measurable, _ ->
                                val placeable =
                                    if (isLookingAhead) {
                                        measurable.measure(
                                            Constraints(maxWidth = 1000, maxHeight = 1000)
                                        )
                                    } else {
                                        measurable.measure(Constraints.fixed(approachWidth, 100))
                                    }
                                layout(placeable.width, placeable.height) { placeable.place(0, 0) }
                            }
                            .then(subject)
                )
            }
        }
        rule.waitForIdle()

        Truth.assertThat(onTextLayoutCount).isEqualTo(1)
        val initialSize = capturedLayoutResult?.size
        Truth.assertThat(initialSize).isNotNull()
        Truth.assertThat(initialSize!!.width).isGreaterThan(200)

        approachWidth = 150
        rule.waitForIdle()
        approachWidth = 200
        rule.waitForIdle()

        Truth.assertThat(onTextLayoutCount).isEqualTo(1)
        Truth.assertThat(capturedLayoutResult?.size).isEqualTo(initialSize)
    }

    @Test
    fun measure_inLookaheadScope_lookaheadRemeasureDuringTransition_preservesSelectionTransition() {
        val selectableId = 1L
        val selectionRegistrar = SelectionRegistrarImpl()
        var selectableChangeCount = 0
        var positionChangeCount = 0
        selectionRegistrar.onSelectableChangeCallback = {
            if (it == selectableId) selectableChangeCount++
        }
        selectionRegistrar.onPositionChangeCallback = {
            if (it == selectableId) positionChangeCount++
        }
        val selectionController = SelectionController(selectableId, selectionRegistrar, Color.Blue)
        selectionController.onPlaced()
        val selectable = selectionRegistrar.selectableMap[selectableId]!!

        val fontFamilyResolver = createFontFamilyResolver(context)
        val selectableSubject =
            TextAnnotatedStringElement(
                AnnotatedString("Selectable text"),
                TextStyle.Default.copy(fontSize = 20.sp),
                fontFamilyResolver,
                TEST_LOCALE_LIST,
                selectionController = selectionController,
            )
        var nonSelectableLayoutCount = 0
        val nonSelectableSubject =
            TextAnnotatedStringElement(
                AnnotatedString("Non-selectable text"),
                TextStyle.Default.copy(fontSize = 20.sp),
                fontFamilyResolver,
                TEST_LOCALE_LIST,
                onTextLayout = { nonSelectableLayoutCount++ },
            )

        var lookaheadWidth by mutableStateOf(300)
        var approachWidth by mutableStateOf(300)
        var initialCoordinates: LayoutCoordinates? = null

        rule.setContent {
            LookaheadScope {
                Column {
                    Box(
                        modifier =
                            Modifier.onGloballyPositioned {
                                    if (initialCoordinates == null) {
                                        initialCoordinates = it
                                        selectionController.updateLayoutCoordinates(it)
                                    }
                                }
                                .layout { measurable, _ ->
                                    val width =
                                        if (isLookingAhead) lookaheadWidth else approachWidth
                                    val placeable =
                                        measurable.measure(Constraints.fixed(width, 100))
                                    layout(placeable.width, placeable.height) {
                                        placeable.place(0, 0)
                                    }
                                }
                                .then(selectableSubject)
                    )
                    Box(
                        modifier =
                            Modifier.layout { measurable, _ ->
                                    val width =
                                        if (isLookingAhead) lookaheadWidth else approachWidth
                                    val placeable =
                                        measurable.measure(Constraints.fixed(width, 100))
                                    layout(placeable.width, placeable.height) {
                                        placeable.place(0, 0)
                                    }
                                }
                                .then(nonSelectableSubject)
                    )
                }
            }
        }
        rule.waitForIdle()

        Truth.assertThat(selectable.getLayoutCoordinates()).isNotNull()
        Truth.assertThat(nonSelectableLayoutCount).isEqualTo(1)
        selectableChangeCount = 0
        positionChangeCount = 0

        approachWidth = 200
        rule.waitForIdle()
        Truth.assertThat(selectableChangeCount).isEqualTo(1)
        Truth.assertThat(positionChangeCount).isEqualTo(0)
        Truth.assertThat(selectable.getLayoutCoordinates()).isNull()

        lookaheadWidth = 400
        rule.waitForIdle()
        Truth.assertThat(positionChangeCount).isEqualTo(0)
        Truth.assertThat(selectableChangeCount).isEqualTo(1)
        Truth.assertThat(selectable.getLayoutCoordinates()).isNull()
        Truth.assertThat(nonSelectableLayoutCount).isEqualTo(2)

        approachWidth = 400
        rule.waitForIdle()
        Truth.assertThat(positionChangeCount).isEqualTo(1)
        Truth.assertThat(selectableChangeCount).isEqualTo(1)
        Truth.assertThat(selectable.getLayoutCoordinates()).isNotNull()
    }

    @Test
    @SdkSuppress(minSdkVersion = Build.VERSION_CODES.O)
    fun measure_inLookaheadScope_alignsTextCenterOnApproachFrames() {
        runTestForAlignment(TextAlign.Center, LayoutDirection.Ltr, 80f, 120f)
    }

    @Test
    @SdkSuppress(minSdkVersion = Build.VERSION_CODES.O)
    fun measure_inLookaheadScope_alignsTextRightOnApproachFrames() {
        runTestForAlignment(TextAlign.Right, LayoutDirection.Ltr, 150f, 200f)
    }

    @Test
    @SdkSuppress(minSdkVersion = Build.VERSION_CODES.O)
    fun measure_inLookaheadScope_alignsTextLeftOnApproachFrames() {
        runTestForAlignment(TextAlign.Left, LayoutDirection.Ltr, 0f, 50f)
    }

    @Test
    @SdkSuppress(minSdkVersion = Build.VERSION_CODES.O)
    fun measure_inLookaheadScope_alignsTextStartRtlOnApproachFrames() {
        runTestForAlignment(TextAlign.Start, LayoutDirection.Rtl, 150f, 200f)
    }

    @Test
    @SdkSuppress(minSdkVersion = Build.VERSION_CODES.O)
    fun measure_inLookaheadScope_alignsTextEndRtlOnApproachFrames() {
        runTestForAlignment(TextAlign.End, LayoutDirection.Rtl, 0f, 50f)
    }

    @Test
    @SdkSuppress(minSdkVersion = Build.VERSION_CODES.O)
    fun measure_inLookaheadScope_alignsTextUnspecifiedRtlOnApproachFrames() {
        runTestForAlignment(null, LayoutDirection.Rtl, 150f, 200f)
    }

    @Test
    @SdkSuppress(minSdkVersion = Build.VERSION_CODES.O)
    fun measure_inLookaheadScope_alignsTextUnspecifiedLtrOnApproachFrames() {
        runTestForAlignment(null, LayoutDirection.Ltr, 0f, 50f)
    }

    @Test
    fun measure_inLookaheadScope_emptyPlaceholders_reusesPlaceholderRectsListOnApproachFrames() {
        var capturedLayoutResult: TextLayoutResult? = null
        val capturedPlaceholderLists = mutableListOf<List<Rect?>>()
        val subject =
            TextAnnotatedStringElement(
                AnnotatedString("Hello"),
                TextStyle.Default.copy(fontSize = 20.sp, textAlign = TextAlign.Center),
                createFontFamilyResolver(context),
                TEST_LOCALE_LIST,
                onTextLayout = { capturedLayoutResult = it },
                onPlaceholderLayout = { capturedPlaceholderLists.add(it) },
            )
        var approachWidth by mutableStateOf(300)

        rule.setContent {
            CompositionLocalProvider(LocalDensity provides Density(1f)) {
                LookaheadScope {
                    Box(
                        modifier =
                            Modifier.layout { measurable, _ ->
                                    val width = if (isLookingAhead) 100 else approachWidth
                                    val placeable = measurable.measure(Constraints.fixed(width, 50))
                                    layout(placeable.width, placeable.height) {
                                        placeable.place(0, 0)
                                    }
                                }
                                .then(subject)
                    )
                }
            }
        }
        rule.waitForIdle()

        approachWidth = 340
        rule.waitForIdle()

        Truth.assertThat(capturedLayoutResult).isNotNull()
        val expectedList = capturedLayoutResult!!.placeholderRects
        Truth.assertThat(expectedList).isEmpty()
        Truth.assertThat(capturedPlaceholderLists).hasSize(3)
        for (list in capturedPlaceholderLists) {
            Truth.assertThat(list).isSameInstanceAs(expectedList)
        }
    }

    @Test
    fun measure_inLookaheadScope_withPlaceholders_reusesRawRectsAndOffsetsChildPlacement() {
        var capturedLayoutResult: TextLayoutResult? = null
        val capturedPlaceholderLists = mutableListOf<List<Rect?>>()
        var approachWidth by mutableStateOf(300)
        var outerLeft = -1f
        var innerChildLeft = -1f
        val twoPlaceholdersText = AnnotatedString("\uFFFC" + "X".repeat(30) + "\uFFFC")
        val twoPlaceholders =
            listOf(
                AnnotatedString.Range(
                    Placeholder(20.sp, 20.sp, PlaceholderVerticalAlign.Center),
                    0,
                    1,
                ),
                AnnotatedString.Range(
                    Placeholder(20.sp, 20.sp, PlaceholderVerticalAlign.Center),
                    31,
                    32,
                ),
            )
        val fontFamilyResolver = createFontFamilyResolver(context)

        rule.setContent {
            CompositionLocalProvider(LocalDensity provides Density(1f)) {
                LookaheadScope {
                    Box(
                        modifier =
                            Modifier.onGloballyPositioned { outerLeft = it.positionInRoot().x }
                                .layout { measurable, _ ->
                                    val width = if (isLookingAhead) 100 else approachWidth
                                    val placeable = measurable.measure(Constraints.fixed(width, 50))
                                    layout(placeable.width, placeable.height) {
                                        placeable.place(0, 0)
                                    }
                                }
                                .then(
                                    TextAnnotatedStringElement(
                                        text = twoPlaceholdersText,
                                        style =
                                            TextStyle.Default.copy(
                                                fontSize = 20.sp,
                                                textAlign = TextAlign.Center,
                                            ),
                                        fontFamilyResolver = fontFamilyResolver,
                                        defaultLocaleList = TEST_LOCALE_LIST,
                                        onTextLayout = { capturedLayoutResult = it },
                                        overflow = TextOverflow.Ellipsis,
                                        softWrap = false,
                                        maxLines = 1,
                                        placeholders = twoPlaceholders,
                                        onPlaceholderLayout = { capturedPlaceholderLists.add(it) },
                                    )
                                )
                    ) {
                        Box(
                            modifier =
                                Modifier.onGloballyPositioned {
                                    innerChildLeft = it.positionInRoot().x
                                }
                        )
                    }
                }
            }
        }
        rule.waitForIdle()

        Truth.assertThat(capturedLayoutResult).isNotNull()
        val baseRects = capturedLayoutResult!!.placeholderRects
        Truth.assertThat(baseRects).hasSize(2)
        Truth.assertThat(baseRects[0]).isNotNull()
        Truth.assertThat(baseRects[1]).isNull()
        val expectedOffsetX1 = (300 - capturedLayoutResult!!.size.width) / 2f
        Truth.assertThat(innerChildLeft - outerLeft).isEqualTo(expectedOffsetX1)

        approachWidth = 340
        rule.waitForIdle()

        // onPlaceholderLayout always forwards the raw placeholderRects list (zero copies/allocs)
        // while placeable.place(offsetInt, 0) shifts children inside InnerNodeCoordinator.
        Truth.assertThat(capturedPlaceholderLists).hasSize(3)
        for (list in capturedPlaceholderLists) {
            Truth.assertThat(list).isSameInstanceAs(baseRects)
        }
        val expectedOffsetX2 = (340 - capturedLayoutResult!!.size.width) / 2f
        Truth.assertThat(innerChildLeft - outerLeft).isEqualTo(expectedOffsetX2)
    }

    @RequiresApi(Build.VERSION_CODES.O)
    private fun runTestForAlignment(
        textAlign: TextAlign?,
        layoutDirection: LayoutDirection,
        expectedMin: Float,
        expectedMax: Float,
    ) {
        rule.assertLookaheadAlignment(textAlign, layoutDirection, expectedMin, expectedMax) { style
            ->
            TextAnnotatedStringElement(
                AnnotatedString("I"),
                style,
                createFontFamilyResolver(context),
                TEST_LOCALE_LIST,
            )
        }
    }

    @Test
    fun measure_inLookaheadScope_whenFlagDisabled_relayoutsOnApproachFrames() {
        ComposeFoundationFlags.isTextLookaheadOptimizationEnabled = false
        var onTextLayoutCount = 0
        var capturedLayoutResult: TextLayoutResult? = null
        val subject =
            TextAnnotatedStringElement(
                AnnotatedString("Lorem ipsum dolor sit amet, consectetur adipiscing elit."),
                TextStyle.Default.copy(fontSize = 20.sp),
                createFontFamilyResolver(context),
                TEST_LOCALE_LIST,
                onTextLayout = {
                    onTextLayoutCount++
                    capturedLayoutResult = it
                },
            )
        var approachWidth by mutableStateOf(100)

        rule.setContent {
            LookaheadScope {
                Box(
                    modifier =
                        Modifier.layout { measurable, _ ->
                                val placeable =
                                    if (isLookingAhead) {
                                        measurable.measure(
                                            Constraints(maxWidth = 1000, maxHeight = 1000)
                                        )
                                    } else {
                                        measurable.measure(Constraints.fixed(approachWidth, 100))
                                    }
                                layout(placeable.width, placeable.height) { placeable.place(0, 0) }
                            }
                            .then(subject)
                )
            }
        }
        rule.waitForIdle()

        Truth.assertThat(onTextLayoutCount).isEqualTo(2)
        Truth.assertThat(checkNotNull(capturedLayoutResult).size.width).isEqualTo(100)

        approachWidth = 150
        rule.waitForIdle()

        Truth.assertThat(onTextLayoutCount).isEqualTo(3)
        Truth.assertThat(checkNotNull(capturedLayoutResult).size.width).isEqualTo(150)
    }

    @Test
    fun measure_inLookaheadScope_whenFlagDisabledAfterLookahead_relayoutsOnApproachFrames() {
        var onTextLayoutCount = 0
        var capturedLayoutResult: TextLayoutResult? = null
        val subject =
            TextAnnotatedStringElement(
                AnnotatedString("Lorem ipsum dolor sit amet, consectetur adipiscing elit."),
                TextStyle.Default.copy(fontSize = 20.sp),
                createFontFamilyResolver(context),
                TEST_LOCALE_LIST,
                onTextLayout = {
                    onTextLayoutCount++
                    capturedLayoutResult = it
                },
            )
        var approachWidth by mutableStateOf(100)

        rule.setContent {
            LookaheadScope {
                Box(
                    modifier =
                        Modifier.layout { measurable, _ ->
                                val placeable =
                                    if (isLookingAhead) {
                                        measurable.measure(
                                            Constraints(maxWidth = 1000, maxHeight = 1000)
                                        )
                                    } else {
                                        measurable.measure(Constraints.fixed(approachWidth, 100))
                                    }
                                layout(placeable.width, placeable.height) { placeable.place(0, 0) }
                            }
                            .then(subject)
                )
            }
        }
        rule.waitForIdle()

        Truth.assertThat(onTextLayoutCount).isEqualTo(1)
        Truth.assertThat(checkNotNull(capturedLayoutResult).size.width).isGreaterThan(200)

        ComposeFoundationFlags.isTextLookaheadOptimizationEnabled = false
        approachWidth = 150
        rule.waitForIdle()

        Truth.assertThat(onTextLayoutCount).isEqualTo(2)
        Truth.assertThat(checkNotNull(capturedLayoutResult).size.width).isEqualTo(150)
    }

    @Test
    fun draw_whenWillClip_usesPrimitiveClipRectWithoutAllocatingRect() {
        var capturedLayoutResult: TextLayoutResult? = null
        var spyCanvas: PrimitiveClipTrackingCanvas? = null
        val subject =
            TextAnnotatedStringElement(
                AnnotatedString("Lorem ipsum dolor sit amet, consectetur adipiscing elit."),
                TextStyle.Default.copy(fontSize = 20.sp),
                createFontFamilyResolver(context),
                TEST_LOCALE_LIST,
                onTextLayout = { capturedLayoutResult = it },
                overflow = TextOverflow.Clip,
                softWrap = false,
                maxLines = 1,
            )

        rule.setContent {
            Box(
                modifier =
                    Modifier.layout { measurable, _ ->
                            val placeable = measurable.measure(Constraints.fixed(50, 50))
                            layout(placeable.width, placeable.height) { placeable.place(0, 0) }
                        }
                        .drawWithContent {
                            drawContent()
                            val previousCanvas = drawContext.canvas
                            val trackingCanvas = PrimitiveClipTrackingCanvas(previousCanvas)
                            spyCanvas = trackingCanvas
                            drawContext.canvas = trackingCanvas
                            try {
                                drawContent()
                            } catch (_: ClassCastException) {
                                // AndroidParagraph.paint casts Canvas to final AndroidCanvas
                                // after TextAnnotatedStringNode.draw has executed clipRect.
                            } finally {
                                trackingCanvas.restoreUnbalancedSaves()
                                drawContext.canvas = previousCanvas
                            }
                        }
                        .then(subject)
            )
        }
        rule.waitForIdle()

        val layoutResult = checkNotNull(capturedLayoutResult)
        val canvas = checkNotNull(spyCanvas)
        Truth.assertThat(layoutResult.hasVisualOverflow).isTrue()
        Truth.assertThat(canvas.rectClipCalls).isEqualTo(0)
        Truth.assertThat(canvas.primitiveClipCalls).isEqualTo(1)
        Truth.assertThat(canvas.lastLeft).isEqualTo(0f)
        Truth.assertThat(canvas.lastTop).isEqualTo(0f)
        Truth.assertThat(canvas.lastRight).isEqualTo(layoutResult.size.width.toFloat())
        Truth.assertThat(canvas.lastBottom).isEqualTo(layoutResult.size.height.toFloat())
        Truth.assertThat(canvas.lastClipOp).isEqualTo(ClipOp.Intersect)
    }

    @Test
    fun draw_whenNotOverflowing_doesNotClip() {
        var capturedLayoutResult: TextLayoutResult? = null
        var spyCanvas: PrimitiveClipTrackingCanvas? = null
        val subject =
            TextAnnotatedStringElement(
                AnnotatedString("Hi"),
                TextStyle.Default.copy(fontSize = 12.sp),
                createFontFamilyResolver(context),
                TEST_LOCALE_LIST,
                onTextLayout = { capturedLayoutResult = it },
                overflow = TextOverflow.Clip,
            )

        rule.setContent {
            Box(
                modifier =
                    Modifier.layout { measurable, _ ->
                            val placeable =
                                measurable.measure(Constraints(maxWidth = 1000, maxHeight = 1000))
                            layout(placeable.width, placeable.height) { placeable.place(0, 0) }
                        }
                        .drawWithContent {
                            drawContent()
                            val previousCanvas = drawContext.canvas
                            val trackingCanvas = PrimitiveClipTrackingCanvas(previousCanvas)
                            spyCanvas = trackingCanvas
                            drawContext.canvas = trackingCanvas
                            try {
                                drawContent()
                            } catch (_: ClassCastException) {
                                // AndroidParagraph.paint casts Canvas to final AndroidCanvas
                                // after TextAnnotatedStringNode.draw has checked willClip.
                            } finally {
                                trackingCanvas.restoreUnbalancedSaves()
                                drawContext.canvas = previousCanvas
                            }
                        }
                        .then(subject)
            )
        }
        rule.waitForIdle()

        val layoutResult = checkNotNull(capturedLayoutResult)
        val canvas = checkNotNull(spyCanvas)
        Truth.assertThat(layoutResult.hasVisualOverflow).isFalse()
        Truth.assertThat(canvas.rectClipCalls).isEqualTo(0)
        Truth.assertThat(canvas.primitiveClipCalls).isEqualTo(0)
    }

    private class PrimitiveClipTrackingCanvas(private val delegate: GraphicsCanvas) :
        GraphicsCanvas by delegate {
        private var openSaves = 0
        var rectClipCalls = 0
        var primitiveClipCalls = 0
        var lastLeft = Float.NaN
        var lastTop = Float.NaN
        var lastRight = Float.NaN
        var lastBottom = Float.NaN
        var lastClipOp: ClipOp? = null

        override fun save() {
            openSaves++
            delegate.save()
        }

        override fun restore() {
            openSaves--
            delegate.restore()
        }

        fun restoreUnbalancedSaves() {
            while (openSaves > 0) {
                openSaves--
                delegate.restore()
            }
        }

        override fun clipRect(rect: Rect, clipOp: ClipOp) {
            rectClipCalls++
            delegate.clipRect(rect, clipOp)
        }

        override fun clipRect(
            left: Float,
            top: Float,
            right: Float,
            bottom: Float,
            clipOp: ClipOp,
        ) {
            primitiveClipCalls++
            lastLeft = left
            lastTop = top
            lastRight = right
            lastBottom = bottom
            lastClipOp = clipOp
            delegate.clipRect(left, top, right, bottom, clipOp)
        }
    }
}
