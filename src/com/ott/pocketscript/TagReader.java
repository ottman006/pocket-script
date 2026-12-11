package com.ott.pocketscript;

import java.io.DataInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;

/**
 * Reads the big colored digits on a vehicle tag. A line-for-line Java port of tagread.js
 * (Unit Locator): same steps, same numbers, same 560 -> 128 -> 10 network.
 * Pure Java (no Android classes) so it can be tested on a computer against the JS.
 *
 *   ink      colored ink = saturation above the Otsu cut (after a small blur)
 *   blobs    8-connected blobs; keep digit-sized ones
 *   analyse  line through the digits, nudged with the digits' bottoms/tops; gives the angle
 *   digits   each digit drawn level into a 20x28 box
 *   classify int8 network; read() = text + "sure"
 */
final class TagReader {

    /** Result of one read. */
    static final class Read {
        final String text;
        final boolean sure;
        final double min;
        Read(String text, boolean sure, double min) { this.text = text; this.sure = sure; this.min = min; }
    }

    // ---------- network ----------

    static final class Net {
        double s1, s2;
        double[] b1, b2;
        byte[] w1, w2; // w1: 128 rows x 560, w2: 10 rows x 128

        /** Loads tagnet.bin: s1, s2 (float64), n1, n2 (int32), b1[n1], b2[n2] (float64), w1, w2 (int8). */
        static Net load(InputStream in) throws IOException {
            DataInputStream d = new DataInputStream(in);
            Net n = new Net();
            n.s1 = d.readDouble();
            n.s2 = d.readDouble();
            int h = d.readInt(), c = d.readInt();
            n.b1 = new double[h];
            n.b2 = new double[c];
            for (int i = 0; i < h; i++) n.b1[i] = d.readDouble();
            for (int i = 0; i < c; i++) n.b2[i] = d.readDouble();
            n.w1 = new byte[h * GW * GH];
            n.w2 = new byte[c * h];
            d.readFully(n.w1);
            d.readFully(n.w2);
            return n;
        }
    }

    static final int GW = 20, GH = 28, MAXW = 16, MAXH = 24;

    private final Net net;

    TagReader(Net net) { this.net = net; }

    // ---------- camera frame -> small upright RGB ----------

    /**
     * Converts a camera NV21 frame (w x h, sensor orientation) into an upright RGB image about
     * {@code longSide} pixels on its long side: box-averaged downscale, then turned by
     * {@code rotation} degrees clockwise (the preview's display orientation) so digits are upright.
     * out[0], out[1] receive the new width and height.
     */
    static int[] uprightRgb(byte[] nv21, int w, int h, int rotation, int longSide, int[] out) {
        int f = Math.max(1, (int) Math.round(Math.max(w, h) / (double) longSide));
        int sw = w / f, sh = h / f, cs = w * h;
        boolean side = rotation == 90 || rotation == 270;
        int ow = side ? sh : sw, oh = side ? sw : sh;
        int[] rgb = new int[ow * oh];
        int nb = f * f;
        for (int by = 0; by < sh; by++) {
            for (int bx = 0; bx < sw; bx++) {
                int ys = 0, us = 0, vs = 0;
                for (int dy = 0; dy < f; dy++) {
                    int y = by * f + dy, row = y * w, crow = cs + (y >> 1) * w;
                    for (int dx = 0; dx < f; dx++) {
                        int x = bx * f + dx;
                        ys += nv21[row + x] & 255;
                        int ci = crow + (x & ~1);
                        vs += nv21[ci] & 255;
                        us += nv21[ci + 1] & 255;
                    }
                }
                double Y = ys / (double) nb, U = us / (double) nb - 128, V = vs / (double) nb - 128;
                int r = clamp(Y + 1.402 * V), g = clamp(Y - 0.344136 * U - 0.714136 * V), b = clamp(Y + 1.772 * U);
                int ox, oy;
                if (rotation == 90) { ox = sh - 1 - by; oy = bx; }
                else if (rotation == 180) { ox = sw - 1 - bx; oy = sh - 1 - by; }
                else if (rotation == 270) { ox = by; oy = sw - 1 - bx; }
                else { ox = bx; oy = by; }
                rgb[oy * ow + ox] = (r << 16) | (g << 8) | b;
            }
        }
        out[0] = ow;
        out[1] = oh;
        return rgb;
    }

    private static int clamp(double v) {
        int i = (int) Math.round(v);
        return i < 0 ? 0 : i > 255 ? 255 : i;
    }

    // ---------- tagInk_ ----------

