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

/** Tastatura TV Lite.
 *  - Cu telefonul conectat e invizibila: trimite in aplicatia de pe ecran tastele si textul scris pe telefon.
 *  - Fara telefon (si cu optiunea "Tastatură: TV Lite" pornita) arata pe ecran tastatura Kb, folosita din telecomanda. */
public class RemoteIme extends InputMethodService {
    @Override protected void attachBaseContext(android.content.Context c) { super.attachBaseContext(Dev.scaled(c)); }

    private static volatile RemoteIme inst;
    private static volatile boolean editing;

    @Override public void onCreate() { super.onCreate(); inst = this; Log.i(Tv.T, "ime: pornit"); }
    @Override public void onDestroy() { if (inst == this) inst = null; super.onDestroy(); }

    private Kb kb;

    /** Tastatura proprie se porneste din panoul rapid (implicit: oprita, ramane tastatura sistemului). */
    static boolean own(android.content.Context c) { return c.getSharedPreferences("p", MODE_PRIVATE).getBoolean("ownKb", false); }

    private boolean phone() { Remote r = Remote.get(); return r != null && r.anyFg(); }

    @Override public boolean onEvaluateInputViewShown() { return editing && !phone() && own(this); }
    @Override public boolean onEvaluateFullscreenMode() { return false; }

    /** Telefonul s-a conectat / deconectat: ascunde sau arata tastatura de pe ecran. */
    static void phoneChanged() {
        final RemoteIme i = inst;
        if (i == null) return;
        new android.os.Handler(android.os.Looper.getMainLooper()).post(() -> {
            if (!i.editing) return;
            if (i.onEvaluateInputViewShown()) i.requestShowSelf(0); else i.requestHideSelf(0);
        });
    }

    @Override public android.view.View onCreateInputView() {
        kb = new Kb(this);
        kb.listener = this::onKb;
        return kb;
    }

    @Override public void onStartInputView(EditorInfo info, boolean restarting) {
        super.onStartInputView(info, restarting);
        if (kb == null) return;
        if (!restarting) kb.reset();
        int action = info == null ? 0 : info.imeOptions & EditorInfo.IME_MASK_ACTION;
        boolean noAction = info == null || (info.imeOptions & EditorInfo.IME_FLAG_NO_ENTER_ACTION) != 0;
        boolean multi = info != null && (info.inputType & InputType.TYPE_TEXT_FLAG_MULTI_LINE) != 0;
        kb.enterLabel = multi || noAction ? "⏎" : action == EditorInfo.IME_ACTION_SEARCH ? "Caută" : action == EditorInfo.IME_ACTION_GO ? "Mergi"
                : action == EditorInfo.IME_ACTION_SEND ? "Trimite" : action == EditorInfo.IME_ACTION_NEXT ? "Următorul" : action == EditorInfo.IME_ACTION_DONE ? "Gata" : "OK";
        int cls = info == null ? 0 : info.inputType & InputType.TYPE_MASK_CLASS;
        if ((cls == InputType.TYPE_CLASS_NUMBER || cls == InputType.TYPE_CLASS_PHONE) != kb.symbols) kb.toggleSymbols();
        // majuscula la inceput de propozitie, daca aplicatia o cere
        kb.shift = info != null && info.initialCapsMode != 0 && current().isEmpty();
        refreshText();
    }

    private boolean password() {
        EditorInfo info = getCurrentInputEditorInfo();
        if (info == null) return false;
        int v = info.inputType & InputType.TYPE_MASK_VARIATION;
        return v == InputType.TYPE_TEXT_VARIATION_PASSWORD || v == InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD
                || v == InputType.TYPE_TEXT_VARIATION_WEB_PASSWORD || v == (InputType.TYPE_NUMBER_VARIATION_PASSWORD & InputType.TYPE_MASK_VARIATION);
    }

    private void refreshText() {
        if (kb == null) return;
        EditorInfo info = getCurrentInputEditorInfo();
        String t = current();
        if (password()) t = t.replaceAll(".", "•");
        String h = info != null && info.hintText != null ? info.hintText.toString() : "Scrie cu săgețile și OK";
        kb.setText(t, h);
    }

