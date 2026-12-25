/*
 * Copyright (c) 2023. Isaak Hanimann.
 * This file is part of PsychonautWiki Journal.
 *
 * PsychonautWiki Journal is free software: you can redistribute it and/or modify
 * it under the terms of the GNU General Public License as published by
 * the Free Software Foundation, either version 3 of the License, or (at
 * your option) any later version.
 *
 * PsychonautWiki Journal is distributed in the hope that it will be useful,
 * but WITHOUT ANY WARRANTY; without even the implied warranty of
 * MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the
 * GNU General Public License for more details.
 *
 * You should have received a copy of the GNU General Public License
 * along with PsychonautWiki Journal.  If not, see https://www.gnu.org/licenses/gpl-3.0.en.html.
 */

package foo.pilz.freaklog.ui.tabs.journal.experience.components

import androidx.compose.foundation.layout.Column
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.tooling.preview.Preview
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import java.time.Duration
import java.time.Instant
import java.time.temporal.ChronoUnit
import kotlin.math.abs
import kotlinx.coroutines.delay

/** Now, ticking slower the further [referenceTime] is away and only while the screen is visible. */
@Composable
internal fun rememberAdaptiveNow(referenceTime: Instant): Instant {
  val now: MutableState<Instant> = remember(referenceTime) { mutableStateOf(Instant.now()) }
  val lifecycleOwner = LocalLifecycleOwner.current
  LaunchedEffect(referenceTime, lifecycleOwner) {
    lifecycleOwner.lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
      while (true) {
        val current = Instant.now()
        now.value = current
        val absMinutes = abs(Duration.between(referenceTime, current).toMinutes())
        val delayMs =
            when {
              absMinutes < 60 -> 10_000L
              absMinutes < 24 * 60 -> 60_000L
              absMinutes < 30 * 24 * 60 -> 300_000L
              else -> break
            }
        delay(delayMs)
      }
    }
  }
  return now.value
}

@Composable
fun TimeRelativeToNowText(
    time: Instant,
    style: TextStyle = MaterialTheme.typography.bodyMedium,
) {
  val now = rememberAdaptiveNow(time)
  val isInPast = time < now
  val relativeTime =
      if (isInPast) {
        getDurationText(fromInstant = time, toInstant = now) + " ago"
      } else {
        "in " + getDurationText(fromInstant = time, toInstant = now)
      }
  Text(
      text = relativeTime,
      style = style,
  )
}

@Preview(showBackground = true)
@Composable
fun TimeRelativeToNowTextPreview() {
  Column {
    val dateTime1 = remember { Instant.now().minus(5, ChronoUnit.HOURS) }
    val dateTime2 = remember { Instant.now().minus(30, ChronoUnit.MINUTES) }
    TimeRelativeToNowText(time = dateTime1)
    TimeRelativeToNowText(time = dateTime2)
  }
}
