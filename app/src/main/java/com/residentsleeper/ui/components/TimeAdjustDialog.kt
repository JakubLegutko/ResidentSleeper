package com.residentsleeper.ui.components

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
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.CalendarToday
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.DatePicker
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.ElevatedFilterChip
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.SelectableDates
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TimePicker
import androidx.compose.material3.rememberDatePickerState
import androidx.compose.material3.rememberTimePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.residentsleeper.R
import com.residentsleeper.data.model.DiaperType
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Locale
import java.util.TimeZone

internal fun isSameLocalDay(ts1: Long, ts2: Long): Boolean {
    val c1 = Calendar.getInstance().apply { timeInMillis = ts1 }
    val c2 = Calendar.getInstance().apply { timeInMillis = ts2 }
    return c1.get(Calendar.YEAR) == c2.get(Calendar.YEAR) &&
        c1.get(Calendar.DAY_OF_YEAR) == c2.get(Calendar.DAY_OF_YEAR)
}

private fun localDateToUtcMidnight(localMillis: Long): Long {
    val localCal = Calendar.getInstance().apply { timeInMillis = localMillis }
    return Calendar.getInstance(TimeZone.getTimeZone("UTC")).apply {
        clear()
        set(
            localCal.get(Calendar.YEAR),
            localCal.get(Calendar.MONTH),
            localCal.get(Calendar.DAY_OF_MONTH),
            0,
            0,
            0
        )
        set(Calendar.MILLISECOND, 0)
    }.timeInMillis
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DateSelectorRow(
    selectedTimestamp: Long,
    onTimestampChange: (Long) -> Unit,
    modifier: Modifier = Modifier
) {
    var showDatePicker by remember { mutableStateOf(false) }
    val now = System.currentTimeMillis()
    val isTodaySelected = isSameLocalDay(selectedTimestamp, now)
    val dateFormatter = remember { SimpleDateFormat("EEE, d MMM", Locale.getDefault()) }

    if (showDatePicker) {
        val todayUtcMidnight = remember(now) { localDateToUtcMidnight(now) }
        val initialUtcMidnight = remember(selectedTimestamp) { localDateToUtcMidnight(selectedTimestamp) }
        val datePickerState = rememberDatePickerState(
            initialSelectedDateMillis = initialUtcMidnight,
            selectableDates = object : SelectableDates {
                override fun isSelectableDate(utcTimeMillis: Long): Boolean {
                    return utcTimeMillis <= todayUtcMidnight
                }

                override fun isSelectableYear(year: Int): Boolean {
                    return year <= Calendar.getInstance().get(Calendar.YEAR)
                }
            }
        )

        DatePickerDialog(
            onDismissRequest = { showDatePicker = false },
            confirmButton = {
                TextButton(
                    onClick = {
                        datePickerState.selectedDateMillis?.let { utcMillis ->
                            val utcCal = Calendar.getInstance(TimeZone.getTimeZone("UTC")).apply {
                                timeInMillis = utcMillis
                            }
                            val updatedLocal = Calendar.getInstance().apply {
                                timeInMillis = selectedTimestamp
                                set(Calendar.YEAR, utcCal.get(Calendar.YEAR))
                                set(Calendar.MONTH, utcCal.get(Calendar.MONTH))
                                set(Calendar.DAY_OF_MONTH, utcCal.get(Calendar.DAY_OF_MONTH))
                            }.timeInMillis.coerceAtMost(System.currentTimeMillis())
                            onTimestampChange(updatedLocal)
                        }
                        showDatePicker = false
                    }
                ) {
                    Text(stringResource(R.string.confirm))
                }
            },
            dismissButton = {
                TextButton(onClick = { showDatePicker = false }) {
                    Text(stringResource(R.string.cancel))
                }
            }
        ) {
            DatePicker(state = datePickerState)
        }
    }

    Row(
        modifier = modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        IconButton(
            onClick = {
                val prevCal = Calendar.getInstance().apply {
                    timeInMillis = selectedTimestamp
                    add(Calendar.DAY_OF_YEAR, -1)
                }
                onTimestampChange(prevCal.timeInMillis)
            }
        ) {
            Icon(
                imageVector = Icons.AutoMirrored.Filled.KeyboardArrowLeft,
                contentDescription = stringResource(R.string.dialog_change_date)
            )
        }

        OutlinedButton(
            onClick = { showDatePicker = true },
            modifier = Modifier.weight(1f)
        ) {
            Icon(
                imageVector = Icons.Default.CalendarToday,
                contentDescription = stringResource(R.string.dialog_change_date),
                modifier = Modifier.padding(end = 8.dp)
            )
            Text(text = dateFormatter.format(selectedTimestamp))
        }

        IconButton(
            enabled = !isTodaySelected,
            onClick = {
                val nextCal = Calendar.getInstance().apply {
                    timeInMillis = selectedTimestamp
                    add(Calendar.DAY_OF_YEAR, 1)
                }
                onTimestampChange(nextCal.timeInMillis.coerceAtMost(System.currentTimeMillis()))
            }
        ) {
            Icon(
                imageVector = Icons.AutoMirrored.Filled.KeyboardArrowRight,
                contentDescription = stringResource(R.string.dialog_change_date)
            )
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun TimeAdjustDialog(
    title: String,
    initialTimestamp: Long = System.currentTimeMillis(),
    onDismiss: () -> Unit,
    onTimeSelected: (Long) -> Unit,
    content: (@Composable () -> Unit)? = null
) {
    var selectedTimestamp by remember { mutableStateOf(initialTimestamp) }
    var showCustomPicker by remember { mutableStateOf(false) }

    val timeFormatter = remember { SimpleDateFormat("HH:mm", Locale.getDefault()) }
    val dateTimeFormatter = remember { SimpleDateFormat("EEE d MMM, HH:mm", Locale.getDefault()) }

    key(selectedTimestamp) {
        val cal = remember(selectedTimestamp) {
            Calendar.getInstance().apply { timeInMillis = selectedTimestamp }
        }
        val timePickerState = rememberTimePickerState(
            initialHour = cal.get(Calendar.HOUR_OF_DAY),
            initialMinute = cal.get(Calendar.MINUTE),
            is24Hour = true
        )

        AlertDialog(
            onDismissRequest = onDismiss,
            title = { Text(text = title, style = MaterialTheme.typography.titleLarge) },
            text = {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .verticalScroll(rememberScrollState())
                ) {
                    content?.let {
                        it()
                        Spacer(modifier = Modifier.height(12.dp))
                    }

                    val formattedSelection = if (isSameLocalDay(selectedTimestamp, System.currentTimeMillis())) {
                        timeFormatter.format(selectedTimestamp)
                    } else {
                        dateTimeFormatter.format(selectedTimestamp)
                    }
                    Text(
                        text = stringResource(R.string.dialog_selected_time, formattedSelection),
                        style = MaterialTheme.typography.bodyLarge,
                        color = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.padding(bottom = 8.dp)
                    )

                    DateSelectorRow(
                        selectedTimestamp = selectedTimestamp,
                        onTimestampChange = { selectedTimestamp = it },
                        modifier = Modifier.padding(bottom = 12.dp)
                    )

                    Text(
                        text = stringResource(R.string.dialog_quick_offsets),
                        style = MaterialTheme.typography.labelMedium,
                        modifier = Modifier.padding(bottom = 6.dp)
                    )

                    FlowRow(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        ElevatedFilterChip(
                            selected = false,
                            onClick = { selectedTimestamp = System.currentTimeMillis() },
                            label = { Text(stringResource(R.string.time_now)) }
                        )
                        ElevatedFilterChip(
                            selected = false,
                            onClick = { selectedTimestamp = System.currentTimeMillis() - 10 * 60 * 1000 },
                            label = { Text(stringResource(R.string.time_minus_10m)) }
                        )
                        ElevatedFilterChip(
                            selected = false,
                            onClick = { selectedTimestamp = System.currentTimeMillis() - 20 * 60 * 1000 },
                            label = { Text(stringResource(R.string.time_minus_20m)) }
                        )
                        ElevatedFilterChip(
                            selected = false,
                            onClick = { selectedTimestamp = System.currentTimeMillis() - 30 * 60 * 1000 },
                            label = { Text(stringResource(R.string.time_minus_30m)) }
                        )
                        ElevatedFilterChip(
                            selected = false,
                            onClick = { selectedTimestamp = System.currentTimeMillis() - 60 * 60 * 1000 },
                            label = { Text(stringResource(R.string.time_minus_1h)) }
                        )
                    }

                    Spacer(modifier = Modifier.height(16.dp))

                    OutlinedButton(
                        onClick = { showCustomPicker = !showCustomPicker },
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text(if (showCustomPicker) stringResource(R.string.dialog_hide_custom_clock) else stringResource(R.string.time_custom))
                    }

                    if (showCustomPicker) {
                        Spacer(modifier = Modifier.height(8.dp))
                        TimePicker(state = timePickerState)
                    }
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        val now = System.currentTimeMillis()
                        var finalTimestamp = if (showCustomPicker) {
                            Calendar.getInstance().apply {
                                timeInMillis = selectedTimestamp
                                set(Calendar.HOUR_OF_DAY, timePickerState.hour)
                                set(Calendar.MINUTE, timePickerState.minute)
                                set(Calendar.SECOND, 0)
                                set(Calendar.MILLISECOND, 0)
                            }.timeInMillis
                        } else {
                            selectedTimestamp
                        }
                        if (finalTimestamp > now && isSameLocalDay(selectedTimestamp, now)) {
                            finalTimestamp = Calendar.getInstance().apply {
                                timeInMillis = finalTimestamp
                                add(Calendar.DAY_OF_YEAR, -1)
                            }.timeInMillis
                        }
                        onTimeSelected(finalTimestamp.coerceAtMost(now))
                    }
                ) {
                    Text(stringResource(R.string.confirm))
                }
            },
            dismissButton = {
                TextButton(onClick = onDismiss) {
                    Text(stringResource(R.string.cancel))
                }
            }
        )
    }
}

@Composable
fun DiaperTimeAdjustDialog(
    initialDiaperType: DiaperType,
    initialTimestamp: Long = System.currentTimeMillis(),
    onDismiss: () -> Unit,
    onConfirm: (DiaperType, Long) -> Unit
) {
    var selectedType by remember { mutableStateOf(initialDiaperType) }

    val title = when (selectedType) {
        DiaperType.PEE -> stringResource(R.string.dialog_adjust_pee_time)
        DiaperType.POO -> stringResource(R.string.dialog_adjust_poo_time)
        DiaperType.BOTH -> stringResource(R.string.dialog_adjust_diaper_time)
    }

    TimeAdjustDialog(
        title = title,
        initialTimestamp = initialTimestamp,
        onDismiss = onDismiss,
        onTimeSelected = { finalTimestamp ->
            onConfirm(selectedType, finalTimestamp)
        },
        content = {
            Text(
                text = stringResource(R.string.dialog_diaper_content),
                style = MaterialTheme.typography.labelMedium,
                modifier = Modifier.padding(bottom = 6.dp)
            )
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                if (initialDiaperType == DiaperType.PEE) {
                    ElevatedFilterChip(
                        selected = selectedType == DiaperType.PEE,
                        onClick = { selectedType = DiaperType.PEE },
                        label = { Text(stringResource(R.string.btn_diaper_pee)) }
                    )
                    ElevatedFilterChip(
                        selected = selectedType == DiaperType.BOTH,
                        onClick = { selectedType = DiaperType.BOTH },
                        label = { Text(stringResource(R.string.btn_diaper_both)) }
                    )
                } else {
                    ElevatedFilterChip(
                        selected = selectedType == DiaperType.POO,
                        onClick = { selectedType = DiaperType.POO },
                        label = { Text(stringResource(R.string.btn_diaper_poo)) }
                    )
                    ElevatedFilterChip(
                        selected = selectedType == DiaperType.BOTH,
                        onClick = { selectedType = DiaperType.BOTH },
                        label = { Text(stringResource(R.string.btn_diaper_both)) }
                    )
                }
            }
        }
    )
}
