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

package androidx.paging

public actual fun interface PagingSourceFactory<Key : Any, Value : Any> :
    () -> PagingSource<Key, Value> {
    /**
     * Returns a new PagingSource instance.
     *
     * This function can be invoked by calling pagingSourceFactory() or pagingSourceFactory::invoke.
     */
    @Suppress("ACTUAL_IGNORABILITY_NOT_MATCH_EXPECT")
    public actual override operator fun invoke(): PagingSource<Key, Value>
}
