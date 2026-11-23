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

package androidx.abbenchmarking.microbenchmarking

import com.google.common.truth.Truth.assertThat
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.PrintStream
import org.junit.After
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class MicroBenchmarkResultFilesTest {

    @get:Rule val tempFolder = TemporaryFolder()
    private lateinit var tempDir: File

    private val originalErr = System.err
    private lateinit var errContent: ByteArrayOutputStream

    @Before
    fun setUpStreams() {
        errContent = ByteArrayOutputStream()
        System.setErr(PrintStream(errContent))
        tempDir = tempFolder.root
    }

    @After
    fun restoreStreams() {
        System.setErr(originalErr)
    }

    private val sampleOutputJson =
        """
        {
            "context": {
                "build": { "device": "bluejay", "model": "Pixel 6a", "version": { "sdk": 36 } }
            },
            "benchmarks": [
                {
                    "name": "fetchAccessibilityNodeInfo",
                    "params": {},
                    "className": "androidx.compose.ui.benchmark.accessibility.AccessibilityBenchmark",
                    "totalRunTimeNs": 3281984255,
                    "metrics": {
                        "timeNs": {
                            "minimum": 84444.21,
                            "maximum": 117841.81,
                            "median": 86079.67,
                            "coefficientOfVariation": 0.14,
                            "runs": [ 89168.63, 86891.57, 86589.85 ]
                        },
                        "instructions": {
                            "minimum": 296667.83,
                            "maximum": 377819.36,
                            "median": 296690.55,
                            "coefficientOfVariation": 0.08,
                            "runs": [ 296691.24, 296689.86, 296691.27 ]
                        },
                        "allocationCount": {
                            "minimum": 743.00,
                            "maximum": 743.00,
                            "median": 743.00,
                            "coefficientOfVariation": 0.0,
                            "runs": [ 743.0, 743.0, 743.0, 743.0, 743.0 ]
                        }
                    },
                    "sampledMetrics": {},
                    "warmupIterations": 2215,
                    "repeatIterations": 997
                }
            ]
        }
        """
            .trimIndent()

    @Test
    fun parseBenchmarkRuns_withValidFile_extractsAllMetrics() {
        val jsonFile = File(tempDir, "benchmark.json").apply { writeText(sampleOutputJson) }

        val result = parseBenchmarkRuns(listOf(jsonFile))

        assertThat(result).hasSize(1)
        assertThat(result.keys).containsExactly("fetchAccessibilityNodeInfo")

        val metrics = result.getValue("fetchAccessibilityNodeInfo")
        assertThat(metrics.keys)
            .containsExactly("timeNs", "instructions", "allocationCount")
            .inOrder()
        assertThat(metrics["timeNs"]).containsExactly(89168.63, 86891.57, 86589.85).inOrder()
        assertThat(metrics["instructions"])
            .containsExactly(296691.24, 296689.86, 296691.27)
            .inOrder()
        assertThat(metrics["allocationCount"])
            .containsExactly(743.0, 743.0, 743.0, 743.0, 743.0)
            .inOrder()
    }

    @Test
    fun extractAndReadBenchmarkData_roundTripsAllMetricsAcrossMultipleRuns() {
        val resultsDir = File(tempDir, "raw").apply { mkdirs() }
        File(resultsDir, "run1.json").writeText(sampleOutputJson)
        val outputCsv = File(tempDir, "revA.csv")

        // Simulate two run_count iterations appending to the same CSV file
        extractBenchmarkTestResult(resultsDir.absolutePath, outputCsv)
        extractBenchmarkTestResult(resultsDir.absolutePath, outputCsv)

        val parsed = getBenchmarkDataFromOutputFile(outputCsv)
        assertThat(parsed.keys).containsExactly("fetchAccessibilityNodeInfo")

        val metrics = parsed.getValue("fetchAccessibilityNodeInfo")
        assertThat(metrics.getValue("timeNs")).hasLength(6)
        assertThat(metrics.getValue("instructions")).hasLength(6)
        assertThat(metrics.getValue("allocationCount")).hasLength(10)
    }

    @Test
    fun parseBenchmarkRuns_withInvalidJson_returnsEmptyMap() {
        val invalidJsonFile =
            File(tempDir, "invalid.json").apply { writeText("{ not a valid json }") }

        val result = parseBenchmarkRuns(listOf(invalidJsonFile))

        assertThat(result).isEmpty()
    }

    @Test
    fun getBenchmarkDataFromOutputFile_withNonexistentFile_returnsEmptyMap() {
        val nonExistentFile = File(tempDir, "non_existent.csv")

        val result = getBenchmarkDataFromOutputFile(nonExistentFile)

        assertThat(result).isEmpty()
        assertThat(errContent.toString()).contains("Error: File not found")
    }

    @Test
    fun getBenchmarkDataFromOutputFile_withMalformedMetricValue_skipsInvalidRow() {
        val csvContent =
            """
            benchmark_name,metric_name,metric_value
            fetchAccessibilityNodeInfo,timeNs,89168.63
            fetchAccessibilityNodeInfo,timeNs,not_a_number
            fetchAccessibilityNodeInfo,allocationCount,743.0
            """
                .trimIndent()
        val csvFile = File(tempDir, "malformed.csv").apply { writeText(csvContent) }

        val result = getBenchmarkDataFromOutputFile(csvFile)

        val metrics = result.getValue("fetchAccessibilityNodeInfo")
        assertThat(metrics["timeNs"]).isEqualTo(doubleArrayOf(89168.63))
        assertThat(metrics["allocationCount"]).isEqualTo(doubleArrayOf(743.0))
        assertThat(errContent.toString()).contains("Warning: Could not parse metric value")
    }
}
