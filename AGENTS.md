# Context for AI assistants (LLMs)

> **Generic Android TV box (no CVTE board, e.g. Allwinner "TV98")?** Read [`docs/TV-BOX-LLM.md`](docs/TV-BOX-LLM.md) first: what was changed, how to adapt it, what to check. Everything below describes the CVTE TV.

You are helping someone modify a budget Android smart TV. This file is the dense technical context; human docs are in Romanian (`README.md`, `docs/`). Code comments and UI strings are Romanian.

## Reference device

- Starlight 24DM6500, Android 7.0 (API 24), armeabi-v7a, ~794 MB RAM (~425–480 MB available after debloat).
- Board CVTE TP.MT5510S.PB818 (MediaTek MT5510), panel V236BJ1 1080p, firmware 2019-07-03.
- ADB over network on port 5555, enabled in Factory Menu → Debug → `ADB ENABLE=ON`; `ro.adb.secure=0` (no auth prompt). `adb root` is not available to us.
- Original launcher: Zeasn (`cn.zeasn.launcher.vstoresubclient.cvte`). GMS present but broken (Play Store can't install: `RESOLUTION_REQUIRED`). System WebView 51, not updatable.
- Other budget TVs on CVTE MT5510/MT9602 boards likely share most of this. Check `pm list packages | grep -E 'cvte|zeasn'` first.

## Hard rules learned on this device

- Debloat only with `pm disable-user --user 0` (reversible). Never touch `com.cvte.*`, `*mediatek*`, `com.android.settings`, `com.android.systemui`, the IME, content providers, or `com.example.user.myapplication` (= FallbackHome/direct boot on this firmware).
- Persistent system apps ignore disable; use `pm uninstall -k --user 0`. Android 7 has no `pm install-existing` and `pm hide` is denied; restore with `debloat/readucere/readu.jar` (app_process calling `IPackageManager.installExistingPackageAsUser`).
- Never `pm install -r` an odexed /system APK (fails "code is missing" and drops the package until reboot).
- Disabling a HOME-capable package clears the default launcher → re-run `cmd package set-home-activity`.
- `BOOT_COMPLETED` is unreliable on this firmware (not delivered at first; later observed arriving a few seconds after boot once a directBootAware component existed). Don't depend on it.
- Android 7 removes a non-encryption-aware app's accessibility service from `enabled_accessibility_services` at every boot; `am force-stop` on the app also removes it. Re-add via `settings put secure ...` (app holds `WRITE_SECURE_SETTINGS` granted with `pm grant`).
- Use `adb shell -n` inside `while read` loops.

## CVTE TV API (the key to input switching and PIP)

TIF (`TvInputManager`) does nothing on this TV, so generic launchers can't switch inputs. Bind `com.cvte.tv.api.TV_API_SERVICE` in package `com.cvte.tv.api.impl`, `ITvApiManager$Stub.asInterface(binder)` via reflection (classes are in BOOTCLASSPATH `cn.cvte.tv.api.jar`). Sub-APIs: `getTVApiSystemInputSource` (list/set input; ids TV=0 AV=1 HDMI1=2 HDMI2=3), `getTVApiScreenWindow` (`eventScreenWindowSetPipValue(x,y,w,h)` in 1920×1080 px, `SetFull`, `Mute(bool)`), `getTVApiPictureControl`, `getTVApiSoundEq`, `getTVApiSystemBacklight` (`eventSystemBacklightEnable(false)` = screen off, audio on; `eventSystemBacklightDimmingPWM{Get,Set}Duty` 0–100 = the menu's "Backlight" level — there is no other backlight-level call, `MtkTvConfig` is blocked for apps by `/dev/mtal_system` permissions, and PICTURE_BRIGHTNESS is picture brightness, not backlight), `getTVApiSoundSpeakerOut` (`eventSoundSpeakerOut{Get,Set}Volume` 0–100, `IsMute/SetMute`). **Programmatic `AudioManager` volume changes are NOT audible on this TV**; only real volume key events get synced to the MTK volume by a CVTE agent, so set speaker volume via the CVTE API (and mirror it into STREAM_MUSIC). Full fullscreen TV: after setting the input, start `ACTION_MAIN` + category `android.intent.category.TV_HOME` + extra `isLauncherGoToTv=true` (handled by `com.cvte.tv.androidsetting`). PIP: translucent window format + a cleared (transparent) hole where the hardware video plane shows through. Events: `addNotifyListener` with an own Binder (descriptor `com.cvte.tv.api.aidl.INotifyListener`, txn 1 = String + Bundle); `notifySystemSignalChange` only for the active input (transition LOST after every switch); PlugInOut is never sent and other ports cannot be probed without switching, so the launcher shows signal + a "switch?" prompt only for the last-used input. Details: `docs/CVTE-API.md`; code: `launcher2/src/ro/tvlite2/Tv.java`.

