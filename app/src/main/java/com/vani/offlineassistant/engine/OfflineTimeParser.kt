package com.vani.offlineassistant.engine

import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale

data class ParsedReminder(
    val title: String,
    val triggerAtMillis: Long,
    val formattedTime: String
)

/**
 * 100% offline Hinglish + English time extractor for reminders.
 * Understands: "5 minute baad dawai lena", "kal subah 8 baje school jaana",
 * "aaj shaam 6:30 baje call karna", "in 2 hours check oven", etc.
 */
object OfflineTimeParser {

    private val numberWords = mapOf(
        "ek" to "1", "one" to "1", "do" to "2", "two" to "2", "teen" to "3", "three" to "3",
        "chaar" to "4", "char" to "4", "four" to "4", "paanch" to "5", "panch" to "5", "five" to "5",
        "chhe" to "6", "che" to "6", "six" to "6", "saat" to "7", "sat" to "7", "seven" to "7",
        "aath" to "8", "ath" to "8", "eight" to "8", "nau" to "9", "nine" to "9",
        "das" to "10", "ten" to "10", "gyarah" to "11", "eleven" to "11", "barah" to "12", "twelve" to "12",
        "pandrah" to "15", "fifteen" to "15", "bees" to "20", "twenty" to "20",
        "tees" to "30", "thirty" to "30", "aadha" to "30", "half" to "30",
        "paitalis" to "45", "forty five" to "45"
    )

    fun parseReminder(rawInput: String, nowMillis: Long = System.currentTimeMillis()): ParsedReminder {
        var text = PhoneticNormalizer.cleanText(rawInput)
        // Replace spoken number words with digits
        numberWords.forEach { (word, digit) ->
            text = text.replace(Regex("\\b$word\\b"), digit)
        }

        val cal = Calendar.getInstance().apply { timeInMillis = nowMillis }
        var matchedTime = false
        var workingTitle = text

        // 1. Relative minutes: "10 minute baad", "in 15 min", "5 mins mein"
        val relMinRegex = Regex("(?:in\\s+)?(\\d+)\\s*(?:minutes?|mins?|min|minute)\\s*(?:baad|bad|mein|me|later)?")
        relMinRegex.find(text)?.let { m ->
            val mins = m.groupValues[1].toIntOrNull() ?: 5
            cal.add(Calendar.MINUTE, mins)
            workingTitle = workingTitle.replace(m.value, " ")
            matchedTime = true
        }

        // 2. Relative hours: "2 ghante baad", "in 1 hour"
        if (!matchedTime) {
            val relHourRegex = Regex("(?:in\\s+)?(\\d+)\\s*(?:hours?|hrs?|hr|ghante|ghanta)\\s*(?:baad|bad|mein|me|later)?")
            relHourRegex.find(text)?.let { m ->
                val hrs = m.groupValues[1].toIntOrNull() ?: 1
                cal.add(Calendar.HOUR_OF_DAY, hrs)
                workingTitle = workingTitle.replace(m.value, " ")
                matchedTime = true
            }
        }

        // 3. Absolute clock time: "kal subah 8 baje", "shaam 6:30", "at 9 pm"
        if (!matchedTime) {
            val isTomorrow = Regex("\\b(kal|tomorrow)\\b").containsMatchIn(text)
            val isMorning = Regex("\\b(subah|morning|savere|am)\\b").containsMatchIn(text)
            val isEveningOrNight = Regex("\\b(shaam|sham|evening|raat|rat|night|pm)\\b").containsMatchIn(text)
            val isAfternoon = Regex("\\b(dopahar|afternoon)\\b").containsMatchIn(text)

            val clockRegex = Regex("(?:at\\s+)?(\\d{1,2})(?::(\\d{2}))?\\s*(?:baje|bje|am|pm|o clock)?")
            val match = clockRegex.findAll(text).firstOrNull { m ->
                val h = m.groupValues[1].toIntOrNull() ?: -1
                h in 1..23 && (m.value.contains("baje") || m.value.contains("bje") || m.value.contains(":") ||
                        m.value.contains("am") || m.value.contains("pm") || m.value.startsWith("at "))
            }

            if (match != null) {
                var hour = match.groupValues[1].toInt()
                val minute = match.groupValues[2].toIntOrNull() ?: 0

                if (isEveningOrNight && hour in 1..11) hour += 12
                else if (isAfternoon && hour in 1..6) hour += 12
                else if (isMorning && hour == 12) hour = 0

                if (isTomorrow) cal.add(Calendar.DAY_OF_YEAR, 1)
                cal.set(Calendar.HOUR_OF_DAY, hour.coerceIn(0, 23))
                cal.set(Calendar.MINUTE, minute.coerceIn(0, 59))
                cal.set(Calendar.SECOND, 0)
                cal.set(Calendar.MILLISECOND, 0)

                // If clock time already passed today and user didn't specify tomorrow, move to tomorrow
                if (!isTomorrow && cal.timeInMillis <= nowMillis) {
                    cal.add(Calendar.DAY_OF_YEAR, 1)
                }

                workingTitle = workingTitle.replace(match.value, " ")
                matchedTime = true
            } else if (isTomorrow) {
                cal.add(Calendar.DAY_OF_YEAR, 1)
                cal.set(Calendar.HOUR_OF_DAY, when {
                    isEveningOrNight -> 18
                    isAfternoon -> 14
                    else -> 9
                })
                cal.set(Calendar.MINUTE, 0)
                cal.set(Calendar.SECOND, 0)
                matchedTime = true
            }
        }

        // Fallback: 10 minutes from now if no time phrase was recognized
        if (!matchedTime) {
            cal.add(Calendar.MINUTE, 10)
        }

        // Clean reminder title
        val stripPhrases = listOf(
            "mujhe", "muje", "remind me to", "remind me", "reminder set karo", "reminder lagao",
            "yaad dila dena", "yaad dilana", "yaad dila do", "yaad dila", "yaad dilao",
            "kal", "aaj", "tomorrow", "today", "subah", "shaam", "sham", "raat", "dopahar",
            "morning", "evening", "night", "ki", "ko", "par", "pe", "mein", "me", "baad", "bad"
        )
        var cleanTitle = workingTitle
        stripPhrases.forEach { phrase ->
            cleanTitle = cleanTitle.replace(Regex("\\b${Regex.escape(phrase)}\\b"), " ")
        }
        cleanTitle = cleanTitle.replace(Regex("\\s+"), " ").trim()
            .replaceFirstChar { if (it.isLowerCase()) it.titlecase(Locale.getDefault()) else it.toString() }

        if (cleanTitle.length < 2) {
            cleanTitle = "Scheduled Reminder"
        }

        val fmt = SimpleDateFormat("dd MMM, hh:mm a", Locale.getDefault())
        return ParsedReminder(
            title = cleanTitle,
            triggerAtMillis = cal.timeInMillis,
            formattedTime = fmt.format(Date(cal.timeInMillis))
        )
    }
}
