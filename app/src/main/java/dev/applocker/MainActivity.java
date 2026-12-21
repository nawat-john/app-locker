package dev.applocker;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.ActivityNotFoundException;
import android.content.ComponentName;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Canvas;
import android.graphics.drawable.Drawable;
import android.net.Uri;
import android.os.Bundle;
import android.provider.Settings;
import android.text.Editable;
import android.text.TextWatcher;
import android.view.Menu;
import android.view.MenuItem;
import android.view.View;
import android.view.ViewGroup;
import android.widget.BaseAdapter;
import android.widget.EditText;
import android.widget.ImageView;
import android.widget.ListView;
import android.widget.TextView;
import android.widget.Toast;

import java.io.InputStream;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

public final class MainActivity extends Activity {
    private static final int REQ_VERIFY = 1, REQ_SET = 2, REQ_IMAGE = 3;
    private static final int ICON_PX = 192;
    /** Launcher entries for the locker itself (manifest activity-aliases), in menu order. */
    private static final String[] ALIASES = {".Launcher", ".AliasCalc", ".AliasNotes"};

    private static final class App {
        final String pkg, label;
        App(String pkg, String label) { this.pkg = pkg; this.label = label; }
    }

    private final List<App> all = new ArrayList<>(), shown = new ArrayList<>();
    private final Adapter adapter = new Adapter();
    private TextView banner;
    private EditText search;
    private String pendingPkg, pendingName; // target of the code/picture screen we're waiting on
    private boolean awaitingResult, asking;