    /** rgb: packed 0xRRGGBB pixels, row by row. Returns the ink mask (0/1). */
    static byte[] ink(int[] rgb, int w, int h) {
        int n = w * h;
        float[] a = new float[n];
        for (int i = 0; i < n; i++) {
            int p = rgb[i], r = (p >> 16) & 255, g = (p >> 8) & 255, b = p & 255;
            int mx = Math.max(r, Math.max(g, b)), mn = Math.min(r, Math.min(g, b));
            a[i] = mx != 0 ? (float) ((mx - mn) * 255.0 / mx) : 0f;
        }
        float[] tmp = new float[n];
        for (int pass = 0; pass < 2; pass++) { // two small blurs, sideways then up and down
            for (int y = 0; y < h; y++) {
                int o = y * w;
                for (int x = 0; x < w; x++) {
                    double l = x > 0 ? a[o + x - 1] : a[o + x], r = x < w - 1 ? a[o + x + 1] : a[o + x];
                    tmp[o + x] = (float) ((l + a[o + x] + r) / 3);
                }
            }
            for (int y = 0; y < h; y++) {
                int o = y * w, u = y > 0 ? o - w : o, dn = y < h - 1 ? o + w : o;
                for (int x = 0; x < w; x++)
                    a[o + x] = (float) (((double) tmp[u + x] + tmp[o + x] + tmp[dn + x]) / 3);
            }
        }
        double[] hist = new double[256];
        for (int i = 0; i < n; i++) hist[(int) Math.min(255, Math.floor(a[i] + 0.5))]++;
        double sum = 0;
        for (int i = 0; i < 256; i++) sum += i * hist[i];
        double wb = 0, sb = 0, best = -1;
        int thr = 128;
        for (int t = 0; t < 256; t++) { // Otsu
            wb += hist[t];
            if (wb == 0) continue;
            double wf = n - wb;
            if (wf == 0) break;
            sb += t * hist[t];
            double mb = sb / wb, mf = (sum - sb) / wf, v = wb * wf * (mb - mf) * (mb - mf);
            if (v > best) { best = v; thr = t; }
        }
        byte[] mask = new byte[n];
        for (int i = 0; i < n; i++) mask[i] = (byte) (a[i] > thr ? 1 : 0);
        return mask;
    }

    // ---------- tagBlobs_ / tagPick_ ----------

    static final class Blob {
        int id, area, x0, x1, y0, y1, bw, bh, size;
        double sx, sy;
    }

    static List<Blob> blobs(byte[] mask, int w, int h, int[] lab) {
        List<Blob> blobs = new ArrayList<Blob>();
        int[] stack = new int[w * h];
        for (int s = 0; s < w * h; s++) {
            if (mask[s] == 0 || lab[s] != 0) continue;
            int id = blobs.size() + 1, sp = 0;
            stack[sp++] = s;
            lab[s] = id;
            Blob B = new Blob();
            B.id = id; B.x0 = w; B.x1 = 0; B.y0 = h; B.y1 = 0;
            while (sp > 0) {
                int p = stack[--sp], x = p % w, y = p / w;
                B.area++; B.sx += x; B.sy += y;
                if (x < B.x0) B.x0 = x;
                if (x > B.x1) B.x1 = x;
                if (y < B.y0) B.y0 = y;
                if (y > B.y1) B.y1 = y;
                for (int dy = -1; dy <= 1; dy++) for (int dx = -1; dx <= 1; dx++) {
                    int xx = x + dx, yy = y + dy;
                    if (xx < 0 || yy < 0 || xx >= w || yy >= h) continue;
                    int q = yy * w + xx;
                    if (mask[q] != 0 && lab[q] == 0) { lab[q] = id; stack[sp++] = q; }
                }
            }
            B.bw = B.x1 - B.x0 + 1; B.bh = B.y1 - B.y0 + 1; B.size = Math.max(B.bw, B.bh);
            blobs.add(B);
        }
        return blobs;
    }

    private static double median(double[] a) {
        double[] s = a.clone();
        Arrays.sort(s);
        int m = s.length >> 1;
        return s.length % 2 == 1 ? s[m] : (s[m - 1] + s[m]) / 2;
    }

