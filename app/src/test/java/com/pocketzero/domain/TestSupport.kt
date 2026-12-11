package com.pocketzero.domain

import com.pocketzero.domain.engine.TransactionProcessor
import com.pocketzero.domain.models.RawNotification
import com.pocketzero.domain.parsers.TransactionParserChain
import java.time.LocalDateTime
import java.time.ZoneId
import java.util.concurrent.atomic.AtomicInteger

object Pkg {
    const val GPAY = "com.google.android.apps.nbu.paisa.user"
    const val PHONEPE = "com.phonepe.app"
    const val PAYTM = "net.one97.paytm"
    const val SMS = "com.google.android.apps.messaging"
    const val HDFC = "com.snapwork.hdfc"
    const val ICICI = "com.csam.icici.bank.imobile"
    const val CRED = "com.dreamplug.androidapp"
    const val SBI_CARD = "com.sbicard.sbicardmobile"
    const val AMAZON = "in.amazon.mShop.android.shopping"
}

val ZONE: ZoneId = ZoneId.of("Asia/Kolkata")

/** 10 Dec 2026, given time, IST. */
fun at(hour: Int, minute: Int, second: Int = 0, day: Int = 10, month: Int = 12): Long =
    LocalDateTime.of(2026, month, day, hour, minute, second).atZone(ZONE).toInstant().toEpochMilli()

fun notif(pkg: String, text: String, postedAt: Long = at(14, 30), title: String? = null, key: String? = null) =
    RawNotification(packageName = pkg, title = title, text = text, postedAt = postedAt, key = key)

class TestHarness {
    var now: Long = at(14, 30)
    val store = FakeLedgerStore()
    private val ids = AtomicInteger()
    val processor = TransactionProcessor(
        store = store,
        parserChain = TransactionParserChain.default(ZONE),
        zone = ZONE,
        clock = { now },
        newId = { "id-${ids.incrementAndGet()}" },
    )
}
