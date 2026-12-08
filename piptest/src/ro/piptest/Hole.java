package ro.piptest;

import android.graphics.PixelFormat;
import android.os.Bundle;

/** Ca Main, dar activitatea e OPACA (Android nu mai deseneaza nimic dedesubt);
 *  doar fereastra are format transparent, deci zona fara panou arata planul video hardware. */
public class Hole extends Main {
    @Override protected void onCreate(Bundle b) {
        getWindow().setFormat(PixelFormat.TRANSLUCENT);
        getWindow().setBackgroundDrawable(new android.graphics.drawable.ColorDrawable(0));
        super.onCreate(b);
    }
}
