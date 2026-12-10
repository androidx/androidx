/*
 * Copyright 2025 The Android Open Source Project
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

import androidx.abbenchmarking.common.ConfidenceInterval
import com.google.common.truth.Truth.assertThat
import java.io.ByteArrayOutputStream
import java.io.PrintStream
import org.junit.Test

class MicroBenchmarkStatisticsTest {

    // A small tolerance for comparing floating-point numbers.
    private val tolerance = 0.01

    @Test
    fun calculateStatistics_withSignificantDifference() {
        // GIVEN two datasets where set B is consistently ~10% slower than set A.
        val dataA = doubleArrayOf(100.0, 101.0, 99.0, 102.0, 98.0) // mean ~100
        val dataB = doubleArrayOf(110.0, 111.0, 109.0, 112.0, 108.0) // mean ~110

        // WHEN statistics are calculated
        val stats = calculateStatistics(dataA, dataB)

        // THEN the results should reflect the difference
        assertThat(stats.count1).isEqualTo(5)
        assertThat(stats.mean1).isWithin(tolerance).of(100.0)
        assertThat(stats.mean2).isWithin(tolerance).of(110.0)
        assertThat(stats.meanDiffPercent).isWithin(tolerance).of(10.0) // B is 10% slower

        assertThat(stats.median1).isWithin(tolerance).of(100.0)
        assertThat(stats.median2).isWithin(tolerance).of(110.0)
        assertThat(stats.medianDiff).isWithin(tolerance).of(10.0)
        assertThat(stats.medianDiffPercent).isWithin(tolerance).of(10.0)

        // The p-value should be very low, indicating a significant difference.
        assertThat(stats.pValue).isLessThan(0.05)
        // AND confidence intervals should not contain zero
        assertThat(stats.medianDiffCI.lower).isGreaterThan(0.0)
    }

    @Test
    fun calculateStatistics_withNoSignificantDifference() {
        // GIVEN two nearly identical datasets.
        val dataA = doubleArrayOf(100.0, 101.0, 99.0, 102.0, 98.0)
        val dataB = doubleArrayOf(100.1, 101.1, 99.1, 102.1, 98.1)

        // WHEN statistics are calculated
        val stats = calculateStatistics(dataA, dataB)

        // THEN the differences should be minimal
        assertThat(stats.meanDiffPercent).isWithin(tolerance).of(0.1)
        assertThat(stats.medianDiff).isWithin(tolerance).of(0.1)

        // The p-value should be high, indicating no significant difference.
        assertThat(stats.pValue).isGreaterThan(0.05)
        // AND confidence intervals should contain zero
        assertThat(stats.medianDiffCI.lower).isLessThan(0.0)
        assertThat(stats.medianDiffCI.upper).isGreaterThan(0.0)
    }

    @Test
    fun calculateStatistics_handlesImprovement() {
        // GIVEN two datasets where set B is consistently faster than set A.
        val dataA = doubleArrayOf(110.0, 111.0, 109.0, 112.0, 108.0) // mean ~110
        val dataB = doubleArrayOf(100.0, 101.0, 99.0, 102.0, 98.0) // mean ~100

        // WHEN statistics are calculated
        val stats = calculateStatistics(dataA, dataB)

        // THEN the differences should be negative
        assertThat(stats.meanDiffPercent).isWithin(tolerance).of(-9.09) // (100-110)/110
        assertThat(stats.medianDiff).isWithin(tolerance).of(-10.0)
        assertThat(stats.medianDiffPercent).isWithin(tolerance).of(-9.09)
    }

    @Test
    fun confidenceInterval_shouldContainTheMedianDifference() {
        // GIVEN two datasets
        val dataA = doubleArrayOf(100.0, 101.0, 99.0, 102.0, 98.0, 105.0, 95.0)
        val dataB = doubleArrayOf(110.0, 111.0, 109.0, 112.0, 108.0, 115.0, 105.0)

        // WHEN statistics are calculated
        val stats = calculateStatistics(dataA, dataB)

        // THEN the calculated median difference should fall within the confidence interval
        assertThat(stats.medianDiff).isAtLeast(stats.medianDiffCI.lower)
        assertThat(stats.medianDiff).isAtMost(stats.medianDiffCI.upper)
    }

    @Test
    fun calculateAllMetricsStatistics_skipsAllZeroCounters_andKeepsZeroAllocations() {
        val metricsA =
            mapOf(
                "timeNs" to doubleArrayOf(100.0, 101.0, 99.0, 102.0, 98.0),
                "instructions" to doubleArrayOf(0.0, 0.0, 0.0, 0.0, 0.0),
                "l1DMisses" to doubleArrayOf(5316.0, 5320.0, 5312.0, 5318.0, 5314.0),
                "allocationCount" to doubleArrayOf(0.0, 0.0, 0.0, 0.0, 0.0),
            )
        val metricsB =
            mapOf(
                "timeNs" to doubleArrayOf(110.0, 111.0, 109.0, 112.0, 108.0),
                "instructions" to doubleArrayOf(0.0, 0.0, 0.0, 0.0, 0.0),
                "l1DMisses" to doubleArrayOf(5216.0, 5220.0, 5212.0, 5218.0, 5214.0),
                "allocationCount" to doubleArrayOf(0.0, 0.0, 0.0, 0.0, 0.0),
            )

        val allStats = calculateAllMetricsStatistics(metricsA, metricsB)

        assertThat(allStats.keys).containsExactly("timeNs", "l1DMisses", "allocationCount")
        assertThat(allStats).doesNotContainKey("instructions")
        assertThat(allStats.getValue("allocationCount").medianDiffCI)
            .isEqualTo(ConfidenceInterval(0.0, 0.0))
    }

    @Test
    fun printSummary_formatsOutputCorrectly_withMultipleMetrics() {
        val timeStats =
            StatisticsResult(
                count1 = 10,
                min1 = 95.5,
                mean1 = 100.0,
                median1 = 99.0,
                std1 = 5.0,
                count2 = 10,
                min2 = 105.5,
                mean2 = 110.0,
                median2 = 109.0,
                std2 = 6.0,
                minDiff = 10.0,
                minDiffPercent = 10.47,
                meanDiff = 10.0,
                meanDiffPercent = 10.0,
                medianDiff = 10.0,
                medianDiffPercent = 10.101,
                pValue = 0.04,
                medianDiffCI = ConfidenceInterval(8.1, 12.2),
                medianDiffCIPercent = ConfidenceInterval(8.18, 12.32),
            )
        val allocationStats =
            StatisticsResult(
                count1 = 5,
                min1 = 743.0,
                mean1 = 743.0,
                median1 = 743.0,
                std1 = 0.0,
                count2 = 5,
                min2 = 743.0,
                mean2 = 743.0,
                median2 = 743.0,
                std2 = 0.0,
                minDiff = 0.0,
                minDiffPercent = 0.0,
                meanDiff = 0.0,
                meanDiffPercent = 0.0,
                medianDiff = 0.0,
                medianDiffPercent = 0.0,
                pValue = 1.0,
                medianDiffCI = ConfidenceInterval(0.0, 0.0),
                medianDiffCIPercent = ConfidenceInterval(0.0, 0.0),
            )
        val benchmarkName = "MyBenchmarkTest"
        val allStats = mapOf("timeNs" to timeStats, "allocationCount" to allocationStats)

        val originalOut = System.out
        val outContent = ByteArrayOutputStream()
        System.setOut(PrintStream(outContent))

        try {
            printSummary(benchmarkName, allStats)
        } finally {
            System.setOut(originalOut)
        }

        val expectedOutput =
            """
            ================================================================================
                      Statistical Summary for Benchmark: MyBenchmarkTest
            ================================================================================

            --- Comparison for: timeNs ---
                                      | Dataset 1 (Branch A) | Dataset 2 (Branch B)
            ----------------------------------------------------------------
            Count                     | 10                   | 10
            Min (ns)                  | 95.50                | 105.50
            Mean (ns)                 | 100.00               | 110.00
            Median (ns)               | 99.00                | 109.00
            Std. Dev. (ns)            | 5.00                 | 6.00
            Min Difference:           | 10.00 ns (10.47%)
            Mean Difference:          | 10.00 ns (10.00%)
            Median Difference:        | 10.00 ns (10.10%)
            95% CI of Diff:           | [8.10, 12.20] ns ([8.18%, 12.32%])
            P-value (Mann-Whitney U): | 0.0400

            The confidence interval does not contain zero, suggesting a statistically significant difference exists between the medians.

            -------------------------------------------------------


            --- Comparison for: allocationCount ---
                                      | Dataset 1 (Branch A) | Dataset 2 (Branch B)
            ----------------------------------------------------------------
            Count                     | 5                    | 5
            Min                       | 743.00               | 743.00
            Mean                      | 743.00               | 743.00
            Median                    | 743.00               | 743.00
            Std. Dev.                 | 0.00                 | 0.00
            Min Difference:           | 0.00 (0.00%)
            Mean Difference:          | 0.00 (0.00%)
            Median Difference:        | 0.00 (0.00%)
            95% CI of Diff:           | [0.00, 0.00] ([0.00%, 0.00%])
            P-value (Mann-Whitney U): | 1.0000

            The confidence interval contains zero, suggesting no statistically significant difference between the medians.

            -------------------------------------------------------
            """
                .trimIndent()

        val actualOutput = outContent.toString().replace("\r\n", "\n")
        assertThat(actualOutput.trim()).isEqualTo(expectedOutput.trim())
    }

    @Test
    fun printCsvOutput_formatsOutputCorrectly() {
        val timeStats =
            StatisticsResult(
                count1 = 10,
                min1 = 95.5,
                mean1 = 100.0,
                median1 = 99.0,
                std1 = 5.0,
                count2 = 10,
                min2 = 105.5,
                mean2 = 110.0,
                median2 = 109.0,
                std2 = 6.0,
                minDiff = 10.0,
                minDiffPercent = 10.47,
                meanDiff = 10.0,
                meanDiffPercent = 10.0,
                medianDiff = 10.0,
                medianDiffPercent = 10.101,
                pValue = 0.04567,
                medianDiffCI = ConfidenceInterval(8.1, 12.2),
                medianDiffCIPercent = ConfidenceInterval(8.18, 12.32),
            )
        val allocationStats =
            StatisticsResult(
                count1 = 5,
                min1 = 743.0,
                mean1 = 743.0,
                median1 = 743.0,
                std1 = 0.0,
                count2 = 5,
                min2 = 720.0,
                mean2 = 720.0,
                median2 = 720.0,
                std2 = 0.0,
                minDiff = -23.0,
                minDiffPercent = -3.10,
                meanDiff = -23.0,
                meanDiffPercent = -3.10,
                medianDiff = -23.0,
                medianDiffPercent = -3.10,
                pValue = 0.0090,
                medianDiffCI = ConfidenceInterval(-23.0, -23.0),
                medianDiffCIPercent = ConfidenceInterval(-3.10, -3.10),
            )
        val benchmarkName = "MyBenchmarkTest"
        val allStats = mapOf("timeNs" to timeStats, "allocationCount" to allocationStats)

        val originalOut = System.out
        val outContent = ByteArrayOutputStream()
        System.setOut(PrintStream(outContent))

        try {
            printCsvOutput(benchmarkName, allStats)
        } finally {
            System.setOut(originalOut)
        }

        val expectedOutput =
            """
            --- Machine-Readable CSV for Benchmark: MyBenchmarkTest ---
            benchmark_name,metric_name,count,min1,min2,min_diff,min_diff_%,mean1,mean2,mean_diff_%,median1,median2,p-value,median_diff_%,median_diff,median_diff_ci_lower,median_diff_ci_upper,median_diff_ci_lower_%,median_diff_ci_upper_%
            MyBenchmarkTest,timeNs,10,95.50,105.50,10.00,10.47%,100.00,110.00,10.00%,99.00,109.00,0.0457,10.10%,10.00,8.10,12.20,8.18%,12.32%
            MyBenchmarkTest,allocationCount,5,743.00,720.00,-23.00,-3.10%,743.00,720.00,-3.10%,743.00,720.00,0.0090,-3.10%,-23.00,-23.00,-23.00,-3.10%,-3.10%
            -------------------------------------------------------
            """
                .trimIndent()

        val actualOutput = outContent.toString().replace("\r\n", "\n")
        assertThat(actualOutput.trim()).isEqualTo(expectedOutput.trim())
    }

    @Test
    fun printSingleMetricSummary_treatsNegligibleCIAsContainingZero() {
        val stats =
            StatisticsResult(
                count1 = 5,
                min1 = 743.00204,
                mean1 = 743.00204,
                median1 = 743.00204,
                std1 = 0.0,
                count2 = 5,
                min2 = 743.00209,
                mean2 = 743.00271,
                median2 = 743.00209,
                std2 = 0.0014,
                minDiff = 0.00005,
                minDiffPercent = 0.000006,
                meanDiff = 0.00067,
                meanDiffPercent = 0.00009,
                medianDiff = 0.00005,
                medianDiffPercent = 0.000006,
                pValue = 0.0090,
                medianDiffCI = ConfidenceInterval(0.00005, 0.00005),
                medianDiffCIPercent = ConfidenceInterval(0.000006, 0.000006),
            )

        val originalOut = System.out
        val outContent = ByteArrayOutputStream()
        System.setOut(PrintStream(outContent))
        try {
            printSingleMetricSummary("allocationCount", stats)
        } finally {
            System.setOut(originalOut)
        }

        val output = outContent.toString()
        assertThat(output).contains("95% CI of Diff:           | [0.00, 0.00] ([0.00%, 0.00%])")
        assertThat(output)
            .contains(
                "The confidence interval contains zero, suggesting no statistically significant difference between the medians."
            )
    }
}
