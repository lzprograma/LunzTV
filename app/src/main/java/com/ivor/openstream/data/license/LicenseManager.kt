package com.ivor.openstream.data.license

import android.content.Context
import android.util.Base64
import java.security.KeyFactory
import java.security.Signature
import java.security.spec.X509EncodedKeySpec

/**
 * Offline LunzTV license verifier.
 *
 * Token format: base64url(payload).base64url(signature)
 * Signed payload: LUNZTV|1|MONTHLY|<expiryEpochMillis>|<licenseId>
 *             or: LUNZTV|1|PERMANENT|0|<licenseId>
 *
 * Only the public key is shipped in the app. Keep the matching private key offline.
 */
object LicenseManager {
    private const val PREFS = "lunztv_license"
    private const val KEY_TOKEN = "signed_token"
    private const val PUBLIC_KEY_B64 = "MIIBIjANBgkqhkiG9w0BAQEFAAOCAQ8AMIIBCgKCAQEAvsB6oD4q9L8pxG8zyQwtWOT8EAc9xJxbH+7IkAm5ejIA7P05vbnOb+Lt03fTQwbsdXCexSvSpVH6PlUR0BhcQ5XKXhZTy2dpeliOGQUVtoqxjR4NXxHohqu///BYp2IoQmb3wencIoqkIqgHW07hiPk8ccTJoGk1DPYSVnApeeOgGGg6YHTX0iG9Fs1XaE7z3G1ZmAOK+YmIY07DWA1JkXQEzzxZdHmbz99WBrBf1tcJuJgMhzlnw6S+yEM7IPVZBgfV2C6fWbRhVXAIz2LSW2rjLM85O04XkB7LSsaAdbIKBbXZTuPIdBUBevbDUm4X3biL3QBLg+rURdrTsI6eLwIDAQAB"
    private const val PRODUCT = "LUNZTV"
    private const val VERSION = "1"

    enum class Status { VALID_MONTHLY, VALID_PERMANENT, EXPIRED, INVALID, NOT_ACTIVATED }

    fun status(context: Context): Status {
        val token = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .getString(KEY_TOKEN, null) ?: return Status.NOT_ACTIVATED
        return verify(token)
    }

    fun activate(context: Context, token: String): Status {
        val result = verify(token.trim())
        if (result == Status.VALID_MONTHLY || result == Status.VALID_PERMANENT) {
            context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
                .edit().putString(KEY_TOKEN, token.trim()).apply()
        }
        return result
    }

    private fun verify(token: String): Status {
        return try {
            val parts = token.split(".")
            if (parts.size != 2) return Status.INVALID
            val decoder = Base64.getUrlDecoder()
            val payloadBytes = decoder.decode(parts[0])
            val signatureBytes = decoder.decode(parts[1])
            val payload = payloadBytes.toString(Charsets.UTF_8)
            val fields = payload.split("|")
            if (fields.size != 5 || fields[0] != PRODUCT || fields[1] != VERSION) {
                return Status.INVALID
            }

            val publicKeyBytes = Base64.decode(PUBLIC_KEY_B64, Base64.DEFAULT)
            val publicKey = KeyFactory.getInstance("RSA")
                .generatePublic(X509EncodedKeySpec(publicKeyBytes))
            val verifier = Signature.getInstance("SHA256withRSA")
            verifier.initVerify(publicKey)
            verifier.update(payloadBytes)
            if (!verifier.verify(signatureBytes)) return Status.INVALID

            when (fields[2]) {
                "PERMANENT" -> if (fields[3] == "0") Status.VALID_PERMANENT else Status.INVALID
                "MONTHLY" -> {
                    val expiry = fields[3].toLongOrNull() ?: return Status.INVALID
                    if (expiry <= 0L) return Status.INVALID
                    if (System.currentTimeMillis() < expiry) Status.VALID_MONTHLY else Status.EXPIRED
                }
                else -> Status.INVALID
            }
        } catch (_: Exception) {
            Status.INVALID
        }
    }
}
