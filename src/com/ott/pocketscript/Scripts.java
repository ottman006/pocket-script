package com.ott.pocketscript;

import android.content.Context;
import android.content.SharedPreferences;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.File;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Saved Apps Script links and link validation. Everything stays on the phone. */
final class Scripts {

    static final class Entry {
        String name;
        String url;
        boolean lock;      // "Require fingerprint" (used when the lock is set to selected scripts)
        boolean autoName;  // name was made up ("Script 2"); replace it with the page title when we learn it
        long used;         // last time it was opened, for the long-press shortcuts on the app icon
        Entry(String name, String url) { this.name = name; this.url = url; }
    }

    // Deployed Apps Script web app links, including Workspace-domain style links.
    private static final Pattern EXEC = Pattern.compile(
            "https://script\\.google\\.com/(?:a/macros/[A-Za-z0-9.-]+|macros)/s/[A-Za-z0-9_-]+/exec(?:[?#][^\\s\"'<>]*)?");
    private static final Pattern DEV = Pattern.compile(
            "https://script\\.google\\.com/(?:a/macros/[A-Za-z0-9.-]+|macros)/s/[A-Za-z0-9_-]+/dev");

    static final int OK = 0, NOT_SCRIPT = 1, DEV_LINK = 2;

    /** Pulls the first Apps Script /exec link out of any text (QR code, paste, or shared text). */
    static String extract(String text) {
        if (text == null) return null;
        String t = text.trim().replace("http://script.google.com", "https://script.google.com");
        Matcher m = EXEC.matcher(t);
        return m.find() ? m.group() : null;
    }

    static int check(String text) {
        if (extract(text) != null) return OK;
        if (text != null && DEV.matcher(text).find()) return DEV_LINK;
        return NOT_SCRIPT;
    }

    private static SharedPreferences prefs(Context c) {
        return c.getSharedPreferences("scripts", Context.MODE_PRIVATE);
    }

    static List<Entry> load(Context c) {
        List<Entry> out = new ArrayList<Entry>();
        try {
            JSONArray a = new JSONArray(prefs(c).getString("list", "[]"));
            for (int i = 0; i < a.length(); i++) {
                JSONObject o = a.getJSONObject(i);
                Entry e = new Entry(o.optString("name", "Script"), o.getString("url"));
                e.lock = o.optBoolean("lock", false);
                e.autoName = o.optBoolean("autoName", false);
                e.used = o.optLong("used", 0);
                out.add(e);
            }
        } catch (Exception ignored) { }
        return out;
    }

    static void save(Context c, List<Entry> list) {
        JSONArray a = new JSONArray();
        try {
            for (Entry e : list) {
                JSONObject o = new JSONObject();
                o.put("name", e.name);
                o.put("url", e.url);
                if (e.lock) o.put("lock", true);
                if (e.autoName) o.put("autoName", true);
                if (e.used > 0) o.put("used", e.used);
                a.put(o);
            }
        } catch (Exception ignored) { }
        prefs(c).edit().putString("list", a.toString()).apply();
    }

    /** Finds a saved script by its link, or null. */
    static Entry find(Context c, String url) {
        if (url == null) return null;
        for (Entry e : load(c)) if (e.url.equals(url)) return e;
        return null;
    }

    /** Saves changes made to one entry (matched by link). */
    static void update(Context c, Entry changed) {
        List<Entry> list = load(c);
        int i = indexOf(list, changed.url);
        if (i < 0) return;
        list.set(i, changed);
        save(c, list);
    }

    private static final String NONE = "none";

    /** The script that opens on launch: the one the user picked, or the only one saved. Null if none. */
    static Entry startup(Context c, List<Entry> list) {
        String p = prefs(c).getString("startup", null);
        if (NONE.equals(p)) return null;
        if (p != null) {
            int i = indexOf(list, p);
            if (i >= 0) return list.get(i);
        }
        return list.size() == 1 ? list.get(0) : null;
    }

    static void setStartup(Context c, String url) {
        prefs(c).edit().putString("startup", url == null ? NONE : url).apply();
    }

    /** Returns the index of a script that already has this link, or -1. */
    static int indexOf(List<Entry> list, String url) {
        for (int i = 0; i < list.size(); i++) if (list.get(i).url.equals(url)) return i;
        return -1;
    }

    // ---------- Files kept per script (icon, offline copy) ----------

    /** Short stable file name for a script link. */
    static String key(String url) {
        try {
            MessageDigest md = MessageDigest.getInstance("SHA-1");
            byte[] h = md.digest(url.getBytes("UTF-8"));
            StringBuilder sb = new StringBuilder();
            for (int i = 0; i < 10; i++) sb.append(String.format("%02x", h[i]));
            return sb.toString();
        } catch (Exception e) {
            return Integer.toHexString(url.hashCode());
        }
    }

    static File iconFile(Context c, String url) {
        File d = new File(c.getFilesDir(), "icons");
        d.mkdirs();
        return new File(d, key(url) + ".png");
    }

    static File offlineFile(Context c, String url) {
        File d = new File(c.getFilesDir(), "offline");
        d.mkdirs();
        return new File(d, key(url) + ".json");
    }

    /** Removes everything kept on the phone for a script that was removed. */
    static void deleteFiles(Context c, String url) {
        iconFile(c, url).delete();
        offlineFile(c, url).delete();
        c.getSharedPreferences("offline", Context.MODE_PRIVATE).edit().remove(key(url)).apply();
    }

    private Scripts() { }
}
