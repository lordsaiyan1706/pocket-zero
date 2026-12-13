package com.pocketzero.domain

import com.google.common.truth.Truth.assertThat
import com.pocketzero.domain.models.Direction
import com.pocketzero.domain.models.PaymentMethod
import com.pocketzero.domain.statements.DelimitedText
import com.pocketzero.domain.statements.HtmlTable
import com.pocketzero.domain.statements.Narration
import com.pocketzero.domain.statements.StatementLayout
import com.pocketzero.domain.statements.StatementParser
import com.pocketzero.domain.statements.StatementTable
import com.pocketzero.domain.statements.StatementValues
import org.junit.Test
import java.time.LocalDate
import java.time.LocalTime

class StatementParsingTest {

    private fun parse(table: StatementTable) = StatementParser.parse(table, StatementLayout.detect(table)!!)

    @Test fun `HDFC delimited export with padded cells`() {
        val text = """
            |  Date     ,Narration                                                       ,Value Dat,Debit Amount       ,Credit Amount      ,Chq/Ref Number   ,Closing Balance
            |  01/04/25  ,UPI-SWIGGY-SWIGGY8@ICICI-ICIC0DC0099-509112345678-PAYMENT FROM PHONE ,01/04/25 ,450.00             ,0.00               ,0000509112345678 ,12000.00
            |  02/04/25  ,NEFT CR-ICIC0000001-ACME TECHNOLOGIES PVT LTD-SALARY APR          ,02/04/25 ,0.00               ,85000.00           ,ICICN52025040212 ,97000.00
            |  03/04/25  ,ATW-416021XXXXXX1234-S1ANMU23-MUMBAI                             ,03/04/25 ,2000.00            ,0.00               ,0000000000003456 ,95000.00
        """.trimMargin()
        val table = DelimitedText.read(text)
        val map = StatementLayout.detect(table)!!
        assertThat(map.date).isEqualTo(0)
        assertThat(map.description).isEqualTo(1)
        assertThat(map.debit).isEqualTo(3)
        assertThat(map.credit).isEqualTo(4)
        val rows = parse(table).rows
        assertThat(rows).hasSize(3)
        assertThat(rows[0].date).isEqualTo(LocalDate.of(2025, 4, 1))
        assertThat(rows[0].direction).isEqualTo(Direction.DEBIT)
        assertThat(rows[0].amountMinor).isEqualTo(450_00)
        assertThat(rows[0].reference).isEqualTo("0000509112345678")
        assertThat(rows[1].direction).isEqualTo(Direction.CREDIT)
        assertThat(rows[1].amountMinor).isEqualTo(85_000_00)

        assertThat(Narration.details(rows[0].narration).merchant).isEqualTo("Swiggy")
        assertThat(Narration.details(rows[0].narration).method).isEqualTo(PaymentMethod.UPI)
        assertThat(Narration.details(rows[0].narration).vpa).isEqualTo("swiggy8@icici")
        assertThat(Narration.details(rows[0].narration).reference).isEqualTo("509112345678")
        assertThat(Narration.details(rows[1].narration).merchant).isEqualTo("Acme Technologies Pvt Ltd")
        assertThat(Narration.details(rows[1].narration).method).isEqualTo(PaymentMethod.BANK_TRANSFER)
        assertThat(Narration.details(rows[2].narration).method).isEqualTo(PaymentMethod.ATM)
        assertThat(Narration.details(rows[2].narration).merchant).isNull()
    }

