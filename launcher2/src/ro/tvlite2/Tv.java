package ro.tvlite2;

import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.ServiceConnection;
import android.os.Handler;
import android.os.HandlerThread;
import android.os.IBinder;
import android.text.TextUtils;
import android.util.Log;

import java.util.ArrayList;
import java.util.List;

/** Serviciul TV CVTE: surse (antena/HDMI/AV) si fereastra video mica.
 *  Clasele vin din cn.cvte.tv.api.jar (in BOOTCLASSPATH), folosite prin reflectie.
 *  Toate apelurile ruleaza pe un fir separat, ca sa nu blocheze ecranul. */
final class Tv {
    static final String T = "TVLite2";

    static final class Source { int id; String name; }

    interface Listener { void onSources(List<Source> list); }

    private final Handler bg;
    private final Handler ui;
    private volatile Object src, win, pic, snd, bl, spk, sig;
    /** Ultima instanta (pentru telecomanda de pe telefon). */
    static volatile Tv inst;
    private boolean bound;
    private Listener listener;

    Tv(Handler ui) {
        this.ui = ui;
        inst = this;
        HandlerThread t = new HandlerThread("tv-api");
        t.start();
        bg = new Handler(t.getLooper());
    }

    boolean ready() { return src != null && win != null; }

    void bind(Context c, Listener l) {
        listener = l;
        try {
            Intent i = new Intent("com.cvte.tv.api.TV_API_SERVICE");
            i.setPackage("com.cvte.tv.api.impl");
            bound = c.bindService(i, conn, Context.BIND_AUTO_CREATE);
        } catch (Exception e) { Log.e(T, "bind", e); }
    }

    void unbind(Context c) {
        if (bound) try { c.unbindService(conn); } catch (Exception ignored) { }
        bound = false;
    }

    private final ServiceConnection conn = new ServiceConnection() {
        @Override public void onServiceConnected(ComponentName n, final IBinder mgr) {
            bg.post(new Runnable() { @Override public void run() {
                try {
                    Class<?> stub = Class.forName("com.cvte.tv.api.aidl.ITvApiManager$Stub");
                    Object m = stub.getMethod("asInterface", IBinder.class).invoke(null, mgr);
                    src = m.getClass().getMethod("getTVApiSystemInputSource").invoke(m);
                    win = m.getClass().getMethod("getTVApiScreenWindow").invoke(m);
                    try { pic = m.getClass().getMethod("getTVApiPictureControl").invoke(m); } catch (Throwable e) { Log.w(T, "pic: " + e); }
                    try { snd = m.getClass().getMethod("getTVApiSoundEq").invoke(m); } catch (Throwable e) { Log.w(T, "snd: " + e); }
                    try { bl = m.getClass().getMethod("getTVApiSystemBacklight").invoke(m); } catch (Throwable e) { Log.w(T, "bl: " + e); }
                    try { sig = m.getClass().getMethod("getTVApiSystemSignal").invoke(m); } catch (Throwable e) { Log.w(T, "sig: " + e); }
                    try { spk = m.getClass().getMethod("getTVApiSoundSpeakerOut").invoke(m); } catch (Throwable e) { Log.w(T, "spk: " + e); }
                    try { Quick q = readQuick(); Log.i(T, "quick: pic=" + q.picMode + " " + q.picModes + " snd=" + q.sndMode + " " + q.sndModes + " bright=" + q.brightness + " bl=" + q.backlight); } catch (Throwable e) { Log.w(T, "quick", e); }
                    try {
                        Class<?> ni = Class.forName("com.cvte.tv.api.aidl.INotifyListener");
                        Object nl = Class.forName("com.cvte.tv.api.aidl.INotifyListener$Stub").getMethod("asInterface", IBinder.class).invoke(null, notifyBinder);
                        m.getClass().getMethod("addNotifyListener", ni).invoke(m, nl);
                        Log.i(T, "notify listener ok");
                    } catch (Throwable e) { Log.w(T, "notify listener", e); }
                    final List<Source> list = sources();
                    ui.post(new Runnable() { @Override public void run() { if (listener != null) listener.onSources(list); } });
                } catch (Throwable e) { Log.e(T, "tv api", e); }
            }});
        }
        @Override public void onServiceDisconnected(ComponentName n) { src = null; win = null; }
    };

