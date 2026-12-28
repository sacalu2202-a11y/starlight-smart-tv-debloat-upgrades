# Porting TV Lite 2 to a generic Android TV box (guide for LLMs)

You are helping someone do on a cheap Android TV box what this repo did on a CVTE TV: debloat, custom launcher, phone remote. This file says what was changed for the first box, why, and how to repeat it on another one. The user may not be a programmer: work in stages, say what each step does and whether it is reversible, and let them try it before the next stage. UI strings and code comments are Romanian.

Labels used below: **[verified]** = observed on the reference box; **[assumption]** = check it on yours.

## 1. Reference box

"TV98", sold as Android 14. **[verified]** it is Android 10 (`ro.build.version.sdk`=29) with a December 2019 security patch; Allwinner `sun50iw9p1`, 2 GB RAM, `armeabi-v7a` userland, test-keys build, vendor Oranth. ADB over network was open without authorization, and `/system/xbin/su` works from the ADB shell (`su 0 cmd`).

Never trust the "About" screen. Start with read-only checks:

```bash
adb connect IP:5555
adb shell getprop ro.build.version.sdk; adb shell getprop ro.product.cpu.abilist
adb shell wm size; adb shell wm density
adb shell pm list packages -f; adb shell pm list packages -d
adb shell pm list packages | grep -E 'cvte|zeasn'     # any hit: it may be a CVTE TV, use AGENTS.md
adb shell cmd package query-activities --brief -a android.intent.action.MAIN -c android.intent.category.HOME
```

Save that output, plus `settings list global|secure|system`, before changing anything.

## 2. What differs from the CVTE TV

| Topic | CVTE TV (Starlight) | Generic box |
|---|---|---|
| Inputs, PIP, picture/sound mode, backlight | hidden CVTE service | none; hide the features |
| UI size | 1080p @ 240 dpi = 1280x720 dp | 1080p @ 320 dpi = 960x540 dp, so the layout overflowed |
| Volume | CVTE speaker API | plain `AudioManager` works, 0-15 |
| Default launcher | firmware opens the TV app at boot | system opens the default HOME |
| `pm hide`, root | not available | root available on this firmware |

## 3. What was changed in the code

One APK serves both device types. Do not fork it; add a capability.

- **`launcher2/.../Dev.java`** is the only place that decides what the device is.
  - `cvte(ctx)`: package `com.cvte.tv.api.impl` is installed and enabled.
  - `describe(ctx)`: `id` (random, stored in pref `devId`), `name` (pref `devName`, editable in the quick panel), `model`, `caps`.
  - `scale()` / `scaled()`: override `densityDpi` with `longest side * 160 / 1280`, so the UI is always laid out for 1280x720 dp. It is called from `attachBaseContext` of every activity and service that draws. It is a no-op on the Starlight (already 240 dpi).
- **`Main.java`**: rows and buttons that need CVTE are wrapped in `if (Dev.cvte(this))`. `selectInput()` returns early on a box; otherwise "last used = HDMI" would be saved and the live tile would stay stuck.
- **`Wake.java`**: does not force the launcher at boot on a box; the system already opens the default HOME.
- **`Remote.java`**: ignores `src pic snd bright bklt bl` when the device is not CVTE.
- **`StWatch.java`**: pointer moves are merged and drawn once per frame.
- **`Qr.java`, `QrActivity.java`**: QR screen (header "Telefon" or quick panel). A tiny HTTP server on port 47812 serves one page and the bundled phone APK, only while that screen exists.
- **`launcher/` (TV Lite 1)**: same detection and scaling; kept as the backup launcher.

### Phone protocol additions (backward compatible)

- Discovery: send UDP `TVLITE?2` to port 47810. New launchers answer `TVLITE2 47811 {"id","name","model","caps"}`; old ones answer `TVLITE 47811 <name>`. `TVLITE?` still gets the old reply.
- The TCP `ok` message carries the same fields. **Missing `caps` means an old CVTE build: show everything.**
- Capabilities: `iptv st apps vol media kb mouse` everywhere, plus `src pic snd bright bklt bl` on CVTE.

### Phone app (`remote-phone`)

