package uk.commute.railtracker.ui.settings

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TimeInput
import androidx.compose.material3.rememberTimePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import uk.commute.railtracker.domain.model.DirectionMode
import uk.commute.railtracker.domain.model.NotificationSchedule
import kotlin.math.roundToInt

private val DAY_LABELS = listOf(
    1 to "Mon",
    2 to "Tue",
    3 to "Wed",
    4 to "Thu",
    5 to "Fri",
    6 to "Sat",
    7 to "Sun",
)

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun ScheduleEditorDialog(
    initialSchedule: NotificationSchedule?,
    homeCrs: String,
    workCrs: String,
    onSave: (NotificationSchedule) -> Unit,
    onDismiss: () -> Unit,
) {
    val timePickerState = rememberTimePickerState(
        initialHour = initialSchedule?.hour ?: 7,
        initialMinute = initialSchedule?.minute ?: 10,
        is24Hour = true,
    )
    var selectedDays by remember {
        mutableStateOf(initialSchedule?.daysOfWeek ?: NotificationSchedule.WEEKDAYS)
    }
    var thresholdMinutes by remember {
        mutableIntStateOf(initialSchedule?.delayThresholdMinutes ?: NotificationSchedule.DEFAULT_DELAY_THRESHOLD_MINUTES)
    }
    var directionOverride by remember {
        mutableStateOf(initialSchedule?.directionOverride ?: DirectionMode.AUTO_LOCATION)
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Text(
                text = if (initialSchedule == null) "Add Check Schedule" else "Edit Check Schedule",
                fontWeight = FontWeight.SemiBold,
            )
        },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                Text(
                    text = "Check Time (24h)",
                    style = MaterialTheme.typography.labelLarge,
                )
                TimeInput(state = timePickerState)

                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(
                        text = "Days of Week",
                        style = MaterialTheme.typography.labelLarge,
                    )
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        DAY_LABELS.forEach { (isoDay, label) ->
                            val isSelected = isoDay in selectedDays
                            FilterChip(
                                selected = isSelected,
                                onClick = {
                                    selectedDays = if (isSelected) {
                                        selectedDays - isoDay
                                    } else {
                                        selectedDays + isoDay
                                    }
                                },
                                label = { Text(label) },
                            )
                        }
                    }
                }

                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(
                        text = "Direction Override",
                        style = MaterialTheme.typography.labelLarge,
                    )
                    val options = listOf(
                        DirectionMode.AUTO_LOCATION to "Auto",
                        DirectionMode.HOME_TO_WORK to "$homeCrs→$workCrs",
                        DirectionMode.WORK_TO_HOME to "$workCrs→$homeCrs",
                    )
                    SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
                        options.forEachIndexed { idx, (mode, label) ->
                            SegmentedButton(
                                selected = directionOverride == mode,
                                onClick = { directionOverride = mode },
                                shape = SegmentedButtonDefaults.itemShape(idx, options.size),
                            ) {
                                Text(label, maxLines = 1)
                            }
                        }
                    }
                }

                Column {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            text = "Minimum Delay Threshold",
                            style = MaterialTheme.typography.labelLarge,
                        )
                        Text(
                            text = "$thresholdMinutes min",
                            style = MaterialTheme.typography.labelLarge,
                            color = MaterialTheme.colorScheme.primary,
                            fontWeight = FontWeight.Bold,
                        )
                    }
                    Slider(
                        value = thresholdMinutes.toFloat(),
                        onValueChange = {
                            thresholdMinutes = uk.commute.railtracker.domain.logic.DelayThreshold.clamp(it.roundToInt())
                        },
                        valueRange = uk.commute.railtracker.domain.logic.DelayThreshold.MIN_MINUTES.toFloat()..
                            uk.commute.railtracker.domain.logic.DelayThreshold.MAX_MINUTES.toFloat(),
                        steps = uk.commute.railtracker.domain.logic.DelayThreshold.SLIDER_STEPS,
                    )
                }
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    val base = initialSchedule ?: NotificationSchedule(
                        hour = timePickerState.hour,
                        minute = timePickerState.minute,
                    )
                    onSave(
                        base.copy(
                            hour = timePickerState.hour,
                            minute = timePickerState.minute,
                            daysOfWeek = selectedDays.ifEmpty { NotificationSchedule.WEEKDAYS },
                            delayThresholdMinutes = thresholdMinutes,
                            directionOverride = directionOverride,
                        ),
                    )
                },
                enabled = selectedDays.isNotEmpty(),
                shape = RoundedCornerShape(12.dp),
            ) {
                Text("Save")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("Cancel")
            }
        },
    )
}
