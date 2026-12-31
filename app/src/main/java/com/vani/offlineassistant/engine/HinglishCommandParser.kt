package com.vani.offlineassistant.engine

sealed class AssistantIntent {
    data class Call(val targetName: String) : AssistantIntent()
    data class WhatsAppMessage(
        val targetName: String,
        val isGroupHint: Boolean,
        val messageBody: String?
    ) : AssistantIntent()
    data class OfflineSms(
        val targetName: String,
        val isGroupHint: Boolean,
        val messageBody: String?
    ) : AssistantIntent()
    data class SetReminder(val rawText: String) : AssistantIntent()
    data class RememberFact(val fact: String) : AssistantIntent()
    data class RecallFact(val query: String) : AssistantIntent()
    data class Torch(val turnOn: Boolean) : AssistantIntent()
    data class OpenApp(val appName: String) : AssistantIntent()
    data class Volume(val direction: VolumeDirection) : AssistantIntent()
    object TimeAndDate : AssistantIntent()
    object BatteryStatus : AssistantIntent()
    object ConfirmYes : AssistantIntent()
    object Cancel : AssistantIntent()
    data class SelectOption(val indexZeroBased: Int) : AssistantIntent()
    data class Unknown(val rawText: String) : AssistantIntent()
}

enum class VolumeDirection { UP, DOWN, MUTE, MAX }

object HinglishCommandParser {