- Pref `tvs` is a JSON list, one entry per TV: `{k,id,host,token,name,model,caps}`; `cur` is the selected one. A single TV saved by version 1.1 is migrated without a new pairing.
- Before sending a saved token, `Conn.probe()` checks over UDP who is at that address, because DHCP can hand it to another TV. If nobody answers the probe, it connects anyway.
- Caches are per TV, and all UI state is reset on a switch.

## 4. Order of work on a new box

1. **Back up and inventory** (section 1). Classify packages. Decompile suspicious vendor apps with `jadx`, and report what the code can do separately from what you saw it do.
2. **Debloat in stages** with `tvbox/dezactiveaza.sh N`. The lists are for the TV98; compare them with the box's own package list first. Only `pm disable-user` is used.
   - 1: vendor updaters, vendor store, remote reporting. The box then gets no vendor updates.
   - 2: unused apps, including streaming apps. Remove from the list what the user wants to keep.
   - 3: YouTube, once SmartTube works.
   - 4: stock launcher, last.
3. **Install** TV Lite 2 and TV Lite 1. Test with the stock launcher still as default.
4. **Phone link**: `pm grant ro.tvlite2 android.permission.WRITE_SECURE_SETTINGS`. The app then enables its own accessibility service, which gives Home/Back, the pointer and "Continue SmartTube". Ask the user to confirm that the physical remote still works.
5. **Default launcher**: `cmd package set-home-activity ro.tvlite2/.Main`, press Home, reboot, check again. Only then stage 4.
6. Optional: `tvbox/ecran.sh 1080`, `tvbox/animatii.sh oprit`.

Do not disable on this box: `com.android.tv.settings` (contains `FallbackHome`, needed at boot), `com.android.systemui`, the keyboard, `com.google.android.gms`, the vendor Bluetooth remote package (`com.oranth.bluetoothremote`), `com.google.android.katniss` and `com.google.android.tv.remote.service` if the remote's microphone matters.

## 5. Gotchas

- **[verified]** `pm disable-user` is lost if you reboot within about 10 s. Android writes `package-restrictions.xml` late: wait 15 s and `sync`.
- **[verified]** Some packages silently refuse to be disabled (APKPure here). Re-read `pm list packages -d` instead of trusting the output.
- **[verified]** Wi-Fi broadcast did not reach this box, so discovery also asks each address of the /24 by unicast. Test discovery with a real phone, not only on the box itself.
- **[verified]** This box's Wi-Fi sometimes takes 1-4 s to answer. Wi-Fi power saving was tested on/off repeatedly and made no clear difference; the cause is unknown.
- **[verified]** Phones with 120 Hz screens deliver touch moves faster than every 16 ms. A `removeCallbacks` + `postDelayed(16)` pair therefore never fired until the finger stopped. Throttle, do not debounce.
- **[verified]** `uiautomator dump` sometimes returned the window behind a dialog. Confirm with a screenshot.
- **[verified]** Launching `Main` with remote extras needs the action `ro.tvlite2.REMOTE`.
- The timezone was wrong from the factory (`Asia/Shanghai`), which breaks the TV guide times.

## 6. Security notes for this firmware

Findings from decompiling, on one unit:

- `com.oranth.deviceinforeport` contains code to fetch commands from the vendor's server over plain HTTP, run scripts, upload files and logs, lock and reset the device. No sign that this had been used was found.
- `com.oranth.upgradeapplication` contains code to install apps without asking when the server says so.
- Several preinstalled streaming apps were signed with the public Android test key, not the publisher's key. Advise against logging in to them.
- Native binaries were not analysed, so debloating does **not** prove the box is clean. ADB and root stay open to the local network. Suggest a guest network and no important passwords or payment cards.

## 7. Not done / not tested

- Launcher 2.2 has not been run on the CVTE TV yet. The CVTE paths are meant to be unchanged, but test inputs, PIP and the quick panel there.
- Falling back to TV Lite 1 when TV Lite 2 is removed is expected Android behaviour, not tested.
- Android versions other than 10 on boxes, and boxes with 4K UI, are untested.
- No screen casting replacement and no HDMI-CEC (this box never got an answer over CEC).
