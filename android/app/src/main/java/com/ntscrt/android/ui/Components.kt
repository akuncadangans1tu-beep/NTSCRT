package com.ntscrt.android.ui

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.Checkbox
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.ntscrt.android.pipeline.fmt
import com.ntscrt.android.pipeline.percent
import kotlin.math.abs
import kotlin.math.roundToInt

val PanelBg = Color(0xFF252525)
val PanelBorder = Color(0xFF3C3C3C)
val TextMain = Color(0xFFE5E1DC)
val TextDim = Color(0xFFB9B1A8)
val TextMuted = Color(0xFF96918A)
val Accent = Color(0xFFD7A15A)
val AccentSoft = Color(0xFFB9A071)

@Composable
fun Subheading(text: String) {
    Text(text, Modifier.padding(top = 10.dp, bottom = 2.dp), color = AccentSoft, fontWeight = FontWeight.SemiBold, fontSize = 12.sp)
}

@Composable
fun ToggleRow(label: String, checked: Boolean, help: String? = null, onChange: (Boolean) -> Unit) {
    Column(Modifier.fillMaxWidth()) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Checkbox(checked, onChange, Modifier.size(30.dp))
            Text(label, color = Color(0xFFD1CBC3), fontSize = 13.sp)
        }
        if (help != null) Text(help, color = TextMuted, fontSize = 10.sp, lineHeight = 13.sp, modifier = Modifier.padding(start = 30.dp, bottom = 2.dp))
    }
}

@Composable
fun SliderRow(
    label: String,
    value: Float,
    range: ClosedFloatingPointRange<Float>,
    onChange: (Float) -> Unit,
    suffix: String = "",
    percent: Boolean = false,
    step: Float? = null,
    help: String? = null,
) {
    Column(Modifier.fillMaxWidth().padding(top = 4.dp)) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text(label, color = Color(0xFFD1CBC3), fontSize = 12.sp, modifier = Modifier.weight(1f))
            val display = when {
                percent -> value.percent()
                step != null && step >= 1f -> "${value.roundToInt()}$suffix"
                else -> "${value.fmt()}$suffix"
            }
            Text(display, color = Color(0xFFA9A39B), fontSize = 11.sp)
        }
        val coerced = value.coerceIn(range.start, range.endInclusive)
        Slider(
            value = coerced,
            onValueChange = { v -> onChange(if (step != null && step > 0f) (kotlin.math.round(v / step) * step) else v) },
            valueRange = range,
            modifier = Modifier.fillMaxWidth().height(28.dp)
        )
        if (help != null) Text(help, color = TextMuted, fontSize = 10.sp, lineHeight = 13.sp)
    }
}

@Composable
fun IntSliderRow(label: String, value: Int, range: IntRange, onChange: (Int) -> Unit, suffix: String = "", help: String? = null) {
    SliderRow(
        label = label,
        value = value.toFloat(),
        range = range.first.toFloat()..range.last.toFloat(),
        onChange = { onChange(it.roundToInt()) },
        suffix = suffix,
        step = 1f,
        help = help,
    )
}

@Composable
fun <T> ChipRow(items: List<T>, selected: T, label: (T) -> String, onSelected: (T) -> Unit) {
    Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
        items.forEach { item ->
            FilterChip(selected = item == selected, onClick = { onSelected(item) }, label = { Text(label(item), fontSize = 11.sp) })
        }
    }
}

@Composable
fun ChoiceRow(label: String, options: List<String>, selected: Int, help: String? = null, onSelected: (Int) -> Unit) {
    Column(Modifier.fillMaxWidth().padding(vertical = 2.dp)) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text(label, color = Color(0xFFD1CBC3), fontSize = 12.sp, modifier = Modifier.weight(1f))
            var open by remember { mutableStateOf(false) }
            Box {
                TextButton(onClick = { open = true }) { Text(options.getOrElse(selected) { options.firstOrNull() ?: "" }, fontSize = 11.sp) }
                DropdownMenu(open, { open = false }) {
                    options.forEachIndexed { i, option -> DropdownMenuItem({ Text(option) }, { open = false; onSelected(i) }) }
                }
            }
        }
        if (help != null) Text(help, color = TextMuted, fontSize = 10.sp, lineHeight = 13.sp)
    }
}

@Composable
fun Note(text: String, color: Color = TextMuted) {
    Text(text, color = color, fontSize = 11.sp, lineHeight = 14.sp, modifier = Modifier.padding(vertical = 2.dp))
}
