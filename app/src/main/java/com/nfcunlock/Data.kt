package com.nfcunlock

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.util.UUID

data class NfcTag(val id: String = UUID.randomUUID().toString(), val name: String, val uid: String, val code: String = "")
/** Привязка метки к функции: req = «требовать код на метке». */
data class Link(val tagId: String, val req: Boolean = false)
data class Macro(val id: String = UUID.randomUUID().toString(), val name: String, val pkg: String, val label: String, val links: List<Link> = emptyList(), val script: String = "", val enabled: Boolean = true, val speed: Float = 1f, val url: String = "")
data class Unlock(val enabled: Boolean = true, val cond: Int = 1, val script: String = DEFAULT_SCRIPT, val links: List<Link> = emptyList())

const val DEFAULT_SCRIPT = "input keyevent 224\nsleep 0.15\ninput swipe 500 1800 500 500\nsleep 0.15\ninput text 1234 && input keyevent 66"

fun normUid(s: String) = s.uppercase().filter { it in '0'..'9' || it in 'A'..'F' }
fun fmtUid(s: String) = normUid(s).chunked(2).joinToString(":")
fun normUrl(s: String): String { val t = s.trim(); return if (t.isEmpty() || t.contains("://")) t else "https://$t" }

class SiteState(val pkg: String, val url: String, val ts: Long)

/**
 * Хранилище в одном JSON-файле (filesDir/cfg.json). Файл, а не SharedPreferences, потому что
 * сервис экрана блокировки работает в отдельном процессе ":nfc" и должен всегда видеть свежие данные.
 */
object Store {
    private fun file(c: Context) = File(c.filesDir, "cfg.json")

    @Synchronized
    private fun load(c: Context): JSONObject {
        val f = file(c)
        val o = if (!f.exists()) migrate(c) else try { JSONObject(f.readText()) } catch (_: Exception) { JSONObject() }
        return if (o.optInt("v") < 2) v2(o) else o
    }

    /** Формат v2: метка = UID + код; привязки к разблокировке и макросам — отдельные списки ссылок (tagId + «требовать код»). */
    private fun v2(o: JSONObject): JSONObject {
        val sa = o.optBoolean("sa", false)
        val oldTags = o.optJSONArray("tags") ?: JSONArray()
        val tags = JSONArray()
        val idByUid = HashMap<String, String>()
        val codeByUid = HashMap<String, String>()
        var us: String? = null
        var uc = 1
        val ul = JSONArray()
        for (i in 0 until oldTags.length()) {
            val t = oldTags.getJSONObject(i)
            val id = t.getString("id"); val uid = t.optString("uid"); val code = t.optString("code"); val sc = t.optString("script")
            tags.put(JSONObject().put("id", id).put("name", t.optString("name")).put("uid", uid).put("code", code))
            idByUid.putIfAbsent(uid, id); codeByUid.putIfAbsent(uid, code)
            if (sc.isNotBlank() && t.optBoolean("on", true)) {
                if (us == null) { us = sc; uc = t.optInt("cond", 1) }
                if (sc == us) ul.put(JSONObject().put("t", id).put("r", sa || code.isNotEmpty()))
            }
        }
        val ms = JSONArray()
        val oldM = o.optJSONArray("macros") ?: JSONArray()
        for (i in 0 until oldM.length()) {
            val m = oldM.getJSONObject(i)
            val uid = m.optString("uid")
            val links = JSONArray()
            if (uid.isNotEmpty()) {
                val tid = idByUid.getOrPut(uid) {
                    val id = "m_$uid"
                    tags.put(JSONObject().put("id", id).put("name", "Метка " + fmtUid(uid)).put("uid", uid).put("code", ""))
                    codeByUid[uid] = ""
                    id
                }
                links.put(JSONObject().put("t", tid).put("r", m.optBoolean("sec", false) || sa || !codeByUid[uid].isNullOrEmpty()))
            }
            val n = JSONObject()
            for (k in m.keys()) if (k != "uid" && k != "sec") n.put(k, m.get(k))
            ms.put(n.put("links", links))
        }
        val r = JSONObject()
        for (k in o.keys()) if (k != "sa") r.put(k, o.get(k))
        r.put("tags", tags).put("macros", ms)
        r.put("unlock", JSONObject().put("on", true).put("cond", uc).put("script", us ?: DEFAULT_SCRIPT).put("links", ul))
        return r.put("v", 2)
    }

    fun ensureMigrated(c: Context) = upd(c) { }

    private fun migrate(c: Context): JSONObject {
        val sp = c.getSharedPreferences("nfcunlock", Context.MODE_PRIVATE)
        val o = JSONObject()
        try {
            o.put("tags", JSONArray(sp.getString("tags", "[]")))
            o.put("macros", JSONArray(sp.getString("macros", "[]")))
            o.put("log", JSONArray(sp.getString("log", "[]")))
            o.put("ls", sp.getBoolean("ls", true))
            o.put("vib", sp.getBoolean("vib", true))
        } catch (_: Exception) {}
        return o
    }

    @Synchronized
    private fun upd(c: Context, f: (JSONObject) -> Unit) {
        // межпроцессная блокировка: интерфейс и сервис ":nfc" пишут в один файл, иначе возможна потеря изменений
        java.io.RandomAccessFile(File(c.filesDir, "cfg.lock"), "rw").use { raf ->
            raf.channel.lock().use {
                val o = load(c)
                f(o)
                val t = File(c.filesDir, "cfg.tmp")
                t.writeText(o.toString())
                t.renameTo(file(c))
            }
        }
    }

    private fun <T> parse(a: JSONArray?, f: (JSONObject) -> T): List<T> {
        if (a == null) return emptyList()
        return (0 until a.length()).map { f(a.getJSONObject(it)) }
    }

