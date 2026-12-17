package com.ott.pocketscript;

import android.content.Context;
import android.content.SharedPreferences;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.ByteArrayOutputStream;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Pattern;

/**
 * The copy of a script's list that the page hands to the app (PocketScript.saveOffline), so the
 * list can show instantly on open and be looked up with no signal. Kept only in the app's
 * private storage; deleted when the script is removed.
 *
 *   { "title": "Units", "columns": ["Unit", "Location"], "rows": [["4521", "Row C"], ...],
 *     "open": "unit" }       // optional: tapping a row loads the script with ?unit=<first column>
 */
final class Offline {

    static final int MAX_CHARS = 2 * 1024 * 1024, MAX_ROWS = 10000, MAX_COLS = 8, MAX_CELL = 300;
    private static final Pattern PARAM = Pattern.compile("[A-Za-z0-9_]{1,40}");

    static final class Data {
        String title;
        String[] columns;
        List<String[]> rows = new ArrayList<String[]>();
        String open;
        long savedAt;
    }

    private static SharedPreferences flags(Context c) {
        return c.getSharedPreferences("offline", Context.MODE_PRIVATE);
    }

    /** Checks and stores what the page sent. Returns false if it doesn't fit the format. */
    static synchronized boolean save(Context c, String url, String json) {
        if (json == null || json.length() > MAX_CHARS) return false;
        try {
            JSONObject in = new JSONObject(json);
            JSONArray rows = in.optJSONArray("rows");
            if (rows == null) return false;
            JSONArray colsIn = in.optJSONArray("columns");
            int ncol = colsIn != null ? Math.min(MAX_COLS, colsIn.length()) : 0;
            if (ncol == 0) {
                // No headers given: as many columns as the widest row.
                for (int i = 0; i < Math.min(rows.length(), MAX_ROWS); i++) {
                    JSONArray r = rows.optJSONArray(i);
                    if (r != null) ncol = Math.max(ncol, Math.min(MAX_COLS, r.length()));
                }
                if (ncol == 0) ncol = 1;
            }
            JSONArray cols = new JSONArray();
            for (int i = 0; i < ncol; i++)
                cols.put(cut(colsIn != null && i < colsIn.length() ? colsIn.optString(i, "") : "", 40));
            JSONArray outRows = new JSONArray();
            for (int i = 0; i < Math.min(rows.length(), MAX_ROWS); i++) {
                JSONArray r = rows.optJSONArray(i);
                if (r == null) continue;
                JSONArray o = new JSONArray();
                for (int k = 0; k < ncol; k++) o.put(cut(k < r.length() && !r.isNull(k) ? String.valueOf(r.opt(k)) : "", MAX_CELL));
                outRows.put(o);
            }
            JSONObject out = new JSONObject();
            String title = in.optString("title", "");
            if (!title.isEmpty()) out.put("title", cut(title, 60));
            out.put("columns", cols);
            out.put("rows", outRows);
            String open = in.optString("open", "");
            if (PARAM.matcher(open).matches()) out.put("open", open);
            out.put("savedAt", System.currentTimeMillis());

            File f = Scripts.offlineFile(c, url);
            File tmp = new File(f.getPath() + ".tmp");
            FileOutputStream fo = new FileOutputStream(tmp);
            fo.write(out.toString().getBytes("UTF-8"));
            fo.close();
            if (!tmp.renameTo(f)) { f.delete(); tmp.renameTo(f); }
            return true;
        } catch (Exception e) {
            return false;
        }
    }

    static synchronized Data load(Context c, String url) {
        File f = Scripts.offlineFile(c, url);
        if (!f.exists()) return null;
        try {
            FileInputStream in = new FileInputStream(f);
            ByteArrayOutputStream b = new ByteArrayOutputStream();
            byte[] buf = new byte[16384];
            int n;
            while ((n = in.read(buf)) > 0) b.write(buf, 0, n);
            in.close();
            JSONObject o = new JSONObject(b.toString("UTF-8"));
            Data d = new Data();
            d.title = o.optString("title", null);
            JSONArray cols = o.getJSONArray("columns");
            d.columns = new String[cols.length()];
            for (int i = 0; i < cols.length(); i++) d.columns[i] = cols.optString(i, "");
            JSONArray rows = o.getJSONArray("rows");
            for (int i = 0; i < rows.length(); i++) {
                JSONArray r = rows.getJSONArray(i);
                String[] row = new String[d.columns.length];
                for (int k = 0; k < row.length; k++) row[k] = r.optString(k, "");
                d.rows.add(row);
            }
            d.open = o.has("open") ? o.getString("open") : null;
            d.savedAt = o.optLong("savedAt", 0);
            return d;
        } catch (Exception e) {
            return null;
        }
    }

    static synchronized void clear(Context c, String url) {
        Scripts.offlineFile(c, url).delete();
    }

    /** Remembers that this script tells the app when its page is ready (PocketScript.ready()). */
    static void markUsesReady(Context c, String url) {
        String k = Scripts.key(url) + ".ready";
        if (!flags(c).getBoolean(k, false)) flags(c).edit().putBoolean(k, true).apply();
    }

    static boolean usesReady(Context c, String url) {
        return flags(c).getBoolean(Scripts.key(url) + ".ready", false);
    }

    private static String cut(String s, int max) {
        if (s == null) return "";
        s = s.replace('\n', ' ').replace('\r', ' ');
        return s.length() > max ? s.substring(0, max) : s;
    }

    private Offline() { }
}
