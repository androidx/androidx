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

package androidx.compose.integration.hero.socialfeed.macrobenchmark.target

import androidx.activity.ComponentActivity
import androidx.compose.integration.hero.socialfeed.implementation.SocialFeed

/**
 * Creates the feed this activity shows, as the intent that started it asks: with the `BUSY_APP`
 * extra, the app also does the main thread work of a busy production app while the feed scrolls.
 */
internal fun ComponentActivity.createSocialFeed() =
    SocialFeed(this, busyApp = intent.getBooleanExtra("BUSY_APP", false))
