package com.andrerinas.openheadunit.utils

import android.content.Context
import android.content.pm.PackageManager
import com.andrerinas.openheadunit.BuildConfig
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File

/**
 * Makes the wDSP ringtone a QF unit's ringtone, and puts the earlier one back.
 *
 * There are two of them, and both are changed. The unit's phone app rings for a call with the file its global setting
 * `setting_ringtone` names, or its own /system/etc/ring.mp3 without one; the file goes into that app's own storage,
 * which it can read for certain. A name containing "myring" is one the app falls back from by itself if the file is
 * gone. Android's default ringtone is the system setting, pointing at a copy in the shared Ringtones folder.
 *
 * Nothing in the system is replaced, and the settings stay over a reboot. Needs root.
 */
object QfRingtone {

    private const val ASSET = "qf_ringtone/wDSP-ringtone.mp3"
    private const val PHONE_APP = "com.qf.bluetooth"
    private const val PHONE_SETTING = "setting_ringtone"
    private const val PHONE_FOLDER = "/data/data/$PHONE_APP/files"
    private const val PHONE_FILE = "$PHONE_FOLDER/myring_wdsp.mp3"
    private const val SHARED_FOLDER = "/storage/emulated/0/Ringtones"
    private const val SHARED_FILE = "$SHARED_FOLDER/wDSP-ringtone.mp3"
    private const val MEDIA = "content://media/external/audio/media"

    /** What a setting may hold to be written back through the shell: an address or a path, no quote. */
    private val SAFE_VALUE = Regex("^[A-Za-z0-9 _.%&=?:/+,()@-]+$")

    /** The media scanner is asked, not waited on; this many looks for its answer, [SCAN_WAIT_MS] apart. */
    private const val SCAN_LOOKS = 10
    private const val SCAN_WAIT_MS = 700L

    private val lock = Mutex()

    enum class Result { DONE, NOT_AUDIO, NO_ROOT, FAILED }

    /** Whether this unit has the phone app the ringtone is for. */
    fun isSupported(context: Context): Boolean = !BuildConfig.CODOS && try {
        context.packageManager.getPackageInfo(PHONE_APP, 0)
        true
    } catch (_: PackageManager.NameNotFoundException) {
        false
    }

    suspend fun set(context: Context, on: Boolean): Result = withContext(Dispatchers.IO) {
        val app = context.applicationContext
        lock.withLock {
            try {
                when {
                    !hasRoot() -> Result.NO_ROOT
                    !on -> restore(app)
                    // Half done is put back, so the switch, which stays off, says what the unit does.
                    else -> apply(app).also { if (it == Result.FAILED) restore(app) }
                }
            } catch (e: Exception) {
                AppLog.w("QfRingtone: ${e.message}")
                Result.FAILED
            }
        }
    }

    private suspend fun apply(context: Context): Result {
        val sound = context.assets.open(ASSET).use { it.readBytes() }
        // Looked at before anything is changed: the unit rings with an MP3, and gets nothing else.
        if (!Mp3File.isMp3(sound)) return Result.NOT_AUDIO
        val staged = File(context.cacheDir, "wDSP-ringtone.mp3")
        staged.writeBytes(sound)

        remember(context)

        val (code, out) = OemAppManager.executeCommand(
            context,
            "mkdir -p $PHONE_FOLDER && cp ${staged.absolutePath} $PHONE_FILE && " +
                "chown system:system $PHONE_FOLDER $PHONE_FILE && chmod 771 $PHONE_FOLDER && chmod 660 $PHONE_FILE && " +
                "restorecon -R $PHONE_FOLDER && settings put global $PHONE_SETTING $PHONE_FILE && " +
                "mkdir -p $SHARED_FOLDER && cp ${staged.absolutePath} $SHARED_FILE && ${scan()}"
        )
        staged.delete()
        if (code != 0) {
            AppLog.w("QfRingtone: not set, code=$code ${out.take(200)}")
            return Result.FAILED
        }
        val id = mediaId(context)
        if (id == null) {
            // The calls already ring with it; only Android's own default is left as it was.
            AppLog.w("QfRingtone: the media library did not list the shared copy")
            return Result.FAILED
        }
        val (put, why) = OemAppManager.executeCommand(context, "settings put system ringtone '$MEDIA/$id'")
        AppLog.i("QfRingtone: set, media id=$id code=$put ${why.take(200)}")
        return if (put == 0) Result.DONE else Result.FAILED
    }

    /** Keeps what the two settings held, unless they already point here. */
    private suspend fun remember(context: Context) {
        val settings = Settings(context)
        val phone = read(context, "global", PHONE_SETTING)
        if (phone != PHONE_FILE) settings.ringtonePreviousPhone = phone
        val system = read(context, "system", "ringtone")
        val ours = mediaId(context, looks = 1)?.let { "$MEDIA/$it" }
        if (system.isEmpty() || system != ours) settings.ringtonePreviousSystem = system
    }

    private suspend fun restore(context: Context): Result {
        val settings = Settings(context)
        fun back(table: String, name: String, value: String): String =
            if (value.isNotEmpty() && SAFE_VALUE.matches(value)) "settings put $table $name '$value'"
            else "settings delete $table $name"
        val system = settings.ringtonePreviousSystem
        val commands = listOfNotNull(
            back("global", PHONE_SETTING, settings.ringtonePreviousPhone),
            // With nothing remembered, Android's own setting is left alone rather than emptied.
            if (system.isNotEmpty()) back("system", "ringtone", system) else null,
            "rm -f $PHONE_FILE $SHARED_FILE",
            scan()
        )
        val (code, out) = OemAppManager.executeCommand(context, commands.joinToString(" && "))
        AppLog.i("QfRingtone: put back, code=$code ${out.take(200)}")
        return if (code == 0) Result.DONE else Result.FAILED
    }

    private fun scan(): String =
        "am broadcast -a android.intent.action.MEDIA_SCANNER_SCAN_FILE -d file://$SHARED_FILE"

    /** A setting's value, empty where it is not set. */
    private suspend fun read(context: Context, table: String, name: String): String {
        val value = OemAppManager.executeCommand(context, "settings get $table $name").second.trim()
        return if (value == "null") "" else value
    }

    /** The shared copy's number in the media library. */
    private suspend fun mediaId(context: Context, looks: Int = SCAN_LOOKS): Long? {
        repeat(looks) { look ->
            val out = OemAppManager.executeCommand(
                context, "content query --uri $MEDIA --projection _id --where \"_data='$SHARED_FILE'\""
            ).second
            Regex("_id=(\\d+)").find(out)?.let { return it.groupValues[1].toLong() }
            if (look < looks - 1) delay(SCAN_WAIT_MS)
        }
        return null
    }

    private suspend fun hasRoot(): Boolean {
        if (OemAppManager.rootInUse()) return true
        OemAppManager.requestRootNow()
        return OemAppManager.rootInUse()
    }
}
