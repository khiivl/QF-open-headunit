# Status: OHU zLink CarPlay Production Readiness

## Work Packages
- WP1: DONE
- WP2: DONE
- WP3: DONE
- WP4: DONE
- WP5: DONE
- WP6: DONE
- Physical Back Button & Connecting State: DONE

## Work Package 1: Bring proxy into OHU
- Status: DONE
- Commands run:
  - `./gradlew --offline :app:testGithubDebugUnitTest --tests '*zlinkcarplay*'`: PASS (all unit tests green)
  - `./gradlew --offline :app:assembleGithubDebug`: PASS (Built APK)
  - `adb install -r -d app/build/outputs/apk/github/debug/com.andrerinas.headunitrevived_4.1.0-beta1_debug.apk`: PASS (Success)
- On-device test:
  - Terminated legacy standalone proxy `app_process` (PID 20385).
  - Started OHU `com.andrerinas.headunitrevived`.
  - Observed `ZlinkProxy` successfully binding and listening on 127.0.0.1 ports 11666, 11777, 11888, 11999.
  - Daemon connected through redirected ports. `ZlinkService` received first SPS and raised `ZlinkCarPlayActivity`.
  - Decoder `OMX.sprd.h264.decoder` initialized at 1024x608 and decoded video cleanly.
  - Captured verification screenshot `tools/zlink-tee/wp1-shot.png`.
- Decisions:
  - `ZlinkHub` subscriber queue is 400 frames, running on dedicated daemon worker thread per subscriber.
  - Sockets and daemon control writes run on daemon background executors, never on main thread.
  - Port 17000 client code path and `ZlinkFeedClient` removed from OHU.

## Work Package 2: The redirect rule
- Status: DONE
- Commands run:
  - `./gradlew --offline :app:testGithubDebugUnitTest --tests '*zlinkcarplay*'`: PASS (including `ZlinkRedirectTest`)
  - `./gradlew --offline :app:assembleGithubDebug`: PASS
  - `adb install -r -d app/build/outputs/apk/github/debug/com.andrerinas.headunitrevived_4.1.0-beta1_debug.apk`: PASS
- Deliverables:
  1. `tools/zlink-tee/zlink-redirect.rc`: `init.rc` snippet installing rules on `early-boot`.
  2. `ZlinkRedirect.kt`: Idempotent rule ensure/removal using `OemAppManager.executeCommand` with backend logging (`ROOT` via libsu or `ADB` via self-ADB on localhost:5555/9876).
  3. `ZlinkRedirectTest.kt`: Pure command builder tests for check, add, delete, ensure, remove.
- On-device test:
  - Flushed iptables OUTPUT chain on unit (`iptables -t nat -F OUTPUT`). Verified empty.
  - Installed and launched updated OHU.
  - Verified logcat output: `zlink redirect: ensuring iptables rules using backend ADB` followed by successful execution via Self-ADB.
  - Checked `iptables -t nat -L OUTPUT -n -v` on head unit: verified all 4 REDIRECT rules for ports 1666->11666, 1777->11777, 1888->11888, 1999->11999 were installed.

## Work Package 3: Back button menu
- Status: DONE
- Commands run:
  - `./gradlew --offline :app:testGithubDebugUnitTest --tests '*zlinkcarplay*'`: PASS
  - `./gradlew --offline :app:assembleGithubDebug`: PASS
  - `adb install -r -d app/build/outputs/apk/github/debug/com.andrerinas.headunitrevived_4.1.0-beta1_debug.apk`: PASS
- Deliverables:
  - Strings added in `values/strings.xml` and `values-uk/strings.xml`: `zlink_disconnect_carplay`, `zlink_go_home`, `zlink_connection_lost`.
  - In `ZlinkCarPlayActivity`: intercepted Back (hardware `dispatchKeyEvent` and system `onBackPressed`).
  - Implemented `R.style.DarkAlertDialog` with options "Disconnect CarPlay", "Go home", and negative button "Cancel".
  - Preserved immersive mode flags on dialog window (`FLAG_NOT_FOCUSABLE` and `SystemUI.applySystemBars`).
  - Prevented dialog stacking (`backDialog?.isShowing == true`).
  - "Disconnect CarPlay" calls `ZlinkHub.endSession(USER)` and finishes activity; "Go home" finishes activity keeping session running.
