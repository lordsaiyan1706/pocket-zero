package com.pocketzero.domain.categorization

import com.pocketzero.domain.models.Category
import com.pocketzero.domain.models.CategoryType

object CategoryIds {
    const val FOOD = "food"
    const val GROCERIES = "groceries"
    const val SHOPPING = "shopping"
    const val TRANSPORT = "transport"
    const val FUEL = "fuel"
    const val ENTERTAINMENT = "entertainment"
    const val BILLS = "bills"
    const val HEALTHCARE = "health"
    const val TRAVEL = "travel"
    const val EDUCATION = "education"
    const val RENT = "rent"
    const val SUBSCRIPTIONS = "subscriptions"
    const val PERSONAL_CARE = "personal_care"
    const val TRANSFERS = "transfers"
    const val INCOME = "income"
    const val CASH = "cash"
    const val OTHERS = "others"
    /** Credit card bill payments, when the user counts card bills as spending. */
    const val CARD_BILL = "card_bill"
    const val INVESTMENTS = "investments"
    /** EMIs and loan repayments. */
    const val LOANS = "loans"
}

object DefaultCategories {
    val all: List<Category> = listOf(
        Category(CategoryIds.FOOD, "Food & Dining", "food", CategoryType.EXPENSE, true, 0),
        Category(CategoryIds.GROCERIES, "Groceries", "basket", CategoryType.EXPENSE, true, 1),
        Category(CategoryIds.SHOPPING, "Shopping", "bag", CategoryType.EXPENSE, true, 2),
        Category(CategoryIds.TRANSPORT, "Transport", "car", CategoryType.EXPENSE, true, 3),
        Category(CategoryIds.FUEL, "Fuel", "fuel", CategoryType.EXPENSE, true, 4),
        Category(CategoryIds.ENTERTAINMENT, "Entertainment", "play", CategoryType.EXPENSE, true, 5),
        Category(CategoryIds.BILLS, "Bills & Utilities", "bolt", CategoryType.EXPENSE, true, 6),
        Category(CategoryIds.HEALTHCARE, "Healthcare", "health", CategoryType.EXPENSE, true, 7),
        Category(CategoryIds.TRAVEL, "Travel", "plane", CategoryType.EXPENSE, true, 8),
        Category(CategoryIds.EDUCATION, "Education", "book", CategoryType.EXPENSE, true, 9),
        Category(CategoryIds.RENT, "Rent", "rent", CategoryType.EXPENSE, true, 10),
        Category(CategoryIds.SUBSCRIPTIONS, "Subscriptions", "subs", CategoryType.EXPENSE, true, 11),
        Category(CategoryIds.PERSONAL_CARE, "Personal Care", "personal", CategoryType.EXPENSE, true, 12),
        Category(CategoryIds.CASH, "Cash", "cash", CategoryType.EXPENSE, true, 13),
        Category(CategoryIds.TRANSFERS, "Transfers", "swap", CategoryType.NEUTRAL, true, 14),
        Category(CategoryIds.INCOME, "Income", "arrow_in", CategoryType.INCOME, true, 15),
        Category(CategoryIds.OTHERS, "Others", "dot", CategoryType.EXPENSE, true, 16),
        Category(CategoryIds.CARD_BILL, "Credit card bill", "card", CategoryType.EXPENSE, true, 17),
        Category(CategoryIds.INVESTMENTS, "Investments", "insights", CategoryType.NEUTRAL, true, 18),
        Category(CategoryIds.LOANS, "EMI & Loans", "bank", CategoryType.EXPENSE, true, 19),
    )
}

