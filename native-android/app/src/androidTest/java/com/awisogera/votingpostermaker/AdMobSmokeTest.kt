package com.awisogera.votingpostermaker

import android.view.View
import android.view.ViewGroup
import android.os.SystemClock
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.core.app.ActivityScenario
import com.google.android.gms.ads.AdView
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class AdMobSmokeTest {
    @Test
    fun testBannerAndInterstitialAdsLoadInWebDebug() {
        var bannerLoaded = false
        var interstitialLoaded = false

        val scenario = ActivityScenario.launch(MainActivity::class.java)
        try {
            val deadline = SystemClock.elapsedRealtime() + 60_000L
            while (SystemClock.elapsedRealtime() < deadline &&
                (!bannerLoaded || !interstitialLoaded)
            ) {
                scenario.onActivity { activity ->
                    val bannerField = MainActivity::class.java.getDeclaredField("bannerAdContainer")
                    bannerField.isAccessible = true
                    val container = bannerField.get(activity) as? View
                    bannerLoaded = container?.visibility == View.VISIBLE &&
                        findAdView(container) != null

                    val interstitialField = MainActivity::class.java.getDeclaredField("interstitialAd")
                    interstitialField.isAccessible = true
                    interstitialLoaded = interstitialField.get(activity) != null
                }
                if (!bannerLoaded || !interstitialLoaded) SystemClock.sleep(500L)
            }

            assertTrue("Google test Banner ad did not load within 60 seconds", bannerLoaded)
            assertTrue("Google test Interstitial ad did not load within 60 seconds", interstitialLoaded)
        } finally {
            scenario.close()
        }
    }

    private fun findAdView(view: View?): AdView? {
        if (view is AdView) return view
        if (view !is ViewGroup) return null
        for (index in 0 until view.childCount) {
            findAdView(view.getChildAt(index))?.let { return it }
        }
        return null
    }
}
