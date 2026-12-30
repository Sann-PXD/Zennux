package com.zenn.zennmux

import android.content.Context
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.unit.dp

class Prefs(c: Context) {
    private val store = c.getSharedPreferences("zenn", Context.MODE_PRIVATE)
    var darker by mutableStateOf(store.getBoolean("darker", false))
    var font by mutableIntStateOf(store.getInt("font", 14))
    var keys by mutableStateOf(store.getBoolean("keys", true))
    var auto by mutableStateOf(store.getBoolean("auto", true))
    var wake by mutableStateOf(store.getBoolean("wake", false))
    var repo by mutableStateOf(store.getString("repo", "") ?: "")
    fun save() = store.edit().putBoolean("darker", darker).putInt("font", font)
        .putBoolean("keys", keys).putBoolean("auto", auto).putBoolean("wake", wake)
        .putString("repo", repo).apply()
}

fun Modifier.glass() = background(Brush.linearGradient(listOf(Color(0xF02C2C34), Color(0xF01C1C1E))), RoundedCornerShape(18.dp))
    .border(0.5.dp, Color.White.copy(alpha = 0.15f), RoundedCornerShape(18.dp))

@Composable
fun Splash(onDone: () -> Unit) {
    val t = remember { Animatable(0f) }
    LaunchedEffect(Unit) { t.animateTo(1f, tween(1200)); onDone() }
    Column(Modifier.fillMaxSize(), Arrangement.Center, Alignment.CenterHorizontally) {
        Canvas(Modifier.size(120.dp)) {
            val w = size.width
            val chevron = Path().apply { moveTo(w * .15f, w * .25f); lineTo(w * .45f, w * .5f); lineTo(w * .15f, w * .75f) }
            val part = Path()
            val measure = PathMeasure().apply { setPath(chevron, false) }
            measure.getSegment(0f, measure.length * (t.value * 2).coerceAtMost(1f), part, true)
            drawPath(part, Color.White, style = Stroke(w * .08f, cap = StrokeCap.Round))
            if (t.value > .5f && (t.value * 10).toInt() % 2 == 0)
                drawLine(Color.White, Offset(w * .55f, w * .75f), Offset(w * .85f, w * .75f), w * .08f, StrokeCap.Round)
        }
        Text("Zennmux", color = Color.White.copy(alpha = t.value), style = MaterialTheme.typography.headlineMedium)
        Text("Termux, upgraded.", color = Color.Gray.copy(alpha = t.value))
    }
}

@Composable
fun Palette(actions: List<Pair<String, () -> Unit>>, onClose: () -> Unit) {
    var query by remember { mutableStateOf("") }
    AlertDialog(
        onDismissRequest = onClose,
        confirmButton = { TextButton(onClose) { Text("Tutup") } },
        title = { TextField(query, { query = it }, singleLine = true, placeholder = { Text("perintah...") }) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                actions.filter { it.first.contains(query, true) }.forEach { (label, action) ->
                    Text(label, Modifier.fillMaxWidth().clickable { onClose(); action() }.padding(12.dp))
                }
            }
        }
    )
}

@Composable
fun Settings(p: Prefs, version: String, onRepair: () -> Unit, onUpdate: () -> Unit, onClose: () -> Unit) {
    var confirm by remember { mutableStateOf(false) }
    @Composable
    fun toggle(label: String, value: Boolean, set: (Boolean) -> Unit) =
        Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween, Alignment.CenterVertically) {
            Text(label)
            Switch(value, { set(it); p.save() })
        }
    AlertDialog(
        onDismissRequest = onClose,
        confirmButton = { TextButton(onClose) { Text("Tutup") } },
        title = { Text("Settings") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                toggle("Tema Darker", p.darker) { p.darker = it }
                toggle("Extra keys", p.keys) { p.keys = it }
                toggle("Autocomplete", p.auto) { p.auto = it }
                toggle("Wake lock", p.wake) { p.wake = it }
                Text("Font ${p.font}")
                Slider(p.font.toFloat(), { p.font = it.toInt(); p.save() }, valueRange = 8f..28f)
                TextButton({ if (confirm) onRepair() else confirm = true }) {
                    Text(if (confirm) "Yakin? Semua paket terpasang hilang" else "Reinstall bootstrap")
                }
                Text("Zennmux v$version")
                TextField(p.repo, { p.repo = it.trim(); p.save() }, singleLine = true, placeholder = { Text("user/repo") })
                TextButton(onUpdate) { Text("Cek update") }
            }
        }
    )
}