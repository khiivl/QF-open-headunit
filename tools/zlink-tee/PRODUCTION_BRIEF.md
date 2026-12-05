# Brief: make OHU's zLink CarPlay production ready

You are the implementer. The lead dev (Claude) specifies, reviews and tests on the head unit. Work only in this
repository, on the current branch `feature/zlink-carplay-feed`. Do not commit, push or switch branches.
Report in `tools/zlink-tee/STATUS.md` (see the end). Read `tools/zlink-tee/README.md` and
`tools/zlink-tee/Proxy.java` first: that file is the reference behaviour you are porting.

## Context (what exists and works on the real unit)

CarPlay runs through the zLink daemon, with the real zLink app kept running and hidden. Between daemon and app there is
a loopback TCP proxy. Today it is a separate program (`Proxy.java`, run by hand); OHU talks to it on 127.0.0.1:17000
through `ZlinkFeedClient`. Existing OHU code, package `com.andrerinas.openheadunit.connection.zlinkcarplay`:
`ZlinkWire` (frame codec, tested), `ZlinkFeedClient`, `ZlinkVideoSink`, `ZlinkAudioSink`, `ZlinkCarPlayActivity`,
`ZlinkWatchService`, `ProjectionModePolicy`. `Settings.projectionMode` (CARPLAY_ZLINK) already makes `AapService`
inert. Keep all of that working.

## Hard rules

- Never touch, copy, read or reproduce zLink's licence, activation or identity logic. The proxy forwards the app's
  messages unchanged except the two rewrites below.
- You MAY run `adb` against the head unit and test on it (see "On-device testing" below). Stay inside that section.
- Keep the repo's Kotlin style. No new third-party dependencies. No work on the main thread that blocks (sockets).
- Pure logic goes in small Android-free classes with unit tests in `app/src/test/.../zlinkcarplay/`.
- Gate for every work package: `./gradlew --offline :app:testGithubDebugUnitTest --tests '*zlinkcarplay*'` is green
  and `./gradlew --offline :app:assembleGithubDebug` builds.

## WP1: bring the proxy into OHU (no port 17000)

Port `Proxy.java` to Kotlin as `ZlinkProxy` (servers and pumps) plus `ZlinkHub` (singleton: subscribers, replay cache,
control). Behaviour to keep exactly:
- Listen on 127.0.0.1 ports 11666, 11777, 11888, 11999 (daemon side). For each accepted connection connect to the real
  app on 127.0.0.1:1666/1777/1888/1999. If the upstream connect fails, close the daemon's socket (the daemon retries).
- Frame aware pumps (`ff ff ff 10 | u32 len | u32 type | payload`, big endian, max 8 MiB); write whole frames under a
  per-direction lock.
- Publish to subscribers: video (1888, daemon to app, type 0x302), audio (1666, type 0x202), control both ways (1777).
- Replay cache for late subscribers: last SPS message, then the last IDR (NAL type 5) and every frame since, capped at
  48 MiB (then invalid until the next IDR). NAL type is byte 24 of the video payload (low 5 bits). The SPS message
  also contains the PPS (split by `ZlinkWire.splitNalUnits`). After the replay deliver a replay-end event.
- Subscribers get a bounded queue and are dropped when too slow (400 frames).
- Link mode hold: while at least one subscriber exists, rewrite field 7 of the app's `0x102` message to 2 (wireless
  CarPlay) before forwarding, and when the first subscriber arrives send the last seen `0x102` with field 7 = 2 to the
  daemon; when the last leaves restore the app's last real `0x102`. Reference: `fieldValue` / `withMode` in Proxy.java.
- Do not forward audio frames (1666, daemon to app) to the zLink app while a subscriber exists.
- `injectTouch(x, y, down)`: build with `ZlinkWire.encodeTouch`, write to the daemon control socket (1777) under its
  lock, only type 0x111 (and 0x705 if a test needs it).
