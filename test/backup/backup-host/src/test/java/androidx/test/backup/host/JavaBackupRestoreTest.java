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

package androidx.test.backup.host;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotSame;

import com.google.common.util.concurrent.ListenableFuture;

import org.junit.Test;

import java.util.Collections;

public class JavaBackupRestoreTest {

    @Test
    public void testBackupActionResultSuccessConstruction() {
        BackupActionResult.Success success =
                new BackupActionResult.Success(Collections.singletonMap("user_id", "123"));
        assertEquals("123", success.getData().get("user_id"));
    }

    @Test
    public void testBackupActionResultFailureConstruction() {
        BackupActionResult.Failure failure = new BackupActionResult.Failure("Sample failure");
        assertEquals("Sample failure", failure.getErrorMessage());

        BackupActionResult.Failure failureWithStack =
                new BackupActionResult.Failure("Sample failure", "at Class.method(File.java:10)");
        assertEquals("Sample failure", failureWithStack.getErrorMessage());
        assertEquals("at Class.method(File.java:10)", failureWithStack.getStackTrace());

        BackupActionResult failureWithData =
                new BackupActionResult.Failure(
                        "Sample failure", null, Collections.singletonMap("id", "1"));
        assertEquals("1", failureWithData.getData().get("id"));
    }

    @Test
    public void testBackupTransportModeConstants() {
        assertEquals("DEVICE_TO_DEVICE", BackupTransportMode.DEVICE_TO_DEVICE.toString());
        assertEquals("CLOUD_ENCRYPTED", BackupTransportMode.CLOUD_ENCRYPTED.toString());
        assertEquals("CLOUD_UNENCRYPTED", BackupTransportMode.CLOUD_UNENCRYPTED.toString());
        assertEquals("LOCAL", BackupTransportMode.LOCAL.toString());
    }

    @Test
    public void testAppResetModeConstants() {
        assertEquals("CLEAR_DATA", AppResetMode.CLEAR_DATA.toString());
        assertEquals("REINSTALL", AppResetMode.REINSTALL.toString());
    }

    @Test
    public void testCustomDataDomain() {
        StorageDomain.CustomData customData =
                new StorageDomain.CustomData(
                        "com.example.CreateKeyAction", "com.example.VerifyKeyAction");
        assertEquals("com.example.CreateKeyAction", customData.getPopulateAction());
        assertEquals("com.example.VerifyKeyAction", customData.getVerifyAction());
        assertEquals(Collections.emptyMap(), customData.getPopulateArgs());
        assertEquals(Collections.emptyMap(), customData.getVerifyArgs());

        StorageDomain.CustomData customDataWithArgs =
                new StorageDomain.CustomData(
                        "com.example.CreateKeyAction",
                        "com.example.VerifyKeyAction",
                        Collections.singletonMap("user", "alice"),
                        Collections.singletonMap("expectedUser", "alice"));
        assertEquals("alice", customDataWithArgs.getPopulateArgs().get("user"));
        assertEquals("alice", customDataWithArgs.getVerifyArgs().get("expectedUser"));
    }

