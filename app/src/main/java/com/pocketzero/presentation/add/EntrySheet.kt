package com.pocketzero.presentation.add

import androidx.compose.animation.AnimatedContent
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.DatePicker
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TimePicker
import androidx.compose.material3.rememberDatePickerState
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.material3.rememberTimePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.pocketzero.domain.models.CategoryType
import com.pocketzero.domain.models.PaymentMethod
import com.pocketzero.domain.models.TransactionType
import com.pocketzero.presentation.components.AnimatedCheck
import com.pocketzero.presentation.components.Chip
import com.pocketzero.presentation.components.HeroFigure
import com.pocketzero.presentation.components.AppIcon
import com.pocketzero.presentation.components.PrimaryButton
import com.pocketzero.presentation.components.SectionLabel
import com.pocketzero.presentation.theme.Pz
import com.pocketzero.presentation.theme.Radii
import com.pocketzero.presentation.theme.Spacing
import com.pocketzero.utils.Formatters
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun EntrySheet(editId: String?, onDismiss: () -> Unit) {
    val vm: EntryViewModel = hiltViewModel(key = "entry-${editId ?: "new"}")
    LaunchedEffect(editId) { vm.start(editId) }
    val s by vm.state.collectAsStateWithLifecycle()
    val categories by vm.categories.collectAsStateWithLifecycle()
    val sheet = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val haptics = LocalHapticFeedback.current
    var showDate by remember { mutableStateOf(false) }
    var showTime by remember { mutableStateOf(false) }

    LaunchedEffect(s.saved) {
        if (s.saved) {
            haptics.performHapticFeedback(HapticFeedbackType.LongPress)
            kotlinx.coroutines.delay(650)
            onDismiss()
        }
    }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheet,
        containerColor = Pz.colors.surface,
        shape = RoundedCornerShape(topStart = 20.dp, topEnd = 20.dp),
        dragHandle = { Box(Modifier.padding(top = 10.dp).size(width = 32.dp, height = 3.dp).background(Pz.colors.tertiary, RoundedCornerShape(2.dp))) },
    ) {
        if (s.saved) {
            Column(Modifier.fillMaxWidth().padding(vertical = 64.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                AnimatedCheck(Modifier.size(64.dp))
                Spacer(Modifier.height(Spacing.md))
                Text(if (s.editingId == null) "RECORDED" else "UPDATED", style = Pz.type.label, color = Pz.colors.primary)
            }
            return@ModalBottomSheet
        }
        Column(Modifier.fillMaxWidth().navigationBarsPadding()) {
            Column(Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState()).padding(horizontal = Spacing.screen)) {
                Spacer(Modifier.height(Spacing.md))
                Row(horizontalArrangement = Arrangement.spacedBy(Spacing.sm)) {
                    val types = if (s.editingId == null) listOf(TransactionType.EXPENSE, TransactionType.INCOME)
                    else listOf(TransactionType.EXPENSE, TransactionType.INCOME, TransactionType.TRANSFER, TransactionType.REFUND)
                    types.forEach { t -> Chip(t.name.lowercase(), s.type == t, { vm.setType(t) }) }
                }
                Spacer(Modifier.height(Spacing.lg))
                AnimatedContent(s.amountText.isEmpty(), label = "amt") { empty ->
                    val display = if (empty) Formatters.symbol(s.currency) + "0" else Formatters.symbol(s.currency) + s.amountText
                    HeroFigure(display, maxSize = 48.sp, color = if (empty) Pz.colors.tertiary else Pz.colors.primary)
                }
                s.error?.let { Text(it, style = Pz.type.label, color = Pz.colors.expense, modifier = Modifier.padding(top = 6.dp)) }
                Spacer(Modifier.height(Spacing.lg))

                SectionLabel(if (s.type == TransactionType.INCOME) "From" else "Merchant")
                Field(s.merchant, vm::setMerchant, placeholder = if (s.type == TransactionType.INCOME) "Who paid you" else "Where you paid")
                if (s.suggestions.isNotEmpty()) {
                    Row(Modifier.horizontalScroll(rememberScrollState()).padding(top = Spacing.sm), horizontalArrangement = Arrangement.spacedBy(Spacing.sm)) {
                        s.suggestions.forEach { Chip(it, false, { vm.pickSuggestion(it) }) }
                    }
                }
                Spacer(Modifier.height(Spacing.lg))

                SectionLabel("Category")
                Spacer(Modifier.height(Spacing.sm))
                val shown = categories.filter {
                    when (s.type) {
                        TransactionType.INCOME -> it.type == CategoryType.INCOME || it.type == CategoryType.EXPENSE && it.id == "others"
                        TransactionType.TRANSFER -> it.type == CategoryType.NEUTRAL
                        else -> it.type == CategoryType.EXPENSE
                    }
                }
                Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(Spacing.sm)) {
                    shown.forEach { c -> Chip(c.name, s.categoryId == c.id, { vm.setCategory(c.id) }) }
                }
                Spacer(Modifier.height(Spacing.lg))

                Row(horizontalArrangement = Arrangement.spacedBy(Spacing.sm)) {
                    Chip(Formatters.fullDate(s.date), false, { showDate = true })
                    Chip(s.time.format(DateTimeFormatter.ofPattern("HH:mm")), false, { showTime = true })
                }
                Spacer(Modifier.height(Spacing.md))
                Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(Spacing.sm)) {
                    listOf(PaymentMethod.UPI, PaymentMethod.CASH, PaymentMethod.DEBIT_CARD, PaymentMethod.CREDIT_CARD, PaymentMethod.NET_BANKING, PaymentMethod.WALLET, PaymentMethod.BANK_TRANSFER)
                        .forEach { m -> Chip(m.label, s.method == m, { vm.setMethod(m) }) }
                }
                Spacer(Modifier.height(Spacing.lg))
                SectionLabel("Notes")
                Field(s.notes, vm::setNotes, placeholder = "Optional", capitalize = true)
                Spacer(Modifier.height(Spacing.md))
            }
            Keypad(onKey = { haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove); vm.key(it) })
            PrimaryButton(if (s.editingId == null) "Save" else "Save changes", vm::save, Modifier.fillMaxWidth().padding(Spacing.screen), enabled = s.canSave)
        }
    }

    if (showDate) {
        val dp = rememberDatePickerState(
            initialSelectedDateMillis = s.date.atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli(),
            selectableDates = object : androidx.compose.material3.SelectableDates {
                override fun isSelectableDate(utcTimeMillis: Long) = utcTimeMillis <= System.currentTimeMillis() + 86_400_000L
            },
        )
        DatePickerDialog(
            onDismissRequest = { showDate = false },
            confirmButton = {
                TextButton({
                    dp.selectedDateMillis?.let { vm.setDate(Instant.ofEpochMilli(it).atZone(ZoneOffset.UTC).toLocalDate()) }
                    showDate = false
                }) { Text("OK", color = Pz.colors.primary) }
            },
            dismissButton = { TextButton({ showDate = false }) { Text("Cancel", color = Pz.colors.secondary) } },
        ) { DatePicker(dp) }
    }
    if (showTime) {
        val tp = rememberTimePickerState(s.time.hour, s.time.minute, is24Hour = true)
        DatePickerDialog(
            onDismissRequest = { showTime = false },
            confirmButton = { TextButton({ vm.setTime(LocalTime.of(tp.hour, tp.minute)); showTime = false }) { Text("OK", color = Pz.colors.primary) } },
            dismissButton = { TextButton({ showTime = false }) { Text("Cancel", color = Pz.colors.secondary) } },
        ) {
            Box(Modifier.fillMaxWidth().padding(Spacing.md), contentAlignment = Alignment.Center) { TimePicker(tp) }
        }
    }
}

