package foo.pilz.freaklog.ui.tabs.settings.health

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DatePicker
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SelectableDates
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberDatePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import foo.pilz.freaklog.data.health.FhirPatientDetails
import foo.pilz.freaklog.ui.theme.horizontalPadding
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle

private const val MAX_NAME_LENGTH = 100
private const val FIRST_BIRTH_YEAR = 1900

@Composable
internal fun FhirPatientDetailsRow(
    details: FhirPatientDetails,
    onSave: (FhirPatientDetails) -> Unit,
) {
  var isEditing by rememberSaveable { mutableStateOf(false) }
  Column(
      modifier =
          Modifier.fillMaxWidth()
              .clickable { isEditing = true }
              .padding(horizontal = horizontalPadding, vertical = 8.dp)
  ) {
    Text("Name and date of birth", style = MaterialTheme.typography.bodyLarge)
    val summary =
        listOfNotNull(details.name.ifEmpty { null }, details.birthDate?.toDisplayText())
            .joinToString(" · ")
    Text(
        text = summary.ifEmpty { "Optional: adds your details to the FHIR patient record." },
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
  }
  if (isEditing) {
    FhirPatientDetailsDialog(
        initial = details,
        onSave = {
          onSave(it)
          isEditing = false
        },
        onDismiss = { isEditing = false },
    )
  }
}

@Composable
private fun FhirPatientDetailsDialog(
    initial: FhirPatientDetails,
    onSave: (FhirPatientDetails) -> Unit,
    onDismiss: () -> Unit,
) {
  var name by rememberSaveable { mutableStateOf(initial.name) }
  var birthDate by rememberSaveable { mutableStateOf(initial.birthDate) }
  var isPickingDate by rememberSaveable { mutableStateOf(false) }
  AlertDialog(
      onDismissRequest = onDismiss,
      title = { Text("Name and date of birth") },
      text = {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
          Text(
              "Both are optional. Other apps with medical-record access in Health Connect can " +
                  "read them."
          )
          OutlinedTextField(
              value = name,
              onValueChange = { name = it.take(MAX_NAME_LENGTH) },
              label = { Text("Name (optional)") },
              singleLine = true,
              modifier = Modifier.fillMaxWidth(),
          )
          Row(verticalAlignment = Alignment.CenterVertically) {
            TextButton(onClick = { isPickingDate = true }, modifier = Modifier.weight(1f)) {
              Text(birthDate?.let { "Born ${it.toDisplayText()}" } ?: "Add date of birth")
            }
            if (birthDate != null) {
              TextButton(onClick = { birthDate = null }) { Text("Clear") }
            }
          }
        }
      },
      confirmButton = {
        TextButton(onClick = { onSave(FhirPatientDetails(name.trim(), birthDate)) }) {
          Text("Save")
        }
      },
      dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
  )
  if (isPickingDate) {
    BirthDatePickerDialog(
        initial = birthDate,
        onConfirm = {
          birthDate = it
          isPickingDate = false
        },
        onDismiss = { isPickingDate = false },
    )
  }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun BirthDatePickerDialog(
    initial: LocalDate?,
    onConfirm: (LocalDate) -> Unit,
    onDismiss: () -> Unit,
) {
  val today = remember { LocalDate.now() }
  val todayMillis = remember(today) { today.toUtcMillis() }
  val state =
      rememberDatePickerState(
          initialSelectedDateMillis = initial?.toUtcMillis(),
          yearRange = FIRST_BIRTH_YEAR..today.year,
          selectableDates =
              remember(todayMillis) {
                object : SelectableDates {
                  override fun isSelectableDate(utcTimeMillis: Long): Boolean =
                      utcTimeMillis <= todayMillis
                }
              },
      )
  DatePickerDialog(
      onDismissRequest = onDismiss,
      confirmButton = {
        TextButton(
            onClick = { state.selectedDateMillis?.let { onConfirm(it.toUtcDate()) } },
            enabled = state.selectedDateMillis != null,
        ) {
          Text("Done")
        }
      },
      dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
  ) {
    DatePicker(state = state)
  }
}

private fun LocalDate.toDisplayText(): String =
    format(DateTimeFormatter.ofLocalizedDate(FormatStyle.MEDIUM))

// The Material date pickers work in UTC midnight millis.
private fun LocalDate.toUtcMillis(): Long = atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli()

private fun Long.toUtcDate(): LocalDate =
    Instant.ofEpochMilli(this).atZone(ZoneOffset.UTC).toLocalDate()
