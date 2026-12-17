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

/* ───────────── ПРИВЯЗКА МЕТОК (общий выбор: несколько меток + галочка «требовать код») ───────────── */
@Composable
fun TagPicker(a: MainActivity, links: List<Link>, onChange: (List<Link>) -> Unit) {
    val tags = a.vm.tags
    if (tags.isEmpty()) Text("Сначала добавьте метки на вкладке «Метки».", color = MaterialTheme.colorScheme.onSurfaceVariant)
    tags.forEach { t ->
        val l = links.firstOrNull { it.tagId == t.id }
        Column(Modifier.fillMaxWidth()) {
            Row(Modifier.fillMaxWidth().clickable { onChange(if (l == null) links + Link(t.id) else links - l) }, verticalAlignment = Alignment.CenterVertically) {
                Checkbox(l != null, null)
                Spacer(Modifier.width(8.dp))
                Column(Modifier.weight(1f).padding(vertical = 6.dp)) { Text(t.name, fontWeight = FontWeight.Medium); UidChip(t.uid) }
            }
            if (l != null) {
                Row(Modifier.padding(start = 32.dp).clickable { onChange(links.map { if (it.tagId == t.id) it.copy(req = !it.req) else it }) }, verticalAlignment = Alignment.CenterVertically) {
                    Checkbox(l.req, null)
                    Spacer(Modifier.width(8.dp))
                    Text("🛡 Требовать код на метке", style = MaterialTheme.typography.bodyMedium)
                }
                if (l.req && t.code.isEmpty()) Text("⚠ У метки не задан код — она не сработает. Задайте код на вкладке «Метки».", Modifier.padding(start = 32.dp), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
            }
        }
    }
}

/* ───────────── МЕТКИ ───────────── */
@Composable
fun TagsScreen(a: MainActivity) {
    val vm = a.vm
    var edit by remember { mutableStateOf<NfcTag?>(null) }
    Box(Modifier.fillMaxSize()) {
        LazyColumn(contentPadding = pad16, verticalArrangement = Arrangement.spacedBy(12.dp)) {
            item { Title("Метки и коды") }
            vm.unknown?.let { u ->
                item {
                    Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.tertiaryContainer)) {
                        Row(Modifier.padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
                            Column(Modifier.weight(1f)) { Text("Неизвестная метка", fontWeight = FontWeight.Bold); UidChip(u) }
                            Button({ edit = NfcTag(name = "Новая метка", uid = u) }) { Text("Добавить") }
                        }
                    }
                }
            }
            item {
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text("Здесь только список меток и их коды. К разблокировке и макросам метки привязываются на соседних вкладках.", color = MaterialTheme.colorScheme.onSurfaceVariant)
                    OutlinedButton({ a.wipe = true }) { Text("Очистить метку (убрать окно «Выбор действия»)") }
                }
            }
            if (vm.tags.isEmpty()) item { Text("Меток пока нет. Нажмите «+ Метка» и поднесите её к телефону.", color = MaterialTheme.colorScheme.onSurfaceVariant) }
            items(vm.tags, key = { it.id }) { t ->
                ElevatedCard(Modifier.fillMaxWidth()) {
                    Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text(t.name, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                        UidChip(t.uid)
                        if (t.code.isNotEmpty()) Text("🛡 Код: ${t.code}", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.primary)
                        else Text("Без кода", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        Row {
                            TextButton({ edit = t }) { Text("Изменить") }
                            TextButton({ vm.deleteTag(t.id) }) { Text("Удалить") }
                        }
                        Row {
                            TextButton({ a.secOp = SecOp(0, t.id, t.name) }) { Text(if (t.code.isEmpty()) "🛡 Создать код" else "🛡 Записать код") }
                            if (t.code.isNotEmpty()) {
                                TextButton({ a.secOp = SecOp(2, t.id, t.name) }) { Text("Проверить") }
                                TextButton({ a.secOp = SecOp(1, t.id, t.name) }) { Text("Стереть") }
                            }
                        }
                    }
                }
            }
        }
        ExtendedFloatingActionButton(
            onClick = { edit = NfcTag(name = "", uid = "") },
            modifier = Modifier.align(Alignment.BottomEnd).padding(16.dp),
            icon = { Icon(Icons.Default.Add, null) },
            text = { Text("Метка") }
        )
    }
    edit?.let { t ->
        TagDialog(a, t, { edit = null }) { n ->
            val i = vm.tags.indexOfFirst { it.id == n.id }
            if (i >= 0) vm.tags[i] = n else vm.tags.add(n)
            vm.saveTags()
            if (vm.unknown == n.uid) { vm.unknown = null; Store.setUnknown(a, null) }
            edit = null
        }
    }
}

