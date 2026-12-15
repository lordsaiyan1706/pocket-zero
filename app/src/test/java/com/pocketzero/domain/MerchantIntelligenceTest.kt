package com.pocketzero.domain

import com.google.common.truth.Truth.assertThat
import com.pocketzero.data.repositories.ActivityFilter
import com.pocketzero.data.repositories.MethodFilter
import com.pocketzero.domain.categorization.Categorizer
import com.pocketzero.domain.categorization.CategoryIds
import com.pocketzero.domain.categorization.MerchantResolver
import com.pocketzero.domain.categorization.PaymentApps
import com.pocketzero.domain.models.EngineSettings
import com.pocketzero.domain.models.MerchantRule
import com.pocketzero.domain.models.PaymentMethod
import com.pocketzero.domain.models.RawNotification
import com.pocketzero.domain.models.TransactionType
import com.pocketzero.sms.SmsMessages
import kotlinx.coroutines.runBlocking
import org.junit.Test

/** Who was paid, how, and with which app: kept apart and only taken from evidence. */
class MerchantIntelligenceTest {
    private val h = TestHarness()
    private val settings = EngineSettings()
    private fun post(n: RawNotification) = runBlocking { h.processor.process(n, settings) }

    @Test fun `registered company names and bank abbreviations resolve to the brand`() {
        assertThat(MerchantResolver.resolve("BUNDL TECHNOLOGIES PRIVATE LIMITED", null)).isEqualTo("Swiggy")
        assertThat(MerchantResolver.resolve("TATA STARBUCKS PRIVA", null)).isEqualTo("Starbucks")
        assertThat(MerchantResolver.resolve("Zepto Marketplace Pr", null)).isEqualTo("Zepto")
        assertThat(MerchantResolver.resolve("Interglobe Aviation Ltd", null)).isEqualTo("IndiGo")
        assertThat(MerchantResolver.resolve("AMAZON WEB SERVICES", null)).isEqualTo("AWS")
    }

    @Test fun `gateway UPI IDs name the merchant behind them`() {
        assertThat(MerchantResolver.resolve(null, "swiggy.rzp@hdfcbank")).isEqualTo("Swiggy")
        assertThat(MerchantResolver.resolve(null, "zeptopayu@axisbank")).isEqualTo("Zepto")
        assertThat(MerchantResolver.resolve("PAYU PAYMENTS", "zomato-order@ptybl")).isEqualTo("Zomato")
    }

    @Test fun `ambiguous or unknown names are left alone`() {
        assertThat(MerchantResolver.resolve("INDIGO PAINTS LTD", null)).isNull()
        assertThat(MerchantResolver.resolve("APOLLO TYRES", null)).isNull()
        assertThat(MerchantResolver.resolve("Ramesh Kumar", "ramesh.k@okaxis")).isNull()
        assertThat(MerchantResolver.resolve(null, "ani@oksbi")).isNull() // a person, not Ola
        assertThat(MerchantResolver.resolve("Sharma General Store", "q12345678@ybl")).isNull()
    }

    @Test fun `a bank SMS names the brand and keeps the payee's UPI ID, but no payment app`() {
        val tx = post(SmsMessages.toRaw("VM-HDFCBK", "Rs 349.00 debited from A/c XX1234 to VPA swiggy.rzp@hdfcbank on 10-12-26. UPI Ref 412300000011", at(13, 0), id = 1)).transaction!!
        assertThat(tx.merchant).isEqualTo("Swiggy")
        assertThat(tx.categoryId).isEqualTo(CategoryIds.FOOD)
        assertThat(tx.paymentMethod).isEqualTo(PaymentMethod.UPI)
        assertThat(tx.counterpartyVpa).isEqualTo("swiggy.rzp@hdfcbank")
        // The payee's @handle says nothing about which app the user paid with.
        assertThat(tx.paymentApp).isNull()
    }

    @Test fun `the payment app comes from its own notification, also when merged with the bank SMS`() {
        val sms = post(SmsMessages.toRaw("AX-HDFCBK", "Sent Rs.450.00 From HDFC Bank A/C *1234 To SWIGGY On 10/12/26 Ref 412345678901", at(14, 30), id = 2)).transaction!!
        assertThat(sms.paymentApp).isNull()
        post(notif(Pkg.GPAY, "You paid ₹450 to Swiggy. UPI transaction ID: 412345678901", at(14, 30, 20), key = "gpay|1"))
        val merged = h.store.transactions.values.single()
        assertThat(merged.paymentApp).isEqualTo(Pkg.GPAY)
        assertThat(PaymentApps.displayName(merged.paymentApp!!)).isEqualTo("Google Pay")
        assertThat(merged.categoryId).isEqualTo(CategoryIds.FOOD) // category, method and app stay separate
        assertThat(merged.paymentMethod).isEqualTo(PaymentMethod.UPI)
    }

    @Test fun `a bank app is a source, not a payment app`() {
        assertThat(PaymentApps.fromPackage(Pkg.HDFC)).isNull()
        assertThat(PaymentApps.fromPackage(Pkg.PHONEPE)).isEqualTo(Pkg.PHONEPE)
        assertThat(PaymentApps.displayName(Pkg.AMAZON)).isEqualTo("Amazon Pay")
    }

    @Test fun `a name and category learned for a UPI ID apply to later payments`() {
        h.store.rules += MerchantRule("r1", Categorizer.vpaPattern("9876543210@ybl"), CategoryIds.FOOD, true, 0, displayName = "Dosa corner")
        val tx = post(SmsMessages.toRaw("VM-HDFCBK", "Rs 120.00 debited from A/c XX1234 to VPA 9876543210@ybl on 10-12-26. UPI Ref 412300000021", at(9, 0), id = 3)).transaction!!
        assertThat(tx.merchant).isEqualTo("Dosa corner")
        assertThat(tx.categoryId).isEqualTo(CategoryIds.FOOD)
    }

    @Test fun `a learned UPI rule does not turn money in into spending`() {
        val rules = listOf(MerchantRule("r", Categorizer.vpaPattern("a@ybl"), CategoryIds.FOOD, true, 0))
        assertThat(Categorizer().categorize(TransactionType.EXPENSE, null, null, rules, "a@ybl")).isEqualTo(CategoryIds.FOOD)
        val transfers = listOf(MerchantRule("r", Categorizer.vpaPattern("a@ybl"), CategoryIds.TRANSFERS, true, 0))
        assertThat(Categorizer().categorize(TransactionType.INCOME, null, null, transfers, "a@ybl")).isEqualTo(CategoryIds.INCOME)
        // UPI rules never match merchant names.
        assertThat(Categorizer().suggest("vpa:a@ybl", rules)).isNotEqualTo(CategoryIds.FOOD)
    }

    @Test fun `payment method and app filters are parameterised`() {
        val q = ActivityFilter(methods = setOf(MethodFilter.UPI, MethodFilter.CARD), paymentApps = setOf(Pkg.GPAY))
        assertThat(q.activeCount).isEqualTo(2)
        val sql = q.toQuery().sql
        assertThat(sql).contains("paymentMethod IN (?,?,?,?)")
        assertThat(sql).contains("paymentApp IN (?)")
        assertThat(sql).doesNotContain(Pkg.GPAY)
    }
}
