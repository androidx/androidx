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

import java.io.IOException
import java.net.URLEncoder
import java.nio.charset.StandardCharsets
import java.util.Base64
import java.util.UUID
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.addJsonObject
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonObject

/**
 * Mirrors `androidx.test.backup.BackupActionInputKeys` for the host.
 *
 * This host library is a Kotlin/JVM artifact and the device library is an Android artifact, so the
 * host cannot link against the device-side class directly. The literals below must be changed in
 * lockstep with it; `BackupActionWireProtocolTest` and the device-side `BackupActionKeysTest` pin
 * both copies to the same strings so that a one-sided edit fails the build instead of silently
 * breaking a device run.
 */
internal object BackupActionInputKeys {
    const val STORAGE_TYPE = "storage_type"
    const val IS_DEVICE_PROTECTED = "is_device_protected"
    const val PREF_NAME = "pref_name"
    const val PREF_KEY = "pref_key"
    const val VALUE = "value"
    const val VALUE_TYPE = "value_type"
    const val DB_NAME = "db_name"
    const val TABLE = "table"
    const val VALUES = "values"
    const val KEY_COL = "key_col"
    const val KEY_VAL = "key_val"
    const val PATH = "path"
    const val IS_BINARY = "is_binary"
    const val EXPECTED = "expected"
    const val EXPECTED_COL = "expected_col"
    const val EXPECTED_VAL = "expected_val"
    const val EXPECT_NULL = "expect_null"
}

/**
 * Mirrors `androidx.test.backup.BackupActionOutputKeys` for the host.
 *
 * @see BackupActionInputKeys
 */
internal object BackupActionOutputKeys {
    const val STATUS = "status"
    const val ERROR = "error"
}

/**
 * Mirrors `androidx.test.backup.BackupActionValues` for the host.
 *
 * @see BackupActionInputKeys
 */
internal object BackupActionValues {
    const val STORAGE_TYPE_PREFS = "PREFS"
    const val STORAGE_TYPE_DATABASE = "DATABASE"
    const val STORAGE_TYPE_FILES = "FILES"
    const val STORAGE_TYPE_DATASTORE_PREFS = "DATASTORE_PREFS"
    const val VALUE_TYPE_INT = "INT"
    const val VALUE_TYPE_LONG = "LONG"
    const val VALUE_TYPE_FLOAT = "FLOAT"
    const val VALUE_TYPE_DOUBLE = "DOUBLE"
    const val VALUE_TYPE_BOOLEAN = "BOOLEAN"
    const val VALUE_TYPE_STRING = "STRING"
    const val VALUE_TYPE_STRING_SET = "STRING_SET"
    const val VALUE_TYPE_BYTES = "BYTES"
    const val STATUS_SUCCESS = "success"
    const val STATUS_FAILURE = "failure"
}

/**
 * The arguments the host sends to the device-side runner and actions in `androidx.test.backup`, and
 * how they are encoded.
 */
internal object BackupActionWireProtocol {

    /** Class of the instrumentation that runs the actions in the app's process. */
    const val RUNNER_CLASS = "androidx.test.backup.BackupRestoreTestRunner"

    /**
     * The longest `am instrument` command, in UTF-8 bytes, that carries the action arguments
     * inline. The adb protocol caps a shell command at 64 KB; longer arguments go in a file.
     */
    const val MAX_INLINE_COMMAND_BYTES = 32 * 1024

    /** Returns the instrumentation component that AGP gives the test APK of [applicationId]. */
    fun runnerComponent(applicationId: String): String = "$applicationId.test/$RUNNER_CLASS"

