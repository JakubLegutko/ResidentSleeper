package com.residentsleeper.ui.settings

import android.Manifest
import android.content.Intent
import android.net.Uri
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.FileDownload
import androidx.compose.material.icons.filled.FileUpload
import androidx.compose.material.icons.filled.SystemUpdate
import androidx.compose.material.icons.filled.TableChart
import com.residentsleeper.domain.FeedingIntervalCalculationResult
import com.residentsleeper.domain.WakeWindowCalculationResult
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.DatePicker
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExposedDropdownMenuBox
import androidx.compose.material3.ExposedDropdownMenuDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.rememberDatePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.residentsleeper.R
import com.residentsleeper.data.model.BabyProfile
import com.residentsleeper.domain.WakeWindowCalculator
import com.residentsleeper.ui.components.AppUpdateDialog
import com.residentsleeper.ui.components.GenderSelectionRow
import com.residentsleeper.update.AppUpdateInfo
import com.residentsleeper.update.AppUpdateManager
import com.residentsleeper.update.UpdateCheckResult
import com.residentsleeper.ui.components.ProfileSwitcherDialog
import com.residentsleeper.ui.components.getDisplayColor
import com.residentsleeper.ui.components.getIcon
import com.residentsleeper.util.LocaleHelper
import kotlinx.coroutines.launch
import java.io.BufferedReader
import java.io.InputStreamReader
import java.text.SimpleDateFormat
import java.util.Locale

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsScreen(
    viewModel: SettingsViewModel,
    onNavigateBack: () -> Unit
) {
    val state by viewModel.uiState.collectAsState()
    val syncState by viewModel.syncState.collectAsState()
    val context = LocalContext.current
    val coroutineScope = rememberCoroutineScope()
    val dateFormatter = remember { SimpleDateFormat("dd MMMM yyyy", Locale.getDefault()) }
    val isDark = isSystemInDarkTheme()

    var showDatePicker by remember { mutableStateOf(false) }
    var showDayStartHourDialog by remember { mutableStateOf(false) }
    var calendarMenuExpanded by remember { mutableStateOf(false) }
    var showProfileSwitcher by remember { mutableStateOf(false) }
    var pendingImportJson by remember { mutableStateOf<String?>(null) }
    var importReplaceOption by remember { mutableStateOf(false) } // false = merge, true = replace
    var profileToDelete by remember { mutableStateOf<BabyProfile?>(null) }
    var isCheckingUpdate by remember { mutableStateOf(false) }
    var availableUpdate by remember { mutableStateOf<AppUpdateInfo?>(null) }

    var nameText by remember(state.activeProfile.id) { mutableStateOf(state.activeProfile.name) }
    LaunchedEffect(state.activeProfile.name) {
        if (nameText != state.activeProfile.name) {
            nameText = state.activeProfile.name
        }
    }

    val calendarPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestMultiplePermissions()
    ) {
        viewModel.loadProfile()
    }

    // File picker for import
    val importFileLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri: Uri? ->
        if (uri != null) {
            try {
                val inputStream = context.contentResolver.openInputStream(uri)
                val reader = BufferedReader(InputStreamReader(inputStream))
                val jsonString = reader.readText()
                reader.close()
                pendingImportJson = jsonString
            } catch (e: Exception) {
                Toast.makeText(context, context.getString(R.string.import_failed), Toast.LENGTH_LONG).show()
            }
        }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(text = stringResource(R.string.nav_settings), fontWeight = FontWeight.Bold) },
                navigationIcon = {
                    IconButton(onClick = onNavigateBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = stringResource(R.string.content_desc_back))
                    }
                }
            )
        }
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .verticalScroll(rememberScrollState())
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            // Section 1: Child Profiles
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = stringResource(R.string.settings_child_profiles),
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold
                )
                TextButton(onClick = { showProfileSwitcher = true }) {
                    Icon(Icons.Default.Add, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(modifier = Modifier.size(4.dp))
                    Text(stringResource(R.string.settings_manage))
                }
            }

            Card(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(16.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
            ) {
                Column(
                    modifier = Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    state.allProfiles.forEach { profile ->
                        val isActive = profile.id == state.activeProfile.id
                        val ageWeeks = WakeWindowCalculator.calculateAgeInWeeks(profile.birthTimestamp)

                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable { viewModel.switchProfile(profile.id) }
                                .padding(vertical = 4.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Text(
                                        text = profile.name,
                                        style = MaterialTheme.typography.titleMedium,
                                        fontWeight = if (isActive) FontWeight.Bold else FontWeight.Normal
                                    )
                                    Spacer(modifier = Modifier.size(6.dp))
                                    Icon(
                                        imageVector = profile.gender.getIcon(),
                                        contentDescription = null,
                                        modifier = Modifier.size(18.dp),
                                        tint = profile.gender.getDisplayColor(isDark)
                                    )
                                    if (isActive) {
                                        Spacer(modifier = Modifier.size(8.dp))
                                        Text(
                                            text = stringResource(R.string.settings_active_marker),
                                            style = MaterialTheme.typography.labelSmall,
                                            color = MaterialTheme.colorScheme.primary,
                                            fontWeight = FontWeight.Bold
                                        )
                                    }
                                }
                                Text(
                                    text = stringResource(R.string.settings_weeks_old_born, ageWeeks, dateFormatter.format(profile.birthTimestamp)),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }

                            if (state.allProfiles.size > 1 && !isActive) {
                                IconButton(onClick = { profileToDelete = profile }) {
                                    Icon(
                                        imageVector = Icons.Default.Delete,
                                        contentDescription = stringResource(R.string.content_desc_delete_profile),
                                        tint = MaterialTheme.colorScheme.error.copy(alpha = 0.7f)
                                    )
                                }
                            }
                        }
                    }
                }
            }

            // Section 2: Active Profile Details
            Text(
                text = stringResource(R.string.settings_active_child_details, state.activeProfile.name),
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold
            )

            Card(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(16.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
            ) {
                Column(
                    modifier = Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    OutlinedTextField(
                        value = nameText,
                        onValueChange = {
                            nameText = it
                            viewModel.updateActiveProfileName(it)
                        },
                        label = { Text(stringResource(R.string.settings_child_name)) },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )

                    Text(
                        text = stringResource(R.string.settings_birth_date),
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    OutlinedButton(
                        onClick = { showDatePicker = true },
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text(dateFormatter.format(state.activeProfile.birthTimestamp))
                    }

                    Spacer(modifier = Modifier.height(4.dp))

                    Text(
                        text = stringResource(R.string.gender_label),
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    GenderSelectionRow(
                        selectedGender = state.activeProfile.gender,
                        onGenderSelected = { viewModel.updateActiveProfileGender(it) }
                    )
                }
            }

            // Section 3: Cycle Calculations
            Text(
                text = stringResource(R.string.settings_cycle_calculations),
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold
            )

            Card(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(16.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
            ) {
                Column(
                    modifier = Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Text(
                        text = stringResource(R.string.settings_wake_window),
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )

                    val isAutoWake = state.activeProfile.customWakeWindowMinutes == null
                    val customWake = state.activeProfile.customWakeWindowMinutes

                    Row(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        FilterChip(
                            selected = isAutoWake,
                            onClick = { viewModel.updateWakeWindow(null) },
                            label = { Text(stringResource(R.string.settings_auto_age)) }
                        )
                        FilterChip(
                            selected = customWake == 60,
                            onClick = { viewModel.updateWakeWindow(60) },
                            label = { Text("60 min") }
                        )
                        FilterChip(
                            selected = customWake == 75,
                            onClick = { viewModel.updateWakeWindow(75) },
                            label = { Text("75 min") }
                        )
                        FilterChip(
                            selected = customWake == 90,
                            onClick = { viewModel.updateWakeWindow(90) },
                            label = { Text("90 min") }
                        )
                        if (customWake != null && customWake !in listOf(60, 75, 90)) {
                            FilterChip(
                                selected = true,
                                onClick = { },
                                label = { Text("${customWake} min", fontWeight = FontWeight.Bold) }
                            )
                        }
                    }

                    val wakePreview = state.autoWakeWindowPreview
                    if (isAutoWake && wakePreview != null) {
                        val autoStatusText = if (wakePreview.usedHistoricalData) {
                            stringResource(
                                R.string.wake_auto_status_dynamic,
                                wakePreview.recommendedWakeWindowMinutes,
                                wakePreview.sampleCount
                            )
                        } else {
                            stringResource(
                                R.string.wake_auto_status_guideline,
                                wakePreview.recommendedWakeWindowMinutes
                            )
                        }
                        Text(
                            text = autoStatusText,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.padding(start = 2.dp)
                        )
                    }

                    OutlinedButton(
                        onClick = { viewModel.showWakeWindowCalculationDetails() },
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(12.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Default.AutoAwesome,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(
                            text = stringResource(R.string.btn_auto_calculate_wake),
                            fontWeight = FontWeight.SemiBold
                        )
                    }

                    Spacer(modifier = Modifier.height(4.dp))

                    Text(
                        text = stringResource(R.string.settings_feeding_interval),
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )

                    val isAutoFeeding = state.activeProfile.customFeedingIntervalMinutes == null
                    val customInterval = state.activeProfile.customFeedingIntervalMinutes

                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Row(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            FilterChip(
                                selected = isAutoFeeding,
                                onClick = { viewModel.updateFeedingInterval(null) },
                                label = { Text(stringResource(R.string.settings_auto_age)) }
                            )

                            FilterChip(
                                selected = customInterval == 120,
                                onClick = { viewModel.updateFeedingInterval(120) },
                                label = { Text("2.0 hours") }
                            )

                            FilterChip(
                                selected = customInterval == 150,
                                onClick = { viewModel.updateFeedingInterval(150) },
                                label = { Text("2.5 hours") }
                            )
                        }

                        Row(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            FilterChip(
                                selected = customInterval == 180,
                                onClick = { viewModel.updateFeedingInterval(180) },
                                label = { Text("3.0 hours") }
                            )

                            if (customInterval != null && customInterval !in listOf(120, 150, 180)) {
                                val h = customInterval / 60
                                val m = customInterval % 60
                                val customLabel = if (m == 0) "${h}h" else "${h}h ${m}m"
                                FilterChip(
                                    selected = true,
                                    onClick = { },
                                    label = { Text(customLabel, fontWeight = FontWeight.Bold) }
                                )
                            }
                        }
                    }

                    val preview = state.autoFeedingIntervalPreview
                    if (isAutoFeeding && preview != null) {
                        val autoStatusText = if (preview.usedHistoricalData) {
                            stringResource(
                                R.string.feeding_auto_status_dynamic,
                                preview.recommendedIntervalMinutes,
                                preview.sampleCount
                            )
                        } else {
                            stringResource(
                                R.string.feeding_auto_status_guideline,
                                preview.recommendedIntervalMinutes
                            )
                        }
                        Text(
                            text = autoStatusText,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.padding(start = 2.dp)
                        )
                    }

                    OutlinedButton(
                        onClick = { viewModel.showFeedingCalculationDetails() },
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(12.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Default.AutoAwesome,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(
                            text = stringResource(R.string.btn_auto_calculate_feeding),
                            fontWeight = FontWeight.SemiBold
                        )
                    }

                    Spacer(modifier = Modifier.height(4.dp))

                    Text(
                        text = stringResource(R.string.settings_day_start_hour),
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )

                    OutlinedButton(
                        onClick = { showDayStartHourDialog = true },
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text(
                            text = String.format(
                                Locale.getDefault(),
                                "%02d:00%s",
                                state.activeProfile.dayStartHour,
                                if (state.activeProfile.dayStartHour == 7) " ${stringResource(R.string.settings_default_marker)}" else ""
                            )
                        )
                    }

                    Spacer(modifier = Modifier.height(8.dp))

                    Text(
                        text = stringResource(R.string.settings_night_feeding),
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Text(
                        text = stringResource(R.string.settings_night_feeding_desc),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = stringResource(R.string.settings_notify_optional_night),
                            style = MaterialTheme.typography.bodyMedium,
                            modifier = Modifier.weight(1f)
                        )
                        Switch(
                            checked = state.activeProfile.notifyForOptionalNightFeeds,
                            onCheckedChange = { viewModel.toggleNotifyForOptionalNightFeeds(it) }
                        )
                    }
                }
            }

            // Section 4: Alerts & Google Calendar Sync
            Text(
                text = stringResource(R.string.settings_alerts_calendar),
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold
            )

            Card(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(16.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
            ) {
                Column(
                    modifier = Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(16.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = stringResource(R.string.settings_notifications),
                                style = MaterialTheme.typography.bodyLarge,
                                fontWeight = FontWeight.SemiBold
                            )
                            Text(
                                text = stringResource(R.string.settings_notify_advance),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        Switch(
                            checked = state.activeProfile.enablePushNotifications,
                            onCheckedChange = { viewModel.togglePushNotifications(it) }
                        )
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = stringResource(R.string.settings_calendar_sync),
                                style = MaterialTheme.typography.bodyLarge,
                                fontWeight = FontWeight.SemiBold
                            )
                            Text(
                                text = stringResource(R.string.settings_calendar_desc),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        Switch(
                            checked = state.activeProfile.enableCalendarSync,
                            onCheckedChange = { enabled ->
                                if (enabled && !state.hasCalendarPermission) {
                                    calendarPermissionLauncher.launch(
                                        arrayOf(
                                            Manifest.permission.READ_CALENDAR,
                                            Manifest.permission.WRITE_CALENDAR
                                        )
                                    )
                                } else {
                                    viewModel.toggleCalendarSync(enabled)
                                }
                            }
                        )
                    }

                    if (state.activeProfile.enableCalendarSync && state.hasCalendarPermission) {
                        val selectedCal = state.availableCalendars.find { it.id == state.activeProfile.selectedCalendarId }
                        ExposedDropdownMenuBox(
                            expanded = calendarMenuExpanded,
                            onExpandedChange = { calendarMenuExpanded = !calendarMenuExpanded }
                        ) {
                            OutlinedTextField(
                                value = selectedCal?.let { "${it.displayName} (${it.accountName})" } ?: stringResource(R.string.settings_select_calendar),
                                onValueChange = {},
                                readOnly = true,
                                label = { Text(stringResource(R.string.settings_choose_calendar)) },
                                trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(expanded = calendarMenuExpanded) },
                                modifier = Modifier
                                    .menuAnchor()
                                    .fillMaxWidth()
                            )
                            ExposedDropdownMenu(
                                expanded = calendarMenuExpanded,
                                onDismissRequest = { calendarMenuExpanded = false }
                            ) {
                                state.availableCalendars.forEach { calItem ->
                                    DropdownMenuItem(
                                        text = { Text("${calItem.displayName} (${calItem.accountName})") },
                                        onClick = {
                                            viewModel.selectCalendar(calItem.id)
                                            calendarMenuExpanded = false
                                        }
                                    )
                                }
                            }
                        }
                    }
                }
            }

            // Language Selection
            Text(
                text = stringResource(R.string.settings_language),
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold
            )

            Card(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(16.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
            ) {
                Column(
                    modifier = Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    val currentLang = remember { LocaleHelper.getCurrentLanguage(context) }
                    var selectedLang by remember { mutableStateOf(currentLang) }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        FilterChip(
                            selected = selectedLang == LocaleHelper.LANG_SYSTEM,
                            onClick = {
                                selectedLang = LocaleHelper.LANG_SYSTEM
                                LocaleHelper.setLanguage(context, LocaleHelper.LANG_SYSTEM)
                            },
                            label = { Text(stringResource(R.string.lang_system)) }
                        )
                        FilterChip(
                            selected = selectedLang == LocaleHelper.LANG_EN,
                            onClick = {
                                selectedLang = LocaleHelper.LANG_EN
                                LocaleHelper.setLanguage(context, LocaleHelper.LANG_EN)
                            },
                            label = { Text(stringResource(R.string.lang_en)) }
                        )
                        FilterChip(
                            selected = selectedLang == LocaleHelper.LANG_PL,
                            onClick = {
                                selectedLang = LocaleHelper.LANG_PL
                                LocaleHelper.setLanguage(context, LocaleHelper.LANG_PL)
                            },
                            label = { Text(stringResource(R.string.lang_pl)) }
                        )
                    }
                }
            }

            // Time & Chart Format
            Text(
                text = stringResource(R.string.settings_time_format),
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold
            )

            Card(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(16.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
            ) {
                Column(
                    modifier = Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Text(
                        text = stringResource(R.string.settings_time_format_desc),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        FilterChip(
                            selected = !state.activeProfile.use12HourFormat,
                            onClick = { viewModel.updateTimeFormat(false) },
                            label = { Text(stringResource(R.string.time_format_24h)) }
                        )
                        FilterChip(
                            selected = state.activeProfile.use12HourFormat,
                            onClick = { viewModel.updateTimeFormat(true) },
                            label = { Text(stringResource(R.string.time_format_12h)) }
                        )
                    }

                    Spacer(modifier = Modifier.height(8.dp))

                    Text(
                        text = stringResource(R.string.settings_duration_format),
                        style = MaterialTheme.typography.bodyMedium,
                        fontWeight = FontWeight.SemiBold
                    )
                    Text(
                        text = stringResource(R.string.settings_duration_format_desc),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        FilterChip(
                            selected = !state.activeProfile.useHhMmFormat,
                            onClick = { viewModel.updateDurationFormat(false) },
                            label = { Text(stringResource(R.string.duration_format_minutes)) }
                        )
                        FilterChip(
                            selected = state.activeProfile.useHhMmFormat,
                            onClick = { viewModel.updateDurationFormat(true) },
                            label = { Text(stringResource(R.string.duration_format_hh_mm)) }
                        )
                    }
                }
            }

            // Section 5: Data Portability & Backup
            Text(
                text = stringResource(R.string.settings_data_portability),
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold
            )

            Card(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(16.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
            ) {
                Column(
                    modifier = Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    // Export JSON
                    Button(
                        onClick = {
                            coroutineScope.launch {
                                val json = viewModel.getJsonExportData()
                                val sendIntent = Intent(Intent.ACTION_SEND).apply {
                                    type = "application/json"
                                    putExtra(Intent.EXTRA_TEXT, json)
                                    putExtra(Intent.EXTRA_TITLE, "ResidentSleeper_Backup.json")
                                }
                                context.startActivity(Intent.createChooser(sendIntent, context.getString(R.string.settings_export_json_chooser)))
                            }
                        },
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Icon(Icons.Default.FileDownload, contentDescription = null)
                        Spacer(modifier = Modifier.size(8.dp))
                        Text(stringResource(R.string.btn_export_json))
                    }

                    // Export CSV
                    OutlinedButton(
                        onClick = {
                            coroutineScope.launch {
                                val csv = viewModel.getCsvExportData()
                                val sendIntent = Intent(Intent.ACTION_SEND).apply {
                                    type = "text/csv"
                                    putExtra(Intent.EXTRA_TEXT, csv)
                                    putExtra(Intent.EXTRA_TITLE, "ResidentSleeper_Events.csv")
                                }
                                context.startActivity(Intent.createChooser(sendIntent, context.getString(R.string.settings_export_csv_chooser)))
                            }
                        },
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Icon(Icons.Default.TableChart, contentDescription = null)
                        Spacer(modifier = Modifier.size(8.dp))
                        Text(stringResource(R.string.btn_export_csv))
                    }

                    // Import Backup
                    OutlinedButton(
                        onClick = {
                            importFileLauncher.launch(arrayOf("application/json", "text/*"))
                        },
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Icon(Icons.Default.FileUpload, contentDescription = null)
                        Spacer(modifier = Modifier.size(8.dp))
                        Text(stringResource(R.string.btn_import_json))
                    }
                }
            }

            // Family Cloud Sync Section
            FamilySyncSection(
                syncState = syncState,
                onSignInClick = { viewModel.signInWithGoogle(context) },
                onCreateHouseholdClick = { viewModel.createHousehold() },
                onJoinHouseholdClick = { code -> viewModel.requestJoinHousehold(code) },
                onConfirmJoin = { code, replaceLocal -> viewModel.confirmJoinHousehold(code, replaceLocal) },
                onDismissPendingJoin = { viewModel.dismissPendingJoin() },
                onSyncNowClick = { viewModel.syncNow() },
                onRegenerateInviteCodeClick = { viewModel.regenerateInviteCode() },
                onAddAllowedEmail = { email -> viewModel.addAllowedEmail(email) },
                onRemoveAllowedEmail = { email -> viewModel.removeAllowedEmail(email) },
                onLeaveHouseholdClick = { viewModel.leaveHousehold() },
                onSignOutClick = { viewModel.signOut(context) },
                onClearError = { viewModel.clearSyncError() }
            )

            // App Updates Section
            Text(
                text = stringResource(R.string.settings_app_updates),
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold
            )

            Card(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(16.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
            ) {
                Column(
                    modifier = Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Text(
                        text = stringResource(R.string.settings_current_version, AppUpdateManager.currentVersionName(context)),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    OutlinedButton(
                        enabled = !isCheckingUpdate,
                        onClick = {
                            isCheckingUpdate = true
                            coroutineScope.launch {
                                val result = AppUpdateManager.checkForUpdate(context, force = true)
                                isCheckingUpdate = false
                                when (result) {
                                    is UpdateCheckResult.UpdateAvailable -> availableUpdate = result.info
                                    UpdateCheckResult.UpToDate -> {
                                        Toast.makeText(
                                            context,
                                            context.getString(R.string.update_up_to_date),
                                            Toast.LENGTH_SHORT
                                        ).show()
                                    }
                                    is UpdateCheckResult.Error -> {
                                        Toast.makeText(
                                            context,
                                            context.getString(R.string.update_check_failed),
                                            Toast.LENGTH_LONG
                                        ).show()
                                    }
                                }
                            }
                        },
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Icon(Icons.Default.SystemUpdate, contentDescription = null)
                        Spacer(modifier = Modifier.size(8.dp))
                        Text(
                            if (isCheckingUpdate) {
                                stringResource(R.string.update_checking)
                            } else {
                                stringResource(R.string.btn_check_for_updates)
                            }
                        )
                    }
                }
            }

            Spacer(modifier = Modifier.height(24.dp))
        }
    }

    // Profile Switcher Dialog
    if (showProfileSwitcher) {
        ProfileSwitcherDialog(
            currentProfileId = state.activeProfile.id,
            profiles = state.allProfiles,
            onDismiss = { showProfileSwitcher = false },
            onSelectProfile = { profileId ->
                viewModel.switchProfile(profileId)
                showProfileSwitcher = false
            },
            onAddProfile = { name, birthDate, gender ->
                viewModel.addProfile(name, birthDate, gender)
                showProfileSwitcher = false
            }
        )
    }

    // Date Picker Dialog
    if (showDatePicker) {
        val datePickerState = rememberDatePickerState(
            initialSelectedDateMillis = state.activeProfile.birthTimestamp
        )
        DatePickerDialog(
            onDismissRequest = { showDatePicker = false },
            confirmButton = {
                TextButton(
                    onClick = {
                        datePickerState.selectedDateMillis?.let {
                            viewModel.updateBirthDate(it)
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

    // Import Options Dialog (Merge vs Replace)
    pendingImportJson?.let { jsonStr ->
        AlertDialog(
            onDismissRequest = { pendingImportJson = null },
            title = { Text(stringResource(R.string.import_dialog_title)) },
            text = {
                Column {
                    Text(stringResource(R.string.import_dialog_message))
                    Spacer(modifier = Modifier.height(12.dp))

                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { importReplaceOption = false }
                    ) {
                        RadioButton(
                            selected = !importReplaceOption,
                            onClick = { importReplaceOption = false }
                        )
                        Spacer(modifier = Modifier.size(8.dp))
                        Text(stringResource(R.string.import_merge))
                    }

                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { importReplaceOption = true }
                    ) {
                        RadioButton(
                            selected = importReplaceOption,
                            onClick = { importReplaceOption = true }
                        )
                        Spacer(modifier = Modifier.size(8.dp))
                        Text(stringResource(R.string.import_replace))
                    }
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        viewModel.importBackupData(jsonStr, importReplaceOption) { success ->
                            val msg = if (success) context.getString(R.string.import_success) else context.getString(R.string.import_failed)
                            Toast.makeText(context, msg, Toast.LENGTH_LONG).show()
                            pendingImportJson = null
                        }
                    }
                ) {
                    Text(stringResource(R.string.confirm))
                }
            },
            dismissButton = {
                TextButton(onClick = { pendingImportJson = null }) {
                    Text(stringResource(R.string.cancel))
                }
            }
        )
    }

    // Day Start Hour Picker Dialog
    if (showDayStartHourDialog) {
        AlertDialog(
            onDismissRequest = { showDayStartHourDialog = false },
            title = { Text(stringResource(R.string.settings_day_start_dialog_title)) },
            text = {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    for (rowStart in 0 until 24 step 4) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            for (h in rowStart until (rowStart + 4)) {
                                val isSelected = state.activeProfile.dayStartHour == h
                                FilterChip(
                                    selected = isSelected,
                                    onClick = {
                                        viewModel.updateDayStartHour(h)
                                        showDayStartHourDialog = false
                                    },
                                    label = {
                                        Text(
                                            text = String.format(Locale.getDefault(), "%02d:00", h),
                                            fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Normal
                                        )
                                    },
                                    modifier = Modifier.weight(1f)
                                )
                            }
                        }
                    }
                }
            },
            confirmButton = {},
            dismissButton = {
                TextButton(onClick = { showDayStartHourDialog = false }) {
                    Text(stringResource(R.string.cancel))
                }
            }
        )
    }

    // Delete Profile Confirmation Prompt
    val targetProfile = profileToDelete
    if (targetProfile != null) {
        AlertDialog(
            onDismissRequest = { profileToDelete = null },
            title = {
                Text(
                    text = stringResource(R.string.dialog_delete_profile_title),
                    fontWeight = FontWeight.Bold
                )
            },
            text = {
                Text(
                    text = stringResource(R.string.dialog_delete_profile_message, targetProfile.name)
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        viewModel.deleteProfile(targetProfile.id)
                        profileToDelete = null
                    },
                    colors = ButtonDefaults.buttonColors(
                        containerColor = MaterialTheme.colorScheme.error,
                        contentColor = MaterialTheme.colorScheme.onError
                    )
                ) {
                    Text(stringResource(R.string.btn_delete_entry))
                }
            },
            dismissButton = {
                TextButton(onClick = { profileToDelete = null }) {
                    Text(stringResource(R.string.cancel))
                }
            }
        )
    }

    // Feeding Interval Calculation Result Dialog
    val calculationResult = state.feedingCalculationResult
    if (calculationResult != null) {
        FeedingIntervalCalculationDialog(
            result = calculationResult,
            onApplyAuto = { viewModel.applyAutoFeedingInterval() },
            onDismiss = { viewModel.dismissFeedingCalculationDialog() }
        )
    }

    // Wake Window Calculation Result Dialog
    val wakeCalculationResult = state.wakeWindowCalculationResult
    if (wakeCalculationResult != null) {
        WakeWindowCalculationDialog(
            result = wakeCalculationResult,
            onApplyAuto = { viewModel.applyAutoWakeWindow() },
            onDismiss = { viewModel.dismissWakeWindowCalculationDialog() }
        )
    }

    val updateInfo = availableUpdate
    if (updateInfo != null) {
        AppUpdateDialog(
            updateInfo = updateInfo,
            onDismiss = { availableUpdate = null },
            onSkipVersion = {
                AppUpdateManager.skipVersion(context, updateInfo.versionTag)
                availableUpdate = null
            }
        )
    }
}

@Composable
private fun FeedingIntervalCalculationDialog(
    result: FeedingIntervalCalculationResult,
    onApplyAuto: () -> Unit,
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    val h = result.recommendedIntervalMinutes / 60
    val m = result.recommendedIntervalMinutes % 60
    val timeFormatted = if (m == 0) "${h}h" else "${h}h ${m}m"

    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(
                    imageVector = Icons.Default.AutoAwesome,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(24.dp)
                )
                Spacer(modifier = Modifier.width(8.dp))
                Text(
                    text = stringResource(R.string.feeding_auto_dialog_title),
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold
                )
            }
        },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Text(
                    text = stringResource(R.string.feeding_auto_dialog_subtitle),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )

                Card(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(14.dp),
                    colors = CardDefaults.cardColors(
                        containerColor = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.5f)
                    )
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(14.dp),
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        Text(
                            text = stringResource(R.string.feeding_auto_applied_label),
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Spacer(modifier = Modifier.height(4.dp))
                        Text(
                            text = stringResource(
                                R.string.feeding_auto_recommended_value,
                                timeFormatted,
                                result.recommendedIntervalMinutes
                            ),
                            style = MaterialTheme.typography.headlineSmall,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.primary
                        )
                    }
                }

                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(
                        text = stringResource(R.string.feeding_auto_age_label),
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    Text(
                        text = stringResource(
                            R.string.feeding_auto_age_value,
                            result.ageWeeks,
                            result.ageBracket.getLocalizedAgeBracket(context)
                        ),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }

                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(
                        text = stringResource(R.string.feeding_auto_guidelines_label),
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    Text(
                        text = stringResource(
                            R.string.feeding_auto_guidelines_range,
                            result.ageBracket.minIntervalMinutes,
                            result.ageBracket.maxIntervalMinutes,
                            result.ageBracket.recommendedFeedsPerDay,
                            result.ageBracket.typicalFormulaPortionMl
                        ),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Text(
                        text = "• ${result.ageBracket.getLocalizedMechanism(context)}",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }

                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(
                        text = stringResource(R.string.feeding_auto_data_label),
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    val historyDesc = if (result.usedHistoricalData && result.observedMedianMinutes != null) {
                        stringResource(
                            R.string.feeding_auto_history_used,
                            result.sampleCount,
                            result.observedMedianMinutes
                        )
                    } else {
                        stringResource(R.string.feeding_auto_history_none)
                    }
                    Text(
                        text = historyDesc,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        },
        confirmButton = {
            Button(
                onClick = onApplyAuto,
                shape = RoundedCornerShape(10.dp)
            ) {
                Text(stringResource(R.string.feeding_auto_apply_btn))
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text(stringResource(R.string.cancel))
            }
        }
    )
}

@Composable
private fun WakeWindowCalculationDialog(
    result: WakeWindowCalculationResult,
    onApplyAuto: () -> Unit,
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    val h = result.recommendedWakeWindowMinutes / 60
    val m = result.recommendedWakeWindowMinutes % 60
    val timeFormatted = if (h > 0) {
        if (m == 0) "${h}h" else "${h}h ${m}m"
    } else {
        "${m}m"
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(
                    imageVector = Icons.Default.AutoAwesome,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(24.dp)
                )
                Spacer(modifier = Modifier.width(8.dp))
                Text(
                    text = stringResource(R.string.wake_auto_dialog_title),
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold
                )
            }
        },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Text(
                    text = stringResource(R.string.wake_auto_dialog_subtitle),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )

                Card(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(14.dp),
                    colors = CardDefaults.cardColors(
                        containerColor = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.5f)
                    )
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(14.dp),
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        Text(
                            text = stringResource(R.string.wake_auto_applied_label),
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Spacer(modifier = Modifier.height(4.dp))
                        Text(
                            text = stringResource(
                                R.string.wake_auto_recommended_value,
                                timeFormatted,
                                result.recommendedWakeWindowMinutes
                            ),
                            style = MaterialTheme.typography.headlineSmall,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.primary
                        )
                    }
                }

                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(
                        text = stringResource(R.string.wake_auto_age_label),
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    Text(
                        text = stringResource(
                            R.string.wake_auto_age_value,
                            result.ageWeeks,
                            result.ageSchedule.getLocalizedAgeBracket(context)
                        ),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }

                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(
                        text = stringResource(R.string.wake_auto_guidelines_label),
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    val totalSleepStr = if (result.ageSchedule.totalSleepTargetHours % 1f == 0f) {
                        "${result.ageSchedule.totalSleepTargetHours.toInt()}h"
                    } else {
                        "${result.ageSchedule.totalSleepTargetHours}h"
                    }
                    Text(
                        text = stringResource(
                            R.string.wake_auto_guidelines_range,
                            result.ageSchedule.minWakeWindowMin,
                            result.ageSchedule.maxWakeWindowMin,
                            result.ageSchedule.targetNapsCount,
                            totalSleepStr
                        ),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    val mech = result.ageSchedule.getLocalizedMechanism(context)
                    if (mech.isNotBlank()) {
                        Text(
                            text = "• $mech",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }

                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(
                        text = stringResource(R.string.wake_auto_data_label),
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    val historyDesc = if (result.usedHistoricalData && result.observedMedianMinutes != null) {
                        stringResource(
                            R.string.wake_auto_history_used,
                            result.sampleCount,
                            result.observedMedianMinutes
                        )
                    } else {
                        stringResource(R.string.wake_auto_history_none)
                    }
                    Text(
                        text = historyDesc,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        },
        confirmButton = {
            Button(
                onClick = onApplyAuto,
                shape = RoundedCornerShape(10.dp)
            ) {
                Text(stringResource(R.string.wake_auto_apply_btn))
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text(stringResource(R.string.cancel))
            }
        }
    )
}
