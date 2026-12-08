package ro.tvlite2;

import android.inputmethodservice.InputMethodService;
import android.os.SystemClock;
import android.text.InputType;
import android.util.Log;
import android.view.KeyCharacterMap;
import android.view.KeyEvent;
import android.view.inputmethod.EditorInfo;
import android.view.inputmethod.ExtractedText;
import android.view.inputmethod.ExtractedTextRequest;
import android.view.inputmethod.InputConnection;

import org.json.JSONObject;

/** Tastatura invizibila TV Lite: activa doar cat e conectat telefonul.
 *  Trimite in aplicatia de pe ecran tastele (sageti, OK, Inapoi, Meniu) si textul scris pe telefon. */
public class RemoteIme extends InputMethodService {
    private static volatile RemoteIme inst;
    private static volatile boolean editing;

    @Override public void onCreate() { super.onCreate(); inst = this; Log.i(Tv.T, "ime: pornit"); }
    @Override public void onDestroy() { if (inst == this) inst = null; super.onDestroy(); }

    @Override public boolean onEvaluateInputViewShown() { return false; }
    @Override public boolean onEvaluateFullscreenMode() { return false; }

    @Override public void onStartInput(EditorInfo info, boolean restarting) {
        super.onStartInput(info, restarting);
        boolean ed = info != null && (info.inputType & InputType.TYPE_MASK_CLASS) != 0;
        if (ed == editing && restarting) return;
        editing = ed;
        Remote r = Remote.get();
        if (r == null) return;
        if (!r.anyClient()) {
            // nimeni conectat: inapoi la tastatura obisnuita, ca sa poti scrie cu telecomanda
            Remote.restoreIme(this);
            return;
        }
        try {
            if (ed) r.broadcast(new JSONObject().put("t", "editor").put("text", current()));
            else r.broadcast(new JSONObject().put("t", "noeditor"));
        } catch (Exception ignored) { }
    }

    @Override public void onFinishInput() { super.onFinishInput(); editing = false; }

    private String current() {
        InputConnection ic = getCurrentInputConnection();
        if (ic == null) return "";
        ExtractedText et = ic.getExtractedText(new ExtractedTextRequest(), 0);
        return et == null || et.text == null ? "" : et.text.toString();
    }

    static String editorText() {
        RemoteIme i = inst;
        return i != null && editing ? i.current() : null;
    }

    static boolean key(int code) {
        RemoteIme i = inst;
        if (i == null) return false;
        InputConnection ic = i.getCurrentInputConnection();
        if (ic == null) return false;
        long t = SystemClock.uptimeMillis();
        boolean a = ic.sendKeyEvent(new KeyEvent(t, t, KeyEvent.ACTION_DOWN, code, 0, 0, KeyCharacterMap.VIRTUAL_KEYBOARD, 0, 0));
        ic.sendKeyEvent(new KeyEvent(t, SystemClock.uptimeMillis(), KeyEvent.ACTION_UP, code, 0, 0, KeyCharacterMap.VIRTUAL_KEYBOARD, 0, 0));
        return a;
    }

    static void text(int del, String ins) {
        RemoteIme i = inst;
        if (i == null) return;
        InputConnection ic = i.getCurrentInputConnection();
        if (ic == null) return;
        ic.beginBatchEdit();
        if (del > 0) ic.deleteSurroundingText(del, 0);
        if (ins != null && !ins.isEmpty()) ic.commitText(ins, 1);
        ic.endBatchEdit();
    }

    static void clear() {
        RemoteIme i = inst;
        if (i == null) return;
        InputConnection ic = i.getCurrentInputConnection();
        if (ic == null) return;
        ic.beginBatchEdit();
        ic.deleteSurroundingText(100000, 100000);
        ic.endBatchEdit();
    }

    static void enter() {
        RemoteIme i = inst;
        if (i == null) return;
        InputConnection ic = i.getCurrentInputConnection();
        EditorInfo info = i.getCurrentInputEditorInfo();
        if (ic == null) return;
        int action = info == null ? 0 : info.imeOptions & EditorInfo.IME_MASK_ACTION;
        if (info != null && (info.imeOptions & EditorInfo.IME_FLAG_NO_ENTER_ACTION) == 0
                && action != EditorInfo.IME_ACTION_NONE && action != EditorInfo.IME_ACTION_UNSPECIFIED) {
            ic.performEditorAction(action);
        } else key(KeyEvent.KEYCODE_ENTER);
    }
}
