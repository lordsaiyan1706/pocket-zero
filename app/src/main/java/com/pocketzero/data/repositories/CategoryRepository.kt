package com.pocketzero.data.repositories

import com.pocketzero.data.database.PocketZeroDatabase
import com.pocketzero.data.database.toDomain
import com.pocketzero.data.database.toEntity
import com.pocketzero.domain.categorization.DefaultCategories
import com.pocketzero.domain.models.Category
import com.pocketzero.domain.models.MerchantRule
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class CategoryRepository @Inject constructor(private val db: PocketZeroDatabase) {
    val categories: Flow<List<Category>> = db.categoryDao().observeAll().map { l -> l.map { it.toDomain() } }
    val userRules: Flow<List<MerchantRule>> = db.merchantRuleDao().observeUserRules().map { l -> l.map { it.toDomain() } }

    /** Idempotent: inserts default categories that do not exist yet (also covers categories added in updates). */
    suspend fun seedDefaults() = db.categoryDao().insertIgnore(DefaultCategories.all.map { it.toEntity() })

    suspend fun deleteRule(id: String) = db.merchantRuleDao().delete(id)
}
