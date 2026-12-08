package ro.tvlite.remote;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.Context;
import android.content.Intent;
import android.content.pm.ServiceInfo;
import android.graphics.drawable.Icon;
import android.os.Build;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.util.Log;

/** Notificarea cu volum si Pauza cat timp aplicatia e in fundal si legatura cu televizorul e pastrata.
 *  Legatura insasi ramane in Main (aceeasi aplicatie, acelasi proces); serviciul doar o tine in viata.
 *  Se inchide la "✕", cand aplicatia revine in fata sau dupa IDLE fara nicio apasare. */
public class RemoteService extends Service {
    static final String CH = "remote", A_VOL_DOWN = "vd", A_PLAY = "pp", A_VOL_UP = "vu", A_CLOSE = "x";
    static final int ID = 1;
    static final long IDLE = 20 * 60 * 1000L;
    private static volatile RemoteService inst;
    private final Handler h = new Handler(Looper.getMainLooper());
    private final Runnable idle = () -> { Log.i(Conn.T, "notificare: 20 min fara folosire, inchid"); Main.closeFromBackground(); stopSelf(); };

    /** Porneste notificarea (aplicatia tocmai a trecut in fundal). Intoarce false daca nu se poate. */
    static boolean start(Context c) {
        try {
            if (Build.VERSION.SDK_INT >= 33 && c.checkSelfPermission(android.Manifest.permission.POST_NOTIFICATIONS) != android.content.pm.PackageManager.PERMISSION_GRANTED) return false;
            c.startForegroundService(new Intent(c, RemoteService.class));
            return true;
        } catch (Throwable t) { Log.w(Conn.T, "notificare: " + t); return false; }
    }

    static void stop(Context c) { try { c.stopService(new Intent(c, RemoteService.class)); } catch (Throwable ignored) { } }

    /** Volumul s-a schimbat: refacem textul notificarii. */
    static void refresh() { RemoteService s = inst; if (s != null) s.h.post(s::post); }

    @Override public void onCreate() { super.onCreate(); inst = this; }

    @Override public void onDestroy() { if (inst == this) inst = null; h.removeCallbacksAndMessages(null); super.onDestroy(); }

    @Override public IBinder onBind(Intent i) { return null; }

    @Override public int onStartCommand(Intent i, int flags, int id) {
        String a = i == null ? null : i.getAction();
        if (a != null) {
            switch (a) {
                case A_VOL_DOWN: Main.cmd("vol", "d", -1); break;
                case A_VOL_UP: Main.cmd("vol", "d", 1); break;
                case A_PLAY: Main.cmd("key", "k", "play"); break;
                case A_CLOSE: Main.closeFromBackground(); stopSelf(); return START_NOT_STICKY;
            }
        }
        if (!Main.connected()) { stopSelf(); return START_NOT_STICKY; }
        post();
        h.removeCallbacks(idle);
        h.postDelayed(idle, IDLE);
        return START_NOT_STICKY;
    }

    private PendingIntent act(String a, int req) {
        return PendingIntent.getService(this, req, new Intent(this, RemoteService.class).setAction(a),
                PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT);
    }

    private Notification.Action action(Ico.K k, String title, String a, int req) {
        return new Notification.Action.Builder(Icon.createWithBitmap(Ico.bitmap(k, 0xFFFFFFFF, 72)), title, act(a, req)).build();
    }

    private void post() {
        NotificationManager nm = getSystemService(NotificationManager.class);
        if (nm.getNotificationChannel(CH) == null) {
            NotificationChannel ch = new NotificationChannel(CH, "Telecomandă în fundal", NotificationManager.IMPORTANCE_LOW);
            ch.setDescription("Volum și Pauză pentru televizor cât timp aplicația e în fundal");
            ch.setShowBadge(false);
            nm.createNotificationChannel(ch);
        }
        PendingIntent open = PendingIntent.getActivity(this, 9, new Intent(this, Main.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
                PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT);
        String v = Main.volText();
        Notification n = new Notification.Builder(this, CH)
                .setSmallIcon(Icon.createWithBitmap(Ico.bitmap(Ico.K.REMOTE, 0xFFFFFFFF, 64)))
                .setContentTitle(Main.tvName())
                .setContentText("Conectat" + (v.isEmpty() ? "" : " · volum " + v) + " · se oprește singur după 20 min")
                .setContentIntent(open)
                .setOngoing(true)
                .setOnlyAlertOnce(true)
                .setColor(Main.ACCENT)
                .setCategory(Notification.CATEGORY_TRANSPORT)
                .setVisibility(Notification.VISIBILITY_PUBLIC)
                .addAction(action(Ico.K.MINUS, "Vol −", A_VOL_DOWN, 1))
                .addAction(action(Ico.K.PLAY, "Pauză", A_PLAY, 2))
                .addAction(action(Ico.K.PLUS, "Vol +", A_VOL_UP, 3))
                .addAction(action(Ico.K.CLOSE, "Deconectează", A_CLOSE, 4))
                .setStyle(new Notification.MediaStyle().setShowActionsInCompactView(0, 1, 2))
                .build();
        try {
            if (Build.VERSION.SDK_INT >= 29) startForeground(ID, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_CONNECTED_DEVICE);
            else startForeground(ID, n);
        } catch (Throwable t) {
            Log.w(Conn.T, "startForeground: " + t);
            Main.closeFromBackground();
            stopSelf();
        }
    }
}
