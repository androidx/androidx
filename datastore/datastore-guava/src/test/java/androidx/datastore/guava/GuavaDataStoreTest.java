/*
 * Copyright 2024 The Android Open Source Project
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

package androidx.datastore.guava;

import static com.google.common.truth.Truth.assertThat;

import static org.junit.Assert.assertThrows;

import androidx.datastore.core.DataStore;
import androidx.datastore.core.DataStoreFactory;

import com.google.common.util.concurrent.ListenableFuture;

import kotlinx.coroutines.CoroutineScopeKt;
import kotlinx.coroutines.ExecutorsKt;
import kotlinx.coroutines.SupervisorKt;

import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.io.File;
import java.io.IOException;
import java.util.Collections;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.Executor;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

public class GuavaDataStoreTest {
    @Rule
    public TemporaryFolder tempFolder = new TemporaryFolder();

    private static Byte incrementByte(Byte byteIn) {
        return ++byteIn;
    }

    @Test
    public void testGetSingleValue() throws Exception {
        File newFile = tempFolder.newFile();

        GuavaDataStore<Byte> byteStore =
                new GuavaDataStore.Builder<Byte>(new TestingSerializer(), () -> newFile).build();

        ListenableFuture<Byte> firstByte = byteStore.getDataAsync();
        assertThat(firstByte.get()).isEqualTo(0);

        ListenableFuture<Byte> incrementByte = byteStore.updateDataAsync(
                GuavaDataStoreTest::incrementByte);
        assertThat(incrementByte.get()).isEqualTo(1);

        ListenableFuture<Byte> secondByte = byteStore.getDataAsync();
        assertThat(secondByte.get()).isEqualTo(1);
    }

    @Test
    public void testReadFailure() throws Exception {
        File newFile = tempFolder.newFile();
        TestingSerializer testingSerializer = new TestingSerializer();

        GuavaDataStore<Byte> byteStore =
                new GuavaDataStore.Builder<Byte>(testingSerializer, () -> newFile).build();

        testingSerializer.setFailingRead(true);

        Throwable e = assertThrows(ExecutionException.class, () -> byteStore.getDataAsync().get());
        assertThat(e).hasCauseThat().isInstanceOf(IOException.class);

        testingSerializer.setFailingRead(false);

        assertThat(byteStore.getDataAsync().get()).isEqualTo(0);
    }

    @Test
    public void testWriteFailure() throws Exception {
        File newFile = tempFolder.newFile();
        TestingSerializer testingSerializer = new TestingSerializer();

        GuavaDataStore<Byte> byteStore =
                new GuavaDataStore.Builder<Byte>(testingSerializer, () -> newFile).build();

        testingSerializer.setFailingWrite(true);

        ListenableFuture<Byte> incrementByte = byteStore.updateDataAsync(
                GuavaDataStoreTest::incrementByte);
        Throwable e = assertThrows(ExecutionException.class, () -> incrementByte.get());
        assertThat(e).hasCauseThat().isInstanceOf(IOException.class);

        testingSerializer.setFailingWrite(false);

        ListenableFuture<Byte> incrementByte2 = byteStore.updateDataAsync(
                GuavaDataStoreTest::incrementByte);
        assertThat(incrementByte2.get()).isEqualTo((byte) 1);
    }

    @Test
    public void openingSameDataStoreTwice_throwsException() throws Exception {
        File newFile = tempFolder.newFile();
        TestingSerializer testingSerializer = new TestingSerializer();

        GuavaDataStore<Byte> byteGuavaDataStore = new GuavaDataStore.Builder<Byte>(
                testingSerializer,
                () -> newFile).build();

        ListenableFuture<Byte> readFuture1 = byteGuavaDataStore.getDataAsync();
        assertThat(readFuture1.get()).isEqualTo((byte) 0);

        GuavaDataStore<Byte> byteGuavaDataStore2 = new GuavaDataStore.Builder<Byte>(
                testingSerializer, () -> newFile).build();

        ListenableFuture<Byte> readFuture2 = byteGuavaDataStore2.getDataAsync();
        ExecutionException e = assertThrows(ExecutionException.class, () -> readFuture2.get());
        Throwable cause = e.getCause();
        assertThat(cause).isInstanceOf(IllegalStateException.class);
        assertThat(cause).hasMessageThat().contains(
                "There are multiple DataStores active for the same file"
        );
    }

    @Test
    public void testCreateFromDataStore() throws Exception {
        File newFile = tempFolder.newFile();
        TestingSerializer testingSerializer = new TestingSerializer();
        DataStore<Byte> dataStore = DataStoreFactory.INSTANCE.create(
                testingSerializer,
                () -> newFile);
        GuavaDataStore<Byte> byteStore = GuavaDataStore.from(dataStore);

        ListenableFuture<Byte> firstByte = byteStore.getDataAsync();
        assertThat(firstByte.get()).isEqualTo(0);

        ListenableFuture<Byte> incrementByte = byteStore.updateDataAsync(
                GuavaDataStoreTest::incrementByte);
        assertThat(incrementByte.get()).isEqualTo(1);

        ListenableFuture<Byte> secondByte = byteStore.getDataAsync();
        assertThat(secondByte.get()).isEqualTo(1);
    }

    @Test
    public void testCreateFromDataStoreWithExecutor() throws Exception {
        File newFile = tempFolder.newFile();
        TestingSerializer testingSerializer = new TestingSerializer();
        DataStore<Byte> dataStore = DataStoreFactory.INSTANCE.create(
                testingSerializer,
                () -> newFile);
        Executor executor = Executors.newSingleThreadExecutor();

        GuavaDataStore<Byte> byteStore = GuavaDataStore.from(dataStore, executor);

        ListenableFuture<Byte> firstByte = byteStore.getDataAsync();
        assertThat(firstByte.get()).isEqualTo(0);

        ListenableFuture<Byte> incrementByte = byteStore.updateDataAsync(
                GuavaDataStoreTest::incrementByte);
        assertThat(incrementByte.get()).isEqualTo(1);

        ListenableFuture<Byte> secondByte = byteStore.getDataAsync();
        assertThat(secondByte.get()).isEqualTo(1);
    }

    @Test
    public void testBuilder_cachedReadZeroDispatches_andUpdateSingleDispatch() throws Exception {
        File newFile = tempFolder.newFile();
        AtomicInteger dispatchCount = new AtomicInteger(0);
        AtomicReference<Thread> produceFileThread = new AtomicReference<>();
        AtomicReference<Thread> transformThread = new AtomicReference<>();
        ExecutorService executorService = Executors.newSingleThreadExecutor();
        Executor countingExecutor =
                command -> {
                    dispatchCount.incrementAndGet();
                    executorService.execute(command);
                };
        try {
            GuavaDataStore<Byte> byteStore =
                    new GuavaDataStore.Builder<Byte>(
                                    new TestingSerializer(),
                                    () -> {
                                        produceFileThread.set(Thread.currentThread());
                                        return newFile;
                                    })
                            .setExecutor(countingExecutor)
                            .build();

            // Initial read should dispatch produceFile off the calling thread.
            assertThat(byteStore.getDataAsync().get()).isEqualTo((byte) 0);
            assertThat(produceFileThread.get()).isNotEqualTo(Thread.currentThread());

            // Cached read should complete synchronously with zero dispatches.
            dispatchCount.set(0);
            ListenableFuture<Byte> cachedRead = byteStore.getDataAsync();
            assertThat(cachedRead.isDone()).isTrue();
            assertThat(cachedRead.get()).isEqualTo((byte) 0);
            assertThat(dispatchCount.get()).isEqualTo(0);

            // Update should perform a single dispatch and run transform off the calling thread.
            dispatchCount.set(0);
            Byte updated =
                    byteStore
                            .updateDataAsync(
                                    b -> {
                                        transformThread.set(Thread.currentThread());
                                        return incrementByte(b);
                                    })
                            .get();
            assertThat(updated).isEqualTo((byte) 1);
            assertThat(transformThread.get()).isNotEqualTo(Thread.currentThread());
            assertThat(dispatchCount.get()).isEqualTo(1);

            // Subsequent cached read should also complete synchronously with zero dispatches.
            dispatchCount.set(0);
            ListenableFuture<Byte> cachedReadAfterUpdate = byteStore.getDataAsync();
            assertThat(cachedReadAfterUpdate.isDone()).isTrue();
            assertThat(cachedReadAfterUpdate.get()).isEqualTo((byte) 1);
            assertThat(dispatchCount.get()).isEqualTo(0);
        } finally {
            executorService.shutdown();
        }
    }

    @Test
    public void testCreateFromDataStore_defaultUnconfined_avoidsExtraDispatches() throws Exception {
        File newFile = tempFolder.newFile();
        AtomicInteger dispatchCount = new AtomicInteger(0);
        AtomicReference<Thread> transformThread = new AtomicReference<>();
        ExecutorService executorService = Executors.newSingleThreadExecutor();
        Executor countingExecutor =
                command -> {
                    dispatchCount.incrementAndGet();
                    executorService.execute(command);
                };
        try {
            DataStore<Byte> dataStore =
                    DataStoreFactory.INSTANCE.create(
                            new TestingSerializer(),
                            /* corruptionHandler= */ null,
                            Collections.emptyList(),
                            CoroutineScopeKt.CoroutineScope(
                                    ExecutorsKt.from(countingExecutor)
                                            .plus(SupervisorKt.SupervisorJob(null))),
                            () -> newFile);
            GuavaDataStore<Byte> byteStore = GuavaDataStore.from(dataStore);

            // Initial read populates in-memory cache.
            assertThat(byteStore.getDataAsync().get()).isEqualTo((byte) 0);

            // Cached read should complete synchronously with zero dispatches.
            dispatchCount.set(0);
            ListenableFuture<Byte> cachedRead = byteStore.getDataAsync();
            assertThat(cachedRead.isDone()).isTrue();
            assertThat(cachedRead.get()).isEqualTo((byte) 0);
            assertThat(dispatchCount.get()).isEqualTo(0);

            // Update should perform a single dispatch and run transform on DataStore's executor.
            dispatchCount.set(0);
            Byte updated =
                    byteStore
                            .updateDataAsync(
                                    b -> {
                                        transformThread.set(Thread.currentThread());
                                        return incrementByte(b);
                                    })
                            .get();
            assertThat(updated).isEqualTo((byte) 1);
            assertThat(transformThread.get()).isNotEqualTo(Thread.currentThread());
            assertThat(dispatchCount.get()).isEqualTo(1);
        } finally {
            executorService.shutdown();
        }
    }

    @Test
    public void testUpdateDataAsync_dispatchesOntoDataStoreExecutor() throws Exception {
        File newFile = tempFolder.newFile();
        AtomicReference<Thread> dataStoreThread = new AtomicReference<>();
        AtomicReference<Thread> transformThread = new AtomicReference<>();
        AtomicInteger wrapperExecutorDispatches = new AtomicInteger(0);
        ExecutorService dataStoreExecutor =
                Executors.newSingleThreadExecutor(
                        r -> {
                            Thread t = new Thread(r, "datastore-io-thread");
                            dataStoreThread.set(t);
                            return t;
                        });
        ExecutorService wrapperExecutor = Executors.newSingleThreadExecutor();
        Executor countingWrapperExecutor =
                command -> {
                    wrapperExecutorDispatches.incrementAndGet();
                    wrapperExecutor.execute(command);
                };
        try {
            DataStore<Byte> dataStore =
                    DataStoreFactory.INSTANCE.create(
                            new TestingSerializer(),
                            /* corruptionHandler= */ null,
                            Collections.emptyList(),
                            CoroutineScopeKt.CoroutineScope(
                                    ExecutorsKt.from(dataStoreExecutor)
                                            .plus(SupervisorKt.SupervisorJob(null))),
                            () -> newFile);
            GuavaDataStore<Byte> byteStore =
                    GuavaDataStore.from(dataStore, countingWrapperExecutor);

            // Cold updateDataAsync (before any read) must still dispatch onto DataStore's executor
            // thread and not run on the calling thread or the wrapper executor.
            Byte updated =
                    byteStore
                            .updateDataAsync(
                                    b -> {
                                        transformThread.set(Thread.currentThread());
                                        return incrementByte(b);
                                    })
                            .get();
            assertThat(updated).isEqualTo((byte) 1);
            assertThat(transformThread.get()).isSameInstanceAs(dataStoreThread.get());
            assertThat(transformThread.get()).isNotSameInstanceAs(Thread.currentThread());
            assertThat(wrapperExecutorDispatches.get()).isEqualTo(0);

            // Cached read should also complete synchronously without using the wrapper executor.
            ListenableFuture<Byte> cachedRead = byteStore.getDataAsync();
            assertThat(cachedRead.isDone()).isTrue();
            assertThat(cachedRead.get()).isEqualTo((byte) 1);
            assertThat(wrapperExecutorDispatches.get()).isEqualTo(0);
        } finally {
            dataStoreExecutor.shutdown();
            wrapperExecutor.shutdown();
        }
    }
}
