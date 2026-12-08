import java.lang.reflect.Method;

/** Pentru aplicatii de sistem pe utilizatorul 0 (Android 7 al televizorului n-are "pm install-existing"):
 *    Readu <pachet>          readuce o aplicatie scoasa cu "pm uninstall -k --user 0"
 *    Readu --scoate <pachet> o scoate din nou (pastrand datele), direct prin serviciul de pachete
 *  Rulare: CLASSPATH=/data/local/tmp/readu.jar app_process / Readu [--scoate] <pachet> */
public class Readu {
    public static void main(String[] a) throws Exception {
        Class<?> sm = Class.forName("android.os.ServiceManager");
        Object b = sm.getMethod("getService", String.class).invoke(null, "package");
        Class<?> ib = Class.forName("android.os.IBinder");
        Object pm = Class.forName("android.content.pm.IPackageManager$Stub").getMethod("asInterface", ib).invoke(null, b);
        if (a.length == 2 && a[0].equals("--scoate")) {
            Class<?> obs = Class.forName("android.content.pm.IPackageDeleteObserver");
            Method m = pm.getClass().getMethod("deletePackageAsUser", String.class, obs, int.class, int.class);
            m.invoke(pm, a[1], null, 0, 1 /* DELETE_KEEP_DATA */);
            Thread.sleep(1500);
            System.out.println(a[1] + ": cerere de scoatere trimisa");
            return;
        }
        Method m = pm.getClass().getMethod("installExistingPackageAsUser", String.class, int.class);
        Object r = m.invoke(pm, a[0], 0);
        System.out.println(a[0] + ": " + (Integer.valueOf(1).equals(r) ? "readusa" : "cod " + r));
    }
}
