package com.awisogera.votingpostermaker

import android.content.Context
import android.provider.Settings
import java.security.MessageDigest
import java.util.UUID

/**
 * Anonymous pseudonymous identity for the website referral edition.
 *
 * There is no email, phone number or password. The installation ID is stored
 * in app-private preferences; deviceKey is a SHA-256 pseudonymous value derived
 * from Android's app-scoped ANDROID_ID to make one device eligible only once.
 *
 * Clearing app data/uninstalling may reset the installation ID. ANDROID_ID is
 * not a hardware serial number and can change after a factory reset or signing
 * key/user changes. Neither value is an unforgeable device attestation.
 */
data class AnonymousInstallIdentity(
    val installationId: String,
    val deviceKey: String,
)

object AnonymousInstallIdentityStore {
    private const val PREFS = "anonymous-referral-profile"
    private const val KEY_INSTALLATION_ID = "installation_id"

    fun adoptCanonicalInstallationId(context: Context, installationId: String) {
        // The server can return an existing wallet ID when app data was cleared
        // but the pseudonymous device key still matches. Keep subsequent wallet
        // reads pointed at that canonical record.
        val canonical = runCatching { UUID.fromString(installationId).toString() }.getOrNull()
            ?: return
        context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .edit().putString(KEY_INSTALLATION_ID, canonical).commit()
    }

    fun get(context: Context): AnonymousInstallIdentity {
        val app = context.applicationContext
        val preferences = app.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val stored = preferences.getString(KEY_INSTALLATION_ID, null)
        val installationId = stored ?: UUID.randomUUID().toString().also { generated ->
            check(preferences.edit().putString(KEY_INSTALLATION_ID, generated).commit()) {
                "Could not persist anonymous installation identity"
            }
        }

        val androidId = Settings.Secure.getString(
            app.contentResolver,
            Settings.Secure.ANDROID_ID,
        ).orEmpty()
        val source = if (androidId.isBlank()) installationId else "vpm-${BuildConfig.DISTRIBUTION_STORE}-v1:$androidId"
        val digest = MessageDigest.getInstance("SHA-256")
            .digest(source.toByteArray(Charsets.UTF_8))
            .joinToString("") { byte -> "%02x".format(byte) }

        return AnonymousInstallIdentity(installationId, digest)
    }
}