    /**
     * Returns the instrumentation arguments that make the runner execute [actionClassName] with the
     * action [args], which it gets inline. When [waitForDebugger] is true, the runner waits for a
     * debugger to attach before it starts. The runner only executes the action while the file at
     * [runTokenFilePath] holds [runToken].
     *
     * @throws IllegalArgumentException if [args] has one of the keys that the runner reads itself
     */
    fun instrumentationArgs(
        actionClassName: String,
        args: Map<String, String>,
        waitForDebugger: Boolean,
        runToken: String,
    ): Map<String, String> {
        val runnerKeys = args.keys.filter { it in RUNNER_KEYS }
        require(runnerKeys.isEmpty()) {
            "Action arguments must not use the keys $runnerKeys, which the runner reads itself."
        }
        return runnerArgs(actionClassName, waitForDebugger) + args + (RUNNER_RUN_TOKEN to runToken)
    }

    /**
     * Returns the instrumentation arguments that make the runner execute [actionClassName] with the
     * action arguments in the device file [argsFile], which holds them as [encodeArgsFile] writes
     * them. The runner only executes the action while the file at [runTokenFilePath] holds
     * [runToken].
     */
    fun argsFileInstrumentationArgs(
        actionClassName: String,
        argsFile: String,
        waitForDebugger: Boolean,
        runToken: String,
    ): Map<String, String> =
        runnerArgs(actionClassName, waitForDebugger) +
            (RUNNER_ARGS_FILE to argsFile) +
            (RUNNER_RUN_TOKEN to runToken)

    /** Returns the content of an arguments file for the action arguments [args]. */
    fun encodeArgsFile(args: Map<String, String>): String =
        JsonObject(args.mapValues { (_, value) -> JsonPrimitive(value) }).toString()

    /** Returns a new device path for an arguments file, in a directory that the shell can write. */
    fun newArgsFilePath(): String = "$DEVICE_TEMP_DIR/backup_args_${UUID.randomUUID()}.json"

    /** Returns a new token for one run of the runner, which no other run has. */
    fun newRunToken(): String = UUID.randomUUID().toString()

    /**
     * Returns the device path of the run token file of [applicationId]: the file that holds the
     * token of the run of the runner that the host is waiting for, and that does not exist while
     * the host waits for none. The runner of the app reads the file at this path.
     */
    fun runTokenFilePath(applicationId: String): String =
        "$DEVICE_TEMP_DIR/backup_run_$applicationId.token"

    private fun runnerArgs(actionClassName: String, waitForDebugger: Boolean): Map<String, String> =
        buildMap {
            if (waitForDebugger) put(RUNNER_DEBUG, "true")
            put(RUNNER_ACTION_CLASS, actionClassName)
        }

    /**
     * Returns the class name and the arguments of the device action that seeds [storage] before a
     * backup.
     */
    fun populateCall(storage: StorageDomain): Pair<String, Map<String, String>> =
        when (storage) {
            is StorageDomain.CustomData -> storage.populateAction to storage.populateArgs
            is StorageDomain.ExcludedData ->
                BackupRestoreController.ACTION_POPULATE_STORAGE to populateArgs(storage.domain)
            else -> BackupRestoreController.ACTION_POPULATE_STORAGE to populateArgs(storage)
        }

    /**
     * Returns the class name and the arguments of the device action that verifies [storage] after a
     * restore, given the [data] that the action of [populateCall] returned.
     *
     * @throws IOException if the populate action of a [StorageDomain.CustomData] returned a key
     *   that the runner reads itself
     */
    fun verifyCall(
        storage: StorageDomain,
        data: Map<String, String>,
    ): Pair<String, Map<String, String>> =
        when (storage) {
            is StorageDomain.CustomData -> {
                // The status and error describe the populate action's result, not its data.
                val forwarded = data - BackupActionOutputKeys.STATUS - BackupActionOutputKeys.ERROR
                val runnerKeys = forwarded.keys.filter { it in RUNNER_KEYS }
                if (runnerKeys.isNotEmpty()) {
                    throw IOException(
                        "${storage.populateAction.substringAfterLast('.')} returned the keys " +
                            "$runnerKeys, which the runner reads itself, so " +
                            "${storage.verifyAction.substringAfterLast('.')} can't get them. Use " +
                            "other keys."
                    )
                }
                storage.verifyAction to storage.verifyArgs + forwarded
            }
            is StorageDomain.ExcludedData ->
                BackupRestoreController.ACTION_ASSERT_STORAGE to absenceArgs(storage.domain)
            else -> BackupRestoreController.ACTION_ASSERT_STORAGE to assertArgs(storage)
        }