@Composable
private fun Field(value: String, onChange: (String) -> Unit, placeholder: String, capitalize: Boolean = true) {
    Box(Modifier.fillMaxWidth().padding(top = Spacing.sm).border(0.75.dp, Pz.colors.divider, RoundedCornerShape(Radii.md)).padding(14.dp)) {
        if (value.isEmpty()) Text(placeholder, style = Pz.type.body, color = Pz.colors.tertiary)
        BasicTextField(
            value = value,
            onValueChange = onChange,
            singleLine = true,
            textStyle = Pz.type.body.copy(color = Pz.colors.primary),
            cursorBrush = SolidColor(Pz.colors.accent),
            keyboardOptions = KeyboardOptions(capitalization = if (capitalize) KeyboardCapitalization.Words else KeyboardCapitalization.None, imeAction = ImeAction.Done),
            modifier = Modifier.fillMaxWidth(),
        )
    }
}

@Composable
private fun Keypad(onKey: (String) -> Unit) {
    val rows = listOf(listOf("1", "2", "3"), listOf("4", "5", "6"), listOf("7", "8", "9"), listOf(".", "0", "⌫"))
    Column(Modifier.fillMaxWidth().padding(horizontal = Spacing.md)) {
        rows.forEach { row ->
            Row(Modifier.fillMaxWidth()) {
                row.forEach { k ->
                    Box(
                        Modifier
                            .weight(1f)
                            .height(52.dp)
                            .clickable(role = Role.Button) { onKey(k) }
                            .semantics { contentDescription = if (k == "⌫") "Delete" else k },
                        contentAlignment = Alignment.Center,
                    ) {
                        if (k == "⌫") AppIcon("back", size = 14.dp, color = Pz.colors.secondary)
                        else Text(k, style = Pz.type.monoLarge.copy(fontFamily = Pz.type.body.fontFamily, fontSize = Pz.type.monoLarge.fontSize * 0.9f), color = Pz.colors.primary, textAlign = TextAlign.Center)
                    }
                }
            }
        }
    }
}

