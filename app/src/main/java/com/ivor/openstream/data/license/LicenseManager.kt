package com.ivor.openstream.data.license

import android.content.Context
import android.util.Base64
import org.json.JSONObject
import java.security.KeyFactory
import java.security.Signature
import java.security.spec.X509EncodedKeySpec

/**
 * Offline LunzTV ECDSA license verifier.
 *
 * Token: lunz-<base64url(canonical-json-payload)>.<base64url(ecdsa-signature)>
 * The app contains only the P-256 public key. The private key stays with the issuer.
 */
object LicenseManager {
    private const val PREFS = "lunztv_license"
    private const val KEY_TOKEN = "signed_token"
    private const val PREFIX = "lunz-"

    enum class Status { VALID_MONTHLY, VALID_PERMANENT, EXPIRED, INVALID, NOT_ACTIVATED }

    data class LicenseInfo(
        val status: Status,
        val type: String? = null,
        val daysRemaining: Long = 0,
        val licenseId: String? = null
    )

    fun status(context: Context): Status {
        val token = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .getString(KEY_TOKEN, null) ?: return Status.NOT_ACTIVATED
        return verify(token).status
    }

    fun activate(context: Context, token: String): Status {
        val normalized = token.trim()
        val result = verify(normalized)
        if (result.status == Status.VALID_MONTHLY ||
            result.status == Status.VALID_PERMANENT
        ) {
            context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
                .edit().putString(KEY_TOKEN, normalized).apply()
        }
        return result.status
    }

    /** Returns the validated license metadata, including remaining whole days. */
    fun info(context: Context): LicenseInfo {
        val token = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .getString(KEY_TOKEN, null) ?: return LicenseInfo(Status.NOT_ACTIVATED)
        return verify(token)
    }

    /** Also available to the activation screen before storing a token. */
    fun inspect(token: String): LicenseInfo = verify(token.trim())

    private fun verify(token: String): LicenseInfo {
        return try {
            if (!token.startsWith(PREFIX)) return LicenseInfo(Status.INVALID)

            val parts = token.removePrefix(PREFIX).split(".")
            if (parts.size != 2 || parts.any { it.isBlank() }) {
                return LicenseInfo(Status.INVALID)
            }

            val payloadBytes = Base64.decode(
                parts[0],
                Base64.URL_SAFE or Base64.NO_WRAP or Base64.NO_PADDING
            )
            val signatureBytes = Base64.decode(
                parts[1],
                Base64.URL_SAFE or Base64.NO_WRAP or Base64.NO_PADDING
            )

            val publicKeyBytes = Base64.decode(LicenseKeys.PUBLIC_KEY_B64, Base64.DEFAULT)
            val publicKey = KeyFactory.getInstance("EC")
                .generatePublic(X509EncodedKeySpec(publicKeyBytes))

            val verifier = Signature.getInstance("SHA256withECDSA")
            verifier.initVerify(publicKey)
            verifier.update(payloadBytes)
            if (!verifier.verify(signatureBytes)) return LicenseInfo(Status.INVALID)

            val payload = JSONObject(String(payloadBytes, Charsets.UTF_8))
            if (payload.getInt("version") != 1) return LicenseInfo(Status.INVALID)

            val type = payload.getString("type")
            val expiry = payload.getLong("expires")
            val id = payload.getString("id")

            if (id.isBlank() || id.any { it.isWhitespace() }) {
                return LicenseInfo(Status.INVALID)
            }

            when (type) {
                "PERMANENT" -> {
                    if (expiry != 0L) return LicenseInfo(Status.INVALID)
                    LicenseInfo(Status.VALID_PERMANENT, type, Long.MAX_VALUE, id)
                }
                "MONTHLY" -> {
                    if (expiry <= 0L) return LicenseInfo(Status.INVALID)
                    val remainingMs = expiry - System.currentTimeMillis()
                    if (remainingMs <= 0L) {
                        LicenseInfo(Status.EXPIRED, type, 0L, id)
                    } else {
                        val days = (remainingMs + 86_399_999L) / 86_400_000L
                        LicenseInfo(Status.VALID_MONTHLY, type, days, id)
                    }
                }
                else -> LicenseInfo(Status.INVALID)
            }
        } catch (_: Exception) {
            LicenseInfo(Status.INVALID)
        }
    }
}
