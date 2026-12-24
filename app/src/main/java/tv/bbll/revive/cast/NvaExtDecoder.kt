package tv.bbll.revive.cast

import android.util.Base64
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.util.zip.Inflater
import javax.crypto.Cipher
import javax.crypto.spec.IvParameterSpec
import javax.crypto.spec.SecretKeySpec

/**
 * Decodes Bilibili's encrypted `_nva_ext_` payload carried in DLNA SetAVTransportURI
 * (`<upnp:longDescription>` or query parameter):
 *
 *   base64url -> AES/CBC/PKCS7Padding (key = iv = "1pzhA828t4i.6Oq@") -> raw deflate -> UTF-8 JSON
 */
object NvaExtDecoder {

    private const val DEFAULT_KEY = "1pzhA828t4i.6Oq@"

    fun decode(input: String?, fallbackTitle: String = ""): CastPlayRequest? {
        if (input.isNullOrBlank()) return null
        return try {
            val payload = extractPayload(input)
            if (payload.isBlank()) return null

            val normalized = payload.replace('-', '+').replace('_', '/')
            val padded = normalized + "=".repeat((4 - normalized.length % 4) % 4)
            val encrypted = Base64.decode(padded, Base64.DEFAULT)

            val keyBytes = DEFAULT_KEY.toByteArray(Charsets.UTF_8)
            val cipher = Cipher.getInstance("AES/CBC/PKCS7Padding")
            cipher.init(Cipher.DECRYPT_MODE, SecretKeySpec(keyBytes, "AES"), IvParameterSpec(keyBytes))
            val compressed = cipher.doFinal(encrypted)

            val jsonStr = String(inflateRaw(compressed), Charsets.UTF_8)
            CastDebugLog.log("NVA-DEC", "解密 _nva_ext_ 成功: $jsonStr")

            val obj = JSONObject(jsonStr)
            val aid = obj.optLong("aid", 0L)
            val cid = obj.optLong("cid", 0L)
            val bvid = obj.optString("bvid", "").trim()
            val epId = obj.optLong("eid", 0L).takeIf { it > 0L } ?: obj.optLong("ep_id", 0L)
            val seasonId = obj.optLong("sid", 0L).takeIf { it > 0L } ?: obj.optLong("season_id", 0L)
            val roomId = obj.optLong("roomId", 0L).takeIf { it > 0L } ?: obj.optLong("room_id", 0L)
            val contentType = obj.optInt("ct", 0)
            val qn = obj.optInt("userDesireQn", 0).takeIf { it > 0 } ?: obj.optInt("qn", 0).takeIf { it > 0 }
            val startPos = obj.optLong("startPos", 0L).takeIf { it > 0L } ?: obj.optLong("progress", 0L)
            val title = obj.optString("title", "").trim().ifEmpty { fallbackTitle }

            CastPlayRequest(
                aid = aid,
                bvid = bvid,
                cid = cid,
                epId = epId,
                seasonId = seasonId,
                roomId = roomId,
                contentType = contentType,
                title = title,
                startPosSec = if (startPos > 86400L * 10) startPos / 1000L else startPos,
                quality = qn,
                rawJson = jsonStr
            )
        } catch (t: Throwable) {
            CastDebugLog.log("ERR", "解密 _nva_ext_ 失败: ${t.javaClass.simpleName}: ${t.message}")
            null
        }
    }

    private fun extractPayload(input: String): String {
        var s = input.trim()
        val marker = "_nva_ext_="
        val at = s.indexOf(marker)
        if (at >= 0) {
            s = s.substring(at + marker.length)
            val amp = s.indexOf('&')
            if (amp >= 0) s = s.substring(0, amp)
        }
        return s.trim().trim('"', '\'', ' ')
    }

    private fun inflateRaw(data: ByteArray): ByteArray {
        val inflater = Inflater(true)
        inflater.setInput(data)
        val out = ByteArrayOutputStream(data.size * 2)
        val buf = ByteArray(4096)
        try {
            while (!inflater.finished()) {
                val n = inflater.inflate(buf)
                if (n == 0) {
                    if (inflater.needsInput() || inflater.needsDictionary()) break
                }
                out.write(buf, 0, n)
            }
        } finally {
            inflater.end()
        }
        return out.toByteArray()
    }
}
