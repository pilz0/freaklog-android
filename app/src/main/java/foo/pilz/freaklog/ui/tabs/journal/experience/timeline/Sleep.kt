package foo.pilz.freaklog.ui.tabs.journal.experience.timeline

import android.content.Context
import androidx.compose.runtime.Immutable
import androidx.compose.ui.graphics.Color
import androidx.health.connect.client.permission.HealthPermission
import androidx.health.connect.client.records.SleepSessionRecord
import foo.pilz.freaklog.ui.utils.hasHealthPermissions
import foo.pilz.freaklog.ui.utils.readHealthRecords
import java.time.Duration
import java.time.Instant
import kotlin.math.max
import kotlin.math.min

const val SLEEP_GRAPH_LINE_HEIGHT = 4.0f
const val SLEEP_GRAPH_LINE_MARGIN_BOTTOM = 5.0f
const val SLEEP_GRAPH_LINE_ROUNDING = 2.0f

enum class SleepStageType {
  Awake {
    override val displayText = "Awake"
    override val displayInTimeline = true
    override val color = Color(0xFFFF9966)
  },
  Sleeping {
    override val displayText = "Asleep"
    override val displayInTimeline = true
    override val color = Color(0xFF3366FF)
  },
  SleepingLight {
    override val displayText = "Light sleep"
    override val displayInTimeline = true
    override val color = Color(0xFF6699FF)
  },
  SleepingDeep {
    override val displayText = "Deep sleep"
    override val displayInTimeline = true
    override val color = Color(0xFF6666FF)
  },
  SleepingREM {
    override val displayText = "REM sleep"
    override val displayInTimeline = true
    override val color = Color(0xFF9933FF)
  },
  Unknown {
    override val displayText = "Unknown sleep state"
    override val displayInTimeline = false
    override val color = Color(0xFF000000)
  };

  abstract val displayText: String
  abstract val displayInTimeline: Boolean
  abstract val color: Color
}

@Immutable
data class SleepStageSample(val start: Instant, val end: Instant, val stage: SleepStageType)

@Immutable
data class SleepSessionSample(val stages: List<SleepStageSample>) {
  val start: Instant? = stages.minOfOrNull { it.start }
  val end: Instant? = stages.maxOfOrNull { it.end }
}

object SleepHealthConnect {
  val permissions: Set<String> =
      setOf(
          HealthPermission.getReadPermission(SleepSessionRecord::class),
          HealthPermission.PERMISSION_READ_HEALTH_DATA_HISTORY,
      )

  suspend fun isPermissionGranted(context: Context): Boolean =
      hasHealthPermissions(context, permissions)

