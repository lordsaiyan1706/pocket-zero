package com.pocketzero.domain.parsers

import com.pocketzero.domain.models.SourceApp
import com.pocketzero.domain.models.SourceType

/**
 * Known notification sources. Users choose which are enabled; unknown apps are only processed if the user adds them.
 * Messaging apps are listed because bank SMS appear as their notifications: this needs no SMS permission.
 */
object SourceRegistry {
    val known: List<SourceApp> = listOf(
        SourceApp("com.google.android.apps.nbu.paisa.user", "Google Pay", SourceType.UPI_APP),
        SourceApp("com.phonepe.app", "PhonePe", SourceType.UPI_APP),
        SourceApp("net.one97.paytm", "Paytm", SourceType.UPI_APP),
        SourceApp("in.org.npci.upiapp", "BHIM", SourceType.UPI_APP),
        SourceApp("com.dreamplug.androidapp", "CRED", SourceType.UPI_APP),
        SourceApp("in.amazon.mShop.android.shopping", "Amazon", SourceType.ECOMMERCE_APP),
        SourceApp("com.mobikwik_new", "MobiKwik", SourceType.WALLET_APP),
        SourceApp("com.freecharge.android", "Freecharge", SourceType.WALLET_APP),
        SourceApp("com.snapwork.hdfc", "HDFC Bank", SourceType.BANK_APP),
        SourceApp("com.hdfcbank.payzapp", "PayZapp", SourceType.WALLET_APP),
        SourceApp("com.csam.icici.bank.imobile", "ICICI iMobile", SourceType.BANK_APP),
        SourceApp("com.sbi.lotusintouch", "SBI YONO", SourceType.BANK_APP),
        SourceApp("com.sbi.SBIFreedomPlus", "SBI YONO Lite", SourceType.BANK_APP),
        SourceApp("com.axis.mobile", "Axis Mobile", SourceType.BANK_APP),
        SourceApp("com.msf.kbank.mobile", "Kotak Bank", SourceType.BANK_APP),
        SourceApp("com.idfcfirstbank.optimus", "IDFC FIRST", SourceType.BANK_APP),
        SourceApp("com.bankofbaroda.mconnect", "Bank of Baroda", SourceType.BANK_APP),
        SourceApp("com.yesbank", "YES Bank", SourceType.BANK_APP),
        SourceApp("com.sbicard.sbicardmobile", "SBI Card", SourceType.CARD_APP),
        SourceApp("com.epifi.paisa", "Fi", SourceType.BANK_APP),
        SourceApp("money.jupiter", "Jupiter", SourceType.BANK_APP),
        SourceApp("com.google.android.apps.messaging", "Google Messages", SourceType.SMS_NOTIFICATION),
        SourceApp("com.samsung.android.messaging", "Samsung Messages", SourceType.SMS_NOTIFICATION),
        SourceApp("com.android.mms", "Messages", SourceType.SMS_NOTIFICATION),
        SourceApp("com.nothing.messaging", "Nothing Messages", SourceType.SMS_NOTIFICATION),
        SourceApp("com.truecaller", "Truecaller", SourceType.SMS_NOTIFICATION),
    )

    private val byPackage = known.associateBy { it.packageName }

    /** Enabled by default on first run: payment apps and messaging apps (for bank SMS). */
    val defaultEnabled: Set<String> = known.map { it.packageName }.toSet()

    const val SIMULATOR_PACKAGE = "pocketzero.simulator"
    /** Source of transactions imported from a bank statement file. */
    const val STATEMENT_PACKAGE = "pocketzero.statement"
    /** SMS read directly from the inbox (history scan) or received live, with the user's permission. */
    const val SMS_PACKAGE = "pocketzero.sms"

    fun identify(packageName: String): SourceApp = byPackage[packageName]
        ?: when (packageName) {
            SIMULATOR_PACKAGE -> SourceApp(packageName, "Simulator", SourceType.SIMULATOR)
            STATEMENT_PACKAGE -> SourceApp(packageName, "Bank statement", SourceType.STATEMENT)
            SMS_PACKAGE -> SourceApp(packageName, "SMS", SourceType.SMS_NOTIFICATION)
            else -> SourceApp(packageName, packageName, SourceType.UNKNOWN)
        }

    fun isKnown(packageName: String) = byPackage.containsKey(packageName)

    fun displayName(packageName: String?): String = packageName?.let { identify(it).displayName } ?: "Manual"
}
