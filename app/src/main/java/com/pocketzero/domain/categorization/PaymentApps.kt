package com.pocketzero.domain.categorization

import com.pocketzero.domain.models.SourceType
import com.pocketzero.domain.parsers.SourceRegistry

/**
 * The app the user paid with. Known only from evidence that the app itself reported the payment (its notification,
 * directly or merged into the same transaction). A UPI ID in an SMS belongs to the payee's provider, not the payer's
 * app, so it is never used to guess this.
 */
object PaymentApps {
    private val appTypes = setOf(SourceType.UPI_APP, SourceType.WALLET_APP)
    /** Shopping apps that also take UPI/wallet payments in their own name. */
    private val payingShoppingApps = setOf("in.amazon.mShop.android.shopping")

    /** The package as a payment app, or null when that source isn't a payment app (banks, SMS, statements). */
    fun fromPackage(packageName: String?): String? {
        if (packageName == null) return null
        val app = SourceRegistry.identify(packageName)
        return packageName.takeIf { app.type in appTypes || it in payingShoppingApps }
    }

    fun displayName(packageName: String): String = when (packageName) {
        "in.amazon.mShop.android.shopping" -> "Amazon Pay"
        else -> SourceRegistry.identify(packageName).displayName
    }

    /** Payment apps Pocket Zero recognises, for filters. */
    val known: List<String> get() = SourceRegistry.known.map { it.packageName }.filter { fromPackage(it) != null }
}
