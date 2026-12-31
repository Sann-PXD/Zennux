package com.zenn.zennmux

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.os.SystemClock
import android.system.Os
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.inputmethod.InputMethodManager
import androidx.compose.runtime.*
import com.termux.terminal.TerminalSession
import com.termux.terminal.TerminalSessionClient
import com.termux.view.TerminalView
import com.termux.view.TerminalViewClient
import java.io.File

object Terms : TerminalSessionClient, TerminalViewClient {
    val sessions = mutableStateListOf<TerminalSession>()
    var current by mutableStateOf<TerminalSession?>(null)
    var ctrl by mutableStateOf(false)
    var alt by mutableStateOf(false)
    var view: TerminalView? = null
    var onEmpty: (() -> Unit)? = null
    private val started = HashMap<TerminalSession, Long>()

    fun add(c: Context) {
        val files = c.filesDir.absolutePath
        val native = c.applicationInfo.nativeLibraryDir
        val lib = File(files, "lib").apply { mkdirs() }
        val talloc = File(lib, "libtalloc.so.2")
        talloc.delete()
        Os.symlink("$native/libtalloc.so", talloc.path)
        // cache apt ada di luar folder files, jadi harus disambungkan juga
        File(c.cacheDir, "apt/archives/partial").mkdirs()

        val root = "/data/data/com.termux/files"
        val usr = "$root/usr"
        val args = mutableListOf(
            "proot", "--kill-on-exit", "-b", "$files:$root",
            "-b", "${c.cacheDir.path}:/data/data/com.termux/cache", "-w", "$root/home",
            "$usr/bin/env", "-u", "LD_LIBRARY_PATH"
        )
        if (File(files, "usr/lib/libtermux-exec.so").exists()) args += "LD_PRELOAD=$usr/lib/libtermux-exec.so"
        args += listOf("$usr/bin/bash", "-l")

        val env = System.getenv() + mapOf(
            "HOME" to "$root/home", "PREFIX" to usr, "PATH" to "$usr/bin",
            "TMPDIR" to "$usr/tmp", "TERM" to "xterm-256color", "LANG" to "en_US.UTF-8",
            "LD_LIBRARY_PATH" to "${lib.path}:$native",
            "PROOT_LOADER" to "$native/libproot-loader.so",
            "PROOT_TMP_DIR" to c.cacheDir.path
        )
        val s = TerminalSession(
            "$native/libproot.so", files, args.toTypedArray(),
            env.map { "${it.key}=${it.value}" }.toTypedArray(), 5000, this
        )
        started[s] = SystemClock.elapsedRealtime()
        sessions += s
        show(s)
    }

    fun show(s: TerminalSession) {
        current = s
        view?.attachSession(s)
    }

    fun remove(s: TerminalSession) {
        if (!sessions.remove(s)) return
        started.remove(s)
        s.finishIfRunning()
        if (s == current) sessions.lastOrNull()?.let { show(it) } ?: run { current = null }
        if (sessions.isEmpty()) onEmpty?.invoke()
    }

    fun killAll() {
        val all = sessions.toList()
        sessions.clear()
        started.clear()
        current = null
        all.forEach { it.finishIfRunning() }
    }

    fun send(text: String) { current?.write(text) }

    fun paste() {
        val v = view ?: return
        val cm = v.context.getSystemService(ClipboardManager::class.java)
        cm.primaryClip?.getItemAt(0)?.coerceToText(v.context)?.let { v.mEmulator?.paste(it.toString()) }
    }

    fun keyboard() {
        val v = view ?: return
        v.requestFocus()
        v.context.getSystemService(InputMethodManager::class.java).showSoftInput(v, 0)
    }

    override fun onTextChanged(s: TerminalSession?) { if (s == current) view?.onScreenUpdated() }
    override fun onTitleChanged(s: TerminalSession?) {}
    override fun onSessionFinished(s: TerminalSession?) {
        if (s == null) return
        // gagal saat baru dibuka: biarkan agar error terbaca (Enter untuk tutup)
        val age = SystemClock.elapsedRealtime() - (started[s] ?: 0L)
        if (s.exitStatus == 0 || age > 3000) remove(s)
    }
    override fun onCopyTextToClipboard(s: TerminalSession?, text: String?) {
        view?.context?.getSystemService(ClipboardManager::class.java)
            ?.setPrimaryClip(ClipData.newPlainText("Zennmux", text))
    }
    override fun onPasteTextFromClipboard(s: TerminalSession?) = paste()
    override fun onBell(s: TerminalSession?) {}
    override fun onColorsChanged(s: TerminalSession?) {}
    override fun onTerminalCursorStateChange(state: Boolean) {}
    override fun getTerminalCursorStyle(): Int? = null

    override fun onScale(scale: Float) = 1f
    override fun onSingleTapUp(e: MotionEvent?) = keyboard()
    override fun shouldBackButtonBeMappedToEscape() = false
    override fun shouldEnforceCharBasedInput() = true
    override fun shouldUseCtrlSpaceWorkaround() = false
    override fun isTerminalViewSelected() = true
    override fun copyModeChanged(copyMode: Boolean) {}
    override fun onKeyDown(code: Int, e: KeyEvent?, s: TerminalSession?): Boolean {
        if (code != KeyEvent.KEYCODE_ENTER || s == null || s.isRunning) return false
        remove(s)
        return true
    }
    override fun onKeyUp(code: Int, e: KeyEvent?) = false
    override fun onLongPress(e: MotionEvent?) = false
    override fun readControlKey() = ctrl
    override fun readAltKey() = alt
    override fun readShiftKey() = false
    override fun readFnKey() = false
    override fun onCodePoint(cp: Int, ctrlDown: Boolean, s: TerminalSession?): Boolean {
        ctrl = false
        alt = false
        if ((cp == 13 || cp == 10) && s != null && !s.isRunning) {
            remove(s)
            return true
        }
        return false
    }
    override fun onEmulatorSet() {}

    override fun logError(tag: String?, message: String?) {}
    override fun logWarn(tag: String?, message: String?) {}
    override fun logInfo(tag: String?, message: String?) {}
    override fun logDebug(tag: String?, message: String?) {}
    override fun logVerbose(tag: String?, message: String?) {}
    override fun logStackTraceWithMessage(tag: String?, message: String?, e: Exception?) {}
    override fun logStackTrace(tag: String?, e: Exception?) {}
}