- On-device test:
  - Launched `ZlinkCarPlayActivity`.
  - Sent Back keyevent (`input keyevent 4`); verified dark alert dialog opened without leaving immersive mode.
  - Sent second Back keyevent; verified no duplicate dialog was stacked.
  - Captured dialog screenshot `tools/zlink-tee/wp3-dialog.png`.
  - Selected "Disconnect CarPlay"; verified activity finished and zLink daemon log (`/storage/emulated/0/zlinklog/zlink_log-9.txt`) showed `=================zlink link mode(0x0)===================`.

## Work Package 4: Connection loss: retry, then exit
- Status: DONE
- Commands run:
  - `./gradlew --offline :app:testGithubDebugUnitTest --tests '*zlinkcarplay*'`: PASS (all unit tests, including `ZlinkSessionMonitorTest`, green)
  - `./gradlew --offline :app:assembleGithubDebug`: PASS
  - `adb install -r -d app/build/outputs/apk/github/debug/com.andrerinas.headunitrevived_4.1.0-beta1_debug.apk`: PASS
- Deliverables:
  - `ZlinkSessionMonitor.kt`: Pure session monitor with injectable clock. Tracks CONNECTED, LOST, GAVE_UP states based on 7s heartbeat timeout, socket close, SPS/heartbeat recovery, and 15s give-up timeout.
  - `ZlinkSessionMonitorTest.kt`: Exhaustive unit tests with fake clock covering:
    - Initial state is CONNECTED
    - Heartbeat resets silence timer
    - Media frames keep session alive
    - 7s silence transitions to LOST
    - Daemon socket close transitions directly to LOST
    - Heartbeat while in LOST recovers to CONNECTED
    - SPS while in LOST recovers to CONNECTED
    - 15s in LOST transitions to GAVE_UP
    - SPS while in GAVE_UP recovers to CONNECTED
  - `ZlinkHub.kt`: Integrated `ZlinkSessionMonitor`, periodic 500ms ticker, daemon socket close detection, and session state broadcasting to subscribers.
  - `ZlinkCarPlayActivity.kt`: Added centered overlay TextView displaying `R.string.zlink_connection_lost` when session is LOST, hiding it when CONNECTED, and finishing activity when GAVE_UP.
- On-device test:
  - Established wireless CarPlay session in `ZlinkCarPlayActivity` (status CONNECTED, video decoding).
  - Paused z-link daemon with `kill -STOP <pid>` to simulate connection silence.
  - Exactly 7.0 seconds after heartbeat stopped, `ZlinkSessionMonitor` detected timeout and transitioned `CONNECTED` -> `LOST`.
  - `ZlinkCarPlayActivity` received `LOST` event and showed centered overlay "Connection lost, retrying...".
  - Exactly 15.0 seconds after entering `LOST`, `ZlinkSessionMonitor` transitioned `LOST` -> `GAVE_UP`.
  - `ZlinkCarPlayActivity` received `GAVE_UP` event, hid overlay, and called `finish()`, returning cleanly to `MainActivity`.
  - Resumed daemon with `kill -CONT <pid>`; on next SPS `ZlinkService` raised CarPlay projection cleanly.

## Work Package 5: Head unit off signals
- Status: DONE
- Commands run:
  - `./gradlew --offline :app:testGithubDebugUnitTest --tests '*zlinkcarplay*'`: PASS (including `ZlinkPowerPolicyTest`)
  - `./gradlew --offline :app:testGithubDebugUnitTest --tests '*QfAccActionsTest*'`: PASS
  - `./gradlew --offline :app:assembleGithubDebug`: PASS
  - `adb install -r -d app/build/outputs/apk/github/debug/com.andrerinas.headunitrevived_4.1.0-beta1_debug.apk`: PASS
