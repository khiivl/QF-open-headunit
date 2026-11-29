package com.andrerinas.openheadunit.connection

import android.content.pm.PackageManager
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * CoD OS: while Z-Link owns the projection OHU arms nothing (📻 stand 198, 29.11: OHU's Bluetooth servers sat next to Z-Link's).
 * The rule itself is `ProjectionSessionPolicy.mayAnnounce`; these tests pin it and read the source so a merge cannot drop a gate.
 */
class ProjectionOwnershipGateTest {

    private val root = File("src/main/java/com/andrerinas/openheadunit")
    private fun text(path: String) = File(root, path).readText().replace("\r\n", "\n")

    @Test fun zlinkEnabledOrSelectedMeansOhuDoesNotOwn() {
        // Fresh install: no selection, Z-Link enabled by its manifest.
        assertFalse(ProjectionSessionPolicy.mayAnnounce(null, PackageManager.COMPONENT_ENABLED_STATE_DEFAULT))
        assertFalse(ProjectionSessionPolicy.mayAnnounce(null, PackageManager.COMPONENT_ENABLED_STATE_ENABLED))
        assertFalse(ProjectionSessionPolicy.mayAnnounce("zlink", PackageManager.COMPONENT_ENABLED_STATE_DISABLED))
    }

    @Test fun zlinkDisabledOrAbsentMeansOhuOwns() {
        assertTrue(ProjectionSessionPolicy.mayAnnounce(null, PackageManager.COMPONENT_ENABLED_STATE_DISABLED))
        assertTrue(ProjectionSessionPolicy.mayAnnounce(null, PackageManager.COMPONENT_ENABLED_STATE_DISABLED_USER))
        assertTrue(ProjectionSessionPolicy.mayAnnounce(null, null))
        assertTrue(ProjectionSessionPolicy.mayAnnounce("ohu", PackageManager.COMPONENT_ENABLED_STATE_DISABLED))
    }

    @Test fun everyWirelessModeIsArmedBehindTheGate() {
        val src = text("connection/wifi/WifiLauncherManager.kt")
        val from = src.indexOf("newLauncher: WifiLauncher,")
        val gate = src.indexOf("ProjectionOwnership.ohuOwns", from)
        val arm = src.indexOf("WifiLauncherRestartPolicy.refusesRestart", from)
        assertTrue("no gate in setActive", gate > from)
        assertTrue("the gate must come before the launcher is armed", gate < arm)
    }

    @Test fun theAutoStartPathsAskTheSameRule() {
        for (f in listOf("app/BootCompleteReceiver.kt", "app/AutoStartReceiver.kt", "app/WifiAutoStartReceiver.kt", "app/UsbAttachedActivity.kt", "input/BridgeVoiceKeyWatcher.kt")) {
            assertTrue("$f has no ProjectionOwnership gate", text(f).contains("ProjectionOwnership.ohuOwns"))
        }
    }

    @Test fun theAnnounceGuardAndTheGateAreOneRule() {
        val publisher = text("connection/ProjectionSession.kt")
        assertTrue(publisher.contains("ProjectionOwnership.ohuOwns(ctx)"))
        assertEquals(1, Regex("getApplicationEnabledSetting").findAll(text("connection/ProjectionOwnership.kt")).count())
        assertFalse("the rule must live in one place", publisher.contains("getApplicationEnabledSetting(ProjectionSessionPolicy.ZLINK_PACKAGE)"))
    }
}