    @Override public void onUpdateSelection(int os, int oe, int ns, int ne, int cs, int ce) {
        super.onUpdateSelection(os, oe, ns, ne, cs, ce);
        refreshText();
    }

    private void onKb(String k, boolean repeat) {
        InputConnection ic = getCurrentInputConnection();
        if (ic == null) return;
        if (repeat && !k.equals(Kb.DEL) && !k.equals(Kb.LEFT) && !k.equals(Kb.RIGHT)) return;
        switch (k) {
            case Kb.SHIFT:
                if (kb.caps) { kb.caps = false; kb.shift = false; }
                else if (kb.shift) { kb.caps = true; kb.shift = false; }
                else kb.shift = true;
                kb.invalidate();
                return;
            case Kb.SYM: case Kb.ABC: kb.toggleSymbols(); return;
            case Kb.DEL:
                CharSequence sel = ic.getSelectedText(0);
                if (sel != null && sel.length() > 0) ic.commitText("", 1); else key(KeyEvent.KEYCODE_DEL);
                break;
            case Kb.SPACE: ic.commitText(" ", 1); break;
            case Kb.LEFT: key(KeyEvent.KEYCODE_DPAD_LEFT); break;
            case Kb.RIGHT: key(KeyEvent.KEYCODE_DPAD_RIGHT); break;
            case Kb.ENTER: enter(); break;
            case Kb.HIDE: requestHideSelf(0); return;
            default:
                Kb.Key cur = kb.cur();
                ic.commitText(kb.charFor(cur), 1);
                if (kb.shift) { kb.shift = false; kb.invalidate(); }
        }
        refreshText();
    }

    private boolean kbShown() { return kb != null && isInputViewShown() && kb.isShown(); }

    @Override public boolean onKeyDown(int code, KeyEvent e) {
        if (kbShown()) {
            switch (code) {
                case KeyEvent.KEYCODE_DPAD_UP:
                    if (kb.atTop()) requestHideSelf(0); else kb.move(-1, 0);
                    return true;
                case KeyEvent.KEYCODE_DPAD_DOWN: kb.move(1, 0); return true;
                case KeyEvent.KEYCODE_DPAD_LEFT: kb.move(0, -1); return true;
                case KeyEvent.KEYCODE_DPAD_RIGHT: kb.move(0, 1); return true;
                case KeyEvent.KEYCODE_DPAD_CENTER: case KeyEvent.KEYCODE_ENTER: case KeyEvent.KEYCODE_NUMPAD_ENTER:
                    kb.press(e.getRepeatCount() > 0); return true;
                case KeyEvent.KEYCODE_BACK:
                    requestHideSelf(0); return true;
            }
        }
        return super.onKeyDown(code, e);
    }

    @Override public boolean onKeyUp(int code, KeyEvent e) {
        if (kbShown()) switch (code) {
            case KeyEvent.KEYCODE_DPAD_UP: case KeyEvent.KEYCODE_DPAD_DOWN: case KeyEvent.KEYCODE_DPAD_LEFT: case KeyEvent.KEYCODE_DPAD_RIGHT:
            case KeyEvent.KEYCODE_DPAD_CENTER: case KeyEvent.KEYCODE_ENTER: case KeyEvent.KEYCODE_NUMPAD_ENTER: case KeyEvent.KEYCODE_BACK:
                return true;
        }
        return super.onKeyUp(code, e);
    }

    @Override public void onStartInput(EditorInfo info, boolean restarting) {
        super.onStartInput(info, restarting);
        boolean ed = info != null && (info.inputType & InputType.TYPE_MASK_CLASS) != 0;
        if (ed == editing && restarting) return;
        editing = ed;
        Remote r = Remote.get();
        if (r == null) return;
        if (!r.anyFg()) {
            // niciun telefon cu aplicatia deschisa: cand chiar se scrie ceva (camp de text), inapoi la tastatura obisnuita.
            // Fara camp de text ramanem activi, ca tastele din notificarea telefonului (Pauza) sa ajunga.
            if (ed && !own(this)) Remote.restoreIme(this);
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
