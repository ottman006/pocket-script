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
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.provider.Settings;
import android.text.InputType;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.AdapterView;
import android.widget.BaseAdapter;
import android.widget.Button;
import android.widget.CheckBox;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ListView;
import android.widget.RadioButton;
import android.widget.RadioGroup;
import android.widget.ScrollView;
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
    static final String PRIVACY_URL = "https://github.com/ottman006/pocket-script/blob/main/PRIVACY.md";
    static final String SOURCE_URL = "https://github.com/ottman006/pocket-script";

    private List<Scripts.Entry> scripts;
    private FrameLayout root;
    private Lock.Gate gate;
    private AlertDialog dialog;          // the dialog on screen, closed if the app locks
    private String pendingShare;         // a shared link that arrived while locked

    @Override
    protected void onCreate(Bundle state) {
        super.onCreate(state);
        root = new FrameLayout(this);
        FrameLayout shell = EdgeToEdge.wrap(this, root, PRIMARY, 0xFFF5F7FA);
        setContentView(shell);
        gate = new Lock.Gate(this, shell, new Lock.Gate.Needs() {
            public boolean now() { return Lock.needed(HomeActivity.this, null); }
        }, new Lock.Gate.Unlocked() {
            public void run() { takePendingShare(); }
        });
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
        if (gate.isLockingNow() && dialog != null) dialog.dismiss();
        gate.check();
        if (!gate.showing()) takePendingShare();
    }

    @Override
    protected void onStop() {
        super.onStop();
        gate.coverIfImmediate();
    }

    private boolean handleShare(Intent intent) {
        if (intent == null || !Intent.ACTION_SEND.equals(intent.getAction())) return false;
        String text = intent.getStringExtra(Intent.EXTRA_TEXT);
        intent.setAction(Intent.ACTION_MAIN);
        pendingShare = text == null ? "" : text;
        if (!gate.isLockingNow()) takePendingShare();
        return true;
    }

    private void takePendingShare() {
        if (pendingShare == null) return;
        String t = pendingShare;
        pendingShare = null;
        offerLink(t, true);
    }

    private AlertDialog show(AlertDialog.Builder b) {
        if (dialog != null && dialog.isShowing()) dialog.dismiss();
        dialog = b.show();
        return dialog;
    }

    @SuppressWarnings("deprecation")
    @Override
    public void onBackPressed() {
        if (gate.showing()) moveTaskToBack(true);
        else super.onBackPressed();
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
            Button settings = bigButton("Settings & privacy", false);
            settings.setTextSize(14);
            settings.setTextColor(0xFF718096);
            settings.setOnClickListener(new View.OnClickListener() {
                public void onClick(View v) { showSettings(); }
            });
            LinearLayout.LayoutParams sp = new LinearLayout.LayoutParams(-1, -2);
            sp.topMargin = dp(24);
            col.addView(settings, sp);
            return;
        }

        LinearLayout appBar = new LinearLayout(this);
        appBar.setOrientation(LinearLayout.HORIZONTAL);
        appBar.setGravity(Gravity.CENTER_VERTICAL);
        appBar.setBackgroundColor(PRIMARY);
        TextView appTitle = new TextView(this);
        appTitle.setText("Pocket Script");
        appTitle.setTextSize(20);
        appTitle.setTypeface(Typeface.DEFAULT_BOLD);
        appTitle.setTextColor(Color.WHITE);
        appTitle.setPadding(dp(20), dp(14), dp(8), dp(14));
        appBar.addView(appTitle, new LinearLayout.LayoutParams(0, -2, 1f));
        TextView gear = new TextView(this);
        gear.setText("\u2699");
        gear.setTextSize(24);
        gear.setTextColor(Color.WHITE);
        gear.setGravity(Gravity.CENTER);
        gear.setContentDescription("Settings");
        gear.setPadding(dp(18), dp(8), dp(18), dp(8));
        gear.setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) { showSettings(); }
        });
        appBar.addView(gear, new LinearLayout.LayoutParams(-2, -1));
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
                Scripts.Entry e = scripts.get(i);
                Scripts.Entry start = Scripts.startup(HomeActivity.this, scripts);
                boolean isStart = start != null && start.url.equals(e.url);
                boolean locked = Lock.mode(HomeActivity.this) == Lock.SELECTED && e.lock;
                LinearLayout row = new LinearLayout(HomeActivity.this);
                row.setOrientation(LinearLayout.HORIZONTAL);
                row.setGravity(Gravity.CENTER_VERTICAL);
                row.setPadding(dp(16), dp(12), dp(20), dp(12));
                row.setBackgroundColor(Color.WHITE);
                ImageView pic = new ImageView(HomeActivity.this);
                pic.setImageBitmap(Shortcuts.picture(HomeActivity.this, e, dp(44), false));
                LinearLayout.LayoutParams pp = new LinearLayout.LayoutParams(dp(44), dp(44));
                pp.rightMargin = dp(16);
                row.addView(pic, pp);
                LinearLayout texts = new LinearLayout(HomeActivity.this);
                texts.setOrientation(LinearLayout.VERTICAL);
                TextView n = new TextView(HomeActivity.this);
                n.setText((isStart ? "\u2605 " : "") + e.name + (locked ? "  \uD83D\uDD12" : ""));
                n.setTextSize(18);
                n.setTextColor(0xFF1A202C);
                TextView u = new TextView(HomeActivity.this);
                u.setText(isStart ? "Opens on launch \u00b7 Hold for options" : "Hold for options");
                u.setTextSize(13);
                u.setTextColor(0xFF718096);
                texts.addView(n);
                texts.addView(u);
                row.addView(texts, new LinearLayout.LayoutParams(0, -2, 1f));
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
        if (Lock.onActivityResult(req, res)) return;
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

        show(new AlertDialog.Builder(this)
                .setTitle("Paste your Apps Script link")
                .setMessage("Use the web app link from Deploy → Manage deployments. It ends in /exec.")
                .setView(wrap)
                .setPositiveButton("Add", new DialogInterface.OnClickListener() {
                    public void onClick(DialogInterface d, int w) { offerLink(input.getText().toString(), false); }
                })
                .setNegativeButton("Cancel", null));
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
        name.setHint("Looking up the name\u2026");
        name.setSingleLine(true);
        name.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_CAP_WORDS);
        FrameLayout wrap = new FrameLayout(this);
        wrap.setPadding(dp(20), dp(8), dp(20), 0);
        wrap.addView(name);

        // Fill in the name (and grab the icon) from the script's page while the box is open.
        final Bitmap[] icon = {null};
        final boolean[] saved = {false};
        final Context app = getApplicationContext();
        Meta.lookup(this, url, new Meta.Callback() {
            public void done(String title, Bitmap ic) {
                icon[0] = ic;
                if (saved[0]) {
                    // Already saved: keep the icon if the script is still there.
                    if (ic != null && Scripts.find(app, url) != null) {
                        Meta.saveIcon(app, url, ic);
                        Shortcuts.refreshInBackground(app);
                        if (!isFinishing()) render();
                    }
                    return;
                }
                name.setHint("For example: Unit Tracker, Inventory, Schedule");
                if (title != null && name.getText().length() == 0) {
                    name.setText(title);
                    name.setSelection(0, title.length());
                }
            }
        });

        show(new AlertDialog.Builder(this)
                .setTitle("Name this script")
                .setView(wrap)
                .setPositiveButton("Save", new DialogInterface.OnClickListener() {
                    public void onClick(DialogInterface d, int w) {
                        saved[0] = true;
                        String n = name.getText().toString().trim();
                        Scripts.Entry e = new Scripts.Entry(n, url);
                        if (n.isEmpty()) {
                            e.name = "Script " + (list.size() + 1);
                            e.autoName = true;   // replaced by the page's title when it opens
                        }
                        if (icon[0] != null) Meta.saveIcon(HomeActivity.this, url, icon[0]);
                        // Keep the current startup script (including an automatic single one) when adding more.
                        Scripts.Entry current = Scripts.startup(HomeActivity.this, list);
                        if (current != null) Scripts.setStartup(HomeActivity.this, current.url);
                        list.add(e);
                        Scripts.save(HomeActivity.this, list);
                        render();
                        open(e);
                    }
                })
                .setNegativeButton("Cancel", null));
    }

    private void showOptions(final int index) {
        final Scripts.Entry e = scripts.get(index);
        Scripts.Entry start = Scripts.startup(this, scripts);
        final boolean isStart = start != null && start.url.equals(e.url);
        final boolean perScript = Lock.mode(this) == Lock.SELECTED;
        final List<String> items = new java.util.ArrayList<String>();
        items.add(isStart ? "Stop opening on launch" : "Open on launch");
        items.add("Add to home screen");
        if (perScript) items.add(e.lock ? "Stop requiring fingerprint" : "Require fingerprint");
        items.add(e.noSnapshot ? "Remember last screen" : "Don't remember last screen");
        items.add("Show QR code to share");
        items.add("Rename");
        items.add("Copy link");
        items.add("Remove");
        show(new AlertDialog.Builder(this)
                .setTitle(e.name)
                .setItems(items.toArray(new String[0]), new DialogInterface.OnClickListener() {
                    public void onClick(DialogInterface d, int which) {
                        String pick = items.get(which);
                        if (pick.endsWith("on launch")) {
                            Scripts.setStartup(HomeActivity.this, isStart ? null : e.url);
                            Toast.makeText(HomeActivity.this, isStart
                                    ? "Pocket Script will open to your list"
                                    : e.name + " will open when you launch Pocket Script", Toast.LENGTH_SHORT).show();
                            render();
                        } else if (pick.equals("Add to home screen")) {
                            String msg = Shortcuts.pin(HomeActivity.this, e);
                            if (msg != null) Toast.makeText(HomeActivity.this, msg, Toast.LENGTH_LONG).show();
                        } else if (pick.endsWith("fingerprint")) {
                            toggleScriptLock(e);
                        } else if (pick.endsWith("last screen")) {
                            e.noSnapshot = !e.noSnapshot;
                            Scripts.update(HomeActivity.this, e);
                            if (e.noSnapshot) Snapshot.delete(HomeActivity.this, e.url);
                            Toast.makeText(HomeActivity.this, e.noSnapshot
                                    ? e.name + " will always start fresh"
                                    : e.name + " will open showing where you left off", Toast.LENGTH_SHORT).show();
                        } else if (pick.startsWith("Show QR")) showQr(e);
                        else if (pick.equals("Rename")) rename(index);
                        else if (pick.equals("Copy link")) {
                            ClipboardManager cm = (ClipboardManager) getSystemService(Context.CLIPBOARD_SERVICE);
                            cm.setPrimaryClip(ClipData.newPlainText(e.name, e.url));
                            Toast.makeText(HomeActivity.this, "Link copied", Toast.LENGTH_SHORT).show();
                        } else confirmRemove(index);
                    }
                }));
    }

    /** Turning a script's lock on or off always needs the owner. */
    private void toggleScriptLock(final Scripts.Entry e) {
        Lock.authenticate(this, e.lock ? "Confirm to stop locking " + e.name : "Confirm to lock " + e.name, new Lock.Callback() {
            public void done(boolean ok) {
                if (!ok) return;
                e.lock = !e.lock;
                Scripts.update(HomeActivity.this, e);
                Toast.makeText(HomeActivity.this, e.lock ? e.name + " now needs your fingerprint"
                        : e.name + " no longer needs your fingerprint", Toast.LENGTH_SHORT).show();
                render();
            }
        });
    }

    private void rename(final int index) {
        final EditText name = new EditText(this);
        name.setText(scripts.get(index).name);
        name.setSingleLine(true);
        name.setSelectAllOnFocus(true);
        FrameLayout wrap = new FrameLayout(this);
        wrap.setPadding(dp(20), dp(8), dp(20), 0);
        wrap.addView(name);
        show(new AlertDialog.Builder(this)
                .setTitle("Rename")
                .setView(wrap)
                .setPositiveButton("Save", new DialogInterface.OnClickListener() {
                    public void onClick(DialogInterface d, int w) {
                        String n = name.getText().toString().trim();
                        if (n.isEmpty()) return;
                        scripts.get(index).name = n;
                        scripts.get(index).autoName = false;
                        Scripts.save(HomeActivity.this, scripts);
                        Shortcuts.refreshInBackground(HomeActivity.this);
                        render();
                    }
                })
                .setNegativeButton("Cancel", null));
    }

    private void confirmRemove(final int index) {
        show(new AlertDialog.Builder(this)
                .setTitle("Remove " + scripts.get(index).name + "?")
                .setMessage("This only removes it from this phone, along with its saved screen and icon. "
                        + "The script itself isn't touched.")
                .setPositiveButton("Remove", new DialogInterface.OnClickListener() {
                    public void onClick(DialogInterface d, int w) {
                        Scripts.Entry gone = scripts.remove(index);
                        Scripts.save(HomeActivity.this, scripts);
                        Scripts.deleteFiles(HomeActivity.this, gone.url);
                        Shortcuts.refreshInBackground(HomeActivity.this);
                        render();
                    }
                })
                .setNegativeButton("Cancel", null));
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
            show(new AlertDialog.Builder(this)
                    .setTitle(e.name)
                    .setMessage("Scan this with Pocket Script on another phone to add this script.")
                    .setView(iv)
                    .setPositiveButton("Done", null));
        } catch (Exception ex) {
            Toast.makeText(this, "Couldn't make the QR code", Toast.LENGTH_SHORT).show();
        }
    }

    private void alert(String title, String msg) {
        show(new AlertDialog.Builder(this).setTitle(title).setMessage(msg).setPositiveButton("OK", null));
    }

    // ---------- Settings ----------

    private void showSettings() {
        int m = Lock.mode(this);
        String lockState = m == Lock.APP ? "On for the whole app" : m == Lock.SELECTED ? "On for selected scripts" : "Off";
        final String[] items = {"App lock  (" + lockState + ")", "Privacy policy", "About Pocket Script"};
        show(new AlertDialog.Builder(this)
                .setTitle("Settings")
                .setItems(items, new DialogInterface.OnClickListener() {
                    public void onClick(DialogInterface d, int which) {
                        if (which == 0) openLockSettings();
                        else if (which == 1) openLink(PRIVACY_URL);
                        else showAbout();
                    }
                }));
    }

    private void openLink(String url) {
        try {
            startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse(url)));
        } catch (Exception e) {
            Toast.makeText(this, "No app can open " + url, Toast.LENGTH_LONG).show();
        }
    }

    private void showAbout() {
        String ver = "";
        try { ver = getPackageManager().getPackageInfo(getPackageName(), 0).versionName; } catch (Exception ignored) { }
        show(new AlertDialog.Builder(this)
                .setTitle("Pocket Script " + ver)
                .setMessage("Turns Google Apps Script web apps into apps on your phone.\n\n"
                        + "\u00a9 2026 Alan Ott Jr\n"
                        + "Free and open source (GPL-3.0). Uses ZXing (Apache 2.0) for QR codes.\n\n"
                        + "Pocket Script doesn't collect or send anything about you.")
                .setPositiveButton("OK", null)
                .setNeutralButton("Source code", new DialogInterface.OnClickListener() {
                    public void onClick(DialogInterface d, int w) { openLink(SOURCE_URL); }
                }));
    }

    /** Changing the lock (on, off, or anything else) needs the owner first. */
    private void openLockSettings() {
        if (!Lock.deviceSecure(this)) {
            show(new AlertDialog.Builder(this)
                    .setTitle("Set up a screen lock first")
                    .setMessage("App lock uses your phone's fingerprint and screen lock. Add a PIN, pattern or "
                            + "password (and a fingerprint if your phone has a sensor) in your phone's settings, then come back.")
                    .setPositiveButton("Open phone settings", new DialogInterface.OnClickListener() {
                        public void onClick(DialogInterface d, int w) {
                            try { startActivity(new Intent(Settings.ACTION_SECURITY_SETTINGS)); }
                            catch (Exception e) { startActivity(new Intent(Settings.ACTION_SETTINGS)); }
                        }
                    })
                    .setNegativeButton("Not now", null));
            return;
        }
        Lock.authenticate(this, "Confirm it's you to change the app lock", new Lock.Callback() {
            public void done(boolean ok) { if (ok) showLockSettings(); }
        });
    }

    private TextView label(String t) {
        TextView v = new TextView(this);
        v.setText(t);
        v.setTextSize(14);
        v.setTypeface(Typeface.DEFAULT_BOLD);
        v.setTextColor(PRIMARY);
        v.setPadding(0, dp(16), 0, dp(4));
        return v;
    }

    private TextView note(String t) {
        TextView v = new TextView(this);
        v.setText(t);
        v.setTextSize(13);
        v.setTextColor(0xFF718096);
        v.setPadding(dp(4), dp(2), 0, dp(4));
        return v;
    }

    private RadioGroup radios(String[] labels, int checked) {
        RadioGroup g = new RadioGroup(this);
        for (int i = 0; i < labels.length; i++) {
            RadioButton b = new RadioButton(this);
            b.setText(labels[i]);
            b.setTextSize(16);
            b.setId(1000 + i);
            g.addView(b);
        }
        g.check(1000 + checked);
        return g;
    }

    private void showLockSettings() {
        LinearLayout col = new LinearLayout(this);
        col.setOrientation(LinearLayout.VERTICAL);
        col.setPadding(dp(24), dp(4), dp(24), dp(8));

        col.addView(label("Lock"));
        final RadioGroup mode = radios(new String[]{"Off", "Whole app", "Only selected scripts"}, Lock.mode(this));
        col.addView(mode);
        col.addView(note("Selected scripts: hold a script in your list and pick \"Require fingerprint\"."));

        col.addView(label("Lock again"));
        int relock = 1;
        for (int i = 0; i < Lock.RELOCK_SECONDS.length; i++) if (Lock.RELOCK_SECONDS[i] == Lock.relockSeconds(this)) relock = i;
        final RadioGroup again = radios(Lock.RELOCK_LABELS, relock);
        col.addView(again);
        col.addView(note("Counts from when you leave the app."));

        col.addView(label("Backup"));
        final CheckBox cred = new CheckBox(this);
        cred.setText("Allow PIN, pattern or password if my fingerprint doesn't work");
        cred.setTextSize(15);
        if (Lock.canChooseFingerprintOnly(this)) {
            cred.setChecked(Lock.allowCredential(this));
            col.addView(cred);
        } else {
            cred.setChecked(true);
            col.addView(note("Your phone's PIN, pattern or password always works as a backup on this phone."));
        }

        col.addView(label("Privacy"));
        final CheckBox hide = new CheckBox(this);
        hide.setText("Hide Pocket Script in recent apps");
        hide.setTextSize(15);
        hide.setChecked(Lock.hideInRecents(this));
        col.addView(hide);
        col.addView(note(Build.VERSION.SDK_INT >= 33
                ? "Blanks the preview in the app switcher. Screenshots still work."
                : "Blanks the preview in the app switcher. On this Android version it also blocks screenshots in the app."));

        ScrollView sv = new ScrollView(this);
        sv.addView(col);
        show(new AlertDialog.Builder(this)
                .setTitle("App lock")
                .setView(sv)
                .setPositiveButton("Save", new DialogInterface.OnClickListener() {
                    public void onClick(DialogInterface d, int w) {
                        int m = mode.getCheckedRadioButtonId() - 1000;
                        int r = Lock.RELOCK_SECONDS[Math.max(0, again.getCheckedRadioButtonId() - 1000)];
                        Lock.saveSettings(HomeActivity.this, Math.max(0, m), r, cred.isChecked(), hide.isChecked());
                        Lock.applyHide(HomeActivity.this);
                        boolean anyLocked = false;
                        for (Scripts.Entry e : Scripts.load(HomeActivity.this)) anyLocked |= e.lock;
                        String msg = m == Lock.APP ? "Pocket Script will ask for your fingerprint when it opens"
                                : m == Lock.SELECTED ? (anyLocked ? "Scripts marked with a lock will ask for your fingerprint"
                                        : "Now hold a script and pick \"Require fingerprint\"")
                                : "App lock is off";
                        Toast.makeText(HomeActivity.this, msg, Toast.LENGTH_LONG).show();
                        render();
                    }
                })
                .setNegativeButton("Cancel", null));
    }
}