    @Test fun `ICICI style with title lines, Indian grouping and an opening balance row`() {
        val text = """
            |DETAILED STATEMENT
            |Account Number,XXXXXXXX1234
            |
            |S No.,Value Date,Transaction Date,Cheque Number,Transaction Remarks,Withdrawal Amount (INR ),Deposit Amount (INR ),Balance (INR )
            |,,,,Opening Balance,,,"12,000.00"
            |1,02/04/2025,02/04/2025,-,UPI/509234567890/Zomato Ltd/zomato@hdfcbank/Pay,"1,299.00",0.00,"10,701.00"
            |2,13/04/2025,13/04/2025,-,BIL/ONL/000123456789/AIRTEL PAYMENTS/AIRTEL,"1,499.00",0.00,"9,202.00"
            |3,15/04/2025,15/04/2025,-,UPI/509234567891/Refund Amazon/amazon@apl/Refund,0.00,"1,20,000.50","1,29,202.50"
            |Total,,,,,"2,798.00","1,20,000.50",
        """.trimMargin()
        val table = DelimitedText.read(text)
        val map = StatementLayout.detect(table)!!
        assertThat(map.headerRow).isEqualTo(3)
        assertThat(map.date).isEqualTo(2) // transaction date preferred over value date
        val parsed = parse(table)
        assertThat(parsed.rows.map { it.amountMinor }).containsExactly(1_299_00L, 1_499_00L, 1_20_000_50L).inOrder()
        assertThat(parsed.rows[1].date).isEqualTo(LocalDate.of(2025, 4, 13))
        assertThat(parsed.skipped).isEqualTo(1) // the Total line (amounts but no date)
        assertThat(Narration.details(parsed.rows[0].narration).merchant).isEqualTo("Zomato Ltd")
        assertThat(Narration.details(parsed.rows[1].narration).merchant).isEqualTo("Airtel Payments")
    }

    @Test fun `SBI style tab separated with month names and blank debit or credit`() {
        val text = "Txn Date\tValue Date\tDescription\tRef No./Cheque No.\tDebit\tCredit\tBalance\n" +
            "1 Apr 2025\t1 Apr 2025\tTO TRANSFER-UPI/DR/509312345678/UBER INDIA/YESB/uber@ybl/Payment--\tTRANSFER TO 4897691162093\t 240.00\t\t 9,760.00\n" +
            "2 Apr 2025\t2 Apr 2025\tBY TRANSFER-UPI/CR/509312345679/RAHUL SHARMA/SBIN/rahul@oksbi/dinner--\tTRANSFER FROM 4897691162094\t\t 500.00\t 10,260.00\n"
        val table = DelimitedText.read(text)
        val rows = parse(table).rows
        assertThat(rows).hasSize(2)
        assertThat(rows[0].date).isEqualTo(LocalDate.of(2025, 4, 1))
        assertThat(rows[0].direction).isEqualTo(Direction.DEBIT)
        assertThat(rows[1].direction).isEqualTo(Direction.CREDIT)
        assertThat(Narration.details(rows[0].narration).merchant).isEqualTo("Uber India")
        assertThat(Narration.details(rows[1].narration).merchant).isEqualTo("Rahul Sharma")
    }

    @Test fun `single amount column with a Dr-Cr column, times and wrapped descriptions`() {
        val text = """
            |Tran Date,Particulars,Amount,Dr / Cr,Balance
            |05-04-2025 14:32:10,POS 416021XXXXXX1234 AMAZON SELLER SERV,"2,000.00",DR,"8,000.00"
            |,BANGALORE IN,,,
            |06-04-2025 09:05 AM,INT.PD:30-06-2025 CREDIT INTEREST,120.55,CR,"8,120.55"
        """.trimMargin()
        val table = DelimitedText.read(text)
        val map = StatementLayout.detect(table)!!
        assertThat(map.amount).isEqualTo(2)
        assertThat(map.drCr).isEqualTo(3)
        val rows = parse(table).rows
        assertThat(rows).hasSize(2)
        assertThat(rows[0].direction).isEqualTo(Direction.DEBIT)
        assertThat(rows[0].time).isEqualTo(LocalTime.of(14, 32, 10))
        assertThat(rows[0].narration).isEqualTo("POS 416021XXXXXX1234 AMAZON SELLER SERV BANGALORE IN")
        assertThat(rows[1].direction).isEqualTo(Direction.CREDIT)
        assertThat(rows[1].time).isEqualTo(LocalTime.of(9, 5))
        assertThat(rows[1].amountMinor).isEqualTo(120_55)
        assertThat(Narration.details(rows[0].narration).merchant).isEqualTo("Amazon Seller Serv Bangalore In")
        assertThat(Narration.details(rows[0].narration).method).isEqualTo(PaymentMethod.DEBIT_CARD)
    }

