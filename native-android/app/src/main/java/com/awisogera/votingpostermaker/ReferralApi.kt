package com.awisogera.votingpostermaker

import android.content.Context
import org.json.JSONObject
import java.io.BufferedReader
import java.io.InputStreamReader
import java.net.HttpURLConnection
import java.net.URL

data class ReferralWalletSnapshot(
    val installationId: String,
    val referralCode: String,
    val balance: Int,
    val referralUrl: String?,
    val referralStatus: String?,
)

class ReferralServiceNotConfigured : IllegalStateException("Referral API base URL is not configured")

object ReferralApi {
    private const val CONNECT_TIMEOUT_MS = 10_000
    private const val READ_TIMEOUT_MS = 15_000

    fun register(context: Context, attribution: SamsungInstallAttribution): ReferralWalletSnapshot {
        val identity = AnonymousInstallIdentityStore.get(context)
        val body = JSONObject().apply {
            put("installationId", identity.installationId)
            put("deviceKey", identity.deviceKey)
            put("store", BuildConfig.DISTRIBUTION_STORE)
            put("referrerStatus", attribution.status)
            put("rawReferrer", attribution.rawReferrer ?: JSONObject.NULL)
            put("clickTimestampSeconds", attribution.clickTimestampSeconds)
            put("installBeginTimestampSeconds", attribution.installBeginTimestampSeconds)
        }
        val response = request(
            context,
            method = "POST",
            path = "/v1/register",
            body = body,
        )
        val snapshot = parseSnapshot(response)
        AnonymousInstallIdentityStore.adoptCanonicalInstallationId(
            context,
            snapshot.installationId,
        )
        return snapshot
    }

    fun attribute(context: Context, referralCode: String): ReferralWalletSnapshot {
        val identity = AnonymousInstallIdentityStore.get(context)
        val body = JSONObject().apply {
            put("installationId", identity.installationId)
            put("deviceKey", identity.deviceKey)
            put("store", "web")
            put("referralCode", referralCode.trim().uppercase())
        }
        val response = request(context, method = "POST", path = "/v1/attribute", body = body)
        val snapshot = parseSnapshot(response)
        AnonymousInstallIdentityStore.adoptCanonicalInstallationId(context, snapshot.installationId)
        return snapshot
    }

    fun rewardPosterShare(context: Context, eventId: String): ReferralWalletSnapshot {
        val identity = AnonymousInstallIdentityStore.get(context)
        val body = JSONObject().apply {
            put("installationId", identity.installationId)
            put("deviceKey", identity.deviceKey)
            put("store", BuildConfig.DISTRIBUTION_STORE)
            put("eventId", eventId)
        }
        val response = request(context, method = "POST", path = "/v1/poster-share", body = body)
        return parseSnapshot(response)
    }

    fun wallet(context: Context): ReferralWalletSnapshot {
        val identity = AnonymousInstallIdentityStore.get(context)
        val response = request(
            context,
            method = "GET",
            path = "/v1/wallet?installationId=${identity.installationId}",
            body = null,
            deviceKey = identity.deviceKey,
        )
        return parseSnapshot(response)
    }

    private fun request(
        context: Context,
        method: String,
        path: String,
        body: JSONObject?,
        deviceKey: String? = null,
    ): JSONObject {
        if (BuildConfig.REFERRAL_API_BASE_URL.isBlank()) throw ReferralServiceNotConfigured()
        val base = BuildConfig.REFERRAL_API_BASE_URL.trim().trimEnd('/')
        require(base.startsWith("https://")) { "Referral API must use HTTPS" }

        val connection = (URL(base + path).openConnection() as HttpURLConnection).apply {
            requestMethod = method
            connectTimeout = CONNECT_TIMEOUT_MS
            readTimeout = READ_TIMEOUT_MS
            setRequestProperty("Accept", "application/json")
            setRequestProperty("X-App-Store", BuildConfig.DISTRIBUTION_STORE)
            if (deviceKey != null) setRequestProperty("X-Device-Key", deviceKey)
            if (body != null) {
                doOutput = true
                setRequestProperty("Content-Type", "application/json; charset=utf-8")
            }
        }

        try {
            if (body != null) {
                connection.outputStream.use { stream ->
                    stream.write(body.toString().toByteArray(Charsets.UTF_8))
                }
            }
            val status = connection.responseCode
            val stream = if (status in 200..299) connection.inputStream else connection.errorStream
            val text = stream?.use { input ->
                BufferedReader(InputStreamReader(input, Charsets.UTF_8)).use { it.readText() }
            }.orEmpty()
            val json = runCatching { JSONObject(text) }.getOrElse {
                throw IllegalStateException("Referral service returned an invalid response (HTTP $status)")
            }
            if (status !in 200..299 || !json.optBoolean("ok", false)) {
                throw IllegalStateException(json.optString("error").ifBlank {
                    "Referral service request failed (HTTP $status)"
                })
            }
            return json
        } finally {
            connection.disconnect()
        }
    }

    private fun parseSnapshot(json: JSONObject) = ReferralWalletSnapshot(
        installationId = json.optString("installationId"),
        referralCode = json.optString("referralCode"),
        balance = json.optInt("balance", 0).coerceAtLeast(0),
        referralUrl = json.optString("referralUrl").takeIf(String::isNotBlank),
        referralStatus = json.optString("referralStatus").takeIf(String::isNotBlank),
    )
}

object ReferralBootstrap {
    /**
     * Try once per app process, without interrupting poster editing. Registration
     * is idempotent on the server. The backend is optional until it is configured.
     */
    @Volatile private var started = false

    fun start(context: Context) {
        if (BuildConfig.DISTRIBUTION_STORE == "play" ||
            BuildConfig.REFERRAL_API_BASE_URL.isBlank() || started) return
        synchronized(this) {
            if (started) return
            started = true
        }
        if (BuildConfig.DISTRIBUTION_STORE == "web") {
            Thread({
                runCatching {
                    ReferralApi.register(context.applicationContext, SamsungInstallAttribution("unavailable"))
                }.onFailure { started = false }
            }, "referral-registration").start()
        } else {
            SamsungInstallReferrer.read(context.applicationContext) { attribution ->
                Thread({
                    runCatching { ReferralApi.register(context.applicationContext, attribution) }
                        .onFailure { started = false }
                }, "referral-registration").start()
            }
        }
    }
}
