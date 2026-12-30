package com.zenn.zennmux

import android.Manifest
import android.graphics.Typeface
import android.os.Bundle
import android.system.Os
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import com.termux.view.TerminalView
import java.io.File
import kotlin.concurrent.thread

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

        Column(Modifier.fillMaxSize()) {
            Bar {
                Terms.sessions.forEachIndexed { i, s ->
                    Key(if (s == Terms.current) "● ${i + 1}" else "${i + 1}") { Terms.show(s) }
                }
                Key("+") { Terms.add(applicationContext) }
                Key("Storage") { storage() }
                Key("Paste") { Terms.paste() }
            }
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
                modifier = Modifier.weight(1f).fillMaxWidth().background(Color.Black)
            )
            Bar {
                listOf("nodejs", "python", "git", "curl", "vim").forEach {
                    Key("pkg install $it") { Terms.send("pkg install -y $it\r") }
                }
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