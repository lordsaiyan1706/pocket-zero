package com.pocketzero.presentation.detail

import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.pocketzero.data.repositories.DuplicateLogItem
import com.pocketzero.domain.models.DuplicateReason
import com.pocketzero.domain.models.DuplicateResolution
import com.pocketzero.domain.parsers.SourceRegistry
import com.pocketzero.presentation.components.SecondaryButton
import com.pocketzero.presentation.components.SectionLabel
import com.pocketzero.presentation.components.title
import com.pocketzero.presentation.theme.Pz
import com.pocketzero.presentation.theme.Radii
import com.pocketzero.presentation.theme.Spacing
import com.pocketzero.utils.Formatters

fun reasonText(r: DuplicateReason): String = when (r) {
    DuplicateReason.SAME_NOTIFICATION -> "Same notification delivered again"
    DuplicateReason.SAME_REFERENCE -> "Same transaction reference"
    DuplicateReason.CROSS_SOURCE_MATCH -> "Same amount, merchant and time from another app"
    DuplicateReason.PROBABLE_MATCH -> "Possibly the same payment"
    DuplicateReason.SELF_TRANSFER_SUSPECTED -> "Looks like money moved between your accounts"
    DuplicateReason.CONFIRMS_PENDING -> "Confirms a pending payment you added"
}

fun resolutionText(r: DuplicateResolution): String = when (r) {
    DuplicateResolution.AUTO_MERGED -> "Merged automatically"
    DuplicateResolution.PENDING -> "Waiting for you"
    DuplicateResolution.CONFIRMED_DUPLICATE -> "Confirmed by you"
    DuplicateResolution.KEPT_SEPARATE -> "Kept as separate"
}

fun reporterName(reporter: String?): String {
    if (reporter == null) return "Unknown"
    val pkg = reporter.substringBefore('#')
    val sender = reporter.substringAfter('#', "")
    val name = SourceRegistry.displayName(pkg)
    return if (sender.isNotEmpty()) "$name ($sender)" else name
}

@Composable
fun DuplicateCard(
    item: DuplicateLogItem,
    onMerge: () -> Unit,
    onKeepBoth: () -> Unit,
    onTransfer: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val e = item.event
    Column(
        modifier.fillMaxWidth().border(0.75.dp, Pz.colors.divider, RoundedCornerShape(Radii.md)).padding(Spacing.md),
    ) {
        Row {
            SectionLabel(resolutionText(e.resolution), Modifier.weight(1f), color = if (e.resolution == DuplicateResolution.PENDING) Pz.colors.accent else Pz.colors.secondary)
            Text(Formatters.ago(e.detectedAt), style = Pz.type.label, color = Pz.colors.tertiary)
        }
        Spacer(Modifier.height(6.dp))
        Text(reasonText(e.matchReason), style = Pz.type.body, color = Pz.colors.primary)
        Spacer(Modifier.height(4.dp))
        val existing = item.existing
        val lines = buildList {
            existing?.let { add("Recorded: ${it.title()} · ${Formatters.money(it.amountMinor, it.currency)} · ${Formatters.day(it.occurredAt)} ${Formatters.time(it.occurredAt)}") }
            item.incoming?.let { add("Incoming: ${it.title()} · ${Formatters.money(it.amountMinor, it.currency)} · ${Formatters.time(it.occurredAt)}") }
            add("Reported by ${reporterName(e.incomingSource)} · match ${(e.confidence * 100).toInt()}%")
        }
        lines.forEach { Text(it, style = Pz.type.bodySmall, color = Pz.colors.secondary) }
        if (e.resolution == DuplicateResolution.PENDING) {
            Spacer(Modifier.height(Spacing.md))
            Row(horizontalArrangement = Arrangement.spacedBy(Spacing.sm)) {
                if (e.matchReason == DuplicateReason.SELF_TRANSFER_SUSPECTED) {
                    SecondaryButton("It's a transfer", onTransfer, Modifier.weight(1f))
                    SecondaryButton("Keep as is", onKeepBoth, Modifier.weight(1f))
                } else {
                    SecondaryButton("Same payment", onMerge, Modifier.weight(1f))
                    SecondaryButton("Keep both", onKeepBoth, Modifier.weight(1f))
                }
            }
        }
    }
}

