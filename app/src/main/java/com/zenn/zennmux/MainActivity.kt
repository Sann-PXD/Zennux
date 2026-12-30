package com.zenn.zennmux

import android.Manifest
import android.content.Intent
import android.graphics.Typeface
import android.os.Build
import android.os.Bundle
import android.system.Os
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import com.termux.view.TerminalView
import java.io.File
import kotlin.concurrent.thread
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            MaterialTheme(darkColorScheme(background = Color(0xFF0A0A0F), primary = Color.White)) {
                Surface(Modifier.fillMaxSize(), color = Color(0xFF0A0A0F)) { Screen() }
            }
        }
    }

    @Composable
    private fun Screen() {
        var ready by remember { mutableStateOf(Bootstrap.ready(this)) }
        var status by remember { mutableStateOf("Menyiapkan...") }
        var attempt by remember { mutableIntStateOf(0) }
        var failed by remember { mutableStateOf(false) }
        var showFiles by remember { mutableStateOf(false) }

        if (!ready) {
            LaunchedEffect(attempt) {
                failed = false
                thread {
                    runCatching { Bootstrap.install(applicationContext) { s -> runOnUiThread { status = s } } }
                        .onSuccess { runOnUiThread { ready = true } }
                        .onFailure { runOnUiThread { status = "Gagal: ${it.message}"; failed = true } }
                }
            }
            Column(Modifier.fillMaxSize(), Arrangement.Center, Alignment.CenterHorizontally) {
                Text(status)
                if (failed) Button({ attempt++ }) { Text("Coba lagi") } else LinearProgressIndicator()
            }
            return
        }

        LaunchedEffect(Unit) { if (Terms.sessions.isEmpty()) Terms.add(applicationContext) }
        LaunchedEffect(Terms.sessions.size) {
            val service = Intent(applicationContext, KeepService::class.java)
            if (Terms.sessions.isEmpty()) stopService(service)
            else if (Build.VERSION.SDK_INT >= 26) startForegroundService(service)
            else startService(service)
        }
        if (showFiles) {
            FilesScreen(File(filesDir, "home")) { showFiles = false }
            return
        }

        Column(Modifier.fillMaxSize()) {
            Bar {
                Terms.sessions.forEachIndexed { i, s ->
                    Key(if (s == Terms.current) "● ${i + 1}" else "${i + 1}") { Terms.show(s) }
                }
                Key("+") { Terms.add(applicationContext) }
                Key("Files") { showFiles = true }
                Key("Storage") { storage() }
                Key("Paste") { Terms.paste() }
            }
            Box(Modifier.weight(1f).fillMaxWidth().background(Color.Black)) {
                AndroidView(
                    factory = { c ->
                        TerminalView(c, null).apply {
                            setTerminalViewClient(Terms)
                            setTextSize((14 * resources.displayMetrics.density).toInt())
                            setTypeface(Typeface.MONOSPACE)
                            isFocusable = true
                            isFocusableInTouchMode = true
                            keepScreenOn = true
                            Terms.view = this
                            Terms.current?.let { attachSession(it) }
                        }
                    },
                    modifier = Modifier.fillMaxSize()
                )
                Hints()
            }
            Bar {
                Key("ESC") { Terms.send("\u001b") }
                Key(if (Terms.ctrl) "CTRL●" else "CTRL") { Terms.ctrl = !Terms.ctrl }
                Key(if (Terms.alt) "ALT●" else "ALT") { Terms.alt = !Terms.alt }
                Key("TAB") { Terms.send("\t") }
                listOf("↑" to "A", "↓" to "B", "←" to "D", "→" to "C", "HOME" to "H", "END" to "F")
                    .forEach { (label, code) -> Key(label) { Terms.send("\u001b[$code") } }
                listOf("|", "~", "/", "-").forEach { k -> Key(k) { Terms.send(k) } }
            }
        }
    }

    // Saran hijau menempel di bawah/atas baris kursor
    @Composable
    private fun BoxScope.Hints() {
        var hints by remember { mutableStateOf(emptyList<Hint>()) }
        var row by remember { mutableIntStateOf(0) }
        var rows by remember { mutableIntStateOf(1) }
        var height by remember { mutableIntStateOf(0) }
        LaunchedEffect(Unit) {
            var old: String? = null
            while (true) {
                delay(150)
                val v = Terms.view ?: continue
                val e = v.mEmulator ?: continue
                row = e.cursorRow
                rows = e.mRows
                height = v.height
                val line = Suggest.line(v)
                if (line != old) {
                    old = line
                    hints = if (line == null) emptyList()
                    else withContext(Dispatchers.IO) { Suggest.find(filesDir, line) }
                }
            }
        }
        if (hints.isEmpty()) return
        val rowDp = with(LocalDensity.current) { (height / rows).toDp() }
        val below = row < rows / 2
        Column(
            Modifier.align(if (below) Alignment.TopStart else Alignment.BottomStart)
                .padding(
                    start = 8.dp,
                    top = if (below) rowDp * (row + 1) else 0.dp,
                    bottom = if (below) 0.dp else rowDp * (rows - row)
                )
                .background(Color(0xE61C1C1E), RoundedCornerShape(12.dp))
                .width(IntrinsicSize.Max)
        ) {
            hints.forEach { h ->
                Text(
                    h.label,
                    Modifier.fillMaxWidth().clickable {
                        // Ctrl+U menghapus ketikan lama sebelum diganti
                        Terms.send("\u0015" + h.command + if (h.run) "\r" else "")
                        hints = emptyList()
                    }.padding(horizontal = 14.dp, vertical = 7.dp),
                    color = Color(0xFF30D158), fontFamily = FontFamily.Monospace, fontSize = 14.sp, maxLines = 1
                )
            }
        }
    }

    @Composable
    private fun Bar(content: @Composable RowScope.() -> Unit) =
        Row(Modifier.fillMaxWidth().background(Color(0xFF1C1C1E)).horizontalScroll(rememberScrollState()), content = content)

    @Composable
    private fun Key(label: String, onClick: () -> Unit) =
        TextButton(onClick, contentPadding = PaddingValues(horizontal = 12.dp)) { Text(label) }

    private fun storage() {
        requestPermissions(arrayOf(Manifest.permission.WRITE_EXTERNAL_STORAGE), 1)
        val dir = File(filesDir, "home/storage").apply { mkdirs() }
        runCatching { Os.symlink("/storage/emulated/0", File(dir, "shared").path) }
        Toast.makeText(this, "~/storage/shared siap", Toast.LENGTH_SHORT).show()
    }
}