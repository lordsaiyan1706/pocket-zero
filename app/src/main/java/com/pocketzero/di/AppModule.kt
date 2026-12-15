package com.pocketzero.di

import android.content.Context
import androidx.room.Room
import com.pocketzero.data.database.PocketZeroDatabase
import com.pocketzero.data.database.RoomLedgerStore
import com.pocketzero.domain.categorization.Categorizer
import com.pocketzero.domain.engine.LedgerStore
import com.pocketzero.domain.engine.TransactionProcessor
import com.pocketzero.domain.insights.InsightsCalculator
import com.pocketzero.domain.parsers.TransactionParserChain
import com.pocketzero.domain.recurring.RecurringDetector
import dagger.Binds
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import java.time.ZoneId
import javax.inject.Singleton

@Module
@InstallIn(SingletonComponent::class)
object DatabaseModule {
    @Provides @Singleton
    fun database(@ApplicationContext context: Context): PocketZeroDatabase =
        Room.databaseBuilder(context, PocketZeroDatabase::class.java, PocketZeroDatabase.NAME)
            .addMigrations(*PocketZeroDatabase.MIGRATIONS)
            .build()
}

@Module
@InstallIn(SingletonComponent::class)
object EngineModule {
    @Provides @Singleton fun categorizer() = Categorizer()
    @Provides fun zone(): ZoneId = ZoneId.systemDefault()
    @Provides @Singleton fun insights(zone: ZoneId) = InsightsCalculator(zone)
    @Provides @Singleton fun analytics(zone: ZoneId) = com.pocketzero.domain.insights.SpendingAnalytics(zone)
    @Provides @Singleton fun intelligence(zone: ZoneId) = com.pocketzero.domain.insights.Intelligence(zone)
    @Provides @Singleton fun recap() = com.pocketzero.domain.insights.RecapGenerator { m, c -> com.pocketzero.utils.Formatters.money(m, c, decimals = false) }
    @Provides @Singleton fun personality(zone: ZoneId) = com.pocketzero.domain.insights.PersonalityClassifier(zone)
    @Provides @Singleton fun recurring(zone: ZoneId) = RecurringDetector(zone)

    @Provides @Singleton
    fun processor(store: LedgerStore, categorizer: Categorizer, zone: ZoneId) = TransactionProcessor(
        store = store,
        parserChain = TransactionParserChain.default(zone),
        categorizer = categorizer,
        zone = zone,
    )
}

@Module
@InstallIn(SingletonComponent::class)
abstract class BindingsModule {
    @Binds abstract fun ledgerStore(impl: RoomLedgerStore): LedgerStore
    @Binds abstract fun smsSource(impl: com.pocketzero.sms.AndroidSmsInbox): com.pocketzero.sms.SmsSource
}
