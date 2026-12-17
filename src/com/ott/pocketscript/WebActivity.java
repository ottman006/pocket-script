package com.ott.pocketscript;

import android.Manifest;
import android.app.Activity;
import android.app.AlertDialog;
import android.content.ActivityNotFoundException;
import android.content.ClipData;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.graphics.Color;
import android.graphics.Bitmap;
import android.graphics.drawable.GradientDrawable;
import android.net.ConnectivityManager;
import android.net.Network;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.provider.MediaStore;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.ViewConfiguration;
import android.view.View;
import android.webkit.CookieManager;
import android.window.OnBackInvokedCallback;
import android.window.OnBackInvokedDispatcher;
import android.webkit.DownloadListener;
import android.webkit.JavascriptInterface;
import android.webkit.PermissionRequest;
import android.webkit.ValueCallback;
import android.webkit.WebChromeClient;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.widget.Button;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.TextView;
import android.widget.Toast;

import org.json.JSONObject;

import java.io.File;
import java.util.HashSet;
import java.util.Set;

/** Opens one Apps Script web app full-screen. */
public class WebActivity extends Activity {

    private static final int REQ_FILE = 11;
    private static final int REQ_CAMERA = 12;
    private static final int REQ_CAPTURE = 13;
    private static final int REQ_CAPTURE_CAMERA = 14;
    private static final int REQ_PAGE_SCAN = 15;

    private FrameLayout root, shell;
    private String key;                 // the saved script's link (startUrl may add ?unit=... etc.)
    private Lock.Gate gate;
    private Snapshot.SnapView snap;     // the saved page shown while the live one loads
    private boolean loadFailed;
    private AlertDialog dialog;
    private final Handler handler = new Handler(Looper.getMainLooper());
    private Runnable hideSnapLater, retryLater;
    private ConnectivityManager.NetworkCallback netCallback;
    private static final Set<String> iconChecked = new HashSet<String>();
    /** The script on screen right now (for home screen shortcuts), or null. */
    static volatile String showing;
    private TextView pullPill;
    private boolean pullCandidate, pulling, pullArmed;
    private float pullStartY;
    private WebView web;
    private ProgressBar progress;
    private LinearLayout errorView;
    private String startUrl;
    private ValueCallback<Uri[]> fileCallback;
    private WebChromeClient.FileChooserParams pickerParams;
    private File captureFile;

    // Page scanner bridge state (touched from the JavaBridge thread and the UI thread).
    private final Object bridgeLock = new Object();
    private boolean scanBusy;
    private String scanResult = "";
    private volatile String topUrl;
    private String appVersion = "";
    private PermissionRequest pendingPermission;

    static Intent intentFor(Context c, Scripts.Entry e) {
        return intentFor(c, e, e.url);
    }

    /** Opens a saved script, loading {@code load} (its link, maybe with ?unit=... added). */
    static Intent intentFor(Context c, Scripts.Entry e, String load) {
        return new Intent(c, WebActivity.class).putExtra("name", e.name).putExtra("url", load).putExtra("key", e.url);
    }

