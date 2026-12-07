package com.awisogera.votingpostermaker

import android.content.Context
import org.json.JSONArray
import java.util.UUID

/**
 * Persists poster-share reward events locally until the referral API accepts them.
 * The event UUID is also the server idempotency key, so retries cannot double-credit.
 */
object PosterShareRewardQueue {
    private const val PREFS = "poster-share-rewards"
    private const val KEY_PENDING = "pending_event_ids"
    private const val COINS_PER_SHARE = 10

    @Synchronized
    fun enqueue(context: Context): String {
        val id = UUID.randomUUID().toString()
        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val values = read(prefs.getString(KEY_PENDING, null))
        values.put(id)
        prefs.edit().putString(KEY_PENDING, values.toString()).apply()
        return id
    }

    @Synchronized
    fun pendingCoins(context: Context): Int {
        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        return read(prefs.getString(KEY_PENDING, null)).length() * COINS_PER_SHARE
    }

    fun sync(context: Context): ReferralWalletSnapshot? {
        val app = context.applicationContext
        val prefs = app.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val ids = synchronized(this) { read(prefs.getString(KEY_PENDING, null)) }
        var latest: ReferralWalletSnapshot? = null
        for (index in 0 until ids.length()) {
            val id = ids.optString(index).takeIf(String::isNotBlank) ?: continue
            try {
                latest = ReferralApi.rewardPosterShare(app, id)
                synchronized(this) {
                    val current = read(prefs.getString(KEY_PENDING, null))
                    val remaining = JSONArray()
                    for (i in 0 until current.length()) {
                        val candidate = current.optString(i)
                        if (candidate != id) remaining.put(candidate)
                    }
                    prefs.edit().putString(KEY_PENDING, remaining.toString()).apply()
                }
            } catch (_: Exception) {
                // Keep this and later events queued; the next app/network sync retries them.
                break
            }
        }
        return latest
    }

    private fun read(raw: String?): JSONArray = runCatching {
        JSONArray(raw ?: "[]")
    }.getOrElse { JSONArray() }
}
