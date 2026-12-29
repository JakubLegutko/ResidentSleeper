package com.residentsleeper.ui.settings

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.widget.Toast
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.CloudDone
import androidx.compose.material.icons.filled.CloudOff
import androidx.compose.material.icons.filled.CloudSync
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.Group
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.Sync
import androidx.compose.material.icons.filled.SyncProblem
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.residentsleeper.R
import com.residentsleeper.data.sync.EmailAllowlistHelper
import com.residentsleeper.data.sync.InviteCodeGenerator
import com.residentsleeper.data.sync.SyncStatus
import com.residentsleeper.data.sync.SyncUiState
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@Composable
fun FamilySyncSection(
    syncState: SyncUiState,
    onSignInClick: () -> Unit,
    onCreateHouseholdClick: () -> Unit,
    onJoinHouseholdClick: (String) -> Unit,
    onConfirmJoin: (String, Boolean) -> Unit,
    onDismissPendingJoin: () -> Unit,
    onSyncNowClick: () -> Unit,
    onRegenerateInviteCodeClick: () -> Unit,
    onAddAllowedEmail: (String) -> Unit,
    onRemoveAllowedEmail: (String) -> Unit,
    onLeaveHouseholdClick: () -> Unit,
    onSignOutClick: () -> Unit,
    onClearError: () -> Unit
) {
    val context = LocalContext.current
    var inviteCodeInput by remember { mutableStateOf("") }
    var allowedEmailInput by remember { mutableStateOf("") }
    var showLeaveDialog by remember { mutableStateOf(false) }
    var replaceLocalOnJoin by remember { mutableStateOf(true) }
    val timeFormatter = remember { SimpleDateFormat("HH:mm, d MMM", Locale.getDefault()) }

    Text(
        text = stringResource(R.string.settings_family_sync),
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
            if (!syncState.isSignedIn) {
                Text(
                    text = stringResource(R.string.sync_intro_desc),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Button(
                    onClick = onSignInClick,
                    enabled = !syncState.isBusy,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    if (syncState.isBusy) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(18.dp),
                            strokeWidth = 2.dp,
                            color = MaterialTheme.colorScheme.onPrimary
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                    } else {
                        Icon(Icons.Default.CloudSync, contentDescription = null)
                        Spacer(modifier = Modifier.width(8.dp))
                    }
                    Text(stringResource(R.string.sync_btn_google_sign_in))
                }
            } else {
                // Signed-in account header
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.weight(1f)
                    ) {
                        Icon(
                            imageVector = Icons.Default.Person,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Column {
                            Text(
                                text = syncState.userDisplayName ?: "Parent",
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.SemiBold
                            )
                            if (!syncState.userEmail.isNullOrBlank()) {
                                Text(
                                    text = syncState.userEmail,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                    }
                    TextButton(
                        onClick = onSignOutClick,
                        enabled = !syncState.isBusy
                    ) {
                        Text(stringResource(R.string.sync_btn_sign_out))
                    }
                }

                HorizontalDivider()

                val household = syncState.household
                if (household == null) {
                    // Create or Join Household
                    Text(
                        text = stringResource(R.string.sync_no_household_desc),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )

                    Button(
                        onClick = onCreateHouseholdClick,
                        enabled = !syncState.isBusy,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Icon(Icons.Default.Group, contentDescription = null)
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(stringResource(R.string.sync_btn_create_household))
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        OutlinedTextField(
                            value = inviteCodeInput,
                            onValueChange = { inviteCodeInput = it.uppercase().take(8) },
                            label = { Text(stringResource(R.string.sync_invite_code_hint)) },
                            singleLine = true,
                            modifier = Modifier.weight(1f)
                        )
                        OutlinedButton(
                            onClick = { onJoinHouseholdClick(inviteCodeInput) },
                            enabled = !syncState.isBusy && InviteCodeGenerator.normalize(inviteCodeInput).length >= 4
                        ) {
                            Text(stringResource(R.string.sync_btn_join))
                        }
                    }
                } else {
                    // Connected to Household
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            val (statusIcon, statusText, statusTint) = when (syncState.status) {
                                SyncStatus.SYNCING -> Triple(
                                    Icons.Default.CloudSync,
                                    stringResource(R.string.sync_status_syncing),
                                    MaterialTheme.colorScheme.primary
                                )
                                SyncStatus.OFFLINE -> Triple(
                                    Icons.Default.CloudOff,
                                    stringResource(R.string.sync_status_offline),
                                    MaterialTheme.colorScheme.onSurfaceVariant
                                )
                                SyncStatus.ERROR -> Triple(
                                    Icons.Default.SyncProblem,
                                    stringResource(R.string.sync_status_error),
                                    MaterialTheme.colorScheme.error
                                )
                                else -> Triple(
                                    Icons.Default.CloudDone,
                                    stringResource(R.string.sync_status_connected),
                                    MaterialTheme.colorScheme.primary
                                )
                            }
                            Icon(
                                imageVector = statusIcon,
                                contentDescription = null,
                                tint = statusTint,
                                modifier = Modifier.size(20.dp)
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            Column {
                                Text(
                                    text = statusText,
                                    style = MaterialTheme.typography.titleSmall,
                                    fontWeight = FontWeight.SemiBold,
                                    color = statusTint
                                )
                                val lastSynced = syncState.lastSyncedAt
                                if (lastSynced != null) {
                                    Text(
                                        text = stringResource(
                                            R.string.sync_last_synced,
                                            timeFormatter.format(Date(lastSynced))
                                        ),
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                            }
                        }

                        OutlinedButton(
                            onClick = onSyncNowClick,
                            enabled = !syncState.isBusy && syncState.status != SyncStatus.SYNCING
                        ) {
                            Icon(
                                Icons.Default.Sync,
                                contentDescription = null,
                                modifier = Modifier.size(18.dp)
                            )
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(stringResource(R.string.sync_btn_sync_now))
                        }
                    }

                    // Invite code box (15-minute expiring code)
                    val isCodeActive = household.isInviteCodeActive()
                    val formattedCode = InviteCodeGenerator.formatForDisplay(household.inviteCode)
                    val expiryFormatter = remember { SimpleDateFormat("HH:mm", Locale.getDefault()) }
                    Surface(
                        shape = RoundedCornerShape(12.dp),
                        color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.5f),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = stringResource(R.string.sync_invite_code_label),
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onPrimaryContainer
                                )
                                Text(
                                    text = if (isCodeActive) formattedCode else stringResource(R.string.sync_invite_code_expired),
                                    style = if (isCodeActive) MaterialTheme.typography.titleLarge else MaterialTheme.typography.bodyMedium,
                                    fontWeight = FontWeight.Bold,
                                    color = MaterialTheme.colorScheme.onPrimaryContainer
                                )
                                val exp = household.inviteCodeExpiresAt
                                if (isCodeActive && exp != null) {
                                    Text(
                                        text = stringResource(
                                            R.string.sync_invite_code_expires_at,
                                            expiryFormatter.format(Date(exp))
                                        ),
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.8f)
                                    )
                                }
                            }
                            Row {
                                if (isCodeActive) {
                                    IconButton(
                                        onClick = {
                                            val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                                            clipboard.setPrimaryClip(ClipData.newPlainText("ResidentSleeper Invite Code", formattedCode))
                                            Toast.makeText(
                                                context,
                                                context.getString(R.string.sync_code_copied),
                                                Toast.LENGTH_SHORT
                                            ).show()
                                        }
                                    ) {
                                        Icon(
                                            Icons.Default.ContentCopy,
                                            contentDescription = stringResource(R.string.sync_copy_code),
                                            tint = MaterialTheme.colorScheme.onPrimaryContainer
                                        )
                                    }
                                    IconButton(
                                        onClick = {
                                            val shareText = context.getString(R.string.sync_share_invite_message, formattedCode)
                                            val intent = Intent(Intent.ACTION_SEND).apply {
                                                type = "text/plain"
                                                putExtra(Intent.EXTRA_TEXT, shareText)
                                            }
                                            context.startActivity(
                                                Intent.createChooser(intent, context.getString(R.string.sync_share_code))
                                            )
                                        }
                                    ) {
                                        Icon(
                                            Icons.Default.Share,
                                            contentDescription = stringResource(R.string.sync_share_code),
                                            tint = MaterialTheme.colorScheme.onPrimaryContainer
                                        )
                                    }
                                }
                                IconButton(
                                    onClick = onRegenerateInviteCodeClick,
                                    enabled = !syncState.isBusy
                                ) {
                                    Icon(
                                        Icons.Default.Refresh,
                                        contentDescription = stringResource(R.string.sync_regenerate_code),
                                        tint = MaterialTheme.colorScheme.onPrimaryContainer
                                    )
                                }
                            }
                        }
                    }

                    // Household members
                    if (household.members.isNotEmpty()) {
                        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            Text(
                                text = stringResource(R.string.sync_members_label, household.members.size),
                                style = MaterialTheme.typography.labelMedium,
                                fontWeight = FontWeight.SemiBold,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            household.members.forEach { member ->
                                val isYou = member.uid == syncState.userUid
                                Text(
                                    text = if (isYou) {
                                        "• ${member.displayName} (${stringResource(R.string.sync_member_you)})"
                                    } else {
                                        "• ${member.displayName}"
                                    },
                                    style = MaterialTheme.typography.bodyMedium
                                )
                            }
                        }
                    }

                    // Owner-only Allowed Emails (Allowlist) management
                    if (household.isOwner(syncState.userUid)) {
                        HorizontalDivider()
                        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Text(
                                text = stringResource(R.string.sync_allowlist_title),
                                style = MaterialTheme.typography.labelMedium,
                                fontWeight = FontWeight.SemiBold,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            Text(
                                text = stringResource(R.string.sync_allowlist_desc),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                OutlinedTextField(
                                    value = allowedEmailInput,
                                    onValueChange = { allowedEmailInput = it },
                                    label = { Text(stringResource(R.string.sync_allowlist_hint)) },
                                    singleLine = true,
                                    modifier = Modifier.weight(1f)
                                )
                                OutlinedButton(
                                    onClick = {
                                        onAddAllowedEmail(allowedEmailInput)
                                        allowedEmailInput = ""
                                    },
                                    enabled = !syncState.isBusy && EmailAllowlistHelper.isValid(allowedEmailInput)
                                ) {
                                    Text(stringResource(R.string.sync_allowlist_btn_add))
                                }
                            }
                            if (household.allowedEmails.isEmpty()) {
                                Text(
                                    text = stringResource(R.string.sync_allowlist_empty),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            } else {
                                household.allowedEmails.forEach { email ->
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Text(
                                            text = "• $email",
                                            style = MaterialTheme.typography.bodyMedium,
                                            modifier = Modifier.weight(1f)
                                        )
                                        IconButton(
                                            onClick = { onRemoveAllowedEmail(email) },
                                            enabled = !syncState.isBusy,
                                            modifier = Modifier.size(32.dp)
                                        ) {
                                            Icon(
                                                imageVector = Icons.Default.Close,
                                                contentDescription = stringResource(R.string.sync_allowlist_remove),
                                                modifier = Modifier.size(18.dp),
                                                tint = MaterialTheme.colorScheme.error
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }

                    TextButton(
                        onClick = { showLeaveDialog = true },
                        enabled = !syncState.isBusy,
                        colors = ButtonDefaults.textButtonColors(
                            contentColor = MaterialTheme.colorScheme.error
                        )
                    ) {
                        Text(stringResource(R.string.sync_btn_leave_household))
                    }
                }
            }

            if (!syncState.errorMessage.isNullOrBlank()) {
                Surface(
                    shape = RoundedCornerShape(8.dp),
                    color = MaterialTheme.colorScheme.errorContainer,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier.padding(10.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = syncState.errorMessage,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onErrorContainer,
                            modifier = Modifier.weight(1f)
                        )
                        TextButton(onClick = onClearError) {
                            Text(stringResource(R.string.confirm))
                        }
                    }
                }
            }
        }
    }

    // Smart Join Dialog (shown when local events already exist on joining device)
    val pendingCode = syncState.pendingJoinCode
    if (pendingCode != null) {
        AlertDialog(
            onDismissRequest = onDismissPendingJoin,
            title = { Text(stringResource(R.string.sync_join_conflict_title), fontWeight = FontWeight.Bold) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(stringResource(R.string.sync_join_conflict_message))
                    Spacer(modifier = Modifier.height(4.dp))
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        RadioButton(
                            selected = replaceLocalOnJoin,
                            onClick = { replaceLocalOnJoin = true }
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(stringResource(R.string.sync_join_option_replace))
                    }
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        RadioButton(
                            selected = !replaceLocalOnJoin,
                            onClick = { replaceLocalOnJoin = false }
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(stringResource(R.string.sync_join_option_merge))
                    }
                }
            },
            confirmButton = {
                Button(onClick = { onConfirmJoin(pendingCode, replaceLocalOnJoin) }) {
                    Text(stringResource(R.string.confirm))
                }
            },
            dismissButton = {
                TextButton(onClick = onDismissPendingJoin) {
                    Text(stringResource(R.string.cancel))
                }
            }
        )
    }

    // Leave Household Confirmation Dialog
    if (showLeaveDialog) {
        AlertDialog(
            onDismissRequest = { showLeaveDialog = false },
            title = { Text(stringResource(R.string.sync_leave_dialog_title), fontWeight = FontWeight.Bold) },
            text = { Text(stringResource(R.string.sync_leave_dialog_message)) },
            confirmButton = {
                Button(
                    onClick = {
                        showLeaveDialog = false
                        onLeaveHouseholdClick()
                    },
                    colors = ButtonDefaults.buttonColors(
                        containerColor = MaterialTheme.colorScheme.error,
                        contentColor = MaterialTheme.colorScheme.onError
                    )
                ) {
                    Text(stringResource(R.string.sync_btn_leave_household))
                }
            },
            dismissButton = {
                TextButton(onClick = { showLeaveDialog = false }) {
                    Text(stringResource(R.string.cancel))
                }
            }
        )
    }
}