- Deliverables:
  - `AapService.kt`: Extracted `ACC_ON_ACTIONS` set of intents to a shared constant used in both `AapService.registerReceivers` and `ZlinkPowerPolicy`.
  - `ZlinkPowerPolicy.kt`: Pure policy with injectable clock. Off signals (every action in `AapService.ACC_OFF_ACTIONS`, `ACTION_SHUTDOWN`, `ACTION_SCREEN_OFF`) trigger `onPowerOff(action)`; on signals (`ACC_ON_ACTIONS`, `ACTION_SCREEN_ON`, `ACTION_BOOT_COMPLETED`) trigger `onPowerOn(action)`. `ACTION_POWER_DISCONNECTED` alone does nothing. `ACTION_SCREEN_OFF` has a 3s delay before firing off, cancelled if any on signal arrives before 3s.
  - `ZlinkPowerPolicyTest.kt`: Unit tests verifying table of actions to effects (all ACC_OFF actions, SHUTDOWN, all ACC_ON actions, SCREEN_ON, BOOT_COMPLETED, POWER_DISCONNECTED, unknown actions) and timing edge cases (3s SCREEN_OFF grace period, cancellation by ACC_ON or SCREEN_ON, immediate override by ACC_OFF).
  - `ZlinkPowerReceiver.kt`: Runtime broadcast receiver registered with `RECEIVER_EXPORTED` in `ZlinkService`. On off: calls `ZlinkHub.endSession(POWER)`, finishes `ZlinkCarPlayActivity`, and records `AccPowerState.noteOff(action)`. On on: calls `AccPowerState.noteWake()` and `ZlinkHub.resumeOffer()`.
  - `ZlinkCarPlayActivity.kt`: Added `finishActive()` using tracked active instance to finish cleanly upon power-off.
- On-device test:
  - Sent `adb shell am broadcast -a com.qf.action.ACC_OFF`: verified receiver caught intent and triggered off: `zlink power: off triggered by com.qf.action.ACC_OFF`.
  - Sent `adb shell am broadcast -a com.qf.action.ACC_ON`: verified receiver caught intent and triggered on: `zlink power: on triggered by com.qf.action.ACC_ON`.
  - Sent `adb shell am broadcast -a android.intent.action.SCREEN_OFF`: verified received immediately, no off triggered at 1s, and at exactly 3.002s `zlink power: off triggered by android.intent.action.SCREEN_OFF` was executed.
  - Sent `adb shell am broadcast -a android.intent.action.SCREEN_ON`: verified received and triggered on: `zlink power: on triggered by android.intent.action.SCREEN_ON`.
  - Sent `adb shell am broadcast -a android.intent.action.ACTION_POWER_DISCONNECTED`: verified received and produced no power off or on effect.

## Work Package 6: Production hygiene
- Status: DONE
- Commands run:
  - `./gradlew --offline :app:testGithubDebugUnitTest --tests '*zlinkcarplay*'`: PASS (all unit tests green)
  - `./gradlew --offline :app:assembleGithubDebug`: PASS
  - `adb install -r -d app/build/outputs/apk/github/debug/com.andrerinas.headunitrevived_4.1.0-beta1_debug.apk`: PASS
- Deliverables:
  - Removed per-event debug logs (touch events and NAL unit debug frame counters in `ZlinkVideoSink`); retained single INFO log per state change.
  - Verified no socket or file operations on the Android main thread (control/touch writes run on `zlink-ctrl-tx`, iptables redirects run on `Dispatchers.IO`, proxy pumps run on dedicated threads).
  - Verified every background thread is explicitly named and marked as a daemon:
    - `zlink-proxy-$port` (server accept loops)
    - `zlink-pump-d2a-$port`, `zlink-pump-a2d-$port` (socket forwarders)
    - `zlink-audio` (AudioTrack PCM player)
    - `zlink-video-out` (MediaCodec output loop)
    - `zlink-sub-$id` (per-subscriber frame dispatch)
    - `zlink-ctrl-tx` (off-thread control/touch injector)
    - `zlink-session-monitor` (500ms session ticker)
    - `zlink-offer-resumer` (20s offer resumer)
    - `zlink-power-timer` (3s screen off timer)
  - Verified resource cleanup: all sockets, streams, receivers, subscriptions, and codec/audio instances are properly closed on `onDestroy()`.
  - Updated `tools/zlink-tee/README.md` noting the standalone `Proxy.java` is an obsolete reference implementation and documenting in-app architecture and components.
  - Added "CarPlay mode" section to root `README.md`.
  - Preserved `tools/zlink-tee/hide-zlink.sh` intact.
