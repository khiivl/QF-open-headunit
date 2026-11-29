package com.andrerinas.openheadunit.connection

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.provider.Settings as AndroidSettings
import androidx.core.content.ContextCompat
import com.andrerinas.openheadunit.BuildConfig
import com.andrerinas.openheadunit.aap.AapService
import com.andrerinas.openheadunit.utils.AppLog

/**
 * CoD OS: who owns the phone projection, Open Headunit or the Z-Link app. One answer for the whole app, from the signals that
 * already exist and no new property: Z-Link's package is absent or disabled (what the projection switch does to it while OHU is
 * selected) and `Settings.Global cod_projection_app` is not «zlink». The same rule the session announce used on its own
 * ([ProjectionSessionPolicy.mayAnnounce]).
 *
 * Two apps that answer the same phone must never both be armed (owner, 23.11: «Не може бути дві однакових програми …
 * активними одночасно»), and 📻 stand 198, 29.11: OHU's Bluetooth servers (Android Auto RFCOMM UUID 4de17a00-…, a fake HFP record)
 * were open next to Z-Link's, and Z-Link's wireless Android Auto never saw its phone. So while Z-Link owns the projection OHU brings
 * up no wireless link, no Bluetooth server, no access-point lookup and no key watcher, and it re-checks when Z-Link's package changes.
 * A projection the person asks for by hand in OHU's own screen is still allowed.
 */
object ProjectionOwnership {

    /** True when OHU may arm a projection. Outside the `codos` build always true. A failed read counts as «Z-Link owns». */
    fun ohuOwns(context: Context): Boolean {
        if (!BuildConfig.CODOS) return true
        return try {
            val selection = AndroidSettings.Global.getString(context.contentResolver, ProjectionSessionPolicy.SELECTION_KEY)
            val zlink = try {
                context.packageManager.getApplicationEnabledSetting(ProjectionSessionPolicy.ZLINK_PACKAGE)
            } catch (_: IllegalArgumentException) {
                null // not installed
            }
            ProjectionSessionPolicy.mayAnnounce(selection, zlink)
        } catch (_: Throwable) {
            false
        }
    }

    /**
     * Listens, for the life of the process, for a change of Z-Link's package (enabled, disabled, added, removed) and tells the
     * running service to arm or disarm. An event, not a poll.
     */
    fun watchZlinkPackage(context: Context) {
        if (!BuildConfig.CODOS) return
        try {
            val filter = IntentFilter().apply {
                addAction(Intent.ACTION_PACKAGE_CHANGED)
                addAction(Intent.ACTION_PACKAGE_ADDED)
                addAction(Intent.ACTION_PACKAGE_REMOVED)
                addDataScheme("package")
            }
            val receiver = object : BroadcastReceiver() {
                override fun onReceive(c: Context?, intent: Intent?) {
                    if (c == null || intent?.data?.schemeSpecificPart != ProjectionSessionPolicy.ZLINK_PACKAGE) return
                    AppLog.i("ProjectionOwnership: Z-Link's package changed (${intent.action}); OHU owns the projection: ${ohuOwns(c)}")
                    AapService.instance?.onProjectionOwnerChanged()
                }
            }
            ContextCompat.registerReceiver(context.applicationContext, receiver, filter, ContextCompat.RECEIVER_EXPORTED)
        } catch (t: Throwable) {
            AppLog.w("ProjectionOwnership: could not watch Z-Link's package: ${t.message}")
        }
    }
}
