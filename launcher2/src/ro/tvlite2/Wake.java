package ro.tvlite2;

import android.content.Context;
import android.content.Intent;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.util.Log;

/** Ce se deschide cand porneste televizorul.
 *  Oprirea din telecomanda = sleep (suspendare in RAM, ~12 s dupa SCREEN_OFF); la trezire sistemul
 *  reia aplicatia de dinainte (de obicei aplicatia TV a sursei) si trimite SCREEN_ON.
 *  Pornire de la zero = doar dupa priza / pana de curent. Prefs: bootHome (implicit da), wakeHome (implicit nu). */
final class Wake {
    private static boolean bootDone;
    private static final Handler H = new Handler(Looper.getMainLooper());

    /** Apelat din BootReceiver si din StWatch la deblocare (BOOT_COMPLETED nu vine mereu). */
    static void boot(final Context c) {
        if (bootDone) return;
        bootDone = true;
        if (!Dev.cvte(c)) return; // TV box: sistemul deschide singur launcherul ales
        if (SystemClock.elapsedRealtime() > 5 * 60 * 1000) return; // procesul a repornit mult dupa boot
        if (!c.getSharedPreferences("p", Context.MODE_PRIVATE).getBoolean("bootHome", true)) return;
        Log.i(Tv.T, "pornire: deschid launcherul");
        // aplicatia TV poate porni si ea in primele secunde: inca o data dupa 4 s
        H.postDelayed(() -> home(c), 800);
        H.postDelayed(() -> home(c), 4000);
    }

    static void screenOn(final Context c) {
        if (!c.getSharedPreferences("p", Context.MODE_PRIVATE).getBoolean("wakeHome", false)) return;
        Log.i(Tv.T, "trezire: deschid launcherul");
        // lasam intai sistemul sa reia aplicatia de dinainte, altfel ajunge peste noi
        H.postDelayed(() -> home(c), 500);
    }

    private static void home(Context c) {
        try {
            c.startActivity(new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME)
                    .setClassName(c, "ro.tvlite2.Main").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
        } catch (Exception e) { Log.w(Tv.T, "home", e); }
    }
}
