# Probleme întâlnite și soluții

## Sistem (Android 7, CVTE)

- **Când dezactivezi sau dezinstalezi un launcher, Android uită launcherul implicit.** Pune-l la loc: `adb shell cmd package set-home-activity --user 0 ro.tvlite2/.Main` (`dezactiveaza.sh` face asta automat).
- **Scripturile cu `while read` + `adb shell` mănâncă restul listei** → folosește `adb shell -n`.
- **Magazin Play nu instalează** (GMS: `RESOLUTION_REQUIRED`). Instalează APK-uri direct sau folosește Aurora Store.
- **WebView-ul de sistem e versiunea 51 și nu se poate actualiza** (se acceptă doar `com.android.webview` semnat de producător) → aplicațiile cu interfață web modernă apar goale.
- **Aplicațiile „persistente” de sistem (ex. EShare) pornesc chiar dezactivate.** Singura soluție: `pm uninstall -k --user 0 <pachet>` (păstrează APK-ul în /system). Android 7 nu are `pm install-existing`; pentru readucere folosește `debloat/readucere/readu.jar` (`restaurare.sh` o face).
- **Nu face niciodată `pm install -r` pe un APK odexat din /system**: eșuează cu „code is missing” și pachetul dispare din PackageManager până la repornire.
- **`BOOT_COMPLETED` ajunge târziu și nu e de încredere** pe acest firmware: la început nu ajungea deloc la TV Lite 2; după ce serviciul de accesibilitate a primit `directBootAware="true"` a ajuns (câteva secunde după pornire). Nu te baza pe el: TV Lite 2 își repară starea și din `Main.onCreate/onResume`.
- **Rezoluția (`wm size`) am lăsat-o neschimbată**: panoul (V236BJ1) e nativ 1080p, iar API-ul CVTE lucrează în coordonate 1920×1080.

## Servicii de accesibilitate

- **Android 7 scoate serviciul de accesibilitate al unei aplicații din `enabled_accessibility_services` la fiecare pornire** dacă aplicația nu e „encryption-aware” (în jurnal: *non-encryption-aware*). `directBootAware="true"` pe serviciu nu a fost suficient. Soluția din TV Lite 2: launcherul îl adaugă la loc la fiecare pornire (`Remote.selfHeal()`), folosind permisiunea `WRITE_SECURE_SETTINGS` dată prin `pm grant`.
- **După `adb install -r`, serviciul de accesibilitate poate rămâne blocat** (trecut în setări, dar `dumpsys accessibility` arată `services:{}`): Android 7 îl ține în starea „se conectează” până la repornire. Comutarea `accessibility_enabled` nu ajută; repornește TV-ul.
- **Bara de volum CVTE apare doar la tastele IR.** Când volumul vine din cod (telefon), TV Lite 2 desenează propria bară printr-o fereastră `TYPE_ACCESSIBILITY_OVERLAY` din StWatch, deci apare peste orice aplicație.
- **`am force-stop` pe o aplicație cu serviciu de accesibilitate îl scoate din lista de servicii active.** Repune-l cu `settings put secure enabled_accessibility_services ...` + `accessibility_enabled 1`.

## Instalare / testare prin ADB

- După `adb install -r`, **aplicația TV a producătorului (`TvSettingActivity`) poate rămâne în spate și să fure tastele** până se repornește launcherul → apasă Home de două ori și așteaptă.
- După `adb install -r` poate rămâne **un proces vechi care ține portul 47811** (sau două procese ale aplicației). Cere-i să se închidă:
  `adb shell 'echo "{\"t\":\"quit\"}" | busybox nc -w 2 127.0.0.1 47811'` — sau repornește TV-ul.
- `adb shell input tap` pune interfața în modul touch: primul `DPAD_CENTER` doar dă focus.
- `adb shell input keyevent --longpress` e prea scurt pentru `ListView`; TV Lite 2 detectează apăsarea lungă în `dispatchKeyEvent` (repeat / `FLAG_LONG_PRESS`).
- Butoanele din dialoguri, cu tastatura deschisă, nu primesc D-pad: folosește `uiautomator dump` + `input tap` pe coordonate.

## Redare IPTV pe Android 7

- `MediaPlayer` de pe Android 7 eșua la majoritatea fluxurilor: **lipsesc certificatele rădăcină noi** (Let's Encrypt ISRG etc.) și unele liste HLS au grupuri `AUDIO` care nu există. Soluție: un proxy local pe `127.0.0.1` (`launcher2/src/ro/tvlite2/Proxy.java`) cu certificate incluse (`assets/roots.pem`) care rescrie și listele HLS.
- SmartTube nu își publică sesiunea media (`active=false`), deci `NotificationListener` / `MediaSession` nu văd ce rulează. TV Lite 2 citește titlul și timpul din interfața SmartTube cu un `AccessibilityService` limitat la pachetele SmartTube, apoi găsește clipul prin căutare pe YouTube.

## Ghid TV (EPG)

- Sursă: [epgshare01](https://epgshare01.online/) `epg_ripper_RO1.xml.gz` (~1,8 MB), descărcat la 8 ore, filtrat pe `tvg-id`-urile din listă (~2000 de emisiuni, ~9 s pe acest TV).

## Pornire și sleep

- Butonul de oprire de pe telecomandă = **sleep** (suspendare în RAM): `SCREEN_OFF`, apoi după ~12 s `PM: suspend entry`. La trezire vine `SCREEN_ON` în ~0,15 s și sistemul reia aplicația de dinainte. Ținut apăsat lung = „oprire alimentare” = pornire de la zero la următoarea aprindere.
- La pornirea de la zero, firmware-ul deschide aplicația TV (`TV_HOME`) pe ultima sursă; `BOOT_COMPLETED` vine ~3 s mai târziu. TV Lite 2 (opțiunea „Pornire de la zero”, implicit launcher) deschide atunci launcherul, încă o dată după 4 s. Testat: merge.
- **De reparat:** opțiunea „Trezire din sleep → launcher” (`wakeHome`, `StWatch` ascultă `SCREEN_ON`) încă nu merge — televizorul revine tot unde era. De verificat cu logurile: dacă `SCREEN_ON` ajunge la `StWatch` după instalare, dacă cei 500 ms sunt prea puțini față de reluarea `TvSettingActivity`.
