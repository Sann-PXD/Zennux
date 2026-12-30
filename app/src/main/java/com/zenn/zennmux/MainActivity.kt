package com.zenn.zennmux

import android.Manifest
import android.app.NotificationManager
import android.content.Intent
import android.graphics.BitmapFactory
import android.graphics.Typeface
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.view.HapticFeedbackConstants
import android.view.KeyEvent
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import com.termux.view.TerminalView
import com.termux.view.TerminalViewClient
import java.io.File
import kotlin.concurrent.thread
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext

class MainActivity : ComponentActivity() {
    private var palette by mutableStateOf(false)
    private val prefs by lazy { Prefs(this) }
    private val pixel by lazy { Typeface.createFromAsset(assets, "pixel.ttf") }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        KeepService.channel(getSystemService(NotificationManager::class.java))
        requestPermissions(arrayOf(Manifest.permission.WRITE_EXTERNAL_STORAGE), 1)
        Terms.onEmpty = {
            stopService(Intent(this, KeepService::class.java))
            finishAndRemoveTask()
        }
        setContent {
            val family = FontFamily(pixel)
            val t = Typography()
            MaterialTheme(
                colorScheme = darkColorScheme(primary = Color.White),
                typography = Typography(
                    bodyLarge = t.bodyLarge.copy(fontFamily = family),
                    bodyMedium = t.bodyMedium.copy(fontFamily = family),
                    labelLarge = t.labelLarge.copy(fontFamily = family),
                    titleLarge = t.titleLarge.copy(fontFamily = family),
                    headlineSmall = t.headlineSmall.copy(fontFamily = family),
                    headlineMedium = t.headlineMedium.copy(fontFamily = family)
                )
            ) {
                var splash by remember { mutableStateOf(Terms.sessions.isEmpty()) }
                val bg = if (prefs.darker) Color.Black else Color(0xFF0A0A0F)
                Surface(Modifier.fillMaxSize(), color = bg) {
                    if (splash) Splash { splash = false } else Screen()
                }
            }
        }
    }

    override fun onDestroy() {
        // sesi tetap jalan; notif dicabut saat sesi terakhir selesai
        val app = applicationContext
        Terms.onEmpty = { app.stopService(Intent(app, KeepService::class.java)) }
        Terms.view = null
        super.onDestroy()
    }

    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        if (event.isCtrlPressed && event.keyCode == KeyEvent.KEYCODE_K) {
            if (event.action == KeyEvent.ACTION_DOWN) palette = true
            return true
        }
        return super.dispatchKeyEvent(event)
    }

    private val client = object : TerminalViewClient by Terms {
        override fun onScale(scale: Float): Float {
            if (scale in 0.9f..1.1f) return scale
            prefs.font = (prefs.font + if (scale > 1f) 1 else -1).coerceIn(8, 28)
            prefs.save()
            return 1f
        }
    }

    @OptIn(ExperimentalFoundationApi::class)
    @Composable
    private fun Screen() {
        var ready by remember { mutableStateOf(Bootstrap.ready(this)) }
        var status by remember { mutableStateOf("Menyiapkan...") }
        var attempt by remember { mutableIntStateOf(0) }
        var failed by remember { mutableStateOf(false) }
        var files by remember { mutableStateOf(false) }
        var settings by remember { mutableStateOf(false) }
        var closing by remember { mutableStateOf<Int?>(null) }
        var version by remember { mutableIntStateOf(0) }
        val wallFile = remember { File(filesDir, "wallpaper") }
        val wall = remember(version) {
            if (!wallFile.exists()) null else {
                val o = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                BitmapFactory.decodeFile(wallFile.path, o)
                o.inSampleSize = maxOf(1, maxOf(o.outWidth, o.outHeight) / 1600)
                o.inJustDecodeBounds = false
                BitmapFactory.decodeFile(wallFile.path, o)?.asImageBitmap()
            }
        }
        val picker = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri ->
            if (uri != null) thread {
                runCatching {
                    contentResolver.openInputStream(uri)!!.use { i -> wallFile.outputStream().use { i.copyTo(it) } }
                }
                runOnUiThread { version++ }
            }
        }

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
                Column(Modifier.glass().padding(24.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                    Text(status)
                    if (failed) Button({ attempt++ }) { Text("Coba lagi") } else LinearProgressIndicator()
                }
            }
            return
        }

        LaunchedEffect(prefs.theme) { applyScheme(schemes[prefs.theme]) }
        LaunchedEffect(Unit) {
            setupScript()
            if (Terms.sessions.isEmpty()) Terms.add(applicationContext)
        }
        LaunchedEffect(Terms.sessions.size, prefs.wake) {
            val service = Intent(applicationContext, KeepService::class.java).putExtra("wake", prefs.wake)
            if (Terms.sessions.isNotEmpty()) {
                if (Build.VERSION.SDK_INT >= 26) startForegroundService(service) else startService(service)
            }
        }

        if (palette) Palette(
            listOf<Pair<String, () -> Unit>>(
                "New Tab" to { files = false; Terms.add(applicationContext) },
                "Install Pkg" to { files = false; Terms.send("\u0015pkg install ") },
                "Search Pkg" to { files = false; Terms.send("\u0015pkg search ") },
                "Update Pkg" to { files = false; Terms.send("\u0015pkg upgrade -y\r") },
                "Ganti mirror" to { files = false; Terms.send("\u0015termux-change-repo\r") },
                "Setup Storage" to { files = false; Terms.send("\u0015termux-setup-storage\r") },
                "Files / Editor" to { files = true },
                "Ganti wallpaper" to { picker.launch("image/*") },
                "Hapus wallpaper" to { wallFile.delete(); version++ },
                "Paste" to { Terms.paste() },
                "Settings" to { settings = true }
            )
        ) { palette = false }

        if (settings) Settings(
            prefs, packageManager.getPackageInfo(packageName, 0).versionName ?: "",
            onRepair = {
                Terms.killAll()
                stopService(Intent(this, KeepService::class.java))
                settings = false
                attempt++
                ready = false
            },
            onUpdate = {
                if (prefs.repo.isNotEmpty()) runCatching {
                    startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("https://github.com/${prefs.repo}/releases/latest")))
                }
            }
        ) { settings = false }

        closing?.let { i ->
            AlertDialog(
                onDismissRequest = { closing = null },
                title = { Text("Hapus sesi ${i + 1}?") },
                confirmButton = {
                    TextButton({
                        if (Terms.sessions.size > 1) Terms.sessions.getOrNull(i)?.let { Terms.remove(it) }
                        closing = null
                    }) { Text("Hapus") }
                },
                dismissButton = { TextButton({ closing = null }) { Text("Batal") } }
            )
        }

        if (files) {
            FilesScreen(File(filesDir, "home")) { files = false }
            return
        }

        Column(Modifier.fillMaxSize()) {
            Bar {
                Terms.sessions.forEachIndexed { i, s ->
                    Text(
                        if (s == Terms.current) "● ${i + 1}" else "${i + 1}",
                        Modifier.combinedClickable(
                            onClick = { Terms.show(s) },
                            onLongClick = { if (Terms.sessions.size > 1) closing = i }
                        ).padding(14.dp)
                    )
                }
                Key("+") { Terms.add(applicationContext) }
                Key("Files") { files = true }
                Key("Wall") { picker.launch("image/*") }
                Key("⌘K") { palette = true }
                Key("⚙") { settings = true }
            }
            val termBg = Color(android.graphics.Color.parseColor(schemes[prefs.theme].bg))
            Box(Modifier.weight(1f).fillMaxWidth().background(termBg)) {
                wall?.let {
                    Image(it, null, Modifier.matchParentSize(), contentScale = ContentScale.Crop, alpha = prefs.alpha)
                }
                AndroidView(
                    factory = { c ->
                        TerminalView(c, null).apply {
                            setTerminalViewClient(client)
                            setTextSize((prefs.font * resources.displayMetrics.density).toInt())
                            setTypeface(pixel)
                            isFocusable = true
                            isFocusableInTouchMode = true
                            Terms.view = this
                            Terms.current?.let { attachSession(it) }
                        }
                    },
                    update = {
                        it.setTextSize((prefs.font * it.resources.displayMetrics.density).toInt())
                    },
                    modifier = Modifier.fillMaxSize()
                )
                if (prefs.auto) Hints()
            }
            if (prefs.keys) Bar {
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

    // Saran hijau menempel di dekat baris kursor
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
                .glass()
                .width(IntrinsicSize.Max)
        ) {
            hints.forEach { h ->
                Text(
                    h.label,
                    Modifier.fillMaxWidth().clickable {
                        Terms.send("\u0015" + h.command + if (h.run) "\r" else "")
                        hints = emptyList()
                    }.padding(horizontal = 14.dp, vertical = 7.dp),
                    color = Color(0xFF30D158), fontFamily = FontFamily(pixel), fontSize = 14.sp, maxLines = 1
                )
            }
        }
    }

    @Composable
    private fun Bar(content: @Composable RowScope.() -> Unit) = Row(
        Modifier.fillMaxWidth().padding(4.dp).glass().horizontalScroll(rememberScrollState()),
        verticalAlignment = Alignment.CenterVertically, content = content
    )

    @Composable
    private fun Key(label: String, onClick: () -> Unit) {
        val view = LocalView.current
        TextButton(
            { view.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP); onClick() },
            contentPadding = PaddingValues(horizontal = 12.dp)
        ) { Text(label) }
    }

    private fun setupScript() {
        val script = File(filesDir, "usr/bin/termux-setup-storage")
        script.writeText(
            "#!/data/data/com.termux/files/usr/bin/bash\n" +
                "mkdir -p ~/storage\nln -sfn /storage/emulated/0 ~/storage/shared\necho OK\n"
        )
        script.setExecutable(true)
    }
}