  suspend fun read(context: Context, start: Instant, end: Instant): List<SleepSessionSample> =
      kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
        readHealthRecords(context, SleepSessionRecord::class, start, end.plus(Duration.ofHours(2)))
            .map { record ->
              val stages =
                  if (record.stages.isNotEmpty()) {
                    record.stages.map {
                      SleepStageSample(
                          start = it.startTime,
                          end = it.endTime,
                          stage =
                              when (it.stage) {
                                SleepSessionRecord.STAGE_TYPE_AWAKE,
                                SleepSessionRecord.STAGE_TYPE_AWAKE_IN_BED,
                                SleepSessionRecord.STAGE_TYPE_OUT_OF_BED -> SleepStageType.Awake
                                SleepSessionRecord.STAGE_TYPE_SLEEPING -> SleepStageType.Sleeping
                                SleepSessionRecord.STAGE_TYPE_LIGHT -> SleepStageType.SleepingLight
                                SleepSessionRecord.STAGE_TYPE_DEEP -> SleepStageType.SleepingDeep
                                SleepSessionRecord.STAGE_TYPE_REM -> SleepStageType.SleepingREM
                                else -> SleepStageType.Unknown
                              },
                      )
                    }
                  } else {
                    listOf(
                        SleepStageSample(
                            start = record.startTime,
                            end = record.endTime,
                            stage = SleepStageType.Sleeping,
                        )
                    )
                  }
              SleepSessionSample(stages = stages)
            }
            .filter { it.start != null }
            .sortedBy { it.start }
      }

  fun flattenSleepSessions(sessions: List<SleepSessionSample>) = sessions.flatMap { it.stages }

  fun sleepStateAt(
      samples: List<SleepStageSample>,
      at: Instant,
      withSleepStages: Boolean = false,
  ): SleepStageSample? {
    if (samples.isEmpty()) return null
    var low = 0
    var high = samples.lastIndex
    while (low <= high) {
      val mid = (low + high) ushr 1
      val candidate = samples[mid]
      when {
        candidate.end < at -> low = mid + 1
        candidate.start > at -> high = mid - 1
        else -> {
          val match =
              if (candidate.stage.displayInTimeline) candidate
              else findOverlappingDisplayStage(samples, mid, at)
          return match?.let { collapseSleepStage(it, withSleepStages) }
        }
      }
    }
    return null
  }

  private fun findOverlappingDisplayStage(
      samples: List<SleepStageSample>,
      mid: Int,
      at: Instant,
  ): SleepStageSample? {
    // Scan neighbors in case overlapping stages exist around `at`.
    var i = mid - 1
    while (i >= 0 && samples[i].end >= at) {
      if (samples[i].stage.displayInTimeline && samples[i].start <= at) return samples[i]
      i--
    }
    i = mid + 1
    while (i <= samples.lastIndex && samples[i].start <= at) {
      if (samples[i].stage.displayInTimeline && samples[i].end >= at) return samples[i]
      i++
    }
    return null
  }

  private fun collapseSleepStage(
      sample: SleepStageSample,
      withSleepStages: Boolean,
  ): SleepStageSample {
    if (withSleepStages) return sample
    val collapsed =
        when (sample.stage) {
          SleepStageType.SleepingLight,
          SleepStageType.SleepingDeep,
          SleepStageType.SleepingREM -> SleepStageType.Sleeping
          else -> sample.stage
        }
    return if (collapsed == sample.stage) sample else sample.copy(stage = collapsed)
  }

  data class GraphSleepLineShape(
      val x1: Float,
      val x2: Float,
      val roundLeft: Boolean,
      val roundRight: Boolean,
      val color: Color,
  )

  fun buildGraphShapes(
      sessions: List<SleepSessionSample>,
      startTime: Instant,
      widthInSeconds: Float,
      withSleepStages: Boolean = false,
  ): List<GraphSleepLineShape> {
    if (widthInSeconds <= 0f) return emptyList()
    return sessions.flatMap { sample ->
      sample.stages
          .mapIndexed { index, stage ->
            if (stage.stage.displayInTimeline) {
              GraphSleepLineShape(
                  x1 = Duration.between(startTime, stage.start).seconds / widthInSeconds,
                  x2 = Duration.between(startTime, stage.end).seconds / widthInSeconds,
                  roundLeft =
                      index == 0 ||
                          sample.stages.getOrNull(index - 1)?.stage?.displayInTimeline == false,
                  roundRight =
                      index == sample.stages.lastIndex ||
                          sample.stages.getOrNull(index + 1)?.stage?.displayInTimeline == false,
                  color =
                      if (withSleepStages) stage.stage.color
                      else
                          when (stage.stage) {
                            SleepStageType.SleepingLight -> SleepStageType.Sleeping.color
                            SleepStageType.SleepingDeep -> SleepStageType.Sleeping.color
                            SleepStageType.SleepingREM -> SleepStageType.Sleeping.color
                            else -> stage.stage.color
                          },
              )
            } else null
          }
          .filterNotNull()
          .fold(mutableListOf<GraphSleepLineShape>()) { acc, shape ->
            // collapses consecutive segments of equal color into a single segment
            acc.lastOrNull()?.let { last ->
              if (last.color == shape.color) {
                acc[acc.lastIndex] = last.copy(x2 = shape.x2)
                return@fold acc
              }
            }
            acc.add(shape)
            acc
          }
          .filterNot { (it.x2 < 0f) xor (it.x1 > 1f) } // remove segments that wouldn't be visible
          .let {
            it.mapIndexed { index, shape ->
              shape.copy(
                  // clamp values to 0..1
                  x1 = max(0f, shape.x1),
                  x2 = min(1f, shape.x2),

                  // since we removed out of bounds segments, make sure the first and last segments
                  // are rounded
                  roundLeft = shape.roundLeft || index == 0,
                  roundRight = shape.roundRight || index == it.lastIndex,
              )
            }
          }
    }
  }
}
