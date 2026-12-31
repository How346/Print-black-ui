package com.vani.offlineassistant.engine

import com.vani.offlineassistant.automation.DeviceActionExecutor
import com.vani.offlineassistant.automation.ReminderScheduler
import com.vani.offlineassistant.data.ActionBadgeType
import com.vani.offlineassistant.data.ContactsRepository
import com.vani.offlineassistant.data.DisambiguationPrompt
import com.vani.offlineassistant.data.GroupChannel
import com.vani.offlineassistant.data.MatchCandidate
import com.vani.offlineassistant.data.PreferencesStore
import com.vani.offlineassistant.data.VaniDatabaseHelper

data class OrchestratorOutcome(
    val spokenReply: String,
    val subtitle: String? = null,
    val badge: ActionBadgeType = ActionBadgeType.NONE,
    val disambiguation: DisambiguationPrompt? = null,
    val shouldContinueListening: Boolean = false,
    val dataChanged: Boolean = false
)

/**
 * Multi-turn offline dialog brain:
 * Handles fuzzy disambiguation ("Rajesh ya Rajkumar?"), missing message follow-ups,
 * confirmation ("Haan kar do"), and execution of calls, WhatsApp, SMS, reminders & memories.
 */
class ConversationOrchestrator(
    private val db: VaniDatabaseHelper,
    private val contactsRepo: ContactsRepository,
    private val prefs: PreferencesStore,
    private val executor: DeviceActionExecutor,
    private val reminderScheduler: ReminderScheduler
) {

    private sealed class PendingState {
        object Idle : PendingState()

        data class ChooseCandidate(
            val kind: ActionKind,
            val candidates: List<MatchCandidate>,
            val messageBody: String?
        ) : PendingState()

        data class AwaitConfirmation(
            val kind: ActionKind,
            val candidate: MatchCandidate,
            val messageBody: String?
        ) : PendingState()

        data class AwaitMessageBody(
            val kind: ActionKind,
            val candidate: MatchCandidate
        ) : PendingState()
    }

    enum class ActionKind { CALL, WHATSAPP, SMS }

    private var pending: PendingState = PendingState.Idle

    fun resetPending() {
        pending = PendingState.Idle
    }

    fun selectCandidateDirectly(candidate: MatchCandidate): OrchestratorOutcome {
        return when (val current = pending) {
            is PendingState.ChooseCandidate -> proceedWithCandidate(current.kind, candidate, current.messageBody, skipConfirm = true)
            is PendingState.AwaitConfirmation -> executeNow(current.kind, current.candidate, current.messageBody)
            else -> OrchestratorOutcome("Koi pending action nahi hai.")
        }
    }

    fun confirmPendingDirectly(): OrchestratorOutcome {
        return when (val current = pending) {
            is PendingState.AwaitConfirmation -> executeNow(current.kind, current.candidate, current.messageBody)
            is PendingState.ChooseCandidate -> {
                val first = current.candidates.firstOrNull()
                if (first != null) proceedWithCandidate(current.kind, first, current.messageBody, skipConfirm = true)
                else {
                    pending = PendingState.Idle
                    OrchestratorOutcome("Koi option nahi mila.")
                }
            }
            else -> OrchestratorOutcome("Kuch confirm karne ke liye nahi hai.")
        }
    }

    fun handleUtterance(rawText: String): OrchestratorOutcome {
        val text = rawText.trim()
        if (text.isEmpty()) return OrchestratorOutcome("Main sun nahi paayi, dobara bolein.")

        val intent = HinglishCommandParser.parse(text)

        // Handle pending multi-turn states first
        when (val state = pending) {
            is PendingState.AwaitMessageBody -> {
                if (intent is AssistantIntent.Cancel) {
                    pending = PendingState.Idle
                    return OrchestratorOutcome("Theek hai, message cancel kar diya.")
                }
                return proceedWithCandidate(state.kind, state.candidate, text, skipConfirm = false)
            }

            is PendingState.AwaitConfirmation -> {
                return when (intent) {
                    is AssistantIntent.ConfirmYes -> executeNow(state.kind, state.candidate, state.messageBody)
                    is AssistantIntent.Cancel -> {
                        pending = PendingState.Idle
                        OrchestratorOutcome("Theek hai, cancel kar diya.")
                    }
                    else -> {
                        // User started a fresh command instead of confirming
                        pending = PendingState.Idle
                        handleFreshIntent(intent)
                    }
                }
            }

            is PendingState.ChooseCandidate -> {
                when (intent) {
                    is AssistantIntent.Cancel -> {
                        pending = PendingState.Idle
                        return OrchestratorOutcome("Theek hai, cancel kar diya.")
                    }
                    is AssistantIntent.ConfirmYes -> {
                        val first = state.candidates.first()
                        return proceedWithCandidate(state.kind, first, state.messageBody, skipConfirm = true)
                    }
                    is AssistantIntent.SelectOption -> {
                        val chosen = state.candidates.getOrNull(intent.indexZeroBased)
                        return if (chosen != null) {
                            proceedWithCandidate(state.kind, chosen, state.messageBody, skipConfirm = true)
                        } else {
                            OrchestratorOutcome(
                                spokenReply = "Sirf ${state.candidates.size} options hain. Dobara chunein.",
                                disambiguation = DisambiguationPrompt("Option chunein", state.candidates),
                                shouldContinueListening = true
                            )
                        }
                    }
                    else -> {
                        // Check if the user spoke one of the candidate names
                        val byName = state.candidates
                            .map { it to FuzzyMatcher.similarityScore(text, it.displayName) }
                            .maxByOrNull { it.second }
                        if (byName != null && byName.second >= 0.50f) {
                            return proceedWithCandidate(state.kind, byName.first, state.messageBody, skipConfirm = true)
                        }
                        // Otherwise treat as a brand-new command
                        pending = PendingState.Idle
                        return handleFreshIntent(intent)
                    }
                }
            }

            PendingState.Idle -> return handleFreshIntent(intent)
        }
    }

    private fun handleFreshIntent(intent: AssistantIntent): OrchestratorOutcome {
        return when (intent) {
            is AssistantIntent.Call -> handleCall(intent.targetName)
            is AssistantIntent.WhatsAppMessage -> handleWhatsApp(intent)
            is AssistantIntent.OfflineSms -> handleSms(intent)
            is AssistantIntent.SetReminder -> handleReminder(intent.rawText)
            is AssistantIntent.RememberFact -> handleRemember(intent.fact)
            is AssistantIntent.RecallFact -> handleRecall(intent.query)
            is AssistantIntent.Torch -> {
                val ok = executor.setTorch(intent.turnOn)
                val msg = if (ok) {
                    if (intent.turnOn) "Torch on kar di hai." else "Torch band kar di hai."
                } else {
                    "Is device par flashlight control available nahi hai."
                }
                OrchestratorOutcome(msg, badge = ActionBadgeType.DEVICE)
            }
            is AssistantIntent.OpenApp -> {
                val opened = executor.openInstalledApp(intent.appName)
                if (opened != null) {
                    OrchestratorOutcome("$opened khol rahi hoon.", badge = ActionBadgeType.DEVICE)
                } else {
                    OrchestratorOutcome("'${intent.appName}' naam ka koi app nahi mila.", badge = ActionBadgeType.DEVICE)
                }
            }
            is AssistantIntent.Volume -> {
                val reply = executor.adjustVolume(intent.direction)
                OrchestratorOutcome(reply, badge = ActionBadgeType.DEVICE)
            }
            AssistantIntent.TimeAndDate -> OrchestratorOutcome(executor.getTimeAndDateSpeech(), badge = ActionBadgeType.DEVICE)
            AssistantIntent.BatteryStatus -> OrchestratorOutcome(executor.getBatterySpeech(), badge = ActionBadgeType.DEVICE)
            AssistantIntent.ConfirmYes -> OrchestratorOutcome("Haan bolein, kya kaam karna hai?")
            AssistantIntent.Cancel -> OrchestratorOutcome("Theek hai.")
            is AssistantIntent.SelectOption -> OrchestratorOutcome("Pehle koi call ya message command bolein.")
            is AssistantIntent.Unknown -> {
                // Before giving up, check if user is asking about a saved memory note
                val memoryHits = FuzzyMatcher.searchMemories(intent.rawText, db.getAllMemories(), limit = 1)
                if (memoryHits.isNotEmpty() && intent.rawText.split(" ").size >= 2) {
                    val hit = memoryHits.first()
                    OrchestratorOutcome(
                        spokenReply = "Aapne yeh yaad rakhwaya tha: ${hit.content}",
                        subtitle = "Saved memory se mila",
                        badge = ActionBadgeType.MEMORY
                    )
                } else {
                    OrchestratorOutcome(
                        spokenReply = "Main samajh nahi paayi. Aap bol sakte hain: 'Rahul ko call karo', 'Family group par WhatsApp karo...', ya '10 minute baad yaad dilana'."
                    )
                }
            }
        }
    }

    private fun handleCall(targetName: String): OrchestratorOutcome {
        val contacts = contactsRepo.loadContacts()
        if (contacts.isEmpty()) {
            return OrchestratorOutcome("Contacts read nahi ho paaye. Setup tab mein Contacts permission allow karein.")
        }
        val matches = FuzzyMatcher.matchContacts(targetName, contacts, limit = 3)
        if (matches.isEmpty()) {
            return OrchestratorOutcome("Contacts mein '$targetName' se milta-julta koi naam nahi mila.")
        }

        val top = matches.first()
        val exactAndUnique = top.score >= 0.94f && (matches.size == 1 || matches[1].score < 0.80f)
        return if (exactAndUnique && prefs.autoConfirmExact) {
            executeNow(ActionKind.CALL, top, null)
        } else if (matches.size == 1) {
            pending = PendingState.AwaitConfirmation(ActionKind.CALL, top, null)
            OrchestratorOutcome(
                spokenReply = "Kya ${top.displayName} ko call lagaoon? Haan ya kar do bolein.",
                subtitle = top.secondaryLabel,
                badge = ActionBadgeType.CHOICE,
                disambiguation = DisambiguationPrompt("Call confirm karein", listOf(top), isConfirmationOnly = true),
                shouldContinueListening = true
            )
        } else {
            pending = PendingState.ChooseCandidate(ActionKind.CALL, matches, null)
            val listSpeech = matches.mapIndexed { i, c -> "${i + 1}. ${c.displayName}" }.joinToString(", ")
            OrchestratorOutcome(
                spokenReply = "Milte-julte naam mile: $listSpeech. Kisko call karoon? Pehla ya doosra bolein.",
                badge = ActionBadgeType.CHOICE,
                disambiguation = DisambiguationPrompt("Kisko call karna hai?", matches),
                shouldContinueListening = true
            )
        }
    }

    private fun handleWhatsApp(intent: AssistantIntent.WhatsAppMessage): OrchestratorOutcome {
        val savedGroups = db.getAllGroups()
        val groupMatches = FuzzyMatcher.matchGroups(intent.targetName, savedGroups, GroupChannel.WHATSAPP, limit = 3)

        val candidates: List<MatchCandidate> = if (intent.isGroupHint) {
            if (groupMatches.isNotEmpty()) {
                groupMatches
            } else {
                // Direct WhatsApp group search fallback even if not pre-saved
                listOf(
                    MatchCandidate(
                        id = "wa_raw_group_${intent.targetName}",
                        displayName = intent.targetName.replaceFirstChar { it.uppercase() },
                        secondaryLabel = "WhatsApp Group (Direct Search)",
                        isGroup = true,
                        groupChannel = GroupChannel.WHATSAPP,
                        score = 0.85f
                    )
                )
            }
        } else {
            val contactMatches = FuzzyMatcher.matchContacts(intent.targetName, contactsRepo.loadContacts(), limit = 3)
            (groupMatches + contactMatches).sortedByDescending { it.score }.take(3)
        }

        if (candidates.isEmpty()) {
            // Even if not in contacts, offer direct WhatsApp search by spoken name
            val fallback = MatchCandidate(
                id = "wa_search_${intent.targetName}",
                displayName = intent.targetName.replaceFirstChar { it.uppercase() },
                secondaryLabel = "Search directly inside WhatsApp",
                isGroup = true,
                groupChannel = GroupChannel.WHATSAPP,
                score = 0.70f
            )
            return proceedWithCandidate(ActionKind.WHATSAPP, fallback, intent.messageBody, skipConfirm = false)
        }

        val top = candidates.first()
        val exactAndUnique = top.score >= 0.94f && (candidates.size == 1 || candidates[1].score < 0.80f)
        return if (exactAndUnique) {
            proceedWithCandidate(ActionKind.WHATSAPP, top, intent.messageBody, skipConfirm = prefs.autoConfirmExact)
        } else if (candidates.size == 1) {
            proceedWithCandidate(ActionKind.WHATSAPP, top, intent.messageBody, skipConfirm = false)
        } else {
            pending = PendingState.ChooseCandidate(ActionKind.WHATSAPP, candidates, intent.messageBody)
            val listSpeech = candidates.mapIndexed { i, c -> "${i + 1}. ${c.displayName}" }.joinToString(", ")
            OrchestratorOutcome(
                spokenReply = "Kaunse chat par WhatsApp bhejoon? $listSpeech. Pehla ya doosra bolein.",
                badge = ActionBadgeType.CHOICE,
                disambiguation = DisambiguationPrompt("WhatsApp chat chunein", candidates),
                shouldContinueListening = true
            )
        }
    }

    private fun handleSms(intent: AssistantIntent.OfflineSms): OrchestratorOutcome {
        val smsGroups = FuzzyMatcher.matchGroups(intent.targetName, db.getAllGroups(), GroupChannel.SMS, limit = 3)
        val contacts = if (!intent.isGroupHint) {
            FuzzyMatcher.matchContacts(intent.targetName, contactsRepo.loadContacts(), limit = 3)
        } else emptyList()

        val candidates = (smsGroups + contacts).sortedByDescending { it.score }.take(3)
        if (candidates.isEmpty()) {
            return OrchestratorOutcome("'${intent.targetName}' naam ka koi SMS group ya contact nahi mila.")
        }
        val top = candidates.first()
        return if (candidates.size == 1) {
            proceedWithCandidate(ActionKind.SMS, top, intent.messageBody, skipConfirm = false)
        } else {
            pending = PendingState.ChooseCandidate(ActionKind.SMS, candidates, intent.messageBody)
            val listSpeech = candidates.mapIndexed { i, c -> "${i + 1}. ${c.displayName}" }.joinToString(", ")
            OrchestratorOutcome(
                spokenReply = "Kisko offline SMS bhejoon? $listSpeech.",
                badge = ActionBadgeType.CHOICE,
                disambiguation = DisambiguationPrompt("SMS recipient chunein", candidates),
                shouldContinueListening = true
            )
        }
    }

    private fun proceedWithCandidate(
        kind: ActionKind,
        candidate: MatchCandidate,
        messageBody: String?,
        skipConfirm: Boolean
    ): OrchestratorOutcome {
        if (kind != ActionKind.CALL && messageBody.isNullOrBlank()) {
            pending = PendingState.AwaitMessageBody(kind, candidate)
            return OrchestratorOutcome(
                spokenReply = "${candidate.displayName} ko kya message bhejna hai?",
                subtitle = candidate.secondaryLabel,
                badge = ActionBadgeType.CHOICE,
                shouldContinueListening = true
            )
        }

        if (skipConfirm) {
            return executeNow(kind, candidate, messageBody)
        }

        pending = PendingState.AwaitConfirmation(kind, candidate, messageBody)
        val promptText = when (kind) {
            ActionKind.CALL -> "Kya ${candidate.displayName} ko call lagaoon? Haan bolein."
            ActionKind.WHATSAPP -> "${candidate.displayName} ko WhatsApp bhejoon: "$messageBody"? Kar do ya haan bolein."
            ActionKind.SMS -> "${candidate.displayName} ko offline SMS bhejoon: "$messageBody"? Haan bolein."
        }
        return OrchestratorOutcome(
            spokenReply = promptText,
            subtitle = candidate.secondaryLabel,
            badge = ActionBadgeType.CHOICE,
            disambiguation = DisambiguationPrompt("Confirm karein", listOf(candidate), isConfirmationOnly = true),
            shouldContinueListening = true
        )
    }

    private fun executeNow(
        kind: ActionKind,
        candidate: MatchCandidate,
        messageBody: String?
    ): OrchestratorOutcome {
        pending = PendingState.Idle
        return when (kind) {
            ActionKind.CALL -> {
                val phone = candidate.phone.orEmpty()
                val ok = executor.placeDirectCall(phone)
                if (ok) {
                    OrchestratorOutcome(
                        spokenReply = "${candidate.displayName} ko call laga rahi hoon.",
                        subtitle = candidate.secondaryLabel,
                        badge = ActionBadgeType.CALL
                    )
                } else {
                    OrchestratorOutcome(
                        spokenReply = "Call permission allow nahi hai. Setup tab mein Phone Call permission on karein.",
                        badge = ActionBadgeType.CALL
                    )
                }
            }

            ActionKind.WHATSAPP -> {
                val msg = messageBody.orEmpty()
                val err = executor.sendWhatsAppAutomated(
                    displayName = candidate.displayName,
                    phone = if (candidate.isGroup) null else candidate.phone,
                    message = msg
                )
                if (err == null) {
                    OrchestratorOutcome(
                        spokenReply = "${candidate.displayName} ko WhatsApp message bhej kar WhatsApp band kar rahi hoon.",
                        subtitle = ""$msg"",
                        badge = ActionBadgeType.WHATSAPP
                    )
                } else {
                    OrchestratorOutcome(err, badge = ActionBadgeType.WHATSAPP)
                }
            }

            ActionKind.SMS -> {
                val msg = messageBody.orEmpty()
                val numbers = if (candidate.isGroup) {
                    candidate.smsMembers.map { it.phone }
                } else {
                    listOfNotNull(candidate.phone)
                }
                val count = executor.sendOfflineSms(numbers, msg)
                if (count > 0) {
                    OrchestratorOutcome(
                        spokenReply = "${candidate.displayName} par $count number ko offline SMS bhej diya.",
                        subtitle = ""$msg"",
                        badge = ActionBadgeType.SMS
                    )
                } else {
                    OrchestratorOutcome(
                        spokenReply = "SMS nahi ja saka. Setup tab mein SMS permission check karein.",
                        badge = ActionBadgeType.SMS
                    )
                }
            }
        }
    }

    private fun handleReminder(rawText: String): OrchestratorOutcome {
        val parsed = OfflineTimeParser.parseReminder(rawText)
        val saved = db.insertReminder(parsed.title, parsed.triggerAtMillis)
        reminderScheduler.schedule(saved)
        return OrchestratorOutcome(
            spokenReply = "Reminder set kar diya: ${parsed.title}, ${parsed.formattedTime} par yaad dila doongi.",
            subtitle = parsed.formattedTime,
            badge = ActionBadgeType.REMINDER,
            dataChanged = true
        )
    }

    private fun handleRemember(fact: String): OrchestratorOutcome {
        val keywords = PhoneticNormalizer.cleanText(fact)
        db.insertMemory(fact, keywords)
        return OrchestratorOutcome(
            spokenReply = "Yaad rakh liya: $fact",
            subtitle = "Offline memory vault mein save",
            badge = ActionBadgeType.MEMORY,
            dataChanged = true
        )
    }

    private fun handleRecall(query: String): OrchestratorOutcome {
        val hits = FuzzyMatcher.searchMemories(query, db.getAllMemories(), limit = 2)
        return if (hits.isEmpty()) {
            OrchestratorOutcome("Is baare mein koi saved note nahi mila.", badge = ActionBadgeType.MEMORY)
        } else {
            val top = hits.first()
            OrchestratorOutcome(
                spokenReply = "Aapne save kiya tha: ${top.content}",
                subtitle = "Offline Memory",
                badge = ActionBadgeType.MEMORY
            )
        }
    }
}
