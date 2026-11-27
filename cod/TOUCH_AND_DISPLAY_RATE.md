# Touch report rate and display rate: what Volodymyr did, what is ours, what goes where (28.11.2026)

Read-only study of the author's code (`qf001/open-headunit` up to `bcf64ff06`, i.e. every commit after `03911c7c1` plus the QF5/QF6 commits that carry the features:
`a3c23deea`, `f8709e329`, `996d3fdd5`, `03911c7c1`, `6edd94410`, `f6b6feb1a`). Nothing was run on a unit. Evidence marks: 🔬 read in the code, 📻 measured by the author (his
claim, not repeated by us), ❓ not found.

## 1. Touch: two different things, only one of them touches the system

### 1a. The panel's report rate (the «overclock») 🔬: `utils/TouchPanelOverride.kt`
| what | value |
|---|---|
| node | `/proc/gt9xx_config` (Goodix GT9xx driver). Read: `cat`; write: hex text through `dd` |
| read | output after the marker `====real value====`, 186 bytes (`0xNN`); accepted only if width (bytes 1-2) and height (bytes 3-4) are 100..8192 and the checksum byte at index 184 equals `-(sum of bytes 0..183) & 0xFF` |
| write | byte **15** (refresh) = **0** (fastest); byte 184 recomputed; byte 185 (the «new config» flag) = 1. Whole 186-byte config written as `0x..,0x..` text: `printf '%s' '<hex>' > /data/local/tmp/ohu_gt9xx.txt && dd if=<it> of=/proc/gt9xx_config bs=4096 count=1; sleep 1; rm -f <it>`, then the node is read back and the byte compared |
| stock value | the byte found on the first override is remembered (`touch-panel-stock-refresh`, default 5) and written back to revert |
| effect (📻 his) | report period 10.5 ms (about 95 Hz) → 5.7 ms (about 175 Hz) |
| as whom | **root** (his words: «Requires root, or an ADB that runs as root»); `OemAppManager.executeCommand` picks root, else self-ADB |
| when | (1) user switches the row on: a 15 s trial dialog, kept only if confirmed, otherwise reverted at once; (2) at **every app start +15 s** while the setting is on (`App.kt:66-72`), because the controller returns to its own config at a reboot |
| revert | toggle off, trial not confirmed, or a settings reset that turned it off (`QfUnitSetup.afterReset`): `apply(false)` writes the remembered stock byte |
| side effect | when the trial is kept, the app also sets its own send rate to 240 Hz (`SettingsFragment.OVERRIDE_TOUCH_RATE`) and resets it on revert |
| proven on | «a QF K706» (code comment); no firmware or build id, no unit test of it in the tree ❓ |

### 1b. The send rate to the phone 🔬: software only, no system write
`input/TouchMoveResampler.kt`, `input/PacedTouchSender.kt`, `Settings.touchSendRate` (`utils/Settings.kt:1358`), used in `aap/AapProjectionActivity.kt:2869-2976`.
Moves are interpolated onto an even grid, read off the finger's path one panel period plus arrival time earlier. Options: panel rate (0), 60, 120, 240 «Faster», 480 «Turbo»,
960 «Insane»; **default 120 on a unit with Z-Link installed**, 0 elsewhere. Also: `requestUnbufferedDispatch` (`AapProjectionActivity:2385`, `ZlinkCarPlayActivity:415`), the batched
historical samples with their own event times (`:2850`, `:2976`), two-finger gestures off until chosen. 📻 his: handling delay 11-12 ms → 2 ms; a 60 fps map stepped 4 and 8 px in turn
with panel-rate sending and a steady 5-6 px when fed at 60 Hz. CarPlay: unbuffered, 60 per second, optional smoothing. **All of it is inside the app's process; a system value is not needed to run it.**

## 2. The display at 90 Hz ❓: nothing in his code sets it
Searched the whole tree on `bcf64ff06` for: `preferredDisplayModeId`, `preferredRefreshRate`, `setFrameRate`, `peak_refresh_rate`/`min_refresh_rate`/`user_refresh_rate`,
`DisplayManager` mode calls, `wm`/`cmd display`, any sysfs/proc/DT/panel node other than `/proc/gt9xx_config`, any `service call` other than SurfaceFlinger 1008, any `settings put`
other than the animator scale of the fade overlay. **No 90 Hz code, prop, node or setting exists in the app.** What exists next to the display:
- `HardwareComposer` 🔬: `service call SurfaceFlinger 1008 i32 0|1` (the «Disable HW overlays» switch; his words: a K706 starts with the GPU composing every layer, with it the video layer
  goes to a display overlay). Root/ADB, 15 s trial, reapplied at app start +15 s. No refresh-rate effect is claimed in the code. In `codos`: off (contract 10.8 era, row 33).