    /** Evenimente CVTE (onNotify(String action, Bundle)); clasa Stub e in BOOTCLASSPATH, deci primim apelul pe un Binder al nostru. */
    private final android.os.Binder notifyBinder = new android.os.Binder() {
        { attachInterface(null, "com.cvte.tv.api.aidl.INotifyListener"); }
        @Override protected boolean onTransact(int code, android.os.Parcel d, android.os.Parcel r, int flags) {
            if (code != 1) { try { return super.onTransact(code, d, r, flags); } catch (Exception e) { return false; } }
            try {
                d.enforceInterface("com.cvte.tv.api.aidl.INotifyListener");
                String a = d.readString();
                android.os.Bundle b = d.readInt() != 0 ? android.os.Bundle.CREATOR.createFromParcel(d) : null;
                onNotify(a, b);
            } catch (Throwable e) { Log.w(T, "notify", e); }
            if (r != null) r.writeNoException();
            return true;
        }
    };

    // ------------------------------------------------------------------ semnal HDMI
    // Placa are un singur receptor HDMI activ: televizorul anunta doar semnalul sursei pornite
    // (notifySystemSignalChange). PlugInOutStatus exista in API dar firmware-ul nu-l trimite.
    // Deci urmarim doar sursa pornita de launcher (previzualizarea = ultima sursa folosita).

    interface SignalListener { void onSignal(int id, boolean present); }

    /** Ascultatorul semnalului sursei pornite (apelat pe firul UI). */
    volatile SignalListener signalListener;
    /** Sursa pornita de noi si inca afisata (-1 = Android / necunoscut). */
    private volatile int liveId = -1;
    private volatile long lastSwitch, normalAt;

    static boolean present(String s) { return s != null && !"SIGNAL_LOST".equals(s); }

    private void report(final int id, final boolean p) {
        final SignalListener l = signalListener;
        if (l != null && id >= 0) ui.post(() -> l.onSignal(id, p));
    }

    private void onNotify(String a, android.os.Bundle b) {
        if (!"notifySystemSignalChange".equals(a) || b == null) return;
        b.setClassLoader(Tv.class.getClassLoader());
        String s = String.valueOf(b.get("enumSignalStatus"));
        if ("SIGNAL_LOCKED".equals(s)) return; // intermediar, urmeaza NORMAL
        long now = android.os.SystemClock.uptimeMillis();
        Log.i(T, "semnal " + s + " (sursa " + liveId + ")");
        if (present(s)) normalAt = now;
        // dupa o comutare vine mereu un LOST de tranzitie; daca semnalul chiar lipseste, decide checkAfterSwitch
        else if (now - lastSwitch < 6000) return;
        report(liveId, present(s));
    }

    private String signalNow() {
        try { return String.valueOf(inv(sig, "eventSystemSignalGetSignalState")); } catch (Throwable e) { return null; }
    }

    /** Un laptop mutat pe alt port reface legatura in 4-5 s; daca nici dupa 6 s nu e semnal, nu e. */
    private void checkAfterSwitch(final int id, final long t0) {
        bg.postDelayed(() -> {
            if (liveId != id || lastSwitch != t0 || normalAt > t0) return;
            report(id, present(signalNow()));
        }, 6000);
    }

    private List<Source> sources() throws Exception {
        List<Source> out = new ArrayList<>();
        List<?> l = (List<?>) src.getClass().getMethod("eventSystemInputSourceGetList").invoke(src);
        if (l == null) return out;
        for (Object e : l) {
            if (e == null) continue;
            Class<?> c = e.getClass();
            Source s = new Source();
            s.id = c.getField("id").getInt(e);
            Object n = c.getField("name").get(e);
            s.name = n == null ? null : n.toString();
            Object st = null;
            try { st = c.getField("status").get(e); } catch (Exception ignored) { }
            if (s.id < 0 || "INPUT_STATUS_HIDE".equals(String.valueOf(st)) || TextUtils.isEmpty(s.name)) continue;
            out.add(s);
        }
        return out;
    }

