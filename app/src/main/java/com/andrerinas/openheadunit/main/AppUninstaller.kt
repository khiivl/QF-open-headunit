package com.andrerinas.openheadunit.main

import android.content.Context
import android.content.Intent
import android.content.pm.ApplicationInfo
import android.content.pm.PackageManager
import android.net.Uri
import android.widget.Toast
import com.andrerinas.openheadunit.R
import com.andrerinas.openheadunit.utils.AppLog
import com.andrerinas.openheadunit.utils.ToastUtils
import com.google.android.material.dialog.MaterialAlertDialogBuilder

/** Uninstalling an app from the drawer or the home favorites, always after asking first. */
object AppUninstaller {

    private const val TAG = "AppUninstaller"

    /** An app the user installed: the unit's own apps cannot be removed. */
    fun canUninstall(context: Context, packageName: String): Boolean = try {
        context.packageManager.getApplicationInfo(packageName, 0).flags and ApplicationInfo.FLAG_SYSTEM == 0
    } catch (_: PackageManager.NameNotFoundException) {
        false
    }

    /**
     * Asks whether to uninstall [packageName] and, on yes, hands the removal to the system.
     * [onStarted] runs just before the system's own screen opens.
     */
    fun confirm(context: Context, packageName: String, label: String, onStarted: () -> Unit = {}) {
        MaterialAlertDialogBuilder(context, R.style.DarkAlertDialog)
            .setTitle(R.string.app_uninstall)
            .setMessage(context.getString(R.string.app_uninstall_question, label))
            .setPositiveButton(R.string.app_uninstall) { _, _ -> uninstall(context, packageName, label, onStarted) }
            .setNegativeButton(R.string.cancel, null)
            .show()
    }

    private fun uninstall(context: Context, packageName: String, label: String, onStarted: () -> Unit) {
        try {
            onStarted()
            context.startActivity(Intent(Intent.ACTION_DELETE, Uri.fromParts("package", packageName, null)))
        } catch (e: Exception) {
            AppLog.w(TAG, "No uninstall screen for $packageName", e)
            ToastUtils.showToast(
                context, context.getString(R.string.drawer_delete_app_failed, label), Toast.LENGTH_LONG, force = true
            )
        }
    }
}
