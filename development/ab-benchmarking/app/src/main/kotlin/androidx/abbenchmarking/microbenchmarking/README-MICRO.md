# Local A/B MicroBenchmark Automation Tool

## Usage

The script is executed via Gradle from the `development/ab-benchmarking` directory.

```bash
./gradlew :app:runMicrobenchmark --args="<rev_a> <rev_b> <module> <benchmarkTest> [options]"
```

### Finding device serial
To find the serial ID of all connected devices, run the following ADB command in your terminal:
```bash
adb devices
```
The output will list your connected devices. The string in the first column is the serial ID.
```
List of devices attached
emulator-5554   device
123456789ABCDEF device
```

### Command-Line Arguments

The script accepts the following positional arguments in order:

1.  `rev_a` (String): The first Git revision to test (e.g., a branch, commit hash, tag, or `HEAD`).
2.  `rev_b` (String): The second Git revision to test.
3.  `module` (String): The Gradle module path containing the benchmark test.
    *   *Example*: `compose:ui:ui-benchmark`
4.  `benchmark_test` (String): The fully qualified class name of the benchmark test to run.
    *   *Example*: `androidx.compose.ui.benchmark.accessibility.AccessibilityBenchmark`
    *   **Note**: To run a single method within a test class, use the format `ClassName#methodName`.
    *   *Example*: `androidx.compose.ui.benchmark.ModifiersBenchmark#full[clickable_1x]`

### Options

*   `--run_count` (Int): The number of times the entire test suite should be run on *each* revision to gather a sample set. For example, a `run_count` of 10 will result in 10 test executions on `rev_a` and 10 on `rev_b`. Defaults to `1`.
*   `--iteration_count` (Int): The number of internal iterations the benchmark framework should perform in a single test run. This is passed directly to the `androidx.benchmark.iterations` argument. Defaults to `50`.
*   `--cpu_events` (String): Optional CPU performance counter events to collect on rooted devices (passed to `androidx.benchmark.cpuEventCounter.events`, e.g., `Instructions,CpuCycles,L1DMisses`). Must be a comma-separated list with no spaces, since `build.gradle.kts` splits `--args` on spaces. Valid event names: `Instructions`, `CpuCycles`, `L1DReferences`, `L1DMisses`, `BranchInstructions`, `BranchMisses`, `L1IReferences`, `L1IMisses`. By default, AndroidX measures `Instructions,L1DMisses,BranchMisses`.
*   `--serial` (String): The serial ID of the target Android device to use for benchmarking. This is **required** if more than one device is connected. Use the `adb devices` command to find the ID.
*   `--output_path` (String): The path where temporary and final result files should be stored. This includes intermediate CSV files, the final `.metadata.json` file, and a histogram plot. Defaults to `~/androidx-main/frameworks/support/development/ab-benchmarking/app/build/benchmark-results/`.

## Example Commands

### Comparing Branches

Here is an example that compares the `main` branch against a feature branch named `my-perf-fix`.

```bash
./gradlew :app:runMicrobenchmark --args="main my-perf-fix compose:ui:ui-benchmark androidx.compose.ui.benchmark.accessibility.AccessibilityBenchmark --run_count 5 --iteration_count 1000 --serial emulator-5554"
```

### Comparing a Commit Against its Parent

To measure the impact of the very last commit on the current branch, you can compare `HEAD` with its parent, `HEAD~1`.

```bash
./gradlew :app:runMicrobenchmark --args="HEAD~1 HEAD compose:ui:ui-benchmark androidx.compose.ui.benchmark.accessibility.AccessibilityBenchmark --run_count 3 --iteration_count 1500 --serial 123456789ABCDEF"
```

### Comparing a Single Benchmark Method

To isolate the performance of a specific method within a benchmark class, use the `#` separator.

```bash
./gradlew :app:runMicrobenchmark --args="main my-perf-fix compose:ui:ui-benchmark androidx.compose.ui.benchmark.accessibility.AccessibilityBenchmark#mySpecificTest --run_count 5 --iteration_count 500 --serial 123456789ABCDEF"
```