    static List<Blob> pick(List<Blob> blobs, int w, int h) {
        double minA = Math.max(30, 0.00025 * w * h);
        List<Blob> comps = new ArrayList<Blob>();
        for (Blob b : blobs) if (b.area > minA) comps.add(b);
        if (comps.isEmpty()) return null;
        double[] hs = new double[comps.size()];
        for (int i = 0; i < hs.length; i++) hs[i] = comps.get(i).size;
        Arrays.sort(hs); // ascending; the JS sorts descending and takes the first 4
        double ref;
        if (hs.length >= 4) ref = median(new double[]{hs[hs.length - 1], hs[hs.length - 2], hs[hs.length - 3], hs[hs.length - 4]});
        else ref = hs[hs.length - 1];
        List<Blob> keep = new ArrayList<Blob>();
        for (Blob b : comps) if (b.size >= 0.5 * ref && b.size <= 1.35 * ref) keep.add(b);
        if (keep.size() >= 3) {
            double[] ar = new double[keep.size()];
            for (int i = 0; i < ar.length; i++) ar[i] = keep.get(i).area;
            double med = median(ar);
            List<Blob> k2 = new ArrayList<Blob>();
            for (Blob b : keep) if (b.area >= 0.25 * med && b.area <= 3 * med) k2.add(b);
            keep = k2;
        }
        return keep.size() >= 2 ? keep : null;
    }

    // ---------- tagAxis_ / tagAnalyse ----------

    static double axis(double[][] pts) {
        double mx = 0, my = 0;
        for (double[] p : pts) { mx += p[0]; my += p[1]; }
        mx /= pts.length; my /= pts.length;
        double sxx = 0, syy = 0, sxy = 0;
        for (double[] p : pts) { double dx = p[0] - mx, dy = p[1] - my; sxx += dx * dx; syy += dy * dy; sxy += dx * dy; }
        double a = 0.5 * Math.atan2(2 * sxy, sxx - syy) * 180 / Math.PI;
        if (a > 90) a -= 180;
        if (a < -90) a += 180;
        return a;
    }

    static final class Analysis {
        float[] xs, ys;
        int[] cs;
        int n; // digits kept
        double cx, cy, angle;
    }

    static Analysis analyse(int[] rgb, int w, int h) {
        byte[] mask = ink(rgb, w, h);
        int[] lab = new int[w * h];
        List<Blob> all = blobs(mask, w, h, lab);
        List<Blob> keep = pick(all, w, h);
        if (keep == null) return null;
        int[] idx = new int[all.size() + 2];
        Arrays.fill(idx, -1);
        for (int i = 0; i < keep.size(); i++) idx[keep.get(i).id] = i;
        int m = 0;
        for (Blob b : keep) m += b.area;
        float[] xs = new float[m], ys = new float[m];
        int[] cs = new int[m];
        int k = 0;
        double cx = 0, cy = 0;
        for (int p = 0; p < w * h; p++) {
            int l = lab[p];
            if (l != 0 && idx[l] >= 0) {
                int x = p % w, y = p / w;
                xs[k] = x; ys[k] = y; cs[k] = idx[l]; cx += x; cy += y; k++;
            }
        }
        double c0 = cx / m, c1 = cy / m;
        double[][] cents = new double[keep.size()][];
        for (int i = 0; i < keep.size(); i++) { Blob b = keep.get(i); cents[i] = new double[]{b.sx / b.area, b.sy / b.area}; }
        double ang = axis(cents);
        int n = keep.size();
        for (int it = 0; it < 3; it++) { // nudge with the line under/over the digits
            double r0 = ang * Math.PI / 180, co = Math.cos(r0), si = Math.sin(r0);
            double[] x0 = new double[n], x1 = new double[n], y0 = new double[n], y1 = new double[n];
            Arrays.fill(x0, 1e9); Arrays.fill(x1, -1e9); Arrays.fill(y0, 1e9); Arrays.fill(y1, -1e9);
            for (int i = 0; i < m; i++) {
                double dx = xs[i] - c0, dy = ys[i] - c1, qx = co * dx + si * dy, qy = -si * dx + co * dy;
                int j = cs[i];
                if (qx < x0[j]) x0[j] = qx;
                if (qx > x1[j]) x1[j] = qx;
                if (qy < y0[j]) y0[j] = qy;
                if (qy > y1[j]) y1[j] = qy;
            }
            double[][] bot = new double[n][], top = new double[n][];
            for (int j = 0; j < n; j++) { bot[j] = new double[]{(x0[j] + x1[j]) / 2, y1[j]}; top[j] = new double[]{(x0[j] + x1[j]) / 2, y0[j]}; }
            double r = (axis(bot) + axis(top)) / 2;
            if (Math.abs(r) < 0.4 || Math.abs(r) > 12) break;
            ang += r;
        }
        Analysis an = new Analysis();
        an.xs = xs; an.ys = ys; an.cs = cs; an.n = n; an.cx = c0; an.cy = c1; an.angle = ang;
        return an;
    }

