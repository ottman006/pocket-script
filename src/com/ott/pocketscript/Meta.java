package com.ott.pocketscript;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.os.Handler;
import android.os.Looper;
import android.text.Html;
import android.webkit.CookieManager;
import android.webkit.WebSettings;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Looks up a script's name (the page title its script sets with setTitle) and its icon
 * (setFaviconUrl) by loading the link once, the same way the app would when you open it.
 * Only the link you just added is contacted. Nothing is sent anywhere else.
 */
final class Meta {

    interface Callback { void done(String title, Bitmap icon); }

    private static final int MAX_PAGE = 512 * 1024, MAX_ICON = 1024 * 1024, TIMEOUT = 8000;

    /** Runs in the background; cb runs on the main thread (title and/or icon may be null). */
    static void lookup(final Context c, final String url, final Callback cb) {
        final Context app = c.getApplicationContext();
        final Handler main = new Handler(Looper.getMainLooper());
        String ua0;
        try { ua0 = WebSettings.getDefaultUserAgent(app); } catch (Exception e) { ua0 = null; }
        final String ua = ua0;
        new Thread(new Runnable() {
            public void run() {
                String title = null;
                Bitmap icon = null;
                try {
                    Page p = fetchPage(url, ua);
                    if (p != null) {
                        title = cleanTitle(parseTitle(p.html));
                        String href = parseIconHref(p.html);
                        String iconUrl = href == null ? null : resolve(p.finalUrl, href);
                        if (iconUrl != null && usableIconUrl(iconUrl)) icon = fetchIcon(iconUrl, ua);
                    }
                } catch (Throwable ignored) { }
                final String t = title;
                final Bitmap i = icon;
                main.post(new Runnable() { public void run() { cb.done(t, i); } });
            }
        }, "meta-lookup").start();
    }

    /** Saves an icon for a script, scaled to 192 px. */
    static void saveIcon(Context c, String url, Bitmap icon) {
        if (icon == null) return;
        try {
            Bitmap b = Bitmap.createScaledBitmap(icon, 192, 192, true);
            File f = Scripts.iconFile(c, url);
            FileOutputStream out = new FileOutputStream(f);
            b.compress(Bitmap.CompressFormat.PNG, 100, out);
            out.close();
        } catch (Exception ignored) { }
    }

    static Bitmap loadIcon(Context c, String url) {
        File f = Scripts.iconFile(c, url);
        return f.exists() ? BitmapFactory.decodeFile(f.getPath()) : null;
    }

    // ---------- Network ----------

    private static final class Page { String html; String finalUrl; }

    private static HttpURLConnection open(String url, String ua) throws Exception {
        HttpURLConnection h = (HttpURLConnection) new URL(url).openConnection();
        h.setInstanceFollowRedirects(false);
        h.setConnectTimeout(TIMEOUT);
        h.setReadTimeout(TIMEOUT);
        if (ua != null) h.setRequestProperty("User-Agent", ua);
        h.setRequestProperty("Accept", "text/html,image/*;q=0.9,*/*;q=0.5");
        // The same Google sign-in the app's pages use, for scripts that need it.
        String cookie = CookieManager.getInstance().getCookie(url);
        if (cookie != null) h.setRequestProperty("Cookie", cookie);
        return h;
    }

    private static Page fetchPage(String url, String ua) throws Exception {
        String u = url;
        for (int hop = 0; hop < 6; hop++) {
            URL parsed = new URL(u);
            if (!"https".equals(parsed.getProtocol())) return null;
            String host = parsed.getHost().toLowerCase();
            if (host.equals("accounts.google.com")) return null;          // needs a sign-in first
            if (!host.equals("script.google.com") && !host.endsWith(".googleusercontent.com")) return null;
            HttpURLConnection h = open(u, ua);
            int code = h.getResponseCode();
            if (code >= 300 && code < 400) {
                String loc = h.getHeaderField("Location");
                h.disconnect();
                if (loc == null) return null;
                u = resolve(u, loc);
                if (u == null) return null;
                continue;
            }
            if (code != 200) { h.disconnect(); return null; }
            Page p = new Page();
            p.html = new String(readAll(h.getInputStream(), MAX_PAGE), "UTF-8");
            p.finalUrl = u;
            h.disconnect();
            return p;
        }
        return null;
    }