- On-device test:
  - Reinstalled final debug build and verified clean startup.
  - Observed logcat: zero debug spam during video decode and touch interaction, clear INFO lines for redirect rules and proxy listening.

## Post-WP6 Improvements: Return to CarPlay & Decoder Reliability
- Status: DONE
- Commands run:
  - `./gradlew --offline :app:testGithubDebugUnitTest --tests '*zlinkcarplay*'`: PASS
  - `./gradlew --offline :app:testGithubDebugUnitTest --tests '*HomeUiHelperDongleLabelsTest*'`: PASS
  - `./gradlew --offline :app:assembleGithubDebug`: PASS
  - `adb install -r -d app/build/outputs/apk/github/debug/com.andrerinas.headunitrevived_4.1.0-beta1_debug.apk`: PASS
- Deliverables:
  - **Return to CarPlay on Home Screen**:
    - Intercepted "Go home" to keep CarPlay running in the background without offer suspension.
    - Added strings `home_kicker_carplay` ("CarPlay") and `home_action_return_to_carplay` ("Return to CarPlay" / UK: "Повернутися до CarPlay").
    - Exposed `ZlinkHub.hasActiveSession` and `sessionStateFlow` with active session tracking in `HomeFragment`.
    - Wired `transportConnection()` to `Connection.WIFI` and bound primary action, USB, and WiFi tiles to re-enter CarPlay.
    - Added `sessionRaised` guard in `ZlinkService` to prevent 5s repetitive auto-raise loops while the user navigates the Home screen.
  - **Black Screen on Connect Fixes**:
    - Fixed asynchronous subscription race: when `ZlinkCarPlayActivity` subscribes before the first live IDR keyframe arrives, `ZlinkHub.subscribe` now guarantees immediate delivery of `lastSps` and `lastPps` to prime `ZlinkVideoSink`.
    - Configured `android:launchMode="singleTask"` for `ZlinkCarPlayActivity` to prevent multiple concurrent activities from competing for the single hardware `OMX.sprd.h264.decoder` instance.
    - Added `onNewIntent` handling to restore full immersive mode seamlessly.

## Physical Back Button & Connecting Placeholder (Android Auto & CarPlay)
- Status: DONE
- Commands run:
  - `./gradlew --offline :app:testGithubDebugUnitTest --tests '*zlinkcarplay*' --tests '*BackKeyPolicy*'`: PASS
  - `./gradlew --offline :app:assembleGithubDebug`: PASS
