package ro.tvlite.remote;

import android.graphics.Canvas;
import android.graphics.ColorFilter;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.PixelFormat;
import android.graphics.Rect;
import android.graphics.drawable.Drawable;

/** Iconite simple desenate cu linii (grila 24x24). */
class Ico extends Drawable {
    enum K { UP, DOWN, LEFT, RIGHT, BACK, HOME, MENU, CLOSE, MUTE, VOL, TV, PAD, KBD, REMOTE, REFRESH, APPS, PLAY, REW, FFWD, MINUS, PLUS, SWIPE, SUN }

    private final K k;
    private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final int size;

    Ico(K k, int color, int sizePx) {
        this.k = k; this.size = sizePx;
        p.setColor(color);
        p.setStyle(Paint.Style.STROKE);
        p.setStrokeCap(Paint.Cap.ROUND);
        p.setStrokeJoin(Paint.Join.ROUND);
    }

    @Override public int getIntrinsicWidth() { return size; }
    @Override public int getIntrinsicHeight() { return size; }

    @Override public void draw(Canvas c) {
        Rect b = getBounds();
        float s = Math.min(b.width(), b.height()) / 24f;
        c.save();
        c.translate(b.left + (b.width() - 24 * s) / 2, b.top + (b.height() - 24 * s) / 2);
        c.scale(s, s);
        p.setStrokeWidth(2.2f);
        Path a = new Path();
        switch (k) {
            case UP: a.moveTo(6, 15); a.lineTo(12, 9); a.lineTo(18, 15); break;
            case DOWN: a.moveTo(6, 9); a.lineTo(12, 15); a.lineTo(18, 9); break;
            case LEFT: a.moveTo(15, 6); a.lineTo(9, 12); a.lineTo(15, 18); break;
            case RIGHT: a.moveTo(9, 6); a.lineTo(15, 12); a.lineTo(9, 18); break;
            case BACK:
                a.moveTo(9, 14); a.lineTo(4, 9); a.lineTo(9, 4);
                a.moveTo(4, 9); a.lineTo(14, 9); a.cubicTo(18, 9, 20, 12, 20, 15); a.cubicTo(20, 18, 18, 21, 14, 21); a.lineTo(11, 21);
                break;
            case HOME:
                a.moveTo(3, 11); a.lineTo(12, 3); a.lineTo(21, 11);
                a.moveTo(5, 10); a.lineTo(5, 20); a.lineTo(19, 20); a.lineTo(19, 10);
                break;
            case MENU: a.moveTo(4, 7); a.lineTo(20, 7); a.moveTo(4, 12); a.lineTo(20, 12); a.moveTo(4, 17); a.lineTo(20, 17); break;
            case CLOSE: a.moveTo(6, 6); a.lineTo(18, 18); a.moveTo(18, 6); a.lineTo(6, 18); break;
            case MUTE:
                speaker(a); a.moveTo(16, 9); a.lineTo(21, 15); a.moveTo(21, 9); a.lineTo(16, 15); break;
            case VOL:
                speaker(a); a.moveTo(16, 9); a.cubicTo(17.5f, 10.5f, 17.5f, 13.5f, 16, 15);
                a.moveTo(18.5f, 6.5f); a.cubicTo(22, 10, 22, 14, 18.5f, 17.5f); break;
            case TV:
                a.addRoundRect(new android.graphics.RectF(3, 5, 21, 17), 2, 2, Path.Direction.CW); a.moveTo(8, 21); a.lineTo(16, 21); break;
            case PAD:
                a.addRoundRect(new android.graphics.RectF(4, 3, 20, 21), 3, 3, Path.Direction.CW); a.moveTo(4, 15); a.lineTo(20, 15); a.moveTo(12, 15); a.lineTo(12, 21); break;
            case KBD:
                a.addRoundRect(new android.graphics.RectF(2, 6, 22, 18), 2, 2, Path.Direction.CW);
                a.moveTo(6, 10); a.lineTo(6.1f, 10); a.moveTo(10, 10); a.lineTo(10.1f, 10); a.moveTo(14, 10); a.lineTo(14.1f, 10); a.moveTo(18, 10); a.lineTo(18.1f, 10);
                a.moveTo(7, 14); a.lineTo(17, 14); break;
            case REMOTE:
                a.addCircle(12, 12, 9, Path.Direction.CW); a.addCircle(12, 12, 3, Path.Direction.CW);
                a.moveTo(12, 3); a.lineTo(12, 6); a.moveTo(12, 18); a.lineTo(12, 21); a.moveTo(3, 12); a.lineTo(6, 12); a.moveTo(18, 12); a.lineTo(21, 12); break;
            case REFRESH:
                a.moveTo(20, 12); a.cubicTo(20, 16.4f, 16.4f, 20, 12, 20); a.cubicTo(7.6f, 20, 4, 16.4f, 4, 12); a.cubicTo(4, 7.6f, 7.6f, 4, 12, 4);
                a.cubicTo(14.5f, 4, 16.7f, 5.1f, 18.2f, 6.9f); a.moveTo(18.5f, 3); a.lineTo(18.5f, 7.2f); a.lineTo(14.3f, 7.2f); break;
            case APPS:
                for (int i = 0; i < 3; i++) for (int j = 0; j < 3; j++) a.addRect(4 + i * 6.5f, 4 + j * 6.5f, 7 + i * 6.5f, 7 + j * 6.5f, Path.Direction.CW);
                break;
            case PLAY: // play + pauza
                a.moveTo(4, 6); a.lineTo(4, 18); a.lineTo(12, 12); a.close();
                a.moveTo(16, 6); a.lineTo(16, 18); a.moveTo(20, 6); a.lineTo(20, 18); break;
            case REW: a.moveTo(11, 6); a.lineTo(4, 12); a.lineTo(11, 18); a.close(); a.moveTo(20, 6); a.lineTo(13, 12); a.lineTo(20, 18); a.close(); break;
            case FFWD: a.moveTo(4, 6); a.lineTo(11, 12); a.lineTo(4, 18); a.close(); a.moveTo(13, 6); a.lineTo(20, 12); a.lineTo(13, 18); a.close(); break;
            case MINUS: speaker(a); a.moveTo(16, 12); a.lineTo(21, 12); break;
            case PLUS: speaker(a); a.moveTo(16, 12); a.lineTo(21, 12); a.moveTo(18.5f, 9.5f); a.lineTo(18.5f, 14.5f); break;
            case SWIPE: // deget cu sageti
                a.moveTo(12, 3); a.lineTo(12, 21); a.moveTo(3, 12); a.lineTo(21, 12);
                a.moveTo(9, 6); a.lineTo(12, 3); a.lineTo(15, 6); a.moveTo(9, 18); a.lineTo(12, 21); a.lineTo(15, 18);
                a.moveTo(6, 9); a.lineTo(3, 12); a.lineTo(6, 15); a.moveTo(18, 9); a.lineTo(21, 12); a.lineTo(18, 15); break;
            case SUN:
                a.addCircle(12, 12, 4, Path.Direction.CW);
                for (int i = 0; i < 8; i++) { double r = i * Math.PI / 4; a.moveTo((float) (12 + 7 * Math.cos(r)), (float) (12 + 7 * Math.sin(r))); a.lineTo((float) (12 + 9.5 * Math.cos(r)), (float) (12 + 9.5 * Math.sin(r))); }
                break;
        }
        c.drawPath(a, p);
        c.restore();
    }

    private static void speaker(Path a) {
        a.moveTo(4, 9); a.lineTo(4, 15); a.lineTo(8, 15); a.lineTo(13, 19); a.lineTo(13, 5); a.lineTo(8, 9); a.close();
    }

    /** Pentru notificari: iconita ca imagine. */
    static android.graphics.Bitmap bitmap(K k, int color, int px) {
        android.graphics.Bitmap b = android.graphics.Bitmap.createBitmap(px, px, android.graphics.Bitmap.Config.ARGB_8888);
        Ico i = new Ico(k, color, px);
        i.setBounds(0, 0, px, px);
        i.draw(new Canvas(b));
        return b;
    }

    @Override public void setAlpha(int alpha) { p.setAlpha(alpha); }
    @Override public void setColorFilter(ColorFilter cf) { p.setColorFilter(cf); }
    @Override public int getOpacity() { return PixelFormat.TRANSLUCENT; }
}
