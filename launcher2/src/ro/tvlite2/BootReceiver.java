package ro.tvlite2;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.util.Log;

/** La pornirea televizorului (chiar daca porneste direct pe o sursa TV, fara ecranul principal):
 *  repune serviciul de accesibilitate si tastatura obisnuita, porneste serverul pentru telefon. */
public class BootReceiver extends BroadcastReceiver {
    @Override public void onReceive(Context c, Intent i) {
        Log.i(Tv.T, "boot: " + i.getAction());
        Remote.selfHeal(c);
        Remote.start(c);
        Wake.boot(c.getApplicationContext());
    }
}