    /**
     * Returns [storages] split, in their order, into the domains whose device actions run in one
     * run of the runner each: consecutive domains with built-in actions together, and every
     * [StorageDomain.CustomData] on its own.
     */
    fun deviceRuns(storages: List<StorageDomain>): List<List<StorageDomain>> =
        buildList<MutableList<StorageDomain>> {
            for (storage in storages) {
                val run = lastOrNull()
                if (
                    run == null ||
                        storage is StorageDomain.CustomData ||
                        run.last() is StorageDomain.CustomData
                ) {
                    add(mutableListOf(storage))
                } else {
                    run += storage
                }
            }
        }

    /**
     * Returns the class name and the arguments of the device action that runs [calls], the class
     * names and arguments of built-in storage actions, in order in one run of the runner.
     */
    fun storageBatchCall(
        calls: List<Pair<String, Map<String, String>>>
    ): Pair<String, Map<String, String>> =
        STORAGE_BATCH_ACTION to
            mapOf(
                BATCH_CALLS to
                    buildJsonArray {
                        for ((actionClassName, args) in calls) {
                            addJsonObject {
                                put(BATCH_CALL_ACTION, actionClassName)
                                putJsonObject(BATCH_CALL_ARGS) {
                                    for ((key, value) in args) put(key, value)
                                }
                            }
                        }
                    }
                        .toString()
            )

    /**
     * Returns the index of the call that failed in the action of [storageBatchCall], given its
     * [failure], or null if the failure names no call.
     */
    fun failedBatchCall(failure: BackupActionResult.Failure): Int? =
        failure.data[BATCH_FAILED_CALL]?.toIntOrNull()

    /**
     * Returns whether [failure] of the action of [storageBatchCall] is the one that the runner
     * reports for an action that its device library doesn't have.
     */
    fun isStorageBatchMissing(failure: BackupActionResult.Failure): Boolean =
        failure.errorMessage.contains("Could not load class $STORAGE_BATCH_ACTION")

    /**
     * Returns the `PopulateStorageAction` arguments that write [storage] on the device.
     *
     * @throws IllegalArgumentException if [storage] is of an unsupported type
     */
    fun populateArgs(storage: StorageDomain): Map<String, String> =
        when (storage) {
            is StorageDomain.Preference ->
                preferenceArgs(
                    BackupActionValues.STORAGE_TYPE_PREFS,
                    storage.prefName,
                    storage.key,
                    storage.value,
                    storage.isDeviceProtectedStorage,
                )
            is StorageDomain.DataStorePreference ->
                preferenceArgs(
                    BackupActionValues.STORAGE_TYPE_DATASTORE_PREFS,
                    storage.dataStoreName,
                    storage.key,
                    storage.value,
                    storage.isDeviceProtectedStorage,
                )
            is StorageDomain.Database ->
                buildMap {
                    val columns =
                        storage.columnValues.map { (name, value) -> name to value?.toString() }
                    // The primary key is written too, so that verification can find the row again.
                    val hasKeyColumn =
                        storage.columnValues.keys.any {
                            it.equals(storage.primaryKeyCol, ignoreCase = true)
                        }
                    val keyColumn = storage.primaryKeyCol to storage.primaryKeyVal.toString()
                    put(
                        BackupActionInputKeys.STORAGE_TYPE,
                        BackupActionValues.STORAGE_TYPE_DATABASE,
                    )
                    put(BackupActionInputKeys.DB_NAME, storage.dbName)
                    put(BackupActionInputKeys.TABLE, storage.table)
                    put(
                        BackupActionInputKeys.VALUES,
                        encodeColumnValues(if (hasKeyColumn) columns else columns + keyColumn),
                    )
                    put(BackupActionInputKeys.KEY_COL, storage.primaryKeyCol)
                    put(BackupActionInputKeys.KEY_VAL, storage.primaryKeyVal.toString())
                    putDeviceProtected(storage.isDeviceProtectedStorage)
                }
            is StorageDomain.TextFile ->
                buildMap {
                    put(BackupActionInputKeys.STORAGE_TYPE, BackupActionValues.STORAGE_TYPE_FILES)
                    put(BackupActionInputKeys.PATH, storage.path)
                    put(BackupActionInputKeys.VALUE, storage.content)
                    putDeviceProtected(storage.isDeviceProtectedStorage)
                }
            is StorageDomain.BinaryFile ->
                buildMap {
                    put(BackupActionInputKeys.STORAGE_TYPE, BackupActionValues.STORAGE_TYPE_FILES)
                    put(BackupActionInputKeys.PATH, storage.path)
                    put(BackupActionInputKeys.VALUE, base64(storage.content))
                    put(BackupActionInputKeys.IS_BINARY, "true")
                    putDeviceProtected(storage.isDeviceProtectedStorage)
                }
            else -> throw IllegalArgumentException("Unsupported storage domain type: $storage")
        }

