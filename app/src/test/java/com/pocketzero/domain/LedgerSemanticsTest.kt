package com.pocketzero.domain

import com.google.common.truth.Truth.assertThat
import com.pocketzero.domain.categorization.Categorizer
import com.pocketzero.domain.categorization.CategoryIds
import com.pocketzero.domain.categorization.DecisionMethod
import com.pocketzero.domain.models.MerchantRule
import com.pocketzero.domain.models.TransactionType
import com.pocketzero.domain.parsers.TransactionDetector
import com.pocketzero.domain.parsers.TransactionDetector.Outcome
import com.pocketzero.sms.SmsMessages
import kotlinx.coroutines.runBlocking
import org.junit.Test

/** The ledger meanings beyond plain spending and income, and the explainable category decision. */
class LedgerSemanticsTest {
    private val h = TestHarness()
    private var n = 0L
    private fun sms(text: String) = runBlocking { h.processor.process(SmsMessages.toRaw("VM-HDFCBK", text, at(14, 30), ++n), com.pocketzero.domain.models.EngineSettings()) }.transaction

    @Test fun `investments, redemptions, loans and reversed income get their own meaning`() {
        assertThat(sms("Rs 5,000.00 debited from A/c XX1234 for SIP in Axis Mutual Fund on 10-12-26.")!!.type).isEqualTo(TransactionType.INVESTMENT)
        assertThat(sms("Rs 8,000.00 credited to A/c XX1234 on 10-12-26 towards redemption of mutual fund units.")!!.type).isEqualTo(TransactionType.INVESTMENT_RETURN)
        assertThat(sms("Your fixed deposit has matured. Rs 1,05,000.00 credited to A/c XX1234 on 10-12-26.")!!.type).isEqualTo(TransactionType.INVESTMENT_RETURN)
        assertThat(sms("Your home loan of Rs 2,00,000.00 has been disbursed to A/c XX1234 on 10-12-26.")!!.type).isEqualTo(TransactionType.LOAN_DISBURSEMENT)
        assertThat(sms("Rs 2,500.00 debited from A/c XX1234 on 10-12-26 towards reversal of NEFT credit. Ref N1234567").let { it!!.type }).isEqualTo(TransactionType.INCOME_REVERSAL)
    }

    @Test fun `loan offers are still not transactions`() {
        listOf(
            "Rs 5,00,000 pre-approved personal loan can be credited to your a/c XX1234 instantly. Apply now: bit.ly/x",
            "Get a loan of up to Rs 3,00,000 disbursed in 10 minutes. T&C apply.",
            "Congratulations! Your loan of Rs 50,000 has been disbursed... is waiting for you. Click to avail the offer.",
        ).forEach { assertThat(TransactionDetector.detect(it)).isEqualTo(Outcome.NOT_TRANSACTION) }
    }

    @Test fun `investments and loans land in their own categories`() {
        assertThat(sms("Rs 5,000.00 debited from A/c XX1234 for SIP in Axis Mutual Fund on 10-12-26.")!!.categoryId).isEqualTo(CategoryIds.INVESTMENTS)
        assertThat(sms("Your home loan of Rs 2,00,000.00 has been disbursed to A/c XX1234 on 10-12-26.")!!.categoryId).isEqualTo(CategoryIds.LOANS)
        assertThat(sms("Rs 3,000.00 debited from A/c XX1234 towards EMI for loan a/c XX9876 on 05-12-26.")!!.categoryId).isEqualTo(CategoryIds.LOANS)
    }

    @Test fun `every category decision says how it was made`() {
        val c = Categorizer()
        val rules = listOf(
            MerchantRule("1", Categorizer.vpaPattern("asha@okaxis"), CategoryIds.TRANSFERS, true, 0),
            MerchantRule("2", "blue tokai", CategoryIds.FOOD, true, 0),
        )
        fun d(type: TransactionType, merchant: String?, vpa: String? = null, text: String = "") =
            c.decide(type, com.pocketzero.domain.categorization.MerchantNormalizer.key(merchant), text, rules, vpa)

        d(TransactionType.EXPENSE, "Asha", "asha@okaxis").let {
            assertThat(it.categoryId).isEqualTo(CategoryIds.TRANSFERS)
            assertThat(it.method).isEqualTo(DecisionMethod.USER_UPI_RULE)
        }
        assertThat(d(TransactionType.EXPENSE, "Blue Tokai").method).isEqualTo(DecisionMethod.USER_MERCHANT_RULE)
        assertThat(d(TransactionType.INCOME, "Asha", "asha@okaxis").method).isEqualTo(DecisionMethod.TRANSACTION_TYPE)
        assertThat(d(TransactionType.EXPENSE, "Swiggy").categoryId).isEqualTo(CategoryIds.FOOD)
        d(TransactionType.EXPENSE, "q83625172").let {
            assertThat(it.categoryId).isEqualTo(CategoryIds.OTHERS)
            assertThat(it.method).isEqualTo(DecisionMethod.FALLBACK)
        }
    }

    @Test fun `an optional model is consulted only above its threshold and never over the user's rules`() {
        val model = com.pocketzero.domain.categorization.CategoryModel { _, _, _ -> CategoryIds.SHOPPING to 0.9 }
        val c = Categorizer(model = model)
        val userRule = listOf(MerchantRule("1", "zyxw traders", CategoryIds.GROCERIES, true, 0))
        assertThat(c.decide(TransactionType.EXPENSE, "zyxw traders", "", userRule).method).isEqualTo(DecisionMethod.USER_MERCHANT_RULE)
        c.decide(TransactionType.EXPENSE, "qwerty ltd", "", emptyList()).let {
            assertThat(it.categoryId).isEqualTo(CategoryIds.SHOPPING)
            assertThat(it.method).isEqualTo(DecisionMethod.MODEL)
        }
        val unsure = Categorizer(model = { _, _, _ -> CategoryIds.SHOPPING to 0.5 })
        assertThat(unsure.decide(TransactionType.EXPENSE, "qwerty ltd", "", emptyList()).method).isNotEqualTo(DecisionMethod.MODEL)
        assertThat(Categorizer(model = model).decide(TransactionType.INVESTMENT, "qwerty ltd", "", emptyList()).categoryId).isEqualTo(CategoryIds.INVESTMENTS)
    }
}
