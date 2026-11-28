# Display refresh rate: design for the SYSTEM writer (28.11.2026)

Status: **design only, nothing built, nothing run on a unit.** Written for the head lead; panel facts are shared with the cod-speed line
(`D:\HeadUnitRomBuilder\_build\speed\SPEED_REPORT.md`, section 9). Marks: 📻 measured on a stand, 🔬 read in code, 🧩 conclusion, ❓ not proven.

## 1. What Volodymyr's 90 Hz is (commit `f758d6ab6`, branch `khiivl/open-headunit-merge`) 🔬
A runtime panel-driver hack, root, in `utils/ScreenRefresh.kt`, `utils/PanelDescription.kt`, `tools/DisplayPowerTool.kt`:
1. Guard: acts only when `/sys/class/display/panel0/name` = `hx8279_sl101pm32d1720_b06_wuxga`, `hporch` = `hfp=160 hbp=136 hsync=24`, `vporch` = `vfp=12 vbp=21 vsync=2`
   and `pixel_clock` is 51 200 000 (stock) or 76 800 000 (fast).
2. Builds a replacement panel description from the unit's device tree (`cat /sys/firmware/fdt`), changing only the pixel clock (51.2 -> 76.8 MHz) and the DSI link speed (368000 -> 552000);
   writes it to `/data/lcd.dtb`, then `echo 1 > /sys/class/display/panel0/load_lcddtb`, `echo 552000 > /sys/class/display/dsi/phy_freq`,
   `echo '160 136 24' > /sys/class/display/panel0/hporch` (same porches rewritten: this is what makes the driver take the new mode); reads back `panel0/pixel_clock` and `dphy0/freq`; removes `/data/lcd.dtb`.
3. Power-cycles the display (the driver programs the hardware on the way back): `app_process ... DisplayPowerTool` = `SurfaceControl.setDisplayPowerMode` OFF then NORMAL, fallback `input keyevent 223; sleep 3; input keyevent 224`. Dark about 3 s.
4. Trial of 15 s with revert to stock by the same route; re-applied after each app start while the setting is on (nothing persists: reboot = stock); a «switching» flag turns the setting off if a start's switch never finished;
   waits while the screen is off or the camera view is shown. His claim: 59.99 -> 89.99 Hz. In `codos` his own code returns at once (`BuildConfig.CODOS`).

## 2. Why it does not apply to 198 📻
| | Volodymyr's unit | stand 198 (head lead, cod-speed) |
|---|---|---|
| panel name | hx8279_sl101pm32d1720_b06_wuxga | **same** |
| pixel_clock | 51 200 000 | 60 000 000 (declared) |
| hporch / vporch | hfp=160 hbp=136 hsync=24 / vfp=12 vbp=21 vsync=2 | hfp=68 hbp=68 hsync=20 / vfp=16 vbp=12 vsync=3 |
| dsi link | 368000 | 460000 Kbps (`dsi/phy_freq` = `dphy0/freq`) |
| `load_lcddtb` | used | present |
| refresh | 59.99 Hz (his claim) | declared 52.24 Hz (876 x 1311 at 60 MHz); **real 41.86 Hz**: live `dispc0-dpi-clk` = 48 MHz, not 60 (cod-speed 📻) |
His guard compares the porches, so it would answer UNSUPPORTED on 198: same panel name, **different timing set** (another image/DT). Do not widen the guard.
New finding for cod-speed: SPEED_REPORT section 9 says «runtime knob: none found». **There is one: `panel0/load_lcddtb` (+ `dsi/phy_freq`), root, and it is what Volodymyr uses.** ❓ whether it also fixes the dpi-clock divider on 198: untested.

