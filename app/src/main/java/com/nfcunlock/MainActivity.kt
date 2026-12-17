package com.nfcunlock

import android.content.*
import android.net.Uri
import android.nfc.NfcAdapter
import android.os.Bundle
import android.provider.Settings
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.clickable
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.List as ListIcon
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Star
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

fun Context.toast(s: String) = Toast.makeText(this, s, Toast.LENGTH_SHORT).show()

class SecOp(val kind: Int, val tagId: String, val name: String) // 0 защитить, 1 снять, 2 проверить

class VM(private val c: Context) {
    val tags = mutableStateListOf<NfcTag>()
    val macros = mutableStateListOf<Macro>()
    val logs = mutableStateListOf<Pair<Long, String>>()
    var unknown by mutableStateOf<String?>(null)
    var rootOk by mutableStateOf<Boolean?>(null)
    var unlock by mutableStateOf(Unlock())
    fun refresh() {
        tags.clear(); tags.addAll(Store.tags(c)); macros.clear(); macros.addAll(Store.macros(c))
        logs.clear(); logs.addAll(Store.logs(c)); unknown = Store.unknown(c); unlock = Store.unlock(c)
    }
    fun saveTags() = Store.saveTags(c, tags.toList())
    fun saveMacros() = Store.saveMacros(c, macros.toList())
    fun saveUnlock() = Store.saveUnlock(c, unlock)
    /** Удаляет метку вместе со всеми её привязками (разблокировка и макросы). */
    fun deleteTag(id: String) {
        tags.removeAll { it.id == id }; saveTags()
        for (i in macros.indices) macros[i] = macros[i].copy(links = macros[i].links.filter { it.tagId != id })
        saveMacros()
        unlock = unlock.copy(links = unlock.links.filter { it.tagId != id }); saveUnlock()
    }
}

class MainActivity : ComponentActivity() {
    lateinit var vm: VM
    var scanCb by mutableStateOf<((String) -> Unit)?>(null)
    var wipe by mutableStateOf(false)
    var secOp by mutableStateOf<SecOp?>(null)

    override fun onCreate(b: Bundle?) {
        super.onCreate(b)
        enableEdgeToEdge()
        vm = VM(this); vm.refresh()
        Thread {
            // остатки скриптов (с PIN), если su когда-то не смог их выполнить
            try { Store.ensureMigrated(this) } catch (_: Exception) {}
            try { filesDir.listFiles { f -> f.name.startsWith("run_") && System.currentTimeMillis() - f.lastModified() > 60_000 }?.forEach { it.delete() } } catch (_: Exception) {}
            val ok = Su.available(); vm.rootOk = ok
            if (ok) {
                Su.grant(this)
                if (Store.lockscreen(this)) { if (Store.lockStatus(this) == "OK") LockCtl.start(this) else LockCtl.restart(this) }
            }
        }.start()
        setContent { AppTheme { App(this) } }
    }

    override fun onResume() { super.onResume(); vm.refresh(); startReader() }
    override fun onPause() {
        super.onPause(); stopScan()
        try { NfcAdapter.getDefaultAdapter(this)?.disableReaderMode(this) } catch (_: Exception) {}
    }

    /** Пока приложение открыто, метки читаем сами (reader mode): никаких диалогов выбора и случайных срабатываний. */
    private fun startReader() {
        val a = NfcAdapter.getDefaultAdapter(this) ?: return
        if (!a.isEnabled) return
        a.enableReaderMode(this, { t -> onTag(t) },
            NfcAdapter.FLAG_READER_NFC_A or NfcAdapter.FLAG_READER_NFC_B or NfcAdapter.FLAG_READER_NFC_F or NfcAdapter.FLAG_READER_NFC_V or
                NfcAdapter.FLAG_READER_NO_PLATFORM_SOUNDS, null)
    }

