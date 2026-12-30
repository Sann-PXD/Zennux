package com.zenn.zennmux

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.system.Os
import android.system.OsConstants
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.*
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.input.*
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import java.io.File

private fun isLink(f: File) = runCatching { OsConstants.S_ISLNK(Os.lstat(f.path).st_mode) }.getOrDefault(false)

// Tidak pernah masuk ke dalam symlink
fun remove(f: File) {
    if (!isLink(f) && f.isDirectory) f.listFiles()?.forEach { remove(it) }
    f.delete()
}

private fun copy(from: File, to: File) {
    if (isLink(from)) return
    if (from.isDirectory) {
        check(to.mkdirs() || to.isDirectory)
        from.listFiles()?.forEach { copy(it, File(to, it.name)) }
    } else from.copyTo(to)
}

// File manager bawaan Android, tempat Android/data dan obb bisa dibuka
private fun openSystemFiles(c: Context) {
    val root = Uri.parse("content://com.android.externalstorage.documents/root/primary")
    val targets = listOf(
        "com.google.android.documentsui" to "com.android.documentsui.files.FilesActivity",
        "com.android.documentsui" to "com.android.documentsui.files.FilesActivity",
        "com.android.documentsui" to "com.android.documentsui.FilesActivity"
    )
    val intents = targets.map { (pkg, cls) ->
        Intent(Intent.ACTION_VIEW, root).setComponent(ComponentName(pkg, cls))
    } + Intent("android.provider.action.BROWSE", root)
    val opened = intents.any { runCatching { c.startActivity(it.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }.isSuccess }
    if (!opened) Toast.makeText(c, "File manager sistem tidak ditemukan", Toast.LENGTH_SHORT).show()
}

private val rules = listOf(
    Regex("\\b\\d+\\b") to Color(0xFFFF9F0A),
    Regex("\\b(if|then|else|elif|fi|for|while|do|done|def|class|import|from|return|function|const|let|var|echo|true|false|null)\\b") to Color(0xFFFF6482),
    Regex("</?[A-Za-z][\\w-]*|^#{1,6} .*", RegexOption.MULTILINE) to Color(0xFF64D2FF),
    Regex("\"[^\"\\n]*\"|'[^'\\n]*'") to Color(0xFF30D158),
    Regex("(^|\\s)(#|//).*", RegexOption.MULTILINE) to Color(0xFF8E8E93)
)

private val highlight = VisualTransformation { src ->
    val out = AnnotatedString.Builder(src.text)
    if (src.length < 50_000) rules.forEach { (regex, color) ->
        regex.findAll(src.text).forEach { out.addStyle(SpanStyle(color = color), it.range.first, it.range.last + 1) }
    }
    TransformedText(out.toAnnotatedString(), OffsetMapping.Identity)
}

@Composable
private fun Editor(file: File, onClose: () -> Unit) {
    var value by remember { mutableStateOf(TextFieldValue(file.readText())) }
    var query by remember { mutableStateOf("") }
    var saved by remember { mutableStateOf("Simpan") }
    val focus = remember { FocusRequester() }
    val style = TextStyle(fontFamily = FontFamily.Monospace, fontSize = 13.sp, lineHeight = 18.sp, color = Color.White)
    Column(Modifier.fillMaxSize()) {
        Row {
            TextButton(onClose) { Text("Kembali") }
            TextButton({ saved = if (runCatching { file.writeText(value.text) }.isSuccess) "Tersimpan" else "Gagal" }) { Text(saved) }
        }
        Row {
            TextField(query, { query = it }, Modifier.weight(1f), singleLine = true, placeholder = { Text("cari") })
            TextButton({
                var i = value.text.indexOf(query, value.selection.max, true)
                if (i < 0) i = value.text.indexOf(query, 0, true)
                if (query.isNotEmpty() && i >= 0) {
                    focus.requestFocus()
                    value = value.copy(selection = TextRange(i, i + query.length))
                }
            }) { Text("Cari") }
        }
        Row(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(8.dp)) {
            val count = value.text.count { it == '\n' } + 1
            Text((1..count).joinToString("\n"), style = style.copy(color = Color.Gray))
            Spacer(Modifier.width(8.dp))
            Box(Modifier.weight(1f).horizontalScroll(rememberScrollState())) {
                BasicTextField(
                    value, { value = it; saved = "Simpan" },
                    Modifier.focusRequester(focus),
                    textStyle = style, cursorBrush = SolidColor(Color.White), visualTransformation = highlight
                )
            }
        }
    }
}

@Composable
fun FilesScreen(home: File, onClose: () -> Unit) {
    val context = LocalContext.current
    var dir by remember { mutableStateOf(home) }
    var open by remember { mutableStateOf<File?>(null) }
    var name by remember { mutableStateOf("") }
    var clip by remember { mutableStateOf<Pair<File, Boolean>?>(null) }
    var info by remember { mutableStateOf("") }
    var version by remember { mutableIntStateOf(0) }
    var toDelete by remember { mutableStateOf<File?>(null) }
    BackHandler {
        when {
            open != null -> open = null
            dir != home && dir.path != "/storage/emulated/0" -> dir = dir.parentFile ?: home
            else -> onClose()
        }
    }
    open?.let { Editor(it) { open = null }; return }

    fun act(block: () -> Unit) {
        info = runCatching(block).fold({ "" }, { "Gagal: ${it.message}" })
        version++
    }
    fun target(n: String) = File(dir, n).also { check(n.isNotBlank() && !it.exists()) { "nama kosong/sudah ada" } }

    fun run(f: File) {
        val program = mapOf("sh" to "bash", "py" to "python", "js" to "node")[f.extension] ?: return
        val path = f.path.replace(home.parentFile!!.path, "/data/data/com.termux/files")
        Terms.send("$program '${path.replace("'", "'\\''")}'\r")
        onClose()
    }

    Column(Modifier.fillMaxSize().padding(8.dp)) {
        Row(Modifier.horizontalScroll(rememberScrollState())) {
            TextButton(onClose) { Text("Terminal") }
            TextButton({ dir = home }) { Text("Home") }
            TextButton({ dir = File("/storage/emulated/0") }) { Text("Shared") }
            TextButton({ openSystemFiles(context) }) { Text("Data/OBB") }
            clip?.let { (src, cut) ->
                TextButton({
                    act {
                        val to = target(src.name)
                        check(!to.path.startsWith(src.path + "/")) { "tujuan di dalam sumber" }
                        if (!cut) copy(src, to)
                        else if (!src.renameTo(to)) {
                            check(!isLink(src)) { "symlink tidak bisa dipindah" }
                            copy(src, to)
                            remove(src)
                        }
                        clip = null
                    }
                }) { Text("Paste") }
            }
        }
        Row {
            TextField(name, { name = it }, Modifier.weight(1f), singleLine = true, placeholder = { Text("nama baru") })
            TextButton({ act { check(target(name).createNewFile()); name = "" } }) { Text("+File") }
            TextButton({ act { check(target(name).mkdir()); name = "" } }) { Text("+Folder") }
        }
        if (info.isNotEmpty()) Text(info)
        val list = remember(dir, version) {
            dir.listFiles().orEmpty().sortedWith(compareBy({ !it.isDirectory }, { it.name.lowercase() }))
        }
        LazyColumn {
            items(list, key = { it.path }) { f ->
                var menu by remember { mutableStateOf(false) }
                Row(Modifier.fillMaxWidth().clickable {
                    if (f.isDirectory) dir = f
                    else if (f.length() < 200_000) open = f
                    else info = "File terlalu besar"
                }) {
                    Text(if (f.isDirectory) "${f.name}/" else f.name, Modifier.weight(1f).padding(12.dp))
                    Box {
                        TextButton({ menu = true }) { Text("⋮") }
                        DropdownMenu(menu, { menu = false }) {
                            @Composable
                            fun item(label: String, onClick: () -> Unit) =
                                DropdownMenuItem({ Text(label) }, { menu = false; onClick() })
                            if (f.extension in listOf("sh", "py", "js")) item("Run") { run(f) }
                            item("Rename (isi nama baru dulu)") { act { check(f.renameTo(target(name))); name = "" } }
                            item("Copy") { clip = f to false }
                            item("Cut") { clip = f to true }
                            item("Hapus") { toDelete = f }
                        }
                    }
                }
            }
        }
    }
    toDelete?.let { f ->
        AlertDialog(
            onDismissRequest = { toDelete = null },
            title = { Text("Hapus ${f.name}?") },
            confirmButton = { TextButton({ act { remove(f) }; toDelete = null }) { Text("Hapus") } },
            dismissButton = { TextButton({ toDelete = null }) { Text("Batal") } }
        )
    }
}