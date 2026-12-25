package foo.pilz.freaklog.ui.tabs.journal.experience.timeline

import androidx.health.connect.client.records.OxygenSaturationRecord
import androidx.health.connect.client.records.SkinTemperatureRecord
import androidx.health.connect.client.records.metadata.Metadata
import androidx.health.connect.client.units.TemperatureDelta
import androidx.health.connect.client.units.percent
import assertk.assertThat
import assertk.assertions.containsExactly
import assertk.assertions.isEqualTo
import assertk.assertions.isNull
import java.time.Instant
import java.util.Locale
import org.junit.Test

class VitalsTest {
  private val start: Instant = Instant.parse("2026-01-01T00:00:00Z")

  private fun sample(minutes: Long, value: Double) =
      VitalSample(start.plusSeconds(minutes * 60), value)

  @Test
  fun `small changes stay flat thanks to the minimum deviation`() {
    // SpO2 96 -> 97 with a 3 % minimum spread moves a third of the max height, not all of it.
    val polylines =
        buildVitalPolylines(
            listOf(sample(0, 96.0), sample(1, 97.0)),
            start,
            widthInSeconds = 3600f,
            minDeviation = VitalKind.OXYGEN_SATURATION.minDeviation,
        )
    assertThat(polylines.single()[0].y).isEqualTo(0.5f + 1f / 3f * 0.35f)
    assertThat(polylines.single()[1].y).isEqualTo(0.5f)
  }

  @Test
  fun `nearest value is null inside a gap`() {
    val samples =
        listOf(sample(0, 14.0), sample(1, 15.0), sample(2, 15.0), sample(3, 15.0), sample(60, 16.0))
    assertThat(nearestVitalValue(samples, start.plusSeconds(30))).isEqualTo(14.0)
    assertThat(nearestVitalValue(samples, start.plusSeconds(30 * 60))).isNull()
  }

  @Test
  fun `records map to samples`() {
    val spo2 =
        OxygenSaturationRecord(
            time = start,
            zoneOffset = null,
            percentage = 95.0.percent,
            metadata = Metadata.manualEntry(),
        )
    val skin =
        SkinTemperatureRecord(
            startTime = start,
            startZoneOffset = null,
            endTime = start.plusSeconds(120),
            endZoneOffset = null,
            deltas =
                listOf(
                    SkinTemperatureRecord.Delta(start, TemperatureDelta.celsius(0.2)),
                    SkinTemperatureRecord.Delta(
                        start.plusSeconds(60),
                        TemperatureDelta.celsius(-0.1),
                    ),
                ),
            metadata = Metadata.manualEntry(),
        )
    assertThat(spo2.toVitalSamples()).containsExactly(VitalSample(start, 95.0))
    assertThat(skin.toVitalSamples().map { it.value }).containsExactly(0.2, -0.1)
  }

  @Test
  fun `labels carry their unit`() {
    assertThat(VitalKind.OXYGEN_SATURATION.format(95.6)).isEqualTo("96% SpO₂")
    assertThat(VitalKind.SKIN_TEMPERATURE.format(0.34)).isEqualTo("+0.3 °C skin")
    assertThat(VitalKind.HEART_RATE_VARIABILITY.format(42.4)).isEqualTo("42 ms HRV")
  }

  @Test
  fun `nearest vital value handles boundaries exact matches ties and gaps`() {
    assertThat(nearestVitalValue(emptyList(), start)).isNull()

    val single = listOf(sample(5, 97.0))
    assertThat(nearestVitalValue(single, start.plusSeconds(4 * 60))).isNull()
    assertThat(nearestVitalValue(single, start.plusSeconds(5 * 60))).isEqualTo(97.0)
    assertThat(nearestVitalValue(single, start.plusSeconds(6 * 60))).isNull()

    val samples = listOf(sample(0, 10.0), sample(2, 20.0), sample(4, 30.0), sample(30, 40.0))
    assertThat(nearestVitalValue(samples, start.minusSeconds(1))).isNull()
    assertThat(nearestVitalValue(samples, start.plusSeconds(31 * 60))).isNull()
    assertThat(nearestVitalValue(samples, start.plusSeconds(2 * 60))).isEqualTo(20.0)
    // Midpoint tie between t=0 (10.0) and t=2 (20.0) picks the left sample.
    assertThat(nearestVitalValue(samples, start.plusSeconds(60))).isEqualTo(10.0)
    assertThat(nearestVitalValue(samples, start.plusSeconds(90))).isEqualTo(20.0)
    assertThat(nearestVitalValue(samples, start.plusSeconds(17 * 60))).isNull()
  }

  @Test
  fun `downsampleVitals reduces large series while keeping range and extrema`() {
    val count = 1500
    val stepSeconds = 2L
    val samples =
        (0 until count).map { i ->
          val value =
              when (i) {
                in 0..2 -> 5.0
                in 750..752 -> 200.0
                else -> 50.0
              }
          VitalSample(start.plusSeconds(i * stepSeconds), value)
        }
    val end = samples.last().time
    val downsampled = downsampleVitals(samples, start, end)

    assertThat(downsampled.size < count).isEqualTo(true)
    assertThat(
            downsampled.first().time >= start && downsampled.first().time <= start.plusSeconds(4)
        )
        .isEqualTo(true)
    assertThat(downsampled.last().time <= end && downsampled.last().time >= end.minusSeconds(4))
        .isEqualTo(true)
    assertThat(downsampled.minOf { it.value }).isEqualTo(5.0)
    assertThat(downsampled.maxOf { it.value }).isEqualTo(200.0)
  }

  @Test
  fun `temperatures use the decimal separator of the locale`() {
    val previous = Locale.getDefault()
    try {
      Locale.setDefault(Locale.GERMANY)
      assertThat(VitalKind.BODY_TEMPERATURE.format(37.54)).isEqualTo("37,5 °C")
      Locale.setDefault(Locale.US)
      assertThat(VitalKind.BODY_TEMPERATURE.format(37.54)).isEqualTo("37.5 °C")
    } finally {
      Locale.setDefault(previous)
    }
  }

  @Test
  fun `respiratory rate is rounded`() {
    assertThat(VitalKind.RESPIRATORY_RATE.format(13.5)).isEqualTo("14 breaths/min")
  }

  @Test
  fun `a long gap starts a new line`() {
    val samples = listOf(sample(0, 14.0), sample(1, 15.0), sample(2, 15.0), sample(60, 16.0))
    val polylines = buildVitalPolylines(samples, start, 7200f, minDeviation = 4f)
    assertThat(polylines.map { it.size }).containsExactly(3, 1)
  }

  @Test
  fun `rare measurements are still connected`() {
    val samples = listOf(sample(0, 36.5), sample(60, 36.6), sample(120, 36.7))
    assertThat(buildVitalPolylines(samples, start, 7200f, minDeviation = 0.5f).size).isEqualTo(1)
  }

  @Test
  fun `a line without samples or width is empty`() {
    assertThat(buildVitalPolylines(emptyList(), start, 7200f, 1f)).isEqualTo(emptyList())
    assertThat(buildVitalPolylines(listOf(sample(0, 1.0)), start, 0f, 1f)).isEqualTo(emptyList())
  }

  @Test
  fun `short series are not downsampled`() {
    val samples = List(500) { sample(it.toLong(), it.toDouble()) }
    assertThat(downsampleVitals(samples, start, samples.last().time)).isEqualTo(samples)
  }
}
