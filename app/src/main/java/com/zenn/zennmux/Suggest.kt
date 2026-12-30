package com.zenn.zennmux

import com.termux.view.TerminalView
import java.io.File

data class Hint(val label: String, val command: String, val run: Boolean)

object Suggest {
    private val pkg = listOf("install", "uninstall", "update", "upgrade", "search", "list-installed", "show", "files")
    private val tree = mapOf(
        "pkg" to pkg, "apt" to pkg,
        "git" to listOf("clone", "status", "add .", "commit -m", "push", "pull", "log", "init"),
        "pip" to listOf("install", "list", "uninstall"),
        "npm" to listOf("install", "init -y", "start", "run"),
        "python" to listOf("--version"), "node" to listOf("-v"),
        "curl" to listOf("--version", "-L", "-O"), "wget" to listOf("-c"),
        "ls" to listOf("-la"), "cd" to listOf(".."), "cat" to emptyList(),
        "vim" to emptyList(), "nano" to emptyList()
    )
    private val needArg = setOf("install", "uninstall", "search", "show", "files", "clone", "commit -m", "run", "-L", "-O", "-c")
    private val popular = listOf("python", "nodejs", "git", "curl", "vim", "nano", "wget", "openssh", "clang", "php")
    private val cache = HashMap<String, Pair<Long, List<String>>>()

    // Teks yang sedang diketik setelah prompt "~/folder $ "
    fun line(v: TerminalView): String? {
        val e = v.mEmulator ?: return null
        val col = e.cursorCol
        if (col == 0) return null
        val s = e.screen.getSelectedText(0, e.cursorRow, col, e.cursorRow).padEnd(col).take(col)
        return if ("$ " in s) s else null
    }

    private fun names(f: File): List<String> {
        if (!f.exists()) return emptyList()
        cache[f.path]?.let { if (it.first == f.lastModified()) return it.second }
        val list = f.useLines { l -> l.filter { it.startsWith("Package: ") }.map { it.substring(9) }.toList() }
        cache[f.path] = f.lastModified() to list
        return list
    }

    private fun fuzzy(q: String, s: String): Boolean {
        var i = 0
        for (c in s) if (i < q.length && c.equals(q[i], true)) i++
        return i == q.length
    }

    fun find(files: File, line: String): List<Hint> {
        val input = line.substringAfter("$ ").trimStart()
        if (input.isEmpty()) return emptyList()
        val words = input.split(" ")
        val last = words.last()
        val head = words.dropLast(1)
        val cmd = head.firstOrNull()
        val sub = head.getOrNull(1)
        val home = File(files, "home")

        val options: List<String> = when {
            head.isEmpty() -> File(home, ".bash_history").takeIf { it.exists() }
                ?.readLines()?.asReversed().orEmpty().filter { it.startsWith(last) } + tree.keys
            (cmd == "pkg" || cmd == "apt") && head.size >= 2 -> when (sub) {
                "install", "show" -> popular + File(files, "usr/var/lib/apt/lists").listFiles()
                    .orEmpty().filter { it.name.endsWith("Packages") }.flatMap { names(it) }
                "uninstall", "files" -> names(File(files, "usr/var/lib/dpkg/status"))
                else -> emptyList()
            }
            else -> {
                val path = line.substringBefore(" $ ").trim()
                val dir = File(home, path.removePrefix("~").trimStart('/'))
                val local = if (cmd in listOf("cd", "cat", "vim", "nano", "python", "node", "ls"))
                    dir.listFiles().orEmpty()
                        .filter { cmd != "cd" || it.isDirectory }
                        .map { if (it.isDirectory) it.name + "/" else it.name }
                else emptyList()
                (if (head.size == 1) tree[cmd].orEmpty() else emptyList()) + local
            }
        }
        return options.distinct()
            .filter { it != last && fuzzy(last, it) }
            .sortedBy { !it.startsWith(last) }
            .take(6)
            .map {
                val full = (head + it).joinToString(" ")
                val fill = it in needArg || (head.isEmpty() && it in tree)
                Hint(full, if (fill) "$full " else full, !fill)
            }
    }
}