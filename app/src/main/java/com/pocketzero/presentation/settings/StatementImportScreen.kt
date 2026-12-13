package com.pocketzero.presentation.settings

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CheckboxDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.pocketzero.data.statements.StatementImporter.Candidate
import com.pocketzero.data.statements.StatementImporter.Status
import com.pocketzero.domain.statements.ColumnMap
import com.pocketzero.presentation.components.AmountText
import com.pocketzero.presentation.components.AnimatedCheck
import com.pocketzero.presentation.components.PrimaryButton
import com.pocketzero.presentation.components.ScreenHeader
import com.pocketzero.presentation.components.SecondaryButton
import com.pocketzero.presentation.components.SectionLabel
import com.pocketzero.presentation.components.SettingRow
import com.pocketzero.presentation.components.Spinner
import com.pocketzero.presentation.components.ThinDivider
import com.pocketzero.presentation.components.title
import com.pocketzero.presentation.theme.Elevation
import com.pocketzero.presentation.theme.Pz
import com.pocketzero.presentation.theme.Radii
import com.pocketzero.presentation.theme.Spacing
import com.pocketzero.presentation.theme.pzSurface
import com.pocketzero.utils.Formatters
import java.time.format.DateTimeFormatter
import java.util.Locale

private val rowDate = DateTimeFormatter.ofPattern("d MMM yyyy", Locale.ENGLISH)

@Composable
fun StatementImportScreen(viewModel: StatementImportViewModel, onBack: () -> Unit) {
    val s by viewModel.state.collectAsStateWithLifecycle()
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri -> uri?.let(viewModel::open) }
    val pick = {
        picker.launch(arrayOf("text/csv", "text/comma-separated-values", "text/plain", "text/html", "application/vnd.ms-excel",
            "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet", "application/octet-stream", "*/*"))
    }
    var columns by remember { mutableStateOf(false) }

    Column(Modifier.fillMaxSize()) {
        ScreenHeader("Import statement", onBack = onBack)
        when (s.stage) {
            ImportStage.PICK -> PickStep(s.error, pick)
            ImportStage.LOADING -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { Spinner() }
            ImportStage.PREVIEW -> PreviewStep(s, viewModel, onColumns = { columns = true }, onPick = pick)
            ImportStage.DONE -> DoneStep(s.imported, onBack, onAnother = { viewModel.reset(); pick() })
        }
    }
    if (columns) ColumnsSheet(s, viewModel, onDismiss = { columns = false })
}

@Composable
private fun PickStep(error: String?, onPick: () -> Unit) {
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = Spacing.screen)) {
        Text(
            "Bring in transactions from a statement downloaded from net banking: CSV or Excel (.xlsx), or the .xls file some banks " +
                "provide. You'll see every transaction before anything is added, and payments Pocket Zero already recorded are flagged.",
            style = Pz.type.body, color = Pz.colors.secondary,
        )
        Spacer(Modifier.height(Spacing.md))
        Text("The file is read on this phone. Nothing is uploaded.", style = Pz.type.bodySmall, color = Pz.colors.tertiary)
        if (error != null) {
            Spacer(Modifier.height(Spacing.lg))
            Text(error, style = Pz.type.body, color = Pz.colors.expense)
        }
        Spacer(Modifier.height(Spacing.lg))
        PrimaryButton(if (error == null) "Choose file" else "Choose another file", onPick, Modifier.fillMaxWidth())
        Spacer(Modifier.height(Spacing.lg))
        SectionLabel("Tips")
        Spacer(Modifier.height(Spacing.sm))
        listOf(
            "Download the statement as Excel or CSV for the period you need.",
            "PDF statements can't be read. Older .xls files: open and save as .xlsx or .csv first.",
            "Importing the same or an overlapping statement again never adds a line twice.",
        ).forEach { Text("· $it", style = Pz.type.bodySmall, color = Pz.colors.secondary, modifier = Modifier.padding(vertical = 3.dp)) }
    }
}

