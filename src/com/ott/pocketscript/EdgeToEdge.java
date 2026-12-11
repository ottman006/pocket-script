package com.ott.pocketscript;

import android.app.Activity;
import android.graphics.Color;
import android.os.Build;
import android.view.Gravity;
import android.view.View;
import android.view.Window;
import android.view.WindowInsets;
import android.view.WindowManager;
import android.widget.FrameLayout;

/**
 * Android 15+ draws every app edge-to-edge. To look the same on every Android version,
 * all screens go edge-to-edge and keep their content clear of the status bar, the
 * gesture/navigation bar, camera cutouts and the on-screen keyboard.
 */
final class EdgeToEdge {

    /**
     * Wraps {@code content} in a shell that paints {@code topColor} behind the status bar,
     * {@code bottomColor} behind the navigation bar, and pads the content between them.
     */
    @SuppressWarnings("deprecation")
    static FrameLayout wrap(Activity a, View content, int topColor, int bottomColor) {
        Window w = a.getWindow();
        w.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE);
        if (Build.VERSION.SDK_INT >= 30) {
            w.setDecorFitsSystemWindows(false);
        } else {
            w.getDecorView().setSystemUiVisibility(View.SYSTEM_UI_FLAG_LAYOUT_STABLE
                    | View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN
                    | View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION);
        }
        if (Build.VERSION.SDK_INT < 35) {
            w.setStatusBarColor(Color.TRANSPARENT);
            w.setNavigationBarColor(Color.TRANSPARENT);
        }

        final FrameLayout shell = new FrameLayout(a);
        shell.setBackgroundColor(bottomColor);
        final FrameLayout.LayoutParams clp = new FrameLayout.LayoutParams(-1, -1);
        shell.addView(content, clp);
        final View top = new View(a);
        top.setBackgroundColor(topColor);
        final FrameLayout.LayoutParams tlp = new FrameLayout.LayoutParams(-1, 0, Gravity.TOP);
        shell.addView(top, tlp);

        shell.setOnApplyWindowInsetsListener(new View.OnApplyWindowInsetsListener() {
            public WindowInsets onApplyWindowInsets(View v, WindowInsets in) {
                int l, t, r, b;
                if (Build.VERSION.SDK_INT >= 30) {
                    android.graphics.Insets bars = in.getInsets(WindowInsets.Type.systemBars()
                            | WindowInsets.Type.displayCutout());
                    android.graphics.Insets ime = in.getInsets(WindowInsets.Type.ime());
                    l = bars.left; t = bars.top; r = bars.right; b = Math.max(bars.bottom, ime.bottom);
                } else {
                    l = in.getSystemWindowInsetLeft(); t = in.getSystemWindowInsetTop();
                    r = in.getSystemWindowInsetRight(); b = in.getSystemWindowInsetBottom();
                }
                clp.setMargins(l, t, r, b);
                content.setLayoutParams(clp);
                tlp.height = t;
                top.setLayoutParams(tlp);
                return in;
            }
        });
        return shell;
    }

    private EdgeToEdge() { }
}
