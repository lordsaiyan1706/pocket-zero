package com.pocketzero.data.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Transaction
import androidx.room.Update
import androidx.room.Upsert
import com.pocketzero.data.entities.ExpensePayerEntity
import com.pocketzero.data.entities.ExpenseShareEntity
import com.pocketzero.data.entities.ExpenseWithParts
import com.pocketzero.data.entities.GroupMemberEntity
import com.pocketzero.data.entities.PersonEntity
import com.pocketzero.data.entities.SettlementEntity
import com.pocketzero.data.entities.SplitExpenseEntity
import com.pocketzero.data.entities.SplitGroupEntity
import kotlinx.coroutines.flow.Flow

@Dao
interface SplitDao {
    // People
    @Query("SELECT * FROM people ORDER BY isMe DESC, name COLLATE NOCASE")
    fun observePeople(): Flow<List<PersonEntity>>

    @Query("SELECT * FROM people WHERE isMe = 1 LIMIT 1")
    suspend fun me(): PersonEntity?

    @Query("SELECT * FROM people WHERE id = :id")
    suspend fun person(id: String): PersonEntity?

    @Insert(onConflict = OnConflictStrategy.ABORT)
    suspend fun insertPerson(p: PersonEntity)

    @Update
    suspend fun updatePerson(p: PersonEntity)

    // Groups
    @Query("SELECT * FROM split_groups WHERE deleted = 0 ORDER BY archived, updatedAt DESC")
    fun observeGroups(): Flow<List<SplitGroupEntity>>

    @Query("SELECT * FROM split_groups WHERE id = :id")
    suspend fun group(id: String): SplitGroupEntity?

    @Upsert
    suspend fun upsertGroup(g: SplitGroupEntity)

    @Query("UPDATE split_groups SET updatedAt = :now WHERE id = :id")
    suspend fun touchGroup(id: String, now: Long)

    // Members
    @Query("SELECT * FROM group_members")
    fun observeMembers(): Flow<List<GroupMemberEntity>>

    @Query("SELECT * FROM group_members WHERE groupId = :groupId")
    suspend fun members(groupId: String): List<GroupMemberEntity>

    @Upsert
    suspend fun upsertMember(m: GroupMemberEntity)

    // Expenses
    @Transaction
    @Query("SELECT * FROM split_expenses WHERE deleted = 0 ORDER BY occurredAt DESC")
    fun observeExpenses(): Flow<List<ExpenseWithParts>>

    @Transaction
    @Query("SELECT * FROM split_expenses WHERE id = :id")
    suspend fun expense(id: String): ExpenseWithParts?

    @Transaction
    @Query("SELECT * FROM split_expenses WHERE deleted = 0 AND groupId = :groupId")
    suspend fun groupExpenses(groupId: String): List<ExpenseWithParts>

    @Query("SELECT * FROM split_expenses WHERE sourceTransactionId = :txId LIMIT 1")
    suspend fun expenseForTransaction(txId: String): SplitExpenseEntity?

    @Upsert
    suspend fun upsertExpense(e: SplitExpenseEntity)

    @Query("DELETE FROM expense_payers WHERE expenseId = :id")
    suspend fun clearPayers(id: String)

    @Query("DELETE FROM expense_shares WHERE expenseId = :id")
    suspend fun clearShares(id: String)

    @Insert
    suspend fun insertPayers(p: List<ExpensePayerEntity>)

    @Insert
    suspend fun insertShares(s: List<ExpenseShareEntity>)

    // Settlements
    @Query("SELECT * FROM settlements WHERE deleted = 0 ORDER BY occurredAt DESC")
    fun observeSettlements(): Flow<List<SettlementEntity>>

    @Query("SELECT * FROM settlements WHERE deleted = 0 AND groupId = :groupId")
    suspend fun groupSettlements(groupId: String): List<SettlementEntity>

    @Query("SELECT * FROM settlements WHERE id = :id")
    suspend fun settlement(id: String): SettlementEntity?

    @Query("SELECT * FROM settlements WHERE linkedTransactionId = :txId LIMIT 1")
    suspend fun settlementForTransaction(txId: String): SettlementEntity?

    @Upsert
    suspend fun upsertSettlement(s: SettlementEntity)

    // Full dumps for backup.
    @Query("SELECT * FROM people") suspend fun allPeople(): List<PersonEntity>
    @Query("SELECT * FROM split_groups") suspend fun allGroups(): List<SplitGroupEntity>
    @Query("SELECT * FROM group_members") suspend fun allMembers(): List<GroupMemberEntity>
    @Transaction @Query("SELECT * FROM split_expenses") suspend fun allExpenses(): List<ExpenseWithParts>
    @Query("SELECT * FROM settlements") suspend fun allSettlements(): List<SettlementEntity>
    @Upsert suspend fun upsertPerson(p: PersonEntity)

    @Query("DELETE FROM split_expenses")
    suspend fun deleteAllExpenses()

    @Query("DELETE FROM settlements")
    suspend fun deleteAllSettlements()

    @Query("DELETE FROM group_members")
    suspend fun deleteAllMembers()

    @Query("DELETE FROM split_groups")
    suspend fun deleteAllGroups()

    @Query("DELETE FROM people")
    suspend fun deleteAllPeople()
}
