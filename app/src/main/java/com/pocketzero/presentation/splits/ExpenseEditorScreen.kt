package com.pocketzero.presentation.splits

import android.graphics.BitmapFactory
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Image
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.DatePicker
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.RadioButton
import androidx.compose.material3.RadioButtonDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberDatePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.pocketzero.domain.models.CategoryType
import com.pocketzero.domain.splits.SplitCalculator
import com.pocketzero.domain.splits.SplitMethod
import com.pocketzero.presentation.components.AppIcon
import com.pocketzero.presentation.components.Avatar
import com.pocketzero.presentation.components.Chip
import com.pocketzero.presentation.components.IconTile
import com.pocketzero.presentation.components.PrimaryButton
import com.pocketzero.presentation.components.ScreenHeader
import com.pocketzero.presentation.components.SectionLabel
import com.pocketzero.presentation.components.SettingRow
import com.pocketzero.presentation.components.Spinner
import com.pocketzero.presentation.components.ThinDivider
import com.pocketzero.presentation.components.title
import com.pocketzero.presentation.theme.Pz
import com.pocketzero.presentation.theme.Radii
import com.pocketzero.presentation.theme.Spacing
import com.pocketzero.utils.Formatters
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.time.Instant
import java.time.ZoneOffset
import kotlin.math.abs

