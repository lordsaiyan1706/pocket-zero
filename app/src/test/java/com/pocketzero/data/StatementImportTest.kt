package com.pocketzero.data

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.google.common.truth.Truth.assertThat
import com.pocketzero.data.database.PocketZeroDatabase
import com.pocketzero.data.database.toEntity
import com.pocketzero.data.preferences.SettingsRepository
import com.pocketzero.data.repositories.CategoryRepository
import com.pocketzero.data.statements.StatementFileException
import com.pocketzero.data.statements.StatementFileReader
import com.pocketzero.data.statements.StatementImporter
import com.pocketzero.data.statements.StatementImporter.Status
import com.pocketzero.domain.categorization.Categorizer
import com.pocketzero.domain.categorization.CategoryIds
import com.pocketzero.domain.models.PaymentMethod
import com.pocketzero.domain.models.ReviewStatus
import com.pocketzero.domain.models.SourceType
import com.pocketzero.domain.models.TimeSource
import com.pocketzero.domain.models.Transaction
import com.pocketzero.domain.models.TransactionType
import com.pocketzero.domain.parsers.SourceRegistry
import com.pocketzero.domain.statements.StatementLayout
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.ByteArrayOutputStream
import java.time.LocalDate
import java.time.ZoneId
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = android.app.Application::class)
class StatementImportTest {
    private val context = ApplicationProvider.getApplicationContext<Context>()
    private val db = Room.inMemoryDatabaseBuilder(context, PocketZeroDatabase::class.java).allowMainThreadQueries().build()
    private val zone = ZoneId.of("Asia/Kolkata")
    private val importer = StatementImporter(db, Categorizer(), SettingsRepository(context))

    @After fun close() = db.close()

    private val hdfc = """
        |  Date     ,Narration                                                       ,Value Dat,Debit Amount       ,Credit Amount      ,Chq/Ref Number   ,Closing Balance
        |  01/04/25  ,UPI-SWIGGY-SWIGGY8@ICICI-ICIC0DC0099-509112345678-PAYMENT FROM PHONE ,01/04/25 ,450.00             ,0.00               ,0000509112345678 ,12000.00
        |  02/04/25  ,NEFT CR-ICIC0000001-ACME TECHNOLOGIES PVT LTD-SALARY APR          ,02/04/25 ,0.00               ,85000.00           ,ICICN52025040212 ,97000.00
        |  03/04/25  ,ATW-416021XXXXXX1234-S1ANMU23-MUMBAI                             ,03/04/25 ,2000.00            ,0.00               ,0000000000003456 ,95000.00
        |  04/04/25  ,UPI-BLUE TOKAI-BLUETOKAI@YBL-YESB0YBLUPI-509412345678-COFFEE     ,04/04/25 ,180.00             ,0.00               ,0000509412345678 ,94820.00
        |  04/04/25  ,UPI-BLUE TOKAI-BLUETOKAI@YBL-YESB0YBLUPI-509412345678-COFFEE     ,04/04/25 ,180.00             ,0.00               ,0000509412345678 ,94640.00
    """.trimMargin()

    private fun captured(id: String, amount: Long, merchant: String, at: Long, ref: String?) = Transaction(
        id = id, amountMinor = amount, currency = "INR", merchant = merchant, merchantKey = merchant.lowercase(), categoryId = "food",
        type = TransactionType.EXPENSE, paymentMethod = PaymentMethod.UPI, occurredAt = at, timeSource = TimeSource.NOTIFICATION_TIME,
        reference = ref, accountHint = null, sourcePackage = "com.google.android.apps.nbu.paisa.user", sourceSender = null,
        sourceType = SourceType.UPI_APP, originalText = null, confidence = 0.9, isManual = false, isVerified = true,
        reviewStatus = ReviewStatus.CONFIRMED, isRecurring = false, linkedTransactionId = null, notes = null, createdAt = at, updatedAt = at,
    )

    private fun at(day: Int, hour: Int) = LocalDate.of(2025, 4, day).atTime(hour, 15).atZone(zone).toInstant().toEpochMilli()

