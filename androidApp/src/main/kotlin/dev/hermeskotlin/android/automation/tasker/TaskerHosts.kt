package dev.hermeskotlin.android.automation.tasker

import android.content.Context
import android.content.pm.PackageManager
import android.content.pm.Signature
import android.os.Build
import java.security.MessageDigest
import java.security.SecureRandom

/**
 * Which automation apps (Tasker, or another Locale-plugin host) may run prompts through Herald's Tasker action (after
 * l3ad3r1's Hermes-Agent-Android TaskerHostAuthority).
 *
 * A broadcast carries no sender, so the fire receiver can't check who fired it. Who's asking is known only when the
 * host opens the action's settings ([TaskerConfigActivity], started for a result, so its caller is known): there the user
 * approves the host, and Herald keeps its package and the SHA-256 of its signing certificate and makes a random token
 * that goes into the action's settings the host stores. A fire counts only with a live token, from a host still signed
 * as approved: another app can't fire it blind, and one reinstalled under the same name by another signer has to be
 * approved again. Approving again makes a new token, so actions set up under the old one stop working.
 */
class TaskerHosts(
    context: Context,
    /** The SHA-256 of a package's signing certificate, or null when it isn't installed; overridable in tests. */
    private val certificateOf: (String) -> String? = { signingCertificate(context, it) },
) {
    private val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    /** Approves [packageName] and returns the token its fires must carry; null when it isn't installed. */
    fun approve(packageName: String): String? {
        val certificate = certificateOf(packageName) ?: return null
        val token = ByteArray(TOKEN_BYTES).also(random::nextBytes).joinToString("") { "%02x".format(it) }
        prefs.edit()
            .putString(CERT + packageName, certificate)
            .putString(TOKEN + packageName, token)
            .apply()
        return token
    }

    /** Whether [packageName] is approved and still signed as it was then. */
    fun isApproved(packageName: String): Boolean {
        val approved = prefs.getString(CERT + packageName, null) ?: return false
        return approved == certificateOf(packageName)
    }

    /** The live token of approved [packageName], or null. */
    fun tokenFor(packageName: String): String? = if (isApproved(packageName)) prefs.getString(TOKEN + packageName, null) else null

    /** The approved host [token] was made for, checked again against its certificate; null for any other token. */
    fun hostForToken(token: String?): String? {
        if (token.isNullOrBlank()) return null
        val owner = prefs.all.entries.firstOrNull { (key, value) -> key.startsWith(TOKEN) && value == token }?.key?.removePrefix(TOKEN)
            ?: return null
        return owner.takeIf(::isApproved)
    }

    /** Forgets every approval: the switch went off, so turning it on again asks again. */
    fun forgetAll() {
        if (prefs.all.isNotEmpty()) prefs.edit().clear().apply()
    }

    companion object {
        private const val PREFS = "automation_tasker_hosts"
        private const val CERT = "cert:"
        private const val TOKEN = "token:"
        private const val TOKEN_BYTES = 32
        private val random = SecureRandom()

        /** The SHA-256 of [packageName]'s signing certificate (its current one, after a rotation), or null. */
        fun signingCertificate(context: Context, packageName: String): String? = try {
            val chosen: List<Signature>? = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                val signing = context.packageManager.getPackageInfo(packageName, PackageManager.GET_SIGNING_CERTIFICATES).signingInfo
                when {
                    signing == null -> null
                    // With several signers, all of them; after a key rotation, the newest.
                    signing.hasMultipleSigners() -> signing.apkContentsSigners?.toList()
                    else -> signing.signingCertificateHistory?.lastOrNull()?.let(::listOf)
                }
            } else {
                @Suppress("DEPRECATION")
                context.packageManager.getPackageInfo(packageName, PackageManager.GET_SIGNATURES).signatures?.toList()
            }
            chosen?.takeIf { it.isNotEmpty() }?.joinToString(",") { cert ->
                MessageDigest.getInstance("SHA-256").digest(cert.toByteArray()).joinToString("") { "%02x".format(it) }
            }
        } catch (_: Exception) {
            null
        }
    }
}