    private int dp(float v) {
        return (int) TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, v, getResources().getDisplayMetrics());
    }

    @Override
    protected void onCreate(Bundle state) {
        super.onCreate(state);
        startUrl = getIntent().getStringExtra("url");
        key = getIntent().getStringExtra("key");
        if (key == null) key = startUrl;
        root = new FrameLayout(this);
        web = new WebView(this);
        root.addView(web, new FrameLayout.LayoutParams(-1, -1));

        // The page as you last saw it shows instantly while the live page loads.
        if (state == null && remembers() && Snapshot.has(this, key)) showSnap();

        progress = new ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal);
        progress.setMax(100);
        progress.setIndeterminate(false);
        root.addView(progress, new FrameLayout.LayoutParams(-1, dp(4), Gravity.TOP));

        errorView = buildErrorView();
        errorView.setVisibility(View.GONE);
        root.addView(errorView, new FrameLayout.LayoutParams(-1, -1));

        pullPill = new TextView(this);
        pullPill.setTextSize(15);
        pullPill.setTextColor(Color.WHITE);
        pullPill.setPadding(dp(18), dp(10), dp(18), dp(10));
        pullPill.setVisibility(View.GONE);
        pullPill.setElevation(dp(6));
        root.addView(pullPill, new FrameLayout.LayoutParams(-2, -2, Gravity.TOP | Gravity.CENTER_HORIZONTAL));

        shell = EdgeToEdge.wrap(this, root, HomeActivity.PRIMARY, Color.WHITE);
        setContentView(shell);
        gate = new Lock.Gate(this, shell, new Lock.Gate.Needs() {
            public boolean now() { return Lock.needed(WebActivity.this, Scripts.find(WebActivity.this, key)); }
        }, null);
        noteOpened();
        try { appVersion = getPackageManager().getPackageInfo(getPackageName(), 0).versionName; }
        catch (Exception ignored) { }
        setupWebView();
        web.addJavascriptInterface(new PageBridge(), "PocketScript");
        if (Build.VERSION.SDK_INT >= 33) {
            // Android 13+ back handling (required for Android 16's predictive back).
            getOnBackInvokedDispatcher().registerOnBackInvokedCallback(
                    OnBackInvokedDispatcher.PRIORITY_DEFAULT, new OnBackInvokedCallback() {
                        public void onBackInvoked() { goBackOrClose(); }
                    });
        }

        if (state != null && web.restoreState(state) != null) return;
        if (startUrl != null) web.loadUrl(startUrl);
    }

    private LinearLayout buildErrorView() {
        LinearLayout v = new LinearLayout(this);
        v.setOrientation(LinearLayout.VERTICAL);
        v.setGravity(Gravity.CENTER);
        v.setBackgroundColor(0xFFF5F7FA);
        v.setPadding(dp(32), dp(32), dp(32), dp(32));
        TextView t = new TextView(this);
        t.setText("Can't reach the script");
        t.setTextSize(22);
        t.setTextColor(HomeActivity.PRIMARY);
        t.setGravity(Gravity.CENTER);
        TextView s = new TextView(this);
        s.setText("Check your Wi-Fi or data connection and try again.");
        s.setTextSize(16);
        s.setTextColor(0xFF4A5568);
        s.setGravity(Gravity.CENTER);
        s.setPadding(0, dp(8), 0, dp(24));
        Button retry = new Button(this);
        retry.setText("Try again");
        retry.setAllCaps(false);
        retry.setTextColor(Color.BLACK);
        retry.setBackgroundColor(HomeActivity.ACCENT);
        retry.setPadding(dp(32), dp(12), dp(32), dp(12));
        retry.setOnClickListener(new View.OnClickListener() {
            public void onClick(View x) { reload(); }
        });
        v.addView(t);
        v.addView(s);
        v.addView(retry);
        return v;
    }

    private static boolean isScriptHost(Uri u) {
        String host = u.getHost();
        if (host == null) return false;
        host = host.toLowerCase();
        return host.equals("script.google.com")
                || host.endsWith(".googleusercontent.com")
                || host.equals("accounts.google.com");
    }

    private static boolean isScriptPage(String url) {
        if (url == null) return false;
        Uri u = Uri.parse(url);
        return "https".equalsIgnoreCase(u.getScheme()) && isScriptHost(u);
    }

    private void openExternally(Uri u) {
        try {
            startActivity(new Intent(Intent.ACTION_VIEW, u));
        } catch (ActivityNotFoundException e) {
            Toast.makeText(this, "No app can open that link", Toast.LENGTH_SHORT).show();
        }
    }

    private void setupWebView() {
        WebSettings s = web.getSettings();
        s.setJavaScriptEnabled(true);
        s.setDomStorageEnabled(true);
        s.setDatabaseEnabled(true);
        s.setSupportMultipleWindows(false);
        s.setJavaScriptCanOpenWindowsAutomatically(false);
        s.setAllowFileAccess(false);
        s.setAllowContentAccess(false);
        s.setMixedContentMode(WebSettings.MIXED_CONTENT_NEVER_ALLOW);

        CookieManager cm = CookieManager.getInstance();
        cm.setAcceptCookie(true);
        cm.setAcceptThirdPartyCookies(web, true);

        web.setWebViewClient(new WebViewClient() {
            @Override
            public boolean shouldOverrideUrlLoading(WebView view, String url) {
                Uri u = Uri.parse(url);
                String scheme = u.getScheme() == null ? "" : u.getScheme().toLowerCase();
                if ((scheme.equals("https") || scheme.equals("http")) && isScriptHost(u)) return false;
                openExternally(u); // other websites, mailto:, tel:, maps, etc.
                return true;
            }

            @Override
            public void onPageStarted(WebView view, String url, android.graphics.Bitmap favicon) {
                topUrl = url;
                loadFailed = false;
            }

            @Override
            public void doUpdateVisitedHistory(WebView view, String url, boolean isReload) {
                topUrl = url;
            }

            @Override
            public void onPageFinished(WebView view, String url) {
                progress.setVisibility(View.GONE);
                if (!loadFailed && snap != null && !snap.isOffline()) {
                    // Scripts that call PocketScript.ready() say when they're drawn; give them time.
                    hideSnapAfter(Snapshot.usesReady(WebActivity.this, key) ? 12000 : 3000);
                }
            }

            @SuppressWarnings("deprecation")
            @Override
            public void onReceivedError(WebView view, int code, String desc, String failingUrl) {
                loadFailed = true;
                cancelHideSnap();
                if (snap != null || (remembers() && Snapshot.has(WebActivity.this, key))) {
                    // No signal: the saved page, look only, instead of an error screen.
                    errorView.setVisibility(View.GONE);
                    if (snap == null) showSnap();
                    snap.setOffline();
                } else {
                    errorView.setVisibility(View.VISIBLE);
                }
                watchForSignal();
            }
        });

        web.setWebChromeClient(new WebChromeClient() {
            // Scripts saved without a name take the page's title the first time they open.
            @Override
            public void onReceivedTitle(WebView view, String title) {
                Scripts.Entry e = Scripts.find(WebActivity.this, key);
                if (e == null || !e.autoName) return;
                String t = Meta.cleanTitle(title);
                if (t == null) return;
                e.name = t;
                e.autoName = false;
                Scripts.update(WebActivity.this, e);
                Shortcuts.refreshInBackground(WebActivity.this);
            }

            @Override
            public void onProgressChanged(WebView view, int p) {
                progress.setVisibility(p < 100 ? View.VISIBLE : View.GONE);
                progress.setProgress(p);
            }

            @Override
            public boolean onShowFileChooser(WebView view, ValueCallback<Uri[]> cb, FileChooserParams params) {
                if (fileCallback != null) fileCallback.onReceiveValue(null);
                fileCallback = cb;
                pickerParams = params;
                if (params.isCaptureEnabled() && acceptsImages(params.getAcceptTypes())) {
                    // <input type="file" accept="image/*" capture>: open the camera directly.
                    if (!getPackageManager().hasSystemFeature(PackageManager.FEATURE_CAMERA_ANY)) {
                        finishFileChooser(null);
                    } else if (checkSelfPermission(Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED) {
                        launchCapture();
                    } else {
                        requestPermissions(new String[]{Manifest.permission.CAMERA}, REQ_CAPTURE_CAMERA);
                    }
                } else {
                    launchPicker();
                }
                return true;
            }

            // Lets your script's page use the camera (getUserMedia), if Apps Script allows it.
            @Override
            public void onPermissionRequest(final PermissionRequest req) {
                boolean wantsCamera = false;
                for (String r : req.getResources())
                    if (PermissionRequest.RESOURCE_VIDEO_CAPTURE.equals(r)) wantsCamera = true;
                if (!wantsCamera || !isScriptHost(req.getOrigin())) { req.deny(); return; }
                if (checkSelfPermission(Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED) {
                    req.grant(new String[]{PermissionRequest.RESOURCE_VIDEO_CAPTURE});
                } else {
                    pendingPermission = req;
                    requestPermissions(new String[]{Manifest.permission.CAMERA}, REQ_CAMERA);
                }
            }
        });

        web.setDownloadListener(new DownloadListener() {
            public void onDownloadStart(String url, String ua, String cd, String mime, long len) {
                openExternally(Uri.parse(url));
            }
        });
    }

    // ---------- window.PocketScript: the bridge for script pages ----------
    // The page runs inside Apps Script's nested sandboxed iframes, where evaluateJavascript can't
    // reach, so results are polled by the page instead of pushed into it.
    // Only the methods below exist; nothing else (files, network, settings) is exposed.

    public final class PageBridge {
        @JavascriptInterface
        public String version() { return appVersion; }

        /** Opens the scan screen. False if a scan is already running, the mode is unknown,
         *  or the app is not showing an Apps Script page. */
        @JavascriptInterface
        public boolean scan(String mode) {
            if (!ScanActivity.MODE_QR.equals(mode) && !ScanActivity.MODE_TAG.equals(mode)) return false;
            if (!isScriptPage(topUrl)) return false;
            synchronized (bridgeLock) {
                if (scanBusy) return false;
                scanBusy = true;
                scanResult = "";
            }
            final String m = mode;
            runOnUiThread(new Runnable() {
                public void run() {
                    try {
                        startActivityForResult(new Intent(WebActivity.this, ScanActivity.class)
                                .putExtra(ScanActivity.EXTRA_MODE, m), REQ_PAGE_SCAN);
                    } catch (Exception e) {
                        finishPageScan("{\"cancel\":true}");
                    }
                }
            });
            return true;
        }

        /** "" while nothing is ready, otherwise a small JSON string. Reading it clears it. */
        @JavascriptInterface
        public String poll() {
            synchronized (bridgeLock) {
                String r = scanResult;
                scanResult = "";
                return r;
            }
        }

        /** Deletes this script's saved page (e.g. when someone signs out of the script). */
        @JavascriptInterface
        public void clearOffline() {
            if (!isScriptPage(topUrl) || key == null) return;
            Snapshot.delete(WebActivity.this, key);
        }

        /** The page has drawn its live data: take the saved page down now. */
        @JavascriptInterface
        public void ready() {
            if (!isScriptPage(topUrl) || key == null) return;
            Snapshot.markUsesReady(WebActivity.this, key);
            runOnUiThread(new Runnable() { public void run() { hideSnap(); } });
        }

        // Kept from 1.1.0 test builds so pages that call them don't break. They do nothing now.
        @JavascriptInterface
        public boolean saveOffline(String json) { return false; }

        @JavascriptInterface
        public String handoff() { return ""; }
    }

    // ---------- Remember last screen ----------

    private boolean remembers() {
        if (key == null) return false;
        Scripts.Entry e = Scripts.find(this, key);
        return e != null && !e.noSnapshot;
    }

    private void showSnap() {
        snap = new Snapshot.SnapView(this, Snapshot.file(this, key), new Runnable() {
            public void run() { reload(); }
        });
        int at = Math.min(1, root.getChildCount());
        root.addView(snap, at, new FrameLayout.LayoutParams(-1, -1));   // above the page, below the progress bar
    }

    private void hideSnapAfter(long ms) {
        cancelHideSnap();
        hideSnapLater = new Runnable() { public void run() { hideSnap(); } };
        handler.postDelayed(hideSnapLater, ms);
    }

    private void cancelHideSnap() {
        if (hideSnapLater != null) handler.removeCallbacks(hideSnapLater);
        hideSnapLater = null;
    }

    private void hideSnap() {
        cancelHideSnap();
        if (snap == null || loadFailed) return;
        final Snapshot.SnapView v = snap;
        snap = null;
        v.animate().alpha(0f).setDuration(200).withEndAction(new Runnable() {
            public void run() { root.removeView(v); v.destroy(); }
        }).start();
    }

    /** Saves the page as it looks right now, if it's the live page and it loaded fine. */
    private void saveSnap() {
        if (!remembers() || snap != null || loadFailed || errorView.getVisibility() == View.VISIBLE) return;
        if (web.getProgress() < 100 || !isScriptPage(web.getUrl())) return;
        final File tmp = Snapshot.tempFile(this, key);
        final File dest = Snapshot.file(this, key);
        try {
            web.saveWebArchive(tmp.getPath(), false, new ValueCallback<String>() {
                public void onReceiveValue(String path) {
                    if (path == null || !tmp.exists() || tmp.length() == 0 || tmp.length() > Snapshot.MAX_BYTES) {
                        tmp.delete();
                        return;
                    }
                    if (!tmp.renameTo(dest)) { dest.delete(); tmp.renameTo(dest); }
                }
            });
        } catch (Exception ignored) { }
    }

    // ---------- Coming back online ----------

    private void watchForSignal() {
        if (Build.VERSION.SDK_INT >= 24) {
            if (netCallback != null) return;
            ConnectivityManager cm = (ConnectivityManager) getSystemService(CONNECTIVITY_SERVICE);
            if (cm == null) return;
            netCallback = new ConnectivityManager.NetworkCallback() {
                @Override
                public void onAvailable(Network n) {
                    handler.postDelayed(new Runnable() {
                        public void run() { if (loadFailed && !isFinishing()) reload(); }
                    }, 1200);
                }
            };
            try { cm.registerDefaultNetworkCallback(netCallback); } catch (Exception e) { netCallback = null; }
        } else {
            if (retryLater != null) return;
            retryLater = new Runnable() {
                public void run() {
                    if (isFinishing() || !loadFailed) { retryLater = null; return; }
                    reload();
                    handler.postDelayed(this, 15000);
                }
            };
            handler.postDelayed(retryLater, 15000);
        }
    }

    private void stopWatching() {
        if (netCallback != null) {
            try { ((ConnectivityManager) getSystemService(CONNECTIVITY_SERVICE)).unregisterNetworkCallback(netCallback); }
            catch (Exception ignored) { }
            netCallback = null;
        }
        if (retryLater != null) { handler.removeCallbacks(retryLater); retryLater = null; }
    }

    // ---------- Opened: remember it (shortcuts), fetch its icon once a week if it has none ----------

    private void noteOpened() {
        final Scripts.Entry e = Scripts.find(this, key);
        if (e == null) return;
        e.used = System.currentTimeMillis();
        Scripts.update(this, e);
        Shortcuts.refreshInBackground(this);
        if (Scripts.iconFile(this, e.url).exists() || iconChecked.contains(e.url)) return;
        iconChecked.add(e.url);
        final android.content.SharedPreferences meta = getSharedPreferences("meta", MODE_PRIVATE);
        final String k = Scripts.key(e.url) + ".iconCheck";
        if (System.currentTimeMillis() - meta.getLong(k, 0) < 7L * 24 * 3600 * 1000) return;
        meta.edit().putLong(k, System.currentTimeMillis()).apply();
        final Context app = getApplicationContext();
        Meta.lookup(this, e.url, new Meta.Callback() {
            public void done(String title, Bitmap icon) {
                if (icon == null || Scripts.find(app, e.url) == null) return;
                Meta.saveIcon(app, e.url, icon);
                Shortcuts.refreshInBackground(app);
            }
        });
    }

    private void finishPageScan(String json) {
        synchronized (bridgeLock) {
            scanResult = json;
            scanBusy = false;
        }
    }

    private static String scanJson(int res, Intent data) {
        try {
            JSONObject o = new JSONObject();
            if (res == RESULT_OK && data != null && data.getStringExtra(ScanActivity.EXTRA_TEXT) != null) {
                o.put("kind", data.getStringExtra(ScanActivity.EXTRA_KIND));
                o.put("text", data.getStringExtra(ScanActivity.EXTRA_TEXT));
            } else {
                o.put("cancel", true);
                if (res == ScanActivity.RESULT_TYPE) o.put("manual", true);
            }
            return o.toString();
        } catch (Exception e) {
            return "{\"cancel\":true}";
        }
    }

    // ---------- File inputs: picker, or the camera when the page asks for capture ----------

    private static boolean acceptsImages(String[] types) {
        if (types == null || types.length == 0) return true;
        boolean any = false;
        for (String t : types) {
            if (t == null) continue;
            String x = t.trim().toLowerCase();
            if (x.isEmpty()) continue;
            any = true;
            if (x.startsWith("image/") || x.equals("*/*") || x.matches("\\.(jpe?g|png|webp|heic|heif|gif|bmp)")) return true;
        }
        return !any;
    }

    /** Always answers the page exactly once, so its file input never hangs. */
    private void finishFileChooser(Uri[] result) {
        if (fileCallback != null) fileCallback.onReceiveValue(result);
        fileCallback = null;
        pickerParams = null;
        captureFile = null;
    }

    private void launchPicker() {
        try {
            Lock.skipNextRelock();
            startActivityForResult(pickerParams.createIntent(), REQ_FILE);
        } catch (Exception e) {
            finishFileChooser(null);
        }
    }

    private void launchCapture() {
        try {
            captureFile = CaptureProvider.newPhotoFile(this);
            Uri out = CaptureProvider.uriFor(captureFile);
            Intent i = new Intent(MediaStore.ACTION_IMAGE_CAPTURE);
            i.putExtra(MediaStore.EXTRA_OUTPUT, out);
            i.setClipData(ClipData.newRawUri("photo", out));
            i.addFlags(Intent.FLAG_GRANT_WRITE_URI_PERMISSION | Intent.FLAG_GRANT_READ_URI_PERMISSION);
            Lock.skipNextRelock();
            startActivityForResult(i, REQ_CAPTURE);
        } catch (Exception e) {
            finishFileChooser(null); // no camera app, or it refused
        }
    }

    @Override
    public void onRequestPermissionsResult(int req, String[] perms, int[] results) {
        boolean granted = results.length > 0 && results[0] == PackageManager.PERMISSION_GRANTED;
        if (req == REQ_CAPTURE_CAMERA) {
            if (fileCallback == null) return;
            if (granted) launchCapture();
            else if (pickerParams != null) launchPicker(); // no camera permission: normal file picker
            else finishFileChooser(null);
            return;
        }
        if (req != REQ_CAMERA || pendingPermission == null) return;
        if (granted)
            pendingPermission.grant(new String[]{PermissionRequest.RESOURCE_VIDEO_CAPTURE});
        else pendingPermission.deny();
        pendingPermission = null;
    }

    @Override
    protected void onActivityResult(int req, int res, Intent data) {
        super.onActivityResult(req, res, data);
        if (Lock.onActivityResult(req, res)) return;
        if (req == REQ_PAGE_SCAN) {
            finishPageScan(scanJson(res, data));
        } else if (req == REQ_FILE) {
            finishFileChooser(WebChromeClient.FileChooserParams.parseResult(res, data));
        } else if (req == REQ_CAPTURE) {
            File f = captureFile;
            if (res == RESULT_OK && f != null && f.length() > 0)
                finishFileChooser(new Uri[]{CaptureProvider.uriFor(f)});
            else
                finishFileChooser(null); // cancelled or nothing saved
        }
    }

    // ---------- Deliberate pull-to-reload ----------
    // Only counts when the finger starts in a band roughly 1/4 to 3/4 inch below the status bar
    // (clear of the notification shade) and drags down more than half the screen.

    private void reload() {
        errorView.setVisibility(View.GONE);
        if (snap != null) snap.setUpdating();
        loadFailed = false;
        web.reload();
    }

    private void showPill(float dy, int threshold) {
        boolean armed = dy >= threshold;
        if (armed != pullArmed || pullPill.getVisibility() != View.VISIBLE) {
            pullArmed = armed;
            pullPill.setText(armed ? "Release to reload" : "\u2193  Pull to reload");
            GradientDrawable bg = new GradientDrawable();
            bg.setCornerRadius(dp(24));
            bg.setColor(armed ? HomeActivity.ACCENT : 0xE61E3A5F);
            pullPill.setBackground(bg);
            pullPill.setTextColor(armed ? Color.BLACK : Color.WHITE);
            pullPill.setVisibility(View.VISIBLE);
        }
        float progress = Math.min(1f, dy / threshold);
        pullPill.setTranslationY(dp(8) + progress * dp(56));
        pullPill.setAlpha(0.4f + 0.6f * progress);
    }

    private void hidePill() {
        pullPill.animate().alpha(0f).translationY(0f).setDuration(150).withEndAction(new Runnable() {
            public void run() { pullPill.setVisibility(View.GONE); }
        }).start();
    }

    @Override
    public boolean dispatchTouchEvent(MotionEvent ev) {
        int[] loc = new int[2];
        root.getLocationInWindow(loc);
        float y = ev.getY() - loc[1];
        int threshold = Math.max(dp(220), root.getHeight() / 2);
        int slop = ViewConfiguration.get(this).getScaledTouchSlop();

        switch (ev.getActionMasked()) {
            case MotionEvent.ACTION_DOWN:
                pulling = false;
                pullArmed = false;
                pullCandidate = y >= dp(40) && y <= dp(120);
                pullStartY = y;
                break;
            case MotionEvent.ACTION_POINTER_DOWN:
                if (pulling) { pulling = false; hidePill(); }
                pullCandidate = false;
                break;
            case MotionEvent.ACTION_MOVE:
                if (!pullCandidate) break;
                float dy = y - pullStartY;
                if (!pulling) {
                    if (dy > slop) {
                        // Take over the gesture: tell the page its touch was cancelled.
                        pulling = true;
                        MotionEvent cancel = MotionEvent.obtain(ev);
                        cancel.setAction(MotionEvent.ACTION_CANCEL);
                        super.dispatchTouchEvent(cancel);
                        cancel.recycle();
                    } else if (dy < -slop) {
                        pullCandidate = false;
                    }
                }
                if (pulling) {
                    showPill(Math.max(0f, dy), threshold);
                    return true;
                }
                break;
            case MotionEvent.ACTION_UP:
            case MotionEvent.ACTION_CANCEL:
                if (pulling) {
                    boolean go = ev.getActionMasked() == MotionEvent.ACTION_UP && (y - pullStartY) >= threshold;
                    pulling = false;
                    pullCandidate = false;
                    hidePill();
                    if (go) reload();
                    return true;
                }
                pullCandidate = false;
                break;
        }
        return super.dispatchTouchEvent(ev);
    }

    private void goBackOrClose() {
        if (gate.showing() || snap != null) { finish(); return; }
        if (errorView.getVisibility() != View.VISIBLE && web.canGoBack()) web.goBack();
        else finish();
    }

    @SuppressWarnings("deprecation")
    @Override
    public void onBackPressed() {
        goBackOrClose();
    }

    @Override
    protected void onSaveInstanceState(Bundle out) {
        super.onSaveInstanceState(out);
        web.saveState(out);
    }

    @Override
    protected void onPause() {
        super.onPause();
        saveSnap();
        web.onPause();
        CookieManager.getInstance().flush();
    }

    @Override
    protected void onResume() {
        super.onResume();
        web.onResume();
        showing = key;
        if (gate.isLockingNow() && dialog != null) dialog.dismiss();
        gate.check();
    }

    @Override
    protected void onStop() {
        super.onStop();
        gate.coverIfImmediate();
    }

    @Override
    protected void onDestroy() {
        if (key != null && key.equals(showing)) showing = null;
        finishFileChooser(null);
        cancelHideSnap();
        stopWatching();
        if (snap != null) snap.destroy();
        if (dialog != null) dialog.dismiss();
        web.destroy();
        super.onDestroy();
    }
}
