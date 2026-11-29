# Note for Volodymyr: one red test, 100 missing translations (28.11.2026)

`gradlew :app:testCodosDebugUnitTest` (and the same test in the other flavors) fails on your merge `bcf64ff06` / `f6b6feb1a`:

    SettingsStringLimitsTest > every help and summary key a row uses exists in every locale FAILED
    missing translations (100)

The four keys below are used by the rows `appFade` and `hideStatusBarButtons`, exist only in `app/src/main/res/values/strings.xml`
(lines 613-625) and are missing in **all 25 locale folders**: `values-ar, -cs, -de, -es, -es-rES, -fr, -hi, -hu, -in, -it, -ja, -ka, -ko, -nl, -pl,
-pt-rBR, -pt-rPT, -ro, -ru, -th, -tr, -uk, -vi, -zh-rCN, -zh-rTW` (4 keys x 25 = 100).

| key | English source |
|---|---|
| `app_fade_summary` | Fades apps in and out, on the whole unit. |
| `app_fade_help` | Replaces the unit's app animations with fades, through a small system overlay installed as a Magisk module, and runs the transitions at normal speed. Needs root. Restart the unit after turning it on or off. Turning it off restores the previous speed. |
| `status_bar_buttons_summary` | Takes the two buttons off the unit's status bar. |
| `status_bar_buttons_help` | Removes the Home and Back buttons from the status bar in every app, through a small system overlay installed as a Magisk module. Needs root. The first time, restart the unit to finish; after that it switches at once. Make sure the unit has another way Home, and another way back in apps that have none of their own. |

Notes:
- The other keys of those two features (`app_fade`, `app_fade_restart`, `status_bar_buttons`, ...) are not checked by the test; check whether they are translated too.
- On CoD OS (`codos` flavor) both rows are hidden and the overlays are never installed (no root there, the ROM owns animations and the status bar), so nothing of this is
  shown to a CoD user; the translations are needed only to make the test green for every flavor.
- Nothing here was translated by us, to avoid putting machine text in your locale files without your review.
