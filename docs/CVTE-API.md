# API-ul ascuns CVTE (televizoare CVTE MT5510 / Android 7)

Totul e testat pe Starlight 24DM6500 (placă TP.MT5510S.PB818). Implementarea completă: [`launcher2/src/ro/tvlite2/Tv.java`](../launcher2/src/ro/tvlite2/Tv.java).

## De ce e nevoie de el

Launcherele obișnuite (Projectivy, Leanback, ATV Launcher) schimbă sursa prin **TIF** (`android.media.tv.TvInputManager`). Pe acest TV niciun serviciu TIF nu răspunde, deci **nu pot schimba sursa**. Launcherul original Zeasn și aplicația TV folosesc în schimb serviciul CVTE.

## Conectare

```java
Intent i = new Intent("com.cvte.tv.api.TV_API_SERVICE");
i.setPackage("com.cvte.tv.api.impl");
bindService(i, conn, BIND_AUTO_CREATE);
// onServiceConnected(name, binder):
Object mgr = Class.forName("com.cvte.tv.api.aidl.ITvApiManager$Stub")
        .getMethod("asInterface", IBinder.class).invoke(null, binder);
```

Clasele AIDL (`com.cvte.tv.api.aidl.*`) sunt în `cn.cvte.tv.api.jar`, în `BOOTCLASSPATH`, deci se pot folosi prin **reflecție** fără să le incluzi în APK. Fă toate apelurile pe un fir separat (pot bloca sute de ms).

## Ce se poate obține din manager

| Metodă pe `ITvApiManager` | Ce face |
|---|---|
| `getTVApiSystemInputSource()` | surse: `eventSystemInputSourceGetList()` → obiecte cu câmpurile `id`, `name`, `status` (ascunde `INPUT_STATUS_HIDE`); `eventSystemInputSourceSetInputSource(int id)` |
| `getTVApiScreenWindow()` | fereastra video: `eventScreenWindowSetPipValue(x, y, w, h)` (pixeli în 1920×1080), `eventScreenWindowSetFull()`, `eventScreenWindowMute(boolean)`, `eventScreenWindowReset()` |
| `getTVApiPictureControl()` | `eventGetPictureModeOptions()`, `eventGetCurrentPictureMode()`, `eventSetCurrentPictureMode(EnumModeOptionId)`; `eventPictureControlGetValue/SetValue(EnumPictureControlItem.PICTURE_BRIGHTNESS, int)` |
| `getTVApiSoundEq()` | `eventGetSoundModeOptions()`, `eventGetCurrentSoundMode()`, setare mod sunet |
| `getTVApiSoundSpeakerOut()` | **volumul real al boxelor**: `eventSoundSpeakerOutGetVolume()`, `eventSoundSpeakerOutSetVolume(int 0–100)`, `eventSoundSpeakerOutIsMute()`, `eventSoundSpeakerOutSetMute(boolean)` (vezi mai jos) |
| `getTVApiSystemBacklight()` | `eventSystemBacklightEnable(false)` = stinge ecranul, sunetul continuă; **`eventSystemBacklightDimmingPWMGetDuty/SetDuty(0–100)` = „Lumină de fundal” din meniu** (vezi mai jos) |

ID-uri surse pe acest model: **TV (antenă) = 0, AV = 1, HDMI 1 = 2, HDMI 2 = 3.**

Modul de imagine e salvat **per sursă** (ex. Android/IPTV pe `VIVID`, HDMI pe `MOVIE`).

## Volumul: atenție

Volumul Android (`AudioManager`, `STREAM_MUSIC`) **nu se aude** dacă e schimbat din cod. Ajunge în boxe doar când vine de la o tastă reală de volum: un serviciu CVTE copiază atunci valoarea în `g_audio__volume_all`. Pentru volum din aplicație (ex. telecomanda de pe telefon) folosește `getTVApiSoundSpeakerOut().eventSoundSpeakerOutSetVolume(v)`. Ca tastele telecomenzii IR să continue de la aceeași valoare, setează și `STREAM_MUSIC` la `v`.

## Luminozitate, contrast, lumină de fundal

Meniul de imagine al TV-ului scrie direct în configurația MediaTek (se vede în `logcat`, tag `TV_MtkTvConfig`):

