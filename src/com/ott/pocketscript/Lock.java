package com.ott.pocketscript;

import android.app.Activity;
import android.app.KeyguardManager;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.DialogInterface;
import android.graphics.Color;
import android.graphics.Typeface;
import android.hardware.biometrics.BiometricManager;
import android.hardware.biometrics.BiometricPrompt;
import android.os.Build;
import android.os.CancellationSignal;
import android.os.SystemClock;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.WindowManager;
import android.widget.Button;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

/**
 * App lock: fingerprint (or face, where the phone offers it) with the phone's PIN/pattern/password
 * as a backup. Uses only Android's own lock screens, so it works without Google Play Services.
 * The app never sees the fingerprint; Android only answers "yes, it's the owner" or "no".
 *
 * Settings: Off / Whole app / Only selected scripts, relock timer, allow PIN backup, hide in recents.
 * Once unlocked, everything stays unlocked until the app has been in the background longer than
 * the relock timer (or Android closes the app).
 */
final class Lock {

    static final int OFF = 0, APP = 1, SELECTED = 2;
    static final int[] RELOCK_SECONDS = {0, 60, 300, 900};
    static final String[] RELOCK_LABELS = {"Immediately", "After 1 minute", "After 5 minutes", "After 15 minutes"};

    static final int REQ_CREDENTIAL = 9901;

    // App-wide state (lives as long as the app process does; a fresh start is always locked).
    private static boolean unlocked;
    private static int started;
    private static long backgroundAt;
    private static boolean authing;      // a prompt is up (its screens can pause/stop our activities)
    private static long skipRelockUntil; // we opened the camera / file picker ourselves (elapsedRealtime)
    private static Callback pending;     // waiting for the PIN screen on older phones

    interface Callback { void done(boolean ok); }

    // ---------- Settings ----------

    private static SharedPreferences prefs(Context c) {
        return c.getSharedPreferences("security", Context.MODE_PRIVATE);
    }

    static int mode(Context c) { return deviceSecure(c) ? prefs(c).getInt("mode", OFF) : OFF; }
    static int relockSeconds(Context c) { return prefs(c).getInt("relock", 60); }
    /** Whether the PIN/pattern/password may be used instead of a fingerprint. Always true where
     *  the phone can't tell us fingerprints are set up (older Android) or none are set up. */
    static boolean allowCredential(Context c) {
        if (!canChooseFingerprintOnly(c)) return true;
        return prefs(c).getBoolean("cred", true);
    }
    static boolean hideInRecents(Context c) { return prefs(c).getBoolean("hide", false); }

    static void saveSettings(Context c, int mode, int relock, boolean cred, boolean hide) {
        prefs(c).edit().putInt("mode", mode).putInt("relock", relock)
                .putBoolean("cred", cred).putBoolean("hide", hide).apply();
    }

    static boolean deviceSecure(Context c) {
        KeyguardManager km = (KeyguardManager) c.getSystemService(Context.KEYGUARD_SERVICE);
        return km != null && km.isDeviceSecure();
    }

    /** "Fingerprint only" is offered on Android 10+ when a fingerprint (or face) is enrolled. */
    @SuppressWarnings("deprecation")
    static boolean canChooseFingerprintOnly(Context c) {
        if (Build.VERSION.SDK_INT < 29) return false;
        try {
            BiometricManager bm = (BiometricManager) c.getSystemService(Context.BIOMETRIC_SERVICE);
            if (bm == null) return false;
            int r = Build.VERSION.SDK_INT >= 30
                    ? bm.canAuthenticate(BiometricManager.Authenticators.BIOMETRIC_WEAK)
                    : bm.canAuthenticate();
            return r == BiometricManager.BIOMETRIC_SUCCESS;
        } catch (Exception e) {
            return false;
        }
    }

    /** Does opening this screen need an unlock right now? entry = the script shown, or null for the list. */
    static boolean needed(Context c, Scripts.Entry entry) {
        if (unlocked) return false;
        int m = mode(c);
        if (m == APP) return true;
        return m == SELECTED && entry != null && entry.lock;
    }

    static boolean isUnlocked() { return unlocked; }

    /** Call right before opening the camera or file picker for a page, so coming back isn't a "new visit". */
    static void skipNextRelock() { skipRelockUntil = SystemClock.elapsedRealtime() + 10 * 60 * 1000L; }

    private static boolean skipping() { return SystemClock.elapsedRealtime() < skipRelockUntil; }