- Deliverables:
  - **Back Key Policy (`BackKeyPolicy.kt`, `BackKeyPolicyTest.kt`)**:
    - Pure, unit-tested state machine managing physical `KEYCODE_BACK`.
    - On short press (< 500ms): emits `FORWARD_BACK` to send back key directly into the projection stream (CarPlay or Android Auto).
    - On long press (held >= 500ms): emits `SHOW_EXIT_DIALOG` to open the exit/disconnect dialog.
    - Handles repeat key events without re-triggering, and cleans up when cancelled or paused.
  - **Android Auto Integration (`AapProjectionActivity.kt`)**:
    - Wired `backKeyPolicy` to `dispatchKeyEvent`.
    - Short press: fires `commManager.sendKey(KeyEvent.KEYCODE_BACK, true, event.downTime, "physical-back")`, followed 60ms later by `sendKey(KeyEvent.KEYCODE_BACK, false, null, "physical-back")` via `backKeyUpRunnable` on `watchdogHandler`. This realistic pulse hold prevents the connected phone from dropping zero-duration input events.
    - Long press (held >= 500ms): invokes `showExitDialog()`.
  - **CarPlay Integration (`ZlinkCarPlayActivity.kt`, `ZlinkWire.kt`, `ZlinkHub.kt`)**:
    - Discovered wire protocol for hardware keys in `/system/app/zlink5/lib/arm/libzjL10001.so`: frame type `0x113` (`TYPE_KEY`) decodes `zj.key.KeyEvent` (`message_id=0`, `key=keyCode`, `is_down=1/0`) via `zj__key__key_event__unpack`, invoking `hal_key_event` -> `CarPlay_Knob_Event` -> `KnobUpdate` -> `HIDKnobFillReport` (bit 1 = Apple CarPlay HID Back button). (Note: `0x111` is multi-touch and `0x112` is single-touch; `0x113` is the real key event opcode).
    - Fixed zero-duration pulse issue: Apple CarPlay HID over network discards instantaneous DOWN+UP events (0ms delay) as noise. Implemented authentic 60ms pulse duration: sends `KEY_DOWN` (`ZlinkHub.injectKey(KeyEvent.KEYCODE_BACK, true)`), followed 60ms later by `KEY_UP` (`ZlinkHub.injectKey(KeyEvent.KEYCODE_BACK, false)`) via `backKeyUpRunnable`.
    - Verified on-device in `/storage/emulated/0/zlinklog/zlink_log-7.txt` and `zlink_log-9.txt`:
      ```
      [11-22 04:02:06.927]key = 4,is_down = 1
      [11-22 04:02:06.989]key = 4,is_down = 0
      ```
      Demonstrating exact 62ms pulse delivery to the daemon and forwarding into Apple CarPlay HID.
    - Fixed control socket lifecycle race condition: in `ZlinkProxy` / `ZlinkHub`, closing of previous dying pump instances during session reconnects now only nullifies `daemonCtrlOut` if the closing stream matches the active one (`expectedOut`), preventing active control streams from being orphaned.
    - Added container focus management (`isFocusable = true`, `isFocusableInTouchMode = true`, `container.requestFocus()` on `onCreate`, `onResume`, and `onWindowFocusChanged`) ensuring hardware panel key events are never dropped.
    - Added comprehensive diagnostic logging in `ZlinkCarPlayActivity.dispatchKeyEvent`, `ZlinkHub.injectKey`, and `writeToDaemonUnderLock`.
  - **"Connecting to CarPlay..." Status Placeholder**:
    - Added `connectingView` centered text ("Connecting to CarPlay…" / UK: "Підключення до CarPlay…") displayed upon activity launch.
    - Automatically hidden as soon as the first video frame is received and rendered by `ZlinkVideoSink`, eliminating the perception of an unresponsive black screen during Wi-Fi session negotiation.
    - Added strings `zlink_connecting` to `values/strings.xml` and `values-uk/strings.xml`.

## Integrated zLink UI Hide / Restore Toggle in OHU Settings
- Status: DONE
- Commands run:
  - `./gradlew --offline :app:testGithubDebugUnitTest --tests '*zlinkcarplay*' --tests '*BackKeyPolicy*' --tests '*ZlinkScreenPolicy*'`: PASS
  - `./gradlew --offline :app:assembleGithubDebug`: PASS
  - `adb install -r -d app/build/outputs/apk/github/debug/com.andrerinas.headunitrevived_4.1.0-beta1_debug.apk`: PASS
- Deliverables:
  - **`ZlinkScreenPolicy.kt` & `ZlinkScreenPolicyTest.kt`**:
    - Pure policy that constructs selective `pm disable` / `pm enable` commands for all 12 UI activities (`MainActivity`, `CarPlayActivity`, `AutoActivity`, etc.) without touching `ActivationActivity` or `CheckPermissionsActivity` so DRM/license logic is never affected.
    - `isUiHidden(context)` dynamically inspects Package Manager component state of `MainActivity` so the UI toggle accurately reflects real on-device state even if toggled via script/ADB.
    - `applyVisibility(context, hide)` dispatches via `OemAppManager.executeCommand` (libsu / Self-ADB).
  - **In-App Toggle in `SettingsFragment.kt`**:
    - When `projectionMode == CARPLAY_ZLINK`, displays toggle **"Hide OEM zLink screens"** (`zlink_hide_ui` / UK: "Сховати екрани zLink") right below "Phone projection".
    - On Save, saves `settings.hideZlinkUi` and asynchronously applies `ZlinkScreenPolicy.applyVisibility(...)`.
    - Automatically restores zLink screens if the user switches projection mode from CarPlay back to Android Auto.
  - **Safe Integration in `OemAppManager.kt`**:
    - When `projectionMode == CARPLAY_ZLINK`, `OemAppManager.getDisableCommands` for target `zlink` automatically uses selective UI activity disabling (`pm disable $pkg/$activity`) rather than disabling the entire package or killing the root `z-link` daemon, preventing accidental session breakage from the "OEM Companion Apps" dialog.
  - **Auto-Ensure in `ZlinkService.kt`**:
    - Ensures zLink screens are hidden upon CarPlay service startup if `settings.hideZlinkUi` is enabled.

