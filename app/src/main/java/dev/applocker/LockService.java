package dev.applocker;

import android.accessibilityservice.AccessibilityService;
import android.app.KeyguardManager;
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

    private Set<String> home = new HashSet<>(); // launchers: never locked, but their events do relock
    private KeyguardManager keyguard;

    private final BroadcastReceiver screen = new BroadcastReceiver() {
        @Override public void onReceive(Context c, Intent i) {
            if (Intent.ACTION_SCREEN_OFF.equals(i.getAction())) {
                Store.unlocked = null;
                Store.masterOk = false;
            }
            // Screen off: put the lock up while dark, so it's already there on wake.
            // User present: the phone's own lock screen is gone; lock what it was showing over.
            if (current != null && locked.contains(current) && !current.equals(Store.unlocked)) showLock(current);
        }
    };

    @Override protected void onServiceConnected() {
        ignored.add(getPackageName());
        ignored.addAll(Store.phoneApps(this)); // calls and emergency calls must never be covered
        home = Store.homeApps(this);
        keyguard = (KeyguardManager) getSystemService(KEYGUARD_SERVICE);
        // ponytail: keyboards read once per service start; a keyboard installed later relocks on show until restart
        InputMethodManager imm = (InputMethodManager) getSystemService(INPUT_METHOD_SERVICE);
        if (imm != null) for (InputMethodInfo i : imm.getInputMethodList()) ignored.add(i.getPackageName());

        prefs = Store.locks(this);
        prefs.registerOnSharedPreferenceChangeListener(this);
        reload();

        IntentFilter f = new IntentFilter(Intent.ACTION_SCREEN_OFF);
        f.addAction(Intent.ACTION_USER_PRESENT);
        if (Build.VERSION.SDK_INT >= 33) registerReceiver(screen, f, RECEIVER_NOT_EXPORTED);
        else registerReceiver(screen, f);
    }

    @Override public void onSharedPreferenceChanged(SharedPreferences p, String key) {
        reload();
    }

    private void reload() {
        Set<String> s = Store.lockedApps(this);
        s.removeAll(home);
        s.removeAll(ignored);
        locked = s;
    }

    @Override public void onAccessibilityEvent(AccessibilityEvent e) {
        if (e.getEventType() != AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED || e.getPackageName() == null) return;
        String pkg = e.getPackageName().toString();
        int action = decide(pkg, Store.unlocked, locked, ignored);
        // Track what is really in front, including the locker itself and the app just unlocked.
        if (action != IGNORE || pkg.equals(Store.unlocked) || pkg.equals(getPackageName())) current = pkg;
        if (action == IGNORE) return;
        Store.unlocked = null;
        Store.masterOk = false; // another app came to the front: the locker UI was left
        // Over the phone's own lock screen (alarm, camera...): wait for USER_PRESENT instead of hiding it.
        if (action == LOCK && (keyguard == null || !keyguard.isKeyguardLocked())) showLock(pkg);
    }

    private void showLock(String pkg) {
        startActivity(new Intent(this, LockActivity.class)
                .putExtra(CodeActivity.EXTRA_PKG, pkg)
                // NO_USER_ACTION: the covered app must not think the user left (no picture-in-picture escape)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_NO_ANIMATION
                        | Intent.FLAG_ACTIVITY_NO_USER_ACTION));
    }

    @Override public void onInterrupt() {}

    @Override public void onDestroy() {
        if (prefs != null) {
            prefs.unregisterOnSharedPreferenceChangeListener(this);
            unregisterReceiver(screen);
        }
        super.onDestroy();
    }
}