    // ---------- Lifecycle (from App) ----------

    static void onActivityStarted(Activity a) {
        started++;
        if (started == 1) {
            long away = SystemClock.elapsedRealtime() - backgroundAt;
            if (!authing && !skipping() && backgroundAt > 0 && away >= relockSeconds(a) * 1000L) unlocked = false;
            skipRelockUntil = 0;
        }
    }

    static void onActivityStopped(Activity a) {
        started = Math.max(0, started - 1);
        if (started == 0) backgroundAt = SystemClock.elapsedRealtime();
    }

    /** Hides the app's preview in the recent-apps screen if that setting is on. */
    @SuppressWarnings("deprecation")
    static void applyHide(Activity a) {
        boolean hide = hideInRecents(a);
        if (Build.VERSION.SDK_INT >= 33) {
            a.setRecentsScreenshotEnabled(!hide);   // screenshots still work on Android 13+
        } else if (hide) {
            a.getWindow().addFlags(WindowManager.LayoutParams.FLAG_SECURE);
        } else {
            a.getWindow().clearFlags(WindowManager.LayoutParams.FLAG_SECURE);
        }
    }

    // ---------- Asking ----------

    /** Shows Android's fingerprint / PIN prompt. cb gets true only when it was really the owner. */
    static void authenticate(final Activity a, String subtitle, final Callback cb) {
        if (!deviceSecure(a)) { cb.done(true); return; }   // no screen lock set: nothing to check against
        authing = true;
        final Callback wrapped = new Callback() {
            public void done(boolean ok) {
                authing = false;
                if (ok) unlocked = true;
                cb.done(ok);
            }
        };
        if (Build.VERSION.SDK_INT >= 28) {
            try { biometric(a, subtitle, wrapped); return; }
            catch (Exception e) { /* fall through to the lock-screen check */ }
        }
        credential(a, wrapped);
    }

    @SuppressWarnings("deprecation")
    private static void biometric(final Activity a, String subtitle, final Callback cb) {
        final boolean cred = allowCredential(a);
        BiometricPrompt.Builder b = new BiometricPrompt.Builder(a)
                .setTitle("Unlock Pocket Script")
                .setSubtitle(subtitle);
        boolean credInPrompt = false;
        if (Build.VERSION.SDK_INT >= 30) {
            int auth = BiometricManager.Authenticators.BIOMETRIC_WEAK;
            if (cred) { auth |= BiometricManager.Authenticators.DEVICE_CREDENTIAL; credInPrompt = true; }
            b.setAllowedAuthenticators(auth);
        } else if (Build.VERSION.SDK_INT == 29 && cred) {
            b.setDeviceCredentialAllowed(true);
            credInPrompt = true;
        }
        if (!credInPrompt) {
            // Android 9 (no PIN option inside the prompt), or fingerprint-only on 10+.
            b.setNegativeButton(cred ? "Use PIN" : "Cancel", a.getMainExecutor(), new DialogInterface.OnClickListener() {
                public void onClick(DialogInterface d, int w) {
                    if (cred) credential(a, cb); else cb.done(false);
                }
            });
        }
        b.build().authenticate(new CancellationSignal(), a.getMainExecutor(), new BiometricPrompt.AuthenticationCallback() {
            @Override
            public void onAuthenticationSucceeded(BiometricPrompt.AuthenticationResult r) { cb.done(true); }

            @Override
            public void onAuthenticationError(int code, CharSequence msg) {
                if (code == 13) return; // BIOMETRIC_ERROR_NEGATIVE_BUTTON (hidden constant): handled by the button
                if (code == BiometricPrompt.BIOMETRIC_ERROR_USER_CANCELED || code == BiometricPrompt.BIOMETRIC_ERROR_CANCELED) {
                    cb.done(false);
                    return;
                }
                // Too many wrong fingers: the PIN only if that's allowed.
                boolean lockout = code == BiometricPrompt.BIOMETRIC_ERROR_LOCKOUT
                        || code == BiometricPrompt.BIOMETRIC_ERROR_LOCKOUT_PERMANENT;
                if (lockout && !cred) { cb.done(false); return; }
                // Fingerprints removed, sensor not working, etc.: the phone's own lock, so nobody is locked out for good.
                credential(a, cb);
            }
        });
    }

