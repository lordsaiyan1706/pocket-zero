package com.pocketzero.domain.categorization

/**
 * Produces a stable merchant key so that "STARBUCKS COFFEE INDIA PVT LTD", "Starbucks" and "starbucks@hdfcbank"
 * can be compared. The key is for matching only; the display name is kept as captured.
 */
object MerchantNormalizer {
    private val noiseSuffixes = Regex(
        "\\b(?:pvt|private|ltd|limited|llp|inc|india|technologies|technology|tech|services|service|retail|online|payments?|commerce|enterprises?|store|stores|co|corp|corporation)\\b",
    )
    private val aliases = mapOf(
        "amzn" to "amazon", "amazon pay" to "amazon", "amazonpay" to "amazon", "amazon in" to "amazon", "amazon seller services" to "amazon",
        "swiggy instamart" to "instamart", "bundl" to "swiggy", "zomato ltd" to "zomato", "eternal" to "zomato",
        "uber india" to "uber", "uber bv" to "uber", "olacabs" to "ola", "ani" to "ola",
        "netflix com" to "netflix", "spotify india" to "spotify", "google play" to "google play", "googleplay" to "google play",
        "irctc" to "irctc", "bookmyshow" to "bookmyshow", "bigtree" to "bookmyshow",
        "reliance jio" to "jio", "jio prepaid" to "jio", "bharti airtel" to "airtel", "airtel payments" to "airtel",
        "flipkart internet" to "flipkart", "myntra designs" to "myntra",
    )

    fun key(merchant: String?): String? {
        if (merchant.isNullOrBlank()) return null
        var s = merchant.lowercase().trim()
        if ('@' in s) {
            // VPA: keep the handle without bank suffix and trailing digits, e.g. "starbucks.12@hdfcbank" -> "starbucks"
            s = s.substringBefore('@')
            s = s.replace(Regex("^(?:paytm|bharatpe|gpay|phonepe|upi|q)[-.]?"), "")
            s = s.replace(Regex("[._-]?\\d+$"), "")
        }
        s = s.replace(Regex("[^a-z0-9 ]"), " ")
        s = s.replace(noiseSuffixes, " ")
        s = s.replace(Regex("\\b\\d{3,}\\b"), " ")
        s = s.replace(Regex("\\s+"), " ").trim()
        if (s.isEmpty()) return null
        aliases[s]?.let { return it }
        aliases.entries.firstOrNull { s.startsWith(it.key + " ") }?.let { return it.value }
        return s
    }

    /** Jaro-Winkler-like similarity blended with token overlap, 0..1. */
    fun similarity(a: String?, b: String?): Double {
        if (a == null || b == null) return 0.0
        if (a == b) return 1.0
        val ta = a.split(' ').filter { it.isNotEmpty() }.toSet()
        val tb = b.split(' ').filter { it.isNotEmpty() }.toSet()
        val compactA = a.replace(" ", "")
        val compactB = b.replace(" ", "")
        if (compactA == compactB) return 1.0
        if (compactA.length >= 4 && compactB.length >= 4 && (compactA.startsWith(compactB) || compactB.startsWith(compactA))) return 0.9
        val overlap = if (ta.isEmpty() || tb.isEmpty()) 0.0 else ta.intersect(tb).size.toDouble() / minOf(ta.size, tb.size)
        return maxOf(overlap * 0.95, jaroWinkler(compactA, compactB))
    }

    fun jaroWinkler(s1: String, s2: String): Double {
        if (s1.isEmpty() || s2.isEmpty()) return 0.0
        val matchDistance = (maxOf(s1.length, s2.length) / 2 - 1).coerceAtLeast(0)
        val m1 = BooleanArray(s1.length)
        val m2 = BooleanArray(s2.length)
        var matches = 0
        for (i in s1.indices) {
            val start = maxOf(0, i - matchDistance)
            val end = minOf(i + matchDistance + 1, s2.length)
            for (j in start until end) {
                if (m2[j] || s1[i] != s2[j]) continue
                m1[i] = true; m2[j] = true; matches++; break
            }
        }
        if (matches == 0) return 0.0
        var t = 0.0
        var k = 0
        for (i in s1.indices) {
            if (!m1[i]) continue
            while (!m2[k]) k++
            if (s1[i] != s2[k]) t += 0.5
            k++
        }
        val m = matches.toDouble()
        val jaro = (m / s1.length + m / s2.length + (m - t) / m) / 3.0
        var prefix = 0
        while (prefix < minOf(4, s1.length, s2.length) && s1[prefix] == s2[prefix]) prefix++
        return jaro + prefix * 0.1 * (1 - jaro)
    }
}