    // ---------- tagDigits / tagClassify / tagRead ----------

    static final class Digit {
        double x, h;
        float[] f;
    }

    static List<Digit> digits(Analysis an) {
        double r0 = an.angle * Math.PI / 180, co = Math.cos(r0), si = Math.sin(r0);
        int m = an.xs.length, n = an.n;
        float[] qx = new float[m], qy = new float[m];
        double[] x0 = new double[n], x1 = new double[n], y0 = new double[n], y1 = new double[n];
        Arrays.fill(x0, 1e9); Arrays.fill(x1, -1e9); Arrays.fill(y0, 1e9); Arrays.fill(y1, -1e9);
        for (int i = 0; i < m; i++) {
            double dx = an.xs[i] - an.cx, dy = an.ys[i] - an.cy, x = co * dx + si * dy, y = -si * dx + co * dy;
            int j = an.cs[i];
            qx[i] = (float) x; qy[i] = (float) y;
            if (x < x0[j]) x0[j] = x;
            if (x > x1[j]) x1[j] = x;
            if (y < y0[j]) y0[j] = y;
            if (y > y1[j]) y1[j] = y;
        }
        double[] sc = new double[n], ox = new double[n], oy = new double[n];
        float[][] grids = new float[n][];
        for (int j = 0; j < n; j++) {
            double w = x1[j] - x0[j] + 1, h = y1[j] - y0[j] + 1, s = Math.min(MAXH / h, MAXW / w);
            sc[j] = s; ox[j] = (GW - w * s) / 2; oy[j] = (GH - h * s) / 2; grids[j] = new float[GW * GH];
        }
        for (int i = 0; i < m; i++) {
            int j = an.cs[i];
            double s = sc[j];
            int gx = (int) Math.floor((qx[i] - x0[j]) * s + ox[j]), gy = (int) Math.floor((qy[i] - y0[j]) * s + oy[j]);
            if (gx >= 0 && gx < GW && gy >= 0 && gy < GH) grids[j][gy * GW + gx] = (float) (grids[j][gy * GW + gx] + s * s);
        }
        List<Digit> out = new ArrayList<Digit>();
        for (int j = 0; j < n; j++) {
            float[] g = grids[j];
            for (int q = 0; q < g.length; q++) if (g[q] > 1) g[q] = 1;
            Digit d = new Digit();
            d.x = (x0[j] + x1[j]) / 2; d.h = y1[j] - y0[j] + 1; d.f = g;
            out.add(d);
        }
        Collections.sort(out, new Comparator<Digit>() { // stable, like Array.prototype.sort
            public int compare(Digit a, Digit b) { return Double.compare(a.x, b.x); }
        });
        return out;
    }

    /** Returns {digit, p}. */
    double[] classify(float[] f) {
        int H = net.b1.length, F = f.length;
        float[] h = new float[H], z = new float[10];
        for (int j = 0; j < H; j++) {
            double s = 0;
            int o = j * F;
            for (int k = 0; k < F; k++) if (f[k] != 0) s += net.w1[o + k] * (double) f[k];
            s = s * net.s1 + net.b1[j];
            h[j] = (float) (s > 0 ? s : 0);
        }
        double mx = -1e9;
        for (int c = 0; c < 10; c++) {
            double s = 0;
            int o = c * H;
            for (int j = 0; j < H; j++) s += net.w2[o + j] * (double) h[j];
            z[c] = (float) (s * net.s2 + net.b2[c]);
            if (z[c] > mx) mx = z[c];
        }
        double tot = 0;
        int best = 0;
        for (int c = 0; c < 10; c++) {
            z[c] = (float) Math.exp(z[c] - mx);
            tot += z[c];
            if (z[c] > z[best]) best = c;
        }
        return new double[]{best, z[best] / tot};
    }

    /** Full read of one upright RGB image, or null when no digits were found. */
    Read read(int[] rgb, int w, int h) {
        Analysis an = analyse(rgb, w, h);
        if (an == null) return null;
        List<Digit> dg = digits(an);
        StringBuilder text = new StringBuilder();
        double top = -1e9, min = 1;
        boolean allSure = true;
        for (Digit d : dg) top = Math.max(top, d.h);
        boolean shortOne = false;
        for (Digit d : dg) {
            if (d.h < 0.8 * top) shortOne = true;
            double[] r = classify(d.f);
            text.append((int) r[0]);
            if (!(r[1] >= 0.8)) allSure = false;
            min = Math.min(min, r[1]);
        }
        return new Read(text.toString(), !shortOne && allSure, min);
    }
}