    private fun onTag(t: android.nfc.Tag) {
        val uid = t.id.joinToString("") { "%02X".format(it) }
        val op = secOp
        if (op != null) {
            val e = Store.tags(this).firstOrNull { it.id == op.tagId }
            val r = when {
                e == null -> SecResult(false, "Метка не найдена")
                e.uid != uid -> SecResult(false, "Это другая метка (UID ${fmtUid(uid)}), нужна ${fmtUid(e.uid)}")
                op.kind == 0 -> Security.write(this, t, e)
                op.kind == 1 -> Security.erase(this, t, e)
                else -> Security.verify(t, e)
            }
            runOnUiThread { secOp = null; vm.refresh(); Toast.makeText(this, r.msg, Toast.LENGTH_LONG).show() }
            return
        }
        if (wipe) { val r = wipeTag(t); runOnUiThread { wipe = false; toast(r) }; return }
        runOnUiThread {
            val cb = scanCb
            if (cb != null) { scanCb = null; cb(uid) } else toast("Метка " + fmtUid(uid))
        }
    }

    fun scan(cb: (String) -> Unit) {
        val a = NfcAdapter.getDefaultAdapter(this)
        if (a == null || !a.isEnabled) { toast("Включите NFC"); return }
        scanCb = cb
    }

    fun stopScan() { scanCb = null; wipe = false; secOp = null }
}

@Composable
fun AppTheme(content: @Composable () -> Unit) {
    val c = LocalContext.current
    MaterialTheme(colorScheme = if (isSystemInDarkTheme()) dynamicDarkColorScheme(c) else dynamicLightColorScheme(c), content = content)
}

@Composable
fun App(a: MainActivity) {
    var tab by remember { mutableIntStateOf(0) }
    val items = listOf("Метки" to Icons.Default.Star, "Экран" to Icons.Default.Lock, "Макросы" to Icons.Default.PlayArrow, "Журнал" to Icons.AutoMirrored.Filled.ListIcon, "Настройки" to Icons.Default.Settings)
    Scaffold(bottomBar = {
        NavigationBar { items.forEachIndexed { i, (t, ic) -> NavigationBarItem(selected = tab == i, onClick = { tab = i }, icon = { Icon(ic, t) }, label = { Text(t) }) } }
    }) { pad ->
        Box(Modifier.padding(pad).fillMaxSize().statusBarsPadding()) {
            when (tab) { 0 -> TagsScreen(a); 1 -> UnlockScreen(a); 2 -> MacrosScreen(a); 3 -> LogScreen(a); else -> SettingsScreen(a) }
        }
    }
    if (a.scanCb != null || a.wipe) AlertDialog(onDismissRequest = { a.stopScan() },
        title = { Text(if (a.wipe) "Очистка метки" else "Поднесите метку") },
        text = { Column(verticalArrangement = Arrangement.spacedBy(12.dp)) { LinearProgressIndicator(Modifier.fillMaxWidth()); Text(if (a.wipe) "Приложите метку: все NDEF-записи (ссылки, пакеты) будут стёрты" else "Приложите NFC-метку к задней панели телефона") } },
        confirmButton = { TextButton({ a.stopScan() }) { Text("Отмена") } })
    a.secOp?.let { op ->
        AlertDialog(onDismissRequest = { a.stopScan() }, title = { Text("Защита метки «${op.name}»") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    LinearProgressIndicator(Modifier.fillMaxWidth())
                    Text(when (op.kind) {
                        0 -> "Приложите метку и не убирайте, пока не появится сообщение. На метку запишется текст-код; остальные данные на ней будут заменены."
                        1 -> "Приложите метку, чтобы стереть данные и снять защиту"
                        else -> "Приложите метку для проверки подлинности"
                    })
                }
            },
            confirmButton = { TextButton({ a.stopScan() }) { Text("Отмена") } })
    }
}

@Composable
fun Title(sub: String) {
    val c = MaterialTheme.colorScheme
    Column(Modifier.padding(top = 12.dp, bottom = 8.dp)) {
        Text("NFC Unlock", style = MaterialTheme.typography.displaySmall.copy(fontWeight = FontWeight.Black, brush = Brush.linearGradient(listOf(c.primary, c.tertiary))))
        Text(sub, color = c.onSurfaceVariant)
    }
}

