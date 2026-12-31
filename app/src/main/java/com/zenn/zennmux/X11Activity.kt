package com.zenn.zennmux

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.graphics.*
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.text.InputType
import android.view.*
import android.view.inputmethod.*
import com.termux.terminal.TerminalSession
import java.io.*
import java.net.Socket
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.concurrent.Executors
import kotlin.concurrent.thread
import kotlin.math.abs

class X11Activity : Activity() {
    private lateinit var screen: Screen

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        screen = Screen(this)
        setContentView(screen)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        screen.connect()
    }

    @Suppress("DEPRECATION")
    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        window.decorView.systemUiVisibility = View.SYSTEM_UI_FLAG_FULLSCREEN or
            View.SYSTEM_UI_FLAG_HIDE_NAVIGATION or View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY
    }

    @Suppress("DEPRECATION")
    fun toggleKeyboard() {
        screen.requestFocus()
        getSystemService(InputMethodManager::class.java).toggleSoftInput(InputMethodManager.SHOW_FORCED, 0)
    }

    @Suppress("DEPRECATION")
    override fun onBackPressed() = toggleKeyboard()

    override fun onDestroy() {
        screen.close()
        super.onDestroy()
    }

    // Tutup tab desktop: semua proses di dalamnya ikut mati
    fun exitDesktop() {
        desktop?.let {
            if (Terms.sessions.size == 1) Terms.add(applicationContext)
            Terms.remove(it)
        }
        desktop = null
        finish()
    }

    class Screen(private val activity: X11Activity) : View(activity) {
        private var bitmap: Bitmap? = null
        private var socket: Socket? = null
        private var out: DataOutputStream? = null
        private val sender = Executors.newSingleThreadExecutor()
        @Volatile private var alive = true
        private var cx = 0f
        private var cy = 0f
        private var lastX = 0f
        private var lastY = 0f
        private var moved = 0f
        private var fingers = 0
        private var pressed: RectF? = null
        private val d = resources.displayMetrics.density
        private val exitBox = RectF(8 * d, 8 * d, 72 * d, 36 * d)
        private val backBox = RectF(8 * d, 42 * d, 72 * d, 70 * d)
        private val keyBox = RectF(8 * d, 76 * d, 72 * d, 104 * d)
        private val dst = RectF()
        private val smooth = Paint(Paint.FILTER_BITMAP_FLAG)
        private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { textSize = 36f; color = Color.WHITE }
        private val label = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            textSize = 11 * d
            textAlign = Paint.Align.CENTER
            color = Color.argb(200, 255, 255, 255)
        }
        private val red = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.argb(90, 220, 50, 50) }
        private val gray = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.argb(90, 90, 90, 100) }

        init {
            isFocusable = true
            isFocusableInTouchMode = true
        }

        fun connect() = thread {
            while (alive) {
                runCatching { session() }
                out = null
                Thread.sleep(2000)
            }
        }

        fun close() {
            alive = false
            runCatching { socket?.close() }
            sender.shutdown()
        }

        private fun session() {
            val s = Socket("127.0.0.1", 5901).also { socket = it }
            s.use {
                s.tcpNoDelay = true
                val i = DataInputStream(BufferedInputStream(s.getInputStream(), 262144))
                val o = DataOutputStream(s.getOutputStream())
                i.readFully(ByteArray(12))
                o.write("RFB 003.008\n".toByteArray())
                i.readFully(ByteArray(i.readUnsignedByte()))
                o.writeByte(1)
                check(i.readInt() == 0)
                o.writeByte(1)
                val w = i.readUnsignedShort()
                val h = i.readUnsignedShort()
                i.readFully(ByteArray(16))
                i.readFully(ByteArray(i.readInt()))
                o.write(byteArrayOf(0, 0, 0, 0, 32, 24, 0, 1, 0, -1, 0, -1, 0, -1, 16, 8, 0, 0, 0, 0))
                o.write(byteArrayOf(2, 0, 0, 1, 0, 0, 0, 0))
                val b = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
                bitmap = b
                cx = w / 2f
                cy = h / 2f
                out = o
                request(false, w, h)
                // buffer dipakai ulang agar tidak sering dibersihkan memori
                val raw = ByteArray(w * h * 4)
                val px = IntArray(w * h)
                while (alive) {
                    when (i.readUnsignedByte()) {
                        0 -> {
                            i.readByte()
                            repeat(i.readUnsignedShort()) {
                                val x = i.readUnsignedShort()
                                val y = i.readUnsignedShort()
                                val rw = i.readUnsignedShort()
                                val rh = i.readUnsignedShort()
                                check(i.readInt() == 0)
                                val count = rw * rh
                                i.readFully(raw, 0, count * 4)
                                ByteBuffer.wrap(raw, 0, count * 4).order(ByteOrder.LITTLE_ENDIAN).asIntBuffer().get(px, 0, count)
                                for (n in 0 until count) px[n] = px[n] or 0xFF000000.toInt()
                                if (count > 0) b.setPixels(px, 0, rw, x, y, rw, rh)
                            }
                            postInvalidate()
                            Thread.sleep(16)
                            request(true, w, h)
                        }
                        1 -> { i.readByte(); i.readShort(); i.readFully(ByteArray(i.readUnsignedShort() * 6)) }
                        2 -> {}
                        3 -> { i.readFully(ByteArray(3)); i.readFully(ByteArray(i.readInt())) }
                        else -> error("pesan tidak dikenal")
                    }
                }
            }
        }

        private fun send(block: DataOutputStream.() -> Unit) {
            val o = out ?: return
            if (!sender.isShutdown) sender.execute { runCatching { o.block(); o.flush() } }
        }

        private fun request(incremental: Boolean, w: Int, h: Int) = send {
            writeByte(3); writeByte(if (incremental) 1 else 0)
            writeShort(0); writeShort(0); writeShort(w); writeShort(h)
        }

        private fun pointer(mask: Int) {
            val x = cx.toInt()
            val y = cy.toInt()
            send { writeByte(5); writeByte(mask); writeShort(x); writeShort(y) }
        }

        private fun click(mask: Int) { pointer(mask); pointer(0) }

        private fun key(sym: Int, down: Boolean) = send {
            writeByte(4); writeByte(if (down) 1 else 0); writeShort(0); writeInt(sym)
        }

        private fun button(canvas: Canvas, box: RectF, text: String, fill: Paint) {
            canvas.drawRoundRect(box, 8 * d, 8 * d, fill)
            canvas.drawText(text, box.centerX(), box.centerY() + 4 * d, label)
        }

        override fun onDraw(canvas: Canvas) {
            canvas.drawColor(Color.BLACK)
            val b = bitmap
            if (b == null) {
                canvas.drawText("Menunggu desktop... (cek tab terminal)", 40f, height / 2f, paint)
            } else {
                val scale = minOf(width / b.width.toFloat(), height / b.height.toFloat())
                val left = (width - b.width * scale) / 2
                val top = (height - b.height * scale) / 2
                dst.set(left, top, left + b.width * scale, top + b.height * scale)
                canvas.drawBitmap(b, null, dst, smooth)
                val x = left + cx * scale
                val y = top + cy * scale
                val arrow = Path().apply { moveTo(x, y); lineTo(x, y + 34); lineTo(x + 9, y + 25); lineTo(x + 24, y + 25); close() }
                canvas.drawPath(arrow, paint)
            }
            button(canvas, exitBox, "EXIT", red)
            button(canvas, backBox, "KEMBALI", gray)
            button(canvas, keyBox, "⌨", gray)
        }

        override fun onTouchEvent(e: MotionEvent): Boolean {
            if (e.actionMasked == MotionEvent.ACTION_DOWN) {
                pressed = listOf(exitBox, backBox, keyBox).firstOrNull { it.contains(e.x, e.y) }
            }
            pressed?.let {
                if (e.actionMasked == MotionEvent.ACTION_UP && it.contains(e.x, e.y)) {
                    when {
                        it === exitBox -> activity.exitDesktop()
                        it === backBox -> activity.finish()
                        else -> activity.toggleKeyboard()
                    }
                }
                return true
            }
            val b = bitmap ?: return true
            when (e.actionMasked) {
                MotionEvent.ACTION_DOWN -> { lastX = e.x; lastY = e.y; moved = 0f; fingers = 1 }
                MotionEvent.ACTION_POINTER_DOWN -> fingers = maxOf(fingers, e.pointerCount)
                MotionEvent.ACTION_MOVE -> {
                    val dx = e.x - lastX
                    val dy = e.y - lastY
                    moved += abs(dx) + abs(dy)
                    if (fingers == 1) {
                        cx = (cx + dx * 0.6f).coerceIn(0f, b.width - 1f)
                        cy = (cy + dy * 0.6f).coerceIn(0f, b.height - 1f)
                        pointer(0)
                        invalidate()
                    } else if (abs(dy) > 25) click(if (dy > 0) 8 else 16)
                    else return true
                    lastX = e.x
                    lastY = e.y
                }
                MotionEvent.ACTION_UP -> if (moved < 20) when (fingers) {
                    1 -> click(1)
                    2 -> click(4)
                }
            }
            return true
        }

        override fun onCheckIsTextEditor() = true

        override fun onCreateInputConnection(info: EditorInfo): InputConnection {
            info.inputType = InputType.TYPE_NULL
            info.imeOptions = EditorInfo.IME_FLAG_NO_EXTRACT_UI
            return object : BaseInputConnection(this, false) {
                override fun commitText(text: CharSequence, position: Int): Boolean {
                    text.forEach {
                        val sym = if (it == '\n') 0xff0d else if (it.code < 256) it.code else 0x01000000 + it.code
                        key(sym, true); key(sym, false)
                    }
                    return true
                }
            }
        }

        private fun keysym(code: Int, e: KeyEvent) = when (code) {
            KeyEvent.KEYCODE_ENTER -> 0xff0d
            KeyEvent.KEYCODE_DEL -> 0xff08
            KeyEvent.KEYCODE_TAB -> 0xff09
            KeyEvent.KEYCODE_ESCAPE -> 0xff1b
            KeyEvent.KEYCODE_DPAD_LEFT -> 0xff51
            KeyEvent.KEYCODE_DPAD_UP -> 0xff52
            KeyEvent.KEYCODE_DPAD_RIGHT -> 0xff53
            KeyEvent.KEYCODE_DPAD_DOWN -> 0xff54
            KeyEvent.KEYCODE_SHIFT_LEFT -> 0xffe1
            KeyEvent.KEYCODE_CTRL_LEFT -> 0xffe3
            KeyEvent.KEYCODE_ALT_LEFT -> 0xffe9
            else -> e.getUnicodeChar(e.metaState and KeyEvent.META_CTRL_MASK.inv())
        }

        override fun onKeyDown(code: Int, e: KeyEvent): Boolean {
            val sym = keysym(code, e)
            if (sym == 0) return false
            key(sym, true)
            return true
        }

        override fun onKeyUp(code: Int, e: KeyEvent): Boolean {
            val sym = keysym(code, e)
            if (sym == 0) return false
            key(sym, false)
            return true
        }
    }

    companion object {
        private var desktop: TerminalSession? = null
        private const val P = "/data/data/com.termux/files/usr"

        private fun script(c: Context, name: String, body: String) {
            val f = File(c.filesDir, "usr/bin/$name")
            f.writeText("#!$P/bin/bash\n$body")
            f.setExecutable(true)
        }

        private fun writeScripts(c: Context) {
            script(c, "zx11", """
                if ! command -v Xvnc >/dev/null || ! command -v startxfce4 >/dev/null; then
                  pkg install -y x11-repo && pkg install -y tigervnc xfce4 || exit 1
                fi
                command -v virgl_test_server_android >/dev/null || { pkg install -y x11-repo && pkg install -y virglrenderer-android mesa; }
                pkill -x Xvnc; pkill -f virgl_test_server; sleep 1
                rm -f $P/tmp/.X1-lock $P/tmp/.X11-unix/X1
                Xvnc :1 -geometry 960x540 -depth 24 -SecurityTypes None -localhost &
                # virgl hanya dipakai kalau servernya berhasil hidup
                if command -v virgl_test_server_android >/dev/null; then
                  virgl_test_server_android >/dev/null 2>&1 &
                  V=${'$'}!
                  sleep 1
                  kill -0 ${'$'}V 2>/dev/null && export GALLIUM_DRIVER=virpipe MESA_GL_VERSION_OVERRIDE=4.0
                fi
                sleep 2
                DISPLAY=:1 startxfce4
                pkill -x Xvnc; pkill -f virgl_test_server
            """.trimIndent() + "\n")
            script(c, "zubuntu", """
                R=${'$'}HOME/ubuntu
                unset LD_PRELOAD PROOT_LOADER
                export PROOT_TMP_DIR=$P/tmp
                if [ ! -f ${'$'}R/.siap ]; then
                  pkg install -y proot curl tar || exit 1
                  U=https://cdimage.ubuntu.com/ubuntu-base/releases/24.04/release
                  F=${'$'}(curl -fsSL ${'$'}U/SHA256SUMS | grep -o 'ubuntu-base-[0-9.]*-base-arm64.tar.gz' | tail -1)
                  curl -fL ${'$'}U/${'$'}F -o ${'$'}HOME/ubuntu.tar.gz || exit 1
                  mkdir -p ${'$'}R
                  proot --link2symlink tar -xzf ${'$'}HOME/ubuntu.tar.gz -C ${'$'}R --exclude='dev/*'
                  echo 'nameserver 8.8.8.8' > ${'$'}R/etc/resolv.conf
                  echo 'APT::Sandbox::User "root";' > ${'$'}R/etc/apt/apt.conf.d/99root && touch ${'$'}R/.siap
                fi
                exec proot -0 --link2symlink -r ${'$'}R -b /dev -b /proc -b /sys -b $P/tmp:/tmp -w /root \
                  /usr/bin/env -i HOME=/root TERM=xterm-256color DISPLAY=:1 PATH=/usr/sbin:/usr/bin:/sbin:/bin /bin/bash -l
            """.trimIndent() + "\n")
        }

        fun start(c: Context) {
            writeScripts(c)
            if (desktop?.isRunning != true || desktop !in Terms.sessions) {
                Terms.add(c.applicationContext)
                val s = Terms.current
                desktop = s
                // tunggu shell siap sebelum mengirim perintah
                Handler(Looper.getMainLooper()).postDelayed({ s?.write("zx11 && exit\r") }, 1500)
            }
            c.startActivity(Intent(c, X11Activity::class.java))
        }
    }
}