## Interpreting the Output

The tool produces four forms of output: a human-readable summary, machine-readable CSV output, a metadata JSON file, and histogram plots.

### Statistical Summary

The summary provides descriptive statistics for each captured metric (e.g., `timeNs`, `instructions`, `allocationCount`) from both datasets (revisions) and an analysis of their difference.

```
================================================================================
          Statistical Summary for Benchmark: fetchAccessibilityNodeInfo
================================================================================

--- Comparison for: timeNs ---
                          | Dataset 1 (Branch A) | Dataset 2 (Branch B)
----------------------------------------------------------------
Count                     | 50                   | 50
Min (ns)                  | 83365.71             | 85421.24
Mean (ns)                 | 89132.51             | 89590.62
Median (ns)               | 86473.42             | 87297.35
Std. Dev. (ns)            | 9501.41              | 6782.40
Min Difference:           | 2055.53 ns (2.47%)
Mean Difference:          | 458.11 ns (0.51%)
Median Difference:        | 823.93 ns (0.95%)
95% CI of Diff:           | [117.10, 1614.85] ns ([0.14%, 1.87%])
P-value (Mann-Whitney U): | 0.0086

The confidence interval does not contain zero, suggesting a statistically significant difference exists between the medians.

-------------------------------------------------------


--- Comparison for: instructions ---
                          | Dataset 1 (Branch A) | Dataset 2 (Branch B)
----------------------------------------------------------------
Count                     | 50                   | 50
Min                       | 295454.12            | 295741.06
Mean                      | 296301.65            | 296917.99
Median                    | 295475.26            | 295754.06
Std. Dev.                 | 2505.81              | 3135.31
Min Difference:           | 286.95 (0.10%)
Mean Difference:          | 616.34 (0.21%)
Median Difference:        | 278.81 (0.09%)
95% CI of Diff:           | [274.62, 282.05] ([0.09%, 0.10%])
P-value (Mann-Whitney U): | 0.0000

The confidence interval does not contain zero, suggesting a statistically significant difference exists between the medians.

-------------------------------------------------------


--- Comparison for: l1DMisses ---
                          | Dataset 1 (Branch A) | Dataset 2 (Branch B)
----------------------------------------------------------------
Count                     | 50                   | 50
Min                       | 5466.94              | 5379.39
Mean                      | 5500.51              | 5415.19
Median                    | 5484.60              | 5398.15
Std. Dev.                 | 50.51                | 53.79
Min Difference:           | -87.55 (-1.60%)
Mean Difference:          | -85.32 (-1.55%)
Median Difference:        | -86.45 (-1.58%)
95% CI of Diff:           | [-95.33, -79.93] ([-1.74%, -1.46%])
P-value (Mann-Whitney U): | 0.0000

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
P-value (Mann-Whitney U): | 0.3472

The confidence interval contains zero, suggesting no statistically significant difference between the medians.

-------------------------------------------------------
```

*   **Descriptive Statistics**: `Count`, `Min`, `Mean`, `Median`, and `Std. Dev.` provide a basic overview of the metric distributions for each revision.
*   **Median Difference**: Shows the absolute and percentage change between the median of Rev B and Rev A. A negative value indicates a performance improvement (Rev B is faster).
*   **95% CI of Diff (BCa Bootstrap)**: The 95% Bias-Corrected and Accelerated (BCa) bootstrap confidence interval for the median difference.
    *   If this interval **does not** contain zero, there is strong evidence that a real performance difference exists.
    *   If this interval **does** contain zero, the observed difference may be due to random chance.
*   **P-value**: The result of the Mann-Whitney U Test.
    *   A p-value less than `0.05` indicates a **statistically significant** difference between the two revisions.
    *   A p-value greater than or equal to `0.05` suggests no statistically significant difference was detected.

### Machine-Readable CSV

One CSV line per metric is printed for easy parsing by other scripts or for logging results.

