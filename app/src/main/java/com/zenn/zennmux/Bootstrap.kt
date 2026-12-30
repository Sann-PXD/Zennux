package com.zenn.zennmux

import android.content.Context
import android.system.Os
import java.io.File
import java.net.URL
import java.util.zip.ZipInputStream

object Bootstrap {
    private const val URL_ZIP =
        "https://github.com/termux/termux-packages/releases/latest/download/bootstrap-aarch64.zip"

    fun ready(c: Context) = File(c.filesDir, "usr/bin/bash").exists()

    fun install(c: Context, progress: (String) -> Unit) {
        val zip = File(c.cacheDir, "bootstrap.zip")
        val conn = URL(URL_ZIP).openConnection().apply { connectTimeout = 20000; readTimeout = 30000 }
        val total = conn.contentLengthLong
        conn.getInputStream().use { input ->
            zip.outputStream().use { out ->
                val buf = ByteArray(65536)
                var done = 0L
                var last = -1L
                while (true) {
                    val n = input.read(buf)
                    if (n < 0) break
                    out.write(buf, 0, n)
                    done += n
                    val pct = if (total > 0) done * 100 / total else 0
                    if (pct != last) { last = pct; progress("Mengunduh $pct%") }
                }
            }
        }
        progress("Mengekstrak...")
        val tmp = File(c.filesDir, "usr.tmp").apply { deleteRecursively(); mkdirs() }
        var links = ""
        ZipInputStream(zip.inputStream().buffered()).use { z ->
            while (true) {
                val e = z.nextEntry ?: break
                if (e.name == "SYMLINKS.txt") { links = z.readBytes().decodeToString(); continue }
                val f = File(tmp, e.name)
                if (e.isDirectory) f.mkdirs() else {
                    f.parentFile?.mkdirs()
                    f.outputStream().use { z.copyTo(it) }
                    Os.chmod(f.path, 448) // 0700
                }
            }
        }
        links.lineSequence().filter { "←" in it }.forEach {
            val (target, path) = it.split("←")
            val link = File(tmp, path)
            link.parentFile?.mkdirs()
            Os.symlink(target, link.path)
        }
        File(c.filesDir, "usr").deleteRecursively()
        check(tmp.renameTo(File(c.filesDir, "usr"))) { "Gagal memindahkan usr" }
        File(c.filesDir, "home").mkdirs()
        zip.delete()
    }
}