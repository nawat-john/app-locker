package dev.applocker;

import android.content.Intent;

/** The screen that covers a locked app. Own task (see manifest), never in Recents. */
public final class LockActivity extends CodeActivity {
    @SuppressWarnings("deprecation") // overridePendingTransition: fine on all versions
    @Override void onVerified() {
        Store.unlocked = pkg;
        finish();
        overridePendingTransition(0, 0);
    }

    @Override void onBack() { // leaving the lock screen means leaving the app: go home
        startActivity(new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
        finish();
    }
}
