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

package androidx.work.impl

import androidx.annotation.RestrictTo

/**
 * Thrown when WorkManager multiprocess isolation (`Configuration.isProcessIsolationEnabled`) is
 * enabled but the application's `AndroidManifest.xml` WorkManager [android.app.job.JobService]
 * configuration is invalid or missing for the target process.
 *
 * Extends [IllegalStateException] to preserve the public fail-fast contract while allowing internal
 * entrypoints (such as `SystemJobService.onCreate`, `RescheduleReceiver.onReceive`, and
 * `WorkManagerWrapper`) to distinguish configuration errors from uninitialized / auto-backup /
 * Direct Boot states.
 */
@RestrictTo(RestrictTo.Scope.LIBRARY)
public class ProcessIsolationConfigurationException
@JvmOverloads
constructor(
    message: String,
    cause: Throwable? = null,
) : IllegalStateException(message, cause)
