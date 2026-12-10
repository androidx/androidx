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

package androidx.annotation.keep.samples

import androidx.annotation.Sampled
import androidx.annotation.keep.UsesReflectionToConstruct

interface StartupTask

open class PaymentProcessor

class TransactionAccess

@Sampled
fun usesReflectionToConstructSample_default() {
    @UsesReflectionToConstruct(
        classConstant = StartupTask::class,
        parameterTypes = [], // Empty array keeps only the no-arg constructor; omit to keep all.
    )
    fun createTask(className: String): StartupTask {
        return Class.forName(className)
            .asSubclass(StartupTask::class.java)
            .getConstructor()
            .newInstance()
    }
}

@Sampled
fun usesReflectionToConstructSample_parameters() {
    @UsesReflectionToConstruct(
        className = "com.example.PaymentProcessorImpl",
        parameterTypes = [TransactionAccess::class, Long::class],
    )
    fun createPaymentProcessor(
        transactionAccess: TransactionAccess,
        timeoutMs: Long,
    ): PaymentProcessor {
        return Class.forName("com.example.PaymentProcessorImpl")
            .asSubclass(PaymentProcessor::class.java)
            .getConstructor(TransactionAccess::class.java, Long::class.java)
            .newInstance(transactionAccess, timeoutMs)
    }
}
