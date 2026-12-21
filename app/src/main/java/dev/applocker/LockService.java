package dev.applocker;

import android.accessibilityservice.AccessibilityService;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.SharedPreferences;
import android.os.Build;
import android.view.accessibility.AccessibilityEvent;
import android.view.inputmethod.InputMethodInfo;
import android.view.inputmethod.InputMethodManager;

import java.util.Arrays;
import java.util.HashSet;
import java.util.Set;

/**
 * Event-driven: Android calls us only when a window comes to the front (see res/xml/lock_service.xml).
 * No polling, no timers, no wake locks. Per event: a couple of HashSet lookups.
 */
public final class LockService extends AccessibilityService
        implements SharedPreferences.OnSharedPreferenceChangeListener {

    static final int IGNORE = 0, LOCK = 1, LEAVE = 2;

    /** Pure decision table, unit-tested. */
    static int decide(String pkg, String unlocked, Set<String> locked, Set<String> ignored) {
        if (pkg == null || ignored.contains(pkg) || pkg.equals(unlocked)) return IGNORE;
        return locked.contains(pkg) ? LOCK : LEAVE;
    }

    private volatile Set<String> locked = new HashSet<>();
    private final Set<String> ignored = new HashSet<>(Arrays.asList(
            "android", "com.android.systemui",
            "com.android.permissioncontroller", "com.google.android.permissioncontroller",
            "com.android.packageinstaller", "com.google.android.packageinstaller"));
    private String current; // last real foreground app
    private SharedPreferences prefs; // field: the listener registry holds listeners weakly

    private final BroadcastReceiver screenOff = new BroadcastReceiver() {
        @Override public void onReceive(Context c, Intent i) {
            Store.unlocked = null;
            Store.masterOk = false;
            // Put the lock up while the screen is dark, so it is already there on wake.
            if (current != null && locked.contains(current)) showLock(current);
        }
    };

    @Override protected void onServiceConnected() {
        ignored.add(getPackageName());
        // ponytail: keyboards read once per service start; a keyboard installed later relocks on show until restart
        InputMethodManager imm = (InputMethodManager) getSystemService(INPUT_METHOD_SERVICE);
        if (imm != null) for (InputMethodInfo i : imm.getInputMethodList()) ignored.add(i.getPackageName());

        prefs = Store.locks(this);
        prefs.registerOnSharedPreferenceChangeListener(this);
        locked = Store.lockedApps(this);

        IntentFilter f = new IntentFilter(Intent.ACTION_SCREEN_OFF);
        if (Build.VERSION.SDK_INT >= 33) registerReceiver(screenOff, f, RECEIVER_NOT_EXPORTED);
        else registerReceiver(screenOff, f);
    }

    @Override public void onSharedPreferenceChanged(SharedPreferences p, String key) {
        locked = Store.lockedApps(this);
    }

    @Override public void onAccessibilityEvent(AccessibilityEvent e) {
        if (e.getEventType() != AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED || e.getPackageName() == null) return;
        String pkg = e.getPackageName().toString();
        int action = decide(pkg, Store.unlocked, locked, ignored);
        if (action == IGNORE) return;
        current = pkg;
        Store.unlocked = null;
        if (action == LOCK) showLock(pkg);
    }

    private void showLock(String pkg) {
        startActivity(new Intent(this, LockActivity.class)
                .putExtra(CodeActivity.EXTRA_PKG, pkg)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_NO_ANIMATION));
    }

    @Override public void onInterrupt() {}

    @Override public void onDestroy() {
        if (prefs != null) {
            prefs.unregisterOnSharedPreferenceChangeListener(this);
            unregisterReceiver(screenOff);
        }
        super.onDestroy();
    }
}
