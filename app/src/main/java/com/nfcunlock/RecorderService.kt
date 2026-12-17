package com.nfcunlock

import android.app.*
import android.content.Intent
import android.content.pm.ServiceInfo
import android.graphics.Color
import android.graphics.PixelFormat
import android.graphics.Rect
import android.graphics.drawable.GradientDrawable
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.view.Gravity
import android.view.View
import android.view.WindowManager
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import java.util.Locale
import kotlin.math.hypot

/** Режим обучения: плавающая панель + запись касаний через getevent (root). */
class RecorderService : Service() {
    companion object { @Volatile var active = false; const val EX = "macro" }

    private var proc: Process? = null
    private var overlay: View? = null
    private lateinit var wm: WindowManager
    private val steps = StringBuffer()
    @Volatile private var count = 0
    private var macroId = ""
    private var t0 = 0L
    private val handler = Handler(Looper.getMainLooper())
    private val rect = Rect()
    private var timer: TextView? = null

    override fun onBind(i: Intent?): IBinder? = null

    override fun onStartCommand(i: Intent?, f: Int, s: Int): Int {
        if (active) return START_NOT_STICKY
        active = true
        macroId = i?.getStringExtra(EX) ?: ""
        val nm = getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(NotificationChannel("rec", "Обучение", NotificationManager.IMPORTANCE_LOW))
        val n = Notification.Builder(this, "rec").setContentTitle("Идёт обучение макроса").setSmallIcon(android.R.drawable.ic_media_play).build()
        startForeground(1, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE)
        wm = getSystemService(WindowManager::class.java)
        t0 = System.currentTimeMillis()
        showOverlay()
        Thread { record() }.start()
        return START_NOT_STICKY
    }

