package io.github.artcraftandroid.capcraft.ui.designer

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Icon
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDirection
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import io.github.artcraftandroid.capcraft.ui.LucideIcons

/** The designer's colours: deep navy with a blue accent. */
internal object DC {
    // BadBoda IPTV's "Afterglow", as the rest of the app
    val Bg = Color(0xFF0D0A19)
    val Bar = Color(0xFF120E22)
    val Panel = Color(0xFF1B1630)
    val Card = Color(0xFF241D3E)
    val CardHi = Color(0xFF2E2650)
    val Line = Color(0xFF332B52)
    val Accent = Color(0xFF8B6CFF)
    val AccentSoft = Color(0x338B6CFF)
    val Guide = Color(0xFFFFB547)
    val Text = Color(0xFFF2EEFF)
    val Text2 = Color(0xFFA9A1C8)
    val Text3 = Color(0xFF6E6690)
    val Danger = Color(0xFFFF8A9A)

    val Title = TextStyle(fontFamily = io.github.artcraftandroid.capcraft.ui.AppFont.family, color = Text, fontSize = 17.sp, fontWeight = FontWeight.SemiBold)
    val Body = TextStyle(fontFamily = io.github.artcraftandroid.capcraft.ui.AppFont.family, color = Text, fontSize = 14.sp)
    val Small = TextStyle(fontFamily = io.github.artcraftandroid.capcraft.ui.AppFont.family, color = Text2, fontSize = 12.sp)
    val Tiny = TextStyle(fontFamily = io.github.artcraftandroid.capcraft.ui.AppFont.family, color = Text2, fontSize = 10.sp)
}

/** The swatches every colour row offers. */
internal val SWATCHES: List<Int> = listOf(
    0xFFFFFFFF, 0xFF000000, 0xFF9CA3AF, 0xFF374151, 0xFFEF4444, 0xFFF97316, 0xFFF59E0B, 0xFFFACC15,
    0xFF84CC16, 0xFF22C55E, 0xFF10B981, 0xFF14B8A6, 0xFF06B6D4, 0xFF0EA5E9, 0xFF3B82F6, 0xFF6366F1,
    0xFF8B5CF6, 0xFFA855F7, 0xFFD946EF, 0xFFEC4899, 0xFFF43F5E, 0xFF7C2D12, 0xFF1E3A8A, 0xFF064E3B,
    0xFFFDE68A, 0xFFFBCFE8, 0xFFBFDBFE, 0xFFD9F99D, 0xFFE7D7C1, 0xFFC5A880,
).map { it.toInt() }

internal val GRADIENTS: List<Pair<Int, Int>> = listOf(
    0xFF0EA5E9 to 0xFF6366F1, 0xFFF97316 to 0xFFEC4899, 0xFF22C55E to 0xFF0EA5E9, 0xFF8B5CF6 to 0xFFEC4899,
    0xFFFACC15 to 0xFFF97316, 0xFF0F172A to 0xFF334155, 0xFF1E3A8A to 0xFF0B1220, 0xFFFDE68A to 0xFFFBCFE8,
    0xFF064E3B to 0xFF10B981, 0xFF7C2D12 to 0xFFF59E0B, 0xFFFFFFFF to 0xFFBFDBFE, 0xFF000000 to 0xFF7C3AED,
).map { (a, b) -> a.toInt() to b.toInt() }

/** A back arrow that points the way back in right-to-left. */
@Composable
internal fun BackArrow(onClick: () -> Unit) {
    Box(Modifier.size(44.dp).clip(CircleShape).clickable(onClick = onClick), contentAlignment = Alignment.Center) {
        Icon(LucideIcons.ChevronLeft, contentDescription = "رجوع", tint = DC.Text, modifier = Modifier.size(24.dp).graphicsLayer(scaleX = -1f))
    }
}