private enum class Step { MAIN, PAYER, SPLIT }

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun ExpenseEditorScreen(
    splitsVm: SplitsViewModel,
    editId: String?, groupId: String?, friendId: String?, txId: String?,
    onDone: (groupId: String?) -> Unit, onBack: () -> Unit,
) {
    val vm: ExpenseEditorViewModel = hiltViewModel()
    LaunchedEffect(Unit) { vm.start(editId, groupId, friendId, txId) }
    val s by vm.state.collectAsStateWithLifecycle()
    val cats by splitsVm.categories.collectAsStateWithLifecycle()
    val mainCurrency by splitsVm.currency.collectAsStateWithLifecycle()
    val snap by splitsVm.snapshot.collectAsStateWithLifecycle()
    var step by rememberSaveable { mutableStateOf(Step.MAIN) }
    var pickGroup by remember { mutableStateOf(false) }
    var pickCategory by remember { mutableStateOf(false) }
    var pickDate by remember { mutableStateOf(false) }
    var addPeople by remember { mutableStateOf(false) }
    // True when the people sheet was opened from "Paid by": picking someone makes them the payer.
    var addingPayer by remember { mutableStateOf(false) }
    var pickCurrency by remember { mutableStateOf(false) }
    val photo = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri -> uri?.let(vm::attachReceipt) }

    LaunchedEffect(s.saved) { if (s.saved) onDone(s.groupId) }
    BackHandler(step != Step.MAIN) { step = Step.MAIN }

    val sn = snap
    if (!s.loaded || sn == null) { Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { Spinner() }; return }
    fun name(id: String) = sn.name(id)

    AnimatedContent(step, transitionSpec = { (slideInHorizontally { it / 6 } + fadeIn()) togetherWith fadeOut() }, label = "step") { current ->
        when (current) {
            Step.MAIN -> Column(Modifier.fillMaxSize()) {
                ScreenHeader(if (s.editingId == null) "Add expense" else "Edit expense", onBack = onBack)
                Column(Modifier.weight(1f).verticalScroll(rememberScrollState())) {
                Column(Modifier.padding(horizontal = Spacing.screen)) {
                    s.source?.let { tx ->
                        Row(Modifier.fillMaxWidth().border(0.75.dp, Pz.colors.divider, RoundedCornerShape(Radii.md)).padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
                            AppIcon("link", size = 18.dp, color = Pz.colors.secondary)
                            Spacer(Modifier.width(10.dp))
                            Text("Split from ${tx.title()} · ${Formatters.day(tx.occurredAt)} · ${Formatters.money(tx.amountMinor, tx.currency)}", style = Pz.type.bodySmall, color = Pz.colors.secondary, modifier = Modifier.weight(1f))
                            if (s.editingId == null && txId == null) Text("Unlink", style = Pz.type.bodySmall, color = Pz.colors.primary, modifier = Modifier.clickable { vm.linkTo(null) })
                        }
                        Spacer(Modifier.height(Spacing.md))
                    }
                    Text("Amount", style = Pz.type.bodySmall, color = Pz.colors.secondary)
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(Formatters.symbol(s.currency).trim(), style = Pz.type.hero.copy(fontSize = 40.sp), color = Pz.colors.primary)
                        BasicTextField(
                            s.amountText, vm::setAmount, singleLine = true,
                            textStyle = Pz.type.hero.copy(fontSize = 40.sp, color = Pz.colors.primary),
                            cursorBrush = SolidColor(Pz.colors.accent),
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                            modifier = Modifier.fillMaxWidth(),
                            decorationBox = { inner -> Box { if (s.amountText.isEmpty()) Text("0", style = Pz.type.hero.copy(fontSize = 40.sp), color = Pz.colors.tertiary); inner() } },
                        )
                    }
                    Spacer(Modifier.height(Spacing.md))
                    Text("Description", style = Pz.type.bodySmall, color = Pz.colors.secondary)
                    Field(s.title, vm::setTitle, "e.g. Lunch at Artjuna")
                    Spacer(Modifier.height(Spacing.md))
                }
                    ThinDivider()
                    SettingRow("Group", value = s.groupId?.let { sn.groupsById[it]?.name } ?: "None · friends", onClick = { pickGroup = true })
                    SettingRow(
                        "Currency",
                        subtitle = when {
                            s.source != null -> "Same as the payment it was split from"
                            s.groupId != null -> "Set by the group"
                            else -> null
                        },
                        value = "${Formatters.symbol(s.currency).trim()} ${s.currency}",
                        onClick = if (s.currencyLocked) null else ({ pickCurrency = true }),
                    )
                    if (s.groupId == null) SettingRow("With", value = s.people.filter { it != sn.me?.id }.joinToString(", ") { name(it) }.ifEmpty { "Add people" }, onClick = { addPeople = true })
                    SettingRow("Paid by", value = if (s.singlePayer != null) name(s.singlePayer!!) else "${s.payers.size} people", onClick = { step = Step.PAYER })
                    SettingRow("Split", value = s.splitSummary, onClick = { step = Step.SPLIT })
                    SettingRow("Date", value = Formatters.fullDate(s.date), onClick = { pickDate = true })
                    SettingRow("Category", value = cats[s.categoryId]?.name ?: "Others", onClick = { pickCategory = true })
                    ThinDivider()
                    Column(Modifier.padding(horizontal = Spacing.screen, vertical = Spacing.md)) {
                        Field(s.notes, vm::setNotes, "Notes (optional)")
                        Spacer(Modifier.height(Spacing.sm))
                        if (s.receiptPath != null) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                ReceiptThumb(s.receiptPath!!, Modifier.size(56.dp))
                                Spacer(Modifier.width(12.dp))
                                Text("Receipt attached", style = Pz.type.bodySmall, color = Pz.colors.secondary, modifier = Modifier.weight(1f))
                                Text("Remove", style = Pz.type.bodySmall, color = Pz.colors.primary, modifier = Modifier.clickable { vm.removeReceipt() })
                            }
                        } else {
                            Row(Modifier.clickable { photo.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) }.padding(vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                                AppIcon("camera", size = 18.dp, color = Pz.colors.secondary)
                                Spacer(Modifier.width(10.dp))
                                Text("Attach receipt (optional)", style = Pz.type.bodySmall, color = Pz.colors.secondary)
                            }
                        }
                        if (s.linkCandidates.isNotEmpty()) {
                            Spacer(Modifier.height(Spacing.md))
                            Text("Is this one of your recorded payments? Linking it stops it counting twice.", style = Pz.type.bodySmall, color = Pz.colors.secondary)
                            Spacer(Modifier.height(6.dp))
                            FlowRow(horizontalArrangement = Arrangement.spacedBy(Spacing.sm), verticalArrangement = Arrangement.spacedBy(Spacing.sm)) {
                                s.linkCandidates.take(3).forEach { tx -> Chip("${tx.title()} · ${Formatters.day(tx.occurredAt)}", false, { vm.linkTo(tx) }) }
                            }
                        }
                        s.error?.let { Text(it, style = Pz.type.bodySmall, color = Pz.colors.expense, modifier = Modifier.padding(top = Spacing.sm)) }
                    }
                }
                PrimaryButton(if (s.editingId == null) "Add expense" else "Save changes", vm::save, Modifier.fillMaxWidth().padding(Spacing.screen).navigationBarsPadding(), enabled = s.canSave)
            }
            Step.PAYER -> PayerStep(s, ::name, vm, addPerson = { addingPayer = true; addPeople = true }, done = { step = Step.MAIN })
            Step.SPLIT -> SplitStep(s, ::name, vm, sn.peopleById.mapValues { it.value.initials }, done = { step = Step.MAIN })
        }
    }

    if (pickGroup) {
        ModalBottomSheet(onDismissRequest = { pickGroup = false }, containerColor = Pz.colors.surface) {
            Column(Modifier.navigationBarsPadding().verticalScroll(rememberScrollState())) {
                SectionLabel("Group", Modifier.padding(horizontal = Spacing.screen))
                SettingRow("None · split with friends", icon = "person_add", onClick = { vm.setGroup(null); pickGroup = false })
                sn.groups.filter { !it.archived }.forEach { g ->
                    val allowed = s.source == null || g.currency == s.source!!.currency
                    Row(Modifier.fillMaxWidth().clickable(enabled = allowed) { vm.setGroup(g.id); pickGroup = false }.padding(horizontal = Spacing.screen, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                        IconTile(g.icon, size = 32.dp)
                        Spacer(Modifier.width(12.dp))
                        Column(Modifier.weight(1f)) {
                            Text(g.name, style = Pz.type.body, color = if (allowed) Pz.colors.primary else Pz.colors.tertiary)
                            Text(g.currency + if (!allowed) " · payment is in ${s.source?.currency}" else "", style = Pz.type.bodySmall, color = Pz.colors.tertiary)
                        }
                        if (g.id == s.groupId) AppIcon("check", size = 18.dp, color = Pz.colors.primary)
                    }
                }
                Spacer(Modifier.height(Spacing.md))
            }
        }
    }
    if (addPeople) {
        var newPerson by remember { mutableStateOf(false) }
        val close = { addPeople = false; addingPayer = false }
        fun picked(id: String) {
            if (addingPayer) { vm.addPayer(id); close() } else vm.addFriend(id)
        }
        ModalBottomSheet(onDismissRequest = close, containerColor = Pz.colors.surface) {
            Column(Modifier.navigationBarsPadding().verticalScroll(rememberScrollState())) {
                SectionLabel(if (addingPayer) "Who paid?" else "Split with", Modifier.padding(horizontal = Spacing.screen))
                SettingRow("New person", icon = "person_add", onClick = { newPerson = true })
                sn.friends().forEach { f ->
                    Row(Modifier.fillMaxWidth().clickable { picked(f.id) }.padding(horizontal = Spacing.screen, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                        Avatar(f.initials, size = 32.dp)
                        Spacer(Modifier.width(12.dp))
                        Text(f.name, style = Pz.type.body, color = Pz.colors.primary, modifier = Modifier.weight(1f))
                        if (f.id in s.people) AppIcon("check", size = 18.dp, color = Pz.colors.primary)
                    }
                }
                PrimaryButton("Done", close, Modifier.fillMaxWidth().padding(Spacing.screen))
            }
        }
        if (newPerson) PersonDialog("New person", { newPerson = false }) { n, ph, em -> splitsVm.addPerson(n, ph, em) { p -> newPerson = false; picked(p.id) } }
    }
    if (pickCurrency) {
        ModalBottomSheet(onDismissRequest = { pickCurrency = false }, containerColor = Pz.colors.surface) {
            Column(Modifier.padding(horizontal = Spacing.screen).padding(bottom = Spacing.lg).navigationBarsPadding()) {
                SectionLabel("Currency")
                Spacer(Modifier.height(Spacing.sm))
                CurrencyChoice(s.currency, (listOf(mainCurrency) + SplitsUi.currencies(sn)).distinct(), { vm.setCurrency(it); pickCurrency = false })
            }
        }
    }
    if (pickCategory) {
        ModalBottomSheet(onDismissRequest = { pickCategory = false }, containerColor = Pz.colors.surface) {
            FlowRow(Modifier.padding(horizontal = Spacing.screen).padding(bottom = Spacing.lg).navigationBarsPadding(), horizontalArrangement = Arrangement.spacedBy(Spacing.sm), verticalArrangement = Arrangement.spacedBy(Spacing.sm)) {
                cats.values.filter { it.type == CategoryType.EXPENSE }.sortedBy { it.sortOrder }.forEach { c -> Chip(c.name, c.id == s.categoryId, { vm.setCategory(c.id); pickCategory = false }) }
            }
        }
    }
    if (pickDate) {
        val dp = rememberDatePickerState(initialSelectedDateMillis = s.date.atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli())
        DatePickerDialog(
            onDismissRequest = { pickDate = false },
            confirmButton = { TextButton({ dp.selectedDateMillis?.let { vm.setDate(Instant.ofEpochMilli(it).atZone(ZoneOffset.UTC).toLocalDate()) }; pickDate = false }) { Text("OK", color = Pz.colors.primary) } },
            dismissButton = { TextButton({ pickDate = false }) { Text("Cancel", color = Pz.colors.secondary) } },
        ) { DatePicker(dp) }
    }
}

@Composable
private fun Field(value: String, onChange: (String) -> Unit, hint: String) {
    Box(Modifier.fillMaxWidth().padding(top = 6.dp).border(0.75.dp, Pz.colors.divider, RoundedCornerShape(Radii.md)).padding(14.dp)) {
        if (value.isEmpty()) Text(hint, style = Pz.type.body, color = Pz.colors.tertiary)
        BasicTextField(value, onChange, singleLine = true, textStyle = Pz.type.body.copy(color = Pz.colors.primary), cursorBrush = SolidColor(Pz.colors.accent),
            keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences), modifier = Modifier.fillMaxWidth())
    }
}

