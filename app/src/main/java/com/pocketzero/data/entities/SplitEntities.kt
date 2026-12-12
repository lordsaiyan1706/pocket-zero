package com.pocketzero.data.entities

import androidx.room.Embedded
import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey
import androidx.room.Relation
import com.pocketzero.domain.splits.GroupKind
import com.pocketzero.domain.splits.SettlementMethod
import com.pocketzero.domain.splits.SplitMethod

/** A person you share money with. Exactly one row has isMe = 1. Never hard-deleted once used, so history stays intact. */
@Entity(tableName = "people", indices = [Index("isMe")])
data class PersonEntity(
    @PrimaryKey val id: String,
    val name: String,
    val phone: String?,
    val email: String?,
    val isMe: Boolean,
    val archived: Boolean,
    val createdAt: Long,
    val updatedAt: Long,
)

@Entity(tableName = "split_groups")
data class SplitGroupEntity(
    @PrimaryKey val id: String,
    val name: String,
    val kind: GroupKind,
    val icon: String,
    val description: String?,
    val currency: String,
    val archived: Boolean,
    val simplifyDebts: Boolean,
    val deleted: Boolean,
    val createdAt: Long,
    val updatedAt: Long,
)

/** Membership is kept after removal (removedAt set) so past expenses still name the person. */
@Entity(
    tableName = "group_members",
    primaryKeys = ["groupId", "personId"],
    indices = [Index("personId")],
    foreignKeys = [
        ForeignKey(entity = SplitGroupEntity::class, parentColumns = ["id"], childColumns = ["groupId"], onDelete = ForeignKey.CASCADE),
        ForeignKey(entity = PersonEntity::class, parentColumns = ["id"], childColumns = ["personId"], onDelete = ForeignKey.RESTRICT),
    ],
)
data class GroupMemberEntity(
    val groupId: String,
    val personId: String,
    val joinedAt: Long,
    val removedAt: Long?,
)

@Entity(
    tableName = "split_expenses",
    indices = [Index("groupId"), Index("occurredAt"), Index(value = ["sourceTransactionId"], unique = true)],
    foreignKeys = [
        ForeignKey(entity = SplitGroupEntity::class, parentColumns = ["id"], childColumns = ["groupId"], onDelete = ForeignKey.RESTRICT),
        ForeignKey(entity = TransactionEntity::class, parentColumns = ["id"], childColumns = ["sourceTransactionId"], onDelete = ForeignKey.SET_NULL),
    ],
)
data class SplitExpenseEntity(
    @PrimaryKey val id: String,
    /** Null for expenses shared with friends outside any group. */
    val groupId: String?,
    val title: String,
    val amountMinor: Long,
    val currency: String,
    val categoryId: String,
    val occurredAt: Long,
    val method: SplitMethod,
    val notes: String?,
    val receiptPath: String?,
    /** The personal transaction this was split from. Unique: one personal payment can be split once. */
    val sourceTransactionId: String?,
    val deleted: Boolean,
    val createdAt: Long,
    val updatedAt: Long,
)

@Entity(
    tableName = "expense_payers",
    primaryKeys = ["expenseId", "personId"],
    indices = [Index("personId")],
    foreignKeys = [
        ForeignKey(entity = SplitExpenseEntity::class, parentColumns = ["id"], childColumns = ["expenseId"], onDelete = ForeignKey.CASCADE),
        ForeignKey(entity = PersonEntity::class, parentColumns = ["id"], childColumns = ["personId"], onDelete = ForeignKey.RESTRICT),
    ],
)
data class ExpensePayerEntity(val expenseId: String, val personId: String, val amountMinor: Long)

@Entity(
    tableName = "expense_shares",
    primaryKeys = ["expenseId", "personId"],
    indices = [Index("personId")],
    foreignKeys = [
        ForeignKey(entity = SplitExpenseEntity::class, parentColumns = ["id"], childColumns = ["expenseId"], onDelete = ForeignKey.CASCADE),
        ForeignKey(entity = PersonEntity::class, parentColumns = ["id"], childColumns = ["personId"], onDelete = ForeignKey.RESTRICT),
    ],
)
data class ExpenseShareEntity(
    val expenseId: String,
    val personId: String,
    val amountMinor: Long,
    /** What the user typed: basis points, share weight or exact paise, depending on the method. */
    val input: Long?,
)

@Entity(
    tableName = "settlements",
    indices = [Index("groupId"), Index("fromPersonId"), Index("toPersonId"), Index("occurredAt"), Index(value = ["linkedTransactionId"], unique = true)],
    foreignKeys = [
        ForeignKey(entity = SplitGroupEntity::class, parentColumns = ["id"], childColumns = ["groupId"], onDelete = ForeignKey.RESTRICT),
        ForeignKey(entity = PersonEntity::class, parentColumns = ["id"], childColumns = ["fromPersonId"], onDelete = ForeignKey.RESTRICT),
        ForeignKey(entity = PersonEntity::class, parentColumns = ["id"], childColumns = ["toPersonId"], onDelete = ForeignKey.RESTRICT),
        ForeignKey(entity = TransactionEntity::class, parentColumns = ["id"], childColumns = ["linkedTransactionId"], onDelete = ForeignKey.SET_NULL),
    ],
)
data class SettlementEntity(
    @PrimaryKey val id: String,
    val groupId: String?,
    val fromPersonId: String,
    val toPersonId: String,
    val amountMinor: Long,
    val currency: String,
    val method: SettlementMethod,
    val occurredAt: Long,
    val note: String?,
    /** The detected payment that was this settlement. Unique, so the same payment can't settle twice. */
    val linkedTransactionId: String?,
    val deleted: Boolean,
    val createdAt: Long,
    val updatedAt: Long,
)

data class ExpenseWithParts(
    @Embedded val expense: SplitExpenseEntity,
    @Relation(parentColumn = "id", entityColumn = "expenseId") val payers: List<ExpensePayerEntity>,
    @Relation(parentColumn = "id", entityColumn = "expenseId") val shares: List<ExpenseShareEntity>,
)