Replace `ZlinkFeedClient` (socket) by in-process `ZlinkHub.subscribe(listener)`; listener gets frames by channel, the
replay-end event and the connection events from WP4. Delete the 17000 server code path from OHU. Merge
`ZlinkWatchService` and the proxy into one foreground service `ZlinkService` (keep `ZlinkWatchService.sync` semantics:
started from `App.onCreate` in CarPlay mode, stopped otherwise; raises `ZlinkCarPlayActivity` on the first SPS of a
session, 5 s cooldown). Proxy servers restart with backoff (1 s, 2 s, 5 s) if a bind fails. Unit tests: replay cache
(cap, IDR reset, SPS handling), `0x102` field read/rewrite (use the captured bytes in `ZlinkWireTest`), hold policy
(first/last subscriber), audio suppression rule.

## WP2: the redirect rule

The daemon (uid 0 on this unit) must reach the proxy: `iptables -t nat -A OUTPUT -p tcp -d 127.0.0.1 --dport P -m owner
--uid-owner 0 -j REDIRECT --to-ports 1P` for P in 1666 1777 1888 1999 (OHU is not uid 0, so its own connection to the
real app is not redirected). Provide:
1. `tools/zlink-tee/zlink-redirect.rc`: an `init.rc` snippet that installs the rules at boot before the daemon starts.
2. `ZlinkRedirect` in OHU: idempotent ensure (`iptables -t nat -C ... || iptables -t nat -A ...`) run through
   `OemAppManager.executeCommand` (root via libsu, else self-adb), called when `ZlinkService` starts; removal when
   CarPlay mode is switched off. Log the backend used. Never block the main thread.
3. Pure command builder with a unit test.

## WP3: Back button menu

In `ZlinkCarPlayActivity`, Back (hardware and system) opens a dialog (style `R.style.DarkAlertDialog`, immersive mode
kept): "Disconnect CarPlay" (ends the session: `ZlinkHub.endSession(USER)`: send the daemon `0x102` with field 7 = 0 and
suspend the offer for 20 s, then finish), "Go home" (finish the activity, session keeps running), "Cancel". Strings in
`values/strings.xml` and `values-uk/strings.xml`. No dialog stacking if Back is pressed twice.

## WP4: connection loss: retry, then exit

Pure `ZlinkSessionMonitor` with an injectable clock. Inputs: daemon heartbeat (type 0x118 on control, every 2 s), daemon
socket closed, any video/audio frame. States: CONNECTED, LOST (since t), GAVE_UP. LOST when no heartbeat for 7 s or the
daemon socket closes. Back to CONNECTED on a heartbeat or a new SPS. GAVE_UP after 15 s in LOST. The activity shows a
centered "Connection lost, retrying..." overlay while LOST, hides it on recovery, and finishes on GAVE_UP. The service
raises the activity again on the next session's SPS. Exhaustive unit tests with a fake clock.

## WP5: head unit off signals

`ZlinkPowerReceiver` (runtime registered by `ZlinkService`, `RECEIVER_EXPORTED`) and pure `ZlinkPowerPolicy`.
- Off: every action in `AapService.ACC_OFF_ACTIONS` (this unit: `com.qf.action.ACC_OFF`), `ACTION_SHUTDOWN`,
  `ACTION_SCREEN_OFF`. Effect: `ZlinkHub.endSession(POWER)`, suspend the offer, finish the CarPlay activity, call
  `AccPowerState.noteOff(action)`.
- On: the ACC-on actions already listed in `AapService.registerReceivers` (extract them to a shared constant, do not
  copy), `ACTION_SCREEN_ON`, `ACTION_BOOT_COMPLETED`. Effect: `AccPowerState.noteOn/noteWake`, resume the offer.
- `ACTION_POWER_DISCONNECTED` alone does nothing. SCREEN_OFF ends the session only after 3 s with no ACC-on.
Unit tests for the policy (table of action to effect, timing).

## WP6: production hygiene