    fun parse(rawInput: String): AssistantIntent {
        val original = rawInput.trim()
        val text = PhoneticNormalizer.cleanText(original)
        if (text.isEmpty()) return AssistantIntent.Unknown(original)

        // 1. Confirmation / Cancellation / Option Selection (used heavily during disambiguation)
        if (text in setOf(
                "haan", "han", "ha", "yes", "yeah", "yep", "ok", "okay", "theek hai", "thik hai",
                "kar do", "kardo", "bhej do", "bhejdo", "send karo", "send it", "call kar do", "laga do", "confirm"
            )
        ) {
            return AssistantIntent.ConfirmYes
        }

        if (text in setOf("nahi", "nahin", "na", "no", "cancel", "stop", "rehne do", "mat karo", "band karo")) {
            return AssistantIntent.Cancel
        }

        parseOptionIndex(text)?.let { return AssistantIntent.SelectOption(it) }

        // 2. Reminders ("yaad dila dena", "remind me")
        if (text.contains("yaad dila") || text.contains("yad dila") ||
            text.contains("remind") || text.contains("reminder")
        ) {
            return AssistantIntent.SetReminder(original)
        }

        // 3. Remember Note ("yaad rakhna", "note karo", "save karo")
        val rememberTriggers = listOf(
            "yaad rakhna", "yaad rakh lo", "yad rakhna", "yad rakh lo",
            "remember that", "remember", "note kar lo", "note karo"
        )
        for (trigger in rememberTriggers) {
            if (text.contains(trigger)) {
                val fact = text.substringAfter(trigger).trim().ifEmpty {
                    text.replace(trigger, "").trim()
                }
                if (fact.isNotBlank()) return AssistantIntent.RememberFact(fact)
            }
        }

        // 4. Recall Memory ("mera pin kya hai", "kahan rakha hai", "kya yaad rakhwaya")
        if ((text.contains("mera") || text.contains("meri") || text.contains("mere") || text.contains("my")) &&
            (text.contains("kya hai") || text.contains("kya tha") || text.contains("kahan") ||
                text.contains("batao") || text.contains("what is") || text.contains("where is")) &&
            !text.contains("battery") && !text.contains("time") && !text.contains("baja")
        ) {
            return AssistantIntent.RecallFact(text)
        }

        // 5. Offline SMS / SMS Group
        val smsPatterns = listOf(
            Regex("^(.+?)\\s+(?:ko|par|pe|mein|me)\\s+(?:offline\\s+)?sms\\s+(?:karo|kar do|kardo|bhejo|bhej do|send karo|send)?\\s*(.*)$"),
            Regex("^(?:send\\s+)?sms\\s+(?:to\\s+)?(.+?)(?:\\s+(?:that|saying|ki)\\s+(.+))?$")
        )
        for (regex in smsPatterns) {
            regex.find(text)?.let { m ->
                val targetRaw = m.groupValues[1].trim()
                val msg = m.groupValues.getOrNull(2)?.trim()?.takeIf { it.isNotEmpty() }
                val isGroup = targetRaw.contains("group")
                val cleanTarget = targetRaw.replace(Regex("\\bgroup\\b"), "").trim()
                if (cleanTarget.isNotEmpty()) {
                    return AssistantIntent.OfflineSms(cleanTarget, isGroup, msg)
                }
            }
        }

        // 6. WhatsApp Message (Individual OR Group)
        val waPatterns = listOf(
            Regex("^(.+?)\\s+(?:ko|par|pe|mein|me)\\s+(?:whatsapp|watsapp|whats app|msg|message|massage)\\s+(?:karo|kar do|kardo|bhejo|bhej do|send karo|send|likho|bol do)\\s*(.*)$"),
            Regex("^(.+?)\\s+(?:ko|par|pe|mein|me)\\s+(?:whatsapp|watsapp|whats app|msg|message)\\s+(.+)$"),
            Regex("^(?:whatsapp|watsapp|message|msg|send message|send whatsapp)\\s+(?:to\\s+)?(.+?)\\s+(?:that|saying|ki|message)\\s+(.+)$"),
            Regex("^(?:whatsapp|watsapp|message|msg|send message|send whatsapp)\\s+(?:to\\s+)?(.+)$")
        )
        for ((idx, regex) in waPatterns.withIndex()) {
            regex.find(text)?.let { m ->
                val targetRaw = m.groupValues[1].trim()
                val msgRaw = if (idx == 3) null else m.groupValues.getOrNull(2)?.trim()?.takeIf { it.isNotEmpty() }
                val isGroup = targetRaw.contains("group") || text.contains("group par") || text.contains("group me") || text.contains("group mein")
                val cleanTarget = targetRaw
                    .replace(Regex("\\b(group|walon|walo|wale|ko|par|pe)\\b"), " ")
                    .replace(Regex("\\s+"), " ")
                    .trim()
                if (cleanTarget.isNotEmpty()) {
                    val cleanMsg = msgRaw?.removePrefix("ki ")?.removePrefix("ke ")?.trim()?.takeIf { it.isNotEmpty() }
                    return AssistantIntent.WhatsAppMessage(cleanTarget, isGroup, cleanMsg)
                }
            }
        }

        // 7. Phone Call
        val callPatterns = listOf(
            Regex("^(.+?)\\s+ko\\s+(?:phone|call|fon|kol|ring)\\s*(?:karo|kar do|kardo|laga do|lagao|mila do|milao)?$"),
            Regex("^(?:call|phone|dial|ring)\\s+(?:to\\s+)?(.+)$"),
            Regex("^(?:phone|call)\\s+(?:lagao|laga do|karo|kar do)\\s+(.+?)(?:\\s+ko)?$")
        )
        for (regex in callPatterns) {
            regex.find(text)?.let { m ->
                val target = m.groupValues[1]
                    .replace(Regex("\\b(ko|please|jara|zara|abhi)\\b"), " ")
                    .replace(Regex("\\s+"), " ")
                    .trim()
                if (target.isNotEmpty()) return AssistantIntent.Call(target)
            }
        }

        // 8. Flashlight / Torch
        if (text.contains("torch") || text.contains("flashlight") || text.contains("flash light") || text.contains("light")) {
            if (text.contains("on") || text.contains("chalu") || text.contains("jala") || text.contains("khol")) {
                return AssistantIntent.Torch(true)
            }
            if (text.contains("off") || text.contains("band") || text.contains("bujha")) {
                return AssistantIntent.Torch(false)
            }
        }

        // 9. Volume Control
        if (text.contains("volume") || text.contains("aawaz") || text.contains("awaz") || text.contains("sound")) {
            return when {
                text.contains("mute") || text.contains("silent") || text.contains("band") -> AssistantIntent.Volume(VolumeDirection.MUTE)
                text.contains("full") || text.contains("max") -> AssistantIntent.Volume(VolumeDirection.MAX)
                text.contains("kam") || text.contains("down") || text.contains("low") || text.contains("dheere") -> AssistantIntent.Volume(VolumeDirection.DOWN)
                else -> AssistantIntent.Volume(VolumeDirection.UP)
            }
        }

        // 10. Time / Date / Battery
        if (text.contains("time") || text.contains("baja") || text.contains("baje") ||
            text.contains("tarikh") || text.contains("date") || text.contains("din hai")
        ) {
            return AssistantIntent.TimeAndDate
        }
        if (text.contains("battery") || text.contains("charge")) {
            return AssistantIntent.BatteryStatus
        }

        // 11. Open Installed App ("youtube kholo", "open camera")
        val openPatterns = listOf(
            Regex("^(?:open|launch|start)\\s+(.+)$"),
            Regex("^(.+?)\\s+(?:kholo|khol do|open karo|chalu karo|chalao)$")
        )
        for (regex in openPatterns) {
            regex.find(text)?.let { m ->
                val app = m.groupValues[1].replace("app", "").trim()
                if (app.isNotEmpty()) return AssistantIntent.OpenApp(app)
            }
        }

        return AssistantIntent.Unknown(original)
    }

    private fun parseOptionIndex(text: String): Int? {
        return when {
            Regex("\\b(pehla|pehle|first|number 1|number one|ek|1st|option 1)\\b").containsMatchIn(text) -> 0
            Regex("\\b(doosra|dusra|doosre|second|number 2|number two|do|2nd|option 2)\\b").containsMatchIn(text) -> 1
            Regex("\\b(teesra|tisra|third|number 3|number three|teen|3rd|option 3)\\b").containsMatchIn(text) -> 2
            Regex("\\b(chautha|fourth|number 4|number four|chaar|4th|option 4)\\b").containsMatchIn(text) -> 3
            else -> null
        }
    }
}