    /**
     * Returns the `AssertStorageAction` arguments that check that [storage] holds its value on the
     * device.
     *
     * These are the [populateArgs] of [storage], since the action verifies a preference or a file
     * against [BackupActionInputKeys.VALUE] when [BackupActionInputKeys.EXPECTED] is absent.
     * Sending the value once keeps large files within the size that can be sent to the device
     * inline.
     *
     * @throws IllegalArgumentException if [storage] is of an unsupported type
     */
    fun assertArgs(storage: StorageDomain): Map<String, String> =
        populateArgs(storage) +
            when (storage) {
                is StorageDomain.Database -> {
                    // populateArgs already carries the primary key and every column in VALUES,
                    // which the action verifies. The first column is also sent on its own, which
                    // is all that device libraries predating VALUES verification check.
                    val (expectedCol, expectedVal) = storage.columnValues.entries.first()
                    mapOf(
                        BackupActionInputKeys.EXPECTED_COL to expectedCol,
                        BackupActionInputKeys.EXPECTED_VAL to expectedVal?.toString().orEmpty(),
                    )
                }
                else -> emptyMap()
            }

    /**
     * Returns the `AssertStorageAction` arguments that check that [storage] is absent on the
     * device: the preference key, the database row with the primary key value, or the file.
     *
     * The seeded values are left out, so that a device library that ignores
     * [BackupActionInputKeys.EXPECT_NULL] fails instead of verifying that the data is present.
     *
     * @throws IllegalArgumentException if [storage] is of an unsupported type
     */
    fun absenceArgs(storage: StorageDomain): Map<String, String> =
        populateArgs(storage) -
            setOf(
                BackupActionInputKeys.VALUE,
                BackupActionInputKeys.VALUE_TYPE,
                BackupActionInputKeys.VALUES,
            ) + (BackupActionInputKeys.EXPECT_NULL to "true")

    /**
     * Encodes column name/value pairs into the [BackupActionInputKeys.VALUES] wire format.
     *
     * Both halves of every pair are percent-encoded in UTF-8, which is what lets a column value
     * contain `&`, `=`, `%` or `+`. A null value, which stands for SQL `NULL`, is sent as the name
     * alone, without `=`. The device decodes this with `java.net.URLDecoder`, so the two sides must
     * stay symmetric: writing the pairs unencoded corrupts any value containing a separator.
     */
    fun encodeColumnValues(pairs: List<Pair<String, String?>>): String =
        pairs.joinToString("&") { (name, value) ->
            if (value == null) encode(name) else "${encode(name)}=${encode(value)}"
        }

    private fun encode(value: String): String =
        URLEncoder.encode(value, StandardCharsets.UTF_8.name())

