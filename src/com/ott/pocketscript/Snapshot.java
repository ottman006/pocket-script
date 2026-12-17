package com.ott.pocketscript;

import android.annotation.SuppressLint;
import android.content.Context;
import android.content.SharedPreferences;
import android.graphics.Color;
import android.graphics.drawable.GradientDrawable;
import android.net.Uri;
import android.text.format.DateUtils;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.MotionEvent;
import android.webkit.WebResourceRequest;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.widget.FrameLayout;
import android.widget.TextView;

import java.io.File;

/**
 * "Remember last screen": when you leave a script, the page is saved exactly as it looks
 * (Android's own web page saver, an .mht file). Next time the script opens, that saved page shows
 * instantly while the live page loads underneath, then the live page takes over. With no signal
 * it stays up as a look-only copy.
 *
 * The saved page never runs any of its scripts and can't reach the internet; it can only be scrolled.
 * Files live in the app's private storage (files/snapshots/), are left out of phone backups, and are
 * deleted when the script is removed.
 */
final class Snapshot {

    static final long MAX_BYTES = 25L * 1024 * 1024;

    static File file(Context c, String url) {
        File d = new File(c.getFilesDir(), "snapshots");
        d.mkdirs();
        return new File(d, Scripts.key(url) + ".mht");
    }

    static File tempFile(Context c, String url) {
        return new File(file(c, url).getPath() + ".tmp");
    }

    static boolean has(Context c, String url) {
        File f = file(c, url);
        return f.exists() && f.length() > 0;
    }

    static void delete(Context c, String url) {
        file(c, url).delete();
        tempFile(c, url).delete();
    }

    // Scripts that call PocketScript.ready() get longer before the saved page is taken down.
    private static SharedPreferences flags(Context c) {
        return c.getSharedPreferences("snapshot", Context.MODE_PRIVATE);
    }

    static void markUsesReady(Context c, String url) {
        String k = Scripts.key(url) + ".ready";
        if (!flags(c).getBoolean(k, false)) flags(c).edit().putBoolean(k, true).apply();
    }

    static boolean usesReady(Context c, String url) {
        return flags(c).getBoolean(Scripts.key(url) + ".ready", false);
    }

    static void forget(Context c, String url) {
        flags(c).edit().remove(Scripts.key(url) + ".ready").apply();
    }

    /** One-time cleanup of the list copies saved by 1.1.0 test builds (replaced by saved pages). */
    static void removeOldLists(Context c) {
        File d = new File(c.getFilesDir(), "offline");
        if (!d.exists()) return;
        File[] fs = d.listFiles();
        if (fs != null) for (File f : fs) f.delete();
        d.delete();
        c.getSharedPreferences("offline", Context.MODE_PRIVATE).edit().clear().apply();
    }

    /** The saved page on screen, with a small status pill at the bottom. */
    static final class SnapView extends FrameLayout {
        private final WebView web;
        private final TextView pill;
        private final long savedAt;
        private final Runnable retry;
        private boolean offline;

        private int dp(float v) {
            return (int) TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, v, getResources().getDisplayMetrics());
        }

        @SuppressLint("SetJavaScriptEnabled")
        SnapView(Context c, File f, Runnable onRetry) {
            super(c);
            retry = onRetry;
            savedAt = f.lastModified();
            setBackgroundColor(Color.WHITE);

            web = new WebView(c);
            WebSettings s = web.getSettings();
            s.setJavaScriptEnabled(false);          // a picture of the page: none of its code runs
            s.setBlockNetworkLoads(true);           // and it can't reach the internet
            s.setAllowFileAccess(true);             // only this WebView, only to read the saved file
            s.setAllowContentAccess(false);
            s.setDomStorageEnabled(false);
            s.setSaveFormData(false);
            web.setWebViewClient(new WebViewClient() {
                @Override
                public boolean shouldOverrideUrlLoading(WebView v, WebResourceRequest r) { return true; }

                @SuppressWarnings("deprecation")
                @Override
                public boolean shouldOverrideUrlLoading(WebView v, String u) { return true; }
            });
            addView(web, new LayoutParams(-1, -1));

            pill = new TextView(c);
            pill.setTextSize(14);
            pill.setTextColor(Color.WHITE);
            pill.setGravity(Gravity.CENTER);
            pill.setPadding(dp(16), dp(9), dp(16), dp(9));
            pill.setElevation(dp(6));
            pill.setOnClickListener(new OnClickListener() {
                public void onClick(android.view.View v) { if (offline && retry != null) retry.run(); }
            });
            LayoutParams lp = new LayoutParams(-2, -2, Gravity.BOTTOM | Gravity.CENTER_HORIZONTAL);
            lp.bottomMargin = dp(18);
            addView(pill, lp);
            setUpdating();

            web.loadUrl(Uri.fromFile(f).toString());
        }

        private String when() {
            if (savedAt <= 0) return "";
            return DateUtils.formatDateTime(getContext(), savedAt, DateUtils.FORMAT_SHOW_TIME
                    | (DateUtils.isToday(savedAt) ? 0 : DateUtils.FORMAT_SHOW_DATE | DateUtils.FORMAT_ABBREV_MONTH));
        }

        private void style(int color) {
            GradientDrawable bg = new GradientDrawable();
            bg.setCornerRadius(dp(20));
            bg.setColor(color);
            pill.setBackground(bg);
        }

        void setUpdating() {
            offline = false;
            pill.setText("Updating\u2026");
            style(0xE61E3A5F);
        }

        void setOffline() {
            offline = true;
            pill.setText("Offline \u00b7 saved " + when() + " \u00b7 Tap to retry");
            style(0xF0B45309);
        }

        boolean isOffline() { return offline; }

        /** A tap while updating: say so, since the saved page can't be used, only looked at. */
        @Override
        public boolean onInterceptTouchEvent(MotionEvent ev) {
            if (ev.getActionMasked() == MotionEvent.ACTION_UP && !offline) {
                pill.setText("Loading the live page\u2026");
            }
            return false;
        }

        void destroy() {
            removeAllViews();
            web.destroy();
        }
    }

    private Snapshot() { }
}
