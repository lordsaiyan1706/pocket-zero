package com.pocketzero.presentation.settings

import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import com.pocketzero.presentation.components.Chip
import com.pocketzero.presentation.theme.Pz
import com.pocketzero.presentation.theme.Radii
import com.pocketzero.presentation.theme.Spacing

@Composable
fun PzDialog(
    title: String,
    onDismiss: () -> Unit,
    confirmText: String = "OK",
    onConfirm: (() -> Unit)? = null,
    confirmEnabled: Boolean = true,
    destructive: Boolean = false,
    content: @Composable () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = Pz.colors.surface,
        shape = RoundedCornerShape(16.dp),
        title = { Text(title, style = Pz.type.title, color = Pz.colors.primary) },
        text = content,
        confirmButton = {
            if (onConfirm != null) TextButton(onConfirm, enabled = confirmEnabled) {
                Text(confirmText.uppercase(), style = Pz.type.label, color = if (destructive) Pz.colors.expense else if (confirmEnabled) Pz.colors.primary else Pz.colors.tertiary)
            }
        },
        dismissButton = { TextButton(onDismiss) { Text("CANCEL", style = Pz.type.label, color = Pz.colors.secondary) } },
    )
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun <T> ChoiceDialog(title: String, options: List<Pair<T, String>>, selected: T, onSelect: (T) -> Unit, onDismiss: () -> Unit, footer: String? = null) {
    PzDialog(title, onDismiss) {
        Column {
            FlowRow(horizontalArrangement = Arrangement.spacedBy(Spacing.sm), verticalArrangement = Arrangement.spacedBy(Spacing.sm)) {
                options.forEach { (v, label) -> Chip(label, v == selected, { onSelect(v); onDismiss() }) }
            }
            if (footer != null) Text(footer, style = Pz.type.bodySmall, color = Pz.colors.secondary, modifier = Modifier.padding(top = Spacing.md))
        }
    }
}

@Composable
fun InputField(
    value: String,
    onChange: (String) -> Unit,
    hint: String,
    keyboard: KeyboardType = KeyboardType.Text,
    password: Boolean = false,
    mono: Boolean = false,
) {
    Box(Modifier.fillMaxWidth().border(0.75.dp, Pz.colors.divider, RoundedCornerShape(Radii.md)).padding(14.dp)) {
        val style = (if (mono) Pz.type.mono else Pz.type.body)
        if (value.isEmpty()) Text(hint, style = style, color = Pz.colors.tertiary)
        BasicTextField(
            value, onChange, singleLine = true,
            textStyle = style.copy(color = Pz.colors.primary),
            cursorBrush = SolidColor(Pz.colors.accent),
            keyboardOptions = KeyboardOptions(keyboardType = keyboard),
            visualTransformation = if (password) PasswordVisualTransformation() else VisualTransformation.None,
            modifier = Modifier.fillMaxWidth(),
        )
    }
}

@Composable
fun AmountDialog(title: String, initial: String, body: String, onSave: (String) -> Unit, onClear: (() -> Unit)?, onDismiss: () -> Unit) {
    var text by remember { mutableStateOf(initial) }
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = Pz.colors.surface,
        title = { Text(title, style = Pz.type.title, color = Pz.colors.primary) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(Spacing.md)) {
                Text(body, style = Pz.type.bodySmall, color = Pz.colors.secondary)
                InputField(text, { v -> text = v.filter { it.isDigit() || it == '.' || it == '-' }.take(14) }, "0.00", KeyboardType.Decimal, mono = true)
            }
        },
        confirmButton = { TextButton({ onSave(text); onDismiss() }) { Text("SAVE", style = Pz.type.label, color = Pz.colors.primary) } },
        dismissButton = {
            if (onClear != null) TextButton({ onClear(); onDismiss() }) { Text("REMOVE", style = Pz.type.label, color = Pz.colors.secondary) }
            else TextButton(onDismiss) { Text("CANCEL", style = Pz.type.label, color = Pz.colors.secondary) }
        },
    )
}