/** Built-in merchant/keyword knowledge. Works fully offline. Keys are matched against normalised merchant keys. */
object BuiltInMerchantMap {
    val merchants: Map<String, String> = buildMap {
        listOf("swiggy", "zomato", "starbucks", "dominos", "domino s", "mcdonalds", "mcdonald s", "kfc", "pizza hut", "burger king", "subway",
            "chaayos", "third wave coffee", "blue tokai", "haldiram", "barbeque nation", "eatsure", "faasos", "box8", "behrouz", "costa coffee",
            "cafe coffee day", "ccd", "taco bell", "wow momo", "biryani").forEach { put(it, CategoryIds.FOOD) }
        listOf("blinkit", "zepto", "instamart", "bigbasket", "big basket", "dmart", "avenue supermarts", "jiomart", "more retail", "spencers",
            "nature s basket", "grofers", "dunzo", "milkbasket", "country delight", "licious", "freshtohome").forEach { put(it, CategoryIds.GROCERIES) }
        listOf("amazon", "flipkart", "myntra", "ajio", "meesho", "nykaa fashion", "tata cliq", "croma", "reliance digital", "decathlon",
            "ikea", "h m", "zara", "uniqlo", "lifestyle", "westside", "shoppers stop", "pantaloons", "snapdeal", "firstcry", "lenskart").forEach { put(it, CategoryIds.SHOPPING) }
        listOf("uber", "ola", "rapido", "namma yatri", "blusmart", "metro", "dmrc", "bmrcl", "mmrda", "fastag", "redbus", "yulu", "bounce").forEach { put(it, CategoryIds.TRANSPORT) }
        listOf("indian oil", "iocl", "hpcl", "hindustan petroleum", "bpcl", "bharat petroleum", "shell", "nayara", "jio bp", "petrol", "fuel").forEach { put(it, CategoryIds.FUEL) }
        listOf("bookmyshow", "pvr", "inox", "cinepolis", "paytm insider", "district", "steam", "playstation", "xbox", "dream11").forEach { put(it, CategoryIds.ENTERTAINMENT) }
        listOf("airtel", "jio", "vi", "vodafone idea", "bsnl", "act fibernet", "hathway", "tata power", "adani electricity", "bescom", "msedcl",
            "tneb", "bses", "mahanagar gas", "indraprastha gas", "tata play", "dish tv", "electricity", "water bill", "gas bill", "broadband", "recharge").forEach { put(it, CategoryIds.BILLS) }
        listOf("apollo", "pharmeasy", "1mg", "tata 1mg", "netmeds", "medplus", "practo", "cult fit", "cultfit", "hospital", "clinic", "pharmacy",
            "diagnostics", "healthians").forEach { put(it, CategoryIds.HEALTHCARE) }
        listOf("irctc", "makemytrip", "goibibo", "cleartrip", "yatra", "ixigo", "indigo", "interglobe", "air india", "akasa", "spicejet",
            "vistara", "oyo", "airbnb", "booking com", "agoda", "taj hotels", "marriott").forEach { put(it, CategoryIds.TRAVEL) }
        listOf("byju", "byjus", "unacademy", "coursera", "udemy", "upgrad", "vedantu", "physics wallah", "school", "college", "university").forEach { put(it, CategoryIds.EDUCATION) }
        listOf("nobroker", "nestaway", "rent", "housing com").forEach { put(it, CategoryIds.RENT) }
        listOf("netflix", "spotify", "youtube premium", "youtube", "google play", "apple", "apple com bill", "hotstar", "disney hotstar", "jiohotstar",
            "prime video", "amazon prime", "sonyliv", "zee5", "audible", "linkedin", "notion", "microsoft", "google one", "icloud", "chatgpt",
            "openai", "anthropic", "claude").forEach { put(it, CategoryIds.SUBSCRIPTIONS) }
        listOf("nykaa", "urban company", "urbanclap", "salon", "spa", "lakme", "naturals", "mamaearth", "purplle").forEach { put(it, CategoryIds.PERSONAL_CARE) }
    }

    /** Keywords searched in the merchant key and in the notification text, lower priority than merchants. */
    val textKeywords: List<Pair<Regex, String>> = listOf(
        Regex("\\b(?:restaurant|cafe|food|dining|eatery|kitchen|bakery)\\b") to CategoryIds.FOOD,
        Regex("\\b(?:supermarket|grocery|groceries|kirana|mart)\\b") to CategoryIds.GROCERIES,
        Regex("\\b(?:petrol|diesel|fuel|filling station|petroleum)\\b") to CategoryIds.FUEL,
        Regex("\\b(?:electricity|broadband|postpaid|prepaid|recharge|dth|gas bill|water bill|utility)\\b") to CategoryIds.BILLS,
        Regex("\\b(?:pharmacy|medical|hospital|clinic|chemist|diagnostic)\\b") to CategoryIds.HEALTHCARE,
        Regex("\\b(?:hotel|flight|airlines|railway|train ticket)\\b") to CategoryIds.TRAVEL,
        Regex("\\b(?:subscription|renewal|membership)\\b") to CategoryIds.SUBSCRIPTIONS,
        Regex("\\b(?:tuition|school fee|college fee|course)\\b") to CategoryIds.EDUCATION,
        Regex("\\b(?:rent)\\b") to CategoryIds.RENT,
        Regex("\\b(?:emi|loan (?:repayment|instal+ment|emi)|instal+ment (?:of|for) .{0,20}loan)\\b") to CategoryIds.LOANS,
    )
}
