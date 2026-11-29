package com.andrerinas.openheadunit

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * Tripwire (📻 stand 198, 27.11: three crashes in `App.onCreate`, «SharedPreferences in credential encrypted storage are not
 * available until after user is unlocked»). A process created before the first unlock must not touch Settings or the object graph
 * in `Application.onCreate`: everything of that kind runs from `initUnlockedOnce`. This reads the source, so a merge that puts such
 * a call back above the unlock check fails here.
 */
class AppDirectBootTest {

    private val source = File("src/main/java/com/andrerinas/openheadunit/App.kt").readText().replace("\r\n", "\n")

    private fun beforeUnlockCheck(): String {
        val from = source.indexOf("override fun onCreate()")
        val to = source.indexOf("if (isUserUnlocked())", from)
        assertTrue("App.onCreate not found", from >= 0)
        assertTrue("the unlock check is not in App.onCreate", to > from)
        return source.substring(from, to)
    }

    @Test fun nothingThatReadsCredentialStorageRunsBeforeTheUnlockCheck() {
        val early = beforeUnlockCheck()
        for (call in listOf("Settings(", "QfUnitSetup", "ZlinkService.sync", "App.provide", "component.", "ModulePhoneWatcher", "PhoneKindLearner", "EarlyHotspot", "AppFadeOverlay", "StatusBarButtons", "UserCancelHold")) {
            assertFalse("App.onCreate calls $call before the unlock check", early.contains(call))
        }
    }

    @Test fun theMovedStartIsRunFromTheUnlockedInit() {
        val init = source.substring(source.indexOf("private fun initUnlockedOnce()"))
        assertTrue(init.contains("startFeaturesThatNeedSettings()"))
        assertTrue(source.contains("private fun startFeaturesThatNeedSettings()"))
    }
}
