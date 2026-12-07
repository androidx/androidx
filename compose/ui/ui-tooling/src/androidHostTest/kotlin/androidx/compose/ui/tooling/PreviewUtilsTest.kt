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

package androidx.compose.ui.tooling

import androidx.compose.runtime.Composable
import androidx.compose.ui.tooling.preview.PreviewWrapperProvider
import org.junit.Assert.assertEquals
import org.junit.Test

class TopLevelWrapper : PreviewWrapperProvider {
    @Composable
    override fun Wrap(content: @Composable () -> Unit) {
        content()
    }
}

object WrapperHolder {
    class NestedWrapper : PreviewWrapperProvider {
        @Composable
        override fun Wrap(content: @Composable () -> Unit) {
            content()
        }
    }

    object Inner {
        class DeeplyNestedWrapper : PreviewWrapperProvider {
            @Composable
            override fun Wrap(content: @Composable () -> Unit) {
                content()
            }
        }
    }
}

class PreviewUtilsTest {
    @Test
    fun asPreviewWrapperProviderClass_topLevelClass() {
        assertEquals(
            TopLevelWrapper::class.java,
            "androidx.compose.ui.tooling.TopLevelWrapper".asPreviewWrapperProviderClass(),
        )
    }

    @Test
    fun asPreviewWrapperProviderClass_binaryNameOfNestedClass() {
        assertEquals(
            WrapperHolder.NestedWrapper::class.java,
            "androidx.compose.ui.tooling.WrapperHolder\$NestedWrapper"
                .asPreviewWrapperProviderClass(),
        )
    }

    // Android Studio passes the canonical name of the class, which separates nested classes with
    // '.' instead of '$'.
    @Test
    fun asPreviewWrapperProviderClass_canonicalNameOfNestedClass() {
        assertEquals(
            WrapperHolder.NestedWrapper::class.java,
            "androidx.compose.ui.tooling.WrapperHolder.NestedWrapper"
                .asPreviewWrapperProviderClass(),
        )
    }

    @Test
    fun asPreviewWrapperProviderClass_canonicalNameOfDeeplyNestedClass() {
        assertEquals(
            WrapperHolder.Inner.DeeplyNestedWrapper::class.java,
            "androidx.compose.ui.tooling.WrapperHolder.Inner.DeeplyNestedWrapper"
                .asPreviewWrapperProviderClass(),
        )
    }
}
