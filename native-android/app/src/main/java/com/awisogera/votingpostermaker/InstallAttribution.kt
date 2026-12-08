package com.awisogera.votingpostermaker

/**
 * Website distribution has no store-provided install referrer. Referral codes
 * are applied by the user from the Referral Wallet after first launch.
 */
data class InstallAttribution(
    val status: String,
    val rawReferrer: String? = null,
    val clickTimestampSeconds: Long = 0L,
    val installBeginTimestampSeconds: Long = 0L,
    val message: String? = null,
)
