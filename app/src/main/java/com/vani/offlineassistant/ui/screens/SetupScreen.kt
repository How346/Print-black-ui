package com.vani.offlineassistant.ui.screens

import android.content.Intent
import android.os.Build
import android.provider.Settings
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.vani.offlineassistant.data.VoskEngineState
import com.vani.offlineassistant.ui.VaniUiState
import com.vani.offlineassistant.ui.components.SectionLabel
import com.vani.offlineassistant.ui.components.StatusPill
import com.vani.offlineassistant.ui.components.VaniCard
import com.vani.offlineassistant.ui.theme.LocalVaniColors

@Composable
fun SetupScreen(
    state: VaniUiState,
    onRequestPermissions: () -> Unit,
    onAutoConfirmChange: (Boolean) -> Unit,
    onReturnHomeChange: (Boolean) -> Unit,
    onWhatsAppBusinessChange: (Boolean) -> Unit,
    onSpeakRepliesChange: (Boolean) -> Unit,
    onThemeModeChange: (Int) -> Unit
) {
    val context = LocalContext.current
    val ext = LocalVaniColors.current
    val r = state.readiness

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
    ) {
        Column(modifier = Modifier.padding(horizontal = 20.dp, vertical = 14.dp)) {
            Text("System & Setup", style = MaterialTheme.typography.headlineMedium)
            Text(
                "Zero internet permission • Local permissions & behavior",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        HorizontalDivider(color = ext.border)

        LazyColumn(
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            item {
                SectionLabel("Offline Speech Engine", Modifier.padding(start = 4.dp, bottom = 6.dp))
                VaniCard(modifier = Modifier.fillMaxWidth()) {
                    Column(modifier = Modifier.padding(14.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text("Vosk Local Model", style = MaterialTheme.typography.titleMedium)
                            val ready = state.voskState == VoskEngineState.READY
                            StatusPill(
                                label = if (ready) "Loaded" else "Check",
                                dotColor = if (ready) ext.okGreen else ext.warnAmber,
                                containerColor = if (ready) ext.okGreenSoft else ext.warnAmberSoft,
                                textColor = if (ready) ext.okGreen else ext.warnAmber
                            )
                        }
                        Spacer(modifier = Modifier.height(6.dp))
                        Text(
                            state.voskDetail,
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }

            item {
                SectionLabel("Device Permissions", Modifier.padding(start = 4.dp, bottom = 6.dp))
                VaniCard(modifier = Modifier.fillMaxWidth()) {
                    Column {
                        PermissionRow("Microphone (Offline Voice)", r.hasMic, onRequestPermissions)
                        HorizontalDivider(color = ext.border)
                        PermissionRow("Contacts (Fuzzy Name Match)", r.hasContacts, onRequestPermissions)
                        HorizontalDivider(color = ext.border)
                        PermissionRow("Phone Calls (Direct Dial)", r.hasCallPhone, onRequestPermissions)
                        HorizontalDivider(color = ext.border)
                        PermissionRow("SMS (Offline Group Messages)", r.hasSendSms, onRequestPermissions)
                        HorizontalDivider(color = ext.border)
                        PermissionRow(
                            title = "WhatsApp Automation Service",
                            granted = r.hasWhatsAppAccessibility,
                            actionLabel = "Open Settings",
                            onAction = {
                                context.startActivity(
                                    Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                                )
                            }
                        )
                        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                            HorizontalDivider(color = ext.border)
                            PermissionRow(
                                title = "Exact Reminder Alarms",
                                granted = r.hasExactAlarms,
                                actionLabel = "Allow",
                                onAction = {
                                    context.startActivity(
                                        Intent(Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                                    )
                                }
                            )
                        }
                    }
                }
            }

            item {
                SectionLabel("Assistant Behavior", Modifier.padding(start = 4.dp, bottom = 6.dp))
                VaniCard(modifier = Modifier.fillMaxWidth()) {
                    Column {
                        ToggleRow(
                            title = "Close WhatsApp after sending",
                            subtitle = "Automatically return to Home screen once Send is tapped",
                            checked = state.returnHomeAfterWhatsApp,
                            onCheckedChange = onReturnHomeChange
                        )
                        HorizontalDivider(color = ext.border)
                        ToggleRow(
                            title = "Instant action on exact match",
                            subtitle = "Skip confirmation when a single exact contact matches",
                            checked = state.autoConfirmExact,
                            onCheckedChange = onAutoConfirmChange
                        )
                        HorizontalDivider(color = ext.border)
                        ToggleRow(
                            title = "Speak replies aloud",
                            subtitle = "Use device offline Hindi/English voice synthesizer",
                            checked = state.speakReplies,
                            onCheckedChange = onSpeakRepliesChange
                        )
                        HorizontalDivider(color = ext.border)
                        ToggleRow(
                            title = "Prefer WhatsApp Business",
                            subtitle = "Send automated messages via WhatsApp Business if installed",
                            checked = state.useWhatsAppBusiness,
                            onCheckedChange = onWhatsAppBusinessChange
                        )
                    }
                }
            }

            item {
                SectionLabel("Appearance", Modifier.padding(start = 4.dp, bottom = 6.dp))
                VaniCard(modifier = Modifier.fillMaxWidth()) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(12.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        ThemeChoice("System", state.themeMode == 0, Modifier.weight(1f)) { onThemeModeChange(0) }
                        ThemeChoice("Paper Light", state.themeMode == 1, Modifier.weight(1f)) { onThemeModeChange(1) }
                        ThemeChoice("Charcoal", state.themeMode == 2, Modifier.weight(1f)) { onThemeModeChange(2) }
                    }
                }
            }
        }
    }
}

@Composable
private fun PermissionRow(
    title: String,
    granted: Boolean,
    onAction: () -> Unit,
    actionLabel: String = "Allow"
) {
    val ext = LocalVaniColors.current
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 14.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Text(
            text = title,
            style = MaterialTheme.typography.bodyLarge,
            modifier = Modifier.weight(1f)
        )
        if (granted) {
            StatusPill("Active", ext.okGreen, ext.okGreenSoft, ext.okGreen)
        } else {
            Surface(
                onClick = onAction,
                shape = RoundedCornerShape(8.dp),
                color = MaterialTheme.colorScheme.secondary
            ) {
                Text(
                    text = actionLabel,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSecondary,
                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp)
                )
            }
        }
    }
}

@Composable
private fun ToggleRow(
    title: String,
    subtitle: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 14.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(modifier = Modifier.weight(1f).padding(end = 10.dp)) {
            Text(title, style = MaterialTheme.typography.titleMedium)
            Text(
                subtitle,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        Switch(checked = checked, onCheckedChange = onCheckedChange)
    }
}

@Composable
private fun ThemeChoice(label: String, selected: Boolean, modifier: Modifier, onClick: () -> Unit) {
    val ext = LocalVaniColors.current
    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(10.dp),
        color = if (selected) ext.accentSoft else ext.surfaceMuted,
        border = BorderStroke(1.dp, if (selected) MaterialTheme.colorScheme.primary else ext.border),
        modifier = modifier
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            color = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(vertical = 10.dp),
            textAlign = androidx.compose.ui.text.style.TextAlign.Center
        )
    }
}
