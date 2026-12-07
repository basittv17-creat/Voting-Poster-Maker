package com.awisogera.votingpostermaker

import android.content.Context
import android.os.Handler
import android.os.Looper
import java.lang.reflect.Proxy
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger

data class SamsungInstallAttribution(
    val status: String,
    val rawReferrer: String? = null,
    val clickTimestampSeconds: Long = 0L,
    val installBeginTimestampSeconds: Long = 0L,
    val message: String? = null,
)

/**
 * Optional bridge to Samsung's Install Referrer Library.
 *
 * Samsung makes the complete library guide available after Samsung Developer
 * sign-in. The public integration class names follow the documented Samsung
 * client/listener API. Reflection keeps the Play build free of Samsung code
 * and allows the Samsung SDK AAR to be added once Seller Portal access is ready.
 *
 * If the SDK is absent or Galaxy Store cannot provide attribution, the app
 * reports "unavailable" and does not claim that the install was referred.
 */
object SamsungInstallReferrer {
    private const val CLIENT_CLASS =
        "com.sec.android.app.samsungapps.installreferrer.api.InstallReferrerClient"
    private const val LISTENER_CLASS =
        "com.sec.android.app.samsungapps.installreferrer.api.InstallReferrerStateListener"
    private const val RESPONSE_CLASS =
        "com.sec.android.app.samsungapps.installreferrer.api.InstallReferrerClient\$InstallReferrerResponse"
    private const val CALLBACK_TIMEOUT_SECONDS = 5L

    fun read(context: Context, callback: (SamsungInstallAttribution) -> Unit) {
        val appContext = context.applicationContext
        Thread({
            val result = readBlocking(appContext)
            Handler(Looper.getMainLooper()).post { callback(result) }
        }, "samsung-install-referrer").start()
    }

    private fun readBlocking(context: Context): SamsungInstallAttribution {
        var client: Any? = null
        return try {
            val clientClass = Class.forName(CLIENT_CLASS)
            val listenerClass = Class.forName(LISTENER_CLASS)
            val builder = clientClass.getMethod("newBuilder", Context::class.java)
                .invoke(null, context)
            client = builder.javaClass.getMethod("build").invoke(builder)
                ?: return SamsungInstallAttribution("error", message = "Samsung client returned null")

            val callbackCode = AtomicInteger(Int.MIN_VALUE)
            val latch = CountDownLatch(1)
            val listener = Proxy.newProxyInstance(
                listenerClass.classLoader,
                arrayOf(listenerClass),
            ) { proxy, method, args ->
                when (method.name) {
                    "onInstallReferrerSetupFinished" -> {
                        callbackCode.set((args?.getOrNull(0) as? Int) ?: Int.MIN_VALUE)
                        latch.countDown()
                        null
                    }
                    "onInstallReferrerServiceDisconnected" -> {
                        callbackCode.compareAndSet(Int.MIN_VALUE, -1)
                        latch.countDown()
                        null
                    }
                    "hashCode" -> System.identityHashCode(proxy)
                    "equals" -> proxy === args?.getOrNull(0)
                    "toString" -> "VotingPosterMakerSamsungReferrerListener"
                    else -> null
                }
            }

            clientClass.getMethod("startConnection", listenerClass).invoke(client, listener)
            if (!latch.await(CALLBACK_TIMEOUT_SECONDS, TimeUnit.SECONDS)) {
                return SamsungInstallAttribution("timeout", message = "No Samsung callback received")
            }

            val responseCode = callbackCode.get()
            val okCode = runCatching {
                Class.forName(RESPONSE_CLASS).getField("OK").getInt(null)
            }.getOrDefault(0)
            if (responseCode != okCode) {
                return SamsungInstallAttribution(
                    "unavailable",
                    message = "Samsung referrer response code: $responseCode",
                )
            }

            val details = clientClass.getMethod("getInstallReferrer").invoke(client)
                ?: return SamsungInstallAttribution("organic", message = "No referrer details returned")

            val referrer = invokeString(details, "getInstallReferrer")
            val click = invokeLong(details, "getReferrerClickTimestampSeconds")
            val install = invokeLong(details, "getInstallBeginTimestampSeconds")

            SamsungInstallAttribution(
                status = if (referrer.isNullOrBlank()) "organic" else "available",
                rawReferrer = referrer,
                clickTimestampSeconds = click,
                installBeginTimestampSeconds = install,
            )
        } catch (error: ClassNotFoundException) {
            SamsungInstallAttribution(
                "sdk_missing",
                message = "Samsung Install Referrer SDK is not bundled in this build",
            )
        } catch (error: SecurityException) {
            SamsungInstallAttribution("unavailable", message = "Samsung referrer permission was denied")
        } catch (error: Throwable) {
            SamsungInstallAttribution(
                "error",
                message = error.cause?.message ?: error.message ?: error.javaClass.simpleName,
            )
        } finally {
            runCatching {
                client?.javaClass?.getMethod("endConnection")?.invoke(client)
            }
        }
    }

    private fun invokeString(target: Any, method: String): String? =
        runCatching { target.javaClass.getMethod(method).invoke(target) as? String }.getOrNull()

    private fun invokeLong(target: Any, method: String): Long =
        runCatching {
            (target.javaClass.getMethod(method).invoke(target) as? Number)?.toLong() ?: 0L
        }.getOrDefault(0L)
}
