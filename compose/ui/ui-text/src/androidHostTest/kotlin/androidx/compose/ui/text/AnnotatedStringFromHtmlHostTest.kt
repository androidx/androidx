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

package androidx.compose.ui.text

import android.text.Spanned
import android.text.style.StrikethroughSpan
import android.text.style.UnderlineSpan
import androidx.compose.ui.text.style.TextDecoration
import com.google.common.truth.Truth.assertThat
import java.lang.reflect.Array as JavaArray
import java.util.IdentityHashMap
import org.junit.Test
import org.junit.runner.RunWith
import org.junit.runners.JUnit4
import org.mockito.kotlin.mock

@RunWith(JUnit4::class)
class AnnotatedStringFromHtmlHostTest {

    private val combinedDecoration = TextDecoration.Underline + TextDecoration.LineThrough

    @Test
    fun manyOverlappingUnderlineAndStrikethroughSpans_emitsSingleCombinedSpan() {
        val spans = buildList {
            repeat(1_000) { add(Triple<Any, Int, Int>(mock<UnderlineSpan>(), 0, 4)) }
            repeat(1_000) { add(Triple<Any, Int, Int>(mock<StrikethroughSpan>(), 0, 4)) }
        }
        val annotated = FakeSpanned("text", spans).toAnnotatedString()

        assertThat(combinedRanges(annotated))
            .containsExactly(
                AnnotatedString.Range(SpanStyle(textDecoration = combinedDecoration), 0, 4)
            )
        assertThat(annotated.spanStyles).hasSize(2_001)
    }

    @Test
    fun unsortedOverlappingAndDisjointSpans_combinesExactIntersections() {
        val spans =
            listOf<Triple<Any, Int, Int>>(
                Triple(mock<UnderlineSpan>(), 7, 10),
                Triple(mock<UnderlineSpan>(), 2, 5),
                Triple(mock<UnderlineSpan>(), 0, 3),
                Triple(mock<StrikethroughSpan>(), 9, 10),
                Triple(mock<StrikethroughSpan>(), 4, 8),
                Triple(mock<StrikethroughSpan>(), 1, 4),
            )
        val annotated = FakeSpanned("0123456789", spans).toAnnotatedString()

        assertThat(combinedRanges(annotated))
            .containsExactly(
                AnnotatedString.Range(SpanStyle(textDecoration = combinedDecoration), 1, 5),
                AnnotatedString.Range(SpanStyle(textDecoration = combinedDecoration), 7, 8),
                AnnotatedString.Range(SpanStyle(textDecoration = combinedDecoration), 9, 10),
            )
            .inOrder()
    }

    @Test
    fun adjacentSameTypeSpans_mergeBeforeIntersecting() {
        val spans =
            listOf<Triple<Any, Int, Int>>(
                Triple(mock<UnderlineSpan>(), 0, 3),
                Triple(mock<UnderlineSpan>(), 3, 6),
                Triple(mock<StrikethroughSpan>(), 0, 6),
            )
        val annotated = FakeSpanned("012345", spans).toAnnotatedString()

        assertThat(combinedRanges(annotated))
            .containsExactly(
                AnnotatedString.Range(SpanStyle(textDecoration = combinedDecoration), 0, 6)
            )
    }

    @Test
    fun nestedSameTypeSpan_keepsOuterEndWhenMerging() {
        val spans =
            listOf<Triple<Any, Int, Int>>(
                Triple(mock<UnderlineSpan>(), 0, 6),
                Triple(mock<UnderlineSpan>(), 1, 3),
                Triple(mock<StrikethroughSpan>(), 0, 6),
            )
        val annotated = FakeSpanned("012345", spans).toAnnotatedString()

        assertThat(combinedRanges(annotated))
            .containsExactly(
                AnnotatedString.Range(SpanStyle(textDecoration = combinedDecoration), 0, 6)
            )
    }

    @Test
    fun adjacentOppositeTypeSpans_doNotCombine() {
        val spans =
            listOf<Triple<Any, Int, Int>>(
                Triple(mock<UnderlineSpan>(), 0, 3),
                Triple(mock<StrikethroughSpan>(), 3, 6),
            )
        val annotated = FakeSpanned("012345", spans).toAnnotatedString()

        assertThat(combinedRanges(annotated)).isEmpty()
    }

    @Test
    fun emptySpans_ignored() {
        val spans =
            listOf<Triple<Any, Int, Int>>(
                Triple(mock<UnderlineSpan>(), 2, 2),
                Triple(mock<StrikethroughSpan>(), 0, 6),
            )
        val annotated = FakeSpanned("012345", spans).toAnnotatedString()

        assertThat(combinedRanges(annotated)).isEmpty()
    }

    private fun combinedRanges(annotated: AnnotatedString): List<AnnotatedString.Range<SpanStyle>> =
        annotated.spanStyles.filter { it.item.textDecoration == combinedDecoration }

    private class FakeSpanned(
        private val text: String,
        private val spans: List<Triple<Any, Int, Int>>,
    ) : Spanned, CharSequence by text {

        private val boundsBySpan =
            IdentityHashMap<Any, Pair<Int, Int>>(spans.size).apply {
                for ((span, start, end) in spans) {
                    put(span, start to end)
                }
            }

        @Suppress("UNCHECKED_CAST")
        override fun <T> getSpans(start: Int, end: Int, type: Class<T>?): Array<T> {
            val targetType = type ?: Any::class.java
            val matching = spans.mapNotNull { (span, _, _) ->
                span.takeIf { targetType.isInstance(it) }
            }
            val result = JavaArray.newInstance(targetType, matching.size) as Array<T>
            for (i in matching.indices) {
                result[i] = matching[i] as T
            }
            return result
        }

        override fun getSpanStart(tag: Any?): Int = boundsBySpan[tag]?.first ?: -1

        override fun getSpanEnd(tag: Any?): Int = boundsBySpan[tag]?.second ?: -1

        override fun getSpanFlags(tag: Any?): Int = 0

        override fun nextSpanTransition(start: Int, limit: Int, type: Class<*>?): Int = limit

        override fun toString(): String = text
    }
}