- GLES renderer as default on a QF unit (draws every frame on the display's beat; 📻 his: TextureView merged 14-20 % of 60 fps frames away).
- `VsyncPacer`/`VsyncClock` («Paced SurfaceView», off by default, experiment): `VsyncClock` **measures** the display's period with Choreographer and logs
  `VsyncClock: the display refreshes every X ms`. If his unit «has 90 Hz», this log line is the only place in his code that would say so; it is a reading, not a setting.
- `tools/qf-fade-overlay`, `tools/qf-statusbar-overlay` (f6b6feb1a): Magisk overlay modules under `/data/adb/modules/ohu_*`, `cmd overlay`, `settings put global *_animation_scale`. Animations and bar buttons, not refresh.
**So «у нього 90 Гц» is not explained by anything in git.** Where to look: ask Volodymyr how he sees 90 Hz (the `VsyncClock` line? `dumpsys display`? a different firmware/panel table on his unit?). On 198
the display modes can be read read-only with `dumpsys display` (modes, `renderFrameRate`, active mode id) and `dumpsys SurfaceFlinger --display-id`; not done here, no unit session was opened.

## 3. Compare with ours
| | his | ours (CoD OS) |
|---|---|---|
| touch report rate | writes byte 15 = 0 of `/proc/gt9xx_config` as root, app start +15 s each boot | repair's TrialManager `touch_rate` → root helper `qf001_touchrate`, same byte, same value (head lead's description): **the same register, the same value** |
| who may write | the app, if it has root | uid 1000 cannot: 📻 198 `/proc/gt9xx_config` is `root:root 0664` (head lead); OHU has no root on CoD |
| persistence | re-applied by the app each start | the system helper at boot / trial with auto-revert |
| send rate (software) | resampler 60..960 Hz, default 120 | same code (merged), default 120 on a Z-Link unit, untouched by codos |
| display 90 Hz | not in the app | no 90 Hz mode today; nothing of his to port |
| HWC | SF 1008 from the app | `HwcTrial` in the framework, CarSettings row, key `persist.sys.qf001.hwc`; OHU's switch is off |

## 4. Proposal: one writer, OHU only reads
**Into the system (one writer each, a row in `C:\APPS_Contacts\COD_OS_KEYS_REGISTRY.md`):**
- panel report rate: writer = TrialManager `touch_rate` + `qf001_touchrate`; value = the refresh byte (0 fast, stock 5), plus the state «fast / stock» that readers use; trial with auto-revert; re-applied by the system at boot.
- HWC: already `HwcTrial` / `persist.sys.qf001.hwc`.
- a display mode (if the 90 Hz question turns out to be a real mode): writer in the framework/CarSettings, never in an app.
**Stays in OHU (no system write, user preference of this app):** the send-rate resampler and its rates, unbuffered dispatch, historical samples, CarPlay smoothing, GLES/Paced renderer, the app's own
fade/theme work. **OHU reads** the system touch state to pick its default send rate (fast panel → his own 240 Hz default, stock panel → 120), so the app never carries its own «override» switch; the
`touchPanelOverride` and `hardwareComposer` rows stay hidden in `codos`.
**Why ours differs:** his route assumes root or an ADB shell; CoD OS has neither for an app and a root-owned node needs a system helper. The register and the value are the same, the writer and the lifetime are not.

## 4a. Done in codos.5 (head lead, 28.11)
Registry row 276: `persist.sys.qf001.touch_rate` (USER, persist; `1` = the person confirmed the fast report rate, `0`/absent = factory; writer TrialManager only). OHU reads it and never writes it
(`utils/SystemTouchRate.kt`): `1` -> default send rate 240 Hz, else 120 Hz; used by `Settings.touchSendRate` in `codos` only while the person has chosen no rate. Test `SystemTouchRateTest`.

## 5. Open
- Source of «90 Hz» (Volodymyr / owner), then a read of `dumpsys display` on 198 by the head lead's go.
- Contract extension for a generic trial-feature read (HWC_CONTRACT → touch_rate) is the head lead's; OHU code follows it.
- New root paths in `f6b6feb1a` (`AppFadeOverlay`, `StatusBarButtons`: `/data/adb/modules/ohu_*`, `cmd overlay`): his code returns early on `BuildConfig.CODOS` in `applyAtStart`
  (`AppFadeOverlay.kt:105`, `StatusBarButtons.kt:82`) and `hasRoot()` is false in codos; their rows in the settings and inventory rows 38-39 in `ROOT_TO_SYSTEM.md` are **not written yet**.
