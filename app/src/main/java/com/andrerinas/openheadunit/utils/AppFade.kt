package com.andrerinas.openheadunit.utils

import android.app.Activity
import android.app.ActivityOptions
import android.content.Context
import android.content.pm.PackageManager
import android.os.Bundle
import com.andrerinas.openheadunit.R

/**
 * The part of the app fade that belongs to this app. The fade itself, the system overlay that turns every app switch into a
 * fade, is installed and switched on by the wTweaks app; this app only has to ask for it where it starts other apps and when
 * its own home screen comes forward, since the system takes the animation of a switch from the app being left and the QF
 * firmware's dark themes name none.
 *
 * The fade is on while the overlay is loaded (wTweaks puts it there and takes it away, both at the next start of the unit).
 */
object AppFade {

    private const val OVERLAY_PACKAGE = "com.andrerinas.openheadunit.appfade"

    @Volatile private var loaded: Boolean? = null

    /** Whether the system has the fade overlay loaded. Read once: the overlay only changes at a start of the unit. */
    fun isOn(context: Context): Boolean {
        loaded?.let { return it }
        val found = try {
            context.applicationContext.packageManager.getPackageInfo(OVERLAY_PACKAGE, 0)
            true
        } catch (_: PackageManager.NameNotFoundException) {
            false
        }
        loaded = found
        return found
    }

    /** Options that fade in whatever this app opens from its own screens, or null with the fade off. */
    fun launchOptions(context: Context): Bundle? =
        if (!isOn(context)) null
        else ActivityOptions.makeCustomAnimation(context, R.anim.ohu_fade_in, R.anim.ohu_hold).toBundle()

    /**
     * Fades [activity], the home screen, in as it comes forward. The home screen is drawn under the app it replaces, so that
     * one has to fade out for the fade to be seen. Call it from onResume; it does nothing when no switch is under way.
     */
    @Suppress("DEPRECATION")
    fun fadeHome(activity: Activity) {
        if (isOn(activity)) activity.overridePendingTransition(R.anim.ohu_fade_in, R.anim.ohu_fade_out)
    }
}
