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

package androidx.compose.markuptext.parser.inline

/**
 * Functional interface for parsing raw inline Markdown text into a style-agnostic [InlineNodeTree].
 */
internal fun interface InlineParser {
    /**
     * Parses inline markdown from [text].
     *
     * Callers are expected to normalize line endings to `\n`, replace U+0000 with U+FFFD, and not
     * mutate [text] after calling [parse].
     *
     * @param text Raw inline markdown text.
     * @return Style-agnostic [InlineNodeTree] referencing [text] and its parsed syntax nodes.
     */
    fun parse(text: CharSequence): InlineNodeTree
}

/**
 * The destination and title of a link, as a link reference lookup returns them. In the tree, a link
 * or image node holds them.
 */
internal data class LinkData(val destination: String, val title: String? = null)
