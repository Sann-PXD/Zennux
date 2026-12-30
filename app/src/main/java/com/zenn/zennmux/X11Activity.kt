package com.zenn.zennmux

import android.app.Activity
import android.content.Context
import android.graphics.*
import android.os.Bundle
import android.text.InputType
import android.view.*
import android.view.inputmethod.*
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
    override fun onBackPressed() {
        screen.requestFocus()
        getSystemService(InputMethodManager::class.java).toggleSoftInput(InputMethodManager.SHOW_FORCED, 0)
    }

    override fun onDestroy() {
        screen.close()
        super.onDestroy()
    }

    class Screen(private val activity: Activity) : View(activity) {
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
        private val dst = RectF()
        private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { textSize = 36f; color = Color.WHITE }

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
                val i = DataInputStream(BufferedInputStream(s.getInputStream(), 65536))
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
                // piksel 32-bit little endian, encoding raw
                o.write(byteArrayOf(0, 0, 0, 0, 32, 24, 0, 1, 0, -1, 0, -1, 0, -1, 16, 8, 0, 0, 0, 0))
                o.write(byteArrayOf(2, 0, 0, 1, 0, 0, 0, 0))
                val b = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
                bitmap = b
                cx = w / 2f
                cy = h / 2f
                out = o
                request(false, w, h)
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
                                val raw = ByteArray(rw * rh * 4)
                                i.readFully(raw)
                                val px = IntArray(rw * rh)
                                ByteBuffer.wrap(raw).order(ByteOrder.LITTLE_ENDIAN).asIntBuffer().get(px)
                                for (n in px.indices) px[n] = px[n] or 0xFF000000.toInt()
                                if (rw > 0 && rh > 0) b.setPixels(px, 0, rw, x, y, rw, rh)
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

        override fun onDraw(canvas: Canvas) {
            canvas.drawColor(Color.BLACK)
            val b = bitmap
            if (b == null) {
                canvas.drawText("Menunggu desktop... (cek terminal)", 40f, height / 2f, paint)
                return
            }
            val scale = minOf(width / b.width.toFloat(), height / b.height.toFloat())
            val left = (width - b.width * scale) / 2
            val top = (height - b.height * scale) / 2
            dst.set(left, top, left + b.width * scale, top + b.height * scale)
            canvas.drawBitmap(b, null, dst, null)
            val x = left + cx * scale
            val y = top + cy * scale
            val arrow = Path().apply { moveTo(x, y); lineTo(x, y + 34); lineTo(x + 9, y + 25); lineTo(x + 24, y + 25); close() }
            canvas.drawPath(arrow, paint)
        }

        override fun onTouchEvent(e: MotionEvent): Boolean {
            val b = bitmap ?: return true
            when (e.actionMasked) {
                MotionEvent.ACTION_DOWN -> { lastX = e.x; lastY = e.y; moved = 0f; fingers = 1 }
                MotionEvent.ACTION_POINTER_DOWN -> fingers = maxOf(fingers, e.pointerCount)
                MotionEvent.ACTION_MOVE -> {
                    val dx = e.x - lastX
                    val dy = e.y - lastY
                    moved += abs(dx) + abs(dy)
                    if (fingers == 1) {
                        cx = (cx + dx).coerceIn(0f, b.width - 1f)
                        cy = (cy + dy).coerceIn(0f, b.height - 1f)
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
                    else -> activity.finish()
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
        fun start(c: Context) {
            val script = File(c.filesDir, "usr/bin/zx11")
            val p = "/data/data/com.termux/files/usr"
            script.writeText(
                "#!$p/bin/bash\n" +
                    "command -v Xvnc >/dev/null && command -v startxfce4 >/dev/null || " +
                    "{ pkg install -y x11-repo && pkg install -y tigervnc xfce4; } || exit 1\n" +
                    "pkill -x Xvnc 2>/dev/null; sleep 1\n" +
                    "rm -f $p/tmp/.X1-lock $p/tmp/.X11-unix/X1\n" +
                    "Xvnc :1 -geometry 1280x720 -depth 24 -SecurityTypes None -localhost &\n" +
                    "sleep 2\nDISPLAY=:1 startxfce4\n"
            )
            script.setExecutable(true)
            Terms.send("\u0015zx11\r")
            c.startActivity(android.content.Intent(c, X11Activity::class.java))
        }
    }
}