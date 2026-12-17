package com.ott.pocketscript;

import android.app.Activity;
import android.app.ActivityManager;
import android.content.ComponentName;
import android.content.Intent;
import android.os.Bundle;
import android.widget.Toast;

import java.util.List;

/**
 * The launcher icon. It never shows anything: it runs on every tap of the Pocket Script icon
 * (its own hidden, history-less task), decides what to show, and finishes.
 *
 *  - App not running, or swiped away: open the menu, and the starred script on top of it.
 *  - App in the background showing the menu (also after Android killed it): bring it forward
 *    and open the starred script on top.
 *  - App in the background showing a script or the scanner: just bring it forward as it was.
 *
 * The menu itself never auto-opens anything, so Back from a script always shows the menu.
 *
 * Home screen shortcuts for single scripts come through here too (extra "open"): same task
 * handling, but that script is opened instead of the starred one. The lock applies either way.
 */
public class MainActivity extends Activity {

    @Override
    protected void onCreate(Bundle state) {
        super.onCreate(state);
        try {
            route();
        } catch (Exception e) {
            startActivity(new Intent(this, HomeActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
        }
        finish();
        overridePendingTransition(0, 0);
    }

    private void route() {
        Scripts.Entry start = Scripts.startup(this, Scripts.load(this));
        String wanted = getIntent() == null ? null : getIntent().getStringExtra(Shortcuts.EXTRA_OPEN);
        boolean fromShortcut = wanted != null;
        if (fromShortcut) {
            start = Scripts.find(this, wanted);
            if (start == null) {
                Toast.makeText(this, "That script isn't in Pocket Script anymore", Toast.LENGTH_LONG).show();
                Shortcuts.refreshInBackground(this);
            }
        }

        // Find the app's main task (the one whose root is the menu) and what is on top of it.
        boolean haveTask = false;
        ComponentName top = null;
        ActivityManager am = (ActivityManager) getSystemService(ACTIVITY_SERVICE);
        List<ActivityManager.AppTask> tasks = am.getAppTasks();
        for (ActivityManager.AppTask t : tasks) {
            try {
                ActivityManager.RecentTaskInfo info = t.getTaskInfo();
                ComponentName base = info.baseIntent != null ? info.baseIntent.getComponent() : null;
                if (base == null) base = info.baseActivity;
                if (base != null && HomeActivity.class.getName().equals(base.getClassName())) {
                    haveTask = true;
                    top = info.topActivity;
                    break;
                }
            } catch (IllegalArgumentException gone) {
                // task was removed while we looked
            }
        }

        Intent home = new Intent(this, HomeActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        if (!haveTask) {
            home.addFlags(Intent.FLAG_ACTIVITY_CLEAR_TASK);
            startActivity(home);
            if (start != null) startActivity(WebActivity.intentFor(this, start).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
            return;
        }

        boolean onMenu = top == null || HomeActivity.class.getName().equals(top.getClassName());
        boolean onWeb = top != null && WebActivity.class.getName().equals(top.getClassName());
        // Starting the menu with NEW_TASK only brings its task forward (it is the task's root).
        startActivity(home);
        if (fromShortcut) {
            // A shortcut opens its script, unless that script is already the one on screen.
            if (start != null && !(onWeb && start.url.equals(WebActivity.showing)))
                startActivity(WebActivity.intentFor(this, start).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
            return;
        }
        // On the menu: put the starred script on top. NEW_TASK + same task affinity adds it to that task.
        if (onMenu && start != null)
            startActivity(WebActivity.intentFor(this, start).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
    }
}