    private void call(final String what, final Object target, final String method, final Class<?>[] types, final Object... args) {
        bg.post(new Runnable() { @Override public void run() {
            if (target == null) { Log.w(T, what + ": api indisponibil"); return; }
            try {
                Object r = target.getClass().getMethod(method, types).invoke(target, args);
                Log.i(T, what + " = " + r);
            } catch (Throwable e) { Log.e(T, what, e); }
        }});
    }

    void setSource(final int id) {
        bg.post(() -> {
            if (src == null) return;
            try {
                // deja pe sursa asta (de ex. ultima din verificare): o noua comutare face laptopul sa-si refaca ecranul
                Object cur = inv(src, "eventSystemInputSourceGetInputSource");
                if (cur != null && cur.getClass().getField("id").getInt(cur) == id
                        && !"INPUTSOURCE_APP".equals(String.valueOf(cur.getClass().getField("category").get(cur)))) {
                    Log.i(T, "source " + id + " deja");
                    if (liveId != id) {
                        // dupa mute(true) sursa ramane raportata, dar imaginea porneste din nou (LOST, apoi NORMAL)
                        long t0 = android.os.SystemClock.uptimeMillis();
                        lastSwitch = t0; liveId = id;
                        checkAfterSwitch(id, t0);
                    }
                    return;
                }
            } catch (Throwable e) { Log.w(T, "cur src " + e); }
            long t0 = android.os.SystemClock.uptimeMillis();
            lastSwitch = t0; liveId = id;
            try { Log.i(T, "source " + id + " = " + inv(src, "eventSystemInputSourceSetInputSource", id)); } catch (Throwable e) { Log.e(T, "source", e); }
            checkAfterSwitch(id, t0);
        });
    }

    void pip(int x, int y, int w, int h) {
        call("pip " + x + "," + y + "," + w + "," + h, win, "eventScreenWindowSetPipValue",
                new Class<?>[]{int.class, int.class, int.class, int.class}, x, y, w, h);
    }

    // ------------------------------------------------------------------ volumul boxelor
    // Pe CVTE volumul Android (STREAM_MUSIC) NU ajunge in boxe decat cand vine de la o tasta reala;
    // schimbat din cod (AudioManager) nu se aude. Volumul real se seteaza aici. Apeluri sincrone: NU de pe firul UI.

    boolean speakerReady() { return spk != null; }

    int speakerVolume() {
        try { return ((Number) inv(spk, "eventSoundSpeakerOutGetVolume")).intValue(); } catch (Throwable e) { Log.w(T, "vol get " + e); return -1; }
    }

    boolean setSpeakerVolume(int v) {
        try { Object r = inv(spk, "eventSoundSpeakerOutSetVolume", v); Log.i(T, "vol " + v + " = " + r); return true; } catch (Throwable e) { Log.w(T, "vol set " + e); return false; }
    }

    boolean speakerMuted() {
        try { return (Boolean) inv(spk, "eventSoundSpeakerOutIsMute"); } catch (Throwable e) { Log.w(T, "mute get " + e); return false; }
    }

    boolean setSpeakerMute(boolean m) {
        try { Object r = inv(spk, "eventSoundSpeakerOutSetMute", m); Log.i(T, "spk mute " + m + " = " + r); return true; } catch (Throwable e) { Log.w(T, "mute set " + e); return false; }
    }

    void full() { call("full", win, "eventScreenWindowSetFull", new Class<?>[0]); }

    /** Opreste imaginea SI sunetul sursei (antena/HDMI), fara sa schimbe sursa. */
    void mute(boolean m) { if (m) bg.post(() -> liveId = -1); call("mute " + m, win, "eventScreenWindowMute", new Class<?>[]{boolean.class}, m); }

    // ------------------------------------------------------------------ imagine, sunet, ecran

    static final class Quick {
        List<String> picModes = new ArrayList<>(), sndModes = new ArrayList<>();
        String picMode, sndMode;
        int brightness = -1;
        boolean backlight = true;
        int bklt = -1;
    }

    interface QuickListener { void onQuick(Quick q); }

    private static Object inv(Object t, String m, Object... args) throws Exception {
        for (java.lang.reflect.Method x : t.getClass().getMethods())
            if (x.getName().equals(m) && x.getParameterTypes().length == args.length) return x.invoke(t, args);
        throw new NoSuchMethodException(m);
    }

