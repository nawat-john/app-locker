package dev.applocker;

import android.annotation.SuppressLint;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.ResolveInfo;
import android.os.Build;
import android.telecom.TelecomManager;

import java.util.Arrays;
import java.util.HashSet;
import java.util.Set;

/**
 * Persistent state. "locks" prefs: package name → encoded code (the locker's own package = master code).
 * "state" prefs: wrong-guess counter. Everything else is in-memory only.
 */
final class Store {
    /** Package the user just unlocked; forgotten when they leave it or the screen turns off. */
    static volatile String unlocked;
    /** Master code entered for this visit to the locker UI. */
    static volatile boolean masterOk;

    private static final int FREE_TRIES = 5;
    private static final long BASE_COOLDOWN_MS = 30_000;

    private Store() {}

    static SharedPreferences locks(Context c) {
        return c.getSharedPreferences("locks", Context.MODE_PRIVATE);
    }

    private static SharedPreferences state(Context c) {
        return c.getSharedPreferences("state", Context.MODE_PRIVATE);
    }

    static String code(Context c, String pkg) {
        return locks(c).getString(pkg, null);
    }

    @SuppressLint("ApplySharedPref")
    static void setCode(Context c, String pkg, String encoded) {
        // commit(): the code must be on disk before we tell the user it is locked
        if (encoded == null) locks(c).edit().remove(pkg).commit();
        else locks(c).edit().putString(pkg, encoded).commit();
    }

    /** Locked apps, excluding the master entry. */
    static Set<String> lockedApps(Context c) {
        Set<String> s = new HashSet<>(locks(c).getAll().keySet());
        s.remove(c.getPackageName());
        return s;
    }

    /** Launchers. Locking one would lock the home screen itself. */
    static Set<String> homeApps(Context c) {
        Set<String> s = new HashSet<>();
        for (ResolveInfo r : c.getPackageManager().queryIntentActivities(
                new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME), 0)) {
            if (r.priority >= 0) s.add(r.activityInfo.packageName); // skip Settings' boot-time FallbackHome (-1000)
        }
        return s;
    }

    /** Phone and call screens. Never covered, so incoming and emergency calls always work. */
    static Set<String> phoneApps(Context c) {
        Set<String> s = new HashSet<>(Arrays.asList("com.android.phone", "com.android.server.telecom",
                "com.android.dialer", "com.google.android.dialer", "com.samsung.android.incallui"));
        if (Build.VERSION.SDK_INT >= 23) {
            TelecomManager t = (TelecomManager) c.getSystemService(Context.TELECOM_SERVICE);
            String d = t == null ? null : t.getDefaultDialerPackage();
            if (d != null) s.add(d);
        }
        return s;
    }

    /** Milliseconds until another guess is allowed, 0 if allowed now. */
    static long cooldownLeft(Context c) {
        long left = state(c).getLong("until", 0) - System.currentTimeMillis();
        // a clock moved backwards must not mean a huge wait
        return left > 0 && left <= BASE_COOLDOWN_MS << 5 ? left : 0;
    }

    static void wrongGuess(Context c) {
        int n = state(c).getInt("fails", 0) + 1;
        SharedPreferences.Editor e = state(c).edit().putInt("fails", n);
        if (n >= FREE_TRIES) e.putLong("until", System.currentTimeMillis() + (BASE_COOLDOWN_MS << Math.min(n - FREE_TRIES, 5)));
        e.apply();
    }

    static void rightGuess(Context c) {
        if (state(c).getInt("fails", 0) != 0) state(c).edit().clear().apply();
    }
}