    @Override protected void onCreate(Bundle b) {
        super.onCreate(b);
        setContentView(R.layout.activity_main);
        banner = findViewById(R.id.banner);
        search = findViewById(R.id.search);
        ListView list = findViewById(R.id.list);
        list.setAdapter(adapter);
        list.setOnItemClickListener((p, v, pos, id) -> onApp(shown.get(pos)));
        banner.setOnClickListener(v -> open(new Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)));
        search.addTextChangedListener(new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s, int a, int b2, int c) {}
            @Override public void onTextChanged(CharSequence s, int a, int b2, int c) {}
            @Override public void afterTextChanged(Editable s) { filter(); }
        });
        if (b != null) {
            pendingPkg = b.getString("pkg");
            pendingName = b.getString("name");
        }
        loadApps();
    }

    @Override protected void onSaveInstanceState(Bundle out) {
        super.onSaveInstanceState(out);
        out.putString("pkg", pendingPkg);
        out.putString("name", pendingName);
    }

    @Override protected void onResume() {
        super.onResume();
        if (isFinishing()) return;
        awaitingResult = false;
        banner.setVisibility(serviceOn() ? View.GONE : View.VISIBLE);
        if (Store.code(this, getPackageName()) == null) {
            if (!asking) askMasterType(true);
        } else if (!Store.masterOk) {
            launch(new Intent(this, CodeActivity.class).putExtra(CodeActivity.EXTRA_PKG, getPackageName()), REQ_VERIFY);
        }
        filter();
    }

    @Override protected void onPause() {
        super.onPause();
        // Leaving the locker (not just opening one of our own screens) requires the master code again.
        // onPause, not onStop: onStop can arrive a second late, long enough to slip back in.
        if (!awaitingResult && !isChangingConfigurations()) Store.masterOk = false;
    }

    @Override protected void onActivityResult(int req, int res, Intent data) {
        super.onActivityResult(req, res, data);
        if (req == REQ_VERIFY) {
            if (res == RESULT_OK) Store.masterOk = true;
            else finish();
        } else if (req == REQ_SET) {
            asking = false;
            // Only with the master unlock still valid (or when creating the very first master code).
            boolean allowed = Store.masterOk || Store.code(this, getPackageName()) == null;
            if (res == RESULT_OK && pendingPkg != null && data != null && allowed) {
                boolean firstMaster = pendingPkg.equals(getPackageName()) && Store.code(this, pendingPkg) == null;
                Store.setCode(this, pendingPkg, data.getStringExtra(CodeActivity.EXTRA_CODE));
                if (pendingPkg.equals(getPackageName())) Store.masterOk = true;
                toast(R.string.saved);
                if (firstMaster) offerLockSettings();
            } else if (Store.code(this, getPackageName()) == null) {
                finish(); // backed out of creating the first master code
            }
        } else if (req == REQ_IMAGE && res == RESULT_OK && data != null && pendingPkg != null) {
            Bitmap bm = loadPicture(data.getData());
            if (bm == null) toast(R.string.picture_failed);
            else pinShortcut(pendingPkg, pendingName, bm);
        }
    }

    // ---- app list ----

    private void loadApps() {
        PackageManager pm = getPackageManager();
        String self = getPackageName();
        new Thread(() -> {
            List<ResolveInfo> ris = pm.queryIntentActivities(
                    new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER), 0);
            Set<String> seen = Store.homeApps(this); // never listed: launchers and phone apps
            seen.addAll(Store.phoneApps(this));
            List<App> apps = new ArrayList<>();
            for (ResolveInfo ri : ris) {
                String p = ri.activityInfo.packageName;
                if (!p.equals(self) && seen.add(p)) apps.add(new App(p, ri.loadLabel(pm).toString()));
            }
            runOnUiThread(() -> {
                if (isDestroyed()) return;
                all.clear();
                all.addAll(apps);
                filter();
            });
        }).start();
    }

    /** Applies the search box; locked apps first, then by name. */
    private void filter() {
        String q = search.getText().toString().trim().toLowerCase(Locale.ROOT);
        Set<String> locked = Store.lockedApps(this);
        shown.clear();
        for (App a : all) if (q.isEmpty() || a.label.toLowerCase(Locale.ROOT).contains(q)) shown.add(a);
        Collections.sort(shown, (x, y) -> {
            boolean lx = locked.contains(x.pkg), ly = locked.contains(y.pkg);
            return lx != ly ? (lx ? -1 : 1) : x.label.compareToIgnoreCase(y.label);
        });
        adapter.notifyDataSetChanged();
    }

    private void onApp(App a) {
        boolean locked = Store.code(this, a.pkg) != null;
        List<String> items = new ArrayList<>();
        items.add(getString(R.string.set_pin));
        items.add(getString(R.string.set_pattern));
        items.add(getString(R.string.disguise));
        if (locked) items.add(getString(R.string.remove_lock));
        new AlertDialog.Builder(this)
                .setTitle(a.label)
                .setItems(items.toArray(new String[0]), (d, which) -> {
                    if (which == 0) setCode(a.pkg, Codes.PIN);
                    else if (which == 1) setCode(a.pkg, Codes.PATTERN);
                    else if (which == 2) disguise(a.pkg, a.label);
                    else {
                        Store.setCode(this, a.pkg, null);
                        filter();
                    }
                })
                .show();
    }

    private void setCode(String pkg, char type) {
        pendingPkg = pkg;
        launch(new Intent(this, CodeActivity.class)
                .putExtra(CodeActivity.EXTRA_PKG, pkg)
                .putExtra(CodeActivity.EXTRA_SET, type), REQ_SET);
    }

    private void askMasterType(boolean firstRun) {
        asking = true;
        new AlertDialog.Builder(this)
                .setTitle(firstRun ? R.string.master_first : R.string.menu_master)
                .setItems(new String[]{getString(R.string.type_pin), getString(R.string.type_pattern)},
                        (d, which) -> setCode(getPackageName(), which == 0 ? Codes.PIN : Codes.PATTERN))
                .setOnCancelListener(d -> {
                    asking = false;
                    if (firstRun) finish();
                })
                .show();
    }

    /** Without this, anyone can switch the locker off or uninstall it from Settings. */
    private void offerLockSettings() {
        String settings = "com.android.settings";
        if (getPackageManager().getLaunchIntentForPackage(settings) == null) return;
        new AlertDialog.Builder(this)
                .setTitle(R.string.lock_settings_title)
                .setMessage(R.string.lock_settings_info)
                .setPositiveButton(R.string.lock_settings_yes, (d, w) -> {
                    Store.setCode(this, settings, Store.code(this, getPackageName()));
                    filter();
                })
                .setNegativeButton(R.string.not_now, null)
                .show();
    }

    private boolean serviceOn() {
        String s = Settings.Secure.getString(getContentResolver(), Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES);
        return s != null && s.contains(getPackageName() + "/");
    }

    // ---- disguises ----

    @Override public boolean onCreateOptionsMenu(Menu m) {
        m.add(0, 1, 0, R.string.menu_master);
        m.add(0, 2, 0, R.string.menu_icon);
        return true;
    }

    @Override public boolean onOptionsItemSelected(MenuItem item) {
        if (item.getItemId() == 1) {
            askMasterType(false);
        } else if (item.getItemId() == 2) {
            String[] items = {getString(R.string.app_name), getString(R.string.alias_calc),
                    getString(R.string.alias_notes), getString(R.string.disguise)};
            new AlertDialog.Builder(this)
                    .setTitle(R.string.menu_icon)
                    .setItems(items, (d, which) -> {
                        if (which < ALIASES.length) setAlias(which);
                        else disguise(getPackageName(), getString(R.string.app_name));
                    })
                    .show();
        }
        return true;
    }

    /** Swaps the locker's own launcher entry. The new one is enabled before the others go, so one always exists. */
    private void setAlias(int chosen) {
        PackageManager pm = getPackageManager();
        for (int i : new int[]{chosen, 0, 1, 2}) {
            pm.setComponentEnabledSetting(new ComponentName(this, getPackageName() + ALIASES[i]),
                    i == chosen ? PackageManager.COMPONENT_ENABLED_STATE_ENABLED
                            : PackageManager.COMPONENT_ENABLED_STATE_DISABLED,
                    PackageManager.DONT_KILL_APP);
        }
        toast(R.string.icon_changed);
    }

    private void disguise(String pkg, String label) {
        EditText name = new EditText(this);
        name.setText(label);
        name.setSingleLine();
        new AlertDialog.Builder(this)
                .setTitle(R.string.disguise)
                .setMessage(R.string.disguise_info)
                .setView(name)
                .setPositiveButton(R.string.pick_picture, (d, w) -> {
                    pendingPkg = pkg;
                    pendingName = name.getText().toString();
                    try { // another app: leaving to it ends the master unlock (not launch())
                        startActivityForResult(new Intent(Intent.ACTION_GET_CONTENT).setType("image/*")
                                .addCategory(Intent.CATEGORY_OPENABLE), REQ_IMAGE);
                    } catch (ActivityNotFoundException e) {
                        toast(R.string.no_app_for_this);
                    }
                })
                .setNeutralButton(R.string.keep_icon, (d, w) -> {
                    try {
                        pinShortcut(pkg, name.getText().toString(), toBitmap(getPackageManager().getApplicationIcon(pkg)));
                    } catch (PackageManager.NameNotFoundException e) {
                        toast(R.string.app_missing);
                    }
                })
                .setNegativeButton(android.R.string.cancel, null)
                .show();
    }

    private void pinShortcut(String pkg, String name, Bitmap icon) {
        if (name == null || name.trim().isEmpty()) name = " ";
        toast(ShortcutActivity.pin(this, pkg, name.trim(), icon) ? R.string.shortcut_requested : R.string.shortcut_unsupported);
    }

    private static Bitmap toBitmap(Drawable d) {
        Bitmap b = Bitmap.createBitmap(ICON_PX, ICON_PX, Bitmap.Config.ARGB_8888);
        d.setBounds(0, 0, ICON_PX, ICON_PX);
        d.draw(new Canvas(b));
        return b;
    }

    /** Decodes a picked picture downsampled (never the full-size image in memory), center-cropped to a square. */
    private Bitmap loadPicture(Uri uri) {
        if (uri == null) return null;
        try {
            BitmapFactory.Options o = new BitmapFactory.Options();
            o.inJustDecodeBounds = true;
            try (InputStream in = getContentResolver().openInputStream(uri)) { BitmapFactory.decodeStream(in, null, o); }
            if (o.outWidth <= 0 || o.outHeight <= 0) return null;
            int sample = 1;
            while (Math.min(o.outWidth, o.outHeight) / (sample * 2) >= ICON_PX) sample *= 2;
            o = new BitmapFactory.Options();
            o.inSampleSize = sample;
            Bitmap src;
            try (InputStream in = getContentResolver().openInputStream(uri)) { src = BitmapFactory.decodeStream(in, null, o); }
            if (src == null) return null;
            int s = Math.min(src.getWidth(), src.getHeight());
            Bitmap square = Bitmap.createBitmap(src, (src.getWidth() - s) / 2, (src.getHeight() - s) / 2, s, s);
            return Bitmap.createScaledBitmap(square, ICON_PX, ICON_PX, true); // small: GC frees the rest
        } catch (Exception e) { // unreadable or huge file, revoked permission...
            return null;
        }
    }

    // ---- helpers ----

    /** Opens one of our own code screens; the master unlock survives it. */
    private void launch(Intent i, int req) {
        try {
            awaitingResult = true;
            startActivityForResult(i, req);
        } catch (ActivityNotFoundException e) {
            awaitingResult = false;
            toast(R.string.no_app_for_this);
        }
    }

    private void open(Intent i) { // another app: leaving to it ends the master unlock
        try {
            startActivity(i);
        } catch (ActivityNotFoundException e) {
            toast(R.string.no_app_for_this);
        }
    }

    private void toast(int res) {
        Toast.makeText(this, res, Toast.LENGTH_SHORT).show();
    }

    private final class Adapter extends BaseAdapter {
        @Override public int getCount() { return shown.size(); }
        @Override public Object getItem(int i) { return shown.get(i); }
        @Override public long getItemId(int i) { return i; }

        @Override public View getView(int i, View v, ViewGroup parent) {
            if (v == null) v = getLayoutInflater().inflate(R.layout.row_app, parent, false);
            App a = shown.get(i);
            ImageView icon = v.findViewById(R.id.icon);
            // ponytail: icons load on the UI thread per visible row (PackageManager caches them); add a background loader if scrolling janks
            try {
                icon.setImageDrawable(getPackageManager().getApplicationIcon(a.pkg));
            } catch (PackageManager.NameNotFoundException e) {
                icon.setImageDrawable(null);
            }
            ((TextView) v.findViewById(R.id.name)).setText(a.label);
            String code = Store.code(MainActivity.this, a.pkg);
            TextView status = v.findViewById(R.id.status);
            status.setVisibility(code == null ? View.GONE : View.VISIBLE);
            if (code != null) status.setText(Codes.type(code) == Codes.PIN ? R.string.locked_pin : R.string.locked_pattern);
            return v;
        }
    }
}
