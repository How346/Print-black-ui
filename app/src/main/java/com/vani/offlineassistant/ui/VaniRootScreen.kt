package com.vani.offlineassistant.ui

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Alarm
import androidx.compose.material.icons.outlined.GraphicEq
import androidx.compose.material.icons.outlined.Groups
import androidx.compose.material.icons.outlined.Tune
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.unit.dp
import com.vani.offlineassistant.ui.screens.AssistScreen
import com.vani.offlineassistant.ui.screens.GroupsScreen
import com.vani.offlineassistant.ui.screens.MemoryScreen
import com.vani.offlineassistant.ui.screens.SetupScreen
import com.vani.offlineassistant.ui.theme.LocalVaniColors

private data class NavTab(val label: String, val icon: ImageVector)

@Composable
fun VaniRootScreen(
    viewModel: MainViewModel,
    onRequestPermissions: () -> Unit
) {
    val state by viewModel.uiState.collectAsState()
    var selectedTab by rememberSaveable { mutableIntStateOf(0) }
    val ext = LocalVaniColors.current

    val tabs = listOf(
        NavTab("Assist", Icons.Outlined.GraphicEq),
        NavTab("Memory", Icons.Outlined.Alarm),
        NavTab("Groups", Icons.Outlined.Groups),
        NavTab("Setup", Icons.Outlined.Tune)
    )

    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        bottomBar = {
            androidx.compose.foundation.layout.Column {
                HorizontalDivider(color = ext.border, thickness = 1.dp)
                NavigationBar(
                    containerColor = MaterialTheme.colorScheme.surface,
                    tonalElevation = 0.dp
                ) {
                    tabs.forEachIndexed { idx, tab ->
                        NavigationBarItem(
                            selected = selectedTab == idx,
                            onClick = { selectedTab = idx },
                            icon = { Icon(tab.icon, contentDescription = tab.label) },
                            label = { Text(tab.label, style = MaterialTheme.typography.labelSmall) },
                            colors = NavigationBarItemDefaults.colors(
                                selectedIconColor = MaterialTheme.colorScheme.primary,
                                selectedTextColor = MaterialTheme.colorScheme.primary,
                                indicatorColor = ext.accentSoft,
                                unselectedIconColor = MaterialTheme.colorScheme.onSurfaceVariant,
                                unselectedTextColor = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        )
                    }
                }
            }
        }
    ) { innerPadding ->
        Box(modifier = Modifier.padding(innerPadding)) {
            when (selectedTab) {
                0 -> AssistScreen(
                    state = state,
                    onToggleMic = { viewModel.toggleListening() },
                    onSubmitText = { viewModel.submitCommand(it) },
                    onSelectCandidate = { viewModel.onCandidateTapped(it) },
                    onConfirmPending = { viewModel.onConfirmTapped() },
                    onCancelPending = { viewModel.onCancelDisambiguation() },
                    onOpenSetupTab = { selectedTab = 3 },
                    onClearChat = { viewModel.clearConversation() }
                )
                1 -> MemoryScreen(
                    state = state,
                    onAddReminder = { t, time -> viewModel.addManualReminder(t, time) },
                    onToggleReminder = { viewModel.toggleReminderDone(it) },
                    onDeleteReminder = { viewModel.deleteReminder(it) },
                    onAddMemory = { viewModel.addManualMemory(it) },
                    onDeleteMemory = { viewModel.deleteMemory(it) }
                )
                2 -> GroupsScreen(
                    state = state,
                    onAddGroup = { n, a, c, m -> viewModel.addGroup(n, a, c, m) },
                    onDeleteGroup = { viewModel.deleteGroup(it) }
                )
                3 -> SetupScreen(
                    state = state,
                    onRequestPermissions = onRequestPermissions,
                    onAutoConfirmChange = { viewModel.setAutoConfirmExact(it) },
                    onReturnHomeChange = { viewModel.setReturnHomeAfterWhatsApp(it) },
                    onWhatsAppBusinessChange = { viewModel.setUseWhatsAppBusiness(it) },
                    onSpeakRepliesChange = { viewModel.setSpeakReplies(it) },
                    onThemeModeChange = { viewModel.setThemeMode(it) }
                )
            }
        }
    }
}
