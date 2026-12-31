package com.vani.offlineassistant.engine

/**
 * Normalizes Hinglish, Indian English, and Devanagari speech transcripts into
 * a consistent Latin phonetic form so partial or accent-varied contact names match offline.
 */
object PhoneticNormalizer {

    private val devanagariMap = mapOf(
        'अ' to "a", 'आ' to "aa", 'इ' to "i", 'ई' to "i", 'उ' to "u", 'ऊ' to "u",
        'ए' to "e", 'ऐ' to "ai", 'ओ' to "o", 'औ' to "au",
        'क' to "k", 'ख' to "kh", 'ग' to "g", 'घ' to "gh",
        'च' to "ch", 'छ' to "chh", 'ज' to "j", 'झ' to "jh",
        'ट' to "t", 'ठ' to "th", 'ड' to "d", 'ढ' to "dh", 'ण' to "n",
        'त' to "t", 'थ' to "th", 'द' to "d", 'ध' to "dh", 'न' to "n",
        'प' to "p", 'फ' to "f", 'ब' to "b", 'भ' to "bh", 'म' to "m",
        'य' to "y", 'र' to "r", 'ल' to "l", 'व' to "v",
        'श' to "sh", 'ष' to "sh", 'स' to "s", 'ह' to "h",
        'ा' to "a", 'ि' to "i", 'ी' to "i", 'ु' to "u", 'ू' to "u",
        'े' to "e", 'ै' to "ai", 'ो' to "o", 'ौ' to "au",
        'ं' to "n", 'ँ' to "n", '्' to "",
        '०' to "0", '१' to "1", '२' to "2", '३' to "3", '४' to "4",
        '५' to "5", '६' to "6", '७' to "7", '८' to "8", '९' to "9"
    )

    fun toLatin(input: String): String {
        val sb = StringBuilder(input.length)
        for (ch in input) {
            val mapped = devanagariMap[ch]
            if (mapped != null) sb.append(mapped) else sb.append(ch)
        }
        return sb.toString()
    }

    fun cleanText(input: String): String {
        return toLatin(input)
            .lowercase()
            .replace(Regex("[^a-z0-9\\s:./-]"), " ")
            .replace(Regex("\\s+"), " ")
            .trim()
    }

    /**
     * Collapses common Indian phonetic spelling variations:
     * ph -> f, w -> v, sh -> s, ee -> i, oo -> u, c -> k, z -> j, double chars -> single.
     */
    fun phoneticKey(word: String): String {
        var s = cleanText(word).replace(" ", "")
        if (s.isEmpty()) return ""
        s = s.replace("ph", "f")
            .replace("sh", "s")
            .replace("chh", "ch")
            .replace("bh", "b")
            .replace("kh", "k")
            .replace("gh", "g")
            .replace("dh", "d")
            .replace("th", "t")
            .replace("w", "v")
            .replace("ee", "i")
            .replace("oo", "u")
            .replace("aa", "a")
            .replace("z", "j")
            .replace("q", "k")
            .replace(Regex("c(?![h])"), "k")
            .replace(Regex("(.)\\1+"), "$1")
        return s
    }
}