    private static Bitmap fetchIcon(String url, String ua) throws Exception {
        String u = url;
        for (int hop = 0; hop < 4; hop++) {
            if (!u.startsWith("https://")) return null;
            HttpURLConnection h = open(u, ua);
            int code = h.getResponseCode();
            if (code >= 300 && code < 400) {
                String loc = h.getHeaderField("Location");
                h.disconnect();
                if (loc == null) return null;
                u = resolve(u, loc);
                if (u == null) return null;
                continue;
            }
            if (code != 200) { h.disconnect(); return null; }
            byte[] data = readAll(h.getInputStream(), MAX_ICON);
            h.disconnect();
            BitmapFactory.Options o = new BitmapFactory.Options();
            o.inJustDecodeBounds = true;
            BitmapFactory.decodeByteArray(data, 0, data.length, o);
            if (o.outWidth <= 0 || o.outHeight <= 0) return null;
            int sample = 1;
            while (o.outWidth / (sample * 2) >= 192 && o.outHeight / (sample * 2) >= 192) sample *= 2;
            BitmapFactory.Options o2 = new BitmapFactory.Options();
            o2.inSampleSize = sample;
            Bitmap b = BitmapFactory.decodeByteArray(data, 0, data.length, o2);
            return (b != null && b.getWidth() >= 16 && b.getHeight() >= 16) ? b : null;
        }
        return null;
    }

    private static byte[] readAll(InputStream in, int max) throws Exception {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        byte[] buf = new byte[8192];
        int n, total = 0;
        try {
            while ((n = in.read(buf)) > 0) {
                int take = Math.min(n, max - total);
                out.write(buf, 0, take);
                total += take;
                if (total >= max) break;
            }
        } finally {
            in.close();
        }
        return out.toByteArray();
    }

    // ---------- Parsing (plain text, no page scripts are run) ----------

    private static final Pattern TITLE = Pattern.compile("<title[^>]*>(.*?)</title>", Pattern.CASE_INSENSITIVE | Pattern.DOTALL);
    private static final Pattern LINK = Pattern.compile("<link\\b[^>]*>", Pattern.CASE_INSENSITIVE);
    private static final Pattern ATTR = Pattern.compile("([a-zA-Z-]+)\\s*=\\s*(\"([^\"]*)\"|'([^']*)'|([^\\s>]+))");

    static String parseTitle(String html) {
        if (html == null) return null;
        Matcher m = TITLE.matcher(html);
        return m.find() ? m.group(1) : null;
    }

    @SuppressWarnings("deprecation")
    static String cleanTitle(String raw) {
        if (raw == null) return null;
        String t = Html.fromHtml(raw).toString().replaceAll("\\s+", " ").trim();
        if (t.isEmpty() || t.length() > 80) return null;
        String low = t.toLowerCase();
        // Google's own pages, not a script's name.
        if (low.equals("google apps script") || low.startsWith("sign in") || low.contains("google accounts")
                || low.equals("error") || low.contains("page not found") || low.contains("sorry, unable to open")
                || low.startsWith("http")) return null;
        // The web address itself (shown as the title before the page sets one).
        if (!t.contains(" ") && t.matches("[\\w.-]+\\.[a-z]{2,}(/.*)?")) return null;
        return t;
    }

    /** First <link rel="...icon..." href="..."> in the page. */
    static String parseIconHref(String html) {
        if (html == null) return null;
        Matcher m = LINK.matcher(html);
        String best = null;
        while (m.find()) {
            String tag = m.group();
            String rel = null, href = null;
            Matcher a = ATTR.matcher(tag);
            while (a.find()) {
                String name = a.group(1).toLowerCase();
                String val = a.group(3) != null ? a.group(3) : a.group(4) != null ? a.group(4) : a.group(5);
                if (name.equals("rel")) rel = val.toLowerCase();
                else if (name.equals("href")) href = val;
            }
            if (rel == null || href == null || !rel.contains("icon")) continue;
            if (rel.contains("apple-touch-icon")) return href;   // usually the biggest
            if (best == null) best = href;
        }
        return best;
    }

    /** Skips Google's generic Apps Script logo, which every script without its own icon gets. */
    static boolean usableIconUrl(String u) {
        String low = u.toLowerCase();
        if (!low.startsWith("https://")) return false;
        try {
            String host = new URL(u).getHost().toLowerCase();
            if (host.endsWith("gstatic.com")) return false;
            if (host.equals("www.google.com") || host.equals("script.google.com")) return false;
        } catch (Exception e) {
            return false;
        }
        return true;
    }

    static String resolve(String base, String href) {
        try {
            String h = Html.fromHtml(href).toString().trim();
            return new URL(new URL(base), h).toString();
        } catch (Exception e) {
            return null;
        }
    }

    private Meta() { }
}
