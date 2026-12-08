/*
 * Copyright (C) 2022 The Android Open Source Project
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
package androidx.health.connect.client.records

import android.os.Build
import androidx.annotation.FloatRange
import androidx.annotation.IntDef
import androidx.annotation.RestrictTo
import androidx.health.connect.client.aggregate.AggregateMetric
import androidx.health.connect.client.impl.platform.records.toPlatformRecord
import androidx.health.connect.client.records.ExerciseSegment.Companion.isSegmentTypeCompatibleWithSessionType
import androidx.health.connect.client.records.ExerciseSessionRecord.Companion.EXERCISE_TYPE_OTHER_WORKOUT
import androidx.health.connect.client.records.metadata.Metadata
import java.time.Duration
import java.time.Instant
import java.time.ZoneOffset

/**
 * Captures any exercise a user does. This can be common fitness exercise like running or different
 * sports.
 *
 * Each record needs a start time and end time. Records don't need to be back-to-back or directly
 * after each other, there can be gaps in between.
 *
 * Example code demonstrate how to read exercise session:
 *
 * @sample androidx.health.connect.client.samples.ReadExerciseSessions
 */
public class ExerciseSessionRecord
internal constructor(
    override val startTime: Instant,
    override val startZoneOffset: ZoneOffset?,
    override val endTime: Instant,
    override val endZoneOffset: ZoneOffset?,
    override val metadata: Metadata,
    /** Type of exercise (e.g. walking, swimming). Required field. */
    @property:ExerciseTypes public val exerciseType: Int,
    /** Title of the session. Optional field. */
    public val title: String? = null,
    /** Additional notes for the session. Optional field. */
    public val notes: String? = null,
    /**
     * [ExerciseSegment]s of the session. Optional field. Time in segments should be within the
     * parent session, and should not overlap with each other.
     */
    public val segments: List<ExerciseSegment> = emptyList(),
    /**
     * [ExerciseLap]s of the session. Optional field. Time in laps should be within the parent
     * session, and should not overlap with each other.
     */
    public val laps: List<ExerciseLap> = emptyList(),

    /**
     * [ExerciseRouteResult] [ExerciseRouteResult] of the session. Location data points of
     * [ExerciseRoute] should be within the parent session, and should be before the end time of the
     * session.
     */
    public val exerciseRouteResult: ExerciseRouteResult = ExerciseRouteResult.NoData(),
    /**
     * The planned exercise session this workout was based upon. Optional field. Requires
     * [androidx.health.connect.client.HealthConnectFeatures.FEATURE_PLANNED_EXERCISE].
     */
    public val plannedExerciseSessionId: String? = null,
    @Suppress("AutoBoxing")
    @get:Suppress("AutoBoxing")
    /**
     * Rate of perceived exertion (RPE) for the session. Must be between 0 and 10.
     *
     * See [ExerciseSegment.rateOfPerceivedExertion]
     */
    @FloatRange(from = 0.0, to = 10.0)
    @get:FloatRange(from = 0.0, to = 10.0)
    public val rateOfPerceivedExertion: Float? = null,
) : IntervalRecord {

    @JvmOverloads
    public constructor(
        startTime: Instant,
        startZoneOffset: ZoneOffset?,
        endTime: Instant,
        endZoneOffset: ZoneOffset?,
        metadata: Metadata,
        /** Type of exercise (e.g. walking, swimming). Required field. */
        exerciseType: Int,
        /** Title of the session. Optional field. */
        title: String? = null,
        /** Additional notes for the session. Optional field. */
        notes: String? = null,
        segments: List<ExerciseSegment> = emptyList(),
        laps: List<ExerciseLap> = emptyList(),
        exerciseRoute: ExerciseRoute? = null,
        /**
         * The planned exercise session this workout was based upon. Optional field. Requires
         * [androidx.health.connect.client.HealthConnectFeatures.FEATURE_PLANNED_EXERCISE].
         */
        plannedExerciseSessionId: String? = null,
        @Suppress("AutoBoxing")
        /** Rate of perceived exertion (RPE) for the session. Must be between 0 and 10. */
        @FloatRange(from = 0.0, to = 10.0)
        rateOfPerceivedExertion: Float? = null,
    ) : this(
        startTime,
        startZoneOffset,
        endTime,
        endZoneOffset,
        metadata,
        exerciseType,
        title,
        notes,
        segments,
        laps,
        exerciseRoute?.let { ExerciseRouteResult.Data(it) } ?: ExerciseRouteResult.NoData(),
        plannedExerciseSessionId,
        rateOfPerceivedExertion,
    )

    init {
        if (
            Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE &&
                isAtLeastSdkExtension21()
        ) {
            @Suppress("CheckReturnValue") this.toPlatformRecord()
        } else {
            require(startTime.isBefore(endTime)) { "startTime must be before endTime." }
            if (segments.isNotEmpty()) {
                val sortedSegments = segments.sortedWith { a, b ->
                    a.startTime.compareTo(b.startTime)
                }
                for (i in 0 until sortedSegments.lastIndex) {
                    require(!sortedSegments[i].endTime.isAfter(sortedSegments[i + 1].startTime)) {
                        "segments can not overlap."
                    }
                }
                // check all segments are within parent session duration
                require(!sortedSegments.first().startTime.isBefore(startTime)) {
                    "segments can not be out of parent time range."
                }
                require(!sortedSegments.last().endTime.isAfter(endTime)) {
                    "segments can not be out of parent time range."
                }
                for (segment in sortedSegments) {
                    require(
                        isSegmentTypeCompatibleWithSessionType(segment.segmentType, exerciseType)
                    ) {
                        "segmentType and sessionType is not compatible."
                    }
                }
            }
            if (laps.isNotEmpty()) {
                val sortedLaps = laps.sortedWith { a, b -> a.startTime.compareTo(b.startTime) }
                for (i in 0 until sortedLaps.lastIndex) {
                    require(!sortedLaps[i].endTime.isAfter(sortedLaps[i + 1].startTime)) {
                        "laps can not overlap."
                    }
                }
                // check all laps are within parent session duration
                require(!sortedLaps.first().startTime.isBefore(startTime)) {
                    "laps can not be out of parent time range."
                }
                require(!sortedLaps.last().endTime.isAfter(endTime)) {
                    "laps can not be out of parent time range."
                }
            }
            if (
                exerciseRouteResult is ExerciseRouteResult.Data &&
                    exerciseRouteResult.exerciseRoute.route.isNotEmpty()
            ) {
                val route = exerciseRouteResult.exerciseRoute.route
                val minTime = route.minBy { it.time }.time
                val maxTime = route.maxBy { it.time }.time
                require(!minTime.isBefore(startTime) && maxTime.isBefore(endTime)) {
                    "route can not be out of parent time range."
                }
            }
            rateOfPerceivedExertion?.let {
                require(it in 0.0..10.0) { "rateOfPerceivedExertion must be in range [0.0, 10.0]." }
            }
        }
    }

    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is ExerciseSessionRecord) return false

        if (exerciseType != other.exerciseType) return false
        if (title != other.title) return false
        if (notes != other.notes) return false
        if (startTime != other.startTime) return false
        if (startZoneOffset != other.startZoneOffset) return false
        if (endTime != other.endTime) return false
        if (endZoneOffset != other.endZoneOffset) return false
        if (metadata != other.metadata) return false
        if (segments != other.segments) return false
        if (laps != other.laps) return false
        if (exerciseRouteResult != other.exerciseRouteResult) return false
        if (rateOfPerceivedExertion != other.rateOfPerceivedExertion) return false

        return true
    }

    override fun hashCode(): Int {
        var result = exerciseType.hashCode()
        result = 31 * result + title.hashCode()
        result = 31 * result + notes.hashCode()
        result = 31 * result + (startZoneOffset?.hashCode() ?: 0)
        result = 31 * result + endTime.hashCode()
        result = 31 * result + (endZoneOffset?.hashCode() ?: 0)
        result = 31 * result + metadata.hashCode()
        result = 31 * result + exerciseRouteResult.hashCode()
        result = 31 * result + rateOfPerceivedExertion.hashCode()
        return result
    }

    override fun toString(): String {
        return "ExerciseSessionRecord(startTime=$startTime, startZoneOffset=$startZoneOffset, endTime=$endTime, endZoneOffset=$endZoneOffset, exerciseType=$exerciseType, title=$title, notes=$notes, metadata=$metadata, segments=$segments, laps=$laps, exerciseRouteResult=$exerciseRouteResult, rateOfPerceivedExertion=$rateOfPerceivedExertion)"
    }

    public companion object {
        /**
         * Metric identifier to retrieve the total exercise time from
         * [androidx.health.connect.client.aggregate.AggregationResult].
         */
        @JvmField
        public val EXERCISE_DURATION_TOTAL: AggregateMetric<Duration> =
            AggregateMetric.durationMetric(
                dataTypeName = "ActiveTime",
                aggregationType = AggregateMetric.AggregationType.TOTAL,
                fieldName = "time",
            )
        // Exercise duration time requires computing total time from ExerciseEvent/Session and not
        // a straightforward Duration aggregation.

        /**
         * Can be used to represent any generic workout that does not fall into a specific category.
         * Any unknown new value definition will also fall automatically into
         * [EXERCISE_TYPE_OTHER_WORKOUT].
         *
         * Next Id: 84.
         */
        public const val EXERCISE_TYPE_OTHER_WORKOUT: Int = 0
        public const val EXERCISE_TYPE_BADMINTON: Int = 2
        public const val EXERCISE_TYPE_BASEBALL: Int = 4
        public const val EXERCISE_TYPE_BASKETBALL: Int = 5
        public const val EXERCISE_TYPE_BIKING: Int = 8
        public const val EXERCISE_TYPE_BIKING_STATIONARY: Int = 9
        public const val EXERCISE_TYPE_BOOT_CAMP: Int = 10
        public const val EXERCISE_TYPE_BOXING: Int = 11
        public const val EXERCISE_TYPE_CALISTHENICS: Int = 13
        public const val EXERCISE_TYPE_CRICKET: Int = 14
        public const val EXERCISE_TYPE_DANCING: Int = 16
        public const val EXERCISE_TYPE_ELLIPTICAL: Int = 25
        public const val EXERCISE_TYPE_EXERCISE_CLASS: Int = 26
        public const val EXERCISE_TYPE_FENCING: Int = 27
        public const val EXERCISE_TYPE_FOOTBALL_AMERICAN: Int = 28
        public const val EXERCISE_TYPE_FOOTBALL_AUSTRALIAN: Int = 29
        public const val EXERCISE_TYPE_FRISBEE_DISC: Int = 31
        public const val EXERCISE_TYPE_GOLF: Int = 32
        public const val EXERCISE_TYPE_GUIDED_BREATHING: Int = 33
        public const val EXERCISE_TYPE_GYMNASTICS: Int = 34
        public const val EXERCISE_TYPE_HANDBALL: Int = 35
        public const val EXERCISE_TYPE_HIGH_INTENSITY_INTERVAL_TRAINING: Int = 36
        public const val EXERCISE_TYPE_HIKING: Int = 37
        public const val EXERCISE_TYPE_ICE_HOCKEY: Int = 38
        public const val EXERCISE_TYPE_ICE_SKATING: Int = 39
        public const val EXERCISE_TYPE_MARTIAL_ARTS: Int = 44
        public const val EXERCISE_TYPE_PADDLING: Int = 46
        public const val EXERCISE_TYPE_PARAGLIDING: Int = 47
        public const val EXERCISE_TYPE_PILATES: Int = 48
        public const val EXERCISE_TYPE_RACQUETBALL: Int = 50
        public const val EXERCISE_TYPE_ROCK_CLIMBING: Int = 51
        public const val EXERCISE_TYPE_ROLLER_HOCKEY: Int = 52
        public const val EXERCISE_TYPE_ROWING: Int = 53
        public const val EXERCISE_TYPE_ROWING_MACHINE: Int = 54
        public const val EXERCISE_TYPE_RUGBY: Int = 55
        public const val EXERCISE_TYPE_RUNNING: Int = 56
        public const val EXERCISE_TYPE_RUNNING_TREADMILL: Int = 57
        public const val EXERCISE_TYPE_SAILING: Int = 58
        public const val EXERCISE_TYPE_SCUBA_DIVING: Int = 59
        public const val EXERCISE_TYPE_SKATING: Int = 60
        public const val EXERCISE_TYPE_SKIING: Int = 61
        public const val EXERCISE_TYPE_SNOWBOARDING: Int = 62
        public const val EXERCISE_TYPE_SNOWSHOEING: Int = 63
        public const val EXERCISE_TYPE_SOCCER: Int = 64
        public const val EXERCISE_TYPE_SOFTBALL: Int = 65
        public const val EXERCISE_TYPE_SQUASH: Int = 66
        public const val EXERCISE_TYPE_STAIR_CLIMBING: Int = 68
        public const val EXERCISE_TYPE_STAIR_CLIMBING_MACHINE: Int = 69
        public const val EXERCISE_TYPE_STRENGTH_TRAINING: Int = 70
        public const val EXERCISE_TYPE_STRETCHING: Int = 71
        public const val EXERCISE_TYPE_SURFING: Int = 72
        public const val EXERCISE_TYPE_SWIMMING_OPEN_WATER: Int = 73
        public const val EXERCISE_TYPE_SWIMMING_POOL: Int = 74
        public const val EXERCISE_TYPE_TABLE_TENNIS: Int = 75
        public const val EXERCISE_TYPE_TENNIS: Int = 76
        public const val EXERCISE_TYPE_VOLLEYBALL: Int = 78
        public const val EXERCISE_TYPE_WALKING: Int = 79
        public const val EXERCISE_TYPE_WATER_POLO: Int = 80
        public const val EXERCISE_TYPE_WEIGHTLIFTING: Int = 81
        public const val EXERCISE_TYPE_WHEELCHAIR: Int = 82
        public const val EXERCISE_TYPE_YOGA: Int = 83

        @RestrictTo(RestrictTo.Scope.LIBRARY)
        @JvmField
        public val EXERCISE_TYPE_STRING_TO_INT_MAP: Map<String, Int> =
            mapOf(
                "back_extension" to EXERCISE_TYPE_CALISTHENICS,
                "badminton" to EXERCISE_TYPE_BADMINTON,
                "barbell_shoulder_press" to EXERCISE_TYPE_STRENGTH_TRAINING,
                "baseball" to EXERCISE_TYPE_BASEBALL,
                "basketball" to EXERCISE_TYPE_BASKETBALL,
                "bench_press" to EXERCISE_TYPE_STRENGTH_TRAINING,
                "bench_sit_up" to EXERCISE_TYPE_CALISTHENICS,
                "biking" to EXERCISE_TYPE_BIKING,
                "biking_stationary" to EXERCISE_TYPE_BIKING_STATIONARY,
                "boot_camp" to EXERCISE_TYPE_BOOT_CAMP,
                "boxing" to EXERCISE_TYPE_BOXING,
                "burpee" to EXERCISE_TYPE_CALISTHENICS,
                "cricket" to EXERCISE_TYPE_CRICKET,
                "crunch" to EXERCISE_TYPE_CALISTHENICS,
                "dancing" to EXERCISE_TYPE_DANCING,
                "deadlift" to EXERCISE_TYPE_STRENGTH_TRAINING,
                "dumbbell_curl_left_arm" to EXERCISE_TYPE_STRENGTH_TRAINING,
                "dumbbell_curl_right_arm" to EXERCISE_TYPE_STRENGTH_TRAINING,
                "dumbbell_front_raise" to EXERCISE_TYPE_STRENGTH_TRAINING,
                "dumbbell_lateral_raise" to EXERCISE_TYPE_STRENGTH_TRAINING,
                "dumbbell_triceps_extension_left_arm" to EXERCISE_TYPE_STRENGTH_TRAINING,
                "dumbbell_triceps_extension_right_arm" to EXERCISE_TYPE_STRENGTH_TRAINING,
                "dumbbell_triceps_extension_two_arm" to EXERCISE_TYPE_STRENGTH_TRAINING,
                "elliptical" to EXERCISE_TYPE_ELLIPTICAL,
                "exercise_class" to EXERCISE_TYPE_EXERCISE_CLASS,
                "fencing" to EXERCISE_TYPE_FENCING,
                "football_american" to EXERCISE_TYPE_FOOTBALL_AMERICAN,
                "football_australian" to EXERCISE_TYPE_FOOTBALL_AUSTRALIAN,
                "forward_twist" to EXERCISE_TYPE_CALISTHENICS,
                "frisbee_disc" to EXERCISE_TYPE_FRISBEE_DISC,
                "golf" to EXERCISE_TYPE_GOLF,
                "guided_breathing" to EXERCISE_TYPE_GUIDED_BREATHING,
                "gymnastics" to EXERCISE_TYPE_GYMNASTICS,
                "handball" to EXERCISE_TYPE_HANDBALL,
                "hiking" to EXERCISE_TYPE_HIKING,
                "ice_hockey" to EXERCISE_TYPE_ICE_HOCKEY,
                "ice_skating" to EXERCISE_TYPE_ICE_SKATING,
                "jumping_jack" to EXERCISE_TYPE_HIGH_INTENSITY_INTERVAL_TRAINING,
                "jump_rope" to EXERCISE_TYPE_HIGH_INTENSITY_INTERVAL_TRAINING,
                "lat_pull_down" to EXERCISE_TYPE_STRENGTH_TRAINING,
                "lunge" to EXERCISE_TYPE_CALISTHENICS,
                "martial_arts" to EXERCISE_TYPE_MARTIAL_ARTS,
                "paddling" to EXERCISE_TYPE_PADDLING,
                "para_gliding" to
                    EXERCISE_TYPE_PARAGLIDING, // Historic typo in whs with para_gliding
                "pilates" to EXERCISE_TYPE_PILATES,
                "plank" to EXERCISE_TYPE_CALISTHENICS,
                "racquetball" to EXERCISE_TYPE_RACQUETBALL,
                "rock_climbing" to EXERCISE_TYPE_ROCK_CLIMBING,
                "roller_hockey" to EXERCISE_TYPE_ROLLER_HOCKEY,
                "rowing" to EXERCISE_TYPE_ROWING,
                "rowing_machine" to EXERCISE_TYPE_ROWING_MACHINE,
                "rugby" to EXERCISE_TYPE_RUGBY,
                "running" to EXERCISE_TYPE_RUNNING,
                "running_treadmill" to EXERCISE_TYPE_RUNNING_TREADMILL,
                "sailing" to EXERCISE_TYPE_SAILING,
                "scuba_diving" to EXERCISE_TYPE_SCUBA_DIVING,
                "skating" to EXERCISE_TYPE_SKATING,
                "skiing" to EXERCISE_TYPE_SKIING,
                "snowboarding" to EXERCISE_TYPE_SNOWBOARDING,
                "snowshoeing" to EXERCISE_TYPE_SNOWSHOEING,
                "soccer" to EXERCISE_TYPE_SOCCER,
                "softball" to EXERCISE_TYPE_SOFTBALL,
                "squash" to EXERCISE_TYPE_SQUASH,
                "squat" to EXERCISE_TYPE_CALISTHENICS,
                "stair_climbing" to EXERCISE_TYPE_STAIR_CLIMBING,
                "stair_climbing_machine" to EXERCISE_TYPE_STAIR_CLIMBING_MACHINE,
                "stretching" to EXERCISE_TYPE_STRETCHING,
                "surfing" to EXERCISE_TYPE_SURFING,
                "swimming_open_water" to EXERCISE_TYPE_SWIMMING_OPEN_WATER,
                "swimming_pool" to EXERCISE_TYPE_SWIMMING_POOL,
                "table_tennis" to EXERCISE_TYPE_TABLE_TENNIS,
                "tennis" to EXERCISE_TYPE_TENNIS,
                "upper_twist" to EXERCISE_TYPE_CALISTHENICS,
                "volleyball" to EXERCISE_TYPE_VOLLEYBALL,
                "walking" to EXERCISE_TYPE_WALKING,
                "water_polo" to EXERCISE_TYPE_WATER_POLO,
                "weightlifting" to EXERCISE_TYPE_WEIGHTLIFTING,
                "wheelchair" to EXERCISE_TYPE_WHEELCHAIR,
                "workout" to EXERCISE_TYPE_OTHER_WORKOUT,
                "yoga" to EXERCISE_TYPE_YOGA,

                // These should always be at the end so reverse mapping are correct.
                "calisthenics" to EXERCISE_TYPE_CALISTHENICS,
                "high_intensity_interval_training" to
                    EXERCISE_TYPE_HIGH_INTENSITY_INTERVAL_TRAINING,
                "strength_training" to EXERCISE_TYPE_STRENGTH_TRAINING,
            )

        @RestrictTo(RestrictTo.Scope.LIBRARY)
        @JvmField
        public val EXERCISE_TYPE_INT_TO_STRING_MAP: Map<Int, String> =
            EXERCISE_TYPE_STRING_TO_INT_MAP.entries.associateBy({ it.value }, { it.key })
    }

    /** List of supported activities on Health Platform. */
    @Retention(AnnotationRetention.SOURCE)
    @RestrictTo(RestrictTo.Scope.LIBRARY)
    @IntDef(
        value =
            [
                EXERCISE_TYPE_BADMINTON,
                EXERCISE_TYPE_BASEBALL,
                EXERCISE_TYPE_BASKETBALL,
                EXERCISE_TYPE_BIKING,
                EXERCISE_TYPE_BIKING_STATIONARY,
                EXERCISE_TYPE_BOOT_CAMP,
                EXERCISE_TYPE_BOXING,
                EXERCISE_TYPE_CALISTHENICS,
                EXERCISE_TYPE_CRICKET,
                EXERCISE_TYPE_DANCING,
                EXERCISE_TYPE_ELLIPTICAL,
                EXERCISE_TYPE_EXERCISE_CLASS,
                EXERCISE_TYPE_FENCING,
                EXERCISE_TYPE_FOOTBALL_AMERICAN,
                EXERCISE_TYPE_FOOTBALL_AUSTRALIAN,
                EXERCISE_TYPE_FRISBEE_DISC,
                EXERCISE_TYPE_GOLF,
                EXERCISE_TYPE_GUIDED_BREATHING,
                EXERCISE_TYPE_GYMNASTICS,
                EXERCISE_TYPE_HANDBALL,
                EXERCISE_TYPE_HIGH_INTENSITY_INTERVAL_TRAINING,
                EXERCISE_TYPE_HIKING,
                EXERCISE_TYPE_ICE_HOCKEY,
                EXERCISE_TYPE_ICE_SKATING,
                EXERCISE_TYPE_MARTIAL_ARTS,
                EXERCISE_TYPE_PADDLING,
                EXERCISE_TYPE_PARAGLIDING,
                EXERCISE_TYPE_PILATES,
                EXERCISE_TYPE_RACQUETBALL,
                EXERCISE_TYPE_ROCK_CLIMBING,
                EXERCISE_TYPE_ROLLER_HOCKEY,
                EXERCISE_TYPE_ROWING,
                EXERCISE_TYPE_ROWING_MACHINE,
                EXERCISE_TYPE_RUGBY,
                EXERCISE_TYPE_RUNNING,
                EXERCISE_TYPE_RUNNING_TREADMILL,
                EXERCISE_TYPE_SAILING,
                EXERCISE_TYPE_SCUBA_DIVING,
                EXERCISE_TYPE_SKATING,
                EXERCISE_TYPE_SKIING,
                EXERCISE_TYPE_SNOWBOARDING,
                EXERCISE_TYPE_SNOWSHOEING,
                EXERCISE_TYPE_SOCCER,
                EXERCISE_TYPE_SOFTBALL,
                EXERCISE_TYPE_SQUASH,
                EXERCISE_TYPE_STAIR_CLIMBING,
                EXERCISE_TYPE_STAIR_CLIMBING_MACHINE,
                EXERCISE_TYPE_STRENGTH_TRAINING,
                EXERCISE_TYPE_STRETCHING,
                EXERCISE_TYPE_SURFING,
                EXERCISE_TYPE_SWIMMING_OPEN_WATER,
                EXERCISE_TYPE_SWIMMING_POOL,
                EXERCISE_TYPE_TABLE_TENNIS,
                EXERCISE_TYPE_TENNIS,
                EXERCISE_TYPE_VOLLEYBALL,
                EXERCISE_TYPE_WALKING,
                EXERCISE_TYPE_WATER_POLO,
                EXERCISE_TYPE_WEIGHTLIFTING,
                EXERCISE_TYPE_WHEELCHAIR,
                EXERCISE_TYPE_OTHER_WORKOUT,
                EXERCISE_TYPE_YOGA,
            ]
    )
    public annotation class ExerciseTypes
}