    @Test fun `preview flags payments already captured and imports the rest once`() = runTest {
        CategoryRepository(db).seedDefaults()
        // Swiggy was captured from the Google Pay notification the evening before the bank posted it.
        db.transactionDao().insert(captured("gpay-1", 450_00, "Swiggy", at(1, 20), null).toEntity())
        val table = StatementFileReader.read(hdfc.toByteArray())
        val preview = importer.preview(table, StatementLayout.detect(table)!!, zone)

        assertThat(preview.candidates).hasSize(5)
        val (swiggy, salary, atm, coffee1, coffee2) = preview.candidates
        assertThat(swiggy.status).isEqualTo(Status.LIKELY_DUPLICATE)
        assertThat(swiggy.match?.id).isEqualTo("gpay-1")
        assertThat(salary.status).isEqualTo(Status.NEW)
        assertThat(salary.transaction.type).isEqualTo(TransactionType.INCOME)
        assertThat(salary.transaction.merchant).isEqualTo("Acme Technologies Pvt Ltd")
        assertThat(atm.transaction.type).isEqualTo(TransactionType.CASH_WITHDRAWAL)
        assertThat(atm.transaction.categoryId).isEqualTo(CategoryIds.CASH)
        assertThat(atm.transaction.merchant).isNull()
        assertThat(coffee1.transaction.id).isNotEqualTo(coffee2.transaction.id) // two identical lines stay two
        assertThat(coffee1.status).isEqualTo(Status.NEW)
        assertThat(coffee1.transaction.sourceType).isEqualTo(SourceType.STATEMENT)
        assertThat(coffee1.transaction.sourcePackage).isEqualTo(SourceRegistry.STATEMENT_PACKAGE)
        assertThat(coffee1.transaction.reference).isEqualTo("0000509412345678")
        assertThat(coffee1.transaction.timeSource).isEqualTo(TimeSource.PARSED_DATE_ONLY)
        assertThat(coffee1.transaction.originalText).contains("BLUE TOKAI")

        val added = importer.import(preview.candidates.filter { it.status == Status.NEW }.map { it.transaction })
        assertThat(added).isEqualTo(4)

        // Importing the same statement again adds nothing.
        val again = importer.preview(table, StatementLayout.detect(table)!!, zone)
        assertThat(again.candidates.map { it.status }).containsExactly(
            Status.LIKELY_DUPLICATE, Status.ALREADY_IMPORTED, Status.ALREADY_IMPORTED, Status.ALREADY_IMPORTED, Status.ALREADY_IMPORTED,
        ).inOrder()
        assertThat(importer.import(again.candidates.map { it.transaction }.drop(1))).isEqualTo(0)
    }

    @Test fun `card bill payments in a statement are recognised`() = runTest {
        val text = """
            |Date,Narration,Chq./Ref.No.,Value Dt,Withdrawal Amt.,Deposit Amt.,Closing Balance
            |30/11/26,UPI-CRED CLUB-*****CLUB@AXISB-UTIB0000114-670030340260-PAYMENT ON CRED,0000670030340260,30/11/26,97155.00,,112314.58
            |01/12/26,IB BILLPAY DR-HDFCYB-552260XXXXXX1234,0000000000000001,01/12/26,4500.00,,107814.58
            |02/12/26,UPI-ZOMATO LTD-ZOMATO.RZP@HDFCBANK-HDFC0MERUPI-670012345678-ORDER,0000670012345678,02/12/26,450.00,,107364.58
        """.trimMargin()
        val table = StatementFileReader.read(text.toByteArray())
        val preview = importer.preview(table, StatementLayout.detect(table)!!, zone)
        assertThat(preview.candidates[0].transaction.type).isEqualTo(TransactionType.CREDIT_CARD_PAYMENT)
        assertThat(preview.candidates[0].transaction.merchant).isEqualTo("Cred Club")
        assertThat(preview.candidates[2].transaction.type).isEqualTo(TransactionType.EXPENSE)
    }

    @Test fun `card bill payee rules apply to imports, past payments, and can be undone`() = runTest {
        val settings = SettingsRepository(context)
        val text = """
            |Date,Narration,Chq./Ref.No.,Value Dt,Withdrawal Amt.,Deposit Amt.,Closing Balance
            |30/11/26,UPI-AU SMALL FINANCE BAN-***************NKCC@HDFCBANK-HDFC0000001-670030340470-PAYMENT,0000670030340470,30/11/26,10254.95,,102059.63
        """.trimMargin()
        val table = StatementFileReader.read(text.toByteArray())
        assertThat(importer.preview(table, StatementLayout.detect(table)!!, zone).candidates.single().transaction.type).isEqualTo(TransactionType.EXPENSE)
        val imported = importer.preview(table, StatementLayout.detect(table)!!, zone).candidates.single().transaction
        importer.import(listOf(imported))

        // Adding the rule converts the past payment and future imports.
        settings.addCardBillPayee("AU SMALL FINANCE")
        val repo = com.pocketzero.data.repositories.TransactionRepository(db, Categorizer())
        assertThat(repo.cardBillRuleMatches("AU SMALL FINANCE")).isEqualTo(1)
        assertThat(repo.applyCardBillRule("AU SMALL FINANCE")).isEqualTo(1)
        assertThat(db.transactionDao().get(imported.id)!!.transactionType).isEqualTo(TransactionType.CREDIT_CARD_PAYMENT)
        val fresh = StatementFileReader.read(text.replace("30/11/26", "30/12/26").replace("670030340470", "670030349999").toByteArray())
        assertThat(importer.preview(fresh, StatementLayout.detect(fresh)!!, zone).candidates.single().transaction.type).isEqualTo(TransactionType.CREDIT_CARD_PAYMENT)

        // Another rule also explains it: removing this one leaves it alone; otherwise it can go back.
        assertThat(repo.cardBillsOnlyFrom("AU SMALL FINANCE", setOf("nkcc@hdfcbank"))).isEmpty()
        val only = repo.cardBillsOnlyFrom("AU SMALL FINANCE", emptySet())
        assertThat(only.map { it.id }).containsExactly(imported.id)
        repo.revertCardBills(only.map { it.id })
        assertThat(db.transactionDao().get(imported.id)!!.transactionType).isEqualTo(TransactionType.EXPENSE)
        settings.removeCardBillPayee("AU SMALL FINANCE")
    }

