package dev.applocker;

import android.app.Activity;
import android.content.Context;
import android.content.Intent;
import android.content.pm.ShortcutInfo;
import android.content.pm.ShortcutManager;
import android.graphics.Bitmap;
import android.graphics.drawable.Icon;
import android.os.Build;
import android.os.Bundle;
import android.widget.Toast;

/**
 * No-UI trampoline behind disguised home-screen shortcuts: opens the real app (which LockService then guards).
 * The shortcuts belong to this app, so Android removes them when App Locker is uninstalled.
 */
public final class ShortcutActivity extends Activity {
    @Override protected void onCreate(Bundle b) {
        super.onCreate(b);
        String pkg = getIntent().getStringExtra(CodeActivity.EXTRA_PKG);
        Intent launch = pkg == null ? null : getPackageManager().getLaunchIntentForPackage(pkg);
        if (launch != null) startActivity(launch);
        else Toast.makeText(this, R.string.app_missing, Toast.LENGTH_SHORT).show();
        finish();
    }

    /** Asks the launcher to pin a shortcut that opens pkg. Returns false if the launcher can't. */
    @SuppressWarnings("deprecation")
    static boolean pin(Context c, String pkg, String name, Bitmap icon) {
        Intent open = new Intent(c, ShortcutActivity.class)
                .setAction(Intent.ACTION_MAIN)
                .putExtra(CodeActivity.EXTRA_PKG, pkg)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TASK);
        if (Build.VERSION.SDK_INT >= 26) {
            ShortcutManager sm = c.getSystemService(ShortcutManager.class);
            if (sm == null || !sm.isRequestPinShortcutSupported()) return false;
            ShortcutInfo info = new ShortcutInfo.Builder(c, pkg + "#" + System.currentTimeMillis())
                    .setShortLabel(name)
                    .setIcon(Icon.createWithBitmap(icon))
                    .setIntent(open)
                    .build();
            return sm.requestPinShortcut(info, null);
        }
        c.sendBroadcast(new Intent("com.android.launcher.action.INSTALL_SHORTCUT")
                .putExtra(Intent.EXTRA_SHORTCUT_INTENT, open)
                .putExtra(Intent.EXTRA_SHORTCUT_NAME, name)
                .putExtra(Intent.EXTRA_SHORTCUT_ICON, icon));
        return true;
    }
}