@Composable
private fun PreviewStep(s: StatementImportState, vm: StatementImportViewModel, onColumns: () -> Unit, onPick: () -> Unit) {
    Column(Modifier.fillMaxSize()) {
        LazyColumn(Modifier.weight(1f)) {
            item { Summary(s, onColumns, onPick) }
            items(s.candidates, key = { it.transaction.id }) { c -> CandidateRow(c, c.transaction.id in s.selected) { vm.toggle(c.transaction.id) } }
            item { Spacer(Modifier.height(Spacing.lg)) }
        }
        Column(Modifier.fillMaxWidth().padding(Spacing.screen).navigationBarsPadding()) {
            val n = s.selectedCount
            PrimaryButton(if (n == 1) "Import 1 transaction" else "Import $n transactions", vm::import, Modifier.fillMaxWidth(), enabled = n > 0)
        }
    }
}

@Composable
private fun Summary(s: StatementImportState, onColumns: () -> Unit, onPick: () -> Unit) {
    Column(Modifier.padding(horizontal = 12.dp).fillMaxWidth().pzSurface(Elevation.Raised, RoundedCornerShape(Radii.panel)).padding(Spacing.md)) {
        Text(s.fileName ?: "Statement", style = Pz.type.title, color = Pz.colors.primary, maxLines = 1, overflow = TextOverflow.Ellipsis)
        val dates = s.candidates.map { it.row.date }
        if (dates.isNotEmpty()) {
            Text("${dates.min().format(rowDate)} – ${dates.max().format(rowDate)} · ${s.candidates.size} transactions", style = Pz.type.bodySmall, color = Pz.colors.secondary)
        }
        Spacer(Modifier.height(Spacing.sm))
        val parts = buildList {
            add("${s.count(Status.NEW)} new")
            if (s.count(Status.LIKELY_DUPLICATE) > 0) add("${s.count(Status.LIKELY_DUPLICATE)} already recorded")
            if (s.count(Status.ALREADY_IMPORTED) > 0) add("${s.count(Status.ALREADY_IMPORTED)} imported before")
            if (s.skipped > 0) add("${s.skipped} lines skipped")
        }
        if (s.candidates.isNotEmpty()) Text(parts.joinToString(" · "), style = Pz.type.body, color = Pz.colors.primary)
        if (s.count(Status.LIKELY_DUPLICATE) > 0) {
            Text("Already-recorded payments are unticked so they aren't counted twice.", style = Pz.type.bodySmall, color = Pz.colors.secondary)
        }
        s.error?.let { Spacer(Modifier.height(Spacing.sm)); Text(it, style = Pz.type.bodySmall, color = Pz.colors.expense) }
        Spacer(Modifier.height(Spacing.md))
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            SecondaryButton("Columns", onColumns, Modifier.weight(1f))
            SecondaryButton("Other file", onPick, Modifier.weight(1f))
        }
    }
    Spacer(Modifier.height(Spacing.sm))
}

