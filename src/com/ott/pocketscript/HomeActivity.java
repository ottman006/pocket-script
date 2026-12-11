package com.ott.pocketscript;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.content.DialogInterface;
import android.content.Intent;
import android.graphics.Bitmap;
import android.graphics.Color;
import android.graphics.Typeface;
import android.os.Bundle;
import android.text.InputType;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.AdapterView;
import android.widget.BaseAdapter;
import android.widget.Button;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ListView;
import android.widget.TextView;
import android.widget.Toast;

import com.google.zxing.BarcodeFormat;
import com.google.zxing.EncodeHintType;
import com.google.zxing.common.BitMatrix;
import com.google.zxing.qrcode.QRCodeWriter;

import java.util.EnumMap;
import java.util.List;
import java.util.Map;

public class HomeActivity extends Activity {

    static final int REQ_SCAN = 1;
    static final int PRIMARY = 0xFF1E3A5F;
    static final int ACCENT = 0xFFF59E0B;

    private List<Scripts.Entry> scripts;
    private FrameLayout root;

    @Override
    protected void onCreate(Bundle state) {
        super.onCreate(state);
        root = new FrameLayout(this);
        setContentView(EdgeToEdge.wrap(this, root, PRIMARY, 0xFFF5F7FA));
        // The starred script is opened by the launcher entry (MainActivity), never from here,
        // so Back from a script always lands on this menu without reopening anything.
        if (state == null) handleShare(getIntent());
    }

