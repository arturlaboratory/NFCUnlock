package com.nfcunlock

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.content.pm.ShortcutInfo
import android.content.pm.ShortcutManager
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Typeface
import android.graphics.drawable.Icon
import android.net.Uri
import android.os.Bundle
import android.widget.Toast
import androidx.browser.customtabs.CustomTabsIntent

const val ACTION_SITE = "com.nfcunlock.OPEN_SITE"

/**
 * Цель ярлыка на рабочем столе. Запоминает «этот сайт открыт через ярлык» и открывает его в браузере как Custom Tab
 * (мини-вид «на технологии Chrome/Firefox»: те же куки и логины, что в браузере, но без переключения на другие вкладки).
 */
class SiteActivity : Activity() {
    override fun onCreate(b: Bundle?) {
        super.onCreate(b)
        val m = Store.macros(this).firstOrNull { it.id == intent.getStringExtra("macro") }
        if (m == null || m.url.isBlank()) {
            Toast.makeText(this, "Макрос удалён или без адреса", Toast.LENGTH_SHORT).show()
        } else {
            Store.setSite(this, m.pkg, m.url)
            try {
                val cti = CustomTabsIntent.Builder().setShowTitle(true).setShareState(CustomTabsIntent.SHARE_STATE_OFF).build()
                cti.intent.setPackage(m.pkg)
                cti.launchUrl(this, Uri.parse(m.url))
            } catch (e: Exception) {
                Toast.makeText(this, "Не удалось открыть: ${e.message}", Toast.LENGTH_LONG).show()
            }
        }
        finish()
    }
}

object Shortcuts {
    /** Предлагает закрепить ярлык макроса на домашнем экране (повторный вызов обновляет уже закреплённый). */
    private fun info(c: Context, m: Macro): ShortcutInfo {
        val label = m.name.ifBlank { m.url }
        val intent = Intent(c, SiteActivity::class.java).setAction(ACTION_SITE).putExtra("macro", m.id)
        return ShortcutInfo.Builder(c, "site_" + m.id).setShortLabel(label).setLongLabel(m.url).setIcon(icon(label)).setIntent(intent).build()
    }

    /** Только по нажатию кнопки «Создать ярлык»: предлагает закрепить ярлык на домашнем экране. */
    fun pin(c: Context, m: Macro): Boolean = try {
        val sm = c.getSystemService(ShortcutManager::class.java)
        sm.isRequestPinShortcutSupported && sm.requestPinShortcut(info(c, m), null)
    } catch (_: Exception) { false }

    /** Тихо обновляет уже созданный ярлык (имя/значок) после редактирования; новых ярлыков не создаёт. */
    fun refresh(c: Context, m: Macro) {
        if (m.url.isBlank()) return
        try { c.getSystemService(ShortcutManager::class.java).updateShortcuts(listOf(info(c, m))) } catch (_: Exception) {}
    }

    private fun icon(label: String): Icon {
        val bmp = Bitmap.createBitmap(216, 216, Bitmap.Config.ARGB_8888)
        val cv = Canvas(bmp)
        cv.drawColor(Color.HSVToColor(floatArrayOf(((label.hashCode() and 0x7FFFFFFF) % 360).toFloat(), 0.55f, 0.75f)))
        val p = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.WHITE; textSize = 100f; textAlign = Paint.Align.CENTER; typeface = Typeface.DEFAULT_BOLD }
        cv.drawText(label.take(1).uppercase(), 108f, 108f - (p.ascent() + p.descent()) / 2, p)
        return Icon.createWithAdaptiveBitmap(bmp)
    }
}
