package com.andrerinas.openheadunit.main.settings

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SettingsProfilePolicyTest {

    @Test fun nothingIsHiddenOnAUnitWithoutZlink() {
        assertTrue(SettingsProfilePolicy.hiddenIds(false).isEmpty())
    }

    @Test fun theConnectionPlumbingAndTestToolsAreHiddenWithZlink() {
        val hidden = SettingsProfilePolicy.hiddenIds(true)
        for (id in listOf("hotspotBand", "fiveGhzChannel", "scopeNotice", "autoOptimize", "wifiConnectionMode", "nativeApTransport", "usbWirelessDongle", "oemAppManagement", "debugVideoFaultInjection")) {
            assertTrue("$id should be hidden", id in hidden)
        }
    }

    @Test fun theSettingsThatWereKeptOnPurposeAreNeverHidden() {
        val hidden = SettingsProfilePolicy.hiddenIds(true)
        for (id in listOf(
            "projectionMode", "autoReconnectOnAccOn",
            // wired Android Auto: the choice of connection, the USB listening and libusb switches
            "connectionMode", "listenForUsbDevices", "useLibusb",
            "hotspotNameAndPassword", "resolution", "fpsLimit"
        )) {
            assertFalse("$id must stay", id in hidden)
        }
    }

    @Test fun hiddenRowsAreDroppedFromTheFilteredList() {
        val items = listOf<SettingItem>(
            SettingItem.CategoryHeader("wirelessConnection", 0),
            SettingItem.SettingEntry(stableId = "wifiConnectionMode", nameResId = 0, value = "", onClick = {}),
            SettingItem.SettingEntry(stableId = "keep", nameResId = 0, value = "", onClick = {}),
        )
        val shown = SettingsFilterPolicy.filter(
            items = items, query = "", advanced = true, showsUsb = true, showsWifi = true,
            basicIds = emptySet(), text = { "" }, hiddenIds = setOf("wifiConnectionMode")
        )
        assertEquals(listOf("wirelessConnection", "keep"), shown.map { it.stableId })
    }

    @Test fun androidAutoSettingsAreHiddenInCarPlayModeOnly() {
        val carPlay = SettingsProfilePolicy.hiddenIds(zlinkUnit = true, carPlayMode = true)
        val androidAuto = SettingsProfilePolicy.hiddenIds(zlinkUnit = true, carPlayMode = false)
        for (id in listOf("resolution", "fpsLimit", "videoCodec", "enableAudioSink", "keymap", "gpsNavigation", "autoEnableHotspot")) {
            assertTrue("$id hidden in CarPlay mode", id in carPlay)
            assertFalse("$id shown in Android Auto mode", id in androidAuto)
        }
    }

    @Test fun carPlaySettingsAreHiddenInAndroidAutoModeOnly() {
        val carPlay = SettingsProfilePolicy.hiddenIds(zlinkUnit = true, carPlayMode = true)
        val androidAuto = SettingsProfilePolicy.hiddenIds(zlinkUnit = true, carPlayMode = false)
        for (id in listOf("hideZlinkUi")) {
            assertTrue("$id hidden in Android Auto mode", id in androidAuto)
            assertFalse("$id shown in CarPlay mode", id in carPlay)
        }
    }

    @Test fun bothModeUnhidesBothAndroidAutoAndCarPlaySettings() {
        val both = SettingsProfilePolicy.hiddenIds(zlinkUnit = true, both = true)
        for (id in listOf("resolution", "fpsLimit", "videoCodec", "enableAudioSink", "hideZlinkUi")) {
            assertFalse("$id must be shown in both mode", id in both)
        }
    }

    @Test fun sharedSettingsAreHiddenInNeitherMode() {
        for (mode in listOf(true, false)) {
            val hidden = SettingsProfilePolicy.hiddenIds(zlinkUnit = true, carPlayMode = mode)
            for (id in listOf("appLanguage", "hotspotNameAndPassword", "projectionMode", "autoReconnectOnAccOn",
                "enableCarLauncher", "exportSettings", "logLevel", "attachHwDspEqualizer")) {
                assertFalse("$id must show in carPlayMode=$mode", id in hidden)
            }
        }
    }

    @Test fun settingsThatDoNotApplyToTheUnitAreHiddenInEveryMode() {
        for (mode in listOf(true, false)) {
            val hidden = SettingsProfilePolicy.hiddenIds(zlinkUnit = true, carPlayMode = mode)
            for (id in listOf("deviceSpecificSettings", "hudMirroring", "check_for_updates", "wifiDirectBand",
                "autoRestartWifiWhenP2pStuck", "wifiDirectNewIdentity", "wifiDirectLastNetwork", "wifiDirectGroupIdentity",
                "narrowBandProfileCap", "useAacAudio", "enableAudioSink", "raiseProjectionDuringCall", "showOverLockScreen",
                "allowExternalConfiguration", "thirdPartyAccess", "nativeAaEnableBluetooth", "Esp32Relay")) {
                assertTrue("$id must be hidden in carPlayMode=$mode", id in hidden)
            }
        }
        assertTrue(SettingsProfilePolicy.hiddenIds(zlinkUnit = false).isEmpty())
    }

    @Test fun rendererDecoderAndPanelSettingsAreOfferedInAndroidAutoMode() {
        val hidden = SettingsProfilePolicy.hiddenIds(zlinkUnit = true, carPlayMode = false)
        for (id in listOf("viewMode", "forcedScale", "forceSoftwareDecoding", "softwareVideoDecoder", "debugVideoLowLatency",
            "screenOrientation", "pixelAspectRatioE4", "attachHwDspEqualizer")) {
            assertFalse("$id must be offered", id in hidden)
        }
    }

    @Test fun codosHidesTheChoiceOfConnectionTypes() {
        val hidden = SettingsProfilePolicy.hiddenIds(zlinkUnit = true, codos = true)
        assertTrue("connectionMode" in hidden)
        assertTrue("scopeNotice" in hidden)
        assertTrue("listenForUsbDevices" in hidden)
        assertTrue("useLibusb" in hidden)
        assertTrue("autoStartSettings" in hidden)
        assertTrue("autoConnectSettings" in hidden)
        assertTrue("rootOnlyDebug" in hidden)
        assertTrue("autoEnableHotspot" in hidden)
    }

    @Test fun otherBuildsKeepTheChoiceOfConnectionTypes() {
        val hidden = SettingsProfilePolicy.hiddenIds(zlinkUnit = true)
        assertFalse("connectionMode" in hidden)
        assertFalse("listenForUsbDevices" in hidden)
        assertTrue(SettingsProfilePolicy.hiddenIds(zlinkUnit = false, codos = false).isEmpty())
    }
}