    @Override
    protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        handleShare(intent);
    }

    @Override
    protected void onResume() {
        super.onResume();
        render();
    }

    private boolean handleShare(Intent intent) {
        if (intent == null || !Intent.ACTION_SEND.equals(intent.getAction())) return false;
        String text = intent.getStringExtra(Intent.EXTRA_TEXT);
        intent.setAction(Intent.ACTION_MAIN);
        offerLink(text, true);
        return true;
    }

    // ---------- UI ----------

    private int dp(float v) {
        return (int) TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, v, getResources().getDisplayMetrics());
    }

    private Button bigButton(String label, boolean primary) {
        Button b = new Button(this);
        b.setText(label);
        b.setAllCaps(false);
        b.setTextSize(17);
        if (primary) {
            b.setBackgroundColor(ACCENT);
            b.setTextColor(Color.BLACK);
            b.setTypeface(Typeface.DEFAULT_BOLD);
        } else {
            b.setBackgroundColor(Color.TRANSPARENT);
            b.setTextColor(PRIMARY);
        }
        b.setPadding(dp(16), dp(14), dp(16), dp(14));
        return b;
    }

    private void render() {
        scripts = Scripts.load(this);
        root.removeAllViews();

        LinearLayout col = new LinearLayout(this);
        col.setOrientation(LinearLayout.VERTICAL);
        col.setBackgroundColor(0xFFF5F7FA);
        root.addView(col, new FrameLayout.LayoutParams(-1, -1));

        Button scan = bigButton("Scan QR code", true);
        scan.setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) { startScan(); }
        });
        Button paste = bigButton("Paste a link instead", false);
        paste.setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) { showPasteDialog(); }
        });

        if (scripts.isEmpty()) {
            col.setGravity(Gravity.CENTER);
            col.setPadding(dp(32), dp(32), dp(32), dp(32));

            ImageView icon = new ImageView(this);
            icon.setImageResource(R.mipmap.ic_launcher);
            col.addView(icon, new LinearLayout.LayoutParams(dp(96), dp(96)));

            TextView title = new TextView(this);
            title.setText("Pocket Script");
            title.setTextSize(26);
            title.setTypeface(Typeface.DEFAULT_BOLD);
            title.setTextColor(PRIMARY);
            title.setGravity(Gravity.CENTER);
            title.setPadding(0, dp(16), 0, dp(8));
            col.addView(title);

            TextView sub = new TextView(this);
            sub.setText("Scan the QR code for your Apps Script web app and it opens here like a regular app.");
            sub.setTextSize(16);
            sub.setTextColor(0xFF4A5568);
            sub.setGravity(Gravity.CENTER);
            sub.setPadding(0, 0, 0, dp(32));
            col.addView(sub);

            col.addView(scan, new LinearLayout.LayoutParams(-1, -2));
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, -2);
            lp.topMargin = dp(8);
            col.addView(paste, lp);
            return;
        }

        TextView appBar = new TextView(this);
        appBar.setText("Pocket Script");
        appBar.setTextSize(20);
        appBar.setTypeface(Typeface.DEFAULT_BOLD);
        appBar.setTextColor(Color.WHITE);
        appBar.setBackgroundColor(PRIMARY);
        appBar.setPadding(dp(20), dp(14), dp(20), dp(14));
        col.addView(appBar);

        TextView header = new TextView(this);
        header.setText("Your scripts");
        header.setTextSize(14);
        header.setTypeface(Typeface.DEFAULT_BOLD);
        header.setTextColor(0xFF718096);
        header.setPadding(dp(20), dp(20), dp(20), dp(8));
        col.addView(header);

        ListView lv = new ListView(this);
        lv.setDividerHeight(dp(1));
        lv.setAdapter(new BaseAdapter() {
            public int getCount() { return scripts.size(); }
            public Object getItem(int i) { return scripts.get(i); }
            public long getItemId(int i) { return i; }
            public View getView(int i, View v, ViewGroup parent) {
                Scripts.Entry start = Scripts.startup(HomeActivity.this, scripts);
                boolean isStart = start != null && start.url.equals(scripts.get(i).url);
                LinearLayout row = new LinearLayout(HomeActivity.this);
                row.setOrientation(LinearLayout.VERTICAL);
                row.setPadding(dp(20), dp(16), dp(20), dp(16));
                row.setBackgroundColor(Color.WHITE);
                TextView n = new TextView(HomeActivity.this);
                n.setText(isStart ? "\u2605 " + scripts.get(i).name : scripts.get(i).name);
                n.setTextSize(18);
                n.setTextColor(0xFF1A202C);
                TextView u = new TextView(HomeActivity.this);
                u.setText(isStart ? "Opens on launch \u00b7 Hold for options" : "Hold for options");
                u.setTextSize(13);
                u.setTextColor(0xFF718096);
                row.addView(n);
                row.addView(u);
                return row;
            }
        });
        lv.setOnItemClickListener(new AdapterView.OnItemClickListener() {
            public void onItemClick(AdapterView<?> p, View v, int i, long id) { open(scripts.get(i)); }
        });
        lv.setOnItemLongClickListener(new AdapterView.OnItemLongClickListener() {
            public boolean onItemLongClick(AdapterView<?> p, View v, int i, long id) {
                showOptions(i);
                return true;
            }
        });
        col.addView(lv, new LinearLayout.LayoutParams(-1, 0, 1f));

        LinearLayout bar = new LinearLayout(this);
        bar.setOrientation(LinearLayout.VERTICAL);
        bar.setPadding(dp(20), dp(12), dp(20), dp(16));
        bar.addView(scan, new LinearLayout.LayoutParams(-1, -2));
        bar.addView(paste, new LinearLayout.LayoutParams(-1, -2));
        col.addView(bar);
    }

    // ---------- Actions ----------

    private void open(Scripts.Entry e) {
        startActivity(WebActivity.intentFor(this, e));
    }

    private void startScan() {
        startActivityForResult(new Intent(this, ScanActivity.class), REQ_SCAN);
    }

    @Override
    protected void onActivityResult(int req, int res, Intent data) {
        super.onActivityResult(req, res, data);
        if (req != REQ_SCAN) return;
        if (res == RESULT_OK && data != null) {
            offerLink(data.getStringExtra("url"), false);
        } else if (res == ScanActivity.RESULT_PASTE) {
            showPasteDialog();
        }
    }

    private String clipboardText() {
        try {
            ClipboardManager cm = (ClipboardManager) getSystemService(Context.CLIPBOARD_SERVICE);
            ClipData clip = cm.getPrimaryClip();
            if (clip != null && clip.getItemCount() > 0) {
                CharSequence t = clip.getItemAt(0).coerceToText(this);
                return t == null ? null : t.toString();
            }
        } catch (Exception ignored) { }
        return null;
    }

    private void showPasteDialog() {
        final EditText input = new EditText(this);
        input.setHint("https://script.google.com/macros/s/…/exec");
        input.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_URI);
        String clip = Scripts.extract(clipboardText());
        if (clip != null) input.setText(clip);
        FrameLayout wrap = new FrameLayout(this);
        wrap.setPadding(dp(20), dp(8), dp(20), 0);
        wrap.addView(input);

        new AlertDialog.Builder(this)
                .setTitle("Paste your Apps Script link")
                .setMessage("Use the web app link from Deploy → Manage deployments. It ends in /exec.")
                .setView(wrap)
                .setPositiveButton("Add", new DialogInterface.OnClickListener() {
                    public void onClick(DialogInterface d, int w) { offerLink(input.getText().toString(), false); }
                })
                .setNegativeButton("Cancel", null)
                .show();
    }

    /** Validates a link, then asks for a name and saves it. */
    private void offerLink(String raw, boolean fromShare) {
        int status = Scripts.check(raw);
        if (status == Scripts.DEV_LINK) {
            alert("That's a test link", "Links ending in /dev only work for the script's owner. Use the deployed link that ends in /exec.");
            return;
        }
        if (status != Scripts.OK) {
            alert("Not an Apps Script link",
                    "Pocket Script opens Google Apps Script web apps. The link should look like:\n\nhttps://script.google.com/macros/s/…/exec");
            return;
        }
        final String url = Scripts.extract(raw);
        final List<Scripts.Entry> list = Scripts.load(this);
        int existing = Scripts.indexOf(list, url);
        if (existing >= 0) {
            Toast.makeText(this, "You already have this one: " + list.get(existing).name, Toast.LENGTH_SHORT).show();
            open(list.get(existing));
            return;
        }

        final EditText name = new EditText(this);
        name.setHint("For example: Unit Tracker, Inventory, Schedule");
        name.setSingleLine(true);
        name.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_CAP_WORDS);
        FrameLayout wrap = new FrameLayout(this);
        wrap.setPadding(dp(20), dp(8), dp(20), 0);
        wrap.addView(name);

        new AlertDialog.Builder(this)
                .setTitle("Name this script")
                .setView(wrap)
                .setPositiveButton("Save", new DialogInterface.OnClickListener() {
                    public void onClick(DialogInterface d, int w) {
                        String n = name.getText().toString().trim();
                        if (n.isEmpty()) n = "Script " + (list.size() + 1);
                        Scripts.Entry e = new Scripts.Entry(n, url);
                        // Keep the current startup script (including an automatic single one) when adding more.
                        Scripts.Entry current = Scripts.startup(HomeActivity.this, list);
                        if (current != null) Scripts.setStartup(HomeActivity.this, current.url);
                        list.add(e);
                        Scripts.save(HomeActivity.this, list);
                        render();
                        open(e);
                    }
                })
                .setNegativeButton("Cancel", null)
                .show();
    }

    private void showOptions(final int index) {
        final Scripts.Entry e = scripts.get(index);
        Scripts.Entry start = Scripts.startup(this, scripts);
        final boolean isStart = start != null && start.url.equals(e.url);
        String[] items = {isStart ? "Stop opening on launch" : "Open on launch",
                "Show QR code to share", "Rename", "Copy link", "Remove"};
        new AlertDialog.Builder(this)
                .setTitle(e.name)
                .setItems(items, new DialogInterface.OnClickListener() {
                    public void onClick(DialogInterface d, int which) {
                        if (which == 0) {
                            Scripts.setStartup(HomeActivity.this, isStart ? null : e.url);
                            Toast.makeText(HomeActivity.this, isStart
                                    ? "Pocket Script will open to your list"
                                    : e.name + " will open when you launch Pocket Script", Toast.LENGTH_SHORT).show();
                            render();
                        }
                        else if (which == 1) showQr(e);
                        else if (which == 2) rename(index);
                        else if (which == 3) {
                            ClipboardManager cm = (ClipboardManager) getSystemService(Context.CLIPBOARD_SERVICE);
                            cm.setPrimaryClip(ClipData.newPlainText(e.name, e.url));
                            Toast.makeText(HomeActivity.this, "Link copied", Toast.LENGTH_SHORT).show();
                        } else confirmRemove(index);
                    }
                })
                .show();
    }

    private void rename(final int index) {
        final EditText name = new EditText(this);
        name.setText(scripts.get(index).name);
        name.setSingleLine(true);
        name.setSelectAllOnFocus(true);
        FrameLayout wrap = new FrameLayout(this);
        wrap.setPadding(dp(20), dp(8), dp(20), 0);
        wrap.addView(name);
        new AlertDialog.Builder(this)
                .setTitle("Rename")
                .setView(wrap)
                .setPositiveButton("Save", new DialogInterface.OnClickListener() {
                    public void onClick(DialogInterface d, int w) {
                        String n = name.getText().toString().trim();
                        if (n.isEmpty()) return;
                        scripts.get(index).name = n;
                        Scripts.save(HomeActivity.this, scripts);
                        render();
                    }
                })
                .setNegativeButton("Cancel", null)
                .show();
    }

    private void confirmRemove(final int index) {
        new AlertDialog.Builder(this)
                .setTitle("Remove " + scripts.get(index).name + "?")
                .setMessage("This only removes it from this phone. The script itself isn't touched.")
                .setPositiveButton("Remove", new DialogInterface.OnClickListener() {
                    public void onClick(DialogInterface d, int w) {
                        scripts.remove(index);
                        Scripts.save(HomeActivity.this, scripts);
                        render();
                    }
                })
                .setNegativeButton("Cancel", null)
                .show();
    }

    /** Shows the script's link as a QR code so a coworker can scan it straight off this screen. */
    private void showQr(Scripts.Entry e) {
        try {
            Map<EncodeHintType, Object> hints = new EnumMap<EncodeHintType, Object>(EncodeHintType.class);
            hints.put(EncodeHintType.MARGIN, 2);
            int size = dp(260);
            BitMatrix m = new QRCodeWriter().encode(e.url, BarcodeFormat.QR_CODE, size, size, hints);
            int w = m.getWidth(), h = m.getHeight();
            int[] px = new int[w * h];
            for (int y = 0; y < h; y++)
                for (int x = 0; x < w; x++)
                    px[y * w + x] = m.get(x, y) ? Color.BLACK : Color.WHITE;
            Bitmap bmp = Bitmap.createBitmap(px, w, h, Bitmap.Config.ARGB_8888);
            ImageView iv = new ImageView(this);
            iv.setImageBitmap(bmp);
            iv.setPadding(dp(16), dp(16), dp(16), dp(16));
            new AlertDialog.Builder(this)
                    .setTitle(e.name)
                    .setMessage("Scan this with Pocket Script on another phone to add this script.")
                    .setView(iv)
                    .setPositiveButton("Done", null)
                    .show();
        } catch (Exception ex) {
            Toast.makeText(this, "Couldn't make the QR code", Toast.LENGTH_SHORT).show();
        }
    }

    private void alert(String title, String msg) {
        new AlertDialog.Builder(this).setTitle(title).setMessage(msg).setPositiveButton("OK", null).show();
    }
}
