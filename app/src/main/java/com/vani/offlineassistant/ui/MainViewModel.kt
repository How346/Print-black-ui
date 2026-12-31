package com.vani.offlineassistant.ui

import android.Manifest
import android.app.AlarmManager
import android.app.Application
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.content.ContextCompat
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.vani.offlineassistant.automation.DeviceActionExecutor
import com.vani.offlineassistant.automation.ReminderScheduler
import com.vani.offlineassistant.data.ActionBadgeType
import com.vani.offlineassistant.data.ContactEntry
import com.vani.offlineassistant.data.ContactsRepository
import com.vani.offlineassistant.data.ConversationMessage
import com.vani.offlineassistant.data.DisambiguationPrompt
import com.vani.offlineassistant.data.GroupChannel
import com.vani.offlineassistant.data.GroupMember
import com.vani.offlineassistant.data.MatchCandidate
import com.vani.offlineassistant.data.MemoryNote
import com.vani.offlineassistant.data.MessageSender
import com.vani.offlineassistant.data.PreferencesStore
import com.vani.offlineassistant.data.ReminderItem
import com.vani.offlineassistant.data.SavedGroup
import com.vani.offlineassistant.data.SystemReadiness
import com.vani.offlineassistant.data.VaniDatabaseHelper
import com.vani.offlineassistant.data.VoskEngineState
import com.vani.offlineassistant.engine.ConversationOrchestrator
import com.vani.offlineassistant.engine.OfflineTimeParser
import com.vani.offlineassistant.engine.PhoneticNormalizer
import com.vani.offlineassistant.voice.OfflineTtsManager
import com.vani.offlineassistant.voice.VoskVoiceController
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

data class VaniUiState(
    val messages: List<ConversationMessage> = emptyList(),
    val disambiguation: DisambiguationPrompt? = null,
    val isListening: Boolean = false,
    val partialTranscript: String = "",
    val voskState: VoskEngineState = VoskEngineState.INITIALIZING,
    val voskDetail: String = "Loading offline voice model...",
    val reminders: List<ReminderItem> = emptyList(),
    val memories: List<MemoryNote> = emptyList(),
    val groups: List<SavedGroup> = emptyList(),
    val contacts: List<ContactEntry> = emptyList(),
    val readiness: SystemReadiness = SystemReadiness(),
    val autoConfirmExact: Boolean = false,
    val returnHomeAfterWhatsApp: Boolean = true,
    val useWhatsAppBusiness: Boolean = false,
    val speakReplies: Boolean = true,
    val themeMode: Int = 1
)

class MainViewModel(application: Application) : AndroidViewModel(application) {

    private val ctx = application.applicationContext
    private val db = VaniDatabaseHelper(ctx)
    private val prefs = PreferencesStore(ctx)
    private val contactsRepo = ContactsRepository(ctx)
    private val executor = DeviceActionExecutor(ctx, prefs)
    private val reminderScheduler = ReminderScheduler(ctx)
    private val tts = OfflineTtsManager(ctx)
    private val vosk = VoskVoiceController(ctx)
    private val orchestrator = ConversationOrchestrator(db, contactsRepo, prefs, executor, reminderScheduler)

    private val _uiState = MutableStateFlow(
        VaniUiState(
            messages = listOf(
                ConversationMessage(
                    sender = MessageSender.ASSISTANT,
                    text = "Namaste. Main 100% offline kaam karti hoon. Mic daba kar bolein — jaise 'Rahul ko call karo', 'Family group par WhatsApp karo aaj chhutti hai', ya '10 minute baad dawai yaad dilana'.",
                    subtitle = "No Internet Permission • Local Engine"
                )
            ),
            autoConfirmExact = prefs.autoConfirmExact,
            returnHomeAfterWhatsApp = prefs.returnHomeAfterWhatsApp,
            useWhatsAppBusiness = prefs.useWhatsAppBusiness,
            speakReplies = prefs.speakReplies,
            themeMode = prefs.themeMode
        )
    )
    val uiState: StateFlow<VaniUiState> = _uiState.asStateFlow()

    init {
        refreshSystemReadiness()
        refreshLocalData()
        initializeOfflineVoice()
    }

    private fun initializeOfflineVoice() {
        viewModelScope.launch(Dispatchers.IO) {
            vosk.initModel(
                onReady = {
                    _uiState.update {
                        it.copy(
                            voskState = VoskEngineState.READY,
                            voskDetail = "Vosk Offline Engine ready (16 kHz local model)"
                        )
                    }
                },
                onMissingOrError = { reason ->
                    val missing = reason.contains("not bundled", ignoreCase = true)
                    _uiState.update {
                        it.copy(
                            voskState = if (missing) VoskEngineState.MODEL_MISSING else VoskEngineState.ERROR,
                            voskDetail = reason
                        )
                    }
                }
            )
        }
    }

