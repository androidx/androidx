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

package androidx.appfunctions.evaluation

import android.os.Build
import androidx.annotation.RequiresApi
import androidx.appfunctions.AppFunctionDeclaration
import androidx.appfunctions.AppFunctionSerializable
import androidx.appfunctions.AppFunctionService
import androidx.appfunctions.AppFunctionServiceEntryPoint

/**
 * AppFunctions of the app under test in the end-to-end tests of this module.
 *
 * The `appfunctions-compiler` generates `EvaluationTestAppFunctionService` from this class, and the
 * test manifest declares it, so `AppFunctionTestRule` discovers and executes these functions.
 */
@RequiresApi(Build.VERSION_CODES.BAKLAVA)
@AppFunctionServiceEntryPoint(
    serviceName = "EvaluationTestAppFunctionService",
    appFunctionXmlFileName = "evaluation_test_app_function_service",
)
abstract class BaseEvaluationTestAppFunctionService : AppFunctionService() {
    /** Adds two integers and returns their sum. */
    @AppFunctionDeclaration(isDescribedByKDoc = true) fun addNumbers(a: Int, b: Int): Int = a + b

    /**
     * Creates a note.
     *
     * @param title Title of the new note.
     */
    @AppFunctionDeclaration(isDescribedByKDoc = true)
    fun createNote(title: String): TestNote = TestNote(id = CREATED_NOTE_ID, title = title)

    /** Deletes every note. */
    @AppFunctionDeclaration(isDescribedByKDoc = true)
    fun deleteAllNotes() {
        throw IllegalStateException(DELETE_ALL_NOTES_FAILURE)
    }

    companion object {
        private const val ID_PREFIX =
            "androidx.appfunctions.evaluation.BaseEvaluationTestAppFunctionService"

        const val ADD_NUMBERS_ID = "$ID_PREFIX#addNumbers"
        const val CREATE_NOTE_ID = "$ID_PREFIX#createNote"
        const val DELETE_ALL_NOTES_ID = "$ID_PREFIX#deleteAllNotes"

        /** ID of every note that [createNote] returns. */
        const val CREATED_NOTE_ID = "note-1"

        /** Message of the exception that [deleteAllNotes] throws. */
        const val DELETE_ALL_NOTES_FAILURE = "Notes are read-only"
    }
}

/** A note of the app under test. */
@AppFunctionSerializable(isDescribedByKDoc = true)
data class TestNote(
    /** ID of the note. */
    val id: String,
    /** Title of the note. */
    val title: String,
)
