package com.nfcunlock

import android.app.KeyguardManager
import android.app.usage.UsageEvents
import android.app.usage.UsageStatsManager
import android.content.Context
import android.nfc.NdefMessage
import android.nfc.NdefRecord
import android.nfc.tech.Ndef
import android.nfc.tech.NdefFormatable
import android.os.Build
import android.os.VibrationEffect
import android.os.VibratorManager
import java.io.File
import java.util.Locale

object Su {
    /** Выполняет команду от root и возвращает stdout+stderr. */
    fun sh(cmd: String): String = try {
        val p = ProcessBuilder("su", "-c", cmd).redirectErrorStream(true).start()
        val o = p.inputStream.bufferedReader().readText()
        p.waitFor()
        o
    } catch (e: Exception) { "ERR:" + e.message }

    fun available() = sh("id").contains("uid=0")

    /** Выдаёт приложению все нужные права и снимает ограничение hidden API (нужно для lock-screen обработчика). */
    fun grant(c: Context) = sh(
        "pm grant ${c.packageName} android.permission.POST_NOTIFICATIONS; " +
        "pm grant ${c.packageName} android.permission.WRITE_SECURE_SETTINGS; " +
        "appops set ${c.packageName} SYSTEM_ALERT_WINDOW allow; " +
        "appops set ${c.packageName} GET_USAGE_STATS allow; " +
        "settings put global hidden_api_policy 1; settings put global hidden_api_policy_p_apps 1; settings put global hidden_api_policy_pre_p_apps 1"
    )

    /**
     * Пишет скрипт в filesDir приложения (туда приложение может писать; /data/local/tmp для приложения закрыт)
     * и запускает его от root отдельным процессом. Скрипт сам удаляет себя в конце.
     */
    fun runScript(c: Context, script: String, delayMs: Int) {
        try {
            val f = File(c.filesDir, "run_" + System.nanoTime() + ".sh")
            f.writeText("sleep " + String.format(Locale.US, "%.3f", delayMs / 1000.0) + "\n" + script.replace("\r", "") + "\nrm -f \"\$0\"\n")
            val p = f.absolutePath
            Runtime.getRuntime().exec(arrayOf("su", "-c", "(setsid sh $p || sh $p) </dev/null >/dev/null 2>&1 &"))
        } catch (_: Exception) {}
    }

    class Fg(val pkg: String, val cls: String)

    private val FG_RE = Regex("""([A-Za-z][A-Za-z0-9_.]*)/([A-Za-z0-9_.$]+)""")

    private fun firstFg(dump: String, skip: Set<String>): Fg? {
        for (m in FG_RE.findAll(dump)) { val pkg = m.groupValues[1]; if (pkg !in skip) return Fg(pkg, m.groupValues[2]) }
        return null
    }

    /** Приложение и активность на переднем плане: dumpsys window -> dumpsys activity -> UsageStats. */
    fun foreground(c: Context): Fg? {
        val skip = setOf(c.packageName, "com.android.systemui", "android")
        try {
            firstFg(sh("dumpsys window | grep -E 'mCurrentFocus|mFocusedApp'"), skip)?.let { return it }
            firstFg(sh("dumpsys activity activities | grep -E 'topResumedActivity|mResumedActivity|ResumedActivity:'"), skip)?.let { return it }
        } catch (_: Exception) {}
        return try {
            val um = c.getSystemService(UsageStatsManager::class.java)
            val now = System.currentTimeMillis()
            val ev = um.queryEvents(now - 6 * 3600_000L, now)
            val e = UsageEvents.Event()
            var cur: String? = null
            while (ev.hasNextEvent()) {
                ev.getNextEvent(e)
                if (e.packageName in skip) continue
                when (e.eventType) {
                    UsageEvents.Event.ACTIVITY_RESUMED -> cur = e.packageName
                    UsageEvents.Event.ACTIVITY_STOPPED -> if (cur == e.packageName) cur = null
                }
            }
            cur?.let { Fg(it, "") }
        } catch (_: Exception) { null }
    }

    /** Сразу после поднесения метки фокус ещё «прыгает» — пробуем несколько раз. */
    fun foregroundWait(c: Context): Fg? {
        for (i in 0 until 5) {
            val f = foreground(c)
            if (f != null) return f
            Thread.sleep(120)
        }
        return null
    }
}

