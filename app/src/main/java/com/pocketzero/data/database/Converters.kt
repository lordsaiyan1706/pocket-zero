package com.pocketzero.data.database

import androidx.room.TypeConverter
import com.pocketzero.domain.models.CategoryType
import com.pocketzero.domain.models.DuplicateReason
import com.pocketzero.domain.models.DuplicateResolution
import com.pocketzero.domain.models.PaymentMethod
import com.pocketzero.domain.models.ProcessingStatus
import com.pocketzero.domain.models.ReviewStatus
import com.pocketzero.domain.models.SourceType
import com.pocketzero.domain.models.TimeSource
import com.pocketzero.domain.models.TransactionType

/** Enums are stored by name so that reordering never corrupts data. Unknown names fall back safely. */
class Converters {
    @TypeConverter fun fromType(v: TransactionType) = v.name
    @TypeConverter fun toType(v: String) = enumValueOrDefault(v, TransactionType.UNKNOWN)
    @TypeConverter fun fromMethod(v: PaymentMethod) = v.name
    @TypeConverter fun toMethod(v: String) = enumValueOrDefault(v, PaymentMethod.UNKNOWN)
    @TypeConverter fun fromSourceType(v: SourceType) = v.name
    @TypeConverter fun toSourceType(v: String) = enumValueOrDefault(v, SourceType.UNKNOWN)
    @TypeConverter fun fromReview(v: ReviewStatus) = v.name
    @TypeConverter fun toReview(v: String) = enumValueOrDefault(v, ReviewStatus.NEEDS_REVIEW)
    @TypeConverter fun fromTimeSource(v: TimeSource) = v.name
    @TypeConverter fun toTimeSource(v: String) = enumValueOrDefault(v, TimeSource.NOTIFICATION_TIME)
    @TypeConverter fun fromStatus(v: ProcessingStatus) = v.name
    @TypeConverter fun toStatus(v: String) = enumValueOrDefault(v, ProcessingStatus.IGNORED_NOT_TRANSACTION)
    @TypeConverter fun fromReason(v: DuplicateReason) = v.name
    @TypeConverter fun toReason(v: String) = enumValueOrDefault(v, DuplicateReason.PROBABLE_MATCH)
    @TypeConverter fun fromResolution(v: DuplicateResolution) = v.name
    @TypeConverter fun toResolution(v: String) = enumValueOrDefault(v, DuplicateResolution.PENDING)
    @TypeConverter fun fromGroupKind(v: com.pocketzero.domain.splits.GroupKind) = v.name
    @TypeConverter fun toGroupKind(v: String) = enumValueOrDefault(v, com.pocketzero.domain.splits.GroupKind.OTHER)
    @TypeConverter fun fromSplitMethod(v: com.pocketzero.domain.splits.SplitMethod) = v.name
    @TypeConverter fun toSplitMethod(v: String) = enumValueOrDefault(v, com.pocketzero.domain.splits.SplitMethod.EXACT)
    @TypeConverter fun fromSettlementMethod(v: com.pocketzero.domain.splits.SettlementMethod) = v.name
    @TypeConverter fun toSettlementMethod(v: String) = enumValueOrDefault(v, com.pocketzero.domain.splits.SettlementMethod.OTHER)
    @TypeConverter fun fromCategoryType(v: CategoryType) = v.name
    @TypeConverter fun toCategoryType(v: String) = enumValueOrDefault(v, CategoryType.EXPENSE)

    private inline fun <reified E : Enum<E>> enumValueOrDefault(name: String, default: E): E =
        enumValues<E>().firstOrNull { it.name == name } ?: default
}