```
--- Machine-Readable CSV for Benchmark: fetchAccessibilityNodeInfo ---
benchmark_name,metric_name,count,min1,min2,min_diff,min_diff_%,mean1,mean2,mean_diff_%,median1,median2,p-value,median_diff_%,median_diff,median_diff_ci_lower,median_diff_ci_upper,median_diff_ci_lower_%,median_diff_ci_upper_%
fetchAccessibilityNodeInfo,timeNs,50,83365.71,85421.24,2055.53,2.47%,89132.51,89590.62,0.51%,86473.42,87297.35,0.0086,0.95%,823.93,117.10,1614.85,0.14%,1.87%
fetchAccessibilityNodeInfo,instructions,50,295454.12,295741.06,286.95,0.10%,296301.65,296917.99,0.21%,295475.26,295754.06,0.0000,0.09%,278.81,274.62,282.05,0.09%,0.10%
fetchAccessibilityNodeInfo,l1DMisses,50,5466.94,5379.39,-87.55,-1.60%,5500.51,5415.19,-1.55%,5484.60,5398.15,0.0000,-1.58%,-86.45,-95.33,-79.93,-1.74%,-1.46%
fetchAccessibilityNodeInfo,allocationCount,5,743.00,743.00,0.00,0.00%,743.00,743.00,0.00%,743.00,743.00,0.3472,0.00%,0.00,0.00,0.00,0.00%,0.00%
-------------------------------------------------------
```
*   `benchmark_name`: The name of the benchmark test method.
*   `metric_name`: The name of the metric.
*   `count`: The number of measurements taken for each revision.
*   `min1`: The minimum metric value for revision A.
*   `min2`: The minimum metric value for revision B.
*   `min_diff`: The absolute difference in minimums (min2 - min1).
*   `min_diff_%`: The percentage difference in minimums.
*   `mean1`: The mean (average) value for revision A.
*   `mean2`: The mean (average) value for revision B.
*   `mean_diff_%`: The percentage difference in means.
*   `median1`: Median of the baseline revision (A).
*   `median2`: Median of the comparison revision (B).
*   `p-value`: The p-value from the Mann-Whitney U test.
*   `median_diff_%`: The percentage difference in medians (`(median2 - median1) / median1`).
*   `median_diff`: The absolute difference in medians (`median2 - median1`).
*   `median_diff_ci_lower`: The lower bound of the 95% BCa confidence interval for the median difference.
*   `median_diff_ci_upper`: The upper bound of the 95% BCa confidence interval for the median difference.
*   `median_diff_ci_lower_%`: The lower bound of the BCa confidence interval as a percentage.
*   `median_diff_ci_upper_%`: The upper bound of the BCa confidence interval as a percentage.

### Metadata File

A JSON file named `metadata.json` is created in the output directory. It contains information about the benchmark run, including:
*   Timestamp of the execution
*   Git revision information (name and commit hash)
*   Device information
*   Input parameters for the run

### Histogram Plot

A PNG image file named `<benchmark_name>_<metric_name>_histogram.png` is created in the output directory, where benchmark_name is the name of the benchmark test method.
This plot visualizes the distribution of each metric for both revisions, making it easier to spot differences in performance.
**Note**: The `<path_to_output_dir>` is the value passed to the `--output_path` parameter.
If this parameter is not specified, it defaults to `~/androidx-main/frameworks/support/development/ab-benchmarking/app/build/benchmark-results/`.
```
--- Generating Histogram Plots for Benchmark: fetchAccessibilityNodeInfo ---
Saved histogram for fetchAccessibilityNodeInfo - timeNs to: <path_to_output_dir>/fetchAccessibilityNodeInfo_timeNs_histogram.png
Saved histogram for fetchAccessibilityNodeInfo - instructions to: <path_to_output_dir>/fetchAccessibilityNodeInfo_instructions_histogram.png
Saved histogram for fetchAccessibilityNodeInfo - l1DMisses to: <path_to_output_dir>/fetchAccessibilityNodeInfo_l1DMisses_histogram.png
Saved histogram for fetchAccessibilityNodeInfo - allocationCount to: <path_to_output_dir>/fetchAccessibilityNodeInfo_allocationCount_histogram.png
-------------------------------------------------------
```