    private fun linksOf(a: JSONArray?) = parse(a) { Link(it.getString("t"), it.optBoolean("r")) }
    private fun linksJ(l: List<Link>) = JSONArray(l.map { JSONObject().put("t", it.tagId).put("r", it.req) })

    fun tags(c: Context): List<NfcTag> = parse(load(c).optJSONArray("tags")) {
        NfcTag(it.getString("id"), it.optString("name"), it.getString("uid"), it.optString("code"))
    }
    fun saveTags(c: Context, l: List<NfcTag>) = upd(c) { o ->
        o.put("tags", JSONArray(l.map { JSONObject().put("id", it.id).put("name", it.name).put("uid", it.uid).put("code", it.code) }))
    }
    fun macros(c: Context): List<Macro> = parse(load(c).optJSONArray("macros")) {
        Macro(it.getString("id"), it.getString("name"), it.getString("pkg"), it.getString("label"), linksOf(it.optJSONArray("links")), it.optString("script"), it.optBoolean("on", true), it.optDouble("speed", 1.0).toFloat(), it.optString("url"))
    }
    fun saveMacros(c: Context, l: List<Macro>) = upd(c) { o ->
        o.put("macros", JSONArray(l.map { JSONObject().put("id", it.id).put("name", it.name).put("pkg", it.pkg).put("label", it.label).put("links", linksJ(it.links)).put("script", it.script).put("on", it.enabled).put("speed", it.speed.toDouble()).put("url", it.url) }))
    }
    fun unlock(c: Context): Unlock {
        val u = load(c).optJSONObject("unlock") ?: return Unlock()
        return Unlock(u.optBoolean("on", true), u.optInt("cond", 1), u.optString("script", DEFAULT_SCRIPT), linksOf(u.optJSONArray("links")))
    }
    fun saveUnlock(c: Context, u: Unlock) = upd(c) { o ->
        o.put("unlock", JSONObject().put("on", u.enabled).put("cond", u.cond).put("script", u.script).put("links", linksJ(u.links)))
    }

    fun strictTab(c: Context) = load(c).optBoolean("tab", true)
    fun setStrictTab(c: Context, v: Boolean) = upd(c) { it.put("tab", v) }
    /** Код защиты метки (текст, записанный на метку); пустая строка = защиты нет. */
    fun setTagCode(c: Context, id: String, code: String) = upd(c) { o ->
        val a = o.optJSONArray("tags") ?: return@upd
        for (i in 0 until a.length()) { val t = a.getJSONObject(i); if (t.getString("id") == id) t.put("code", code) }
    }
    /** Сайт, открытый последним через ярлык (браузер + адрес). */
    fun site(c: Context): SiteState? {
        val o = load(c).optJSONObject("site") ?: return null
        return SiteState(o.optString("p"), o.optString("u"), o.optLong("t"))
    }
    fun setSite(c: Context, pkg: String, url: String) = upd(c) { it.put("site", JSONObject().put("p", pkg).put("u", url).put("t", System.currentTimeMillis())) }
    fun clearSite(c: Context) = upd(c) { it.remove("site") }

    fun lockscreen(c: Context) = load(c).optBoolean("ls", true)
    fun setLockscreen(c: Context, v: Boolean) = upd(c) { it.put("ls", v) }
    fun vibrate(c: Context) = load(c).optBoolean("vib", true)
    fun setVibrate(c: Context, v: Boolean) = upd(c) { it.put("vib", v) }
    fun cooldown(c: Context) = load(c).optInt("cd", 3000)
    fun setCooldown(c: Context, v: Int) = upd(c) { it.put("cd", v) }
    fun delay(c: Context) = load(c).optInt("dl", 100)
    fun setDelay(c: Context, v: Int) = upd(c) { it.put("dl", v) }
    fun lastRun(c: Context) = load(c).optLong("lr", 0L)
    fun setLastRun(c: Context, v: Long) = upd(c) { it.put("lr", v) }
    fun lockStatus(c: Context): String = load(c).optString("lst", "не запущен")
    fun setLockStatus(c: Context, s: String) = upd(c) { it.put("lst", s) }
    fun unknown(c: Context): String? = load(c).optString("unk", "").ifEmpty { null }
    fun setUnknown(c: Context, u: String?) = upd(c) { if (u == null) it.remove("unk") else it.put("unk", u) }

    fun log(c: Context, m: String) = upd(c) { o ->
        val a = o.optJSONArray("log") ?: JSONArray()
        val n = JSONArray()
        n.put(JSONObject().put("t", System.currentTimeMillis()).put("m", m))
        for (i in 0 until minOf(a.length(), 79)) n.put(a.get(i))
        o.put("log", n)
    }
    fun logs(c: Context): List<Pair<Long, String>> = parse(load(c).optJSONArray("log")) { it.getLong("t") to it.getString("m") }
    fun clearLog(c: Context) = upd(c) { it.remove("log") }

    fun export(c: Context): String {
        val o = load(c)
        return JSONObject().put("v", 2).put("tags", o.optJSONArray("tags") ?: JSONArray()).put("macros", o.optJSONArray("macros") ?: JSONArray())
            .put("unlock", o.optJSONObject("unlock") ?: JSONObject()).toString(2)
    }
    fun import(c: Context, s: String) {
        val j = JSONObject(s)
        val m = if (j.optInt("v") < 2) v2(j) else j
        upd(c) { it.put("tags", m.getJSONArray("tags")); it.put("macros", m.getJSONArray("macros")); m.optJSONObject("unlock")?.let { u -> it.put("unlock", u) } }
    }
}
