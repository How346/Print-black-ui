package com.vani.offlineassistant.data

enum class MessageSender {
    USER,
    ASSISTANT,
    SYSTEM
}

enum class ActionBadgeType {
    NONE,
    CALL,
    WHATSAPP,
    SMS,
    REMINDER,
    MEMORY,
    DEVICE,
    CHOICE
}

data class ConversationMessage(
    val id: Long = System.currentTimeMillis(),
    val sender: MessageSender,
    val text: String,
    val subtitle: String? = null,
    val badge: ActionBadgeType = ActionBadgeType.NONE,
    val timestamp: Long = System.currentTimeMillis()
)

data class ContactEntry(
    val id: String,
    val name: String,
    val phone: String,
    val normalizedPhone: String
)

enum class GroupChannel {
    WHATSAPP,
    SMS
}

data class GroupMember(
    val name: String,
    val phone: String
)

data class SavedGroup(
    val id: Long = 0L,
    val name: String,
    val alias: String = "",
    val channel: GroupChannel,
    val members: List<GroupMember> = emptyList(),
    val createdAt: Long = System.currentTimeMillis()
)

data class ReminderItem(
    val id: Long = 0L,
    val title: String,
    val triggerAtMillis: Long,
    val isDone: Boolean = false,
    val createdAt: Long = System.currentTimeMillis()
)

data class MemoryNote(
    val id: Long = 0L,
    val content: String,
    val keywords: String,
    val createdAt: Long = System.currentTimeMillis()
)

data class MatchCandidate(
    val id: String,
    val displayName: String,
    val secondaryLabel: String,
    val phone: String? = null,
    val isGroup: Boolean = false,
    val groupChannel: GroupChannel? = null,
    val smsMembers: List<GroupMember> = emptyList(),
    val score: Float = 1f
)

data class DisambiguationPrompt(
    val header: String,
    val candidates: List<MatchCandidate>,
    val isConfirmationOnly: Boolean = false
)

enum class VoskEngineState {
    INITIALIZING,
    READY,
    MODEL_MISSING,
    ERROR
}

data class SystemReadiness(
    val hasMic: Boolean = false,
    val hasContacts: Boolean = false,
    val hasCallPhone: Boolean = false,
    val hasSendSms: Boolean = false,
    val hasNotifications: Boolean = true,
    val hasExactAlarms: Boolean = true,
    val hasWhatsAppAccessibility: Boolean = false,
    val isWhatsAppInstalled: Boolean = false
)
