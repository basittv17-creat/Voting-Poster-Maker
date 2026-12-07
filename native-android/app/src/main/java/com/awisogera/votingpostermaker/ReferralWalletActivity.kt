package com.awisogera.votingpostermaker

import android.app.Activity
import android.app.AlertDialog
import android.content.Intent
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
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
    private lateinit var withdrawalHintView: TextView
    private var referralCodeInput: EditText? = null
    private var applyReferralButton: Button? = null
    private var snapshot: ReferralWalletSnapshot? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (BuildConfig.DISTRIBUTION_STORE == "play") {
            finish()
            return
        }
        title = getString(R.string.coin_palace_title)
        setContentView(buildContent())
        loadWallet()
    }

    private fun buildContent(): View {
        val page = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16), dp(12), dp(16), dp(22))
            setBackgroundColor(0xfff8f5ff.toInt())
        }

        val header = LinearLayout(this).apply {
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(12), dp(8), dp(12), dp(8))
            background = gradient(0xff101e91.toInt(), 0xff6417c8.toInt(), 18)
            elevation = dp(3).toFloat()
        }
        header.addView(TextView(this).apply {
            text = "‹"
            textSize = 32f
            gravity = Gravity.CENTER
            setTextColor(Color.WHITE)
            isClickable = true
            setOnClickListener { finish() }
        }, LinearLayout.LayoutParams(dp(38), dp(44)))
        header.addView(TextView(this).apply {
            text = "👑  " + getString(R.string.coin_palace_title)
            textSize = 19f
            typeface = Typeface.DEFAULT_BOLD
            gravity = Gravity.CENTER
            setTextColor(Color.WHITE)
        }, LinearLayout.LayoutParams(0, dp(44), 1f))
        page.addView(header, LinearLayout.LayoutParams(-1, dp(58)))

        val balanceCard = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            setPadding(dp(18), dp(18), dp(18), dp(18))
            background = gradient(0xff17148d.toInt(), 0xff7423d0.toInt(), 20)
            elevation = dp(3).toFloat()
        }
        balanceCard.addView(TextView(this).apply {
            text = getString(R.string.wallet_balance)
            textSize = 14f
            setTextColor(0xffffe7a5.toInt())
            gravity = Gravity.CENTER
        })
        balanceView = TextView(this).apply {
            text = getString(R.string.wallet_loading)
            textSize = 30f
            typeface = Typeface.DEFAULT_BOLD
            setTextColor(Color.WHITE)
            gravity = Gravity.CENTER
            setPadding(0, dp(5), 0, dp(2))
        }
        balanceCard.addView(balanceView)
        page.addView(balanceCard, spacedParams(top = 12))

        val earnCard = panel(0xfffff2c9.toInt(), 17)
        earnCard.addView(TextView(this).apply {
            text = "🎁  " + getString(R.string.share_and_earn)
            textSize = 17f
            typeface = Typeface.DEFAULT_BOLD
            setTextColor(0xff24163a.toInt())
        })
        earnCard.addView(TextView(this).apply {
            text = getString(R.string.share_earn_explainer)
            textSize = 14f
            setTextColor(0xff3b3047.toInt())
            setPadding(0, dp(7), 0, 0)
        })
        page.addView(earnCard, spacedParams(top = 12))

        val referralCard = panel(Color.WHITE, 17)
        referralCard.addView(TextView(this).apply {
            text = getString(R.string.your_referral_code)
            textSize = 13f
            setTextColor(0xff665b73.toInt())
        })
        codeView = TextView(this).apply {
            text = "—"
            textSize = 22f
            typeface = Typeface.MONOSPACE
            setTextColor(0xff26134a.toInt())
            setPadding(0, dp(5), 0, dp(8))
            setTextIsSelectable(true)
        }
        referralCard.addView(codeView)
        linkView = TextView(this).apply {
            text = getString(R.string.wallet_no_link)
            textSize = 12f
            setTextColor(0xff6f6678.toInt())
            setPadding(0, 0, 0, dp(4))
            setTextIsSelectable(true)
        }
        referralCard.addView(linkView)
        page.addView(referralCard, spacedParams(top = 12))

        if (BuildConfig.DISTRIBUTION_STORE == "web") {
            page.addView(TextView(this).apply {
                text = getString(R.string.web_referral_instructions)
                textSize = 13f
                setTextColor(0xff62596f.toInt())
                setPadding(dp(3), dp(14), dp(3), dp(5))
            })
            referralCodeInput = EditText(this).apply {
                hint = getString(R.string.web_referral_code_hint)
                setSingleLine(true)
                setTextColor(0xff24163a.toInt())
                filters = arrayOf(android.text.InputFilter.LengthFilter(12))
                inputType = android.text.InputType.TYPE_CLASS_TEXT or android.text.InputType.TYPE_TEXT_FLAG_CAP_CHARACTERS
                background = panelDrawable(Color.WHITE, 12)
                setPadding(dp(12), dp(8), dp(12), dp(8))
            }
            page.addView(referralCodeInput, spacedParams(top = 5))
            applyReferralButton = walletButton(getString(R.string.web_referral_apply), true).apply {
                setOnClickListener { applyReferralCode() }
            }
            page.addView(applyReferralButton, spacedParams(top = 6))
        }

        statusView = TextView(this).apply {
            textSize = 13f
            setTextColor(0xff665b73.toInt())
            setPadding(dp(3), dp(10), dp(3), dp(2))
        }
        page.addView(statusView)

        shareButton = walletButton(getString(R.string.share_and_earn), true).apply {
            isEnabled = false
            setOnClickListener { shareReferralLink() }
        }
        page.addView(shareButton, spacedParams(top = 10))

        val posterRewardCard = panel(0xffeee8ff.toInt(), 15)
        posterRewardCard.addView(TextView(this).apply {
            text = getString(R.string.poster_share_reward_note)
            textSize = 13f
            setTextColor(0xff3e3153.toInt())
        })
        page.addView(posterRewardCard, spacedParams(top = 10))

        withdrawButton = walletButton(getString(R.string.withdraw_locked), false).apply {
            isEnabled = false
            setOnClickListener { showWithdrawalInformation() }
        }
        page.addView(withdrawButton, spacedParams(top = 12))

        val stepsCard = panel(Color.WHITE, 15)
        stepsCard.addView(TextView(this).apply {
            text = getString(R.string.wallet_how_to_earn)
            textSize = 15f
            typeface = Typeface.DEFAULT_BOLD
            setTextColor(0xff26134a.toInt())
        })
        stepsCard.addView(TextView(this).apply {
            text = getString(R.string.wallet_how_to_earn_steps)
            textSize = 13f
            setTextColor(0xff51465f.toInt())
            setPadding(0, dp(7), 0, 0)
        })
        page.addView(stepsCard, spacedParams(top = 12))

        withdrawalHintView = TextView(this).apply {
            textSize = 12f
            setTextColor(0xff756a7f.toInt())
            setPadding(dp(4), dp(8), dp(4), 0)
        }
        page.addView(withdrawalHintView)

        refreshButton = walletButton(getString(R.string.wallet_refresh), false).apply {
            setOnClickListener { refreshWallet() }
        }
        page.addView(refreshButton, spacedParams(top = 10))

        return ScrollView(this).apply {
            isFillViewport = true
            addView(page, android.view.ViewGroup.LayoutParams(-1, -2))
        }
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
            runCatching { PosterShareRewardQueue.sync(applicationContext) }
            val result = runCatching { ReferralApi.wallet(applicationContext) }
            runOnUiThread {
                refreshButton.isEnabled = true
                result.onSuccess(::showSnapshot).onFailure(::showError)
            }
        }
    }

    private fun showSnapshot(value: ReferralWalletSnapshot) {
        snapshot = value
        val visibleBalance = value.balance + PosterShareRewardQueue.pendingCoins(applicationContext)
        balanceView.text = getString(R.string.wallet_coins, visibleBalance)
        val unlocked = visibleBalance >= 10_000
        withdrawButton.isEnabled = unlocked
        withdrawButton.text = getString(
            if (unlocked) R.string.withdraw_your_payment else R.string.withdraw_locked
        )
        withdrawButton.background = if (unlocked) {
            gradient(0xff8b20ea.toInt(), 0xff4b0bc3.toInt(), 14)
        } else {
            panelDrawable(0xffb9b5c2.toInt(), 14)
        }
        withdrawButton.setTextColor(if (unlocked) Color.WHITE else 0xfff7f5fa.toInt())
        shareButton.isEnabled = !value.referralUrl.isNullOrBlank()
        shareButton.background = if (shareButton.isEnabled) {
            gradient(0xff8b20ea.toInt(), 0xff4b0bc3.toInt(), 14)
        } else panelDrawable(0xffb9b5c2.toInt(), 14)
        codeView.text = value.referralCode.ifBlank { "—" }
        linkView.text = value.referralUrl ?: getString(R.string.wallet_no_link)
        statusView.text = when (value.referralStatus) {
            "credited" -> getString(R.string.wallet_referral_credited)
            "pending" -> getString(R.string.wallet_referrer_pending)
            else -> ""
        }
        withdrawalHintView.text = getString(R.string.withdrawal_process_message, visibleBalance)

        when {
            intent.getBooleanExtra(EXTRA_OPEN_WITHDRAWAL, false) -> {
                intent.removeExtra(EXTRA_OPEN_WITHDRAWAL)
                showWithdrawalInformation()
            }
            intent.getBooleanExtra(EXTRA_OPEN_SHARE, false) -> {
                intent.removeExtra(EXTRA_OPEN_SHARE)
                shareReferralLink()
            }
        }
    }

    private fun showWithdrawalInformation() {
        val current = snapshot?.balance ?: 0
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
        runCatching {
            startActivity(Intent.createChooser(intent, getString(R.string.wallet_share_chooser)))
        }.onFailure {
            statusView.text = getString(R.string.wallet_error)
        }
    }

    private fun walletButton(title: String, primary: Boolean): Button = Button(this).apply {
        text = title
        textSize = 14f
        isAllCaps = false
        typeface = Typeface.DEFAULT_BOLD
        gravity = Gravity.CENTER
        setPadding(dp(12), dp(8), dp(12), dp(8))
        setTextColor(if (primary) Color.WHITE else 0xff4e435c.toInt())
        background = if (primary) {
            gradient(0xff8b20ea.toInt(), 0xff4b0bc3.toInt(), 14)
        } else panelDrawable(0xffd0ccd6.toInt(), 14)
        minHeight = dp(50)
    }

    private fun panel(color: Int, radius: Int): LinearLayout = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        setPadding(dp(16), dp(14), dp(16), dp(14))
        background = panelDrawable(color, radius)
    }

    private fun panelDrawable(color: Int, radius: Int) = GradientDrawable().apply {
        setColor(color)
        cornerRadius = dp(radius).toFloat()
        setStroke(dp(1), 0x20ffffff)
    }

    private fun gradient(start: Int, end: Int, radius: Int) =
        GradientDrawable(GradientDrawable.Orientation.LEFT_RIGHT, intArrayOf(start, end)).apply {
            cornerRadius = dp(radius).toFloat()
        }

    private fun spacedParams(top: Int) =
        LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(top) }

    private fun dp(value: Int): Int =
        (value * resources.displayMetrics.density + 0.5f).toInt()

    override fun onDestroy() {
        worker.shutdown()
        super.onDestroy()
    }

    companion object {
        const val EXTRA_OPEN_SHARE = "com.awisogera.votingpostermaker.EXTRA_OPEN_SHARE"
        const val EXTRA_OPEN_WITHDRAWAL = "com.awisogera.votingpostermaker.EXTRA_OPEN_WITHDRAWAL"
    }
}
