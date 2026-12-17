package com.ott.pocketscript;

import android.app.Activity;
import android.graphics.Color;
import android.graphics.Typeface;
import android.text.Editable;
import android.text.InputType;
import android.text.TextWatcher;
import android.text.format.DateUtils;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.AdapterView;
import android.widget.BaseAdapter;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ListView;
import android.widget.TextView;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * The instant list: the script's saved copy, shown the moment the screen opens (while the live
 * page loads behind it) and when there's no signal. Scroll, search, tap. Read only.
 */
final class QuickList extends LinearLayout {

    static final int UPDATING = 0, OFFLINE = 1, OPENING = 2;

    interface Listener {
        void onRowTap(String[] row, String search);
        void onSearch(String search);
        void onRetry();
    }

    private final Activity a;
    private final Offline.Data data;
    private final Listener listener;
    private final TextView status;
    private final Button retry;
    private final EditText search;
    private final TextView count;
    private final List<String[]> shown = new ArrayList<String[]>();
    private final BaseAdapter adapter;
    private int state = UPDATING;

    private int dp(float v) {
        return (int) TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, v, getResources().getDisplayMetrics());
    }

    QuickList(Activity act, Offline.Data d, Listener l) {
        super(act);
        a = act;
        data = d;
        listener = l;
        setOrientation(VERTICAL);
        setBackgroundColor(0xFFF5F7FA);
        setClickable(true);

        LinearLayout bar = new LinearLayout(act);
        bar.setOrientation(HORIZONTAL);
        bar.setGravity(Gravity.CENTER_VERTICAL);
        bar.setBackgroundColor(HomeActivity.PRIMARY);
        bar.setPadding(dp(16), dp(10), dp(10), dp(10));
        status = new TextView(act);
        status.setTextColor(Color.WHITE);
        status.setTextSize(14);
        bar.addView(status, new LinearLayout.LayoutParams(0, -2, 1f));
        retry = new Button(act);
        retry.setText("Try again");
        retry.setAllCaps(false);
        retry.setTextColor(Color.BLACK);
        retry.setBackgroundColor(HomeActivity.ACCENT);
        retry.setPadding(dp(14), dp(6), dp(14), dp(6));
        retry.setMinHeight(0);
        retry.setMinimumHeight(0);
        retry.setOnClickListener(new OnClickListener() {
            public void onClick(View v) { listener.onRetry(); }
        });
        bar.addView(retry, new LinearLayout.LayoutParams(-2, -2));
        addView(bar);

        search = new EditText(act);
        search.setHint(d.title != null && !d.title.isEmpty() ? "Search " + d.title.toLowerCase(Locale.US) : "Search");
        search.setSingleLine(true);
        search.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS);
        search.setTextSize(17);
        search.setBackgroundColor(Color.WHITE);
        search.setPadding(dp(16), dp(12), dp(16), dp(12));
        search.addTextChangedListener(new TextWatcher() {
            public void beforeTextChanged(CharSequence s, int a1, int b, int c) { }
            public void onTextChanged(CharSequence s, int a1, int b, int c) { }
            public void afterTextChanged(Editable e) { filter(); listener.onSearch(searchText()); }
        });
        addView(search, new LinearLayout.LayoutParams(-1, -2));

        count = new TextView(act);
        count.setTextSize(13);
        count.setTextColor(0xFF718096);
        count.setPadding(dp(16), dp(8), dp(16), dp(4));
        addView(count);

        ListView lv = new ListView(act);
        lv.setDividerHeight(dp(1));
        adapter = new BaseAdapter() {
            public int getCount() { return shown.size(); }
            public Object getItem(int i) { return shown.get(i); }
            public long getItemId(int i) { return i; }
            public View getView(int i, View v, ViewGroup parent) { return row(shown.get(i), v); }
        };
        lv.setAdapter(adapter);
        lv.setOnItemClickListener(new AdapterView.OnItemClickListener() {
            public void onItemClick(AdapterView<?> p, View v, int i, long id) {
                listener.onRowTap(shown.get(i), searchText());
            }
        });
        addView(lv, new LinearLayout.LayoutParams(-1, 0, 1f));

        filter();
        setState(UPDATING, null);
    }

    String searchText() { return search.getText().toString().trim(); }
    int state() { return state; }
    Offline.Data data() { return data; }

    void setState(int s, String detail) {
        state = s;
        String when = data.savedAt > 0
                ? DateUtils.formatDateTime(a, data.savedAt, DateUtils.FORMAT_SHOW_TIME
                    | (DateUtils.isToday(data.savedAt) ? 0 : DateUtils.FORMAT_SHOW_DATE | DateUtils.FORMAT_ABBREV_MONTH))
                : "";
        if (s == OFFLINE) {
            status.setText("Offline \u00b7 read only\nLast updated " + when);
            retry.setVisibility(VISIBLE);
        } else if (s == OPENING) {
            status.setText("Opening " + (detail == null ? "" : detail) + "\u2026");
            retry.setVisibility(GONE);
        } else {
            status.setText("Updating\u2026  (saved " + when + ")");
            retry.setVisibility(GONE);
        }
    }

    private void filter() {
        String q = searchText().toLowerCase(Locale.US);
        shown.clear();
        for (String[] r : data.rows) {
            if (q.isEmpty()) { shown.add(r); continue; }
            for (String cell : r) if (cell.toLowerCase(Locale.US).contains(q)) { shown.add(r); break; }
        }
        String noun = data.title != null && !data.title.isEmpty() ? data.title.toLowerCase(Locale.US) : "items";
        count.setText(q.isEmpty() ? data.rows.size() + " " + noun
                : shown.size() + " of " + data.rows.size() + " " + noun);
        adapter.notifyDataSetChanged();
    }

    private View row(String[] r, View reuse) {
        LinearLayout row;
        TextView first, rest;
        if (reuse instanceof LinearLayout && reuse.getTag() != null) {
            row = (LinearLayout) reuse;
            first = (TextView) row.getChildAt(0);
            rest = (TextView) row.getChildAt(1);
        } else {
            row = new LinearLayout(a);
            row.setOrientation(VERTICAL);
            row.setBackgroundColor(Color.WHITE);
            row.setPadding(dp(16), dp(12), dp(16), dp(12));
            row.setTag("row");
            first = new TextView(a);
            first.setTextSize(17);
            first.setTypeface(Typeface.DEFAULT_BOLD);
            first.setTextColor(0xFF1A202C);
            rest = new TextView(a);
            rest.setTextSize(14);
            rest.setTextColor(0xFF4A5568);
            row.addView(first);
            row.addView(rest);
        }
        first.setText(r.length > 0 ? r[0] : "");
        StringBuilder sb = new StringBuilder();
        for (int i = 1; i < r.length; i++) {
            if (r[i] == null || r[i].isEmpty()) continue;
            if (sb.length() > 0) sb.append("  \u00b7  ");
            sb.append(r[i]);
        }
        rest.setText(sb.toString());
        rest.setVisibility(sb.length() > 0 ? VISIBLE : GONE);
        return row;
    }
}