    /** The phone's own lock screen check (PIN, pattern, password; fingerprint on many phones). */
    @SuppressWarnings("deprecation")
    private static void credential(Activity a, Callback cb) {
        KeyguardManager km = (KeyguardManager) a.getSystemService(Context.KEYGUARD_SERVICE);
        Intent i = km == null ? null : km.createConfirmDeviceCredentialIntent("Unlock Pocket Script", "Use your phone's screen lock");
        if (i == null) { cb.done(!deviceSecure(a)); return; }
        pending = cb;
        authing = true;
        try {
            a.startActivityForResult(i, REQ_CREDENTIAL);
        } catch (Exception e) {
            pending = null;
            cb.done(false);
        }
    }

    /** Activities forward onActivityResult here. Returns true if it was ours. */
    static boolean onActivityResult(int req, int res) {
        if (req != REQ_CREDENTIAL) return false;
        Callback cb = pending;
        pending = null;
        if (cb != null) cb.done(res == Activity.RESULT_OK);
        else authing = false;
        return true;
    }

    // ---------- The cover shown over a locked screen ----------

    /** Covers a screen while it's locked. One per activity. */
    static final class Gate {
        interface Needs { boolean now(); }
        interface Unlocked { void run(); }

        private final Activity a;
        private final FrameLayout shell;
        private final Needs needs;
        private final Unlocked onUnlocked;
        private View cover;

        Gate(Activity a, FrameLayout shell, Needs needs, Unlocked onUnlocked) {
            this.a = a; this.shell = shell; this.needs = needs; this.onUnlocked = onUnlocked;
        }

        boolean showing() { return cover != null; }

        /** True if the screen needs unlocking right now (the cover is up or about to be). */
        boolean isLockingNow() { return needs.now(); }

        /** Call from onResume (and after settings change). Covers the screen and asks if needed. */
        void check() {
            if (!needs.now()) { remove(); return; }
            show();
            if (!authing) ask();
        }

        /** Call from onStop: put the cover back right away if the relock is "immediately",
         *  so nothing shows for a moment when the app comes back. */
        void coverIfImmediate() {
            if (!authing && !skipping() && relockSeconds(a) == 0 && mode(a) != OFF && needsIgnoringUnlock()) show();
        }

        private boolean needsIgnoringUnlock() {
            boolean was = unlocked;
            unlocked = false;
            boolean n = needs.now();
            unlocked = was;
            return n;
        }

        private void ask() {
            authenticate(a, "Use your fingerprint or screen lock", new Callback() {
                public void done(boolean ok) {
                    if (ok) { remove(); if (onUnlocked != null) onUnlocked.run(); }
                }
            });
        }

        private int dp(float v) {
            return (int) TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, v, a.getResources().getDisplayMetrics());
        }

        private void show() {
            if (cover != null) return;
            LinearLayout v = new LinearLayout(a);
            v.setOrientation(LinearLayout.VERTICAL);
            v.setGravity(Gravity.CENTER);
            v.setBackgroundColor(HomeActivity.PRIMARY);
            v.setClickable(true);   // swallow touches meant for the screen underneath
            v.setPadding(dp(32), dp(32), dp(32), dp(32));
            ImageView icon = new ImageView(a);
            icon.setImageResource(R.mipmap.ic_launcher);
            v.addView(icon, new LinearLayout.LayoutParams(dp(88), dp(88)));
            TextView t = new TextView(a);
            t.setText("\uD83D\uDD12  Pocket Script is locked");
            t.setTextSize(20);
            t.setTypeface(Typeface.DEFAULT_BOLD);
            t.setTextColor(Color.WHITE);
            t.setGravity(Gravity.CENTER);
            t.setPadding(0, dp(20), 0, dp(28));
            v.addView(t);
            Button b = new Button(a);
            b.setText("Unlock");
            b.setAllCaps(false);
            b.setTextSize(17);
            b.setTypeface(Typeface.DEFAULT_BOLD);
            b.setTextColor(Color.BLACK);
            b.setBackgroundColor(HomeActivity.ACCENT);
            b.setPadding(dp(40), dp(12), dp(40), dp(12));
            b.setOnClickListener(new View.OnClickListener() {
                // Always asks again, even if an earlier prompt never answered (so nobody gets stuck here).
                public void onClick(View x) { authing = false; ask(); }
            });
            v.addView(b);
            v.setElevation(dp(24));
            cover = v;
            shell.addView(v, new FrameLayout.LayoutParams(-1, -1));
        }

        private void remove() {
            if (cover == null) return;
            shell.removeView(cover);
            cover = null;
        }
    }

    private Lock() { }
}