    @Test
    public void testStorageDomainInstantiations() {
        StorageDomain.Preference prefDomain =
                new StorageDomain.Preference("my_prefs", "user_key", "user_val");
        assertEquals("my_prefs", prefDomain.getPrefName());
        assertEquals("user_key", prefDomain.getKey());
        assertEquals("user_val", prefDomain.getValue());

        // Test overloads / primitives in Preference
        StorageDomain.Preference prefPrimitive =
                new StorageDomain.Preference("my_prefs", "int_key", 42);
        assertEquals("my_prefs", prefPrimitive.getPrefName());
        assertEquals("int_key", prefPrimitive.getKey());
        assertEquals(42, prefPrimitive.getValue());

        StorageDomain.DataStorePreference dataStoreDomain =
                new StorageDomain.DataStorePreference("user_prefs", "pi_key", 3.14);
        assertEquals("user_prefs", dataStoreDomain.getDataStoreName());
        assertEquals("pi_key", dataStoreDomain.getKey());
        assertEquals(3.14, dataStoreDomain.getValue());

        StorageDomain.TextFile textDomain =
                new StorageDomain.TextFile("files/data.txt", "file content");
        assertEquals("files/data.txt", textDomain.getPath());
        assertEquals("file content", textDomain.getContent());

        byte[] bytes = new byte[] {0x1, 0x2, 0x3};
        StorageDomain.BinaryFile binaryDomain =
                new StorageDomain.BinaryFile("files/image.png", bytes);
        assertEquals("files/image.png", binaryDomain.getPath());
        assertArrayEquals(bytes, binaryDomain.getContent());
        assertNotSame(bytes, binaryDomain.getContent());

        StorageDomain.Database dbDomain =
                new StorageDomain.Database(
                        "my_db.db", "my_table", "id", 1, Collections.singletonMap("score", 100));
        assertEquals("my_db.db", dbDomain.getDbName());
        assertEquals("my_table", dbDomain.getTable());
        assertEquals("id", dbDomain.getPrimaryKeyCol());
        assertEquals(1, dbDomain.getPrimaryKeyVal());
        assertEquals(100, dbDomain.getColumnValues().get("score"));
    }

    @Test
    public void testIsolationPolicyEnum() {
        assertEquals(IsolationPolicy.AUTOMATIC, IsolationPolicy.valueOf("AUTOMATIC"));
        assertEquals(IsolationPolicy.MANUAL, IsolationPolicy.valueOf("MANUAL"));
    }

    @Test
    public void testBackupRestoreControllerAsyncCompilation() {
        BackupRestoreController device = org.mockito.Mockito.mock(BackupRestoreController.class);
        BackupRestoreController target = org.mockito.Mockito.mock(BackupRestoreController.class);
        ListenableFuture<BackupRestoreController> future = device.stopAppAsync();
        ListenableFuture<BackupRestoreController> uninstallFuture = device.uninstallAppAsync();
        ListenableFuture<BackupRestoreController> reinstallFuture = device.reinstallAppAsync();
        ListenableFuture<BackupRestoreController> flowFuture =
                device.runBackupRestoreFlowAsync(
                        new StorageDomain.Preference("prefs", "key", "val"),
                        java.nio.file.Paths.get("/tmp"),
                        BackupTransportMode.LOCAL);
        ListenableFuture<BackupRestoreController> crossDeviceFlowFuture =
                device.runBackupRestoreFlowAsync(
                        new StorageDomain.Preference("prefs", "key", "val"),
                        java.nio.file.Paths.get("/tmp"),
                        BackupTransportMode.DEVICE_TO_DEVICE,
                        target);
        ListenableFuture<BackupRestoreController> reinstallFlowFuture =
                device.runBackupRestoreFlowAsync(
                        new StorageDomain.Preference("prefs", "key", "val"),
                        java.nio.file.Paths.get("/tmp"),
                        BackupTransportMode.DEVICE_TO_DEVICE,
                        target,
                        AppResetMode.REINSTALL);
        ListenableFuture<BackupRestoreController> multiReinstallFlowFuture =
                device.runBackupRestoreFlowAsync(
                        Collections.singletonList(
                                new StorageDomain.Preference("prefs", "key", "val")),
                        java.nio.file.Paths.get("/tmp"),
                        BackupTransportMode.DEVICE_TO_DEVICE,
                        target,
                        AppResetMode.REINSTALL);
        // Simply asserting that async methods compile and exist on the interface for Java
        // consumers.
        org.junit.Assert.assertNull(future);
        org.junit.Assert.assertNull(uninstallFuture);
        org.junit.Assert.assertNull(reinstallFuture);
        org.junit.Assert.assertNull(flowFuture);
        org.junit.Assert.assertNull(crossDeviceFlowFuture);
        org.junit.Assert.assertNull(reinstallFlowFuture);
        org.junit.Assert.assertNull(multiReinstallFlowFuture);
    }
}