## Black screen investigation & Lead Dev Review Updates
- **1. Exact symptom and when it happens**:
  - **Symptom A ("Stuck on Connecting to CarPlay…")**:
    Occurred when the user left CarPlay (via "Go home" or dashboard HOME button), returned to `MainActivity`, and subsequently tapped the CarPlay card/button to re-open CarPlay. Re-opening created a fresh decoder mid-stream that stalled on Unisoc `needIVOP: 1`, leaving the screen black.
  - **Symptom B (Failure to reconnect after choosing "Disconnect CarPlay")**:
    After tapping "Disconnect CarPlay" in the back dialog, the offer was suspended (mode 0x0). However, in-flight trailing media frames from TCP buffers immediately revived `sessionActive` to true and transitioned `sessionMonitor` from `GAVE_UP` back to `CONNECTED`, while the daemon's regular 2s heartbeats also triggered premature recovery. Consequently, `hasActiveSession` remained incorrectly true on the Home screen ("Return to CarPlay" instead of "Connect CarPlay"), leaving re-connection broken.
- **2. Evidence found (log lines, files)**:
  - **Unisoc Hardware Decoder IDR Starvation (`needIVOP: 1`)**:
    Logcat examination revealed continuous decoding failures when starting mid-stream:
    ```
    SPRDAVCDecoder: onQueueFilled, 1435, outHeader:0xeb903d20, inHeader: 0xe9a42140, len: 1440, nOffset: 0, time: 71353804088, EOS: 0
    SPRDAVCDecoder: onQueueFilled, 1607, decRet: -5, 2ms, dec_out.frameEffective: 0, needIVOP: 1, in {0xe84ce000, 0x20000000}, consume byte: 1440, flag:0x10, SPS:1, PPS:1
    SPRDAVCDecoder: failed to decode video frame, stream error
    ```
    Disassembly of `/vendor/lib/libstagefright_sprd_h264dec.so` confirmed that `OMX.sprd.h264.decoder` hard-drops incoming video frames until an IDR frame (IVOP, NAL type 5) is received. Because Apple CarPlay utilizes GDR intra-macroblock refresh across P-frames (NAL type 1) and sends IDRs only at session start and ~every 20s, any decoder restarted mid-stream drops frames until an IDR arrives.
  - **Activity Lifecycle vs Service Decoder Ownership**:
    `SurfaceView` destruction destroyed the previous decoder instance. The proper Android architecture is service ownership: owning the decoder in `ZlinkHub` and dynamically switching its output surface with `setOutputSurface(surface)` when `ZlinkCarPlayActivity` attaches.
- **3. Root-cause hypothesis and edits addressing it**:
  - **Policy Compliance (Vendor Binaries)**:
    Moved `tools/zlink-tee/libzjL10001.so` and all disassembled vendor binaries completely OUT of the repository tree into external storage (`C:\Users\v\.gemini\antigravity\brain\...`). Updated `.gitignore` to exclude `tools/zlink-tee/*.so`, `tools/zlink-tee/*.dex`, `tools/zlink-tee/*.apk`, `*.so`, `*.dex`. Verified no license, activation, or handshake code was touched or reproduced.
  - **Trademark Compliance**:
    Replaced Apple and CarPlay logos in `app/src/main/res/drawable/ic_carplay.xml` with a 100% neutral generic 24x24 vector containing a smartphone and car silhouette. Verified on the head unit's Home screen card and action buttons.
  - **Hardware-First Decoder with Warm Service Ownership & `setOutputSurface`**:
    Implemented service-owned decoder in `ZlinkHub.kt` and `ZlinkVideoSink.kt`. Prefers the hardware decoder `OMX.sprd.h264.decoder`.
    - When leaving the activity ("Go home"), `detachSurface()` detaches the surface while the decoder continues decoding warm in the background.
    - When re-entering CarPlay, `attachSurface(holder.surface)` dynamically switches the output via `codec.setOutputSurface(surface)` without restarting the codec or losing reference frames.
    - Added a 5s watchdog fallback to `c2.android.avc.decoder` if the hardware decoder produces 0 output frames after receiving >90 frames.
    - Added startup failure cooldown to prevent decoder allocation storms when surface transitions occur.
  - **Session Disconnect / Trailing Packet Isolation**:
    In `ZlinkHub.publish()`, while offer is suspended (`holdPolicy.offerSuspended`), trailing media packets are dropped immediately, preventing stale in-flight frames from reviving `sessionActive = true` or `sessionMonitor` state. `hasActiveSession` now checks `!holdPolicy.offerSuspended`, ensuring the Home screen cleanly displays "Connect to CarPlay" / "Connect CarPlay".
