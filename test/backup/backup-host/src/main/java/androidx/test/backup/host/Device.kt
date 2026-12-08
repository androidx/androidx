/*
 * Copyright (C) 2026 The Android Open Source Project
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

package androidx.test.backup.host

import androidx.annotation.IntRange

/**
 * Qualifies a [BackupRestoreController] parameter to select a connected Android device.
 *
 * Device selection resolves each controller parameter's target serial in precedence order:
 * 1. `androidx.test.backup.device.serial.<role>` when [role] is set.
 * 2. `androidx.test.backup.device.serial.<serial>` when [serial] is set.
 * 3. The literal [serial] when set. If it is neither bound by a property nor online, parameter
 *    resolution fails rather than selecting another device.
 * 4. `androidx.test.backup.device.serials`, a comma-separated list indexed by controller parameter
 *    position.
 * 5. `androidx.test.backup.device.serial`, a fallback serial for parameters without a binding.
 * 6. The devices selected by the test runner (for example via `ANDROID_SERIAL`, the IDE device
 *    picker, or managed devices) when no serial property or [serial] applies.
 * 7. Automatic assignment across all matching online devices.
 *
 * Parameters without an explicit serial number each receive a distinct matching online device when
 * enough are available: in parameter order, each takes the first free candidate, and earlier
 * parameters move to another matching device if that frees one. A parameter that can't get a device
 * of its own shares the first device that matches it.
 *
 * A device matches when its API level equals [api] (if set) and falls between [minApi] and
 * [maxApi]. The system properties `androidx.test.backup.device.apis` (comma-separated per
 * controller parameter) and `androidx.test.backup.device.api` (global) override [api] but keep
 * [minApi] and [maxApi]. In both properties and [api], `0` matches any API level. A negative value,
 * a [minApi] above [maxApi], or an [api] or system property outside that range fails the test with
 * an [IllegalArgumentException].
 *
 * @property role Device role in a multi-device test, such as `"source"` or `"target"`. The system
 *   property `androidx.test.backup.device.serial.<role>` binds this role to a specific serial
 *   number, taking precedence over [serial] and all other device serial properties. Without that
 *   property, the role does not change device selection. Defaults to `""`.
 * @property api Exact Android API level to match, such as `31` or `34`. Defaults to `0` (any API
 *   level).
 * @property serial Specific device or emulator serial number, or a logical name bound through
 *   `androidx.test.backup.device.serial.<serial>`. When set and unbound, it takes precedence over
 *   `androidx.test.backup.device.serials`, `androidx.test.backup.device.serial`, and test-runner
 *   device lists, and fails if that device is not online. Defaults to `""` (any match).
 * @property minApi Lowest Android API level to match. Defaults to `0` (no lower bound).
 * @property maxApi Highest Android API level to match. Defaults to `Integer.MAX_VALUE` (no upper
 *   bound).
 */
@MustBeDocumented
@Retention(AnnotationRetention.RUNTIME)
@Target(AnnotationTarget.VALUE_PARAMETER)
public annotation class Device(
    public val role: String = "",
    @get:IntRange(from = 0) public val api: Int = 0,
    public val serial: String = "",
    @get:IntRange(from = 0) public val minApi: Int = 0,
    @get:IntRange(from = 0) public val maxApi: Int = Integer.MAX_VALUE,
)