@Composable
private fun CandidateRow(c: Candidate, checked: Boolean, onToggle: () -> Unit) {
    val enabled = c.status != Status.ALREADY_IMPORTED
    Row(
        Modifier.fillMaxWidth().clickable(enabled = enabled, onClick = onToggle).padding(start = 8.dp, end = Spacing.screen, top = 6.dp, bottom = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Checkbox(
            checked = checked && enabled, onCheckedChange = { onToggle() }, enabled = enabled,
            colors = CheckboxDefaults.colors(checkedColor = Pz.colors.primary, uncheckedColor = Pz.colors.tertiary, checkmarkColor = Pz.colors.background),
        )
        Column(Modifier.weight(1f)) {
            Text(c.transaction.title(), style = Pz.type.body, color = if (enabled) Pz.colors.primary else Pz.colors.tertiary, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(
                c.row.date.format(rowDate) + " · " + c.row.narration.ifEmpty { "No description" },
                style = Pz.type.bodySmall, color = Pz.colors.secondary, maxLines = 1, overflow = TextOverflow.Ellipsis,
            )
            when (c.status) {
                Status.LIKELY_DUPLICATE -> c.match?.let { m ->
                    Text("Already recorded: ${m.title()} · ${Formatters.day(m.occurredAt)}", style = Pz.type.bodySmall, color = Pz.colors.accent, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                Status.ALREADY_IMPORTED -> Text("Imported before", style = Pz.type.bodySmall, color = Pz.colors.tertiary)
                Status.NEW -> Unit
            }
        }
        Spacer(Modifier.width(Spacing.sm))
        AmountText(c.transaction)
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ColumnsSheet(s: StatementImportState, vm: StatementImportViewModel, onDismiss: () -> Unit) {
    val table = s.table ?: return
    val map = s.map ?: return
    var picking by remember { mutableStateOf<String?>(null) }
    val headers = s.headers
    fun label(i: Int?) = if (i == null) "None" else headers.getOrNull(i)?.ifBlank { null } ?: "Column ${i + 1}"
    val roles: List<Triple<String, Int?, (Int?) -> ColumnMap>> = listOf(
        Triple("Date", map.date) { i -> map.copy(date = i ?: 0) },
        Triple("Description", map.description) { i -> map.copy(description = i) },
        Triple("Money out (debit)", map.debit) { i -> map.copy(debit = i, amount = if (i != null) null else map.amount) },
        Triple("Money in (credit)", map.credit) { i -> map.copy(credit = i, amount = if (i != null) null else map.amount) },
        Triple("Single amount column", map.amount) { i -> map.copy(amount = i, debit = if (i != null) null else map.debit, credit = if (i != null) null else map.credit) },
        Triple("Dr / Cr column", map.drCr) { i -> map.copy(drCr = i) },
        Triple("Reference", map.reference) { i -> map.copy(reference = i) },
    )
    ModalBottomSheet(onDismissRequest = onDismiss, containerColor = Pz.colors.surface) {
        Column(Modifier.navigationBarsPadding().verticalScroll(rememberScrollState()).padding(bottom = Spacing.lg)) {
            SectionLabel("Columns", Modifier.padding(horizontal = Spacing.screen))
            Text(
                "Pocket Zero guesses these from the column names. Use either money out and money in, or a single amount column " +
                    "(negative or marked Dr means money out).",
                style = Pz.type.bodySmall, color = Pz.colors.secondary, modifier = Modifier.padding(horizontal = Spacing.screen, vertical = Spacing.sm),
            )
            SettingRow("Header row", value = "Row ${map.headerRow + 1}", onClick = { picking = "header" })
            ThinDivider()
            roles.forEach { (name, value, _) -> SettingRow(name, value = label(value), onClick = { picking = name }) }
        }
    }
    when (val p = picking) {
        null -> Unit
        "header" -> ChoiceDialog(
            "Header row",
            (0 until minOf(table.rows.size, 40)).map { r -> r to "${r + 1}: " + table.rows[r].filter { it.isNotBlank() }.joinToString(" | ").take(48).ifEmpty { "(empty)" } },
            map.headerRow, { vm.setHeaderRow(it) }, { picking = null },
        )
        else -> {
            val role = roles.first { it.first == p }
            val optional = p != "Date"
            val options = (if (optional) listOf(-1 to "None") else emptyList()) + (0 until table.columnCount).map { it to label(it) }
            ChoiceDialog(p, options, role.second ?: -1, { i -> vm.setMap(role.third(i.takeIf { it >= 0 })) }, { picking = null })
        }
    }
}

@Composable
private fun DoneStep(imported: Int, onDone: () -> Unit, onAnother: () -> Unit) {
    Column(Modifier.fillMaxSize().padding(Spacing.screen), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
        AnimatedCheck(Modifier.size(56.dp))
        Spacer(Modifier.height(Spacing.md))
        Text(if (imported == 1) "1 transaction imported" else "$imported transactions imported", style = Pz.type.display, color = Pz.colors.primary)
        Spacer(Modifier.height(Spacing.sm))
        Text("They're in Activity and count in your totals. Imported items show \"Bank statement\" as their source.", style = Pz.type.bodySmall, color = Pz.colors.secondary)
        Spacer(Modifier.height(Spacing.xl))
        PrimaryButton("Done", onDone, Modifier.fillMaxWidth())
        Spacer(Modifier.height(Spacing.sm))
        SecondaryButton("Import another file", onAnother, Modifier.fillMaxWidth())
    }
}
