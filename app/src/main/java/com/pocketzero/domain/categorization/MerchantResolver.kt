package com.pocketzero.domain.categorization

/**
 * Finds the business behind a payee when it can be established: a registered company name ("BUNDL TECHNOLOGIES" is
 * Swiggy), a shortened bank description ("TATA STARBUCKS PRIVA") or a payment-gateway UPI ID ("swiggy.rzp@hdfcbank",
 * "zeptopayu@axisbank"). Only exact entries in [brands] are used; anything else returns null and the name stays as the
 * message gave it. Nothing is guessed.
 */
object MerchantResolver {
    /** Normalised name or alias -> display name. Keys are MerchantNormalizer keys (lower case, legal suffixes removed). */
    private val brands: Map<String, String> = buildMap {
        // Aliases go through the same normaliser as payee names, so legal suffixes are handled identically.
        fun brand(name: String, vararg aliases: String) {
            (aliases.toList() + name.lowercase()).forEach { a -> put(MerchantNormalizer.key(a) ?: a, name) }
        }
        // Food and groceries
        brand("Swiggy", "swiggy", "bundl", "swiggy food"); brand("Swiggy Instamart", "instamart", "swiggy instamart")
        brand("Zomato", "zomato", "zomato media", "eternal"); brand("Blinkit", "blinkit", "grofers", "blink")
        brand("Zepto", "zepto", "zepto marketplace", "kiranakart", "geddit convenience"); brand("BigBasket", "bigbasket", "big basket", "innovative retail concepts", "supermarket grocery supplies")
        brand("DMart", "dmart", "avenue supermarts", "dmart ready"); brand("JioMart", "jiomart"); brand("Country Delight", "country delight")
        brand("Starbucks", "starbucks", "tata starbucks"); brand("Domino's", "dominos", "domino s", "jubilant foodworks")
        brand("McDonald's", "mcdonalds", "mcdonald s", "hardcastle restaurants", "connaught plaza restaurants"); brand("KFC", "kfc")
        brand("Pizza Hut", "pizza hut"); brand("Burger King", "burger king", "restaurant brands asia"); brand("Subway", "subway")
        brand("Chaayos", "chaayos", "sunshine teahouse"); brand("Third Wave Coffee", "third wave coffee"); brand("Blue Tokai", "blue tokai")
        brand("Haldiram's", "haldiram", "haldirams"); brand("EatSure", "eatsure", "rebel foods"); brand("Licious", "licious", "delightful gourmet")
        // Shopping
        brand("Amazon", "amazon", "amazon seller", "amazon pay", "amazonpay"); brand("AWS", "amazon web", "amazon internet"); brand("Flipkart", "flipkart"); brand("Myntra", "myntra")
        brand("AJIO", "ajio"); brand("Nykaa", "nykaa", "fsn e commerce ventures", "fsn"); brand("Meesho", "meesho", "fashnear")
        brand("Croma", "croma", "infiniti"); brand("Reliance Digital", "reliance digital"); brand("Decathlon", "decathlon", "decathlon sports")
        brand("IKEA", "ikea"); brand("Lenskart", "lenskart"); brand("Tata CLiQ", "tata cliq"); brand("FirstCry", "firstcry", "brainbees")
        // Transport and travel
        brand("Uber", "uber", "uber bv", "uber india systems", "uber systems"); brand("Ola", "ola", "olacabs", "ani"); brand("Rapido", "rapido", "roppen transportation")
        brand("Namma Yatri", "namma yatri"); brand("IRCTC", "irctc"); brand("MakeMyTrip", "makemytrip"); brand("Goibibo", "goibibo", "ibibo group")
        brand("Cleartrip", "cleartrip"); brand("ixigo", "ixigo", "le travenues"); brand("IndiGo", "indigo", "interglobe aviation")
        brand("Air India", "air india"); brand("Akasa Air", "akasa", "snv aviation"); brand("redBus", "redbus"); brand("OYO", "oyo", "oravel stays")
        // Fuel
        brand("Indian Oil", "indian oil", "iocl"); brand("HP Petrol", "hpcl", "hindustan petroleum"); brand("Bharat Petroleum", "bpcl", "bharat petroleum")
        brand("Shell", "shell"); brand("Nayara", "nayara")
        // Bills and subscriptions
        brand("Airtel", "airtel", "bharti airtel", "bharti hexacom"); brand("Jio", "jio", "reliance jio", "reliance jio infocomm"); brand("Vi", "vodafone idea")
        brand("BSNL", "bsnl"); brand("Netflix", "netflix"); brand("Spotify", "spotify"); brand("Google Play", "google play", "googleplay")
        brand("YouTube", "youtube", "youtube premium"); brand("JioHotstar", "hotstar", "disney hotstar", "jiohotstar", "novi digital")
        brand("Apple", "apple", "apple media services", "apple com bill"); brand("Microsoft", "microsoft"); brand("BookMyShow", "bookmyshow", "bigtree entertainment")
        brand("PVR INOX", "pvr", "pvr inox", "inox")
        // Health and personal care
        brand("Tata 1mg", "1mg", "tata 1mg"); brand("PharmEasy", "pharmeasy", "axelia solutions"); brand("Apollo", "apollo", "apollo pharmacy", "apollo hospitals")
        brand("Netmeds", "netmeds"); brand("MedPlus", "medplus"); brand("cult.fit", "cult fit", "cultfit", "curefit"); brand("Urban Company", "urban company", "urbanclap")
    }