    @Test fun `a matching bank reference links a capture up to three days apart`() = runTest {
        db.transactionDao().insert(captured("sms-1", 180_00, "Blue Tokai", at(1, 9), "509412345678").toEntity())
        val table = StatementFileReader.read(hdfc.toByteArray())
        val preview = importer.preview(table, StatementLayout.detect(table)!!, zone)
        assertThat(preview.candidates[3].status).isEqualTo(Status.LIKELY_DUPLICATE)
        assertThat(preview.candidates[4].status).isEqualTo(Status.NEW) // each capture matches one line only
    }

    @Test fun `xlsx statements are read, including shared strings and Excel dates`() {
        val bytes = xlsx(
            sharedStrings = listOf("Transaction Date", "Description", "Withdrawal", "Deposit", "UPI/509512345678/Swiggy/swiggy@icici/food"),
            sheet = """
                <row r="1"><c r="A1" t="inlineStr"><is><t>My Bank statement</t></is></c></row>
                <row r="3"><c r="A3" t="s"><v>0</v></c><c r="B3" t="s"><v>1</v></c><c r="C3" t="s"><v>2</v></c><c r="D3" t="s"><v>3</v></c></row>
                <row r="4"><c r="A4"><v>45748</v></c><c r="B4" t="s"><v>4</v></c><c r="C4"><v>320.5</v></c></row>
                <row r="5"><c r="A5" t="str"><v>02/04/2025</v></c><c r="B5" t="inlineStr"><is><t>BY SALARY</t></is></c><c r="D5"><v>50000</v></c></row>
            """.trimIndent(),
        )
        val table = StatementFileReader.read(bytes)
        val map = StatementLayout.detect(table)!!
        assertThat(map.headerRow).isEqualTo(1)
        val rows = com.pocketzero.domain.statements.StatementParser.parse(table, map).rows
        assertThat(rows).hasSize(2)
        assertThat(rows[0].date).isEqualTo(LocalDate.of(2025, 4, 1))
        assertThat(rows[0].amountMinor).isEqualTo(320_50)
        assertThat(rows[1].amountMinor).isEqualTo(50_000_00)
    }

    @Test fun `PDFs and old binary xls files get a clear message`() {
        val pdf = runCatching { StatementFileReader.read("%PDF-1.7 ...".toByteArray()) }.exceptionOrNull()
        assertThat(pdf).isInstanceOf(StatementFileException::class.java)
        assertThat(pdf!!.message).contains("PDF")
        val xls = runCatching { StatementFileReader.read(byteArrayOf(0xD0.toByte(), 0xCF.toByte(), 0x11, 0xE0.toByte(), 0, 0, 0, 0)) }.exceptionOrNull()
        assertThat(xls!!.message).contains(".xlsx")
    }

    private fun xlsx(sharedStrings: List<String>, sheet: String): ByteArray {
        val out = ByteArrayOutputStream()
        ZipOutputStream(out).use { z ->
            fun put(name: String, body: String) { z.putNextEntry(ZipEntry(name)); z.write(body.toByteArray()); z.closeEntry() }
            put("[Content_Types].xml", "<Types/>")
            put("xl/workbook.xml", """<workbook xmlns="http://schemas.openxmlformats.org/spreadsheetml/2006/main" xmlns:r="http://schemas.openxmlformats.org/officeDocument/2006/relationships"><sheets><sheet name="Statement" sheetId="1" r:id="rId1"/></sheets></workbook>""")
            put("xl/_rels/workbook.xml.rels", """<Relationships xmlns="http://schemas.openxmlformats.org/package/2006/relationships"><Relationship Id="rId1" Type="worksheet" Target="worksheets/sheet1.xml"/></Relationships>""")
            put("xl/sharedStrings.xml", """<sst xmlns="http://schemas.openxmlformats.org/spreadsheetml/2006/main">""" +
                sharedStrings.joinToString("") { "<si><t>${it.replace("&", "&amp;")}</t></si>" } + "</sst>")
            put("xl/worksheets/sheet1.xml", """<worksheet xmlns="http://schemas.openxmlformats.org/spreadsheetml/2006/main"><sheetData>$sheet</sheetData></worksheet>""")
        }
        return out.toByteArray()
    }
}
