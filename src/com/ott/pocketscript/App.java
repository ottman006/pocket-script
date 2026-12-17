package com.ott.pocketscript;

import android.app.Activity;
import android.app.Application;
import android.os.Bundle;

import java.io.File;

/** Watches every screen of the app so the lock knows when the app went to the background. */
public class App extends Application {

    @Override
    public void onCreate() {
        super.onCreate();
        removeOldFiles();
        registerActivityLifecycleCallbacks(new ActivityLifecycleCallbacks() {
            public void onActivityCreated(Activity a, Bundle b) { Lock.applyHide(a); }
            public void onActivityStarted(Activity a) { Lock.onActivityStarted(a); }
            public void onActivityResumed(Activity a) { Lock.applyHide(a); }
            public void onActivityPaused(Activity a) { }
            public void onActivityStopped(Activity a) { Lock.onActivityStopped(a); }
            public void onActivitySaveInstanceState(Activity a, Bundle b) { }
            public void onActivityDestroyed(Activity a) { }
        });
    }

    /** Deletes saved lists/screens left by 1.1.0 and 1.1.1 test builds (those features were removed). */
    private void removeOldFiles() {
        boolean found = false;
        for (String dir : new String[]{"offline", "snapshots"}) {
            File d = new File(getFilesDir(), dir);
            if (!d.exists()) continue;
            found = true;
            File[] fs = d.listFiles();
            if (fs != null) for (File f : fs) f.delete();
            d.delete();
        }
        if (!found) return;
        getSharedPreferences("offline", MODE_PRIVATE).edit().clear().apply();
        getSharedPreferences("snapshot", MODE_PRIVATE).edit().clear().apply();
    }
}
