package com.nfcunlock

import android.app.Activity
import android.nfc.NfcAdapter
import android.os.Bundle

/**
 * Невидимая активность для РАЗБЛОКИРОВАННОГО телефона. Сначала закрывается (чтобы вернуть фокус приложению,
 * которое было на экране), и только потом в фоновом потоке проверяется защита и выполняется правило.
 */
class TagActivity : Activity() {
    override fun onCreate(b: Bundle?) {
        super.onCreate(b)
        val app = applicationContext
        val tag: android.nfc.Tag? = try { intent.getParcelableExtra(NfcAdapter.EXTRA_TAG, android.nfc.Tag::class.java) } catch (_: Exception) { null }
        val uid: String? = (tag?.id ?: intent.getByteArrayExtra(NfcAdapter.EXTRA_ID))?.joinToString("") { "%02X".format(it) }
        finish()
        if (uid != null) Thread { try { Dispatcher.handle(app, uid, null, tag) } catch (_: Throwable) {} }.start()
    }
}
