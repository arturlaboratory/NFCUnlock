package com.nfcunlock

import android.content.Context
import android.nfc.NdefMessage
import android.nfc.NdefRecord
import android.nfc.Tag
import android.nfc.tech.Ndef
import android.nfc.tech.NdefFormatable
import java.security.MessageDigest
import java.security.SecureRandom

class SecResult(val ok: Boolean, val msg: String)

/**
 * Защита = UID метки + обычный текст на метке (код). Никаких паролей и блокировок: код читается, меняется и стирается
 * любым приложением (NFC Tools). Метка с кодом срабатывает только если и UID, и текст совпали с ожидаемыми.
 * Текст пишется NDEF-записью типа application/vnd.nfcunlock — по нему Android сразу отдаёт метку нашему приложению
 * (без окна «Выбор действия»). Читаются и обычные текстовые записи, записанные другими приложениями.
 */
object Security {
    private const val MIME = "application/vnd.nfcunlock"

    private fun text(r: NdefRecord): String? = when {
        r.tnf == NdefRecord.TNF_WELL_KNOWN && r.type.contentEquals(NdefRecord.RTD_TEXT) -> {
            val p = r.payload
            if (p.isEmpty()) null else {
                val lang = p[0].toInt() and 0x3F
                String(p, 1 + lang, maxOf(0, p.size - 1 - lang), if ((p[0].toInt() and 0x80) != 0) Charsets.UTF_16 else Charsets.UTF_8)
            }
        }
        r.tnf == NdefRecord.TNF_MIME_MEDIA || r.tnf == NdefRecord.TNF_EXTERNAL_TYPE -> String(r.payload, Charsets.UTF_8)
        else -> null
    }

    /** NDEF-сообщение метки: из кэша Android (без обращения к метке) или, если кэша нет, чтением. */
    private fun message(ndef: Ndef): NdefMessage? {
        ndef.cachedNdefMessage?.let { return it }
        ndef.connect()
        try { return ndef.ndefMessage } finally { try { ndef.close() } catch (_: Exception) {} }
    }

    fun verify(tag: Tag, e: NfcTag): SecResult {
        val ndef = Ndef.get(tag) ?: return SecResult(false, "на метке нет текстовых данных (NDEF)")
        return try {
            val texts = message(ndef)?.records?.mapNotNull { text(it)?.trim() } ?: emptyList()
            when {
                texts.isEmpty() -> SecResult(false, "на метке нет кода — метка стёрта или это клон")
                texts.any { MessageDigest.isEqual(it.toByteArray(), e.code.toByteArray()) } -> SecResult(true, "✅ Код на метке совпал")
                else -> SecResult(false, "код на метке не совпал")
            }
        } catch (ex: Exception) { SecResult(false, "не удалось прочитать метку: ${ex.message}") }
    }

    /** Записывает код метки (из настроек метки или случайный) обычным текстом. */
    fun write(c: Context, tag: Tag, e: NfcTag): SecResult {
        val code = e.code.ifEmpty { "NU-" + ByteArray(5).also { SecureRandom().nextBytes(it) }.joinToString("") { "%02X".format(it) } }
        val err = writeNdef(tag, NdefMessage(arrayOf(NdefRecord.createMime(MIME, code.toByteArray(Charsets.UTF_8)))))
        if (err != null) return SecResult(false, err)
        Store.setTagCode(c, e.id, code)
        return SecResult(true, "✅ Код «$code» записан на метку")
    }

    /** Стирает данные на метке (пустое NDEF-сообщение) и убирает код в приложении. */
    fun erase(c: Context, tag: Tag, e: NfcTag): SecResult {
        val err = writeNdef(tag, NdefMessage(arrayOf(NdefRecord(NdefRecord.TNF_EMPTY, null, null, null))))
        if (err != null) return SecResult(false, err)
        Store.setTagCode(c, e.id, "")
        return SecResult(true, "Метка стёрта, защита снята")
    }

    private fun writeNdef(tag: Tag, msg: NdefMessage): String? {
        try {
            val n = Ndef.get(tag)
            if (n != null) {
                n.connect()
                try {
                    if (!n.isWritable) return "Метка защищена от записи"
                    if (n.maxSize < msg.byteArrayLength) return "На метке мало места"
                    n.writeNdefMessage(msg)
                } finally { try { n.close() } catch (_: Exception) {} }
                return null
            }
            val f = NdefFormatable.get(tag) ?: return "Метка не поддерживает NDEF"
            f.connect()
            try { f.format(msg) } finally { try { f.close() } catch (_: Exception) {} }
            return null
        } catch (ex: java.io.IOException) { return "Метка убрана слишком рано — повторите" }
        catch (ex: Exception) { return "Ошибка записи: ${ex.message}" }
    }
}
