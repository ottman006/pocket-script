package com.ott.pocketscript;

import android.Manifest;
import android.app.Activity;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.hardware.Camera;
import android.os.Bundle;
import android.os.Handler;
import android.os.HandlerThread;
import android.os.Looper;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.Surface;
import android.view.SurfaceHolder;
import android.view.SurfaceView;
import android.view.View;
import android.widget.Button;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.TextView;

import com.google.zxing.BarcodeFormat;
import com.google.zxing.BinaryBitmap;
import com.google.zxing.DecodeHintType;
import com.google.zxing.PlanarYUVLuminanceSource;
import com.google.zxing.Result;
import com.google.zxing.common.GlobalHistogramBinarizer;
import com.google.zxing.common.HybridBinarizer;
import com.google.zxing.qrcode.QRCodeReader;

import java.util.Collections;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;

/**
 * QR scanner built on the plain Android camera API and open-source ZXing.
 * No Google Play Services, so it works on GrapheneOS and de-Googled phones.
 */
@SuppressWarnings("deprecation")
public class ScanActivity extends Activity implements SurfaceHolder.Callback, Camera.PreviewCallback {

    static final int RESULT_PASTE = RESULT_FIRST_USER + 1;
    static final int RESULT_TYPE = RESULT_FIRST_USER + 2;

    // Page scan mode (started by window.PocketScript.scan). Without a mode it is the
    // "add a script" scanner, which only accepts Apps Script links.
    static final String EXTRA_MODE = "mode", EXTRA_KIND = "kind", EXTRA_TEXT = "text";
    static final String MODE_QR = "qr", MODE_TAG = "tag";
    private String pageMode;

    // Tag mode: digits read live; accepted after the same confident text 3 frames in a row.
    private TagReader tagReader;
    private int displayRot;
    private String lastTag;
    private int tagStreak;
    private TextView liveTag;
    private static final int REQ_CAMERA = 7;

    private Camera camera;
    private SurfaceView surface;
    private CoverLayout cover;
    private boolean surfaceReady;
    private boolean decoding;
    private boolean done;
    private boolean continuousFocus;
    private int previewW, previewH;
    private long lastWrongToast;
    private int frameCount;
    private boolean askedPermission;

    private HandlerThread worker;
    private Handler workHandler;
    private final Handler ui = new Handler(Looper.getMainLooper());
    private final QRCodeReader reader = new QRCodeReader();
    private final Map<DecodeHintType, Object> hints = new EnumMap<DecodeHintType, Object>(DecodeHintType.class);

    private TextView status;

