package com.zenn.zennmux

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import java.io.File

@Composable
fun FilesScreen(home: File, onClose: () -> Unit) {
    var dir by remember { mutableStateOf(home) }
    var open by remember { mutableStateOf<File?>(null) }
    var text by remember { mutableStateOf("") }
    var name by remember { mutableStateOf("") }
    var version by remember { mutableIntStateOf(0) }
    var toDelete by remember { mutableStateOf<File?>(null) }
    BackHandler {
        when {
            open != null -> open = null
            dir != home && dir.path != "/storage/emulated/0" -> dir = dir.parentFile ?: home
            else -> onClose()
        }
    }
    Column(Modifier.fillMaxSize().padding(8.dp)) {
        val file = open
        if (file != null) {
            Row {
                TextButton({ open = null }) { Text("Kembali") }
                TextButton({ runCatching { file.writeText(text); open = null } }) { Text("Simpan ${file.name}") }
            }
            TextField(text, { text = it }, Modifier.fillMaxSize(), textStyle = TextStyle(fontFamily = FontFamily.Monospace))
        } else {
            Row {
                TextButton(onClose) { Text("Terminal") }
                TextButton({ dir = home }) { Text("Home") }
                TextButton({ dir = File("/storage/emulated/0") }) { Text("Shared") }
            }
            Row {
                TextField(name, { name = it }, Modifier.weight(1f), singleLine = true, placeholder = { Text("nama baru") })
                TextButton({ if (name.isNotBlank()) { File(dir, name).createNewFile(); name = ""; version++ } }) { Text("+File") }
                TextButton({ if (name.isNotBlank()) { File(dir, name).mkdir(); name = ""; version++ } }) { Text("+Folder") }
            }
            val list = remember(dir, version) {
                dir.listFiles().orEmpty().sortedWith(compareBy({ !it.isDirectory }, { it.name.lowercase() }))
            }
            LazyColumn {
                items(list, key = { it.path }) { f ->
                    Row(Modifier.fillMaxWidth().clickable {
                        if (f.isDirectory) dir = f
                        else if (f.length() < 200_000) { text = f.readText(); open = f }
                    }) {
                        Text(if (f.isDirectory) "${f.name}/" else f.name, Modifier.weight(1f).padding(12.dp))
                        TextButton({ toDelete = f }) { Text("Hapus") }
                    }
                }
            }
        }
    }
    toDelete?.let { f ->
        AlertDialog(
            onDismissRequest = { toDelete = null },
            title = { Text("Hapus ${f.name}?") },
            confirmButton = {
                TextButton({
                    // symlink (mis. storage) hanya dilepas, isinya tidak ikut terhapus
                    if (!f.delete() && f.canonicalFile == f.absoluteFile) f.deleteRecursively()
                    toDelete = null; version++
                }) { Text("Hapus") }
            },
            dismissButton = { TextButton({ toDelete = null }) { Text("Batal") } }
        )
    }
}