@Composable
private fun SmallNumberField(value: String, onChange: (String) -> Unit, suffix: String?, prefix: String?) {
    Row(Modifier.widthIn(min = 96.dp, max = 140.dp).border(0.75.dp, Pz.colors.divider, RoundedCornerShape(Radii.md)).padding(horizontal = 10.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        prefix?.let { Text(it, style = Pz.type.mono, color = Pz.colors.secondary) }
        BasicTextField(value, onChange, singleLine = true, textStyle = Pz.type.mono.copy(color = Pz.colors.primary, textAlign = TextAlign.End), cursorBrush = SolidColor(Pz.colors.accent),
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal), modifier = Modifier.weight(1f))
        suffix?.let { Text(it, style = Pz.type.mono, color = Pz.colors.secondary) }
    }
}

@Composable
private fun PayerStep(s: EditorState, name: (String) -> String, vm: ExpenseEditorViewModel, addPerson: () -> Unit, done: () -> Unit) {
    Column(Modifier.fillMaxSize()) {
        ScreenHeader("Paid by", onBack = done)
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState())) {
            s.people.forEach { id ->
                Row(Modifier.fillMaxWidth().clickable { vm.setSinglePayer(id) }.padding(horizontal = Spacing.screen, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text(name(id), style = Pz.type.body, color = Pz.colors.primary, modifier = Modifier.weight(1f))
                    if (s.singlePayer == null) SmallNumberField(s.payerAmounts[id].orEmpty(), { vm.setPayerAmount(id, it) }, null, Formatters.symbol(s.currency))
                    else RadioButton(s.singlePayer == id, { vm.setSinglePayer(id) }, colors = RadioButtonDefaults.colors(selectedColor = Pz.colors.primary, unselectedColor = Pz.colors.tertiary))
                }
            }
            // Outside a group the payer may be someone not added yet (a friend paid and you're logging it).
            if (s.groupId == null) SettingRow("Someone else paid", subtitle = "Add a friend who paid", icon = "person_add", onClick = addPerson)
            ThinDivider(Modifier.padding(vertical = Spacing.sm))
            if (s.singlePayer != null) SettingRow("Several people paid", icon = "people", onClick = vm::useMultiplePayers)
            else {
                SettingRow("One person paid", icon = "person", onClick = vm::useSinglePayer)
                val diff = s.amountMinor - s.payers.sumOf { it.amountMinor }
                Text(
                    if (s.amountMinor <= 0) "Enter the expense amount first" else if (diff == 0L) "Adds up to ${Formatters.money(s.amountMinor, s.currency)}" else if (diff > 0) "${Formatters.money(diff, s.currency)} left to assign" else "${Formatters.money(-diff, s.currency)} too much",
                    style = Pz.type.bodySmall, color = if (s.amountMinor <= 0) Pz.colors.secondary else if (diff == 0L) Pz.colors.income else Pz.colors.expense, modifier = Modifier.padding(horizontal = Spacing.screen),
                )
            }
        }
        PrimaryButton("Done", done, Modifier.fillMaxWidth().padding(Spacing.screen).navigationBarsPadding(), enabled = s.payersValid)
    }
}

