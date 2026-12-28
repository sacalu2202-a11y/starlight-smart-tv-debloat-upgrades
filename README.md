# Starlight Smart TV — debloat + upgrades

Tot ce am făcut ca un televizor **Starlight 24DM6500** (Android 7, placă CVTE **TP.MT5510S.PB818**, 800 MB RAM) să meargă repede și să fie util: debloat, launcher propriu cu TV online, telecomandă pe telefon și note despre API-ul ascuns CVTE.

> *English summary below.* Dacă folosești un asistent AI (Claude, ChatGPT etc.), dă-i fișierul [`AGENTS.md`](AGENTS.md): are tot contextul tehnic într-un singur loc.

Multe televizoare ieftine (Starlight, Vortex, Allview, NEI, Kiano, Sharp/Hitachi din gama de buget etc.) folosesc aceeași platformă CVTE MT5510/MT9602, așa că o mare parte din ce e aici ar trebui să meargă și pe ele. **Verifică întâi cu `adb shell pm list packages | grep cvte`.**

**Ai un TV box Android ieftin, nu un televizor CVTE?** Vezi [mai jos](#tv-box-generic). Aceeași aplicație merge pe amândouă.

## Ce găsești aici

| Folder | Ce e |
|---|---|
| [`debloat/`](debloat) | Liste de aplicații de dezactivat, pe etape (1 = sigur … 4 = riscant), scripturi de dezactivare / restaurare, limitare rulare în fundal |
| [`launcher2/`](launcher2) | **TV Lite 2** — launcher nou (≈100 KB): surse TV/HDMI cu imagine live mică (PIP), TV online cu 121 canale gratuite, ghid TV (EPG), „Continuă” (ultimul canal / ultimul clip SmartTube), canale și aplicații favorite, vreme, screensaver, panou rapid (mod imagine/sunet, luminozitate, stinge ecranul), **tastatură proprie pentru telecomandă, opțională** (QWERTY cu ă â î ș ț, cifre/simboluri; se pornește din Panou rapid), server pentru telecomanda de pe telefon |
| [`tvbox/`](tvbox) | Liste și scripturi pentru un TV box generic (Allwinner „TV98”) |
| [`remote-phone/`](remote-phone) | **TV Lite Remote** — aplicație Android pentru telefon, cu mai multe televizoare: D-pad, glisare, tastatură, mouse/touchpad, Pauză/derulare, volum, mod imagine/sunet, lumină de fundal, favorite (ține apăsat), notificare cu volum și Pauză când e în fundal, asociere cu cod de 4 cifre |
| [`launcher/`](launcher) | TV Lite 1 — prima versiune, foarte simplă (20 KB) |
| [`piptest/`](piptest) | Test minim pentru fereastra video mică (PIP) prin API-ul CVTE |
| [`apk/`](apk) | APK-uri gata compilate (și la [Releases](../../releases/latest), mai ușor de descărcat de pe telefon) |
| [`canale.m3u`](canale.m3u), [`stiri.m3u`](stiri.m3u) | Liste IPTV cu canale românești **gratuite și legale** (din [iptv-org](https://github.com/iptv-org/iptv), filtrate) |
| [`docs/`](docs) | [API-ul CVTE](docs/CVTE-API.md), [probleme și soluții](docs/PROBLEME-SI-SOLUTII.md) |

## Pornire rapidă

1. **Activează ADB:** Factory Menu → Debug → `ADB ENABLE = ON` (modul de intrare în meniul de service diferă de la model la model — caută „CVTE factory menu” + modelul tău). Pe acest TV `ro.adb.secure=0`, deci nu cere confirmare.
2. Pe laptop: `adb connect IP-ul-televizorului:5555`
3. **Debloat** (ia-o pe etape și repornește TV-ul după fiecare):
   ```bash
   cd debloat
   TV=192.168.1.50:5555 ./dezactiveaza.sh 1    # înlocuiește cu IP-ul tău
   TV=192.168.1.50:5555 ./restaurare.sh        # dacă ceva nu merge: reactivează tot
   ```
   Citește întâi [`debloat/nu_atinge_note.txt`](debloat/nu_atinge_note.txt). Se folosește doar `pm disable-user` (reversibil), nu dezinstalare.
4. **Launcher:**
   ```bash
   adb install apk/tvlite2.apk
   adb shell cmd package set-home-activity --user 0 ro.tvlite2/.Main
   # opțional, pentru „Continuă SmartTube” și Home/Înapoi de pe telefon:
   adb shell settings put secure enabled_accessibility_services ro.tvlite2/ro.tvlite2.StWatch
   adb shell settings put secure accessibility_enabled 1
   # pentru tastatura TV Lite (pe ecran și de pe telefon):
   adb shell pm grant ro.tvlite2 android.permission.WRITE_SECURE_SETTINGS
   ```
   Lista de canale e inclusă în aplicație. Orașul pentru vreme se alege din **Panou rapid (tasta MENU) → Vremea: oraș**. Tot acolo: **Tastatură pe ecran: Google / TV Lite** (implicit Google; tastatura sistemului e „persistentă”, deci rămâne pornită oricum și nu se câștigă memorie înlocuind-o).
5. **Telecomanda pe telefon:** pe TV Lite 2 apasă OK pe **Telefon** (sus) și scanează codul QR, sau instalează `apk/tv-lite-remote-telefon.apk` pe telefon (Android 8+). Pune telefonul și TV-ul în aceeași rețea Wi-Fi, apoi introdu codul afișat pe TV. Pentru încă un televizor: apasă pe numele lui, sus în dreapta → **Adaugă televizor**.

Înapoi la launcherul original: `adb shell cmd package set-home-activity --user 0 cn.zeasn.launcher.vstoresubclient.cvte/com.zeasn.smart.tv.ui.WelcomeActivity` (dacă nu l-ai dezactivat la etapa 4).

## TV box generic

TV Lite 2.2 recunoaște singur dacă rulează pe un televizor CVTE sau pe un TV box obișnuit. Pe box ascunde sursele, modurile de imagine/sunet și luminozitatea, iar interfața se potrivește singură pe ecran. Testat pe un box „TV98” (Allwinner, 2 GB RAM, scrie Android 14, dar e Android 10).

```bash
export TV=192.168.1.60:5555          # IP-ul boxului tău
adb connect $TV
adb -s $TV install apk/tvlite2.apk
adb -s $TV install apk/tvlite1.apk   # launcher de rezervă
adb -s $TV shell pm grant ro.tvlite2 android.permission.WRITE_SECURE_SETTINGS   # telecomanda din telefon
adb -s $TV shell cmd package set-home-activity ro.tvlite2/.Main
cd tvbox && ./dezactiveaza.sh 1      # citește întâi lista; înapoi cu ./reactiveaza.sh 1
```

Launcherul din fabrică (etapa 4) se dezactivează **ultimul**, după ce ai încercat butonul Acasă și o repornire. Numele boxului se schimbă din Panou rapid → **Numele televizorului**.

Listele din `tvbox/` sunt pentru TV98. Pe alt box compară-le cu `pm list packages` înainte. Dacă te ajută un asistent AI, dă-i [`docs/TV-BOX-LLM.md`](docs/TV-BOX-LLM.md).

> Versiunea 2.2 a fost testată pe TV box, dar **încă nu pe televizorul Starlight**. Pentru CVTE, ultima versiune testată e la [release-ul v1.0](../../releases/tag/v1.0).

## Compilare

Fără Gradle și fără Android Studio: doar `aapt2`, `javac`, `d8`, `apksigner`. Fiecare folder are un `build.sh` care caută uneltele în `../tools`:

```
tools/jdk-17.x/                        # orice JDK 17 (ex. Eclipse Temurin)
tools/sdk/build-tools/34.0.0/
tools/sdk/platforms/android-28/android.jar
```

Le poți instala cu Android `cmdline-tools`: `sdkmanager --sdk_root=tools/sdk "build-tools;34.0.0" "platforms;android-28" "platforms;android-35"` (android-35 doar pentru aplicația de telefon). Compilează întâi `remote-phone`, apoi `launcher2` (launcherul include aplicația de telefon pentru codul QR). La prima compilare `build.sh` generează o cheie de semnare nouă (cheile mele nu sunt publicate, deci un APK compilat de tine nu se poate instala peste unul din `apk/` fără dezinstalare).

## Avertisment

Folosești totul pe propria răspundere. Dezactivarea aplicațiilor de sistem e reversibilă (`restaurare.sh`), dar nu atinge niciodată `com.cvte.*`, `mediatek`, setările, interfața sistemului sau tastatura. Listele IPTV conțin doar fluxuri publicate gratuit de televiziuni; dacă vreunul încetează să mai fie gratuit, scoate-l.

---

## English summary

Debloat scripts, a custom launcher and a phone remote for the **Starlight 24DM6500** smart TV (Android 7.0, CVTE TP.MT5510S.PB818 board, MediaTek MT5510, 800 MB RAM). Many budget TVs use the same CVTE platform, so most of this should transfer.

- **`debloat/`** — staged package lists (1 = safe … 4 = risky) + scripts using `pm disable-user` (reversible with `restaurare.sh`). A tiny `app_process` tool (`readucere/`) restores a system app removed with `pm uninstall -k --user 0`, since Android 7 lacks `pm install-existing`.
- **`launcher2/` (TV Lite 2)** — a ~100 KB launcher with no external libraries: switches inputs and shows live HDMI/antenna picture-in-picture through the hidden **CVTE TV API** (no TIF needed), built-in IPTV player with a local HTTPS/HLS fixing proxy (Android 7 lacks Let's Encrypt roots), EPG from epgshare01, "continue watching" for SmartTube via an AccessibilityService, weather (Open-Meteo, city selectable), picture/sound mode & backlight control, and a TCP server for the phone remote (UDP discovery, 4-digit pairing, invisible IME for text input).
- **`remote-phone/`** — Android phone app: D-pad, keyboard, touchpad mouse.
- **Generic TV boxes** — the same launcher APK detects non-CVTE devices, hides TV-only features and rescales its UI. Lists/scripts in `tvbox/`; the porting guide for LLMs is **`docs/TV-BOX-LLM.md`**. Version 2.2 was tested on the box, not yet on the Starlight TV.
- **`docs/CVTE-API.md`** — how to call the CVTE service (`com.cvte.tv.api.TV_API_SERVICE`) by reflection: input sources, PIP window, picture/sound modes, backlight. **`docs/PROBLEME-SI-SOLUTII.md`** — gotchas (Android 7 dropping accessibility services at boot, `am force-stop` side effects, etc.).
- **`AGENTS.md`** — a dense English context file to hand to an LLM helping with a similar TV.

Code comments and UI are in Romanian. Build with plain `aapt2`/`javac`/`d8` (see `build.sh`). Use at your own risk. License: MIT.