fun scaleSleep(script: String, k: Float): String =
    if (k == 1f) script else script.lines().joinToString("\n") { l ->
        val t = l.trim()
        if (t.startsWith("sleep ")) {
            val v = t.removePrefix("sleep ").trim().toDoubleOrNull()
            if (v != null) "sleep " + String.format(Locale.US, "%.3f", v * k) else l
        } else l
    }

object Dispatcher {
    @Volatile private var seenUid = ""
    @Volatile private var seenAt = 0L

    /** forceLocked = true когда метку принёс lock-screen обработчик. tag нужен для проверки кода защиты. */
    fun handle(c: Context, uid: String, forceLocked: Boolean? = null, tag: android.nfc.Tag? = null) {
        try { run(c, uid, forceLocked, tag) } catch (e: Throwable) { Store.log(c, "💥 Ошибка: ${e.javaClass.simpleName}: ${e.message}") }
    }

    private fun run(c: Context, uid: String, forceLocked: Boolean?, tag: android.nfc.Tag?) {
        val now = System.currentTimeMillis()
        if (now - Store.lastRun(c) < Store.cooldown(c)) return
        if (uid == seenUid && now - seenAt < 1500) return
        seenUid = uid; seenAt = now
        val locked = forceLocked ?: (c.getSystemService(KeyguardManager::class.java)?.isKeyguardLocked ?: false)
        if (locked && !Store.lockscreen(c)) { Store.log(c, "⛔ ${fmtUid(uid)}: чтение на экране блокировки выключено"); return }

        val tags = Store.tags(c)
        val known = tags.any { it.uid == uid }
        val checks = HashMap<String, SecResult>()
        // привязки, которые указывают именно на приложенную метку
        fun mine(l: List<Link>) = l.filter { x -> tags.any { it.id == x.tagId && it.uid == uid } }
        // привязка проходит, если код не требуется или он подтверждён на метке (читаем метку не больше одного раза)
        fun passes(l: Link): Boolean {
            if (!l.req) return true
            val t = tags.firstOrNull { it.id == l.tagId } ?: return false
            return checks.getOrPut(t.id) {
                when {
                    t.code.isEmpty() -> SecResult(false, "у метки «${t.name}» не задан код")
                    tag == null -> SecResult(false, "нет доступа к метке")
                    else -> Security.verify(tag, t)
                }
            }.ok
        }
        fun allowed(l: List<Link>) = mine(l).any { passes(it) }

        var blocked = false
        var script: String? = null
        var title = ""
        var fgInfo = ""
        if (!locked) {
            val macros = Store.macros(c).filter { it.enabled && it.script.isNotBlank() }
            if (macros.isNotEmpty()) {
                val fg = Su.foregroundWait(c)
                fgInfo = " · на экране: " + (fg?.pkg ?: "не определено")
                if (fg != null) {
                    val cand0 = macros.filter { it.pkg == fg.pkg && (it.links.isEmpty() || mine(it.links).isNotEmpty()) }
                    val cand = cand0.filter { it.links.isEmpty() || allowed(it.links) }
                    if (cand.size < cand0.size) blocked = true
                    var m: Macro? = null
                    val st = Store.site(c)
                    if (st != null && st.pkg != fg.pkg) Store.clearSite(c) // браузер закрыли — ярлык «забыт»
                    else if (st != null && cand.any { it.url.isNotBlank() }) {
                        val l = fg.cls.lowercase()
                        val isTab = !Store.strictTab(c) || "customtab" in l || "externalapp" in l
                        fgInfo += " · ярлык: ${st.url}" + (if (isTab) "" else " (открыта не вкладка ярлыка: ${fg.cls})")
                        if (isTab) m = cand.firstOrNull { it.url == st.url }
                    }
                    if (m == null) m = cand.firstOrNull { it.url.isBlank() }
                    if (m != null) { script = scaleSleep(m.script, m.speed); title = "Макрос «${m.name}»" }
                }
            }
        }
        if (script == null) {
            val u = Store.unlock(c)
            if (mine(u.links).isNotEmpty()) {
                if (u.enabled && u.script.isNotBlank() && (u.cond == 0 || (u.cond == 1 && locked) || (u.cond == 2 && !locked))) {
                    if (allowed(u.links)) { script = u.script; title = "Разблокировка экрана" } else blocked = true
                } else { Store.log(c, "⏭ ${fmtUid(uid)}: пропуск (условие «заблок./разблок.» или правило выключено)$fgInfo"); return }
            }
        }
        if (script == null) {
            if (blocked) { Store.log(c, "🛡⛔ ${fmtUid(uid)}: ${checks.values.firstOrNull { !it.ok }?.msg ?: "код не подтверждён"}$fgInfo"); return }
            if (known) { Store.log(c, "⏭ ${fmtUid(uid)}: метка не привязана к разблокировке или макросу$fgInfo"); return }
            Store.setUnknown(c, uid); Store.log(c, "❔ Нет правила для метки ${fmtUid(uid)}$fgInfo"); return
        }

        Store.setLastRun(c, now)
        if (Store.vibrate(c)) try { c.getSystemService(VibratorManager::class.java).defaultVibrator.vibrate(VibrationEffect.createOneShot(40, 255)) } catch (_: Exception) {}
        Su.runScript(c, script, Store.delay(c))
        Store.log(c, "✅ $title · ${fmtUid(uid)} · " + (if (locked) "экран заблокирован" else "разблокирован") + (if (checks.values.any { it.ok }) " · 🛡" else "") + fgInfo)
    }
}