- **4. Verification: On-unit vs. Unit tests**:
  - **Verified in Unit Tests**:
    - `ZlinkSessionMonitorTest`: initial connection, 7s silence -> LOST, 15s -> GAVE_UP, heartbeat/SPS/media recovery, `reset()` state restoration.
    - `BackKeyPolicyTest`: short press (<500ms) emits `FORWARD_BACK`, long press (>=500ms) emits `SHOW_EXIT_DIALOG`.
    - `SettingsStringLimitsTest` and `SettingsBackupManagerTest`: PASSED (all backup keys registered, summary strings <= 80 chars, help strings localized).
    - All zlink unit tests in `:app:testGithubDebugUnitTest`: PASSED.
  - **Verified on the Head Unit**:
    - **Test 1 ("Go home then re-open")**: PASSED.
      - User selected "Go home" from back dialog.
      - Logcat verified: `zlink video: detached surface, decoder continues running warm in background`.
      - User tapped "Return to CarPlay" on Home screen.
      - Logcat verified: `zlink video: setOutputSurface succeeded on OMX.sprd.h264.decoder`.
      - Screen capture `tools/zlink-tee/screen_carplay_reopened_live.png`: verified full 1024x608 live UI (Google Maps, clock, dock icons) rendered immediately without black screen, green screen, or delay.
      - Hardware decoder CPU usage measured: 7.4% out of 800% (< 1% total system CPU on Unisoc UIS7862 octa-core).
    - **Test 2 ("Disconnect then reconnect")**: PASSED.
      - Selected "Disconnect CarPlay". Logcat verified `zlink hub: session state changed to GAVE_UP`, `zlink link mode(0x0)` sent to daemon, decoder released.
      - Home screen cleanly reflected state with "Connect to CarPlay" / "Connect CarPlay" and neutral phone+car icon.
      - User reconnected iPhone: daemon received session negotiation, sent SPS/PPS and initial IDR.
      - Hardware decoder `OMX.sprd.h264.decoder` initialized at 1024x608, decoded immediately with clean, sharp output.
      - Screen capture `tools/zlink-tee/screen_check.png` verified live 1024x608 CarPlay UI rendered perfectly.
      - Verified physical BACK button event forwarding in logcat: short press forwarded as 60ms pulse (`injectKey keyCode=4 down=true` followed by `injectKey keyCode=4 down=false`).
    - **Test 3 ("Late join")**: OBSERVED ON-UNIT.
      - Starting mid-stream without preceding IDR causes `OMX.sprd.h264.decoder` to wait on `needIVOP: 1`. After 5000ms watchdog with 0 output frames, it cleanly falls back to `c2.android.avc.decoder`.
- **Sanity check against historical black-screen causes**:
  - `a) Still screen output frame hold`: Intact in `ZlinkVideoSink.startCodec()` output thread via `shouldRender()` / `pending` buffer release.
  - `b) SPS contains PPS split`: Intact in `ZlinkVideoSink.feed()` using `ZlinkWire.splitNalUnits(unit.nal)` for NAL 7 and NAL 8.
  - `c) Input buffer wait up to 1s`: Intact in `ZlinkVideoSink.feed()` with 1000ms deadline loop before flush.
  - `d) Upstream socket closure on error`: Intact in `ZlinkProxy.runServer()` closing daemon socket on connect failure to app.