## 3. Arithmetic for 198's timing (876 x 1311 = 1 148 436 pixels per frame) 🧩
| pixel clock | refresh | note |
|---|---|---|
| 48.0 MHz (what the divider really gives for 60) | 41.8 Hz | today's real rate |
| 60.0 MHz (declared) | 52.2 Hz | step 1 target: make it **real** |
| 64.0 MHz (384/6, 192/3, 256/4) | 55.7 Hz | cod-speed's candidate |
| 76.8 MHz (307.2/4, 384/5) | 66.9 Hz | his fast clock, on our porches |
| 102.4 MHz (307.2/3) | 89.2 Hz | the 90 Hz class; ❓ link and panel limit |
Link speed scales with the clock: 198 runs 460000 Kbps at 60 MHz (7.67 per MHz); the same ratio at 102.4 MHz is about 785 Mbps per lane, **❓ above what the HX8279 4-lane link is known to take** (an older dtb on disk has 552 Mbit/s at 77 MHz).
Risk as cod-speed states: a clock or lane rate the panel does not take gives a blank, torn or flickering screen; with a runtime trial the revert is one more write, with a boot dtb it is a unit that boots with adb only.

## 4. Design: one system writer, OHU only reads
- **Order (head lead):** first make the declared 60 MHz real (about 52 Hz), then overclock. Whether the runtime knob can do step 1 at all is the first experiment on 198.
- **Writer:** a root helper in the ROM (same family as `qf001_touchrate`), e.g. `qf001_displayrate`, driven by the framework's TrialManager as a trial feature `display_hz`: 15 s trial, confirm in CarSettings, auto-revert, re-applied by the system at boot.
- **Do not copy his runtime DTB builder blindly:** ship **fixed, measured description blobs per verified timing** (one per allowed rate, made and checked on 198) instead of building from `/sys/firmware/fdt` at run time; the helper refuses unless panel name AND porches AND current clock match a known row.
- **Safeguards (all required before a trial can run):** no change while the screen is off, a call is active, or the **reverse-camera / DVR view is shown** (❓ which property or event says so on A14; he uses `CameraReturn.isCameraShown`, an app-side flag); a persistent «switching» flag file cleared only after read-back, and a boot that finds it set reverts to stock and disables the feature (his idea, keep it);
  never at ACC_ON race: wait until the display service is up; never touches a panel other than the verified one.
- **Key (DRAFT registry row, head lead's gate):** `persist.sys.qf001.display_hz`, USER, persist; absent/`0` = factory timing; a value = the confirmed mode id (names to be agreed with the helper, e.g. `1` = first verified raised mode). **Writer: the helper/TrialManager only.** Readers: CarSettings (row state), OHU.
- **OHU:** needs nothing from it to run. `VsyncClock` and the resampler already measure the real period; OHU may read the key only to show the state. No OHU code until the key exists. Volodymyr's switch stays hidden in `codos` (`screenFastRefresh` row to be hidden and listed in `ROOT_TO_SYSTEM.md` when his commit is merged).

## 5. What in `f758d6ab6` is worth porting into codos (not merged yet, head lead's order)
| part | verdict |
|---|---|
| accent colour: `persist.sys.wright.highlight_color` read-only (`AccentColor.kt`, `AccentTint.kt`, `SettingsPalette`, `HomeUiHelper`, splash logo) | **yes**, a read of a system value is exactly the SSOT rule; check the key against the registry, check that it does not write |
| `ScreenRefresh.kt`, `PanelDescription.kt`, `DisplayPowerTool.kt`, the 90 Hz switch | **no in codos**: root and kernel-node writes belong to the system; keep his code inert (it already returns on `CODOS`), hide the row, add a `ROOT_TO_SYSTEM.md` row |
| `App.kt` change (139 lines) | merge by hand: it touches the block we moved into `startFeaturesThatNeedSettings()`; **his new `applyAtStart` calls must go there, not into `onCreate`** (the tripwire `AppDirectBootTest` fails otherwise) |
| `proguard-project.txt` (3 lines), `BaseActivity`, `CameraReturn`, `MainActivity`, `HomeUiHelper`, `OnboardingActivity` small edits | review at merge; none is root |
His branch is based on `bcf64ff06`: it **lacks codos.3-6** (the diff shows our files as deletions), so merge, never overwrite.

## 6. Open
- Read the cod-speed side: can `load_lcddtb` correct the dpi-clock divider (step 1)? Experiment only on 198 with the head lead's gate, with a revert write ready.
- Name the camera/DVR-shown signal for the helper's guard.
- Registry row (DRAFT) and the trial-feature entry in `HWC_CONTRACT.md` (head lead).