| În meniu | Config MTK | Din API-ul CVTE |
|---|---|---|
| Luminozitate | `g_video__brightness` | `eventPictureControlSetValue(PICTURE_BRIGHTNESS, v)` |
| Contrast | `g_video__contrast` | `eventPictureControlSetValue(PICTURE_CONTRAST, v)` |
| Lumină de fundal | `g_disp__disp_back_light` | `getTVApiSystemBacklight().eventSystemBacklightDimmingPWMSetDuty(v)` |

Nu există o funcție CVTE numită „backlight level”; duty-ul PWM de dimming are aceeași valoare ca opțiunea din meniu (100 = 100). `MtkTvConfig` (din `com.mediatek.twoworlds.tv.jar`) nu se poate folosi direct dintr-o aplicație sau din `adb shell`: nu are voie la `/dev/mtal_system`. Luminozitatea din Android (`Settings.System.screen_brightness`) nu are niciun efect.

## Deschiderea ecranului TV pe tot ecranul

După `SetInputSource(id)`:
```java
new Intent(Intent.ACTION_MAIN).addCategory("android.intent.category.TV_HOME")
    .putExtra("isLauncherGoToTv", true).addFlags(FLAG_ACTIVITY_NEW_TASK);
```
`TV_HOME` e tratat de `com.cvte.tv.androidsetting` (nu de launcherul Zeasn), deci merge și după ce launcherul Zeasn e dezactivat.

## Imagine live mică (PIP) în propriul launcher

Video-ul de la antenă/HDMI e pe un **plan hardware sub interfață**. Ca să-l vezi într-un dreptunghi:

1. Activitatea ta e opacă, dar fereastra are `getWindow().setFormat(PixelFormat.TRANSLUCENT)` și în locul dorit desenezi un dreptunghi **complet transparent** (o „gaură”; vezi `piptest/src/ro/piptest/Hole.java`, `PorterDuff.Mode.CLEAR`).
2. `eventSystemInputSourceSetInputSource(id)` (aplicația TV oprește sursa când iese, deci trebuie repornită de launcher).
3. `eventScreenWindowSetPipValue(x, y, w, h)` cu coordonatele găurii, în pixeli 1920×1080.
4. La ieșire: `eventScreenWindowSetFull()`. Ca să oprești sunetul sursei când nu se vede: `eventScreenWindowMute(true)`.

## Evenimente (semnal HDMI)

`ITvApiManager.addNotifyListener(INotifyListener)` primește `onNotify(String action, Bundle extras)`. Interfața e în BOOTCLASSPATH, deci aplicația îi dă un `Binder` propriu (`attachInterface(null, "com.cvte.tv.api.aidl.INotifyListener")`, tranzacția 1: `readString`, apoi `Bundle` dacă `readInt() != 0`), învelit cu `INotifyListener$Stub.asInterface(binder)`.

- `notifySystemSignalChange` (`enumSignalStatus` = `SIGNAL_LOST` / `SIGNAL_LOCKED` / `SIGNAL_NORMAL`…) vine **doar pentru sursa pornită**. După orice comutare (și după `eventScreenWindowMute(true)` urmat de `false`) vine întâi un `LOST` de tranziție, apoi `NORMAL` în ~1 s dacă aparatul trimitea deja pe portul acela; un laptop mutat pe alt port reface legătura în 4–5 s.
- `notifySystemInputSourcePlugInOutStatus` există în API, dar firmware-ul **nu-l trimite**, iar `status` din lista de surse e mereu `INPUT_STATUS_CONNECTED`. Placa are un singur receptor HDMI activ, așa că starea porturilor nepornite nu se poate afla fără să comuți pe ele.
- `eventScreenWindowMute(true)` mută televizorul pe sursa Android (`INPUTSOURCE_APP`); cât timp e așa nu vin evenimente HDMI.

TV Lite 2 urmărește deci doar ultima sursă folosită (previzualizarea) și întreabă dacă vrei să comuți când apare semnal pe ea.

## Cum am găsit metodele

Launcherul original e odexat. API-ul e în `/system/framework/arm/boot-cn.cvte.tv.api.oat`: am extras dex-ul din `.oat` (caută antetul `dex\n035`), am corectat suma de control adler32 și l-am deschis cu [jadx](https://github.com/skylot/jadx). Numărul tranzacției pentru `getTVApiScreenWindow` e 125.
