# App Locker — v1 Plan

A tiny, private, ad-free app locker for Android. No internet, no ads, no analytics,
no third-party libraries. You can read every line of it.

## 1. Goals

| # | Requirement | How v1 does it |
|---|-------------|----------------|
| F1 | List every app on the device | `PackageManager.queryIntentActivities(MAIN/LAUNCHER)`, so every app with a launcher icon is listed. Uses a `<queries>` filter, not `QUERY_ALL_PACKAGES`. |
| F2 | Each app gets its own code | Each locked app stores its own PIN or pattern hash. |
| F3 | A locked app asks for its code before it opens | An AccessibilityService sees the app come to the front and shows the lock screen on top of it. |
| C1 | Code types: number (PIN) and pattern | `n` = PIN (4+ digits), `p` = 3×3 pattern (4+ dots). The storage format carries a type char, so text, bigger grids or voice can be added later without migrating data. |
| C2 | No biometrics | Not implemented, on purpose. A sleeping owner can't unlock it by accident. |
| S1 | Change the name and logo of any app, the locker included | Pinned home-screen shortcuts with a custom name and a picture from the gallery. The locker also has built-in disguises (Calculator, Notes) that replace its own launcher entry. |
| S2 | Uninstalling resets everything | Android deletes the app's private data, its pinned shortcuts and its accessibility service on uninstall. Backups are turned off, so locks never come back after a reinstall. Nothing about other apps is ever changed. |
| R1 | Light on memory and battery | See §3. |
| R2 | Must not break other apps | See §4 and §5. |

### Honest platform limits

* **You can't change another app's real icon** without root. v1 creates a disguised
  *shortcut*. The original icon still shows in the app drawer; you can remove it from
  the home screen yourself.
* **A brief flash:** Android tells the locker about a window only *after* it opens,
  so the locked app may show for about 100 ms before the lock screen covers it.
  Every non-root app locker has this.
* **Android 13+ and sideloaded apps:** you have to allow "restricted settings" once
  (App info → ⋮ → *Allow restricted settings*) before the accessibility switch can be
  turned on.

## 2. Architecture

```
┌─────────────── dev.applocker (one process) ────────────────┐
│ MainActivity  app list, search, lock/unlock, disguises     │
│   └─ CodeActivity  enter/confirm a new code, check master  │
│ LockService (AccessibilityService)                         │
│   └─ LockActivity  (extends CodeActivity) covers app       │
│ LaunchActivity  no-UI trampoline used by disguise shortcuts│
│ Store   SharedPreferences: pkg → "type:iter:salt:hash"     │
│ Codes   PBKDF2 hashing + verify (pure Java, unit-tested)   │
│ PatternView  3×3 pattern input                             │
└────────────────────────────────────────────────────────────┘
```

### Lock decision (LockService.decide)

For every `TYPE_WINDOW_STATE_CHANGED` event, with package `P`:

1. `P` is ignored (self, System UI, keyboards, permission dialogs, installer): **do nothing.**
2. `P` is the app the user just unlocked: **do nothing.**
3. `P` is locked: **show the lock screen.**
4. Anything else (launcher or another app): **forget the unlock**, so the next time
   the locked app opens it asks again.

Also: when the **screen turns off**, the unlock is forgotten, and if a locked app is
in front the lock screen goes up *while the screen is off*, so it's already there
when the phone wakes.

### Code storage

`type:iterations:salt(hex):hash(hex)`, hashed with PBKDF2-HMAC-SHA1, 10,000 iterations
and a 16-byte random salt. `PBKDF2WithHmacSHA1` is on every Android version since 2.3.
Wrong guesses: after 5 failures a cooldown starts at 30 s and doubles each time, up to 16 min.
The **master code** protects the locker itself and is stored under the locker's own
package name.

## 3. Performance budget

* **No polling, timers, wake locks or foreground service.** The service runs only
  when Android delivers a window-change event, a few times per app switch.
* Each event costs one `HashSet.contains()`.
* The service asks for **window-state events only**, with `canRetrieveWindowContent=false`.
  It never reads screen content, which is lighter and more private.
* While idle, the service holds a `HashSet<String>` of locked packages and nothing else.
* The app list loads in a background thread. Icons load only for rows on screen, and
  rows are recycled by `ListView`. When you leave the screen, the list and icons are freed.
