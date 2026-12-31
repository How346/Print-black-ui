package com.vani.offlineassistant.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Alarm
import androidx.compose.material.icons.outlined.BookmarkBorder
import androidx.compose.material.icons.outlined.Call
import androidx.compose.material.icons.outlined.ChatBubbleOutline
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.FlashlightOn
import androidx.compose.material.icons.outlined.Mic
import androidx.compose.material.icons.automirrored.outlined.Send
import androidx.compose.material.icons.outlined.Sms
import androidx.compose.material.icons.outlined.Stop
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.vani.offlineassistant.data.ActionBadgeType
import com.vani.offlineassistant.data.ConversationMessage
import com.vani.offlineassistant.data.DisambiguationPrompt
import com.vani.offlineassistant.data.MatchCandidate
import com.vani.offlineassistant.data.MessageSender
import com.vani.offlineassistant.data.VoskEngineState
import com.vani.offlineassistant.ui.VaniUiState
import com.vani.offlineassistant.ui.components.AcousticEqualizer
import com.vani.offlineassistant.ui.components.StatusPill
import com.vani.offlineassistant.ui.components.VaniCard
import com.vani.offlineassistant.ui.theme.LocalVaniColors

@Composable
fun AssistScreen(
    state: VaniUiState,
    onToggleMic: () -> Unit,
    onSubmitText: (String) -> Unit,
    onSelectCandidate: (MatchCandidate) -> Unit,
    onConfirmPending: () -> Unit,
    onCancelPending: () -> Unit,
    onOpenSetupTab: () -> Unit,
    onClearChat: () -> Unit
) {
    val ext = LocalVaniColors.current
    val listState = rememberLazyListState()
    var typedInput by remember { mutableStateOf("") }

    LaunchedEffect(state.messages.size, state.disambiguation) {
        if (state.messages.isNotEmpty()) {
            listState.animateScrollToItem(state.messages.size - 1)
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
    ) {
        // Editorial Top Header
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp, vertical = 14.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Column {
                Text(
                    text = "Vani",
                    style = MaterialTheme.typography.headlineMedium,
                    color = MaterialTheme.colorScheme.onBackground
                )
                Text(
                    text = "Offline Voice Console",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }

            Row(verticalAlignment = Alignment.CenterVertically) {
                val (pillLabel, dotCol, bgCol, txtCol) = when (state.voskState) {
                    VoskEngineState.READY -> Quad("Offline Ready", ext.okGreen, ext.okGreenSoft, ext.okGreen)
                    VoskEngineState.INITIALIZING -> Quad("Loading Voice", ext.warnAmber, ext.warnAmberSoft, ext.warnAmber)
                    else -> Quad("Text / Setup", ext.warnAmber, ext.warnAmberSoft, ext.warnAmber)
                }
                StatusPill(
                    label = pillLabel,
                    dotColor = dotCol,
                    containerColor = bgCol,
                    textColor = txtCol,
                    onClick = onOpenSetupTab
                )
                Spacer(modifier = Modifier.width(4.dp))
                IconButton(onClick = onClearChat) {
                    Icon(
                        imageVector = Icons.Outlined.DeleteOutline,
                        contentDescription = "Clear history",
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(20.dp)
                    )
                }
            }
        }

        HorizontalDivider(color = ext.border, thickness = 1.dp)

        // Setup notice banner only if WhatsApp Accessibility isn't enabled yet
        if (!state.readiness.hasWhatsAppAccessibility) {
            Surface(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 10.dp)
                    .clickable { onOpenSetupTab() },
                shape = RoundedCornerShape(12.dp),
                color = ext.warnAmberSoft,
                border = BorderStroke(1.dp, ext.warnAmber.copy(alpha = 0.25f))
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text(
                        text = "WhatsApp auto-send & close ke liye Setup tab mein Accessibility on karein.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = ext.warnAmber,
                        modifier = Modifier.weight(1f)
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(
                        text = "Setup ->",
                        style = MaterialTheme.typography.labelMedium,
                        color = ext.warnAmber
                    )
                }
            }
        }

        // Conversation Feed
        LazyColumn(
            state = listState,
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth(),
            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 14.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            items(state.messages, key = { it.id }) { msg ->
                MessageRow(msg)
            }

            // Disambiguation / Confirmation Interactive Card
            state.disambiguation?.let { prompt ->
                item(key = "disambiguation_box") {
                    DisambiguationCard(
                        prompt = prompt,
                        onSelect = onSelectCandidate,
                        onConfirm = onConfirmPending,
                        onCancel = onCancelPending
                    )
                }
            }
        }

        // Quick-Command Starter Strip
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState())
                .padding(horizontal = 16.dp, vertical = 6.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            QuickChip("Call ...", Icons.Outlined.Call) { typedInput = "ko phone kar do" }
            QuickChip("WhatsApp ...", Icons.Outlined.ChatBubbleOutline) { typedInput = "ko whatsapp karo " }
            QuickChip("Group Msg", Icons.Outlined.Sms) { typedInput = "group par whatsapp karo " }
            QuickChip("Remind", Icons.Outlined.Alarm) { typedInput = "10 minute baad yaad dilana " }
            QuickChip("Remember", Icons.Outlined.BookmarkBorder) { typedInput = "yaad rakhna " }
            QuickChip("Torch", Icons.Outlined.FlashlightOn) { onSubmitText("torch on karo") }
        }

        // Tactile Bottom Console Dock
        Surface(
            modifier = Modifier.fillMaxWidth().imePadding(),
            color = MaterialTheme.colorScheme.surface,
            border = BorderStroke(1.dp, ext.border)
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 12.dp)
            ) {
                // Live offline transcript strip when listening
                if (state.isListening) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(bottom = 10.dp)
                            .clip(RoundedCornerShape(10.dp))
                            .background(ext.accentSoft)
                            .padding(horizontal = 12.dp, vertical = 9.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        AcousticEqualizer(active = true)
                        Spacer(modifier = Modifier.width(10.dp))
                        Text(
                            text = state.partialTranscript.ifBlank { "Sun rahi hoon... bolein" },
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.primary,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    OutlinedTextField(
                        value = typedInput,
                        onValueChange = { typedInput = it },
                        placeholder = {
                            Text(
                                "Command bolein ya yahan likhein...",
                                style = MaterialTheme.typography.bodyMedium
                            )
                        },
                        singleLine = true,
                        shape = RoundedCornerShape(12.dp),
                        colors = OutlinedTextFieldDefaults.colors(
                            focusedBorderColor = MaterialTheme.colorScheme.secondary,
                            unfocusedBorderColor = ext.border,
                            focusedContainerColor = MaterialTheme.colorScheme.background,
                            unfocusedContainerColor = MaterialTheme.colorScheme.background
                        ),
                        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Send),
                        keyboardActions = KeyboardActions(
                            onSend = {
                                if (typedInput.isNotBlank()) {
                                    onSubmitText(typedInput)
                                    typedInput = ""
                                }
                            }
                        ),
                        modifier = Modifier.weight(1f),
                        trailingIcon = {
                            if (typedInput.isNotBlank()) {
                                IconButton(onClick = {
                                    onSubmitText(typedInput)
                                    typedInput = ""
                                }) {
                                    Icon(
                                        Icons.AutoMirrored.Outlined.Send,
                                        contentDescription = "Run command",
                                        tint = MaterialTheme.colorScheme.primary
                                    )
                                }
                            }
                        }
                    )

                    // Hardware-inspired Tactile Mic Button
                    Surface(
                        onClick = onToggleMic,
                        shape = CircleShape,
                        color = if (state.isListening) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.secondary,
                        modifier = Modifier.size(54.dp)
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Icon(
                                imageVector = if (state.isListening) Icons.Outlined.Stop else Icons.Outlined.Mic,
                                contentDescription = if (state.isListening) "Stop listening" else "Start offline voice",
                                tint = Color.White,
                                modifier = Modifier.size(24.dp)
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun MessageRow(msg: ConversationMessage) {
    val ext = LocalVaniColors.current
    val isUser = msg.sender == MessageSender.USER

    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = if (isUser) Arrangement.End else Arrangement.Start
    ) {
        if (isUser) {
            Surface(
                shape = RoundedCornerShape(topStart = 16.dp, topEnd = 4.dp, bottomStart = 16.dp, bottomEnd = 16.dp),
                color = MaterialTheme.colorScheme.secondary,
                modifier = Modifier.widthIn(max = 290.dp)
            ) {
                Text(
                    text = msg.text,
                    style = MaterialTheme.typography.bodyLarge,
                    color = MaterialTheme.colorScheme.onSecondary,
                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp)
                )
            }
        } else {
            VaniCard(modifier = Modifier.widthIn(max = 315.dp)) {
                Column(modifier = Modifier.padding(14.dp)) {
                    if (msg.badge != ActionBadgeType.NONE) {
                        Text(
                            text = badgeTitle(msg.badge),
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.padding(bottom = 4.dp)
                        )
                    }
                    Text(
                        text = msg.text,
                        style = MaterialTheme.typography.bodyLarge,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    if (!msg.subtitle.isNullOrBlank()) {
                        Spacer(modifier = Modifier.height(6.dp))
                        Text(
                            text = msg.subtitle,
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun DisambiguationCard(
    prompt: DisambiguationPrompt,
    onSelect: (MatchCandidate) -> Unit,
    onConfirm: () -> Unit,
    onCancel: () -> Unit
) {
    val ext = LocalVaniColors.current
    VaniCard(
        modifier = Modifier.fillMaxWidth(),
        containerColor = MaterialTheme.colorScheme.surface
    ) {
        Column(modifier = Modifier.padding(14.dp)) {
            Text(
                text = prompt.header,
                style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.onSurface
            )
            Spacer(modifier = Modifier.height(10.dp))

            prompt.candidates.forEachIndexed { idx, candidate ->
                Surface(
                    onClick = { onSelect(candidate) },
                    shape = RoundedCornerShape(10.dp),
                    color = ext.surfaceMuted,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 4.dp)
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Box(
                            modifier = Modifier
                                .size(24.dp)
                                .clip(CircleShape)
                                .background(MaterialTheme.colorScheme.surface),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                text = "${idx + 1}",
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                        }
                        Spacer(modifier = Modifier.width(10.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = candidate.displayName,
                                style = MaterialTheme.typography.titleMedium,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                            Text(
                                text = candidate.secondaryLabel,
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }
            }

            Spacer(modifier = Modifier.height(10.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                OutlinedButton(
                    onClick = onCancel,
                    shape = RoundedCornerShape(10.dp),
                    modifier = Modifier.weight(1f)
                ) {
                    Icon(Icons.Outlined.Close, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(modifier = Modifier.width(6.dp))
                    Text("Cancel")
                }
                if (prompt.isConfirmationOnly) {
                    Button(
                        onClick = onConfirm,
                        shape = RoundedCornerShape(10.dp),
                        colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.primary),
                        modifier = Modifier.weight(1f)
                    ) {
                        Icon(Icons.Outlined.Check, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("Kar Do")
                    }
                }
            }
        }
    }
}

@Composable
private fun QuickChip(label: String, icon: ImageVector, onClick: () -> Unit) {
    val ext = LocalVaniColors.current
    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(999.dp),
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(1.dp, ext.border)
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 11.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.size(14.dp)
            )
            Spacer(modifier = Modifier.width(5.dp))
            Text(
                text = label,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurface
            )
        }
    }
}

private fun badgeTitle(type: ActionBadgeType): String = when (type) {
    ActionBadgeType.CALL -> "DIRECT CALL"
    ActionBadgeType.WHATSAPP -> "WHATSAPP AUTOMATION"
    ActionBadgeType.SMS -> "OFFLINE SMS"
    ActionBadgeType.REMINDER -> "REMINDER SCHEDULED"
    ActionBadgeType.MEMORY -> "OFFLINE MEMORY"
    ActionBadgeType.DEVICE -> "DEVICE CONTROL"
    ActionBadgeType.CHOICE -> "CONFIRMATION"
    ActionBadgeType.NONE -> ""
}

private data class Quad<A, B, C, D>(val a: A, val b: B, val c: C, val d: D)
