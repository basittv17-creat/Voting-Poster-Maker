package com.awisogera.votingpostermaker

import android.app.Activity
import android.app.AlertDialog
import android.content.Intent
import android.graphics.Typeface
import android.os.Bundle
import android.view.Gravity
import android.view.View
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import java.util.concurrent.Executors

class ReferralWalletActivity : Activity() {
    private val worker = Executors.newSingleThreadExecutor()
    private lateinit var balanceView: TextView
    private lateinit var codeView: TextView
    private lateinit var linkView: TextView
    private lateinit var statusView: TextView
    private lateinit var shareButton: Button
    private lateinit var refreshButton: Button
    private lateinit var withdrawButton: Button
    private var referralCodeInput: EditText? = null
    private var applyReferralButton: Button? = null
    private var snapshot: ReferralWalletSnapshot? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (BuildConfig.DISTRIBUTION_STORE == "play") {
            finish()
            return
        }
        title = getString(R.string.wallet_title)
        setContentView(buildContent())
        loadWallet()
    }

    private fun buildContent(): View {
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(20), dp(20), dp(20), dp(24))
            setBackgroundColor(0xfffaf8ff.toInt())
        }

        root.addView(TextView(this).apply {
            text = getString(R.string.wallet_title)
            textSize = 24f
            setTextColor(0xff25133c.toInt())
            typeface = Typeface.DEFAULT_BOLD
        })

        root.addView(TextView(this).apply {
            text = getString(R.string.wallet_privacy_note)
            textSize = 13f
            setTextColor(0xff66606f.toInt())
            setPadding(0, dp(8), 0, dp(18))
        })

        val card = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(18), dp(18), dp(18), dp(18))
            background = android.graphics.drawable.GradientDrawable().apply {
                setColor(android.graphics.Color.WHITE)
                cornerRadius = dp(18).toFloat()
                setStroke(dp(1), 0xffe6dff0.toInt())
            }
        }
        card.addView(TextView(this).apply {
            text = getString(R.string.wallet_balance)
            textSize = 14f
            setTextColor(0xff62596f.toInt())
        })
        balanceView = TextView(this).apply {
            text = getString(R.string.wallet_loading)
            textSize = 30f
            typeface = Typeface.DEFAULT_BOLD
            setTextColor(0xff5720a8.toInt())
            setPadding(0, dp(5), 0, dp(16))
        }
        card.addView(balanceView)
        card.addView(TextView(this).apply {
            text = getString(R.string.your_referral_code)
            textSize = 13f
            setTextColor(0xff62596f.toInt())
        })
        codeView = TextView(this).apply {
            text = "—"
            textSize = 22f
            typeface = Typeface.MONOSPACE
            setTextColor(0xff24163a.toInt())
            setPadding(0, dp(6), 0, dp(8))
            setTextIsSelectable(true)
        }
        card.addView(codeView)
        linkView = TextView(this).apply {
            text = getString(R.string.wallet_no_link)
            textSize = 12f
            setTextColor(0xff77707f.toInt())
            setPadding(0, 0, 0, dp(12))
        }
        card.addView(linkView)
        root.addView(card)

        if (BuildConfig.DISTRIBUTION_STORE == "web") {
            root.addView(TextView(this).apply {
                text = getString(R.string.web_referral_instructions)
                textSize = 13f
                setTextColor(0xff62596f.toInt())
                setPadding(0, dp(16), 0, dp(6))
            })
            referralCodeInput = EditText(this).apply {
                hint = getString(R.string.web_referral_code_hint)
                setSingleLine(true)
                setTextColor(0xff24163a.toInt())
                filters = arrayOf(android.text.InputFilter.LengthFilter(12))
                inputType = android.text.InputType.TYPE_CLASS_TEXT or android.text.InputType.TYPE_TEXT_FLAG_CAP_CHARACTERS
            }
            root.addView(referralCodeInput)
            applyReferralButton = Button(this).apply {
                text = getString(R.string.web_referral_apply)
                setOnClickListener { applyReferralCode() }
            }
            root.addView(applyReferralButton)
        }

        statusView = TextView(this).apply {
            textSize = 13f
            setTextColor(0xff62596f.toInt())
            setPadding(0, dp(14), 0, dp(8))
        }
        root.addView(statusView)

        root.addView(TextView(this).apply {
            text = getString(R.string.share_earn_explainer)
            textSize = 14f
            setTextColor(0xff51465f.toInt())
            setPadding(0, dp(18), 0, dp(8))
        })

        shareButton = Button(this).apply {
            text = getString(R.string.share_and_earn)
            isEnabled = false
            setOnClickListener { shareReferralLink() }
        }
        root.addView(shareButton)

        root.addView(TextView(this).apply {
            text = getString(R.string.poster_share_reward_note)
            textSize = 13f
            setTextColor(0xff62596f.toInt())
            setPadding(0, dp(8), 0, dp(12))
        })

        withdrawButton = Button(this).apply {
            text = getString(R.string.withdraw_your_payment)
            isEnabled = false
            setOnClickListener { showWithdrawalInformation() }
        }
        root.addView(withdrawButton)

        refreshButton = Button(this).apply {
            text = getString(R.string.wallet_refresh)
            setOnClickListener { refreshWallet() }
        }
        root.addView(refreshButton)

        return ScrollView(this).apply { addView(root) }
    }

    private fun loadWallet() {
        if (BuildConfig.REFERRAL_API_BASE_URL.isBlank()) {
            statusView.text = getString(R.string.wallet_server_missing)
            balanceView.text = "—"
            refreshButton.isEnabled = false
            return
        }
        statusView.text = getString(R.string.wallet_loading)
        refreshButton.isEnabled = false
        if (BuildConfig.DISTRIBUTION_STORE == "web") {
            worker.execute {
                val result = runCatching {
                    ReferralApi.register(applicationContext, SamsungInstallAttribution("unavailable"))
                }
                runOnUiThread {
                    refreshButton.isEnabled = true
                    result.onSuccess(::showSnapshot).onFailure(::showError)
                }
            }
        } else {
            SamsungInstallReferrer.read(applicationContext) { attribution ->
                worker.execute {
                    val result = runCatching { ReferralApi.register(applicationContext, attribution) }
                    runOnUiThread {
                        refreshButton.isEnabled = true
                        result.onSuccess(::showSnapshot).onFailure(::showError)
                    }
                }
            }
        }
    }

    private fun applyReferralCode() {
        val code = referralCodeInput?.text?.toString()?.trim().orEmpty().uppercase()
        if (code.isBlank()) {
            statusView.text = getString(R.string.web_referral_code_hint)
            return
        }
        applyReferralButton?.isEnabled = false
        worker.execute {
            val result = runCatching { ReferralApi.attribute(applicationContext, code) }
            runOnUiThread {
                applyReferralButton?.isEnabled = true
                result.onSuccess(::showSnapshot).onFailure(::showError)
            }
        }
    }

    private fun refreshWallet() {
        if (BuildConfig.REFERRAL_API_BASE_URL.isBlank()) {
            statusView.text = getString(R.string.wallet_server_missing)
            return
        }
        refreshButton.isEnabled = false
        worker.execute {
            val result = runCatching { ReferralApi.wallet(applicationContext) }
            runOnUiThread {
                refreshButton.isEnabled = true
                result.onSuccess(::showSnapshot).onFailure(::showError)
            }
        }
    }

    private fun showSnapshot(value: ReferralWalletSnapshot) {
        snapshot = value
        balanceView.text = getString(R.string.wallet_coins, value.balance)
        withdrawButton.isEnabled = value.balance >= 10_000
        withdrawButton.text = getString(
            if (value.balance >= 10_000) R.string.withdraw_your_payment
            else R.string.withdraw_locked
        )
        codeView.text = value.referralCode.ifBlank { "—" }
        linkView.text = value.referralUrl ?: getString(R.string.wallet_no_link)
        shareButton.isEnabled = !value.referralUrl.isNullOrBlank()
        statusView.text = when (value.referralStatus) {
            "credited" -> getString(R.string.wallet_referral_credited)
            "pending" -> getString(R.string.wallet_referrer_pending)
            else -> ""
        }
    }

    private fun showWithdrawalInformation() {
        val current = snapshot?.balance ?: 0
        if (current < 10_000) return
        AlertDialog.Builder(this)
            .setTitle(R.string.withdraw_your_payment)
            .setMessage(getString(R.string.withdrawal_process_message, current))
            .setPositiveButton(android.R.string.ok, null)
            .show()
    }

    private fun showError(error: Throwable) {
        val message = when (error) {
            is ReferralServiceNotConfigured -> getString(R.string.wallet_server_missing)
            else -> getString(R.string.wallet_error) + "\n" + (error.message ?: "")
        }
        statusView.text = message
    }

    private fun shareReferralLink() {
        val value = snapshot ?: return
        val link = value.referralUrl ?: return
        val intent = Intent(Intent.ACTION_SEND).apply {
            type = "text/plain"
            putExtra(
                Intent.EXTRA_TEXT,
                getString(
                    if (BuildConfig.DISTRIBUTION_STORE == "web") {
                        R.string.web_wallet_share_message
                    } else {
                        R.string.wallet_share_message
                    },
                    link,
                ),
            )
        }
        startActivity(Intent.createChooser(intent, getString(R.string.wallet_share_chooser)))
    }

    override fun onDestroy() {
        worker.shutdown()
        super.onDestroy()
    }

    private fun dp(value: Int): Int =
        (value * resources.displayMetrics.density + 0.5f).toInt()
}
