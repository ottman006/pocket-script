package com.ott.pocketscript;

import android.app.Activity;
import android.app.Application;
import android.os.Bundle;

/** Watches every screen of the app so the lock knows when the app went to the background. */
public class App extends Application {

    @Override
    public void onCreate() {
        super.onCreate();
        Snapshot.removeOldLists(this);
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
}