* Zero dependencies: no AndroidX, Kotlin stdlib or Play Services. R8 shrinks the release build.

## 4. Safety (don't break other apps)

* The locker never modifies, kills or injects into other apps. It only starts its own
  lock screen on top of them.
* **Launchers** (apps answering `CATEGORY_HOME`, excluding Settings' boot-time
  `FallbackHome` at priority −1000) are never listed and never locked, so the home
  screen can't be locked.
* **Phone/call apps** (the default dialer, telecom and in-call UI) are always ignored,
  so incoming and emergency calls are never covered.
* System UI, keyboards, permission dialogs and the installer are ignored too.
* **Over the phone's own lock screen** (alarm, camera, calls) nothing is covered.
  The lock waits for `USER_PRESENT`, so the alarm can still be dismissed.
* `FLAG_ACTIVITY_NO_USER_ACTION` on the lock screen, so a covered video app doesn't
  slip into picture-in-picture above it.
* Recovery: Android **Safe Mode** turns off third-party accessibility services.
  Uninstalling from Safe Mode removes every lock.
* `allowBackup=false` plus data-extraction rules: locks never move to another
  device and never survive a reinstall.

## 5. Test plan

| Layer | What | How |
|-------|------|-----|
| Unit (JVM) | hashing round-trip, wrong code, malformed data, the lock decision table, pattern mid-dot rule | `./gradlew test` |
| Static | API-level misuse on minSdk 21, manifest issues | `./gradlew lint` |
| Device, API 36 (Android 16) | first-run master code, lock Settings with a PIN, lock Calculator/Clock with a pattern, re-lock after Home, re-lock after screen-off, wrong-code cooldown, remove lock, disguise shortcut, icon presets | emulator plus adb |
| Device, API 21 (Android 5.0) | same smoke test on the minimum version, including the pre-Oreo shortcut path | emulator plus adb |
| Regression | after the tests, unlocked apps open normally and nothing crashes in logcat | `adb logcat` |

### v1.0.0 results

| Check | Android 16 (API 36) | Android 5.0 (API 21, release APK) |
|-------|---------------------|-----------------------------------|
| Unit tests (5 tests) and lint | pass | — |
| First run: master code, offer to lock Settings | pass | pass |
| PIN lock: wrong code, then right code | pass | pass |
| Pattern lock: wrong pattern, then right pattern | pass | screen checked by eye (`input motionevent` doesn't exist on API 21) |
| Re-lock after Home, Recents, switching between locked apps | pass | pass |
| Back on the lock screen goes Home | pass | pass |
| Notification shade doesn't re-lock | pass | — |
| Screen off, then secure keyguard: lock already up on wake | pass | — (this image freezes on sleep) |
| Cooldown after 5 wrong guesses | pass | — |
| Master code asked again after leaving (incl. a left-open set-code screen) | pass | pass |
| Disguised shortcut ("Clock" shown as "Timer") opens the app | pass | — |
| Own-icon disguise (Calculator alias) and back | pass | — |
| Uninstall removes the locks and the accessibility entry; reinstall starts clean | pass | — |
| No crashes in logcat | pass | pass |

Bugs found and fixed while testing: master re-lock moved from `onStop` to `onPause`
(onStop arrives late); Settings was being treated as a launcher (FallbackHome); the
⌫ glyph is missing from Android 5 fonts (now the built-in delete icon); a left-open
set-code screen kept the master unlock alive. From the code review: a changed code
not reaching a lock screen that was already open, picture-in-picture escape,
launcher/dialer/alarm lock-outs, and a recycled-bitmap crash in the picture picker.

## 6. Milestones

1. Scaffold the repo, Gradle wrapper and plan (this file)
2. Core: Store, Codes, LockService, Code/LockActivity, PatternView
3. UI: MainActivity list, search, lock dialogs, master code
4. Disguises: shortcuts plus own-icon aliases
5. Tests: unit, lint, both emulators
6. Signed release APK, tag `v1.0.0`, GitHub release

## 7. Later (not in v1)

Text passwords, bigger pattern grids (4×4, 5×5), voice phrases, a re-lock delay,
"same code as master", a Thai translation, and a fake-crash screen as a lock disguise.