## Repo map

- `launcher2/` TV Lite 2 (`ro.tvlite2`), single-activity launcher, no libraries, programmatic UI. Files: `Main` (UI, home, TV Online player, guide, weather, quick panel), `Tv` (CVTE), `Channels` (M3U parser), `Proxy` (127.0.0.1 HTTP→HTTPS/HLS proxy with bundled roots `assets/roots.pem`, because Android 7 lacks ISRG/new roots), `Epg` (epgshare01 RO1 XMLTV → `files/epg.tsv`), `StWatch` (AccessibilityService: SmartTube now-playing, global HOME/BACK, cursor overlay, `dispatchGesture` taps), `Remote` (UDP 47810 discovery "TVLITE?", TCP 47811 JSON lines, 4-digit pairing → token; per-phone fg/bg state — our IME is only forced while a phone app is in the foreground; commands key/vol/mute/text/apps/launch/src/iptv/quick/pic/snd/bklt/bl/fav; header shows connected phones), `RemoteIme` + `Kb` (the default IME: invisible while a phone is connected — injects keys/text from the phone — otherwise shows an on-screen D-pad keyboard drawn by `Kb`, QWERTY with Romanian diacritics + symbols page; keys handled in `InputMethodService.onKeyDown`; opt-in via pref `ownKb`, default off; LatinIME is a persistent app, so replacing it saves almost no RAM), `PairActivity`, `Dev` (device detection, id/name/capabilities, UI scaling), `Qr` + `QrActivity` (QR screen that serves the bundled phone APK over LAN), `Weather` (Open-Meteo; city chosen in quick panel via Open-Meteo geocoding; prefs `wxCity/wxLat/wxLon/wxTz`).
- `remote-phone/` phone app `ro.tvlite.remote` (several TVs, functions shown per TV; minSdk 26, built against android-35): cached home for instant start, Buttons/Swipe/Keyboard/Mouse tabs, media keys, picture & sound panel, long-press favorites, foreground-service notification (Vol−/Pause/Vol+) that keeps the link while in background (20 min idle).
- `tvbox/` package lists and scripts for the generic Allwinner box.
- `debloat/` `etapaN.txt` package lists (1 safe → 4 risky: Zeasn launcher/services, Play Store, GSF), `dezactiveaza.sh N`, `restaurare.sh`, `limiteaza_fundal.sh` (`appops RUN_IN_BACKGROUND ignore` for `fundal.txt`).
- `canale.m3u` 121 free, legal Romanian channels filtered from iptv-org (pirate restreams of pay channels excluded); `tvg-id` for EPG on ~54.
- Build: `build.sh` per app; plain `aapt2 compile/link` → `javac -source 8` → `d8 --min-api 21` → `zipalign` → `apksigner`; tools expected in `../tools` (JDK 17, build-tools 34.0.0, platform android-28). No Gradle. Build `remote-phone` before `launcher2`: the launcher bundles its APK for the QR screen.

## Testing tips

`uiautomator dump` + `input tap` to drive UI; dialog buttons with the soft keyboard open don't take D-pad. After `adb install -r`, press Home twice (the CVTE TV activity can sit behind and grab keys), and an old process may still hold port 47811 (`echo '{"t":"quit"}' | busybox nc -w 2 127.0.0.1 47811`). More: `docs/PROBLEME-SI-SOLUTII.md`.
