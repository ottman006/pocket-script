package com.ott.pocketscript;

import android.content.Context;
import android.content.Intent;
import android.content.pm.ShortcutInfo;
import android.content.pm.ShortcutManager;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.Rect;
import android.graphics.RectF;
import android.graphics.Typeface;
import android.graphics.drawable.Icon;
import android.os.Build;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;

/**
 * Home screen icons for single scripts ("Add to home screen"), and the long-press menu on the
 * Pocket Script icon (your 4 most recently opened scripts). Both open through MainActivity,
 * so the app lock still applies.
 */
final class Shortcuts {

    static final String EXTRA_OPEN = "open";
    static final String ACTION_OPEN = "com.ott.pocketscript.OPEN";

    private static final int[] TILE_COLORS = {0xFF2563EB, 0xFF059669, 0xFFDC2626, 0xFF7C3AED,
            0xFFD97706, 0xFF0891B2, 0xFFDB2777, 0xFF4D7C0F};

    static String id(String url) { return "s_" + Scripts.key(url); }

    static Intent openIntent(Context c, String url) {
        return new Intent(ACTION_OPEN).setClass(c, MainActivity.class)
                .putExtra(EXTRA_OPEN, url)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
    }

    // ---------- Pictures ----------

    static int tileColor(String name) {
        int h = name == null ? 0 : name.hashCode();
        return TILE_COLORS[Math.abs(h % TILE_COLORS.length)];
    }

    static String letter(String name) {
        if (name == null) return "?";
        String t = name.trim();
        if (t.isEmpty()) return "?";
        int cp = t.codePointAt(0);
        return new String(Character.toChars(cp)).toUpperCase();
    }

