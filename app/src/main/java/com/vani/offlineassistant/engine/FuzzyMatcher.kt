package com.vani.offlineassistant.engine

import com.vani.offlineassistant.data.ContactEntry
import com.vani.offlineassistant.data.GroupChannel
import com.vani.offlineassistant.data.MatchCandidate
import com.vani.offlineassistant.data.MemoryNote
import com.vani.offlineassistant.data.SavedGroup
import kotlin.math.max

object FuzzyMatcher {

    fun matchContacts(
        spokenQuery: String,
        contacts: List<ContactEntry>,
        limit: Int = 4
    ): List<MatchCandidate> {
        val cleanQuery = PhoneticNormalizer.cleanText(spokenQuery)
        if (cleanQuery.isEmpty()) return emptyList()

        return contacts
            .mapNotNull { contact ->
                val score = similarityScore(cleanQuery, contact.name)
                if (score >= 0.45f) {
                    MatchCandidate(
                        id = "contact_${contact.id}",
                        displayName = contact.name,
                        secondaryLabel = contact.phone,
                        phone = contact.normalizedPhone,
                        isGroup = false,
                        score = score
                    )
                } else null
            }
            .sortedByDescending { it.score }
            .distinctBy { it.displayName.lowercase() }
            .take(limit)
    }

    fun matchGroups(
        spokenQuery: String,
        groups: List<SavedGroup>,
        preferredChannel: GroupChannel? = null,
        limit: Int = 4
    ): List<MatchCandidate> {
        val cleanQuery = PhoneticNormalizer.cleanText(spokenQuery)
        if (cleanQuery.isEmpty()) return emptyList()

        val filtered = if (preferredChannel != null) {
            groups.filter { it.channel == preferredChannel }
        } else {
            groups
        }

        return filtered
            .mapNotNull { group ->
                val nameScore = similarityScore(cleanQuery, group.name)
                val aliasScore = if (group.alias.isNotBlank()) {
                    group.alias.split(",").maxOfOrNull { similarityScore(cleanQuery, it.trim()) } ?: 0f
                } else 0f
                val best = max(nameScore, aliasScore)
                if (best >= 0.45f) {
                    val label = if (group.channel == GroupChannel.WHATSAPP) {
                        "WhatsApp Group"
                    } else {
                        "Offline SMS Group (${group.members.size} members)"
                    }
                    MatchCandidate(
                        id = "group_${group.id}",
                        displayName = group.name,
                        secondaryLabel = label,
                        isGroup = true,
                        groupChannel = group.channel,
                        smsMembers = group.members,
                        score = best
                    )
                } else null
            }
            .sortedByDescending { it.score }
            .take(limit)
    }

    fun searchMemories(query: String, memories: List<MemoryNote>, limit: Int = 3): List<MemoryNote> {
        val stopWords = setOf(
            "mera", "meri", "mere", "kya", "hai", "tha", "thi", "the", "kahan", "rakha", "rakhi",
            "batao", "bata", "do", "yaad", "what", "is", "my", "where", "tell", "me", "about", "ka", "ki", "ke"
        )
        val queryTokens = PhoneticNormalizer.cleanText(query)
            .split(" ")
            .filter { it.length >= 2 && it !in stopWords }

        if (queryTokens.isEmpty()) return memories.take(limit)

        return memories
            .map { note ->
                val noteTokens = PhoneticNormalizer.cleanText("${note.content} ${note.keywords}").split(" ")
                var hits = 0f
                for (qt in queryTokens) {
                    val bestTokenScore = noteTokens.maxOfOrNull { nt -> tokenSimilarity(qt, nt) } ?: 0f
                    if (bestTokenScore >= 0.65f) hits += bestTokenScore
                }
                note to hits
            }
            .filter { it.second > 0.6f }
            .sortedByDescending { it.second }
            .take(limit)
            .map { it.first }
    }

    fun similarityScore(queryRaw: String, targetRaw: String): Float {
        val query = PhoneticNormalizer.cleanText(queryRaw)
        val target = PhoneticNormalizer.cleanText(targetRaw)
        if (query.isEmpty() || target.isEmpty()) return 0f

        if (query == target) return 1.0f
        if (target.startsWith(query)) return 0.94f
        if (target.contains(query)) return 0.88f

        val qPhonetic = PhoneticNormalizer.phoneticKey(query)
        val tPhonetic = PhoneticNormalizer.phoneticKey(target)
        if (qPhonetic == tPhonetic && qPhonetic.isNotEmpty()) return 0.95f
        if (tPhonetic.startsWith(qPhonetic) && qPhonetic.length >= 2) return 0.89f

        val queryWords = query.split(" ").filter { it.isNotBlank() }
        val targetWords = target.split(" ").filter { it.isNotBlank() }
        if (queryWords.isEmpty() || targetWords.isEmpty()) return 0f

        var totalBest = 0f
        for (qw in queryWords) {
            val best = targetWords.maxOfOrNull { tw -> tokenSimilarity(qw, tw) } ?: 0f
            totalBest += best
        }
        val avgWordScore = totalBest / queryWords.size

        val fullDist = levenshtein(qPhonetic, tPhonetic)
        val fullMax = max(qPhonetic.length, tPhonetic.length).coerceAtLeast(1)
        val fullScore = 1f - (fullDist.toFloat() / fullMax.toFloat())

        return max(avgWordScore, fullScore)
    }

    private fun tokenSimilarity(aRaw: String, bRaw: String): Float {
        if (aRaw == bRaw) return 1.0f
        if (bRaw.startsWith(aRaw) && aRaw.length >= 2) return 0.90f
        if (aRaw.startsWith(bRaw) && bRaw.length >= 2) return 0.82f

        val ap = PhoneticNormalizer.phoneticKey(aRaw)
        val bp = PhoneticNormalizer.phoneticKey(bRaw)
        if (ap == bp && ap.isNotEmpty()) return 0.93f
        if (bp.startsWith(ap) && ap.length >= 2) return 0.86f

        val dist = levenshtein(ap, bp)
        val maxLen = max(ap.length, bp.length).coerceAtLeast(1)
        return (1f - dist.toFloat() / maxLen.toFloat()).coerceIn(0f, 1f)
    }

    fun levenshtein(a: String, b: String): Int {
        if (a == b) return 0
        if (a.isEmpty()) return b.length
        if (b.isEmpty()) return a.length

        val dp = IntArray(b.length + 1) { it }
        for (i in 1..a.length) {
            var prev = dp[0]
            dp[0] = i
            for (j in 1..b.length) {
                val temp = dp[j]
                val cost = if (a[i - 1] == b[j - 1]) 0 else 1
                dp[j] = minOf(dp[j] + 1, dp[j - 1] + 1, prev + cost)
                prev = temp
            }
        }
        return dp[b.length]
    }
}