@Composable
internal fun TopIcon(icon: ImageVector, label: String, enabled: Boolean = true, onClick: () -> Unit) {
    Box(
        Modifier.size(44.dp).clip(CircleShape).clickable(enabled = enabled, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Icon(icon, contentDescription = label, tint = if (enabled) DC.Text else DC.Text3, modifier = Modifier.size(22.dp))
    }
}

@Composable
internal fun PrimaryButton(text: String, modifier: Modifier = Modifier, enabled: Boolean = true, onClick: () -> Unit) {
    Box(
        modifier
            .clip(RoundedCornerShape(20.dp))
            .background(if (enabled) DC.Accent else DC.Card)
            .clickable(enabled = enabled, onClick = onClick)
            .padding(horizontal = 18.dp, vertical = 9.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(text, style = DC.Body.copy(fontWeight = FontWeight.SemiBold, color = if (enabled) Color.White else DC.Text3))
    }
}

@Composable
internal fun ToolButton(icon: ImageVector, label: String, active: Boolean = false, danger: Boolean = false, onClick: () -> Unit) {
    val tint = when {
        danger -> DC.Danger
        active -> DC.Accent
        else -> DC.Text
    }
    Column(
        Modifier
            .width(66.dp)
            .clip(RoundedCornerShape(10.dp))
            .background(if (active) DC.AccentSoft else Color.Transparent)
            .clickable(onClick = onClick)
            .padding(vertical = 8.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Icon(icon, contentDescription = label, tint = tint, modifier = Modifier.size(22.dp))
        Spacer(Modifier.height(4.dp))
        Text(label, style = DC.Tiny.copy(color = tint), maxLines = 1, overflow = TextOverflow.Ellipsis, textAlign = TextAlign.Center)
    }
}

@Composable
internal fun Chip(text: String, selected: Boolean, onClick: () -> Unit) {
    Box(
        Modifier
            .clip(RoundedCornerShape(16.dp))
            .background(if (selected) DC.Accent else DC.Card)
            .clickable(onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 7.dp),
    ) {
        Text(text, style = DC.Small.copy(color = DC.Text))
    }
}

@Composable
internal fun SliderRow(
    label: String,
    value: Float,
    range: ClosedFloatingPointRange<Float>,
    shown: (Float) -> String = { (it * 100).toInt().toString() },
    onChange: (Float) -> Unit,
    onDone: () -> Unit,
) {
    Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(label, style = DC.Small, modifier = Modifier.width(78.dp), maxLines = 1)
        Slider(
            value = value.coerceIn(range.start, range.endInclusive),
            onValueChange = onChange,
            onValueChangeFinished = onDone,
            valueRange = range,
            modifier = Modifier.weight(1f),
            colors = SliderDefaults.colors(thumbColor = DC.Accent, activeTrackColor = DC.Accent, inactiveTrackColor = DC.Line),
        )
        Text(shown(value), style = DC.Small, modifier = Modifier.width(40.dp), textAlign = TextAlign.Center, maxLines = 1)
    }
}

@Composable
internal fun SwitchRow(label: String, checked: Boolean, onChange: (Boolean) -> Unit) {
    Row(
        Modifier.fillMaxWidth().clickable { onChange(!checked) }.padding(horizontal = 16.dp, vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(label, style = DC.Body, modifier = Modifier.weight(1f))
        Switch(
            checked = checked,
            onCheckedChange = onChange,
            colors = SwitchDefaults.colors(checkedTrackColor = DC.Accent, uncheckedTrackColor = DC.Card, uncheckedBorderColor = DC.Line),
        )
    }
}

/**
 * Starts the editor's eyedropper: the colour tapped on the design goes to the function given. Null
 * outside the editor.
 */
internal val LocalEyedropper = compositionLocalOf<(((Int) -> Unit) -> Unit)?> { null }

/** A row of colour swatches, led by a custom-colour button and, in the editor, the eyedropper. */
@Composable
internal fun ColorRow(selected: Int?, onPick: (Int) -> Unit) {
    var custom by remember { mutableStateOf(false) }
    val eyedropper = LocalEyedropper.current
    LazyRow(
        contentPadding = PaddingValues(horizontal = 12.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        modifier = Modifier.fillMaxWidth().padding(vertical = 6.dp),
    ) {
        item {
            Box(
                Modifier
                    .size(34.dp)
                    .clip(CircleShape)
                    .background(Brush.sweepGradient(listOf(Color.Red, Color.Yellow, Color.Green, Color.Cyan, Color.Blue, Color.Magenta, Color.Red)))
                    .clickable { custom = true },
                contentAlignment = Alignment.Center,
            ) {
                Icon(LucideIcons.Plus, contentDescription = "لون مخصص", tint = Color.White, modifier = Modifier.size(18.dp))
            }
        }
        if (eyedropper != null) {
            item {
                Box(
                    Modifier
                        .size(34.dp)
                        .clip(CircleShape)
                        .background(DC.Card)
                        .border(1.dp, DC.Line, CircleShape)
                        .clickable { eyedropper(onPick) },
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(LucideIcons.Pipette, contentDescription = "أخذ لون من التصميم", tint = DC.Text, modifier = Modifier.size(18.dp))
                }
            }
        }
        items(SWATCHES) { c ->
            val on = selected != null && (selected or 0xFF000000.toInt()) == c
            Box(
                Modifier
                    .size(34.dp)
                    .clip(CircleShape)
                    .background(Color(c))
                    .border(if (on) 3.dp else 1.dp, if (on) DC.Accent else DC.Line, CircleShape)
                    .clickable { onPick(c) },
            )
        }
    }
    if (custom) {
        ColorDialog(initial = selected ?: 0xFFFFFFFF.toInt(), onDismiss = { custom = false }) {
            custom = false
            onPick(it)
        }
    }
}

/** Hue, saturation, brightness and opacity sliders, and the colour as hex. */
@Composable
internal fun ColorDialog(initial: Int, onDismiss: () -> Unit, onDone: (Int) -> Unit) {
    val hsv = remember { FloatArray(3).also { android.graphics.Color.colorToHSV(initial, it) } }
    var hue by remember { mutableFloatStateOf(hsv[0]) }
    var sat by remember { mutableFloatStateOf(hsv[1]) }
    var value by remember { mutableFloatStateOf(hsv[2]) }
    var alpha by remember { mutableFloatStateOf(android.graphics.Color.alpha(initial) / 255f) }
    val color = android.graphics.Color.HSVToColor((alpha * 255).toInt(), floatArrayOf(hue, sat, value))
    var hex by remember(color) { mutableStateOf(String.format("%08X", color)) }
    Dialog(onDismissRequest = onDismiss) {
        Column(Modifier.clip(RoundedCornerShape(18.dp)).background(DC.Panel).padding(vertical = 16.dp)) {
            Row(Modifier.padding(horizontal = 16.dp), verticalAlignment = Alignment.CenterVertically) {
                Text("لون مخصص", style = DC.Title, modifier = Modifier.weight(1f))
                Box(Modifier.size(40.dp).clip(RoundedCornerShape(10.dp)).background(Color(color)).border(1.dp, DC.Line, RoundedCornerShape(10.dp)))
            }
            Spacer(Modifier.height(12.dp))
            SliderRow("الدرجة", hue, 0f..360f, { it.toInt().toString() }, { hue = it }, {})
            SliderRow("التشبع", sat, 0f..1f, onChange = { sat = it }, onDone = {})
            SliderRow("السطوع", value, 0f..1f, onChange = { value = it }, onDone = {})
            SliderRow("العتامة", alpha, 0f..1f, onChange = { alpha = it }, onDone = {})
            OutlinedTextField(
                value = hex,
                onValueChange = { s ->
                    hex = s.uppercase().filter { it in "0123456789ABCDEF" }.take(8)
                    val parsed = when (hex.length) {
                        6 -> hex.toLongOrNull(16)?.let { (0xFF000000 or it).toInt() }
                        8 -> hex.toLongOrNull(16)?.toInt()
                        else -> null
                    }
                    if (parsed != null) {
                        val h = FloatArray(3)
                        android.graphics.Color.colorToHSV(parsed, h)
                        hue = h[0]; sat = h[1]; value = h[2]
                        alpha = android.graphics.Color.alpha(parsed) / 255f
                    }
                },
                label = { Text("HEX (AARRGGBB)") },
                singleLine = true,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Ascii),
                textStyle = DC.Body.copy(textDirection = TextDirection.Ltr),
                colors = fieldColors(),
                modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
            )
            Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp), horizontalArrangement = Arrangement.End) {
                Text("إلغاء", style = DC.Body.copy(color = DC.Text2), modifier = Modifier.clickable(onClick = onDismiss).padding(12.dp))
                PrimaryButton("تم") { onDone(color) }
            }
        }
    }
}

@Composable
internal fun fieldColors() = OutlinedTextFieldDefaults.colors(
    focusedTextColor = DC.Text,
    unfocusedTextColor = DC.Text,
    focusedBorderColor = DC.Accent,
    unfocusedBorderColor = DC.Line,
    focusedLabelColor = DC.Accent,
    unfocusedLabelColor = DC.Text2,
    cursorColor = DC.Accent,
)

/** Typing a text layer's words: the keyboard comes up with the text selected. */
@Composable
internal fun TextEditDialog(initial: String, onCancel: () -> Unit, onDone: (String) -> Unit) {
    var v by remember { mutableStateOf(TextFieldValue(initial, TextRange(0, initial.length))) }
    val focus = remember { FocusRequester() }
    Dialog(onDismissRequest = onCancel, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Box(Modifier.fillMaxSize().background(Color(0xCC000000)).imePadding(), contentAlignment = Alignment.BottomCenter) {
            Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(topStart = 18.dp, topEnd = 18.dp)).background(DC.Panel).padding(16.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("إلغاء", style = DC.Body.copy(color = DC.Text2), modifier = Modifier.clickable(onClick = onCancel).padding(8.dp))
                    Spacer(Modifier.weight(1f))
                    Text("النص", style = DC.Title)
                    Spacer(Modifier.weight(1f))
                    PrimaryButton("تم") { onDone(v.text) }
                }
                Spacer(Modifier.height(10.dp))
                OutlinedTextField(
                    value = v,
                    onValueChange = { v = it },
                    textStyle = DC.Body.copy(fontSize = 20.sp, textDirection = TextDirection.Content),
                    colors = fieldColors(),
                    minLines = 3,
                    maxLines = 8,
                    modifier = Modifier.fillMaxWidth().focusRequester(focus),
                )
            }
        }
    }
    LaunchedEffect(Unit) { runCatching { focus.requestFocus() } }
}