    @Test fun `signed single amount and amounts with Dr Cr suffixes`() {
        assertThat(StatementValues.amount("1,23,456.78")).isEqualTo(1_23_456_78)
        assertThat(StatementValues.amount("-250")).isEqualTo(-250_00)
        assertThat(StatementValues.amount("(1,200.00)")).isEqualTo(-1_200_00)
        assertThat(StatementValues.amount("1,200.00 Dr")).isEqualTo(-1_200_00)
        assertThat(StatementValues.amount("450 CR")).isEqualTo(450_00)
        assertThat(StatementValues.amount("₹ 99.5")).isEqualTo(99_50)
        assertThat(StatementValues.amount("Rs. 1,000")).isEqualTo(1_000_00)
        assertThat(StatementValues.amount("1234.4999999999")).isEqualTo(1_234_50)
        assertThat(StatementValues.amount("-")).isNull()
        assertThat(StatementValues.amount("abc")).isNull()

        val table = DelimitedText.read("Date;Description;Amount\n2025-04-07;Coffee;-180,00\n2025-04-08;Refund;80\n".replace("-180,00", "-180.00"))
        val rows = parse(table).rows
        assertThat(rows.map { it.direction }).containsExactly(Direction.DEBIT, Direction.CREDIT).inOrder()
    }

    @Test fun `dates in many formats, month-first detection and Excel serials`() {
        fun d(s: String) = StatementValues.dateTime(s)?.first
        assertThat(d("01/04/2025")).isEqualTo(LocalDate.of(2025, 4, 1))
        assertThat(d("1/4/25")).isEqualTo(LocalDate.of(2025, 4, 1))
        assertThat(d("01-Apr-2025")).isEqualTo(LocalDate.of(2025, 4, 1))
        assertThat(d("01-APR-25")).isEqualTo(LocalDate.of(2025, 4, 1))
        assertThat(d("1 April 2025")).isEqualTo(LocalDate.of(2025, 4, 1))
        assertThat(d("2025-04-01")).isEqualTo(LocalDate.of(2025, 4, 1))
        assertThat(d("01.04.2025")).isEqualTo(LocalDate.of(2025, 4, 1))
        assertThat(d("Apr 1, 2025")).isEqualTo(LocalDate.of(2025, 4, 1))
        assertThat(d("45748")).isEqualTo(LocalDate.of(2025, 4, 1))
        assertThat(StatementValues.dateTime("45748.75")?.second).isEqualTo(LocalTime.of(18, 0))
        assertThat(d("Opening Balance")).isNull()
        assertThat(StatementValues.dayFirst(listOf("04/01/2025", "04/13/2025"))).isFalse()
        assertThat(StatementValues.dayFirst(listOf("01/04/2025", "13/04/2025"))).isTrue()
        assertThat(StatementValues.dateTime("04/13/2025", dayFirst = false)?.first).isEqualTo(LocalDate.of(2025, 4, 13))
    }

    @Test fun `HTML table disguised as xls`() {
        val html = """
            <html><body><table>
            <tr><td colspan="3">Statement of Account</td></tr>
            <tr><th>Txn Date</th><th>Description</th><th>Debit</th><th>Credit</th></tr>
            <tr><td>10/04/2025</td><td>UPI/DR/509412345678/BigBasket &amp; Co/bb@ybl</td><td>1,050.00</td><td>&nbsp;</td></tr>
            <tr><td>11/04/2025</td><td>BY CASH DEPOSIT</td><td></td><td>5,000.00</td></tr>
            </table></body></html>
        """.trimIndent()
        assertThat(HtmlTable.looksLikeHtml(html)).isTrue()
        val rows = parse(HtmlTable.read(html)).rows
        assertThat(rows).hasSize(2)
        assertThat(rows[0].amountMinor).isEqualTo(1_050_00)
        assertThat(Narration.details(rows[0].narration).merchant).isEqualTo("BigBasket & Co")
        assertThat(rows[1].direction).isEqualTo(Direction.CREDIT)
    }

    @Test fun `no header means no layout`() {
        assertThat(StatementLayout.detect(DelimitedText.read("hello,world\n1,2\n"))).isNull()
    }
}