/** Записывает в метку пустое NDEF-сообщение: убирает AAR/ссылки/текст, из-за которых Android показывает окно выбора. */
fun wipeTag(t: android.nfc.Tag): String {
    var res = ""
    try {
        val empty = NdefMessage(arrayOf(NdefRecord(NdefRecord.TNF_EMPTY, null, null, null)))
        val n = Ndef.get(t)
        val f = NdefFormatable.get(t)
        if (n != null) {
            n.connect()
            try {
                if (!n.isWritable) res = "Метка защищена от записи" else { n.writeNdefMessage(empty); res = "✅ Метка очищена" }
            } finally { try { n.close() } catch (_: Exception) {} }
        } else if (f != null) {
            f.connect()
            try { f.format(empty); res = "✅ Метка очищена" } finally { try { f.close() } catch (_: Exception) {} }
        } else res = "Метка не поддерживает NDEF — очищать нечего"
    } catch (e: Exception) { res = "Ошибка записи: ${e.message}" }
    return res
}

object Diag {
    fun collect(c: Context): String {
        val sb = StringBuilder()
        fun add(t: String, cmd: String) { sb.append("# ").append(t).append('\n').append(Su.sh(cmd).trim().ifEmpty { "(пусто)" }).append("\n\n") }
        sb.append("Android ").append(Build.VERSION.RELEASE).append(" / SDK ").append(Build.VERSION.SDK_INT).append(" / ").append(Build.MODEL).append('\n')
        sb.append("Lock-сервис: ").append(Store.lockStatus(c)).append("\n\n")
        add("hidden_api_policy", "settings get global hidden_api_policy")
        add("WRITE_SECURE_SETTINGS", "dumpsys package ${c.packageName} | grep -m3 WRITE_SECURE_SETTINGS")
        add("Кто ловит TECH_DISCOVERED (конкуренты → окно выбора)", "cmd package query-activities --components -a android.nfc.action.TECH_DISCOVERED")
        add("Кто ловит TAG_DISCOVERED", "cmd package query-activities --components -a android.nfc.action.TAG_DISCOVERED")
        add("Кто ловит NDEF_DISCOVERED", "cmd package query-activities --components -a android.nfc.action.NDEF_DISCOVERED")
        add("Окно в фокусе (dumpsys window)", "dumpsys window | grep -E 'mCurrentFocus|mFocusedApp'")
        sb.append("foreground() = ").append(Su.foreground(c)?.let { it.pkg + "/" + it.cls }).append("\n\n")
        add("Состояние службы NFC", "dumpsys nfc | grep -iE 'screen|secure|unlock|polling|discovery|mState' | head -25")
        return sb.toString()
    }
}