Remove per-event debug logs (touch, frame counters); keep one INFO line per state change. No socket or file work on the
main thread; every thread named and daemon; everything closed on `onDestroy`. Update `tools/zlink-tee/README.md`
(the separate program is obsolete: keep `Proxy.java` only as reference or delete it with a note) and add a short
"CarPlay mode" section to the repo README. Keep `hide-zlink.sh`.

## On-device testing (you may do this yourself)

Unit: QF K706, Android 10, adb over Wi-Fi, root shell. It is already connected from this PC
(`adb devices` shows `192.168.1.101:9876`, or `192.168.43.1:9876` while zLink's hotspot is up; reconnect with
`adb connect`). Install the debug APK with `adb install -r -d <apk>` (keeps data; on Git Bash prefix `MSYS_NO_PATHCONV=1`
and use Windows paths for adb). Package `com.andrerinas.headunitrevived`, CarPlay screen
`.../com.andrerinas.openheadunit.connection.zlinkcarplay.ZlinkCarPlayActivity`; settings are in
`shared_prefs/settings.xml` (`projection-mode` int 1 = CarPlay; use `run-as` after `am force-stop`).

Current state of the unit: the old standalone proxy (`app_process ... Proxy`, started from `/data/local/tmp/proxy.dex`)
is running and the `iptables -t nat` REDIRECT rules for ports 1666/1777/1888/1999 exist. Before testing your in-app
proxy, stop the old one and remove the rules, or both will fight for the ports:
`kill` the `app_process` owned by `shell`, then `iptables -t nat -F OUTPUT`. zLink's screens are disabled on purpose
(`tools/zlink-tee/hide-zlink.sh`); leave that as it is.

Known-good restart order (the zLink daemon and the unit's Bluetooth daemon keep state about each other): kill the
`gocsdk_zj` child (the one whose parent is not pid 1), wait 4 s, then `kill $(pidof z-link)` (its watchdog restarts it).
Do this at most once per test, never repeatedly: repeated restarts leave the iPhone's Bluetooth pairing stale. If the
phone shows "no available cars", the iPhone must forget and re-pair the car (ask the user).

What needs the user: connecting or disconnecting CarPlay on the iPhone, re-pairing, and unplugging power or switching ACC.
Ask via `STATUS.md` (top, `NEEDS USER:`) and keep working on code meanwhile. Everything else you do yourself.

Useful checks: `adb logcat -d -v time | grep OPENHU` (our tag), the zLink daemon log in
`/storage/emulated/0/zlinklog/` (newest file; look for `link mode`, `TearDown`, `MESSAGE_ZBT_LINK_INFO2`),
`adb exec-out screencap -p > shot.png` to look at the unit's screen, `adb shell input tap X Y` to tap.
Sound cannot be heard (no speakers): check `adb shell dumpsys audio` for started AudioTracks instead; only OHU's uid may
have one (the proxy withholds audio from the zLink app).

Hard limits even here: do not reboot the unit, do not `pm disable/enable` anything, do not delete anything under
`/great` or `/data/data/com.zjinnova.zlink`, do not edit zLink's files or its settings. For each work package, after
the unit tests are green, install and test it on the unit and record what you saw in `STATUS.md`
(for example for WP3: Back opens the dialog, Disconnect ends the session and the daemon log shows link mode 0;
for WP4: kill the daemon and watch the overlay then the exit; for WP5: simulate ACC with
`adb shell am broadcast -a com.qf.action.ACC_OFF` and then `com.qf.action.ACC_ON`).

## Report

Maintain `tools/zlink-tee/STATUS.md`: one line per work package (`TODO`, `IN PROGRESS`, `DONE`), then under it the exact
test and build commands you ran with their pass/fail result, and any decision you made that this brief did not cover.
Finish one work package completely (code + tests green) before starting the next. Stop after WP6 or on any question
you cannot settle from this brief; write the question at the top of STATUS.md.