    private fun showOverlay() {
        val d = resources.displayMetrics.density
        fun pad(v: Int) = (v * d).toInt()
        fun btn(t: String, color: Int, click: () -> Unit) = TextView(this).apply {
            text = t; setTextColor(Color.WHITE); textSize = 14f; setPadding(pad(14), pad(8), pad(14), pad(8))
            background = GradientDrawable().apply { cornerRadius = 40 * d; setColor(color) }
            setOnClickListener { click() }
        }
        val tv = TextView(this).apply { text = "⏺ 00:00"; setTextColor(Color.WHITE); textSize = 14f; setPadding(pad(14), 0, pad(10), 0) }
        timer = tv
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
            setPadding(pad(6), pad(6), pad(6), pad(6))
            background = GradientDrawable().apply { cornerRadius = 50 * d; setColor(0xEE202124.toInt()) }
            addView(tv); addView(btn("✔ Готово", 0xFF2E7D32.toInt()) { finish(true) })
            addView(View(context), LinearLayout.LayoutParams(pad(6), 1))
            addView(btn("✕", 0xFFB3261E.toInt()) { finish(false) })
        }
        val lp = WindowManager.LayoutParams(WindowManager.LayoutParams.WRAP_CONTENT, WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN, PixelFormat.TRANSLUCENT).apply {
            gravity = Gravity.TOP or Gravity.CENTER_HORIZONTAL; y = pad(8)
        }
        try { wm.addView(root, lp) } catch (e: Exception) { Toast.makeText(this, "Нет разрешения на overlay", Toast.LENGTH_LONG).show(); stopSelf(); return }
        overlay = root
        root.post {
            val l = IntArray(2); root.getLocationOnScreen(l)
            rect.set(l[0] - 20, l[1] - 20, l[0] + root.width + 20, l[1] + root.height + 20)
        }
        handler.post(object : Runnable {
            override fun run() {
                val s = (System.currentTimeMillis() - t0) / 1000
                tv.text = String.format(Locale.US, "⏺ %02d:%02d · %d", s / 60, s % 60, count)
                handler.postDelayed(this, 1000)
            }
        })
    }

    private fun f2(v: Double) = String.format(Locale.US, "%.2f", v)

    private fun record() {
        var dev: String? = null; var cur: String? = null; var mx = 0; var my = 0
        for (l in Su.sh("getevent -pl").lines()) {
            if (l.startsWith("add device")) cur = l.substringAfter(": ").trim()
            else if (dev == null && l.contains("ABS_MT_POSITION_X")) { dev = cur; mx = Regex("max (\\d+)").find(l)?.groupValues?.get(1)?.toInt() ?: 0 }
            else if (dev != null && cur == dev && my == 0 && l.contains("ABS_MT_POSITION_Y")) my = Regex("max (\\d+)").find(l)?.groupValues?.get(1)?.toInt() ?: 0
        }
        if (dev == null || mx == 0 || my == 0) {
            handler.post { Toast.makeText(this, "Не найден тачскрин / нет root", Toast.LENGTH_LONG).show(); finish(false) }; return
        }
        val b = wm.maximumWindowMetrics.bounds
        val W = b.width().toDouble(); val H = b.height().toDouble()
        var slot = 0; var down = false; var started = false
        var x = 0.0; var y = 0.0; var sx = 0.0; var sy = 0.0; var st = 0.0; var prevEnd = -1.0

        fun end(t: Double) {
            if (down && started) {
                val x1 = sx / mx * W; val y1 = sy / my * H; val x2 = x / mx * W; val y2 = y / my * H
                if (!rect.contains(x1.toInt(), y1.toInt())) {
                    if (prevEnd >= 0) steps.append("sleep ").append(f2((st - prevEnd - 0.1).coerceIn(0.05, 15.0))).append('\n')
                    prevEnd = t
                    val dur = ((t - st) * 1000).toInt().coerceAtLeast(30)
                    val line = if (hypot(x2 - x1, y2 - y1) < 30) {
                        if (dur > 500) "input swipe ${x1.toInt()} ${y1.toInt()} ${x1.toInt()} ${y1.toInt()} $dur" else "input tap ${x1.toInt()} ${y1.toInt()}"
                    } else "input swipe ${x1.toInt()} ${y1.toInt()} ${x2.toInt()} ${y2.toInt()} ${dur.coerceIn(80, 2000)}"
                    steps.append(line).append('\n'); count++
                }
            }
            down = false; started = false
        }

        try {
            val p = Runtime.getRuntime().exec(arrayOf("su", "-c", "exec getevent -lt $dev"))
            proc = p
            p.inputStream.bufferedReader().forEachLine { line ->
                val t = line.substringAfter('[', "").substringBefore(']').trim().toDoubleOrNull() ?: return@forEachLine
                val tk = line.substringAfter(']').trim().split(Regex("\\s+"))
                val i = tk.indexOfFirst { it.startsWith("EV_") }
                if (i < 0 || i + 1 >= tk.size) return@forEachLine
                val type = tk[i]; val code = tk[i + 1]; val v = tk.getOrNull(i + 2) ?: ""
                val n = v.toLongOrNull(16)
                when (type) {
                    "EV_ABS" -> when (code) {
                        "ABS_MT_SLOT" -> slot = n?.toInt() ?: 0
                        "ABS_MT_TRACKING_ID" -> if (slot == 0) { if (v.equals("ffffffff", true)) end(t) else { down = true; started = false } }
                        "ABS_MT_POSITION_X" -> if (slot == 0 && n != null) x = n.toDouble()
                        "ABS_MT_POSITION_Y" -> if (slot == 0 && n != null) y = n.toDouble()
                    }
                    "EV_SYN" -> if (code == "SYN_REPORT" && down && !started) { started = true; sx = x; sy = y; st = t }
                }
            }
        } catch (_: Exception) {}
    }

    private fun finish(save: Boolean) {
        handler.removeCallbacksAndMessages(null)
        overlay?.let { try { wm.removeView(it) } catch (_: Exception) {} }
        overlay = null
        if (save) {
            Store.saveMacros(this, Store.macros(this).map { if (it.id == macroId) it.copy(script = steps.toString().trim()) else it })
            Store.log(this, "🎓 Обучение завершено: $count действий")
            Toast.makeText(this, "Сохранено действий: $count", Toast.LENGTH_SHORT).show()
        }
        startActivity(Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP))
        val p = proc
        Thread { p?.destroy(); Su.sh("pkill getevent") }.start()
        stopSelf()
    }

    override fun onDestroy() {
        active = false
        handler.removeCallbacksAndMessages(null)
        overlay?.let { try { wm.removeView(it) } catch (_: Exception) {} }
        super.onDestroy()
    }
}