@Composable
private fun SplitStep(s: EditorState, name: (String) -> String, vm: ExpenseEditorViewModel, initials: Map<String, String>, done: () -> Unit) {
    val result = s.split
    val amounts = result.allocations?.associate { it.personId to it.amountMinor } ?: emptyMap()
    Column(Modifier.fillMaxSize()) {
        ScreenHeader("Split", onBack = done)
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState())) {
            Column(Modifier.padding(horizontal = Spacing.screen).fillMaxWidth().border(0.75.dp, Pz.colors.divider, RoundedCornerShape(Radii.md))) {
                SplitMethod.entries.forEachIndexed { i, m ->
                    if (i > 0) ThinDivider()
                    Row(Modifier.fillMaxWidth().clickable { vm.setMethod(m) }.padding(horizontal = Spacing.md, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text(m.label, style = Pz.type.body, color = Pz.colors.primary)
                            Text(m.description, style = Pz.type.bodySmall, color = Pz.colors.secondary)
                        }
                        RadioButton(s.method == m, { vm.setMethod(m) }, colors = RadioButtonDefaults.colors(selectedColor = Pz.colors.primary, unselectedColor = Pz.colors.tertiary))
                    }
                }
            }
            Spacer(Modifier.height(Spacing.lg))
            Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
                Text(Formatters.money(s.amountMinor, s.currency), style = Pz.type.display, color = Pz.colors.primary)
                Text(s.title.ifBlank { "This expense" }, style = Pz.type.bodySmall, color = Pz.colors.secondary)
            }
            Spacer(Modifier.height(Spacing.md))
            SectionLabel("Split between", Modifier.padding(horizontal = Spacing.screen))
            s.people.forEach { id ->
                val included = id in s.participants
                Row(Modifier.fillMaxWidth().clickable { vm.toggleParticipant(id) }.padding(horizontal = Spacing.screen, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                    Avatar(initials[id] ?: "?", size = 32.dp)
                    Spacer(Modifier.width(12.dp))
                    Column(Modifier.weight(1f)) {
                        Text(name(id), style = Pz.type.body, color = if (included) Pz.colors.primary else Pz.colors.tertiary)
                        if (included && s.method != SplitMethod.EXACT) amounts[id]?.let { Text(Formatters.money(it, s.currency), style = Pz.type.bodySmall, color = Pz.colors.secondary) }
                    }
                    if (included) when (s.method) {
                        SplitMethod.EQUAL -> Unit
                        SplitMethod.EXACT -> SmallNumberField(s.inputs[id].orEmpty(), { vm.setInput(id, it) }, null, Formatters.symbol(s.currency))
                        SplitMethod.PERCENT -> SmallNumberField(s.inputs[id].orEmpty(), { vm.setInput(id, it) }, "%", null)
                        SplitMethod.SHARES -> SmallNumberField(s.inputs[id].orEmpty(), { vm.setInput(id, it) }, " sh", null)
                    }
                    Spacer(Modifier.width(Spacing.sm))
                    AppIcon(if (included) "check" else "plus", size = 20.dp, color = if (included) Pz.colors.primary else Pz.colors.tertiary)
                }
            }
            Spacer(Modifier.height(Spacing.md))
            Text(splitStatus(s, result), style = Pz.type.bodySmall, color = if (result.isValid) Pz.colors.secondary else Pz.colors.expense, modifier = Modifier.padding(horizontal = Spacing.screen).fillMaxWidth(), textAlign = TextAlign.Center)
        }
        PrimaryButton("Done", done, Modifier.fillMaxWidth().padding(Spacing.screen).navigationBarsPadding(), enabled = result.isValid)
    }
}