    /** The script's icon, or a colored letter tile. full = fill the whole square (adaptive icons). */
    static Bitmap picture(Context c, Scripts.Entry e, int size, boolean adaptive) {
        Bitmap out = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888);
        Canvas cv = new Canvas(out);
        Paint p = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG);
        Bitmap icon = Meta.loadIcon(c, e.url);
        // Adaptive icons get cropped to a circle/squircle: keep things inside the middle 2/3.
        float inset = adaptive ? size / 6f : 0;
        if (icon != null) {
            p.setColor(Color.WHITE);
            if (adaptive) cv.drawRect(0, 0, size, size, p);
            else cv.drawRoundRect(new RectF(0, 0, size, size), size * 0.22f, size * 0.22f, p);
            float pad = inset + (size - 2 * inset) * 0.12f;
            cv.drawBitmap(icon, new Rect(0, 0, icon.getWidth(), icon.getHeight()),
                    new RectF(pad, pad, size - pad, size - pad), p);
        } else {
            p.setColor(tileColor(e.name));
            if (adaptive) cv.drawRect(0, 0, size, size, p);
            else cv.drawRoundRect(new RectF(0, 0, size, size), size * 0.22f, size * 0.22f, p);
            p.setColor(Color.WHITE);
            p.setTypeface(Typeface.DEFAULT_BOLD);
            p.setTextAlign(Paint.Align.CENTER);
            p.setTextSize((size - 2 * inset) * 0.55f);
            Paint.FontMetrics fm = p.getFontMetrics();
            cv.drawText(letter(e.name), size / 2f, size / 2f - (fm.ascent + fm.descent) / 2f, p);
        }
        return out;
    }

    // ---------- Pinned (home screen) ----------

    /** Returns a message to show the person. */
    @SuppressWarnings("deprecation")
    static String pin(Context c, Scripts.Entry e) {
        if (Build.VERSION.SDK_INT >= 26) {
            ShortcutManager sm = c.getSystemService(ShortcutManager.class);
            if (sm == null || !sm.isRequestPinShortcutSupported())
                return "Your home screen app doesn't allow adding shortcuts";
            try {
                sm.requestPinShortcut(info(c, e), null);
                return null; // the home screen shows its own confirmation
            } catch (Exception ex) {
                return "Couldn't add the shortcut";
            }
        }
        // Android 6–7: the older way, which most home screens still understand.
        Intent add = new Intent("com.android.launcher.action.INSTALL_SHORTCUT");
        add.putExtra(Intent.EXTRA_SHORTCUT_INTENT, openIntent(c, e.url));
        add.putExtra(Intent.EXTRA_SHORTCUT_NAME, e.name);
        add.putExtra(Intent.EXTRA_SHORTCUT_ICON, picture(c, e, iconPx(c), false));
        add.putExtra("duplicate", false);
        c.sendBroadcast(add);
        return "Added " + e.name + " to your home screen";
    }

    private static int iconPx(Context c) {
        return Math.round(48 * c.getResources().getDisplayMetrics().density) * 2;
    }

    private static ShortcutInfo info(Context c, Scripts.Entry e) { return info(c, e, -1); }

    private static ShortcutInfo info(Context c, Scripts.Entry e, int rank) {
        Icon icon = Build.VERSION.SDK_INT >= 26
                ? Icon.createWithAdaptiveBitmap(picture(c, e, 324, true))
                : Icon.createWithBitmap(picture(c, e, 192, false));
        String shortLabel = e.name.length() > 24 ? e.name.substring(0, 24) : e.name;
        ShortcutInfo.Builder b = new ShortcutInfo.Builder(c, id(e.url))
                .setShortLabel(shortLabel)
                .setLongLabel(e.name)
                .setIcon(icon)
                .setIntent(openIntent(c, e.url));
        if (rank >= 0) b.setRank(rank);
        return b.build();
    }

    // ---------- Keep everything in sync ----------

    static void refreshInBackground(Context c) {
        final Context app = c.getApplicationContext();
        new Thread(new Runnable() { public void run() { refresh(app); } }, "shortcuts").start();
    }

    /**
     * Updates the long-press menu (4 most recently opened), renamed/re-iconed pinned shortcuts,
     * and turns off pinned shortcuts for removed scripts. Safe to call any time.
     */
    static synchronized void refresh(Context c) {
        if (Build.VERSION.SDK_INT < 25) return;
        try {
            ShortcutManager sm = c.getSystemService(ShortcutManager.class);
            if (sm == null) return;
            List<Scripts.Entry> all = Scripts.load(c);

            List<ShortcutInfo> update = new ArrayList<ShortcutInfo>();
            List<String> gone = new ArrayList<String>();
            for (ShortcutInfo pinned : sm.getPinnedShortcuts()) {
                Scripts.Entry match = null;
                for (Scripts.Entry e : all) if (id(e.url).equals(pinned.getId())) match = e;
                if (match == null) { if (pinned.isEnabled()) gone.add(pinned.getId()); continue; }
                if (!pinned.isEnabled()) {
                    // Removed earlier, then added back: its old home screen icon works again.
                    try { sm.enableShortcuts(java.util.Collections.singletonList(pinned.getId())); }
                    catch (Exception ignored) { }
                }
                update.add(info(c, match));
            }
            if (!gone.isEmpty()) {
                try { sm.disableShortcuts(gone, "This script was removed from Pocket Script"); }
                catch (Exception ignored) { }
            }
            if (!update.isEmpty()) {
                try { sm.updateShortcuts(update); } catch (Exception ignored) { }
            }

            // The long-press menu on the app icon: the 4 most recently opened scripts.
            List<Scripts.Entry> recent = new ArrayList<Scripts.Entry>(all);
            Collections.sort(recent, new Comparator<Scripts.Entry>() {
                public int compare(Scripts.Entry a, Scripts.Entry b) { return Long.compare(b.used, a.used); }
            });
            int max = Math.min(4, sm.getMaxShortcutCountPerActivity());
            List<ShortcutInfo> dyn = new ArrayList<ShortcutInfo>();
            for (int i = 0; i < recent.size() && i < max; i++) dyn.add(info(c, recent.get(i), i));
            sm.setDynamicShortcuts(dyn);
        } catch (Exception ignored) {
            // Android limits how often apps in the background can change shortcuts; next time is fine.
        }
    }

    private Shortcuts() { }
}