    fun refreshSystemReadiness() {
        val am = ctx.getSystemService(Context.ALARM_SERVICE) as AlarmManager
        val exactAlarms = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) am.canScheduleExactAlarms() else true
        val notifPerm = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            hasPerm(Manifest.permission.POST_NOTIFICATIONS)
        } else true

        val readiness = SystemReadiness(
            hasMic = hasPerm(Manifest.permission.RECORD_AUDIO),
            hasContacts = hasPerm(Manifest.permission.READ_CONTACTS),
            hasCallPhone = hasPerm(Manifest.permission.CALL_PHONE),
            hasSendSms = hasPerm(Manifest.permission.SEND_SMS),
            hasNotifications = notifPerm,
            hasExactAlarms = exactAlarms,
            hasWhatsAppAccessibility = executor.isWhatsAppAccessibilityEnabled(),
            isWhatsAppInstalled = executor.isPackageInstalled("com.whatsapp") || executor.isPackageInstalled("com.whatsapp.w4b")
        )

        _uiState.update { it.copy(readiness = readiness) }

        if (readiness.hasContacts) {
            viewModelScope.launch(Dispatchers.IO) {
                val list = contactsRepo.loadContacts(forceRefresh = true)
                _uiState.update { it.copy(contacts = list) }
            }
        }
    }

    fun refreshLocalData() {
        viewModelScope.launch(Dispatchers.IO) {
            val reminders = db.getAllReminders()
            val memories = db.getAllMemories()
            val groups = db.getAllGroups()
            _uiState.update {
                it.copy(reminders = reminders, memories = memories, groups = groups)
            }
        }
    }

    fun toggleListening() {
        if (_uiState.value.isListening) {
            stopListening()
        } else {
            startListening()
        }
    }

    fun startListening() {
        if (!hasPerm(Manifest.permission.RECORD_AUDIO)) {
            appendAssistantMessage("Microphone permission allow karein (Setup tab mein jayein).")
            return
        }
        if (!vosk.isModelLoaded) {
            appendAssistantMessage("Offline voice model load nahi hua hai. Aap neeche command type karke turant chala sakte hain.")
            return
        }
        tts.stop()
        val started = vosk.startListening(
            onPartial = { partial ->
                _uiState.update { it.copy(partialTranscript = partial) }
            },
            onFinalResult = { finalText ->
                _uiState.update { it.copy(isListening = false, partialTranscript = "") }
                submitCommand(finalText)
            },
            onError = { err ->
                _uiState.update { it.copy(isListening = false, partialTranscript = "") }
                appendAssistantMessage("Mic error: $err")
            }
        )
        if (started) {
            _uiState.update { it.copy(isListening = true, partialTranscript = "") }
        }
    }

    fun stopListening() {
        vosk.stopListening()
        _uiState.update { it.copy(isListening = false, partialTranscript = "") }
    }

    fun submitCommand(rawText: String) {
        val text = rawText.trim()
        if (text.isEmpty()) return

        _uiState.update { state ->
            state.copy(
                messages = state.messages + ConversationMessage(
                    sender = MessageSender.USER,
                    text = text
                )
            )
        }

        viewModelScope.launch {
            val outcome = withContext(Dispatchers.IO) {
                orchestrator.handleUtterance(text)
            }
            applyOutcome(outcome)
        }
    }

    fun onCandidateTapped(candidate: MatchCandidate) {
        viewModelScope.launch {
            val outcome = withContext(Dispatchers.IO) {
                orchestrator.selectCandidateDirectly(candidate)
            }
            applyOutcome(outcome)
        }
    }

    fun onConfirmTapped() {
        viewModelScope.launch {
            val outcome = withContext(Dispatchers.IO) {
                orchestrator.confirmPendingDirectly()
            }
            applyOutcome(outcome)
        }
    }

    fun onCancelDisambiguation() {
        orchestrator.resetPending()
        _uiState.update { it.copy(disambiguation = null) }
        appendAssistantMessage("Theek hai, cancel kar diya.")
    }

    private fun applyOutcome(outcome: com.vani.offlineassistant.engine.OrchestratorOutcome) {
        _uiState.update { state ->
            state.copy(
                messages = state.messages + ConversationMessage(
                    sender = MessageSender.ASSISTANT,
                    text = outcome.spokenReply,
                    subtitle = outcome.subtitle,
                    badge = outcome.badge
                ),
                disambiguation = outcome.disambiguation
            )
        }
        if (outcome.dataChanged) refreshLocalData()

        if (_uiState.value.speakReplies) {
            tts.speak(outcome.spokenReply) {
                if (outcome.shouldContinueListening && vosk.isModelLoaded && hasPerm(Manifest.permission.RECORD_AUDIO)) {
                    viewModelScope.launch(Dispatchers.Main) {
                        startListening()
                    }
                }
            }
        }
    }

    private fun appendAssistantMessage(text: String) {
        _uiState.update { state ->
            state.copy(
                messages = state.messages + ConversationMessage(
                    sender = MessageSender.ASSISTANT,
                    text = text
                )
            )
        }
    }

    // --- Manual CRUD Actions (Memory, Reminders, Groups) ---

    fun addManualReminder(title: String, timePhrase: String) {
        viewModelScope.launch(Dispatchers.IO) {
            val parsed = OfflineTimeParser.parseReminder("$timePhrase $title")
            val finalTitle = title.trim().ifEmpty { parsed.title }
            val saved = db.insertReminder(finalTitle, parsed.triggerAtMillis)
            reminderScheduler.schedule(saved)
            refreshLocalData()
        }
    }

    fun toggleReminderDone(item: ReminderItem) {
        viewModelScope.launch(Dispatchers.IO) {
            val nextDone = !item.isDone
            db.markReminderDone(item.id, nextDone)
            if (nextDone) reminderScheduler.cancel(item.id)
            else if (item.triggerAtMillis > System.currentTimeMillis()) reminderScheduler.schedule(item)
            refreshLocalData()
        }
    }

    fun deleteReminder(item: ReminderItem) {
        viewModelScope.launch(Dispatchers.IO) {
            reminderScheduler.cancel(item.id)
            db.deleteReminder(item.id)
            refreshLocalData()
        }
    }

    fun addManualMemory(content: String) {
        val clean = content.trim()
        if (clean.isEmpty()) return
        viewModelScope.launch(Dispatchers.IO) {
            db.insertMemory(clean, PhoneticNormalizer.cleanText(clean))
            refreshLocalData()
        }
    }

    fun deleteMemory(note: MemoryNote) {
        viewModelScope.launch(Dispatchers.IO) {
            db.deleteMemory(note.id)
            refreshLocalData()
        }
    }

    fun addGroup(name: String, alias: String, channel: GroupChannel, members: List<GroupMember>) {
        val clean = name.trim()
        if (clean.isEmpty()) return
        viewModelScope.launch(Dispatchers.IO) {
            db.insertGroup(clean, alias.trim(), channel, members)
            refreshLocalData()
        }
    }

    fun deleteGroup(group: SavedGroup) {
        viewModelScope.launch(Dispatchers.IO) {
            db.deleteGroup(group.id)
            refreshLocalData()
        }
    }

    // --- Settings ---

    fun setAutoConfirmExact(value: Boolean) {
        prefs.autoConfirmExact = value
        _uiState.update { it.copy(autoConfirmExact = value) }
    }

    fun setReturnHomeAfterWhatsApp(value: Boolean) {
        prefs.returnHomeAfterWhatsApp = value
        _uiState.update { it.copy(returnHomeAfterWhatsApp = value) }
    }

    fun setUseWhatsAppBusiness(value: Boolean) {
        prefs.useWhatsAppBusiness = value
        _uiState.update { it.copy(useWhatsAppBusiness = value) }
    }

    fun setSpeakReplies(value: Boolean) {
        prefs.speakReplies = value
        _uiState.update { it.copy(speakReplies = value) }
    }

    fun setThemeMode(mode: Int) {
        prefs.themeMode = mode
        _uiState.update { it.copy(themeMode = mode) }
    }

    fun clearConversation() {
        orchestrator.resetPending()
        _uiState.update {
            it.copy(
                messages = listOf(
                    ConversationMessage(
                        sender = MessageSender.ASSISTANT,
                        text = "Chat clear ho gayi. Naya command bolein ya type karein."
                    )
                ),
                disambiguation = null
            )
        }
    }

    private fun hasPerm(permission: String): Boolean {
        return ContextCompat.checkSelfPermission(ctx, permission) == PackageManager.PERMISSION_GRANTED
    }

    override fun onCleared() {
        vosk.release()
        tts.shutdown()
        super.onCleared()
    }
}