/** A name to type, for a design. */
@Composable
internal fun NameDialog(title: String, initial: String, onDismiss: () -> Unit, onDone: (String) -> Unit) {
    var v by remember { mutableStateOf(TextFieldValue(initial, TextRange(0, initial.length))) }
    val focus = remember { FocusRequester() }
    Dialog(onDismissRequest = onDismiss) {
        Column(Modifier.clip(RoundedCornerShape(18.dp)).background(DC.Panel).padding(16.dp)) {
            Text(title, style = DC.Title)
            Spacer(Modifier.height(12.dp))
            OutlinedTextField(
                value = v,
                onValueChange = { v = it },
                singleLine = true,
                textStyle = DC.Body,
                colors = fieldColors(),
                modifier = Modifier.fillMaxWidth().focusRequester(focus),
            )
            Spacer(Modifier.height(12.dp))
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End, verticalAlignment = Alignment.CenterVertically) {
                Text("إلغاء", style = DC.Body.copy(color = DC.Text2), modifier = Modifier.clickable(onClick = onDismiss).padding(12.dp))
                PrimaryButton("حفظ", enabled = v.text.isNotBlank()) { onDone(v.text.trim()) }
            }
        }
    }
    LaunchedEffect(Unit) { runCatching { focus.requestFocus() } }
}