@Composable
fun UidChip(uid: String) {
    Surface(shape = RoundedCornerShape(8.dp), color = MaterialTheme.colorScheme.surfaceVariant) {
        Text(fmtUid(uid).ifEmpty { "любая метка" }, Modifier.padding(horizontal = 8.dp, vertical = 2.dp), fontFamily = FontFamily.Monospace, fontSize = 13.sp)
    }
}

val mono = TextStyle(fontFamily = FontFamily.Monospace, fontSize = 13.sp)
val pad16 = PaddingValues(16.dp, 8.dp, 16.dp, 96.dp)

/* ───────────── МАКРОСЫ ───────────── */
fun startRecording(a: MainActivity, m: Macro) {
    if (!Settings.canDrawOverlays(a)) {
        a.toast("Разрешите показ поверх других окон")
        a.startActivity(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:" + a.packageName))); return
    }
    val li = if (m.url.isNotBlank()) Intent(a, SiteActivity::class.java).setAction(ACTION_SITE).putExtra("macro", m.id) else a.packageManager.getLaunchIntentForPackage(m.pkg)
    if (li == null) { a.toast("Не удалось запустить ${m.label}"); return }
    a.startForegroundService(Intent(a, RecorderService::class.java).putExtra(RecorderService.EX, m.id))
    a.startActivity(li)
}

@Composable
fun AppPicker(c: Context, onPick: (String, String) -> Unit, onDismiss: () -> Unit) {
    val apps = remember {
        val pm = c.packageManager
        pm.queryIntentActivities(Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER), 0)
            .map { it.activityInfo.packageName to it.loadLabel(pm).toString() }.distinctBy { it.first }.sortedBy { it.second.lowercase() }
    }
    var q by remember { mutableStateOf("") }
    AlertDialog(onDismissRequest = onDismiss, title = { Text("Выбор приложения") },
        text = {
            Column {
                OutlinedTextField(q, { q = it }, singleLine = true, label = { Text("Поиск") }, modifier = Modifier.fillMaxWidth())
                LazyColumn(Modifier.heightIn(max = 380.dp)) {
                    items(apps.filter { it.second.contains(q, true) || it.first.contains(q, true) }) { (p, l) ->
                        Column(Modifier.fillMaxWidth().clickable { onPick(p, l) }.padding(vertical = 8.dp)) {
                            Text(l, fontWeight = FontWeight.Medium)
                            Text(p, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                }
            }
        },
        confirmButton = { TextButton(onDismiss) { Text("Закрыть") } })
}

/* ───────────── ЖУРНАЛ ───────────── */
@Composable
fun LogScreen(a: MainActivity) {
    val vm = a.vm
    val fmt = remember { SimpleDateFormat("dd.MM HH:mm:ss", Locale.getDefault()) }
    LaunchedEffect(Unit) { while (true) { vm.refresh(); delay(2000) } }
    LazyColumn(contentPadding = pad16, verticalArrangement = Arrangement.spacedBy(8.dp)) {
        item { Title("Журнал срабатываний") }
        item { OutlinedButton({ Store.clearLog(a); vm.refresh() }) { Text("Очистить") } }
        if (vm.logs.isEmpty()) item { Text("Пусто", color = MaterialTheme.colorScheme.onSurfaceVariant) }
        items(vm.logs) { (t, m) ->
            Card(Modifier.fillMaxWidth()) {
                Column(Modifier.padding(12.dp)) { Text(m); Text(fmt.format(Date(t)), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
            }
        }
    }
}

/* ───────────── НАСТРОЙКИ ───────────── */
@Composable
fun SwitchRow(title: String, desc: String, v: Boolean, on: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) { Text(title, fontWeight = FontWeight.Medium); Text(desc, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
        Switch(v, on)
    }
}

@Composable
fun SettingsScreen(a: MainActivity) {
    val vm = a.vm
    var vib by remember { mutableStateOf(Store.vibrate(a)) }
    var cd by remember { mutableIntStateOf(Store.cooldown(a)) }
    var dl by remember { mutableIntStateOf(Store.delay(a)) }
    var diag by remember { mutableStateOf<String?>(null) }
    var strict by remember { mutableStateOf(Store.strictTab(a)) }
    val nfc = NfcAdapter.getDefaultAdapter(a)
    LazyColumn(contentPadding = pad16, verticalArrangement = Arrangement.spacedBy(12.dp)) {
        item { Title("Настройки") }
        item {
            Card(Modifier.fillMaxWidth()) {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text("Root: " + when (vm.rootOk) { true -> "✅ есть"; false -> "❌ нет доступа"; null -> "проверка…" })
                    Text("NFC: " + if (nfc == null) "❌ нет модуля" else if (nfc.isEnabled) "✅ включён" else "⚠️ выключен")
                    Text("Overlay: " + if (Settings.canDrawOverlays(a)) "✅" else "⚠️ не выдан (нужен для обучения)")
                    Row {
                        TextButton({ Thread { vm.rootOk = Su.available(); if (vm.rootOk == true) Su.grant(a) }.start(); a.toast("Проверяю root…") }) { Text("Проверить root") }
                        TextButton({ a.startActivity(Intent(Settings.ACTION_NFC_SETTINGS)) }) { Text("Настройки NFC") }
                    }
                }
            }
        }
        item { SwitchRow("Строгая проверка вкладки ярлыка", "Макрос сайта срабатывает, только если браузер показывает вкладку, открытую ярлыком (Custom Tab). Выключите, если ваш браузер не определяется (причина видна в журнале).", strict) { strict = it; Store.setStrictTab(a, it) } }
        item {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton({ diag = "Собираю данные…"; Thread { val t = Diag.collect(a); a.runOnUiThread { diag = t } }.start() }) { Text("Диагностика") }
            }
        }
        item { SwitchRow("Виброотклик", "Короткая вибрация при срабатывании", vib) { vib = it; Store.setVibrate(a, it) } }
        item {
            Column {
                Text("Защита от двойного срабатывания: $cd мс")
                Slider(cd.toFloat(), { cd = it.toInt() }, onValueChangeFinished = { Store.setCooldown(a, cd) }, valueRange = 0f..8000f)
                Text("Задержка перед командами: $dl мс")
                Slider(dl.toFloat(), { dl = it.toInt() }, onValueChangeFinished = { Store.setDelay(a, dl) }, valueRange = 0f..1000f)
            }
        }
        item {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton({
                    val cm = a.getSystemService(ClipboardManager::class.java)
                    val clip = ClipData.newPlainText("nfc", Store.export(a))
                    clip.description.extras = android.os.PersistableBundle().apply { putBoolean(ClipDescription.EXTRA_IS_SENSITIVE, true) }
                    cm.setPrimaryClip(clip)
                    android.os.Handler(android.os.Looper.getMainLooper()).postDelayed({ if (cm.primaryClipDescription?.label?.toString() == "nfc") cm.clearPrimaryClip() }, 30_000)
                    a.toast("Конфиг в буфере на 30 с (внутри PIN из скриптов)")
                }) { Text("Экспорт") }
                OutlinedButton({
                    try {
                        val s = (a.getSystemService(ClipboardManager::class.java)).primaryClip?.getItemAt(0)?.text.toString()
                        Store.import(a, s); vm.refresh(); a.toast("Импортировано")
                    } catch (e: Exception) { a.toast("В буфере нет конфига") }
                }) { Text("Импорт") }
            }
        }
    }
    diag?.let { d ->
        AlertDialog(onDismissRequest = { diag = null }, title = { Text("Диагностика") },
            text = { Column(Modifier.verticalScroll(rememberScrollState())) { Text(d, style = mono.copy(fontSize = 11.sp)) } },
            confirmButton = { TextButton({ (a.getSystemService(ClipboardManager::class.java)).setPrimaryClip(ClipData.newPlainText("diag", d)); a.toast("Скопировано") }) { Text("Копировать") } },
            dismissButton = { TextButton({ diag = null }) { Text("Закрыть") } })
    }
}
