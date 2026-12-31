package com.vani.offlineassistant.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.vani.offlineassistant.data.ContactEntry
import com.vani.offlineassistant.data.GroupChannel
import com.vani.offlineassistant.data.GroupMember
import com.vani.offlineassistant.data.SavedGroup
import com.vani.offlineassistant.ui.VaniUiState
import com.vani.offlineassistant.ui.components.StatusPill
import com.vani.offlineassistant.ui.components.VaniCard
import com.vani.offlineassistant.ui.theme.LocalVaniColors

@Composable
fun GroupsScreen(
    state: VaniUiState,
    onAddGroup: (String, String, GroupChannel, List<GroupMember>) -> Unit,
    onDeleteGroup: (SavedGroup) -> Unit
) {
    val ext = LocalVaniColors.current
    var showCreateDialog by remember { mutableStateOf(false) }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp, vertical = 14.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text("Groups & Aliases", style = MaterialTheme.typography.headlineMedium)
                Text(
                    "WhatsApp group names & 100% offline SMS groups",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            Surface(
                onClick = { showCreateDialog = true },
                shape = RoundedCornerShape(10.dp),
                color = MaterialTheme.colorScheme.secondary
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(Icons.Outlined.Add, contentDescription = null, tint = MaterialTheme.colorScheme.onSecondary, modifier = Modifier.size(16.dp))
                    Spacer(modifier = Modifier.width(4.dp))
                    Text("New", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSecondary)
                }
            }
        }

        HorizontalDivider(color = ext.border)

        if (state.groups.isEmpty()) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(32.dp),
                verticalArrangement = Arrangement.Center,
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Text("Abhi koi group save nahi hai", style = MaterialTheme.typography.titleMedium)
                Spacer(modifier = Modifier.height(6.dp))
                Text(
                    "Yahan apne WhatsApp groups ke exact naam aur chhote voice nicknames (jaise 'family', 'school') save karein, ya 100% offline SMS groups banayein.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = androidx.compose.ui.text.style.TextAlign.Center
                )
            }
        } else {
            LazyColumn(
                contentPadding = PaddingValues(16.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                items(state.groups, key = { it.id }) { group ->
                    VaniCard(modifier = Modifier.fillMaxWidth()) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(14.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Text(group.name, style = MaterialTheme.typography.titleMedium)
                                    Spacer(modifier = Modifier.width(8.dp))
                                    StatusPill(
                                        label = if (group.channel == GroupChannel.WHATSAPP) "WhatsApp" else "Offline SMS",
                                        dotColor = if (group.channel == GroupChannel.WHATSAPP) ext.okGreen else MaterialTheme.colorScheme.primary,
                                        containerColor = if (group.channel == GroupChannel.WHATSAPP) ext.okGreenSoft else ext.accentSoft,
                                        textColor = if (group.channel == GroupChannel.WHATSAPP) ext.okGreen else MaterialTheme.colorScheme.primary
                                    )
                                }
                                if (group.alias.isNotBlank()) {
                                    Spacer(modifier = Modifier.height(4.dp))
                                    Text(
                                        "Voice aliases: ${group.alias}",
                                        style = MaterialTheme.typography.bodyMedium,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                                if (group.channel == GroupChannel.SMS) {
                                    Spacer(modifier = Modifier.height(4.dp))
                                    Text(
                                        "${group.members.size} contacts: ${group.members.take(3).joinToString { it.name }}",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                            }
                            IconButton(onClick = { onDeleteGroup(group) }) {
                                Icon(Icons.Outlined.DeleteOutline, contentDescription = "Delete group", tint = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                        }
                    }
                }
            }
        }
    }

    if (showCreateDialog) {
        CreateGroupDialog(
            contacts = state.contacts,
            onDismiss = { showCreateDialog = false },
            onSave = { name, alias, channel, members ->
                onAddGroup(name, alias, channel, members)
                showCreateDialog = false
            }
        )
    }
}

@Composable
private fun CreateGroupDialog(
    contacts: List<ContactEntry>,
    onDismiss: () -> Unit,
    onSave: (String, String, GroupChannel, List<GroupMember>) -> Unit
) {
    val ext = LocalVaniColors.current
    var name by remember { mutableStateOf("") }
    var alias by remember { mutableStateOf("") }
    var channel by remember { mutableStateOf(GroupChannel.WHATSAPP) }
    val selectedContacts = remember { mutableStateListOf<ContactEntry>() }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Create Voice Group") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    ChannelOption("WhatsApp Group", channel == GroupChannel.WHATSAPP, Modifier.weight(1f)) {
                        channel = GroupChannel.WHATSAPP
                    }
                    ChannelOption("Offline SMS", channel == GroupChannel.SMS, Modifier.weight(1f)) {
                        channel = GroupChannel.SMS
                    }
                }

                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it },
                    label = {
                        Text(if (channel == GroupChannel.WHATSAPP) "Exact WhatsApp Group Name" else "SMS Group Name")
                    },
                    singleLine = true
                )

                OutlinedTextField(
                    value = alias,
                    onValueChange = { alias = it },
                    label = { Text("Voice nicknames (e.g. family, ghar)") },
                    singleLine = true
                )

                if (channel == GroupChannel.SMS) {
                    Text(
                        "Members chunein (${selectedContacts.size} selected):",
                        style = MaterialTheme.typography.labelMedium
                    )
                    if (contacts.isEmpty()) {
                        Text(
                            "Setup tab mein Contacts permission allow karein.",
                            style = MaterialTheme.typography.bodyMedium,
                            color = ext.warnAmber
                        )
                    } else {
                        LazyColumn(
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(max = 180.dp)
                        ) {
                            items(contacts.take(60), key = { it.id }) { contact ->
                                val checked = selectedContacts.any { it.id == contact.id }
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clickable {
                                            if (checked) selectedContacts.removeAll { it.id == contact.id }
                                            else selectedContacts.add(contact)
                                        }
                                        .padding(vertical = 4.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Checkbox(checked = checked, onCheckedChange = null)
                                    Spacer(modifier = Modifier.width(6.dp))
                                    Text(contact.name, style = MaterialTheme.typography.bodyMedium)
                                }
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {
            Button(onClick = {
                if (name.isNotBlank()) {
                    val members = selectedContacts.map { GroupMember(it.name, it.normalizedPhone) }
                    onSave(name, alias, channel, members)
                }
            }) { Text("Save") }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Cancel") }
        }
    )
}

@Composable
private fun ChannelOption(label: String, selected: Boolean, modifier: Modifier, onClick: () -> Unit) {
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
            modifier = Modifier.padding(vertical = 9.dp, horizontal = 8.dp),
            textAlign = androidx.compose.ui.text.style.TextAlign.Center
        )
    }
}