    /** Tokens in gateway UPI IDs that name the gateway or a channel, not the merchant. */
    private val gatewayTokens = setOf(
        "rzp", "razorpay", "payu", "payuaxis", "cf", "cashfree", "billdesk", "bd", "pg", "paytm", "ptm", "pay", "payment", "payments",
        "upi", "merchant", "mer", "bharatpe", "phonepe", "gpay", "online", "in", "ind", "india", "ccavenue", "juspay", "easebuzz",
    )

    /**
     * Single words that also name unrelated businesses ("INDIGO PAINTS", "APOLLO TYRES", "SHELL" companies): matched only
     * as the whole name, never as the first word of a longer one.
     */
    private val ambiguous = setOf("indigo", "apple", "apollo", "shell", "ola", "ani", "jio", "vi", "oyo", "subway", "infiniti", "blink", "fsn", "pvr", "inox")

    /** The brand for this payee, or null when it can't be established confidently. */
    fun resolve(name: String?, vpa: String?): String? {
        name?.let { n ->
            val key = MerchantNormalizer.key(n) ?: return@let
            brands[key]?.let { return it }
            // A longer name that starts with a known one: "zepto marketplace pr", "tata starbucks priva" (cut short by
            // the bank), "croma infiniti". Multi-word aliases, or distinctive single words of 5+ letters.
            brands.keys
                .filter { a -> key.startsWith("$a ") && (' ' in a || (a.length >= 5 && a !in ambiguous)) }
                .maxByOrNull { it.length }
                ?.let { return brands[it] }
        }
        vpa?.let { v ->
            val local = v.lowercase().substringBefore('@')
            val tokens = local.split('.', '-', '_').filter { it.isNotEmpty() }
            val meaningful = tokens.filter { it !in gatewayTokens && it.any(Char::isLetter) && !Regex("^q?\\d+$").matches(it) }
            // "swiggy.rzp", "zomato-order", "zeptopayu": strip a gateway suffix glued to the name too.
            for (t in meaningful) {
                // "ani@oksbi" is a person called Ani, not Ola: short or shared words never identify a business by ID.
                if (t in ambiguous) continue
                brands[t]?.let { return it }
                val glued = gatewayTokens.filter { it.length >= 3 && t.endsWith(it) }.map { t.removeSuffix(it) }.firstOrNull { it.length >= 4 }
                glued?.let { g -> brands[g]?.let { return it } }
            }
        }
        return null
    }
}
