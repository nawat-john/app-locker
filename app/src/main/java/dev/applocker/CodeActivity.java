package dev.applocker;

import android.annotation.SuppressLint;
import android.app.Activity;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.os.Build;
import android.os.Bundle;
import android.text.TextUtils;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.GridLayout;
import android.widget.ImageButton;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.window.OnBackInvokedDispatcher;

/**
 * Enter a code. Two modes:
 *  - verify (EXTRA_PKG): checks against that package's stored code; RESULT_OK when correct.
 *  - set (EXTRA_SET = 'n' | 'p'): asks twice, returns the encoded code in EXTRA_CODE.
 * LockActivity reuses all of this with different task/back behaviour.
 */
public class CodeActivity extends Activity {
    static final String EXTRA_PKG = "pkg", EXTRA_SET = "set", EXTRA_CODE = "code";
    private static final String DEL = "del";

    String pkg;
    private char setType;      // 0 = verify mode
    private String stored;     // verify mode: encoded code
    private String first;      // set mode: first entry, awaiting confirmation
    private TextView title, message, dots;
    private final StringBuilder pin = new StringBuilder();

    @Override protected void onCreate(Bundle b) {
        super.onCreate(b);
        if (Build.VERSION.SDK_INT >= 33) {
            getOnBackInvokedDispatcher().registerOnBackInvokedCallback(
                    OnBackInvokedDispatcher.PRIORITY_DEFAULT, this::onBack);
        }
        build(getIntent());
    }

    @Override protected void onNewIntent(Intent i) {
        super.onNewIntent(i);
        String newPkg = i.getStringExtra(EXTRA_PKG);
        // Same app, same code: keep what was typed. A changed code must rebuild, or the old one would still work.
        if (newPkg != null && newPkg.equals(pkg) && stored != null && stored.equals(Store.code(this, newPkg))) return;
        setIntent(i);
        build(i);
    }

    @Override protected void onPause() {
        super.onPause();
        // Left this screen without finishing it (Home, another app): the locker needs the master code again.
        if (!isFinishing() && !isChangingConfigurations()) Store.masterOk = false;
    }

    @Override protected void onStop() {
        super.onStop();
        if (setType != 0 && !isChangingConfigurations()) finish(); // a half-set code is abandoned, not left lying around
    }

    @SuppressWarnings("deprecation")
    @SuppressLint("GestureBackNavigation") // API 33+ uses the OnBackInvokedCallback registered in onCreate
    @Override public void onBackPressed() { // API < 33
        onBack();
    }

    void onBack() {
        finish();
    }

    void onVerified() {
        setResult(RESULT_OK);
        finish();
    }

    private void build(Intent i) {
        pkg = i.getStringExtra(EXTRA_PKG);
        setType = i.getCharExtra(EXTRA_SET, (char) 0);
        first = null;
        pin.setLength(0);
        stored = setType == 0 && pkg != null ? Store.code(this, pkg) : null;
        if (setType == 0 && stored == null) { // lock was removed meanwhile: nothing to ask
            onVerified();
            return;
        }
        char type = setType != 0 ? setType : Codes.type(stored);

        float dp = getResources().getDisplayMetrics().density;
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setGravity(Gravity.CENTER_HORIZONTAL);
        root.setFitsSystemWindows(true);
        int pad = (int) (24 * dp);
        root.setPadding(pad, pad * 2, pad, pad);

        ImageView icon = new ImageView(this);
        PackageManager pm = getPackageManager();
        CharSequence label = null;
        try {
            if (pkg != null && !pkg.equals(getPackageName())) { // the locker itself stays anonymous (disguise)
                icon.setImageDrawable(pm.getApplicationIcon(pkg));
                label = pm.getApplicationLabel(pm.getApplicationInfo(pkg, 0));
            }
        } catch (PackageManager.NameNotFoundException ignored) {
            // uninstalled meanwhile; show without icon
        }
        root.addView(icon, new LinearLayout.LayoutParams((int) (64 * dp), (int) (64 * dp)));

        title = text(20);
        title.setText(setType != 0 ? getString(R.string.code_new) : label != null ? label : getString(R.string.code_enter));
        root.addView(title);
        message = text(14);
        message.setText(setType != 0 ? getString(type == Codes.PIN ? R.string.code_hint_pin : R.string.code_hint_pattern) : "");
        root.addView(message);

        LinearLayout.LayoutParams fill = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1);
        if (type == Codes.PATTERN) {
            fill.gravity = Gravity.CENTER;
            fill.topMargin = pad;
            root.addView(new PatternView(this, this::submit), fill);
        } else {
            dots = text(28);
            root.addView(dots);
            root.addView(pinPad(dp), fill);
        }
        setContentView(root);
    }

    private TextView text(int sp) {
        TextView t = new TextView(this);
        t.setTextSize(TypedValue.COMPLEX_UNIT_SP, sp);
        t.setGravity(Gravity.CENTER);
        t.setPadding(0, (int) (8 * getResources().getDisplayMetrics().density), 0, 0);
        return t;
    }

    private View pinPad(float dp) {
        GridLayout g = new GridLayout(this);
        g.setColumnCount(3);
        String[] keys = {"1", "2", "3", "4", "5", "6", "7", "8", "9", DEL, "0", "✓"};
        int size = (int) (76 * dp);
        for (String k : keys) {
            View b;
            if (k.equals(DEL)) { // a built-in icon: "⌫" is missing from many older/OEM fonts
                ImageButton del = new ImageButton(this, null, android.R.attr.borderlessButtonStyle);
                del.setImageResource(android.R.drawable.ic_input_delete);
                del.setContentDescription(getString(R.string.delete));
                b = del;
            } else {
                Button t = new Button(this, null, android.R.attr.borderlessButtonStyle);
                t.setText(k);
                t.setTextSize(TypedValue.COMPLEX_UNIT_SP, 26);
                b = t;
            }
            b.setOnClickListener(v -> key(k));
            GridLayout.LayoutParams lp = new GridLayout.LayoutParams();
            lp.width = size;
            lp.height = size;
            g.addView(b, lp);
        }
        LinearLayout wrap = new LinearLayout(this); // centers the fixed-size grid
        wrap.setGravity(Gravity.CENTER);
        wrap.addView(g);
        return wrap;
    }

    private void key(String k) {
        if (k.equals(DEL)) {
            if (pin.length() > 0) pin.setLength(pin.length() - 1);
        } else if (k.equals("✓")) {
            String code = pin.toString();
            pin.setLength(0);
            submit(code);
        } else if (pin.length() < 16) {
            pin.append(k);
        }
        dots.setText(TextUtils.join("", java.util.Collections.nCopies(pin.length(), "•")));
    }

    private void submit(String code) {
        if (dots != null) dots.setText("");
        if (setType != 0) {
            if (code.length() < Codes.MIN_LENGTH) {
                message.setText(R.string.code_too_short);
            } else if (first == null) {
                first = code;
                title.setText(R.string.code_confirm);
                message.setText("");
            } else if (first.equals(code)) {
                setResult(RESULT_OK, new Intent().putExtra(EXTRA_CODE, Codes.encode(setType, code)));
                finish();
            } else {
                first = null;
                title.setText(R.string.code_new);
                message.setText(R.string.code_mismatch);
            }
            return;
        }
        long wait = Store.cooldownLeft(this);
        if (wait > 0) {
            message.setText(getString(R.string.code_wait, (wait + 999) / 1000));
        } else if (Codes.verify(stored, code)) {
            Store.rightGuess(this);
            onVerified();
        } else {
            Store.wrongGuess(this);
            message.setText(R.string.code_wrong);
        }
    }
}
