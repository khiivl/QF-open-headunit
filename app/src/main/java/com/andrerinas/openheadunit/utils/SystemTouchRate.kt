package com.andrerinas.openheadunit.utils

/**
 * CoD OS: the touch panel's report rate is a system feature with one writer (the framework's TrialManager, key
 * `persist.sys.qf001.touch_rate`, registry row 276 of COD_OS_KEYS_REGISTRY.md). This app never writes it; it only reads it to
 * choose its own default send rate to the phone: `1` (the person confirmed the fast report rate) -> 240 Hz, `0` or absent
 * (factory) -> 120 Hz. A send rate the person chose in the settings is not touched.
 */
object SystemTouchRate {
    const val KEY = "persist.sys.qf001.touch_rate"
    const val FAST_SEND_RATE = 240
    const val STOCK_SEND_RATE = 120

    fun sendRateFor(value: String?): Int = if (value?.trim() == "1") FAST_SEND_RATE else STOCK_SEND_RATE

    /** The send rate to use until one is chosen, from the system's value. */
    fun defaultSendRate(): Int = sendRateFor(read())

    private fun read(): String? = try {
        val cls = Class.forName("android.os.SystemProperties")
        cls.getMethod("get", String::class.java, String::class.java).invoke(null, KEY, "") as? String
    } catch (_: Throwable) {
        null
    }
}