    @SuppressWarnings({"unchecked", "rawtypes"})
    private static Object enumOf(String cls, String name) throws Exception {
        return Enum.valueOf((Class) Class.forName("com.cvte.tv.api.aidl." + cls), name);
    }

    private Quick readQuick() throws Exception {
        Quick q = new Quick();
        if (pic != null) {
            try { for (Object o : (List<?>) inv(pic, "eventGetPictureModeOptions")) q.picModes.add(String.valueOf(o)); } catch (Throwable e) { Log.w(T, "picModes " + e); }
            try { q.picMode = String.valueOf(inv(pic, "eventGetCurrentPictureMode")); } catch (Throwable e) { Log.w(T, "picMode " + e); }
            try { q.brightness = (Integer) inv(pic, "eventPictureControlGetValue", enumOf("EnumPictureControlItem", "PICTURE_BRIGHTNESS")); } catch (Throwable e) { Log.w(T, "bright " + e); }
        }
        if (snd != null) {
            try { for (Object o : (List<?>) inv(snd, "eventGetSoundModeOptions")) q.sndModes.add(String.valueOf(o)); } catch (Throwable e) { Log.w(T, "sndModes " + e); }
            try { q.sndMode = String.valueOf(inv(snd, "eventGetCurrentSoundMode")); } catch (Throwable e) { Log.w(T, "sndMode " + e); }
        }
        if (bl != null) try { q.backlight = (Boolean) inv(bl, "eventSystemBacklightIsEnabled"); } catch (Throwable e) { Log.w(T, "bl " + e); }
        // "Lumina de fundal" din meniul TV = duty-ul PWM de dimming (0-100); in API nu are alt nume
        if (bl != null) try { q.bklt = ((Number) inv(bl, "eventSystemBacklightDimmingPWMGetDuty")).intValue(); } catch (Throwable e) { Log.w(T, "bklt " + e); }
        return q;
    }

    void quick(final QuickListener l) {
        bg.post(() -> {
            Quick q;
            try { q = readQuick(); } catch (Throwable e) { q = new Quick(); }
            final Quick f = q;
            ui.post(() -> l.onQuick(f));
        });
    }

    private void act(final String what, final Object target, final String method, final String enumCls, final String enumName, final Object plain) {
        bg.post(() -> {
            if (target == null) { Log.w(T, what + ": api indisponibil"); return; }
            try {
                Object arg = enumCls != null ? enumOf(enumCls, enumName) : plain;
                Log.i(T, what + " = " + inv(target, method, arg));
            } catch (Throwable e) { Log.e(T, what, e); }
        });
    }

    void setPictureMode(String id) { act("picMode " + id, pic, "eventSetCurrentPictureMode", "EnumModeOptionId", id, null); }
    void setSoundMode(String id) { act("sndMode " + id, snd, "eventSetCurrentSoundMode", "EnumModeOptionId", id, null); }
    void setBrightness(final int v) {
        bg.post(() -> {
            if (pic == null) return;
            try { Log.i(T, "bright " + v + " = " + inv(pic, "eventPictureControlSetValue", enumOf("EnumPictureControlItem", "PICTURE_BRIGHTNESS"), v)); }
            catch (Throwable e) { Log.e(T, "bright", e); }
        });
    }
    /** Lumina de fundal (ca in meniul TV), 5-100. Meniul o reaplica la schimbarea modului de imagine. */
    void setBacklightLevel(final int v) {
        bg.post(() -> {
            if (bl == null) return;
            try { Log.i(T, "bklt " + v + " = " + inv(bl, "eventSystemBacklightDimmingPWMSetDuty", Math.max(5, Math.min(100, v)))); }
            catch (Throwable e) { Log.e(T, "bklt", e); }
        });
    }

    /** Stinge / aprinde iluminarea ecranului (sunetul merge in continuare). */
    void backlight(boolean on) { act("backlight " + on, bl, "eventSystemBacklightEnable", null, null, on); }

    /** Ruleaza r pe firul API, dupa toate comenzile trimise pana acum. */
    void then(Runnable r) { bg.post(r); }
}