    /**
     * Returns the `PopulateStorageAction` arguments that write [value] to the preference [key] of
     * the store [name] of [storageType], or remove the key if [value] is null.
     */
    private fun preferenceArgs(
        storageType: String,
        name: String,
        key: String,
        value: Any?,
        isDeviceProtectedStorage: Boolean,
    ): Map<String, String> = buildMap {
        put(BackupActionInputKeys.STORAGE_TYPE, storageType)
        put(BackupActionInputKeys.PREF_NAME, name)
        put(BackupActionInputKeys.PREF_KEY, key)
        if (value != null) {
            put(BackupActionInputKeys.VALUE, preferenceValueString(value))
            put(BackupActionInputKeys.VALUE_TYPE, valueTypeOf(value))
        } else {
            put(BackupActionInputKeys.EXPECT_NULL, "true")
        }
        putDeviceProtected(isDeviceProtectedStorage)
    }

    private fun valueTypeOf(value: Any): String =
        when (value) {
            is Int -> BackupActionValues.VALUE_TYPE_INT
            is Long -> BackupActionValues.VALUE_TYPE_LONG
            is Float -> BackupActionValues.VALUE_TYPE_FLOAT
            is Double -> BackupActionValues.VALUE_TYPE_DOUBLE
            is Boolean -> BackupActionValues.VALUE_TYPE_BOOLEAN
            is Set<*> -> BackupActionValues.VALUE_TYPE_STRING_SET
            is ByteArray -> BackupActionValues.VALUE_TYPE_BYTES
            else -> BackupActionValues.VALUE_TYPE_STRING
        }

    /**
     * Returns [value] as [BackupActionInputKeys.VALUE]: a set as a JSON array of strings, and a
     * byte array as Base64.
     */
    private fun preferenceValueString(value: Any): String =
        when (value) {
            is Set<*> -> JsonArray(value.map { JsonPrimitive(it as String) }).toString()
            is ByteArray -> base64(value)
            else -> value.toString()
        }

    /**
     * Adds [BackupActionInputKeys.IS_DEVICE_PROTECTED] for a domain in device-protected storage.
     */
    private fun MutableMap<String, String>.putDeviceProtected(isDeviceProtectedStorage: Boolean) {
        if (isDeviceProtectedStorage) put(BackupActionInputKeys.IS_DEVICE_PROTECTED, "true")
    }

    private fun base64(bytes: ByteArray): String = Base64.getEncoder().encodeToString(bytes)

    // Instrumentation arguments read by `androidx.test.backup.BackupRestoreTestRunner`, which it
    // does not pass on to the action. Older hosts sent `redirect_dir`, which runners ignore.
    private const val RUNNER_DEBUG = "debug"
    private const val RUNNER_ACTION_CLASS = "actionClass"
    private const val RUNNER_ARGS_FILE = "argsFile"
    private const val RUNNER_RUN_TOKEN = "runToken"
    private const val RUNNER_REDIRECT_DIR = "redirect_dir"
    val RUNNER_KEYS: Set<String> =
        setOf(
            RUNNER_DEBUG,
            RUNNER_ACTION_CLASS,
            RUNNER_ARGS_FILE,
            RUNNER_RUN_TOKEN,
            RUNNER_REDIRECT_DIR,
        )

    // Mirrors `androidx.test.backup.actions.StorageBatchAction`: its class name, the argument that
    // holds its calls, the members of a call, and the result key that holds the index of the call
    // that failed.
    private const val STORAGE_BATCH_ACTION = "androidx.test.backup.actions.StorageBatchAction"
    private const val BATCH_CALLS = "calls"
    private const val BATCH_CALL_ACTION = "action"
    private const val BATCH_CALL_ARGS = "args"
    private const val BATCH_FAILED_CALL = "failed_call"

    /** Device directory for the files that the host pushes for the runner. */
    private const val DEVICE_TEMP_DIR = "/data/local/tmp"
}