private fun splitStatus(s: EditorState, r: SplitCalculator.Result): String = when (val e = r.error) {
    null -> when (s.method) {
        SplitMethod.EQUAL -> "${s.participants.size} people · ${Formatters.money(SplitCalculator.equalPreview(s.amountMinor, s.participants.size), s.currency)} each"
        else -> "Adds up to ${Formatters.money(s.amountMinor, s.currency)}"
    }
    is SplitCalculator.SplitError.ExactMismatch -> if (e.differenceMinor > 0) "${Formatters.money(e.differenceMinor, s.currency)} left to assign" else "${Formatters.money(abs(e.differenceMinor), s.currency)} too much"
    is SplitCalculator.SplitError.PercentMismatch -> "Percentages add up to ${e.basisPoints / 100.0}%, need 100%"
    else -> e.message
}

@Composable
fun ReceiptThumb(path: String, modifier: Modifier) {
    val bmp by produceState<ImageBitmap?>(null, path) {
        value = withContext(Dispatchers.IO) {
            runCatching {
                val opts = BitmapFactory.Options().apply { inSampleSize = 4 }
                BitmapFactory.decodeFile(path, opts)?.asImageBitmap()
            }.getOrNull()
        }
    }
    Box(modifier.clip(RoundedCornerShape(Radii.md)).border(0.75.dp, Pz.colors.divider, RoundedCornerShape(Radii.md)), contentAlignment = Alignment.Center) {
        bmp?.let { Image(it, contentDescription = "Receipt", contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize()) } ?: AppIcon("camera", size = 18.dp, color = Pz.colors.tertiary)
    }
}