@Composable
fun TagDialog(a: MainActivity, t: NfcTag, onDismiss: () -> Unit, onSave: (NfcTag) -> Unit) {
    var name by remember { mutableStateOf(t.name) }
    var uid by remember { mutableStateOf(fmtUid(t.uid)) }
    var code by remember { mutableStateOf(t.code) }
    AlertDialog(onDismissRequest = onDismiss, title = { Text("Метка") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedTextField(name, { name = it }, label = { Text("Название") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                Row(verticalAlignment = Alignment.CenterVertically) {
                    OutlinedTextField(uid, { uid = it }, label = { Text("UID (hex)") }, singleLine = true, modifier = Modifier.weight(1f))
                    Spacer(Modifier.width(8.dp))
                    FilledTonalButton({ a.scan { uid = fmtUid(it) } }) { Text("Скан") }
                }
                OutlinedTextField(code, { code = it }, label = { Text("Код — текст на метке (пусто = без кода)") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                Text("Код можно ввести вручную. Чтобы записать его на саму метку, нажмите «Записать код» в карточке метки.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        },
        confirmButton = { TextButton({ onSave(t.copy(name = name.ifBlank { "Метка" }, uid = normUid(uid), code = code.trim())) }, enabled = normUid(uid).length >= 4) { Text("Сохранить") } },
        dismissButton = { TextButton(onDismiss) { Text("Отмена") } })
}

/* ───────────── РАЗБЛОКИРОВКА ЭКРАНА ───────────── */
@Composable
fun UnlockScreen(a: MainActivity) {
    val vm = a.vm
    val u = vm.unlock
    var ls by remember { mutableStateOf(Store.lockscreen(a)) }
    var st by remember { mutableStateOf(Store.lockStatus(a)) }
    var script by remember(u.script) { mutableStateOf(u.script) }
    LaunchedEffect(Unit) { while (true) { st = Store.lockStatus(a); delay(1500) } }
    fun upd(n: Unlock) { vm.unlock = n; vm.saveUnlock() }
    LazyColumn(contentPadding = pad16, verticalArrangement = Arrangement.spacedBy(12.dp)) {
        item { Title("Разблокировка экрана") }
        item {
            Card(Modifier.fillMaxWidth()) {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("Обработчик: " + if (!ls) "выключен" else if (st == "OK") "✅ активен" else st)
                    SwitchRow("Читать метки на экране блокировки", "Включите экран кнопкой питания и поднесите метку. Android отдаёт метки на локскрине только специальному обработчику — приложение держит его в фоне. Если не срабатывает — выключите в настройках NFC «Требовать разблокировку».", ls) {
                        ls = it; Store.setLockscreen(a, it)
                        if (it) Thread { Su.grant(a); LockCtl.restart(a) }.start() else { LockCtl.stop(a); Store.setLockStatus(a, "выключено") }
                    }
                    OutlinedButton({ Thread { Su.grant(a); LockCtl.restart(a) }.start(); a.toast("Перезапуск сервиса…") }, enabled = ls) { Text("Перезапустить сервис") }
                }
            }
        }
        item { SwitchRow("Правило разблокировки включено", "Выполнять команды ниже, когда приложена одна из выбранных меток", u.enabled) { upd(u.copy(enabled = it)) } }
        item {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text("Когда выполнять:", fontWeight = FontWeight.Medium)
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    listOf("Всегда", "Заблок.", "Разблок.").forEachIndexed { i, s -> FilterChip(u.cond == i, { upd(u.copy(cond = i)) }, { Text(s) }) }
                }
            }
        }
        item {
            Card(Modifier.fillMaxWidth()) {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text("Метки разблокировки", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                    Text("Отметьте одну или несколько меток. Галочка «Требовать код» — сработает только метка с верным кодом.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    TagPicker(a, u.links) { upd(u.copy(links = it)) }
                }
            }
        }
        item {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(script, { script = it }, label = { Text("Команды разблокировки (su)") }, minLines = 5, textStyle = mono, modifier = Modifier.fillMaxWidth())
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button({ upd(u.copy(script = script)); a.toast("Сохранено") }, enabled = script != u.script) { Text("Сохранить") }
                    TextButton({ Su.runScript(a, script, 1500); a.toast("Запуск через 1.5 с") }) { Text("Тест") }
                }
            }
        }
    }
}

/* ───────────── МАКРОСЫ ───────────── */
@Composable
fun MacrosScreen(a: MainActivity) {
    val vm = a.vm
    var edit by remember { mutableStateOf<Macro?>(null) }
    Box(Modifier.fillMaxSize()) {
        LazyColumn(contentPadding = pad16, verticalArrangement = Arrangement.spacedBy(12.dp)) {
            item { Title("Макросы для приложений") }
            item { Text("Если приложение открыто и вы приложили одну из выбранных меток — выполнится записанная последовательность касаний. Ярлык сайта создаётся отдельной кнопкой «📌 Создать ярлык».", color = MaterialTheme.colorScheme.onSurfaceVariant) }
            items(vm.macros, key = { it.id }) { m ->
                val n = m.script.lines().count { it.startsWith("input") }
                val names = m.links.mapNotNull { l -> vm.tags.firstOrNull { it.id == l.tagId }?.let { it.name + if (l.req) " 🛡" else "" } }
                ElevatedCard(Modifier.fillMaxWidth()) {
                    Column(Modifier.padding(16.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                Text(m.name, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                                Text("${m.label} · ${m.pkg}", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                if (m.url.isNotBlank()) Text("🌐 ${m.url}", style = MaterialTheme.typography.bodySmall)
                                Text("Метки: " + (if (m.links.isEmpty()) "любая" else if (names.isEmpty()) "⚠ метки удалены" else names.joinToString(", ")), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.primary)
                                Text(if (n == 0) "не обучен" else "действий: $n · ×${"%.2f".format(m.speed)}", style = MaterialTheme.typography.bodySmall)
                            }
                            Switch(m.enabled, { v -> val i = vm.macros.indexOfFirst { it.id == m.id }; if (i >= 0) { vm.macros[i] = m.copy(enabled = v); vm.saveMacros() } })
                        }
                        Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                            FilledTonalButton({ startRecording(a, m) }) { Text("● Обучение") }
                            TextButton({ Su.runScript(a, scaleSleep(m.script, m.speed), 3000); a.toast("Откройте приложение, запуск через 3 с") }) { Text("Тест") }
                        }
                        Row {
                            TextButton({ edit = m }) { Text("Изменить") }
                            TextButton({ vm.macros.removeAll { it.id == m.id }; vm.saveMacros() }) { Text("Удалить") }
                        }
                        if (m.url.isNotBlank()) TextButton({ a.toast(if (Shortcuts.pin(a, m)) "Подтвердите добавление ярлыка" else "Лаунчер не поддерживает ярлыки") }) { Text("📌 Создать ярлык") }
                    }
                }
            }
        }
        ExtendedFloatingActionButton(
            onClick = { edit = Macro(name = "", pkg = "", label = "") },
            modifier = Modifier.align(Alignment.BottomEnd).padding(16.dp),
            icon = { Icon(Icons.Default.Add, null) },
            text = { Text("Макрос") }
        )
    }
    edit?.let { m ->
        MacroDialog(a, m, { edit = null }) { n ->
            val i = vm.macros.indexOfFirst { it.id == n.id }
            if (i >= 0) vm.macros[i] = n else vm.macros.add(n)
            vm.saveMacros(); Shortcuts.refresh(a, n); edit = null
        }
    }
}

@Composable
fun MacroDialog(a: MainActivity, m: Macro, onDismiss: () -> Unit, onSave: (Macro) -> Unit) {
    var name by remember { mutableStateOf(m.name) }
    var pkg by remember { mutableStateOf(m.pkg) }
    var label by remember { mutableStateOf(m.label) }
    var links by remember { mutableStateOf(m.links) }
    var url by remember { mutableStateOf(m.url) }
    var isBrowser by remember { mutableStateOf(m.url.isNotBlank()) }
    var speed by remember { mutableFloatStateOf(m.speed) }
    var script by remember { mutableStateOf(m.script) }
    var pick by remember { mutableStateOf(false) }
    AlertDialog(onDismissRequest = onDismiss, title = { Text("Макрос") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedTextField(name, { name = it }, label = { Text(if (isBrowser) "Имя ярлыка" else "Название") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                Row(verticalAlignment = Alignment.CenterVertically) { Text("🌐 Ярлык браузера (макрос по сайту)", Modifier.weight(1f)); Switch(isBrowser, { isBrowser = it }) }
                OutlinedButton({ pick = true }, Modifier.fillMaxWidth()) { Text(if (pkg.isEmpty()) (if (isBrowser) "Выбрать браузер" else "Выбрать приложение") else "$label ($pkg)", maxLines = 1) }
                if (isBrowser) OutlinedTextField(url, { url = it }, label = { Text("Адрес сайта") }, placeholder = { Text("https://example.com") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                Text("Метки для запуска", fontWeight = FontWeight.Medium)
                Text("Можно выбрать несколько. Если ни одна не выбрана — сработает любая метка.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                TagPicker(a, links) { links = it }
                Text("Множитель пауз: ${"%.2f".format(speed)}× (меньше = быстрее)")
                Slider(speed, { speed = it }, valueRange = 0.2f..2f)
                OutlinedTextField(script, { script = it }, label = { Text("Действия (заполняются обучением)") }, minLines = 5, textStyle = mono, modifier = Modifier.fillMaxWidth())
            }
        },
        confirmButton = { TextButton({ onSave(m.copy(name = name.ifBlank { label }, pkg = pkg, label = label, links = links, speed = speed, script = script, url = if (isBrowser) normUrl(url) else "")) }, enabled = pkg.isNotEmpty() && (!isBrowser || url.isNotBlank())) { Text("Сохранить") } },
        dismissButton = { TextButton(onDismiss) { Text("Отмена") } })
    if (pick) AppPicker(a, { p, l -> pkg = p; label = l; if (name.isBlank()) name = l; pick = false }, { pick = false })
}
