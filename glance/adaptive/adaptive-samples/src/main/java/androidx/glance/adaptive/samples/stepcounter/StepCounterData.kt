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

package androidx.glance.adaptive.samples.stepcounter

import android.content.Context
import android.os.Bundle
import android.util.Log
import androidx.glance.adaptive.core.action.GlanceAdaptiveAction
import androidx.glance.adaptive.core.templates.AdaptiveIcon
import androidx.glance.adaptive.core.templates.AdaptiveText
import androidx.glance.adaptive.core.templates.BarChart
import androidx.glance.adaptive.core.templates.ChartBar
import androidx.glance.adaptive.core.templates.ChartLabel
import androidx.glance.adaptive.core.templates.GlanceAdaptiveTemplate
import androidx.glance.adaptive.core.templates.ProgressRing
import androidx.glance.adaptive.core.templates.TemplateIcon
import androidx.glance.adaptive.core.templates.quickactions.quickActionsTemplate
import androidx.glance.adaptive.core.templates.track.TrackTemplate
import androidx.glance.adaptive.core.templates.track.trackTemplate
import androidx.glance.adaptive.samples.R
import androidx.health.connect.client.HealthConnectClient
import androidx.health.connect.client.HealthConnectFeatures
import androidx.health.connect.client.permission.HealthPermission
import androidx.health.connect.client.records.StepsRecord
import androidx.health.connect.client.request.AggregateGroupByPeriodRequest
import androidx.health.connect.client.time.TimeRangeFilter
import java.text.NumberFormat
import java.time.LocalDate
import java.time.Period
import java.time.format.TextStyle
import java.util.Locale
import kotlinx.coroutines.CancellationException

private const val TAG = "StepCounterData"
private const val STEP_GOAL = 10_000L

/** Reads daily step counts from Health Connect and maps them to a [GlanceAdaptiveTemplate]. */
internal object StepCounterData {
    private val ReadStepsPermission: String = HealthPermission.getReadPermission(StepsRecord::class)

    suspend fun missingPermissions(context: Context): Set<String> {
        if (HealthConnectClient.getSdkStatus(context) != HealthConnectClient.SDK_AVAILABLE) {
            return emptySet()
        }
        return try {
            val client = HealthConnectClient.getOrCreate(context)
            requiredPermissions(client) - client.permissionController.getGrantedPermissions()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.w(TAG, "Failed to check Health Connect permissions", e)
            emptySet()
        }
    }

    suspend fun loadTemplate(context: Context): GlanceAdaptiveTemplate {
        if (HealthConnectClient.getSdkStatus(context) != HealthConnectClient.SDK_AVAILABLE) {
            return unavailableTemplate("Unavailable")
        }
        return try {
            val client = HealthConnectClient.getOrCreate(context)
            val granted = client.permissionController.getGrantedPermissions()
            if (ReadStepsPermission !in granted) {
                return permissionNeededTemplate()
            }

            val today = LocalDate.now()
            val startDate = today.minusDays(6)
            val buckets =
                client.aggregateGroupByPeriod(
                    AggregateGroupByPeriodRequest(
                        metrics = setOf(StepsRecord.COUNT_TOTAL),
                        timeRangeFilter =
                            TimeRangeFilter.between(
                                startDate.atStartOfDay(),
                                today.plusDays(1).atStartOfDay(),
                            ),
                        timeRangeSlicer = Period.ofDays(1),
                    )
                )
            val stepsByDate = buckets.associate {
                it.startTime.toLocalDate() to (it.result[StepsRecord.COUNT_TOTAL] ?: 0L)
            }
            val dailySteps =
                (0L..6L).map { offset ->
                    val date = startDate.plusDays(offset)
                    date to (stepsByDate[date] ?: 0L)
                }
            buildTrackTemplate(dailySteps)
        } catch (e: CancellationException) {
            throw e
        } catch (e: SecurityException) {
            Log.w(TAG, "Missing Health Connect permission", e)
            permissionNeededTemplate()
        } catch (e: Exception) {
            Log.w(TAG, "Failed to read steps from Health Connect", e)
            unavailableTemplate("Open app")
        }
    }

    private fun requiredPermissions(client: HealthConnectClient): Set<String> = buildSet {
        add(ReadStepsPermission)
        if (
            client.features.getFeatureStatus(
                HealthConnectFeatures.FEATURE_READ_HEALTH_DATA_IN_BACKGROUND
            ) == HealthConnectFeatures.FEATURE_STATUS_AVAILABLE
        ) {
            add(HealthPermission.PERMISSION_READ_HEALTH_DATA_IN_BACKGROUND)
        }
    }

    private fun buildTrackTemplate(dailySteps: List<Pair<LocalDate, Long>>): TrackTemplate {
        val formatter = NumberFormat.getIntegerInstance()
        val todaySteps = dailySteps.last().second
        val avgSteps = dailySteps.sumOf { it.second } / dailySteps.size
        val progress = (todaySteps.toFloat() / STEP_GOAL).coerceIn(0f, 1f)
        val percent = ((todaySteps * 100) / STEP_GOAL).coerceAtMost(999)
        val remaining = (STEP_GOAL - todaySteps).coerceAtLeast(0L)
        val locale = Locale.getDefault()
        val bars = dailySteps.map { (date, steps) ->
            val label =
                date.dayOfWeek.getDisplayName(TextStyle.NARROW, locale).ifBlank {
                    date.dayOfWeek.name.take(1)
                }
            ChartBar(
                value = (steps.toFloat() / STEP_GOAL).coerceIn(0f, 1f),
                label = label,
                isEmphasized = steps >= STEP_GOAL,
            )
        }

        return trackTemplate {
            smallVisual(
                ProgressRing(
                    progress = progress,
                    icon = AdaptiveIcon.fromResource(R.drawable.ic_steps),
                )
            )
            primary(AdaptiveText(formatter.format(todaySteps), redactedText = "--"))
            secondary(AdaptiveText("Steps"))
            heroVisual(
                BarChart(
                    bars = bars,
                    startLabel = ChartLabel(AdaptiveText("7 Day Avg")),
                    endLabel =
                        ChartLabel(AdaptiveText(formatter.format(avgSteps), redactedText = "--")),
                )
            )
            supporting {
                add(AdaptiveText("$percent%", redactedText = "--"))
                add(
                    AdaptiveText(
                        if (remaining > 0) "${formatter.format(remaining)} to go" else "Goal met",
                        redactedText = "--",
                    )
                )
            }
        }
    }

    private fun permissionNeededTemplate(): GlanceAdaptiveTemplate = quickActionsTemplate {
        val grantAction =
            GlanceAdaptiveAction.LaunchAction<StepCounterActivity>(
                Bundle().apply {
                    putBoolean(StepCounterActivity.EXTRA_AUTO_REQUEST_PERMISSION, true)
                }
            )
        leading { icon(TemplateIcon.fromResource(R.drawable.ic_permission)) }
        primary { text("Permission needed") }
        secondary { text("Health Connect steps") }
        actions {
            action(TemplateIcon.fromResource(R.drawable.ic_permission), "Grant permission") {
                onClick(grantAction)
            }
        }
    }

    private fun unavailableTemplate(message: String): TrackTemplate = trackTemplate {
        smallVisual(
            ProgressRing(progress = 0f, icon = AdaptiveIcon.fromResource(R.drawable.ic_steps))
        )
        primary(AdaptiveText("--"))
        secondary(AdaptiveText(message))
    }
}