    private int dp(float v) {
        return (int) TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, v, getResources().getDisplayMetrics());
    }

    @Override
    protected void onCreate(Bundle state) {
        super.onCreate(state);
        pageMode = getIntent().getStringExtra(EXTRA_MODE);
        if (MODE_TAG.equals(pageMode)) {
            try {
                tagReader = new TagReader(TagReader.Net.load(
                        new java.io.BufferedInputStream(getResources().openRawResource(R.raw.tagnet))));
            } catch (Exception e) {
                tagReader = null; // still scans QR codes; the page can type the number
            }
        }
        hints.put(DecodeHintType.TRY_HARDER, Boolean.TRUE);
        hints.put(DecodeHintType.POSSIBLE_FORMATS, Collections.singletonList(BarcodeFormat.QR_CODE));

        FrameLayout root = new FrameLayout(this);
        root.setBackgroundColor(Color.BLACK);

        cover = new CoverLayout(this);
        surface = new SurfaceView(this);
        cover.addView(surface);
        root.addView(cover, new FrameLayout.LayoutParams(-1, -1));

        // Square target frame in the middle.
        View frame = new View(this);
        GradientDrawable g = new GradientDrawable();
        g.setStroke(dp(3), HomeActivity.ACCENT);
        g.setCornerRadius(dp(16));
        frame.setBackground(g);
        boolean tagMode = MODE_TAG.equals(pageMode);
        FrameLayout.LayoutParams flp = tagMode
                ? new FrameLayout.LayoutParams(dp(300), dp(150), Gravity.CENTER)
                : new FrameLayout.LayoutParams(dp(250), dp(250), Gravity.CENTER);
        root.addView(frame, flp);

        status = new TextView(this);
        status.setText(tagMode ? "Point your camera at the tag number" : "Point your camera at the QR code");
        status.setTextColor(Color.WHITE);
        status.setTextSize(18);
        status.setTypeface(Typeface.DEFAULT_BOLD);
        status.setGravity(Gravity.CENTER);
        status.setShadowLayer(6, 0, 0, Color.BLACK);
        FrameLayout.LayoutParams tlp = new FrameLayout.LayoutParams(-1, -2, Gravity.TOP);
        tlp.topMargin = dp(64);
        root.addView(status, tlp);

        if (tagMode) {
            liveTag = new TextView(this);
            liveTag.setTextSize(40);
            liveTag.setTypeface(Typeface.DEFAULT_BOLD);
            liveTag.setTextColor(Color.WHITE);
            liveTag.setGravity(Gravity.CENTER);
            liveTag.setPadding(dp(20), dp(6), dp(20), dp(6));
            GradientDrawable pill = new GradientDrawable();
            pill.setCornerRadius(dp(16));
            pill.setColor(0xB3000000);
            liveTag.setBackground(pill);
            liveTag.setVisibility(View.INVISIBLE);
            FrameLayout.LayoutParams llp = new FrameLayout.LayoutParams(-2, -2, Gravity.CENTER_HORIZONTAL | Gravity.CENTER_VERTICAL);
            llp.topMargin = dp(130);
            root.addView(liveTag, llp);
        }

        LinearLayout buttons = new LinearLayout(this);
        buttons.setOrientation(LinearLayout.VERTICAL);
        buttons.setPadding(dp(24), 0, dp(24), dp(40));
        Button paste = new Button(this);
        paste.setText(pageMode != null ? "Type it instead" : "Paste a link instead");
        paste.setAllCaps(false);
        paste.setTextSize(16);
        paste.setTextColor(Color.BLACK);
        paste.setBackgroundColor(HomeActivity.ACCENT);
        paste.setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) { setResult(pageMode != null ? RESULT_TYPE : RESULT_PASTE); finish(); }
        });
        Button cancel = new Button(this);
        cancel.setText("Cancel");
        cancel.setAllCaps(false);
        cancel.setTextSize(16);
        cancel.setTextColor(Color.WHITE);
        cancel.setBackgroundColor(Color.TRANSPARENT);
        cancel.setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) { setResult(RESULT_CANCELED); finish(); }
        });
        buttons.addView(paste, new LinearLayout.LayoutParams(-1, -2));
        buttons.addView(cancel, new LinearLayout.LayoutParams(-1, -2));
        root.addView(buttons, new FrameLayout.LayoutParams(-1, -2, Gravity.BOTTOM));

        setContentView(EdgeToEdge.wrap(this, root, Color.BLACK, Color.BLACK));
        surface.getHolder().addCallback(this);
    }

    @Override
    protected void onResume() {
        super.onResume();
        worker = new HandlerThread("qr-decode");
        worker.start();
        workHandler = new Handler(worker.getLooper());
        if (checkSelfPermission(Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED) {
            openCamera();
        } else if (!askedPermission) {
            askedPermission = true;
            requestPermissions(new String[]{Manifest.permission.CAMERA}, REQ_CAMERA);
        }
    }

    @Override
    protected void onPause() {
        super.onPause();
        releaseCamera();
        if (worker != null) { worker.quitSafely(); worker = null; workHandler = null; }
        ui.removeCallbacksAndMessages(null);
    }

    @Override
    public void onRequestPermissionsResult(int req, String[] perms, int[] results) {
        if (req != REQ_CAMERA) return;
        if (results.length > 0 && results[0] == PackageManager.PERMISSION_GRANTED) {
            openCamera();
        } else {
            status.setText(pageMode != null ? "Camera permission is off.\nYou can type it instead."
                    : "Camera permission is off.\nYou can paste the link instead.");
        }
    }

    private void openCamera() {
        if (camera != null) return;
        try {
            int id = -1;
            Camera.CameraInfo info = new Camera.CameraInfo();
            for (int i = 0; i < Camera.getNumberOfCameras(); i++) {
                Camera.getCameraInfo(i, info);
                if (info.facing == Camera.CameraInfo.CAMERA_FACING_BACK) { id = i; break; }
            }
            if (id < 0 && Camera.getNumberOfCameras() > 0) { id = 0; Camera.getCameraInfo(0, info); }
            if (id < 0) { status.setText("No camera found.\n" + fallbackHint()); return; }

            camera = Camera.open(id);
            Camera.Parameters p = camera.getParameters();

            Camera.Size best = null;
            for (Camera.Size s : p.getSupportedPreviewSizes()) {
                long px = (long) s.width * s.height;
                if (px > 1920L * 1080L) continue;
                if (best == null || px > (long) best.width * best.height) best = s;
            }
            if (best != null) p.setPreviewSize(best.width, best.height);

            List<String> modes = p.getSupportedFocusModes();
            continuousFocus = modes != null && modes.contains(Camera.Parameters.FOCUS_MODE_CONTINUOUS_PICTURE);
            if (continuousFocus) p.setFocusMode(Camera.Parameters.FOCUS_MODE_CONTINUOUS_PICTURE);
            else if (modes != null && modes.contains(Camera.Parameters.FOCUS_MODE_AUTO)) p.setFocusMode(Camera.Parameters.FOCUS_MODE_AUTO);
            camera.setParameters(p);

            Camera.Size actual = camera.getParameters().getPreviewSize();
            previewW = actual.width;
            previewH = actual.height;

            int rotation = getWindowManager().getDefaultDisplay().getRotation();
            int degrees = rotation == Surface.ROTATION_90 ? 90 : rotation == Surface.ROTATION_180 ? 180
                    : rotation == Surface.ROTATION_270 ? 270 : 0;
            int display = info.facing == Camera.CameraInfo.CAMERA_FACING_FRONT
                    ? (360 - (info.orientation + degrees) % 360) % 360
                    : (info.orientation - degrees + 360) % 360;
            camera.setDisplayOrientation(display);
            displayRot = display;

            boolean sideways = display % 180 != 0;
            cover.setAspect(sideways ? previewH : previewW, sideways ? previewW : previewH);

            if (surfaceReady) startPreview();
        } catch (Exception e) {
            releaseCamera();
            status.setText("Couldn't open the camera.\n" + fallbackHint());
        }
    }

    private void startPreview() {
        if (camera == null) return;
        try {
            camera.setPreviewDisplay(surface.getHolder());
            camera.startPreview();
            requestFrame();
            if (!continuousFocus) scheduleAutoFocus();
        } catch (Exception e) {
            status.setText("Couldn't start the camera.\n" + fallbackHint());
        }
    }

    private void scheduleAutoFocus() {
        ui.postDelayed(new Runnable() {
            public void run() {
                if (camera == null || done) return;
                try {
                    camera.autoFocus(new Camera.AutoFocusCallback() {
                        public void onAutoFocus(boolean ok, Camera c) { scheduleAutoFocus(); }
                    });
                } catch (Exception e) { scheduleAutoFocus(); }
            }
        }, 1500);
    }

    private void requestFrame() {
        if (camera != null && !done) {
            try { camera.setOneShotPreviewCallback(this); } catch (Exception ignored) { }
        }
    }

    private void releaseCamera() {
        if (camera != null) {
            try { camera.setPreviewCallback(null); camera.stopPreview(); } catch (Exception ignored) { }
            camera.release();
            camera = null;
        }
    }

    @Override
    public void onPreviewFrame(final byte[] data, Camera c) {
        if (done || decoding || workHandler == null) { requestFrame(); return; }
        decoding = true;
        final int w = previewW, h = previewH, rot = displayRot;
        final boolean global = (frameCount++ % 2) == 1;
        final TagReader tags = tagReader;
        workHandler.post(new Runnable() {
            public void run() {
                String text = null;
                try {
                    PlanarYUVLuminanceSource src = new PlanarYUVLuminanceSource(data, w, h, 0, 0, w, h, false);
                    Result r = reader.decode(new BinaryBitmap(global
                            ? new GlobalHistogramBinarizer(src) : new HybridBinarizer(src)), hints);
                    text = r.getText();
                } catch (Exception ignored) {
                } finally {
                    reader.reset();
                }
                // Tag mode: read the digits in the same frame (unless a QR code was already found).
                TagReader.Read tag = null;
                boolean tagTried = false;
                if (text == null && tags != null) {
                    tagTried = true;
                    try {
                        int[] dim = new int[2];
                        int[] rgb = TagReader.uprightRgb(data, w, h, rot, 640, dim);
                        tag = tags.read(rgb, dim[0], dim[1]);
                    } catch (Exception ignored) { }
                }
                final String found = text;
                final TagReader.Read foundTag = tag;
                final boolean tried = tagTried;
                ui.post(new Runnable() {
                    public void run() {
                        decoding = false;
                        if (found != null) onFound(found);
                        else if (tried) onTag(foundTag);
                        requestFrame();
                    }
                });
            }
        });
    }

    /** Live tag reading: show what is read; accept only after 3 confident identical reads in a row. */
    private void onTag(TagReader.Read r) {
        if (done || liveTag == null) return;
        if (r == null || r.text.isEmpty()) {
            lastTag = null;
            tagStreak = 0;
            liveTag.setVisibility(View.INVISIBLE);
            return;
        }
        liveTag.setVisibility(View.VISIBLE);
        liveTag.setText(r.text);
        liveTag.setTextColor(r.sure ? Color.WHITE : 0xFFB0B0B0);
        if (r.sure && r.text.equals(lastTag)) {
            tagStreak++;
        } else {
            lastTag = r.sure ? r.text : null;
            tagStreak = r.sure ? 1 : 0;
        }
        if (tagStreak >= 3) {
            done = true;
            liveTag.setTextColor(HomeActivity.ACCENT);
            status.setText("Got it!");
            setResult(RESULT_OK, new Intent().putExtra(EXTRA_KIND, MODE_TAG).putExtra(EXTRA_TEXT, r.text));
            finish();
        }
    }

    private String fallbackHint() {
        return pageMode != null ? "You can type it instead." : "You can paste the link instead.";
    }

    private void onFound(String text) {
        if (done) return;
        if (pageMode != null) {
            // QR codes carry their own checksum, so one good read is enough.
            if (text == null || text.isEmpty()) return;
            done = true;
            status.setText("Got it!");
            setResult(RESULT_OK, new Intent().putExtra(EXTRA_KIND, MODE_QR).putExtra(EXTRA_TEXT, text));
            finish();
            return;
        }
        String url = Scripts.extract(text);
        if (url == null) {
            long now = System.currentTimeMillis();
            if (now - lastWrongToast > 2500) {
                lastWrongToast = now;
                status.setText(Scripts.check(text) == Scripts.DEV_LINK
                        ? "That's a /dev test link.\nUse the deployed /exec link."
                        : "That QR code isn't an Apps Script link.\nTry another one.");
            }
            return;
        }
        done = true;
        status.setText("Got it!");
        setResult(RESULT_OK, new Intent().putExtra("url", url));
        finish();
    }

    // SurfaceHolder.Callback
    public void surfaceCreated(SurfaceHolder holder) {
        surfaceReady = true;
        if (camera != null) startPreview();
    }

    public void surfaceChanged(SurfaceHolder holder, int format, int w, int h) { }

    public void surfaceDestroyed(SurfaceHolder holder) {
        surfaceReady = false;
    }

    /** Sizes its child to fill the screen at the camera's aspect ratio (center-crop, no stretching). */
    static final class CoverLayout extends FrameLayout {
        private int aw = 3, ah = 4;

        CoverLayout(android.content.Context c) { super(c); }

        void setAspect(int w, int h) {
            if (w > 0 && h > 0) { aw = w; ah = h; requestLayout(); }
        }

        @Override
        protected void onMeasure(int wSpec, int hSpec) {
            int W = MeasureSpec.getSize(wSpec), H = MeasureSpec.getSize(hSpec);
            setMeasuredDimension(W, H);
            int[] c = childSize(W, H);
            for (int i = 0; i < getChildCount(); i++)
                getChildAt(i).measure(MeasureSpec.makeMeasureSpec(c[0], MeasureSpec.EXACTLY),
                        MeasureSpec.makeMeasureSpec(c[1], MeasureSpec.EXACTLY));
        }

        private int[] childSize(int W, int H) {
            if ((long) W * ah > (long) H * aw) return new int[]{W, (int) ((long) W * ah / aw)};
            return new int[]{(int) ((long) H * aw / ah), H};
        }

        @Override
        protected void onLayout(boolean changed, int l, int t, int r, int b) {
            int W = r - l, H = b - t;
            int[] c = childSize(W, H);
            int cw = c[0], ch = c[1];
            int x = (W - cw) / 2, y = (H - ch) / 2;
            for (int i = 0; i < getChildCount(); i++) getChildAt(i).layout(x, y, x + cw, y + ch);
        }
    }
}
