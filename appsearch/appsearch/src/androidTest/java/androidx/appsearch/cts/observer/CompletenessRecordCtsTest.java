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

package androidx.appsearch.cts.observer;

import static com.google.common.truth.Truth.assertThat;

import static org.junit.Assert.assertThrows;

import androidx.annotation.OptIn;
import androidx.appsearch.app.ExperimentalAppSearchApi;
import androidx.appsearch.observer.DocumentChangeResponse.CompletenessRecord;

import org.junit.Test;

@OptIn(markerClass = ExperimentalAppSearchApi.class)
public class CompletenessRecordCtsTest {
    @Test
    public void testConstructor_complete() {
        CompletenessRecord record = new CompletenessRecord(
                CompletenessRecord.COMPLETENESS_RECORD_COMPLETE,
                /*deletionCutoffTimestampMillis=*/ 0);
        assertThat(record.getCompletionStatus())
                .isEqualTo(CompletenessRecord.COMPLETENESS_RECORD_COMPLETE);
        assertThat(record.getDeletionCutoffTimestampMillis()).isEqualTo(0);
    }

    @Test
    public void testConstructor_incomplete() {
        CompletenessRecord record = new CompletenessRecord(
                CompletenessRecord.COMPLETENESS_RECORD_DELETIONS_INCOMPLETE,
                /*deletionCutoffTimestampMillis=*/ 1234);
        assertThat(record.getCompletionStatus())
                .isEqualTo(CompletenessRecord.COMPLETENESS_RECORD_DELETIONS_INCOMPLETE);
        assertThat(record.getDeletionCutoffTimestampMillis()).isEqualTo(1234);
    }

    @Test
    public void testConstructor_completeWithDeletionCutoff_throws() {
        assertThrows(IllegalArgumentException.class, () -> new CompletenessRecord(
                CompletenessRecord.COMPLETENESS_RECORD_COMPLETE,
                /*deletionCutoffTimestampMillis=*/ 1234));
    }

    @Test
    public void testConstructor_invalidStatus_throws() {
        assertThrows(IllegalArgumentException.class, () -> new CompletenessRecord(
                /*completionStatus=*/ 2, /*deletionCutoffTimestampMillis=*/ 0));
    }

    @Test
    public void testEqualsAndHashCode() {
        CompletenessRecord incomplete1 = new CompletenessRecord(
                CompletenessRecord.COMPLETENESS_RECORD_DELETIONS_INCOMPLETE,
                /*deletionCutoffTimestampMillis=*/ 1);
        CompletenessRecord incomplete1Copy = new CompletenessRecord(
                CompletenessRecord.COMPLETENESS_RECORD_DELETIONS_INCOMPLETE,
                /*deletionCutoffTimestampMillis=*/ 1);
        CompletenessRecord incomplete2 = new CompletenessRecord(
                CompletenessRecord.COMPLETENESS_RECORD_DELETIONS_INCOMPLETE,
                /*deletionCutoffTimestampMillis=*/ 2);
        CompletenessRecord complete = new CompletenessRecord(
                CompletenessRecord.COMPLETENESS_RECORD_COMPLETE,
                /*deletionCutoffTimestampMillis=*/ 0);

        assertThat(incomplete1).isEqualTo(incomplete1Copy);
        assertThat(incomplete1.hashCode()).isEqualTo(incomplete1Copy.hashCode());
        assertThat(incomplete1).isNotEqualTo(incomplete2);
        assertThat(incomplete1).isNotEqualTo(complete);
    }
}