/** A short list of actions in a dialog. */
@Composable
internal fun MenuDialog(title: String, actions: List<Pair<String, () -> Unit>>, danger: Set<String> = emptySet(), onDismiss: () -> Unit) {
    Dialog(onDismissRequest = onDismiss) {
        Column(Modifier.width(280.dp).clip(RoundedCornerShape(18.dp)).background(DC.Panel).padding(vertical = 8.dp)) {
            Text(title, style = DC.Title, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(horizontal = 18.dp, vertical = 10.dp))
            actions.forEach { (label, action) ->
                Text(
                    label,
                    style = DC.Body.copy(color = if (label in danger) DC.Danger else DC.Text),
                    modifier = Modifier.fillMaxWidth().clickable(onClick = action).padding(horizontal = 18.dp, vertical = 14.dp),
                )
            }
        }
    }
}

@Composable
internal fun ConfirmDialog(text: String, confirm: String, onDismiss: () -> Unit, onConfirm: () -> Unit) {
    Dialog(onDismissRequest = onDismiss) {
        Column(Modifier.width(300.dp).clip(RoundedCornerShape(18.dp)).background(DC.Panel).padding(18.dp)) {
            Text(text, style = DC.Body)
            Spacer(Modifier.height(16.dp))
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End, verticalAlignment = Alignment.CenterVertically) {
                Text("إلغاء", style = DC.Body.copy(color = DC.Text2), modifier = Modifier.clickable(onClick = onDismiss).padding(12.dp))
                Text(confirm, style = DC.Body.copy(color = DC.Danger, fontWeight = FontWeight.SemiBold), modifier = Modifier.clickable(onClick = onConfirm).padding(12.dp))
            }
        }
    }
}
