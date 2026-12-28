package ro.tvlite2;

import android.graphics.Bitmap;

/** Cod QR minimal (octeti, corectie L, versiunile 2-4: pana la 78 de caractere), fara biblioteci externe. */
final class Qr {
    static boolean[][] make(byte[] d) {
        int v = d.length <= 32 ? 2 : d.length <= 53 ? 3 : 4;
        int nd = v == 2 ? 34 : v == 3 ? 55 : 80, ne = v == 2 ? 10 : v == 3 ? 15 : 20, n = 17 + 4 * v;
        if (d.length > nd - 2) throw new IllegalArgumentException("prea lung");
        int[] cw = new int[nd + ne];
        // 0100 + lungime (8 biti) + date + 0000
        cw[0] = 0x40 | d.length >> 4; cw[1] = (d.length & 15) << 4;
        for (int i = 0; i < d.length; i++) { int b = d[i] & 255; cw[i + 1] |= b >> 4; cw[i + 2] = (b & 15) << 4; }
        for (int i = d.length + 2, k = 0; i < nd; i++, k++) cw[i] = k % 2 == 0 ? 0xEC : 0x11;
        int[] g = {1};
        for (int i = 0, a = 1; i < ne; i++, a = mul(a, 2)) {
            int[] h = new int[g.length + 1];
            for (int j = 0; j < g.length; j++) { h[j] ^= g[j]; h[j + 1] ^= mul(g[j], a); }
            g = h;
        }
        int[] r = new int[nd + ne];
        System.arraycopy(cw, 0, r, 0, nd);
        for (int i = 0; i < nd; i++) { int f = r[i]; if (f != 0) for (int j = 0; j <= ne; j++) r[i + j] ^= mul(g[j], f); }
        System.arraycopy(r, nd, cw, nd, ne);

        boolean[][] m = new boolean[n][n], fix = new boolean[n][n]; // [rand][coloana]
        int[][] eyes = {{3, 3}, {3, n - 4}, {n - 4, 3}};
        for (int[] e : eyes) for (int y = -4; y <= 4; y++) for (int x = -4; x <= 4; x++) {
            int q = Math.max(Math.abs(x), Math.abs(y)); set(m, fix, e[0] + y, e[1] + x, q != 2 && q != 4);
        }
        for (int i = 8; i < n - 8; i++) { set(m, fix, 6, i, i % 2 == 0); set(m, fix, i, 6, i % 2 == 0); }
        for (int y = -2; y <= 2; y++) for (int x = -2; x <= 2; x++) set(m, fix, n - 7 + y, n - 7 + x, Math.max(Math.abs(x), Math.abs(y)) != 1);
        // format: corectie L (01), masca 0
        int f = 1 << 3, rem = f;
        for (int i = 0; i < 10; i++) rem = rem << 1 ^ (rem >> 9) * 0x537;
        int bits = (f << 10 | rem) ^ 0x5412;
        for (int i = 0; i < 15; i++) {
            boolean b = (bits >> i & 1) == 1;
            if (i < 6) set(m, fix, i, 8, b); else if (i < 8) set(m, fix, i + 1, 8, b); else if (i == 8) set(m, fix, 8, 7, b); else set(m, fix, 8, 14 - i, b);
            if (i < 8) set(m, fix, 8, n - 1 - i, b); else set(m, fix, n - 15 + i, 8, b);
        }
        set(m, fix, n - 8, 8, true);
        int k = 0;
        for (int c = n - 1; c >= 1; c -= 2) {
            if (c == 6) c = 5;
            boolean up = (c + 1 & 2) == 0;
            for (int i = 0; i < n; i++) for (int j = 0; j < 2; j++) {
                int x = c - j, y = up ? n - 1 - i : i;
                if (fix[y][x]) continue;
                boolean b = k < cw.length * 8 && (cw[k >> 3] >> 7 - (k & 7) & 1) == 1;
                k++;
                m[y][x] = b ^ (x + y) % 2 == 0;
            }
        }
        return m;
    }

    private static void set(boolean[][] m, boolean[][] fix, int y, int x, boolean b) {
        if (y < 0 || x < 0 || y >= m.length || x >= m.length) return;
        m[y][x] = b; fix[y][x] = true;
    }

    private static int mul(int a, int b) {
        int r = 0;
        for (; b > 0; b >>= 1) { if ((b & 1) == 1) r ^= a; a <<= 1; if (a > 255) a ^= 0x11D; }
        return r;
    }

    /** Alb-negru, cu marginea alba obligatorie de 4 patratele; s = pixeli pe patratel. */
    static Bitmap bitmap(String text, int s) {
        boolean[][] m = make(text.getBytes(java.nio.charset.StandardCharsets.UTF_8));
        int w = (m.length + 8) * s;
        int[] px = new int[w * w];
        for (int y = 0; y < w; y++) for (int x = 0; x < w; x++) {
            int r = y / s - 4, c = x / s - 4;
            px[y * w + x] = r >= 0 && c >= 0 && r < m.length && c < m.length && m[r][c] ? 0xFF000000 : 0xFFFFFFFF;
        }
        return Bitmap.createBitmap(px, w, w, Bitmap.Config.ARGB_8888);
    }
}
