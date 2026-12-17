package com.nfcunlock

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.ServiceInfo
import android.nfc.NfcAdapter
import android.nfc.Tag
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.Process
import java.lang.reflect.InvocationTargetException
import java.lang.reflect.Proxy

/**
 * На заблокированном экране Android НЕ отдаёт метки приложениям (ни через манифест, ни через reader mode):
 * NfcDispatcher при SCREEN_STATE_ON_LOCKED отдаёт тег только NfcUnlockHandler'ам.
 * Поэтому регистрируем свой NfcUnlockHandler (@SystemApi, требует WRITE_SECURE_SETTINGS — выдаём через root).
 * Это же включает опрос NFC на локскрине. Обработчик возвращает false: мы лишь используем метку как триггер.
 */
object LockHandler {
    @Volatile private var proxy: Any? = null

    /** null = успех, иначе текст ошибки. Ошибки, начинающиеся с "HIDDEN", лечатся снятием hidden-API ограничения. */
    fun register(c: Context): String? {
        return try {
            val ad = NfcAdapter.getDefaultAdapter(c) ?: return "в устройстве нет NFC"
            val iface = Class.forName("android.nfc.NfcAdapter\$NfcUnlockHandler")
            val h = proxy ?: Proxy.newProxyInstance(LockHandler::class.java.classLoader, arrayOf(iface)) { p, m, a ->
                when (m.name) {
                    "onUnlockAttempted" -> { try { onTag(c.applicationContext, a?.get(0) as Tag) } catch (_: Throwable) {}; false }
                    "hashCode" -> System.identityHashCode(p)
                    "equals" -> p === a?.get(0)
                    else -> "NfcLockHandler"
                }
            }
            proxy = h
            val mt = NfcAdapter::class.java.getMethod("addNfcUnlockHandler", iface, Array<String>::class.java)
            val techs = arrayOf("android.nfc.tech.NfcA", "android.nfc.tech.NfcB", "android.nfc.tech.NfcF", "android.nfc.tech.NfcV")
            val ok = mt.invoke(ad, h, techs) as Boolean
            if (ok) null else "служба NFC отклонила регистрацию (NFC выключен?)"
        } catch (e: InvocationTargetException) {
            val t = e.targetException
            "${t?.javaClass?.simpleName}: ${t?.message}"
        } catch (e: NoSuchMethodException) {
            "HIDDEN: NfcAdapter.addNfcUnlockHandler недоступен"
        } catch (e: ClassNotFoundException) {
            "HIDDEN: нет класса NfcUnlockHandler"
        } catch (e: Throwable) {
            "${e.javaClass.simpleName}: ${e.message}"
        }
    }

    private fun onTag(c: Context, tag: Tag) {
        val uid = tag.id.joinToString("") { "%02X".format(it) }
        Dispatcher.handle(c, uid, true, tag)
    }
}

object LockCtl {
    fun start(c: Context) { try { c.startForegroundService(Intent(c, LockService::class.java)) } catch (_: Exception) {} }
    fun stop(c: Context) { try { c.stopService(Intent(c, LockService::class.java)) } catch (_: Exception) {} }
    fun restart(c: Context) {
        Thread {
            stop(c)
            Su.sh("pkill -f 'com.nfcunlock:n[f]c'")
            Thread.sleep(400)
            Handler(Looper.getMainLooper()).post { start(c) }
        }.start()
    }
}

/** Резидентный сервис в процессе ":nfc". В простое не потребляет CPU — просто держит зарегистрированный handler. */
class LockService : Service() {
    private val rx = object : BroadcastReceiver() {
        override fun onReceive(c: Context, i: Intent) {
            if (i.getIntExtra(NfcAdapter.EXTRA_ADAPTER_STATE, 0) == NfcAdapter.STATE_ON) Thread { Thread.sleep(1500); reg() }.start()
        }
    }

    override fun onBind(i: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        try { registerReceiver(rx, IntentFilter(NfcAdapter.ACTION_ADAPTER_STATE_CHANGED), Context.RECEIVER_NOT_EXPORTED) } catch (_: Exception) {}
    }

    override fun onStartCommand(i: Intent?, f: Int, s: Int): Int {
        val nm = getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(NotificationChannel("lock", "Экран блокировки", NotificationManager.IMPORTANCE_MIN))
        val pi = PendingIntent.getActivity(this, 0, Intent(this, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE)
        val n = Notification.Builder(this, "lock").setContentTitle("NFC Unlock: ждёт метку").setContentText("Работает на экране блокировки")
            .setSmallIcon(android.R.drawable.ic_lock_idle_lock).setContentIntent(pi).setOngoing(true).build()
        startForeground(2, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE)
        Thread { reg() }.start()
        return START_STICKY
    }

    @Synchronized
    private fun reg() {
        var r = LockHandler.register(this)
        if (r != null && r.contains("Security", true)) {
            Su.sh("pm grant $packageName android.permission.WRITE_SECURE_SETTINGS")
            r = LockHandler.register(this)
        }
        if (r != null && r.startsWith("HIDDEN") && Su.sh("settings get global hidden_api_policy").trim() != "1") {
            // политика действует только на новые процессы: выставляем и перезапускаем процесс (START_STICKY поднимет сервис)
            Su.sh("settings put global hidden_api_policy 1; settings put global hidden_api_policy_p_apps 1; settings put global hidden_api_policy_pre_p_apps 1")
            Process.killProcess(Process.myPid())
            return
        }
        Store.setLockStatus(this, if (r == null) "OK" else "❌ $r")
        Store.log(this, if (r == null) "🔓 Обработчик экрана блокировки зарегистрирован" else "⚠️ Экран блокировки: $r")
    }

    override fun onDestroy() {
        try { unregisterReceiver(rx) } catch (_: Exception) {}
        super.onDestroy()
    }
}

class BootReceiver : BroadcastReceiver() {
    override fun onReceive(c: Context, i: Intent) {
        if (Store.lockscreen(c)) LockCtl.start(c)
    }
}
